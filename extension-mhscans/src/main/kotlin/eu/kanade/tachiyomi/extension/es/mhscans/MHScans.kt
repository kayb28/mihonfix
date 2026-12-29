package eu.kanade.tachiyomi.extension.es.mhscans

import android.content.Context
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.Filter
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.model.SManga.Companion.CANCELLED
import eu.kanade.tachiyomi.source.model.SManga.Companion.COMPLETED
import eu.kanade.tachiyomi.source.model.SManga.Companion.ONGOING
import eu.kanade.tachiyomi.source.model.SManga.Companion.ON_HIATUS
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import org.jsoup.nodes.Element
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.IOException
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.ZonedDateTime
import java.time.temporal.ChronoUnit
import java.util.Locale

/**
 * MHScans — Spanish scanlator site.
 *
 * The site is a custom Astro + Tailwind build (not WordPress/MangaThemesia), so this source
 * uses hand-picked selectors instead of any standard theme helper. Reconstructed from the
 * previously shipped APK (Tachiyomi: MHScans v1.6.71) by decompilation, then re-verified
 * against the live site so the same selectors still resolve.
 *
 * [versionId] is 2 — that's what the v1.6.71 APK used, and generateId hashes "mhscans/es/2"
 * into source id 9008444898589746680. Keeping it means the user's library entries, categories
 * and read state survive the upgrade untouched; a different id would look like a brand-new
 * source and orphan everything.
 *
 * Domain: the shipped default (https://mhscans.com) stopped resolving, which
 * left the extension 100% dead with no way to point it elsewhere. No mirror
 * is known, so none is invented: the domain is a user preference (source
 * settings) with the dead default as fallback, and parse failures say so
 * instead of returning silent empties. Stored urls are slugs, so pointing
 * the preference at a future mirror revives the library as-is. The manifest
 * deep-link hosts cannot follow the preference (intent filters are static).
 *
 * URL layout:
 *  - Library / search:  /library?q=<query>&sort=<latest|updated|views|rating|title>&type=<t>&status=<s>&genre=<g>&page=<n>
 *  - Manga detail:      /comics/<slug>
 *  - Chapter reader:    /leer/<shortId>
 *
 * Selectors (verified against live HTML when the domain resolved):
 *  - Manga card in library:  div.lib-grid > a[href^=/comics/]
 *  - Card title / cover:     p (first) / img (src, data-src, data-original, srcset)
 *  - Detail title:           .comic-hero h1
 *  - Detail cover:           .comic-hero__cover img
 *  - Detail description:     #comic-description
 *  - Genres:                 .comic-chips li
 *  - Status:                 .comic-meta__status
 *  - Chapter link:           a[href^=/leer/][data-chapter-num]
 *  - Chapter title / date:   [data-cl-title] / [data-cl-title] + div > span
 *  - Reader page:            img.page-img (data-src/data-original/srcset/src)
 */
class MHScans : HttpSource(), ConfigurableSource {

    override val name = "MHScans"

    override val lang = "es"

    override val supportsLatest = true

    // v1.6.71's id: generateId(name, lang, versionId) on "mhscans/es/2".
    override val versionId: Int = 2

    /**
     * Source-scoped preferences via Injekt directly (the host's
     * `sourcePreferences()` facade can be stripped by R8 — see the
     * EmperorScan extension). File name matches the host settings screen.
     */
    private val preferences by lazy {
        Injekt.get<Context>().getSharedPreferences("source_$id", Context.MODE_PRIVATE)
    }

