package eu.kanade.tachiyomi.ui.reader.setting

import tachiyomi.core.common.preference.Preference

/**
 * One-shot migration from the two legacy dual-page settings to the unified
 * [ReaderPreferences.dualPageMode] preference (dual unificado, paso 2).
 *
 * Pure and JVM-testable: operates only on a [Preference] handle and booleans —
 * the legacy values are read by the caller, so this file never touches the
 * preference store or the legacy preference objects. Precedent:
 * [eu.kanade.domain.base.WebGpuViewerModeMigration].
 */
object DualPageModeMigration {

    /** Unified key; from the one-shot migration on, the single source of truth. */
    const val NEW_KEY = "pref_dual_page_mode"

    /** Legacy key that selected the double layout for the stock pager. */
    const val LEGACY_LAYOUT_KEY = "pref_pager_page_layout"

    /** Legacy key that selected the dual view for the HQ viewer. */
    const val LEGACY_DUAL_VIEW_KEY = "pref_dual_page_view"

    /**
     * If the unified key has no stored value (first launch after this build installs), computes
     * the mode ONCE from the legacy settings and WRITES it, so later launches no longer
     * recompute the default from the legacy keys. Priority: any legacy dual wins (ON);
     * otherwise a legacy WIDE becomes AUTO; otherwise OFF. If the unified key is already
     * set — including a corrupt value, which the enum deserializer resolves to OFF —
     * nothing happens: the legacy keys become read-only leftovers and never govern
     * behaviour again. Never throws and never overwrites a user choice.
     */
    @Synchronized
    fun migrateOnce(
        newPref: Preference<ReaderPreferences.DualPageMode>,
        legacyLayoutDual: Boolean,
        legacyDualAlways: Boolean,
        legacyDualWide: Boolean,
    ) {
        if (newPref.isSet()) return
        newPref.set(
            when {
                legacyLayoutDual || legacyDualAlways -> ReaderPreferences.DualPageMode.ON
                legacyDualWide -> ReaderPreferences.DualPageMode.AUTO
                else -> ReaderPreferences.DualPageMode.OFF
            },
        )
    }
}
