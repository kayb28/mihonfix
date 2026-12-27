package fork.core.network

import java.util.Collections
import java.util.WeakHashMap

/**
 * P2 (auditoría Situs, hallazgo 2), anti-reentry half: at most ONE WebView
 * fallback attempt per call, on both routes. The engine marks the call when
 * the attempt starts; the exception route's substitute then cannot fall
 * through to the response check and fire a second fallback, and an outer
 * retry interceptor re-entering within the same call cannot re-execute it
 * either (a POST runs at most twice in total: original + one fetch). Keyed
 * by call identity, weakly held: a finished call leaves no trace, and a new
 * call is a new attempt budget. Pure JVM so the one-attempt rule is testable
 * without OkHttp (ADR-001); the engine passes its call object as the token.
 */
class FallbackCallGuard {

    private val attempted: MutableSet<Any> =
        Collections.newSetFromMap(Collections.synchronizedMap(WeakHashMap<Any, Boolean>()))

    /** True the first time [call] is marked; false on every re-entry. */
    fun tryMark(call: Any): Boolean = attempted.add(call)

    /** Whether [call] already spent its one fallback attempt. */
    fun hasAttempted(call: Any): Boolean = call in attempted
}
