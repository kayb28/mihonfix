package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Fallo H (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.1/§3): the H-leak
 * observatory's contract. The fixtures are the user's own evidence (B3, [V] user test): ten
 * consecutive reading-mode changes in EXPERIMENTAL froze the exit/back gestures, force-closed
 * the app and restarted SystemUI — every start() raised a whole new createWebGpu() and
 * WebGpu.close() never closed the device (upstream TODO(b/428866400)). With the fix, those ten
 * changes must read ONE device in the ledger; the baseline (main) counts ten.
 */
class GpuDeviceObservatoryTest {

    @Test
    fun `ten mode changes reuse ONE device - deviceCount stays flat`() {
        GpuDeviceObservatory.resetForTest()
        // First bring-up: the pool really creates the one device.
        GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = "pool")
        // Nine more mode changes: a new surface each, the SAME pooled device, never closed.
        repeat(9) {
            GpuDeviceObservatory.onEnvAcquired(createdNewDevice = false, source = "pool")
            GpuDeviceObservatory.onEnvReleased()
        }
        GpuDeviceObservatory.deviceCount() shouldBe 1
        GpuDeviceObservatory.openDevices() shouldBe 1
    }

    @Test
    fun `a real new device still counts - the ledger never hides a creation`() {
        GpuDeviceObservatory.resetForTest()
        GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = "pool")
        GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = "pool")
        GpuDeviceObservatory.deviceCount() shouldBe 2
        GpuDeviceObservatory.openDevices() shouldBe 2
    }

    @Test
    fun `deviceClosed on every close - open devices drop`() {
        GpuDeviceObservatory.resetForTest()
        GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = "pool")
        GpuDeviceObservatory.onDeviceClosed(source = "invalidación")
        GpuDeviceObservatory.closedCount() shouldBe 1
        GpuDeviceObservatory.openDevices() shouldBe 0
    }

    @Test
    fun `unwire clears only the current hook - a replaced wire survives`() {
        GpuDeviceObservatory.resetForTest()
        var firedByOld = 0
        var firedByNew = 0
        val oldHook: () -> Unit = { firedByOld++ }
        val newHook: () -> Unit = { firedByNew++ }
        GpuDeviceObservatory.wireDegradeToHq(oldHook)
        GpuDeviceObservatory.wireDegradeToHq(newHook)
        // The old viewer is destroyed after the new one already wired its hook:
        // its unwire must not cut the replacement's wire (A29-02).
        GpuDeviceObservatory.unwireDegradeToHq(oldHook)
        GpuDeviceObservatory.degradeToHq()
        firedByOld shouldBe 0
        firedByNew shouldBe 1
        // The current hook's own unwire does clear it: nothing retains the activity.
        GpuDeviceObservatory.unwireDegradeToHq(newHook)
        GpuDeviceObservatory.degradeToHq()
        firedByNew shouldBe 1
        GpuDeviceObservatory.resetForTest()
    }

    @Test
    fun `device-lost is registered by the observatory`() {
        GpuDeviceObservatory.resetForTest()
        GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = "pool")
        GpuDeviceObservatory.onDeviceLost(reason = 2, message = "device hung")
        GpuDeviceObservatory.lostCount() shouldBe 1
        // A loss is not a close: the lost device stays open in the ledger for the safety net.
        GpuDeviceObservatory.openDevices() shouldBe 1
    }
}
