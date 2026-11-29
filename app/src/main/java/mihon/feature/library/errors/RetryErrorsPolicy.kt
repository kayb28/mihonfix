package mihon.feature.library.errors

/**
 * Pure decision layer for the "Reintentar títulos con error" button (PROMPT 9, T-B).
 * The Compose wiring lives in UpdateErrorsScreen/ViewModel; this object plans what one
 * press does: retry exactly the error IDs snapshotted at press time, one batch, disabled
 * while it runs, refreshed from the store when it ends.

 * 5.5 by construction: the policy is inert (no store calls), so the calm pass (B3),
 * RepairOutcomePolicy and CalmPass are untouched.
 */
object RetryErrorsPolicy {

    /** The store seams this feature is allowed to use (audited facts, T-B). */
    val SEAMS: List<String> = listOf(
        "getErrorMangaIds", // snapshot at press time
        "UpdateMangaFromRemote", // one call per id (success self-cleans via removeErrorsForManga)
        "errorsFlow", // the screen refreshes from the store flow, not from ad-hoc state
    )

    /** 5.1: the button is visible only when the error list has at least one row. */
    fun buttonVisible(errorCount: Int): Boolean = errorCount > 0

    /** One retry pass: the snapshot of error manga IDs fixed at press time. */
    data class Pass(
        val targetIds: Set<Long>,
        val running: Boolean,
    )

    /** 5.2: begin a pass from the pressed snapshot; null if a pass already runs (5.4)
     * or the scope is empty (T-X5: nothing visible to retry — no pass, no 0/0/0 summary). */
    fun beginPass(snapshot: Set<Long>, pass: Pass? = null): Pass? {
        if (snapshot.isEmpty()) return null
        if (pass?.running == true) return null
        return Pass(targetIds = snapshot, running = true)
    }

    /** A fresh failure for a retried manga (its row stays with the new message). */
    data class FreshError(val message: String)

    /** What the UI must do once per-manga results are in. */
    data class PassOutcome(
        val needsStoreRefresh: Boolean,
        val remainingIds: Set<Long>,
        val isEmptyState: Boolean,
    )

    /** 5.3: fold per-manga results — success rows already left via the store; failures stay. */
    fun applyResults(pass: Pass, results: Map<Long, FreshError?>): PassOutcome {
        val remaining = results.filterValues { it != null }.keys.toSet()
        return PassOutcome(
            needsStoreRefresh = true,
            remainingIds = remaining,
            isEmptyState = remaining.isEmpty(),
        )
    }

    // ---------------------------------------------------- T-C (PROMPT 12)
    // GREEN state: the pass is scoped to exactly the list shown on screen, and every
    // pass ends with a count summary («N reintentados: M bien, K siguen fallando»).

    /**
     * T-C (2): the batch retries exactly the set visible on screen. The store can hold
     * errors for titles that are not on the list (non-favorites, titles removed from the
     * library): retrying those produces no visible effect, so they are excluded — the
     * scope is the intersection store ∩ visible (the visible list is always a subset of
     * the store, so this is the visible set itself).
     */
    fun passScope(storeIds: Set<Long>, visibleIds: Set<Long>): Set<Long> =
        visibleIds.filterTo(mutableSetOf()) { it in storeIds }

    /**
     * T-X5: whether the retry button shows. The decision uses the VISIBLE scope — the
     * same store ∩ visible intersection that scopes the batch — not the raw store: an
     * error list full of titles that are not on screen must not keep the button there.
     */
    fun retryButtonVisible(storeIds: Set<Long>, visibleIds: Set<Long>): Boolean =
        passScope(storeIds, visibleIds).isNotEmpty()

    /**
     * T-X1: maps the REAL failure of one retried manga to a FreshError.
     * `UpdateMangaFromRemote` never throws — it captures its exceptions and returns
     * `Result.failure` — so the failure travels as the returned `Result`'s exception,
     * not as a thrown one. The ViewModel unwraps it (with a try/catch guard in case an
     * implementation ever does throw) and hands it here: a real failure becomes a
     * FreshError («sigue fallando»), a success stays null («ok»).
     */
    fun freshErrorOf(failure: Throwable?): FreshError? = failure?.let {
        FreshError(message = it.message ?: "Error")
    }

    /** T-C (3): end-of-pass counts for the «N reintentados…» notice. */
    data class PassSummary(
        val retried: Int,
        val ok: Int,
        val stillFailing: Int,
    )

    /**
     * T-C (3+4), T-X4: fold the per-manga outcomes into the notice counts. The count
     * covers the WHOLE batch ([Pass.targetIds]), not just the ids that reached [results]:
     * an id absent from [results] was skipped (manga not in DB, `getManga` returned null)
     * and counts as still failing — never as a success, never as a missing row.
     * - [PassSummary.retried]: the size of the pressed batch (attempted or skipped).
     * - [PassSummary.ok]: updates that really succeeded (null FreshError in [results]).
     * - [PassSummary.stillFailing]: failed updates plus skipped ids of the same batch.
     * Successes (null FreshError) already left the list via the store's self-clean;
     * failures stay.
     */
    fun summarize(pass: Pass, results: Map<Long, FreshError?>): PassSummary {
        val retried = pass.targetIds.size
        val ok = results.values.count { it == null }
        return PassSummary(
            retried = retried,
            ok = ok,
            stillFailing = retried - ok,
        )
    }

    /**
     * T-X6: the identity the screen uses to key the end-of-pass notice effect. RED state:
     * this seam encodes the CURRENT behavior — the notice is keyed by the rendered text /
     * value content of the summary, so two consecutive passes with the SAME numbers
     * collapse into one notice and the second is lost. The green fix keys on the
     * monotonic identity (seq) of the summary event.
     */
    fun summaryIdentity(seq: Long, summary: PassSummary): Long = summary.hashCode().toLong()

    /** 5.4: the button is enabled only when no pass is running. */
    fun buttonEnabled(pass: Pass?): Boolean = pass?.running != true

    /** 5.4: a finished pass frees the button for the next press. */
    fun completePass(pass: Pass): Pass? = pass.copy(running = false)
}

/** Whether [id] belongs to this pass's fixed scope. */
fun RetryErrorsPolicy.Pass.targets(id: Long): Boolean = id in targetIds

/** The pass never covers the whole library or a category — only its snapshot. */
val RetryErrorsPolicy.Pass.isWholeLibrary: Boolean get() = false
