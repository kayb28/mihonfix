package eu.kanade.tachiyomi.ui.reader.model

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test
import java.io.IOException

/**
 * Alto 8 de la auditoría consolidada de 20 áreas (confirmado REAL contra
 * `f07f1c4b1`): [DownloadStream.finish] no liberaba la parte del presupuesto
 * global de streaming (256 MiB entre todos los streams, contador de proceso)
 * que el stream había contabilizado en `append()`; la única resta vivía en
 * `drop()` y nadie llama a `close()` (`HttpPageLoader` termina con `finish()`
 * y anula la referencia). Tras 256 MiB acumulados de descargas ya terminadas,
 * todo `append()` nuevo caía en `drop("Download stream budget exhausted")` y
 * el streaming en vivo moría hasta reiniciar el proceso.
 */
class DownloadStreamTest {

    private val chunk = ByteArray(CHUNK_BYTES)

    /** Appends [mib] MiB to [stream] in chunks, reusing one scratch array. */
    private fun fill(stream: DownloadStream, mib: Int) {
        var left = mib * MIB
        while (left > 0) {
            val n = minOf(CHUNK_BYTES, left)
            stream.append(chunk, 0, n)
            left -= n
        }
    }

    /** Reads [stream] to the end and returns the byte count; throws if it dropped. */
    private fun drain(stream: DownloadStream): Long {
        val reader = stream.reader()
        val buf = ByteArray(CHUNK_BYTES)
        var total = 0L
        while (true) {
            val n = reader.read(buf)
            if (n < 0) return total
            total += n
        }
    }

    @Test
    fun `finished streams give their share of the global budget back`() {
        val first = DownloadStream()
        val second = DownloadStream()
        fill(first, 104)
        fill(second, 104)
        first.finish()
        second.finish()

        // 208 MiB already streamed in this process. Without the release in
        // finish(), this stream's appends cross the 256 MiB budget and it
        // drops; with it, the budget is whole again and the stream completes.
        val third = DownloadStream()
        fill(third, 56)
        third.finish()
        drain(third) shouldBe 56L * MIB

        first.close()
        second.close()
        third.close()
    }

    @Test
    fun `finish then close does not release the same bytes twice`() {
        val first = DownloadStream()
        fill(first, 104)
        first.finish()
        first.close()
        val second = DownloadStream()
        fill(second, 104)
        second.finish()
        second.close()

        // The budget must be exactly whole again: two streams can buffer
        // 128 MiB each (the per-stream cap), and one more stream must drop.
        // A double release would leave phantom headroom and let it through.
        val a = DownloadStream()
        val b = DownloadStream()
        fill(a, 128)
        fill(b, 128)
        val extra = DownloadStream()
        fill(extra, 8)
        var dropped = false
        try {
            drain(extra)
        } catch (e: IOException) {
            dropped = true
        }
        dropped shouldBe true

        a.close()
        b.close()
        extra.close()
    }

    private companion object {
        const val MIB = 1024 * 1024
        const val CHUNK_BYTES = 8 * MIB
    }
}
