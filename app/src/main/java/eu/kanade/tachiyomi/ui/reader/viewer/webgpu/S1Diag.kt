package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import android.content.Context
import logcat.LogPriority
import logcat.logcat
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * S1 ciclo 3 (orden del usuario 2026-12-05, Paso 2): the on-device observatory for the long-page
 * diagnosis — Ken has no PC, so `adb logcat` can never answer WHICH branch the decode takes on
 * his device (the question every S1 round so far died on). While the diagnosis preference is ON,
 * the decode and placement paths of the EXPERIMENTAL viewer record one line each (route taken,
 * the three dimension values, the scale the placement used, the mode) to:
 *
 * 1. logcat, tag [TAG] — for anyone who can read it;
 * 2. an in-app file (`filesDir/s1diag.log`, shared from the reader settings sheet's
 *    «Compartir diagnóstico S1» row) — for Ken, with no PC at all.
 *
 * DISABLED BY DEFAULT (the preference ships off): with it off, [record] is a no-op — no log
 * line, no file write, and normal pages keep their exact pre-ciclo-3 behavior. The preference
 * is re-read live on every record (a toggle takes effect on the next page, no re-entry
 * needed). The line format is stable (`S1DIAG|<timestamp>|<message>`) so a shared file pastes
 * straight into a report.
 */
object S1Diag {

    /** The unique logcat tag of the observatory (the order's suggestion). */
    const val TAG = "S1DIAG"

    /** The file's soft cap: past it the file starts over (a diagnosis run needs a few KB). */
    private const val MAX_FILE_BYTES = 512 * 1024

    @Volatile
    private var enabledProvider: (() -> Boolean)? = null

    @Volatile
    private var outputFile: File? = null

    // Serializes appends against dump()/attach() so lines never interleave or tear.
    private val lock = Any()

    /**
     * Wires the sink to the app: [context] locates the log file, [isEnabled] reads the
     * diagnosis preference live on every [record] (cheap: [record] runs per page state
     * change, never per scroll tick). Idempotent; called by the androidx viewers on bring-up.
     */
    fun attach(context: Context, isEnabled: () -> Boolean) {
        synchronized(lock) {
            enabledProvider = isEnabled
            outputFile = File(context.applicationContext.filesDir, "s1diag.log")
        }
    }

    /**
     * A29-02: the viewer detaches its own provider on destroy — the provider captures
     * its ReaderActivity, so leaving it in this process singleton retained the activity
     * after leaving the reader. Only the CURRENT provider may clear itself: a newer
     * viewer that already replaced it keeps its wire. [outputFile] stays: it points at
     * the application files dir, captures no activity, and [dump] reads it after exit.
     */
    fun detach(isEnabled: () -> Boolean) {
        synchronized(lock) {
            if (enabledProvider === isEnabled) enabledProvider = null
        }
    }

    /** True while the preference is on; the recording paths short-circuit on it. */
    fun isEnabled(): Boolean = enabledProvider?.invoke() == true

    /**
     * Records one line of the observatory. No-op (not even a timestamp) while disabled —
     * the hard rule is normal pages bit for bit, and that includes zero new log lines.
     */
    fun record(message: () -> String) {
        if (enabledProvider?.invoke() != true) return
        val line = "S1DIAG|${stamp()}|${message()}"
        logcat(LogPriority.INFO, tag = TAG) { line }
        try {
            synchronized(lock) {
                val file = outputFile ?: return
                if (file.length() > MAX_FILE_BYTES) file.delete()
                file.appendText(line + "\n")
            }
        } catch (_: Exception) {
            // The observatory never breaks the reading it observes.
        }
    }

    /** The file's current content (the share row's payload); empty when nothing was recorded. */
    fun dump(): String = try {
        synchronized(lock) {
            outputFile?.takeIf { it.isFile }?.readText() ?: ""
        }
    } catch (_: Exception) {
        ""
    }

    private fun stamp(): String =
        SimpleDateFormat("MM-dd HH:mm:ss.SSS", Locale.US).format(Date())
}
