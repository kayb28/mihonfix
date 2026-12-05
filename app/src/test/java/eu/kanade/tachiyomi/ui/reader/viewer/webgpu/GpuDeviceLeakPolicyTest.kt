package eu.kanade.tachiyomi.ui.reader.viewer.webgpu

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * Fallo H (orden consolidada del usuario 2026-12-05, Prioridad 1 §1.3): the safety net's
 * contract — "si deviceCount > 3 sin cierre en una sesión → WARN registrado + degradación a HQ
 * el resto de la sesión". Three open devices hold (one pooled device plus two controlled
 * device-lost rebuilds is a session the reader can still finish on); the fourth un-closed
 * device trips the net so the phone survives even a fix failure on some driver.
 */
class GpuDeviceLeakPolicyTest {

    @Test
    fun `three open devices hold - the net does not trip at the exact threshold`() {
        GpuDeviceLeakPolicy.shouldDegrade(3) shouldBe false
        GpuDeviceLeakPolicy.shouldDegrade(1) shouldBe false
        GpuDeviceLeakPolicy.shouldDegrade(0) shouldBe false
    }

    @Test
    fun `four open devices without close trip the net - degrade to HQ`() {
        GpuDeviceLeakPolicy.shouldDegrade(4) shouldBe true
        GpuDeviceLeakPolicy.shouldDegrade(10) shouldBe true
    }

    @Test
    fun `the threshold is the order's own - more than 3 open devices`() {
        GpuDeviceLeakPolicy.OPEN_DEVICE_DEGRADE_THRESHOLD shouldBe 3
    }

    @Test
    fun `four creations without close trip the net through the observatory ledger`() {
        GpuDeviceObservatory.resetForTest()
        repeat(4) { GpuDeviceObservatory.onEnvAcquired(createdNewDevice = true, source = "pool") }
        GpuDeviceLeakPolicy.shouldDegrade(GpuDeviceObservatory.openDevices()) shouldBe true
    }
}
