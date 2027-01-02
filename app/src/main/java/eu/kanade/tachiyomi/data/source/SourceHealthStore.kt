package eu.kanade.tachiyomi.data.source

import dev.zacsweers.metro.AppScope
import dev.zacsweers.metro.Inject
import dev.zacsweers.metro.SingleIn
import eu.kanade.tachiyomi.network.HttpException
import fork.core.source.HealthClassification
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import tachiyomi.core.common.preference.Preference
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.core.common.preference.getAndSet
import tachiyomi.domain.source.model.SourceNotInstalledException
import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlin.time.Clock

/** A summary of the most recent observed operation, not a promise of current availability. */
enum class SourceHealthStatus {
    AVAILABLE,
    NETWORK_ERROR,
    NEEDS_VERIFICATION,
    SOURCE_ERROR,
}

data class SourceHealthRecord(
    val sourceId: Long,
    val status: SourceHealthStatus,
    val checkedAt: Long,
    val lastSuccessAt: Long? = null,
    val lastErrorAt: Long? = null,
) {
    fun serialize(): String = "$sourceId|${status.name}|$checkedAt|${lastSuccessAt ?: -1}|${lastErrorAt ?: -1}"

    companion object {
        fun deserialize(value: String): SourceHealthRecord? {
            val parts = value.split('|', limit = 5)
            if (parts.size !in setOf(3, 5)) return null
            val sourceId = parts[0].toLongOrNull() ?: return null
            val checkedAt = parts[2].toLongOrNull() ?: return null
            val status = runCatching { SourceHealthStatus.valueOf(parts[1]) }.getOrNull() ?: return null
            val lastSuccessAt = parts.getOrNull(3)?.toLongOrNull()?.takeIf { it >= 0 }
                ?: checkedAt.takeIf { status == SourceHealthStatus.AVAILABLE }
            val lastErrorAt = parts.getOrNull(4)?.toLongOrNull()?.takeIf { it >= 0 }
                ?: checkedAt.takeIf { status != SourceHealthStatus.AVAILABLE }
            return SourceHealthRecord(sourceId, status, checkedAt, lastSuccessAt, lastErrorAt)
        }
    }
}

/** Per-source statistics of the last completed full library update pass. */
data class SourceUpdateStat(
    val sourceId: Long,
    val attempted: Int,
    val failures: Int,
    val durationMs: Long,
) {
    fun serialize(): String = "$sourceId|$attempted|$failures|$durationMs"

    companion object {
        fun deserialize(value: String): SourceUpdateStat? {
            val parts = value.split('|')
            if (parts.size != 4) return null
            val sourceId = parts[0].toLongOrNull() ?: return null
            val attempted = parts[1].toIntOrNull() ?: return null
            val failures = parts[2].toIntOrNull() ?: return null
            val durationMs = parts[3].toLongOrNull() ?: return null
            return SourceUpdateStat(sourceId, attempted, failures, durationMs)
        }
    }
}

@Inject
@SingleIn(AppScope::class)
class SourceHealthStore(preferenceStore: PreferenceStore) {
    val records: Preference<Set<SourceHealthRecord>> = preferenceStore.getObjectSetFromStringSet(
        key = "source_health_last_observed",
        defaultValue = emptySet(),
        serializer = SourceHealthRecord::serialize,
        deserializer = SourceHealthRecord::deserialize,
    )

    val lastPassUpdateStats: Preference<Set<SourceUpdateStat>> = preferenceStore.getObjectSetFromStringSet(
        key = "source_health_last_pass_update_stats",
        defaultValue = emptySet(),
        serializer = SourceUpdateStat::serialize,
        deserializer = SourceUpdateStat::deserialize,
    )

    private val mutex = Mutex()

    private companion object {
        /** Cap for [lastPassUpdateStats]: the same 500 cap [HealthClassification.prune] applies to [records]. */
        const val MAX_UPDATE_STATS = 500
    }

    fun latest(sourceId: Long): SourceHealthRecord? = records.get().firstOrNull { it.sourceId == sourceId }

    suspend fun recordUpdateStat(stat: SourceUpdateStat) {
        mutex.withLock {
            lastPassUpdateStats.getAndSet { current ->
                // A29-16: prune like `records` (HealthClassification.prune caps at
                // 500). SourceUpdateStat carries no timestamp, so age pruning is
                // impossible; the equivalent simple bound is the same 500 cap,
                // always keeping the stat just written. Without it the set grew
                // one entry per historical sourceId, persisted and write-only.
                val next = current.filterNot { it.sourceId == stat.sourceId } + stat
                if (next.size <= MAX_UPDATE_STATS) {
                    next.toSet()
                } else {
                    ((next - stat).take(MAX_UPDATE_STATS - 1) + stat).toSet()
                }
            }
        }
    }

    suspend fun recordSuccess(sourceId: Long) {
        record(sourceId, SourceHealthStatus.AVAILABLE)
    }

    suspend fun recordFailure(sourceId: Long, error: Throwable) {
        record(sourceId, statusFor(error))
    }

    suspend fun recordNeedsVerification(sourceId: Long) {
        record(sourceId, SourceHealthStatus.NEEDS_VERIFICATION)
    }

    private suspend fun record(sourceId: Long, status: SourceHealthStatus) {
        mutex.withLock {
            records.getAndSet { current ->
                val previous = current.firstOrNull { it.sourceId == sourceId }
                val now = Clock.System.now().toEpochMilliseconds()
                val record = SourceHealthRecord(
                    sourceId = sourceId,
                    status = status,
                    checkedAt = now,
                    lastSuccessAt = if (status == SourceHealthStatus.AVAILABLE) now else previous?.lastSuccessAt,
                    lastErrorAt = if (status == SourceHealthStatus.AVAILABLE) previous?.lastErrorAt else now,
                )
                HealthClassification.prune(
                    current.filterNot {
                        it.sourceId == sourceId
                    } + record,
                    { it.checkedAt },
                    now,
                ).toSet()
            }
        }
    }

    private fun statusFor(error: Throwable): SourceHealthStatus {
        val causeChain = HealthClassification.causeChain(error)
        val httpCode = causeChain.filterIsInstance<HttpException>().firstOrNull()?.code
        return when (
            HealthClassification.classify(
                httpCode = httpCode,
                notInstalled = causeChain.any { it is SourceNotInstalledException },
                network = causeChain.any {
                    it is UnknownHostException || it is SocketTimeoutException || it is IOException
                },
            )
        ) {
            HealthClassification.Kind.AVAILABLE -> SourceHealthStatus.AVAILABLE
            HealthClassification.Kind.NETWORK_ERROR -> SourceHealthStatus.NETWORK_ERROR
            HealthClassification.Kind.NEEDS_VERIFICATION -> SourceHealthStatus.NEEDS_VERIFICATION
            HealthClassification.Kind.SOURCE_ERROR -> SourceHealthStatus.SOURCE_ERROR
        }
    }
}
