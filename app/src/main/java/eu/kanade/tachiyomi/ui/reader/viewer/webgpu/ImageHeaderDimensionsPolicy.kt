package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

/**
 * S1 (orden 2026-12-04 + enmienda v3): pure, independent header parse of an image file's
 * dimensions — JPEG (SOF marker scan), PNG (IHDR), WebP (VP8/VP8L/VP8X) and GIF. The decode
 * path logs these as the file's REAL dimensions next to the decoder-reported ones and the
 * ones the placement uses (the three values the order demands in logcat), and they are the
 * ground truth the trust check is measured against: a tall strip the decoder reports short
 * is the Fallo F signature — the whole page squeezed into the viewport.
 *
 * Raw, pre-orientation dimensions: a JPEG with an EXIF quarter turn legitimately swaps its
 * decoder-reported width/height (the decoder applies the rotation); callers comparing this
 * parse with the decoder's numbers must allow the swap (see [FrameDecodeTrustPolicy]).
 *
 * Pure JVM, bounds-checked, no allocation beyond the result: null on anything unexpected
 * (short/garbage bytes, unknown format) — the log then shows the decoder's values only.
 */
object ImageHeaderDimensionsPolicy {

    data class Dimensions(val width: Int, val height: Int)

    /**
     * Parses the dimensions out of the first [length] bytes of an image file (a header-sized
     * prefix is always enough: the SOF/IHDR/VP8 chunks live at the front), or null.
     */
    fun parse(bytes: ByteArray, length: Int = bytes.size): Dimensions? {
        if (length <= 0 || length > bytes.size) return null
        return when {
            length >= 24 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte() -> parseJpeg(bytes, length)
            length >= 24 && bytes[0] == 0x89.toByte() && bytes[1] == 'P'.code.toByte() -> parsePng(bytes)
            length >= 30 && bytes[0] == 'R'.code.toByte() && bytes[1] == 'I'.code.toByte() -> parseWebP(bytes, length)
            length >= 10 && bytes[0] == 'G'.code.toByte() && bytes[1] == 'I'.code.toByte() -> parseGif(bytes)
            else -> null
        }
    }

    /** JPEG: walk the marker segments until a frame header (SOFn) carries height and width. */
    private fun parseJpeg(bytes: ByteArray, length: Int): Dimensions? {
        var i = 2
        while (i + 4 < length) {
            if (bytes[i] != 0xFF.toByte()) return null
            var marker = bytes[i + 1].toInt() and 0xFF
            while (marker == 0xFF && i + 2 < length) {
                i++
                marker = bytes[i + 1].toInt() and 0xFF
            }
            when {
                marker == 0x01 || marker == 0xD8 || marker in 0xD0..0xD7 -> {
                    // Standalone: no length to skip.
                    i += 2
                }

                marker == 0xD9 -> return null

                else -> {
                    if (i + 4 > length) return null
                    val segmentLength = ((bytes[i + 2].toInt() and 0xFF) shl 8) or (bytes[i + 3].toInt() and 0xFF)
                    if (segmentLength < 2) return null
                    val isSof = marker == 0xC0 || marker == 0xC1 || marker == 0xC2 || marker == 0xC3 ||
                        marker == 0xC5 || marker == 0xC6 || marker == 0xC7 ||
                        marker == 0xC9 || marker == 0xCA || marker == 0xCB ||
                        marker == 0xCD || marker == 0xCE || marker == 0xCF
                    if (isSof) {
                        // payload: precision(1) height(2 BE) width(2 BE)
                        if (i + 9 > length) return null
                        val height = ((bytes[i + 5].toInt() and 0xFF) shl 8) or (bytes[i + 6].toInt() and 0xFF)
                        val width = ((bytes[i + 7].toInt() and 0xFF) shl 8) or (bytes[i + 8].toInt() and 0xFF)
                        if (width <= 0 || height <= 0) return null
                        return Dimensions(width, height)
                    }
                    if (marker == 0xDA) return null // scan data without a frame header seen
                    i += 2 + segmentLength
                }
            }
        }
        return null
    }

