package fork.core.search

/**
 * P6 «BÚSQUEDA: filtro de relevancia contra catálogos completos» (ORDEN CONSOLIDADA
 * ÚNICA, Prioridad 6): the pure decision — a result is relevant when the query's
 * SIGNIFICANT tokens appear in the title. This evidence branch holds the CURRENT
 * conduct (no filter: everything passes) so the contract tests land RED by behavior;
 * the fix lands them green on feat/search-filter.
 */
object SearchRelevancePolicy {

    /** Tokens shorter than this are stopwords ("de", "el", "un") — never deciding. */
    const val MIN_TOKEN_LENGTH = 3

    fun significantTokens(query: String): List<String> = emptyList()

    fun isRelevant(query: String, title: String): Boolean = true
}
