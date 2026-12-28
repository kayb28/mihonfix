package eu.kanade.tachiyomi.source

import eu.kanade.tachiyomi.source.model.SManga
import fork.core.source.FilterFailurePolicy

/**
 * Applies only IDs declared by the source; an empty or unsupported selection is a no-op.
 *
 * FIJO-248: filters fail CLOSED. An exploding filter is not "passes
 * everything": if the source cannot declare its options, the failure
 * propagates (the caller marks the source failed); if judging one item
 * throws, that item is excluded. Cancellation and grave VM errors
 * always propagate.
 */
fun Source.applyEnabledContentFilters(
    mangas: List<SManga>,
    selectedFilterIds: Set<String>,
): List<SManga> {
    val filterable = this as? ContentFilterableSource ?: return mangas
    if (selectedFilterIds.isEmpty()) return mangas

    val declaredIds = filterable.getContentFilterOptions()
        .asSequence()
        .map { it.id }
        .filter { it.isNotBlank() && '|' !in it }
        .toSet()
    val enabledIds = selectedFilterIds intersect declaredIds
    if (enabledIds.isEmpty()) return mangas
    return mangas.filter { manga ->
        try {
            filterable.includeInSearch(manga, enabledIds)
        } catch (e: Throwable) {
            // FIJO-248-02: linkage confined, cancellation/grave propagate.
            if (!FilterFailurePolicy.shouldConfine(e)) throw e
            false
        }
    }
}
