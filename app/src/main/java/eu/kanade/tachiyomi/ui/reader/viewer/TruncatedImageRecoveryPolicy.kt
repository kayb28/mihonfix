package eu.kanade.tachiyomi.ui.reader.viewer

import eu.kanade.tachiyomi.ui.reader.model.ReaderPage

/**
 * Fallo D — DecodeException: Truncated WebP en STOCK/HQ (tiras altas).
 *
 * The stock viewers decode the cached chapter file with Coil's Android decoder,
 * which throws DecodeException on a truncated stream, while the experimental
 * viewer decodes with ca.mpreg.imagedecoder and renders what it got. A file the
 * server delivered half-written stays cached for good, so every reopen of the
 * page fails the same way. The approved route (a) for this failure is to
 * discard the cached file and fetch it again ONCE per page: if the fresh
 * download still does not decode, the normal per-page Error state stays
 * (clean degradation, no crash).
 *
 * Pure JVM on purpose: the callers pass the throwable's class name, because
 * android.graphics.ImageDecoder.DecodeException is not on the unit test
 * classpath and its message text varies between Android releases.
 */
object TruncatedImageRecoveryPolicy {

    /**
     * One silent recovery per page: a server that keeps serving truncated
     * files would otherwise turn every decode into a download.
     */
    const val MAX_RECOVERY_ATTEMPTS = 1

    /**
     * Failures that another download cannot fix.
     */
    // D-5: only decode/truncation failures can be fixed by re-downloading;
    // any other error class must surface instead of being suppressed.
    private val RECOVERABLE_CLASS_SUFFIXES = listOf(
        "DecodeException",
        "EOFException",
        "IOException",
        "ImageDecoderException",
    )

    fun shouldRecoverFromCache(errorClassName: String?, attempts: Int): Boolean =
        errorClassName != null &&
            attempts < MAX_RECOVERY_ATTEMPTS &&
            RECOVERABLE_CLASS_SUFFIXES.any { errorClassName.endsWith(it) }
}

/**
 * On a failed image decode, discards the cached file and re-downloads it once
 * (Fallo D route (a)); returns true when the recovery started, so the caller
 * keeps waiting instead of showing the error layout.
 */
fun ReaderPage.recoverFromImageDecodeFailure(error: Throwable?): Boolean {
    val loader = chapter.pageLoader ?: return false
    // D-5/D-23: a no-op loader (local chapters) must not suppress the
    // error; the attempt claim is atomic so holders cannot double-spend it.
    if (!loader.supportsTruncatedRecovery) return false
    synchronized(this) {
        if (!TruncatedImageRecoveryPolicy.shouldRecoverFromCache(error?.javaClass?.name, imageRecoveryAttempts)) {
            return false
        }
        imageRecoveryAttempts++
    }
    loader.retryAfterTruncatedImage(this)
    return true
}
