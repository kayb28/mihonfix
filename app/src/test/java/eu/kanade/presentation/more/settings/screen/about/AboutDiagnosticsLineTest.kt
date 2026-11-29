package eu.kanade.presentation.more.settings.screen.about

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * T-15.9 (PROMPT 15): the copied diagnostic line must be a pure, exact function — this
 * is the piece that "diagnostica sin pedir nada más", so its format is pinned by tests.
 */
class AboutDiagnosticsLineTest {

    @Test
    fun `summary line matches the agreed format`() {
        val line = AboutDiagnosticsLine.summaryLine(
            appName = "MihonFix",
            versionName = "0.21.3",
            versionCode = 40L,
            packageName = "app.mihonfix",
            buildSha = "c196c91",
            buildTime = "2026-11-29T00:00:00Z",
            certSha256 = "DE7889F34D731EF961794F0837B78B86D025387F20E036F357C94742D1296AD0",
            apkSha256 = "0123456789ABCDEF",
        )
        assertEquals(
            "MihonFix 0.21.3 (40) · app.mihonfix · build c196c91 · " +
                "2026-11-29T00:00:00Z · cert DE7889F3… · apk sha256 0123456789ABCDEF",
            line,
        )
    }

    @Test
    fun `cert fingerprint keeps 8 hex chars and the ellipsis`() {
        val line = AboutDiagnosticsLine.summaryLine(
            appName = "MihonFix",
            versionName = "0.21.3",
            versionCode = 40L,
            packageName = "app.mihonfix",
            buildSha = "c196c91",
            buildTime = "t",
            certSha256 = "DE7889F34D731EF961794F0837B78B86D025387F20E036F357C94742D1296AD0",
            apkSha256 = "hash",
        )
        assertTrue(line.contains("cert DE7889F3…"))
    }

    @Test
    fun `nulls degrade visibly instead of vanishing`() {
        val line = AboutDiagnosticsLine.summaryLine(
            appName = "MihonFix",
            versionName = "0.21.3",
            versionCode = 40L,
            packageName = "app.mihonfix",
            buildSha = "c196c91",
            buildTime = "t",
            certSha256 = null,
            apkSha256 = null,
        )
        assertTrue(line.contains("cert —"))
        assertTrue(line.contains("apk sha256 no calculado"))
    }
}
