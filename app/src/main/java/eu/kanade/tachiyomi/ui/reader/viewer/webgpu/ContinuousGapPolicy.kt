/**
 * Enmienda v2 (orden 2026-12-02, re-chequeo del usuario): the gap the continuous viewer
 * leaves between chapters follows the user's «Gap» setting (ReaderPreferences.continuousGap,
 * `webgpu_continuous_gap`, 0..100, default 0 since the fix of the black bars, 92a71bd0e).
 * The pre-fix layout painted a FIXED band (CHAPTER_GAP_FRACTION, 10% of the surface width)
 * whenever the gaps-using mode (CONTINUOUS_VERTICAL) was on, ignoring the setting: with the
 * setting at its default the strip still showed a background-colored band at every chapter
 * frontier - the lines between chapters the user reported. Pure decision, JVM-testable
 * (same pattern as ContinuousPageReportPolicy / CoverRefreshPolicy).
 */
object ContinuousGapPolicy {

    /**
     * The gap in surface pixels between two consecutive chapters: [gapPercent] percent of
     * the surface width when the gaps-using mode is on ([useGap]), 0 otherwise - the same
     * reading the HQ viewer makes of the setting (`continuousGap / 100f`). A setting of 0
     * (the default) paints no band at all.
     */
    fun chapterGapPx(useGap: Boolean, gapPercent: Int, surfaceWidthPx: Int): Float =
        // Float math avoids Int overflow; percent/width clamp to their valid ranges.
        if (useGap) surfaceWidthPx.coerceAtLeast(0).toFloat() * gapPercent.coerceIn(0, 100) / 100f else 0f
}
