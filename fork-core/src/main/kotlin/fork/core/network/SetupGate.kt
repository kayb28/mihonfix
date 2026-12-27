package fork.core.network

import java.util.concurrent.atomic.AtomicReference

/**
 * P4 (auditoría Situs, bloque G): the engine setup is posted to the main
 * thread while the OkHttp thread waits on a latch with a timeout. If the
 * main thread is busy past that timeout, the call returns with no engine
 * claimed — and when the late setup finally runs it claims or creates an
 * engine, marks it in use and navigates on a dead session: an orphan
 * engine in use forever, and the origin loses its warm engine if the
 * claimed one was the pooled one. This pure one-shot gate decides who
 * wins: the setup may proceed only if it transitions [State.PENDING] to
 * [State.RUNNING] before the timeout transitions it to [State.EXPIRED].
 * Exactly one of them wins, atomically; a late setup aborts cleanly
 * before claiming any engine.
 */
class SetupGate {

    enum class State {
        /** Posted, not yet run; the call is still waiting. */
        PENDING,

        /** Setup won the race and owns the engine claim. */
        RUNNING,

        /** The call timed out first; a late setup must abort. */
        EXPIRED,
    }

    private val state = AtomicReference(State.PENDING)

    fun current(): State = state.get()

    /** Setup side: true only for the first, still-timely setup attempt. */
    fun tryStart(): Boolean = state.compareAndSet(State.PENDING, State.RUNNING)

    /**
     * Timeout side: true when the timeout won and the setup must abort;
     * false when the setup already started and owns the engine lifecycle.
     */
    fun expire(): Boolean = state.compareAndSet(State.PENDING, State.EXPIRED)
}
