package eu.kanade.tachiyomi.data.track

import kotlin.math.pow

/**
 * Un tracker que refrescar para un manga de la biblioteca (una unidad de trabajo del plan).
 */
data class TrackerRefreshItem(val trackerId: Long, val mangaId: Long)

/**
 * Lote de refresco de UN tracker. La pausa se aplica DESPUÉS del lote solo cuando el
 * mismo tracker tiene más lotes: trackers distintos no comparten dominio de rate.
 */
data class TrackerRefreshBatch(
    val trackerId: Long,
    val items: List<TrackerRefreshItem>,
    val pauseAfterMs: Long,
)

data class TrackersRefreshPlan(val batches: List<TrackerRefreshBatch>)

/**
 * Clase de un fallo de refresco: decide si el tracker se reintenta o se agota.
 */
enum class RefreshFailureKind {
    /** 429: el servicio pide freno; se respeta su Retry-After si llegó. */
    RATE_LIMITED,

    /** 401/403: sin sesión válida reintentar es inútil; el tracker se agota ya. */
    AUTH,

    /** Todo lo demás (red, 5xx, parseo): backoff exponencial normal. */
    TRANSIENT,
}

/**
 * Política pura de planificación del refresco de trackers por lotes, con pacing y
 * backoff anti-ráfaga.
 *
 * Portado de Yokai (`LibraryUpdateJob.kt` — `updateTrackings` :317/335 y el tercer
 * tipo de job `Target.TRACKING` :631-638, commit
 * `843a59b20e4edd26c545dc48989a00162ac65937`, licencia Apache-2.0): Yokai iteraba la
 * biblioteca manga a manga y refrescaba todos sus tracks contra cada tracker logueado,
 * uno tras otro sin pausa (riesgo declarado en el menú §3 de INFORME_EXPLORACION_FORKS:
 * ráfagas contra MAL/AniList/Kitsu). Aquí la planificación es testeable por
 * comportamiento: los items se agrupan POR TRACKER y se ejecutan en LOTES con pausa
 * entre lotes del mismo tracker; un fallo activa backoff exponencial por tracker; con
 * más fallos que el presupuesto de reintentos el tracker queda EXHAUSTO y el resto de
 * sus items se salta en vez de martillear el servicio.
 */

class TrackersRefreshPlanPolicy(
    private val batchSize: Int = 10,
    private val pauseBetweenBatchesMs: Long = 1_000,
    private val retryBudgetPerTracker: Int = 2,
    private val backoffBaseMs: Long = 2_000,
    private val backoffFactor: Double = 2.0,
    private val maxBackoffMs: Long = DEFAULT_MAX_BACKOFF_MS,
) {

    init {
        require(batchSize > 0) { "batchSize debe ser > 0" }
        require(pauseBetweenBatchesMs >= 0) { "pauseBetweenBatchesMs debe ser >= 0" }
        require(retryBudgetPerTracker >= 0) { "retryBudgetPerTracker debe ser >= 0" }
        require(backoffBaseMs >= 0) { "backoffBaseMs debe ser >= 0" }
        require(backoffFactor > 1.0) { "backoffFactor debe ser > 1" }
        require(maxBackoffMs >= 0) { "maxBackoffMs debe ser >= 0" }
    }

    /**
     * Agrupa los items por tracker (orden por id de tracker) y los trocea en lotes de
     * [batchSize] conservando el orden de entrada; cada lote que no es el último de su
     * tracker lleva [pauseBetweenBatchesMs] de pausa después.
     */
    fun plan(items: List<TrackerRefreshItem>): TrackersRefreshPlan {
        val batches = items
            .groupBy { it.trackerId }
            .toSortedMap()
            .flatMap { (trackerId, trackerItems) ->
                val chunks = trackerItems.chunked(batchSize)
                chunks.mapIndexed { index, chunk ->
                    val isLast = index == chunks.lastIndex
                    TrackerRefreshBatch(
                        trackerId = trackerId,
                        items = chunk,
                        pauseAfterMs = if (isLast) 0L else pauseBetweenBatchesMs,
                    )
                }
            }
        return TrackersRefreshPlan(batches = batches)
    }

    /**
     * Backoff exponencial tras [failures] fallos consecutivos del tracker:
     * base * factor^failures, SIEMPRE acotado por [maxBackoffMs] (sin el techo,
     * con muchos fallos el producto saturaba a Long.MAX_VALUE y cualquier
     * llamador futuro heredaba una espera infinita). Con 0 fallos devuelve la base.
     */
    fun backoffMs(failures: Int): Long {
        if (failures <= 0) return backoffBaseMs.coerceAtMost(maxBackoffMs)
        val raw = backoffBaseMs * backoffFactor.pow(failures)
        return raw.coerceAtMost(maxBackoffMs.toDouble()).toLong()
    }

    /** Clasifica un fallo por su código HTTP (null si no vino de HTTP). */
    fun failureKind(httpCode: Int?): RefreshFailureKind {
        return when (httpCode) {
            HTTP_TOO_MANY_REQUESTS -> RefreshFailureKind.RATE_LIMITED
            HTTP_UNAUTHORIZED, HTTP_FORBIDDEN -> RefreshFailureKind.AUTH
            else -> RefreshFailureKind.TRANSIENT
        }
    }

    /**
     * Espera tras un fallo clasificado: un 429 manda su Retry-After cuando llegó
     * (acotado igual); un fallo de auth no espera porque no se reintenta; el resto
     * usa el backoff exponencial con techo.
     */
    fun failureDelayMs(failures: Int, kind: RefreshFailureKind, retryAfterMs: Long?): Long {
        return when (kind) {
            RefreshFailureKind.RATE_LIMITED ->
                (retryAfterMs ?: backoffMs(failures)).coerceIn(0, maxBackoffMs)
            RefreshFailureKind.AUTH -> 0L
            RefreshFailureKind.TRANSIENT -> backoffMs(failures)
        }
    }

    /**
     * Un tracker con MÁS fallos consecutivos que el presupuesto queda EXHAUSTO: el
     * worker salta sus items pendientes y lo reporta en la notificación final.
     */
    fun isExhausted(consecutiveFailures: Int): Boolean = consecutiveFailures > retryBudgetPerTracker

    /**
     * Nuevo contador de fallos consecutivos tras un fallo de clase [kind]: un fallo
     * de AUTH agota el tracker de inmediato (reintentar sin sesión es inútil);
     * cualquier otro suma uno.
     */
    fun registerFailure(current: Int, kind: RefreshFailureKind): Int {
        return if (kind == RefreshFailureKind.AUTH) retryBudgetPerTracker + 1 else current + 1
    }

    companion object {
        /** Techo del backoff: ningún tracker espera más de 5 minutos entre items. */
        const val DEFAULT_MAX_BACKOFF_MS = 300_000L

        private const val HTTP_UNAUTHORIZED = 401
        private const val HTTP_FORBIDDEN = 403
        private const val HTTP_TOO_MANY_REQUESTS = 429
    }
}