    /** PNG: the first chunk is IHDR — width and height are 32-bit BE right after its header. */
    private fun parsePng(bytes: ByteArray): Dimensions? {
        // Signature (8) + length (4) + "IHDR" (4) → width @16, height @20.
        val width = readInt32BE(bytes, 16)
        val height = readInt32BE(bytes, 20)
        if (width <= 0 || height <= 0) return null
        return Dimensions(width, height)
    }

    /** GIF: logical screen size, 16-bit LE, right after the 6-byte signature. */
    private fun parseGif(bytes: ByteArray): Dimensions? {
        val width = readInt16LE(bytes, 6)
        val height = readInt16LE(bytes, 8)
        if (width <= 0 || height <= 0) return null
        return Dimensions(width, height)
    }

    /** WebP: the first chunk is VP8 (lossy), VP8L (lossless) or VP8X (extended canvas). */
    private fun parseWebP(bytes: ByteArray, length: Int): Dimensions? {
        // "RIFF" u32 "WEBP" then chunk: fourcc(4) + size u32 LE + payload.
        val chunkStart = 12
        if (chunkStart + 8 > length) return null
        val fourcc = String(bytes, chunkStart, 4, Charsets.US_ASCII)
        var i = chunkStart + 8
        when (fourcc) {
            "VP8 " -> {
                // Keyframe: 3-byte frame tag (bit 0 unset), 3-byte start code, then
                // 14-bit width and 14-bit height, both LE.
                if (i + 10 > length) return null
                if (bytes[i].toInt() and 0x1 != 0) return null
                if (bytes[i + 3] != 0x9D.toByte() || bytes[i + 4] != 0x01.toByte() || bytes[i + 5] != 0x2A.toByte()) {
                    return null
                }
                val width = readInt16LE(bytes, i + 6) and 0x3FFF
                val height = readInt16LE(bytes, i + 8) and 0x3FFF
                if (width <= 0 || height <= 0) return null
                return Dimensions(width, height)
            }

            "VP8L" -> {
                // 0x2F signature then 4 LE bytes: (width-1) bits 0..13, (height-1) bits 14..27.
                if (i + 5 > length) return null
                if (bytes[i].toInt() and 0xFF != 0x2F) return null
                val bits = readInt32LE(bytes, i + 1).toLong() and 0xFFFFFFFFL
                val width = ((bits and 0x3FFF) + 1).toInt()
                val height = ((bits ushr 14 and 0x3FFF) + 1).toInt()
                if (width <= 0 || height <= 0) return null
                return Dimensions(width, height)
            }

            "VP8X" -> {
                // flags u32 (1 + reserved) then canvas width-1 and height-1, 24-bit LE.
                if (i + 10 > length) return null
                val width = readInt24LE(bytes, i + 4) + 1
                val height = readInt24LE(bytes, i + 7) + 1
                if (width <= 0 || height <= 0) return null
                return Dimensions(width, height)
            }

            else -> return null
        }
    }

    private fun readInt16LE(bytes: ByteArray, offset: Int): Int =
        (bytes[offset].toInt() and 0xFF) or ((bytes[offset + 1].toInt() and 0xFF) shl 8)

    private fun readInt24LE(bytes: ByteArray, offset: Int): Int =
        readInt16LE(bytes, offset) or ((bytes[offset + 2].toInt() and 0xFF) shl 16)

    private fun readInt32BE(bytes: ByteArray, offset: Int): Int =
        ((bytes[offset].toInt() and 0xFF) shl 24) or ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or (bytes[offset + 3].toInt() and 0xFF)

    private fun readInt32LE(bytes: ByteArray, offset: Int): Int =
        readInt16LE(bytes, offset) or (readInt16LE(bytes, offset + 2) shl 16)
}
