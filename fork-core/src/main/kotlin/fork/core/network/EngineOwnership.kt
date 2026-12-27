package fork.core.network

import java.util.concurrent.atomic.AtomicReference

/**
 * P3 (auditoría Situs, bloque G): a warm WebView engine was published free
 * (`inUse.set(false)`) before the main thread decided whether to pool or
 * destroy it. In that window another fetch could claim the engine and
 * install its session; the stale decision then destroyed an engine already
 * reused, or pooled it over its new state — two owners believed they held
 * the engine. This pure state machine makes ownership explicit and every
 * transition atomic: an engine is claimable only from [State.POOLED_FREE]
 * (or [State.NEW] for a fresh one), releasing is its own state that nobody
 * can claim, and «free» is published only by the pool/destroy decision
 * itself. The engine wiring runs that decision under its pool mutex.
 */
class EngineOwnership(initial: State = State.NEW) {

    enum class State {
        /** Freshly created, never claimed. */
        NEW,

        /** Claimed by exactly one fetch. */
        IN_USE,

        /** Fetch finished; pool/destroy decision still pending. Not claimable. */
        RELEASING,

        /** Pooled and free: the only pooled state a fetch may claim. */
        POOLED_FREE,

        /** Destroyed; terminal. */
        DESTROYED,
    }

    private val state = AtomicReference(initial)

    fun current(): State = state.get()

    /** Claim for a fetch: only a fresh or pooled-free engine. */
    fun tryClaim(): Boolean =
        state.compareAndSet(State.NEW, State.IN_USE) ||
            state.compareAndSet(State.POOLED_FREE, State.IN_USE)

    /** The owning fetch finished; the decision is still pending. */
    fun beginRelease(): Boolean = state.compareAndSet(State.IN_USE, State.RELEASING)

    /** Decision: keep warm in the pool. Publishes «free» only now. */
    fun finishPool(): Boolean = state.compareAndSet(State.RELEASING, State.POOLED_FREE)

    /**
     * Decision: destroy. Legal from releasing (the fetch's own decision),
     * pooled-free (eviction/stale) and new (setup failure); never from
     * in-use, so a stale decision cannot kill a reused engine.
     */
    fun destroy(): Boolean =
        state.compareAndSet(State.RELEASING, State.DESTROYED) ||
            state.compareAndSet(State.POOLED_FREE, State.DESTROYED) ||
            state.compareAndSet(State.NEW, State.DESTROYED)
}
