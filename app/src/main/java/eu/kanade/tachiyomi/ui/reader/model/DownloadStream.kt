package eu.kanade.tachiyomi.ui.reader.model

import java.io.IOException
import java.io.InputStream

/**
 * A download's bytes as they arrive. Past [MAX_BYTES] it stops keeping them; [append] never
 * throws, so the download itself carries on. Closing one reader doesn't drop the bytes for
 * another.
 */
class DownloadStream {
    private val lock = Object()
    private var accounted = 0L
    private var data = ByteArray(1 shl 16)
    private var size = 0
    private var done = false
    private var error: Throwable? = null

    /** Presizes for [bytes], e.g. Content-Length; ignored if implausible. */
    fun reserve(bytes: Long) {
        synchronized(lock) {
            if (!done && error == null && bytes > data.size && bytes <= MAX_RESERVE) {
                try {
                    data = data.copyOf(bytes.toInt())
                } catch (e: OutOfMemoryError) {
                    // Only a hint.
                }
            }
        }
    }

    fun append(src: ByteArray, offset: Int, length: Int) {
        synchronized(lock) {
            if (error != null || done) return
            // Never throws, invalid ranges included: the download carries on without the copy
            if (offset < 0 || length < 0 || offset > src.size - length) {
                drop("Invalid append range")
                return
            }
            val needed = size.toLong() + length
            if (bufferedBytes.get() + length > MAX_TOTAL_BYTES) {
                // Global budget across streams: one reader must not let parallel
                // pages buffer unboundedly; the whole-file decode takes over
                drop("Download stream budget exhausted")
                return
            }
            if (needed > MAX_BYTES) {
                // Too big to decode while downloading; the whole-file decode takes over.
                drop("Download too large to stream")
                return
            }
            if (needed > data.size) {
                data = try {
                    data.copyOf(maxOf(needed, minOf(data.size.toLong() * 2, MAX_BYTES)).toInt())
                } catch (e: OutOfMemoryError) {
                    // As too large: the download mustn't fail over this copy.
                    drop("Out of memory buffering the download")
                    return
                }
            }
            System.arraycopy(src, offset, data, size, length)
            size += length
            accounted += length
            bufferedBytes.addAndGet(length.toLong())
            lock.notifyAll()
        }
    }

    /**
     * Ends the bytes; readers throw [error] if given. The bytes stay for
     * readers, but this stream's share of the global budget is released:
     * the download is over, so it must not keep charging against the
     * streams still running.
     */
    fun finish(error: Throwable? = null) {
        synchronized(lock) {
            done = true
            if (this.error == null) this.error = error
            releaseAccounted()
            lock.notifyAll()
        }
    }

    /** Abandons the stream without a reader: drops what's kept and stops buffering. */
    fun close() {
        synchronized(lock) { drop("Stream closed") }
    }

    /** From the start; [Reader.read] blocks for bytes. Closing it doesn't drop what's kept. */
    fun reader(): Reader = Reader()

    // Rather than hold a second copy of the page.
    private fun drop(why: String) {
        if (error == null) error = IOException(why)
        data = ByteArray(0)
        size = 0
        releaseAccounted()
        lock.notifyAll()
    }

    /** Returns this stream's bytes to the global budget; at most once. */
    private fun releaseAccounted() {
        if (accounted > 0) {
            bufferedBytes.addAndGet(-accounted)
            accounted = 0
        }
    }

    private companion object {
        // Per stream, well under the decoder's own input limit; larger pages
        // fall back to whole-file decode instead of buffering in RAM
        const val MAX_BYTES = 128L shl 20
        const val MAX_RESERVE = 64L shl 20

        // Across every live stream
        const val MAX_TOTAL_BYTES = 256L shl 20
        val bufferedBytes = java.util.concurrent.atomic.AtomicLong(0)
    }

    inner class Reader : InputStream() {
        private var position = 0
        private var closed = false

        /**
         * All read; throws if the download failed. Bytes already received are still readable
         * after a failure, so this only throws once they have been drained.
         */
        val ended: Boolean
            get() = synchronized(lock) {
                if (position < size) return@synchronized false
                checkError()
                done
            }

        override fun read(): Int {
            val b = ByteArray(1)
            return if (read(b, 0, 1) < 0) -1 else b[0].toInt() and 0xFF
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            synchronized(lock) {
                if (closed) throw IOException("Stream closed")
                if (len == 0) return 0
                while (position >= size && !done && error == null && !closed) lock.wait()
                if (closed) throw IOException("Stream closed")
                // Drain what arrived before reporting the failure that ended the download
                if (position >= size) {
                    checkError()
                    return -1
                }
                val n = minOf(len, size - position)
                System.arraycopy(data, position, b, off, n)
                position += n
                return n
            }
        }

        override fun available(): Int = synchronized(lock) {
            if (closed) 0 else (size - position).coerceAtLeast(0)
        }

        /** Waits up to [timeoutMs] for [min] unread bytes or the end. */
        fun await(min: Int, timeoutMs: Long) {
            synchronized(lock) {
                if (closed) return
                val until = System.nanoTime() + timeoutMs * 1_000_000
                while (size - position < min && !done && error == null && !closed) {
                    val left = (until - System.nanoTime()) / 1_000_000
                    if (left <= 0) return
                    lock.wait(left)
                }
            }
        }

        override fun close() {
            // Only this reader ends; the bytes stay for any other reader of the same download
            synchronized(lock) {
                closed = true
                lock.notifyAll()
            }
        }

        private fun checkError() {
            error?.let { throw IOException("Download failed", it) }
        }
    }
}