    /**
     * Effective base URL: the user's domain override when it is a valid
     * https origin, otherwise the shipped (currently dead) default.
     */
    override val baseUrl: String
        get() = preferences.getString(KEY_BASE_URL, null)
            ?.let(::normalizeBaseUrl)
            ?: DEFAULT_BASE_URL

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        EditTextPreference(screen.context).apply {
            key = KEY_BASE_URL
            title = "Dominio del sitio"
            summary = "mhscans.com dejó de resolver; escribe el dominio espejo si el sitio se mueve. " +
                "Actual: $baseUrl"
            dialogTitle = "Dominio del sitio"
            setDefaultValue(DEFAULT_BASE_URL)
            setOnPreferenceChangeListener { _, newValue ->
                val raw = (newValue as? String)?.trim().orEmpty()
                raw.isEmpty() || normalizeBaseUrl(raw) != null
            }
            screen.addPreference(this)
        }
    }

    /** `https://host[:port]` with no path/query/fragment, or null. */
    private fun normalizeBaseUrl(raw: String): String? {
        val url = raw.trim().trimEnd('/').toHttpUrlOrNull() ?: return null
        if (url.scheme != "https" || url.username.isNotEmpty() || url.password.isNotEmpty()) return null
        if (url.encodedPath != "/" && url.encodedPath.isNotEmpty()) return null
        if (url.query != null || url.fragment != null) return null
        return url.newBuilder().encodedPath("/").build().toString().trimEnd('/')
    }

    // The host app's client (network.client) already carries the Cloudflare/soup interceptors
    // and cookie jar; only the Referer needs adding per request via headersBuilder.

    override fun headersBuilder() = super.headersBuilder()
        .add("Referer", "$baseUrl/")

    /**
     * Stored urls are path ids ("<slug>" for manga, "<shortId>" for chapters), NOT paths —
     * the base HttpSource's default requests would build "https://mhscans.com<slug>" and fail.
     * Both the new getMangaUrl/getChapterUrl entry points and the legacy *Request overrides
     * are wired here so every flow (browse, details, updates, migration) hits real URLs.
     * Slugs are encoded so a stored value with spaces or slashes cannot break
     * out of its path segment.
     */
    override fun getMangaUrl(manga: SManga): String =
        baseUrlHttp().newBuilder().addPathSegment("comics").addPathSegment(manga.url).build().toString()

    override fun getChapterUrl(chapter: SChapter): String =
        baseUrlHttp().newBuilder().addPathSegment("leer").addPathSegment(chapter.url).build().toString()

    private fun baseUrlHttp(): HttpUrl = baseUrl.toHttpUrlOrNull()
        ?: throw IOException("Invalid baseUrl: $baseUrl")

    private fun get(url: HttpUrl): Request = Request.Builder()
        .url(url)
        // headers is cached by HttpSource; refresh Referer so a domain
        // override takes effect without recreating the source.
        .headers(headers.newBuilder().set("Referer", "$baseUrl/").build())
        .build()

    override fun mangaDetailsRequest(manga: SManga): Request =
        get(getMangaUrl(manga).toHttpUrl())

    override fun chapterListRequest(manga: SManga): Request =
        get(getMangaUrl(manga).toHttpUrl())

    override fun pageListRequest(chapter: SChapter): Request =
        get(getChapterUrl(chapter).toHttpUrl())

    // ---- Popular / Latest ----

    override fun popularMangaRequest(page: Int): Request =
        searchMangaRequest(page, "", FilterList(SortFilter("views")))

    override fun popularMangaParse(response: Response): MangasPage =
        searchMangaParse(response)

    override fun latestUpdatesRequest(page: Int): Request =
        searchMangaRequest(page, "", FilterList(SortFilter("updated")))

    override fun latestUpdatesParse(response: Response): MangasPage =
        searchMangaParse(response)

    // ---- Search ----

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val url = baseUrlHttp().newBuilder()
            .addPathSegment("library")
            .apply {
                if (query.isNotBlank()) addQueryParameter("q", query)
                filters.filterIsInstance<SortFilter>().firstOrNull()?.let { f ->
                    val sort = f.selectedValue()
                    if (sort.isNotEmpty()) addQueryParameter("sort", sort)
                }
                filters.filterIsInstance<TypeFilter>().firstOrNull()?.let { f ->
                    val type = f.selectedValue()
                    if (type.isNotEmpty()) addQueryParameter("type", type)
                }
                filters.filterIsInstance<StatusFilter>().firstOrNull()?.let { f ->
                    val status = f.selectedValue()
                    if (status.isNotEmpty()) addQueryParameter("status", status)
                }
                filters.filterIsInstance<GenreFilter>().firstOrNull()?.let { f ->
                    val genre = f.selectedValue()
                    if (genre.isNotEmpty()) addQueryParameter("genre", genre)
                }
                addQueryParameter("page", page.toString())
            }
            .build()
        return get(url)
    }

    /** Selected filter value with the state clamped to the option range. */
    private fun Filter.Select<Pair<String, String>>.selectedValue(): String =
        values.getOrNull(state.coerceIn(values.indices))?.second.orEmpty()

    /**
     * Slug after a known path segment (`/comics/<slug>`, `/leer/<id>`),
     * tolerating a locale prefix (`/es/comics/<slug>`). Null when the shape
     * is not there — never an index crash, never the segment name itself.
     */
    private fun slugAfter(url: HttpUrl?, segment: String): String? {
        val segments = url?.pathSegments ?: return null
        val index = segments.indexOf(segment)
        if (index < 0) return null
        return segments.getOrNull(index + 1)?.trim()?.takeIf { it.isNotEmpty() }
    }

    private fun unexpectedPage(what: String): IOException = IOException(
        "MHScans: no se reconoció la página de $what en ${baseUrlHttp().host}. " +
            "El dominio puede haberse movido: ajusta el dominio en los ajustes de la fuente.",
    )

    override fun searchMangaParse(response: Response): MangasPage {
        val document = response.asJsoup()
        // A missing grid means interstitial / parked domain / redesign —
        // fail loudly instead of "0 results". An empty grid is a legit
        // empty result.
        if (document.selectFirst("div.lib-grid") == null) throw unexpectedPage("biblioteca")
        val cards = document.select("div.lib-grid > a[href^=/comics/]")
            .filterNot { card ->
                // Skip novel entries — the site mixes novels and comics in
                // the same grid, and this source is comics-only (the type
                // filter therefore does not offer "Novel").
                card.select("span, div").any { el ->
                    el.ownText().trim().lowercase(Locale.ROOT) in NOVEL_LABELS
                }
            }
        val mangas = cards.mapNotNull { card ->
            val slug = slugAfter(card.absUrl("href").toHttpUrlOrNull(), "comics")
                ?: return@mapNotNull null
            val title = card.selectFirst("p")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: card.selectFirst("[data-cl-title]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: card.text().lineSequence().firstOrNull()?.trim()?.takeIf { it.isNotEmpty() }
                ?: return@mapNotNull null
            SManga.create().apply {
                url = slug
                this.title = title
                thumbnail_url = card.selectFirst("img")?.let(::imageUrlOf)
            }
        }.distinctBy { it.url }
        val hasNext = document.select("nav.lib-pagination a").any { link ->
            val label = (link.attr("aria-label") + " " + link.text()).trim().lowercase(Locale.ROOT)
            link.attr("rel").equals("next", ignoreCase = true) ||
                label.contains("siguiente") || label == "next" || label == "»" || label == "›"
        }
        return MangasPage(mangas, hasNext)
    }

    /** Lazy-loading aware image URL: data-src / data-original / srcset / src. */
    private fun imageUrlOf(img: Element): String? {
        for (attr in listOf("abs:data-src", "abs:data-original", "abs:src")) {
            img.attr(attr).trim().takeIf { it.isNotEmpty() }?.let { return it }
        }
        // Raw srcset (abs: would mangle the whole candidate list as one
        // URL); the chosen candidate is resolved against the site origin.
        val srcset = img.attr("srcset").trim()
        if (srcset.isNotEmpty()) {
            // Widest candidate; URLs may contain commas, so match
            // `<url> <width>w` instead of splitting on ", ".
            val candidates = SRCSET_REGEX.findAll(srcset).map { match ->
                match.groupValues[1] to (match.groupValues[2].toDoubleOrNull() ?: 0.0)
            }.toList()
            val chosen = if (candidates.isNotEmpty()) {
                candidates.maxByOrNull { it.second }?.first
            } else {
                srcset.substringBefore(' ').substringBefore(',').takeIf { it.isNotEmpty() }
            }
            return chosen?.let { baseUrlHttp().resolve(it)?.toString() }
        }
        return null
    }

    // ---- Manga details ----

    override fun mangaDetailsParse(response: Response): SManga {
        val document = response.asJsoup()
        val title = document.selectFirst(".comic-hero h1")?.text()?.trim().orEmpty()
        // An empty title would overwrite the good one on refresh; a page
        // without the hero is not a ficha at all.
        if (title.isEmpty()) throw unexpectedPage("detalle")
        val slug = slugAfter(response.request.url, "comics")
            ?: throw unexpectedPage("detalle")
        return SManga.create().apply {
            url = slug
            this.title = title
            thumbnail_url = document.selectFirst(".comic-hero__cover img")?.let(::imageUrlOf)
            description = document.selectFirst("#comic-description")?.text()?.trim()
                ?.takeIf { it.isNotEmpty() }
            // Commas inside a chip would split into phantom genres in the
            // host, which stores genres comma-joined.
            genre = document.select(".comic-chips li")
                .map { it.text().replace(',', ' ').trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }
            status = document.selectFirst(".comic-meta__status")?.text()
                ?.trim()
                ?.lowercase(Locale.ROOT)
                ?.let(::parseStatus)
                ?: SManga.UNKNOWN
            initialized = true
        }
    }

    private fun parseStatus(text: String): Int = when (text) {
        // "en curso" matches the status filter's own label.
        "en emisión", "en curso", "ongoing", "emisión", "emision" -> ONGOING
        "completado", "finalizado", "completed" -> COMPLETED
        "en hiato", "en pausa", "hiatus" -> ON_HIATUS
        "cancelado", "cancelled", "canceled" -> CANCELLED
        else -> SManga.UNKNOWN
    }

    // ---- Chapter list ----

    override fun chapterListParse(response: Response): List<SChapter> {
        val document = response.asJsoup()
        if (document.selectFirst(".comic-hero h1") == null) throw unexpectedPage("capítulos")
        return document.select("a[href^=/leer/][data-chapter-num]").mapNotNull { element ->
            val slug = slugAfter(element.absUrl("href").toHttpUrlOrNull(), "leer")
                ?: return@mapNotNull null
            val number = element.attr("data-chapter-num").toFloatOrNull()
            val name = element.selectFirst("[data-cl-title]")?.text()?.trim()?.takeIf { it.isNotEmpty() }
                ?: number?.let { "Capítulo ${formatChapterNumber(it)}" }
                ?: return@mapNotNull null
            SChapter.create().apply {
                url = slug
                this.name = name
                chapter_number = number
                    ?: CHAPTER_NUMBER_REGEX.find(name)?.groupValues?.get(1)?.toFloatOrNull()
                    ?: -1f
                date_upload = element.selectFirst("[data-cl-title] + div > span")
                    ?.text()
                    ?.let(::parseDate)
                    ?: 0L
            }
        }.distinctBy { it.url }
    }

    private fun formatChapterNumber(number: Float): String =
        if (number % 1f == 0f) number.toInt().toString() else number.toString()

    private val relativeDateRegex = Regex("""hace\s+(\d+)\s+(\p{L}+)""")
    private val absoluteDateRegex = Regex("""(\d{1,2})[/-](\d{1,2})[/-](\d{4})""")
    private val namedDateRegex = Regex("""(\d{1,2})\s+(?:de\s+)?(\p{L}+)\.?\s+(?:de\s+)?(\d{4})""")

    /**
     * Parses the dates the site shows: relative ("hace 2 sem", "ayer",
     * "hoy") and absolute ("12/03/2025", "12 mar 2025"). Anchored to the
     * current time for relative dates, so the timestamp drifts slightly on
     * each refresh — acceptable for a scanlator source.
     */
    private fun parseDate(text: String): Long {
        val normalized = text.trim().lowercase(Locale.ROOT)
        when {
            normalized == "hoy" -> return System.currentTimeMillis()
            normalized == "ayer" ->
                return ZonedDateTime.now().minusDays(1).toInstant().toEpochMilli()
        }
        absoluteDateRegex.find(normalized)?.let { match ->
            val (day, month, year) = match.destructured
            return epochMilli(year.toIntOrNull(), month.toIntOrNull(), day.toIntOrNull())
        }
        namedDateRegex.find(normalized)?.let { match ->
            val month = MONTHS[match.groupValues[2].take(3)]
            return epochMilli(match.groupValues[3].toIntOrNull(), month, match.groupValues[1].toIntOrNull())
        }
        val match = relativeDateRegex.find(normalized) ?: return 0L
        val amount = match.groupValues[1].toLongOrNull()?.takeIf { it in 0..100_000 } ?: return 0L
        val unit = match.groupValues[2]
        val chronoUnit = when {
            unit.startsWith("min") -> ChronoUnit.MINUTES
            unit.startsWith("h") -> ChronoUnit.HOURS
            unit.startsWith("d") -> ChronoUnit.DAYS
            unit.startsWith("sem") -> ChronoUnit.WEEKS
            unit.startsWith("mes") -> ChronoUnit.MONTHS
            unit.startsWith("a") -> ChronoUnit.YEARS
            else -> return 0L
        }
        return ZonedDateTime.now().minus(amount, chronoUnit).toInstant().toEpochMilli()
    }

    private fun epochMilli(year: Int?, month: Int?, day: Int?): Long {
        if (year == null || month == null || day == null) return 0L
        return runCatching {
            LocalDate.of(year, month, day).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }.getOrDefault(0L)
    }

    // ---- Pages ----

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        val urls = document.select("img.page-img")
            .mapNotNull { img -> imageUrlOf(img) }
            .distinct()
        if (urls.isEmpty()) throw unexpectedPage("lector")
        return urls.mapIndexed { index, url -> Page(index, imageUrl = url) }
    }

    override fun imageRequest(page: Page): Request =
        super.imageRequest(page).newBuilder()
            .header("Referer", "$baseUrl/")
            .build()

    override fun imageUrlParse(response: Response): String = ""

    // ---- Filters ----

    /**
     * Sort filter matching the site's `/library?sort=` parameter. The "latest" option
     * corresponds to the site's "Más reciente" default; "views" drives Popular and "updated"
     * drives Latest.
     */
    private class SortFilter(defaultSelection: String) : Filter.Select<Pair<String, String>>(
        "Ordenar por",
        arrayOf(
            "Más reciente" to "latest",
            "Actualizado" to "updated",
            "Más visto" to "views",
            "Mejor valorado" to "rating",
            "A-Z" to "title",
        ),
        arrayOf("latest", "updated", "views", "rating", "title").indexOf(defaultSelection).coerceAtLeast(0),
    )

    /**
     * Type filter — the site splits the catalog by Manga / Manhwa / Manhua / Doujinshi /
     * Other. Driven by the `?type=` query parameter, distinct from `?genre=` (a thematic tag
     * set). "Novel" is deliberately absent: search drops novel cards, so
     * offering it only produced an empty page.
     */
    private class TypeFilter : Filter.Select<Pair<String, String>>(
        "Tipo",
        arrayOf(
            "Cualquiera" to "",
            "Manga" to "Manga",
            "Manhwa" to "Manhwa",
            "Manhua" to "Manhua",
            "Doujinshi" to "Doujinshi",
            "Otro" to "Other",
        ),
    )

    /**
     * Status filter — mirrors the `?status=` query parameter the site exposes on /library.
     */
    private class StatusFilter : Filter.Select<Pair<String, String>>(
        "Estado",
        arrayOf(
            "Cualquiera" to "",
            "En curso" to "Ongoing",
            "Completado" to "Completed",
            "En hiato" to "Hiatus",
            "Cancelado" to "Cancelled",
        ),
    )

    /**
     * Genre dropdown. The site exposes the available genres as `dd-opt` chips on /library; the
     * extension ships the fixed list observed on the live catalog so the filter is available
     * before the first network call (the v1.6.71 APK scraped it at runtime instead).
     */
    private class GenreFilter : Filter.Select<Pair<String, String>>(
        "Género",
        arrayOf(
            "Cualquiera" to "",
            "Acción" to "Acción",
            "Aventura" to "Aventura",
            "Artes Marciales" to "Artes Marciales",
            "Ciencia ficción" to "Ciencia ficción",
            "Comedia" to "Comedia",
            "Drama" to "Drama",
            "Fantasía" to "Fantasía",
            "Manhua" to "Manhua",
            "Manhwa" to "Manhwa",
            "Meian" to "Meian",
            "Recomendado" to "Recomendado",
            "Reencarnación" to "Reencarnación",
            "Shounen" to "Shounen",
            "Sistema" to "Sistema",
        ),
    )

    override fun getFilterList(): FilterList = FilterList(
        SortFilter("latest"),
        TypeFilter(),
        StatusFilter(),
        GenreFilter(),
    )

    companion object {
        const val KEY_BASE_URL = "baseUrlOverride"
        const val DEFAULT_BASE_URL = "https://mhscans.com"

        private val NOVEL_LABELS = setOf("novel", "novela", "novels", "novelas")
        private val SRCSET_REGEX = Regex("""([^\s,]+(?:,[^\s,]+)*)\s+(\d+(?:\.\d+)?)[wx]""")
        private val CHAPTER_NUMBER_REGEX = Regex("""(\d+(?:\.\d+)?)""")

        private val MONTHS: Map<String, Int> = mapOf(
            "ene" to 1, "feb" to 2, "mar" to 3, "abr" to 4, "may" to 5, "jun" to 6,
            "jul" to 7, "ago" to 8, "sep" to 9, "oct" to 10, "nov" to 11, "dic" to 12,
        )
    }
}
