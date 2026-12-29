package eu.kanade.tachiyomi.ui.reader.viewer

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Tests por comportamiento de TruncatedImageRecoveryPolicy (Fallo D, ruta (a):
 * descartar caché + re-descarga única — decide por clase del error y por
 * intentos, no por texto del mensaje: el message de
 * android.graphics.ImageDecoder.DecodeException varía entre versiones de
 * Android y no está en el classpath de tests JVM).
 */
class TruncatedImageRecoveryPolicyTest {

    @Test
    fun `un decode truncado con intentos libres se recupera una vez`() {
        assertTrue(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "android.graphics.ImageDecoder\$DecodeException",
                attempts = 0,
            ),
        )
    }

    @Test
    fun `agotado el único intento no se recupera otra vez`() {
        assertFalse(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "android.graphics.ImageDecoder\$DecodeException",
                attempts = 1,
            ),
        )
        assertFalse(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "android.graphics.ImageDecoder\$DecodeException",
                attempts = 2,
            ),
        )
    }

    @Test
    fun `sin error no hay nada que recuperar`() {
        assertFalse(TruncatedImageRecoveryPolicy.shouldRecoverFromCache(null, attempts = 0))
    }

    @Test
    fun `cancelaciones y OOM no se recuperan — otra descarga no los arregla`() {
        assertFalse(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "kotlinx.coroutines.JobCancellationException",
                attempts = 0,
            ),
        )
        assertFalse(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "java.lang.OutOfMemoryError",
                attempts = 0,
            ),
        )
    }

    @Test
    fun `otro fallo de decodificación también recupera — la señal es el archivo a medias`() {
        assertTrue(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "java.io.EOFException",
                attempts = 0,
            ),
        )
        // FIJO-256-01/D-5: only decode/truncation failures recover by
        // re-downloading; a generic RuntimeException must surface.
        assertFalse(
            TruncatedImageRecoveryPolicy.shouldRecoverFromCache(
                "java.lang.RuntimeException",
                attempts = 0,
            ),
        )
    }
}
