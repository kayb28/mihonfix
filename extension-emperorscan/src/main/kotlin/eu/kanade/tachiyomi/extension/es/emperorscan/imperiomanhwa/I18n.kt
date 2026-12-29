package eu.kanade.tachiyomi.extension.es.emperorscan.imperiomanhwa

import java.io.ByteArrayInputStream
import java.io.InputStreamReader
import java.util.Locale
import java.util.PropertyResourceBundle

/**
 * Tiny i18n helper backed by `assets/i18n/messages_<lang>.properties`.
 *
 * Ships `en` (fallback) and `es`. If the source language is anything else,
 * English is used so the filter/preference UI stays readable.
 *
 * Lookup order:
 *   1. active locale bundle (if it contains the key)
 *   2. English fallback bundle
 *   3. the key itself (never crash on a missing translation or bundle)
 */
class I18nBundle(
    private val classLoader: ClassLoader,
    languageTag: String,
    private val supportedTags: Set<String> = setOf("en", "es"),
) {
    // Accept full tags ("es-ES", "es_419") as well as bare languages.
    private val tag: String = languageTag
        .substringBefore('-')
        .substringBefore('_')
        .lowercase(Locale.ROOT)
        .takeIf { it in supportedTags } ?: "en"

    private val fallback: PropertyResourceBundle by lazy { load("en") }
    private val active: PropertyResourceBundle by lazy {
        if (tag == "en") fallback else load(tag)
    }

    private fun load(tag: String): PropertyResourceBundle = runCatching {
        val stream = classLoader.getResourceAsStream("assets/i18n/messages_$tag.properties")
            ?: return@runCatching emptyBundle()
        stream.use { PropertyResourceBundle(InputStreamReader(it, Charsets.UTF_8)) }
    }.getOrElse { emptyBundle() }

    private fun emptyBundle(): PropertyResourceBundle =
        PropertyResourceBundle(ByteArrayInputStream(ByteArray(0)))

    fun get(key: String): String = runCatching {
        active.takeIf { it.containsKey(key) }?.getString(key)
            ?: fallback.takeIf { it.containsKey(key) }?.getString(key)
            ?: key
    }.getOrDefault(key)
}
