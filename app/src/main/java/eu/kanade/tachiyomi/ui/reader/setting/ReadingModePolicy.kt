package eu.kanade.tachiyomi.ui.reader.setting

import fork.core.reader.DualPageLayoutPolicy

/**
 * Pure decision layer for viewer selection (P1 separation: navigation × backend × degradation).
 *
 * JVM-testable by design: no Android or DI dependencies, so the safe-degradation rules can be
 * fuzz-tested without a device. [ReadingMode.toViewer] consumes these helpers; this file must
 * stay free of `android.*` imports.
 */
object ReadingModePolicy {

    /** Valid navigation flags of [ReadingMode] (DEFAULT=0 is never a stored value). */
    val VALID_FLAGS: Set<Int> = setOf(1, 2, 3, 4, 5)

    /**
     * Resolves a raw navigation flag coming from user data (P2: validate before acting).
     * Returns null when the value is null, negative, masked-off or out of range; the caller
     * degrades to the safest option (stock viewer) instead of throwing.
     */
    fun resolveFlag(raw: Int?): Int? = raw?.takeIf { it in VALID_FLAGS }

    /** Render backend axis, mirroring [eu.kanade.domain.base.BasePreferences.WebGpuViewerMode]. */
    enum class Backend { STOCK, HQ, EXPERIMENTAL }

    /**
     * The single backend decision (P1: one decision per layer), exhaustively testable as a
     * truth table (T7): a corrupt/unresolved navigation flag degrades to STOCK regardless of
     * anything else; a session override (degradation ladder) wins over the preference; the
     * stored preference decides otherwise.
     */
    fun selectBackend(
        preference: Backend,
        navigationFlag: Int?,
        sessionOverride: Backend?,
    ): Backend = when {
        resolveFlag(navigationFlag) == null -> Backend.STOCK
        else -> sessionOverride ?: preference
    }

    /**
     * Navigation flags of the horizontal pagers — ReadingMode.LEFT_TO_RIGHT (1) and
     * ReadingMode.RIGHT_TO_LEFT (2) — kept as literals so this file stays free of
     * viewer/enum imports and JVM-testable as is.
     */
    private val HORIZONTAL_PAGER_FLAGS = setOf(1, 2)

    /**
     * A11 (traspaso backlog) + dual unificado (paso 3): whether the stock horizontal pager
     * runs the dual-page viewer — the unified [mode] pairs on this viewport ([viewportWidth]
     * x [viewportHeight], in dp like the settings preview) AND the navigation is a
     * horizontal pager. Vertical and webtoon navigations never pair pages; a
     * corrupt/unresolved flag degrades to the single-page viewer instead of throwing.
     * Rotation recreates the activity, so AUTO re-evaluates against the new viewport.
     */
    fun dualPagerApplies(
        mode: DualPageLayoutPolicy.DualMode,
        navigationFlag: Int?,
        viewportWidth: Int,
        viewportHeight: Int,
    ): Boolean =
        resolveFlag(navigationFlag) in HORIZONTAL_PAGER_FLAGS &&
            DualPageLayoutPolicy.shouldPair(mode, viewportWidth, viewportHeight)
}
