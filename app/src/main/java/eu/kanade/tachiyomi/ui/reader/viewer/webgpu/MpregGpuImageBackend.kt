package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.graphics.Bitmap
import ca.mpreg.webgpuviewer.renderer.Image
import ca.mpreg.webgpuviewer.viewer.ImagePage
import java.nio.ByteBuffer

/**
 * ca.mpreg bridge for [GpuImageBackend] (WebGPU migration, phase 2).
 *
 * Maps the lifecycle contract onto the [ImagePage] API the viewer uses today.
 * It intentionally does not change any behavior: it is an adapter over the
 * existing calls (`destroyed`, `cleanup()`, `invalidate()`) until the viewer is
 * migrated off ca.mpreg in later phases.
 */
object MpregGpuImageBackend : GpuImageBackend<ImagePage> {

    override fun isDestroyed(image: ImagePage): Boolean = image.destroyed

    override fun destroy(image: ImagePage) {
        image.cleanup()
    }

    override fun invalidate(image: ImagePage) {
        image.invalidate()
    }

    override suspend fun createFromBitmap(bitmap: Bitmap): ImagePage {
        // config may be null (e.g. HARDWARE) and copy() may fail: never read raw
        // non-ARGB pixels as if they were ARGB_8888.
        val copied = if (bitmap.config == Bitmap.Config.ARGB_8888) {
            null
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw IllegalStateException("cannot convert bitmap config ${bitmap.config} to ARGB_8888")
        }
        val pixels = copied ?: bitmap
        try {
            val buffer = ByteBuffer.allocate(pixels.byteCount)
            pixels.copyPixelsToBuffer(buffer)
            buffer.rewind()
            val image = Image(buffer, pixels.width, pixels.height, createMipMaps = true)
            return ImagePage.ImageSingle(image)
        } finally {
            // Only the copy we made is ours to recycle; the caller's bitmap is not.
            copied?.recycle()
        }
    }

    override suspend fun createFromImage(image: ByteBuffer, width: Int, height: Int): ImagePage {
        return ImagePage.ImageSingle(Image(image, width, height, createMipMaps = true))
    }
}
