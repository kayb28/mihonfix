package fork.core.migration

import fork.core.migration.ViewerLegacyFlagsPolicy.Action
import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

class ViewerLegacyFlagsPolicyTest {

    @Test
    fun `unified key unset migrates regardless of snapshot`() {
        ViewerLegacyFlagsPolicy.decide(
            unifiedSet = false,
            recordedSnapshot = null,
            legacyExperimental = true,
            legacyHq = false,
        ) shouldBe Action.MIGRATE
        ViewerLegacyFlagsPolicy.decide(
            unifiedSet = false,
            recordedSnapshot = "10",
            legacyExperimental = true,
            legacyHq = false,
        ) shouldBe Action.MIGRATE
    }

    @Test
    fun `missing snapshot on a migrated install only records it`() {
        // The user may have changed the mode after the one-shot migration:
        // recording must never re-derive (and clobber) their choice.
        ViewerLegacyFlagsPolicy.decide(
            unifiedSet = true,
            recordedSnapshot = null,
            legacyExperimental = false,
            legacyHq = true,
        ) shouldBe Action.RECORD_SNAPSHOT
    }

    @Test
    fun `legacy pair changed after consumption remigrates`() {
        // A legacy-era backup restored over a migrated install rewrites the
        // legacy keys; the snapshot no longer matches what is stored now.
        ViewerLegacyFlagsPolicy.decide(
            unifiedSet = true,
            recordedSnapshot = ViewerLegacyFlagsPolicy.snapshot(
                legacyExperimental = false,
                legacyHq = false,
            ),
            legacyExperimental = true,
            legacyHq = false,
        ) shouldBe Action.REMIGRATE
    }

    @Test
    fun `legacy pair unchanged does nothing`() {
        ViewerLegacyFlagsPolicy.decide(
            unifiedSet = true,
            recordedSnapshot = ViewerLegacyFlagsPolicy.snapshot(
                legacyExperimental = true,
                legacyHq = true,
            ),
            legacyExperimental = true,
            legacyHq = true,
        ) shouldBe Action.NONE
    }

    @Test
    fun `snapshot encoding is stable and distinguishes every pair`() {
        ViewerLegacyFlagsPolicy.snapshot(legacyExperimental = false, legacyHq = false) shouldBe "00"
        ViewerLegacyFlagsPolicy.snapshot(legacyExperimental = true, legacyHq = false) shouldBe "10"
        ViewerLegacyFlagsPolicy.snapshot(legacyExperimental = false, legacyHq = true) shouldBe "01"
        ViewerLegacyFlagsPolicy.snapshot(legacyExperimental = true, legacyHq = true) shouldBe "11"
    }
}
