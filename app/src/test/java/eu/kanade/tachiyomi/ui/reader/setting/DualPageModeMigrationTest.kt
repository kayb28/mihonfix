package eu.kanade.tachiyomi.ui.reader.setting

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import tachiyomi.core.common.preference.InMemoryPreferenceStore
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getEnum

/**
 * JVM tests for the one-shot dual-page-mode migration (dual unificado, paso 2).
 * Precedent: WebGpuViewerModeMigrationTest.
 */
class DualPageModeMigrationTest {

    private val newPref:
        (PreferenceStore) -> tachiyomi.core.common.preference.Preference<ReaderPreferences.DualPageMode> =
        { store -> store.getEnum(DualPageModeMigration.NEW_KEY, ReaderPreferences.DualPageMode.OFF) }

    @Test
    fun `first launch with legacy stock layout DUAL writes ON`() {
        val store = InMemoryPreferenceStore()
        val pref = newPref(store)
        DualPageModeMigration.migrateOnce(
            pref,
            legacyLayoutDual = true,
            legacyDualAlways = false,
            legacyDualWide = false,
        )
        assertEquals(ReaderPreferences.DualPageMode.ON, pref.get())
        assertTrue(pref.isSet())
    }

    @Test
    fun `first launch with legacy HQ ALWAYS writes ON`() {
        val store = InMemoryPreferenceStore()
        val pref = newPref(store)
        DualPageModeMigration.migrateOnce(
            pref,
            legacyLayoutDual = false,
            legacyDualAlways = true,
            legacyDualWide = false,
        )
        assertEquals(ReaderPreferences.DualPageMode.ON, pref.get())
    }

    @Test
    fun `first launch with legacy HQ WIDE writes AUTO`() {
        val store = InMemoryPreferenceStore()
        val pref = newPref(store)
        DualPageModeMigration.migrateOnce(
            pref,
            legacyLayoutDual = false,
            legacyDualAlways = false,
            legacyDualWide = true,
        )
        assertEquals(ReaderPreferences.DualPageMode.AUTO, pref.get())
    }

    @Test
    fun `both legacy keys off writes OFF`() {
        val store = InMemoryPreferenceStore()
        val pref = newPref(store)
        DualPageModeMigration.migrateOnce(
            pref,
            legacyLayoutDual = false,
            legacyDualAlways = false,
            legacyDualWide = false,
        )
        assertEquals(ReaderPreferences.DualPageMode.OFF, pref.get())
    }

    @Test
    fun `any legacy dual wins over WIDE`() {
        val store = InMemoryPreferenceStore()
        val pref = newPref(store)
        DualPageModeMigration.migrateOnce(
            pref,
            legacyLayoutDual = true,
            legacyDualAlways = false,
            legacyDualWide = true,
        )
        assertEquals(ReaderPreferences.DualPageMode.ON, pref.get())

        val store2 = InMemoryPreferenceStore()
        val pref2 = newPref(store2)
        DualPageModeMigration.migrateOnce(
            pref2,
            legacyLayoutDual = false,
            legacyDualAlways = true,
            legacyDualWide = true,
        )
        assertEquals(ReaderPreferences.DualPageMode.ON, pref2.get())
    }

    @Test
    fun `second launch does not recompute - legacy key change is ignored`() {
        // Launch 1: legacy HQ WIDE → AUTO written.
        val store1 = InMemoryPreferenceStore()
        val pref1 = newPref(store1)
        DualPageModeMigration.migrateOnce(
            pref1,
            legacyLayoutDual = false,
            legacyDualAlways = false,
            legacyDualWide = true,
        )
        assertEquals(ReaderPreferences.DualPageMode.AUTO, pref1.get())

        // Launch 2: persisted store now holds AUTO; legacy stock flips to DUAL but must
        // NOT upgrade the value — the unified key is the only source of truth.
        val store2 = InMemoryPreferenceStore(
            sequenceOf(
                InMemoryPreferenceStore.InMemoryPreference<Any>(
                    DualPageModeMigration.NEW_KEY,
                    pref1.get(),
                    ReaderPreferences.DualPageMode.OFF,
                ),
            ),
        )
        val pref2 = newPref(store2)
        DualPageModeMigration.migrateOnce(
            pref2,
            legacyLayoutDual = true,
            legacyDualAlways = false,
            legacyDualWide = false,
        )
        assertEquals(
            ReaderPreferences.DualPageMode.AUTO,
            pref2.get(),
            "legacy keys must not govern after one-shot migration",
        )
        assertFalse(pref2.get() == ReaderPreferences.DualPageMode.ON)
    }

    @Test
    fun `corrupt unified value (resolved to OFF by deserializer) is never rewritten by legacy keys`() {
        // The real Android store persists the enum as a string; a corrupt value is resolved to
        // OFF by getEnum's deserializer and isSet() is still true. Simulate that resolved
        // state with a fake preference; migration must leave it alone.
        var setCalls = 0
        val corrupt = object : tachiyomi.core.common.preference.Preference<ReaderPreferences.DualPageMode> {
            override fun key(): String = DualPageModeMigration.NEW_KEY
            override fun get(): ReaderPreferences.DualPageMode = ReaderPreferences.DualPageMode.OFF
            override fun set(value: ReaderPreferences.DualPageMode) {
                setCalls++
            }
            override fun isSet(): Boolean = true
            override fun delete() = Unit
            override fun defaultValue(): ReaderPreferences.DualPageMode = ReaderPreferences.DualPageMode.OFF
            override fun changes(): kotlinx.coroutines.flow.Flow<ReaderPreferences.DualPageMode> =
                kotlinx.coroutines.flow.flowOf(get())
            override fun stateIn(
                scope: kotlinx.coroutines.CoroutineScope,
            ): kotlinx.coroutines.flow.StateFlow<ReaderPreferences.DualPageMode> =
                kotlinx.coroutines.flow.MutableStateFlow(get())
        }
        DualPageModeMigration.migrateOnce(
            corrupt,
            legacyLayoutDual = true,
            legacyDualAlways = true,
            legacyDualWide = true,
        )
        assertEquals(0, setCalls, "corrupt-but-set value must not be overwritten by migration")
        assertEquals(ReaderPreferences.DualPageMode.OFF, corrupt.get())
    }
}
