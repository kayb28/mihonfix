package eu.kanade.tachiyomi.data.library

import io.kotest.matchers.shouldBe
import org.junit.jupiter.api.Test

/**
 * T-X8 (PROMPT 14): a manual library-update work ENQUEUED or BLOCKED (waiting for
 * network/constraints) must also prevent a new enqueue — with
 * ExistingWorkPolicy.KEEP the new (filtered) scope is otherwise silently DISCARDED
 * while the snackbar claims «Actualizando N títulos».
 */
class ManualStartTest {

    @Test
    fun `tx8 a work only ENQUEUED means already running - do not enqueue`() {
        ManualStart.decide(
            scopeSize = 5000,
            running = false,
            enqueuedOrBlocked = true,
        ) shouldBe StartDecision.ALREADY_RUNNING
    }

    @Test
    fun `tx8 a RUNNING work still means already running`() {
        ManualStart.decide(
            scopeSize = 5000,
            running = true,
            enqueuedOrBlocked = false,
        ) shouldBe StartDecision.ALREADY_RUNNING
    }

    @Test
    fun `tx8 an empty scope is never scheduled`() {
        ManualStart.decide(
            scopeSize = 0,
            running = false,
            enqueuedOrBlocked = false,
        ) shouldBe StartDecision.EMPTY_SCOPE
    }

    @Test
    fun `tx8 no active work and a non-empty scope starts`() {
        ManualStart.decide(
            scopeSize = 42,
            running = false,
            enqueuedOrBlocked = false,
        ) shouldBe StartDecision.START
    }
}
