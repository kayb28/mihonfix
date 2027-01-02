package fork.core.network

import java.util.concurrent.Semaphore
import java.util.concurrent.TimeUnit

/**
 * M2 (auditoría de motores, sefos; confirmado REAL por gerencia contra
 * `f07f1c4b`): the WebView fallback serialized attempts per host, but had
 * NO global cap on active engines — `obtainEngine` created a fresh WebView
 * for every distinct host, and `POOL_MAX` only bounds the warm pool at
 * rest. Its consumers fan out wide (global/migration search runs 8 sources
 * in parallel, each firing several queries; OkHttp's dispatcher allows 64
 * concurrent calls), so a burst against several blocked hosts spawned one
 * Chromium renderer process per host, each able to hold a thread for the
 * full 75 s op timeout — the renderer burst behind the heat and memory
 * spikes of mass searches.
 *
 * This gate is the missing global admission: at most [MAX_ACTIVE_ENGINES]
 * fallback attempts hold an engine slot at once, across all hosts. The
 * wait is bounded by the caller's budget (the interceptor passes the
 * call's remaining budget); on expiry the attempt fails clean — no engine
 * was claimed, so nothing can orphan — and the caller surfaces its
 * original response/exception untouched. The interceptor releases the
 * permit from the same `finally` that unlocks the per-host lock, so every
 * acquire has exactly one release.
 *
 * Why 3: each active engine is a full Chromium renderer process, far
 * heavier than a plain fetch. 3 matches the repo's existing global
 * throttle for the other expensive secondary fetch (the description
 * fetcher keeps 3 fetches in flight) and stays above the warm pool
 * (`POOL_MAX` = 2), so pooling still pays while a burst can never turn
 * into N simultaneous renderers. Fair ordering: in a burst, queued
 * attempts are admitted in arrival order instead of starving behind
 * newer arrivals.
 */
class EngineAdmissionGate(private val maxActive: Int = MAX_ACTIVE_ENGINES) {

    private val permits = Semaphore(maxActive, true)

    /**
     * Takes a slot, waiting at most [waitMs]. True when the slot is held —
     * the caller then owes exactly one [release]. False on timeout or
     * interruption (the interrupt flag is restored); the caller must NOT
     * release in that case.
     */
    fun tryAcquire(waitMs: Long): Boolean {
        if (waitMs <= 0L) return permits.tryAcquire()
        return try {
            permits.tryAcquire(waitMs, TimeUnit.MILLISECONDS)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            false
        }
    }

    /** Returns the slot taken by a successful [tryAcquire]. */
    fun release() {
        permits.release()
    }

    /** Slots currently held; for tests and telemetry. */
    fun activeCount(): Int = maxActive - permits.availablePermits()

    companion object {
        const val MAX_ACTIVE_ENGINES = 3
    }
}
