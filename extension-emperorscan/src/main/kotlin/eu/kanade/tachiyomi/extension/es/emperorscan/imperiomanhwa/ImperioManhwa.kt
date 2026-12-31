@file:Suppress("DEPRECATION") // Request/Parse API — matches :extension-mhscans and this fork's HttpSource
@file:OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)

package eu.kanade.tachiyomi.extension.es.emperorscan.imperiomanhwa

import android.content.Context
import android.os.Looper
import android.widget.Toast
import androidx.preference.EditTextPreference
import androidx.preference.PreferenceScreen
import androidx.preference.SwitchPreferenceCompat
import eu.kanade.tachiyomi.source.ConfigurableSource
import eu.kanade.tachiyomi.source.model.FilterList
import eu.kanade.tachiyomi.source.model.MangasPage
import eu.kanade.tachiyomi.source.model.Page
import eu.kanade.tachiyomi.source.model.SChapter
import eu.kanade.tachiyomi.source.model.SManga
import eu.kanade.tachiyomi.source.online.HttpSource
import eu.kanade.tachiyomi.util.asJsoup
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.encodeToJsonElement
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request
import okhttp3.Response
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File
import java.io.IOException
import java.time.Instant
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.Locale

/**
 * ImperioManhwa multisrc — Astro + Inertia-style site with a Cloudflare
 * Turnstile-gated reader.
 *
 * Every page is a thin HTML shell with a single
 * `<script data-page=app type="application/json">` payload. The payload is
 * an [InertiaPage] whose `props` vary by `component`:
 *
 * | component       | props        | used for                              |
 * |-----------------|--------------|---------------------------------------|
 * | `Home/…`        | HomeProps    | filter catalogs                       |
 * | `Manga/…`       | ListingProps | `/manga/`, `/buscar/?q=` listings     |
 * | `Series/…`      | SeriesProps  | `/manga/<slug>/` details + chapters   |
 * | `Reader/…`      | ReaderProps  | reader page (via WebView)             |
 * | `Reader/Locked` | (any)        | premium chapter (no pages)            |
 *
 * Series with more than one chapter page expose on-demand
 * `<mangaPath>/<chaptersPath>-N.json` endpoints (Astro pagination).
 *
 * Page lists are decrypted by the site's own reader module executed inside a
 * headless WebView ([WebViewReader]) with a `window.turnstile` shim.
 *
 * Audit block O hardening: every payload's `component` is checked against the
 * expected route before decoding (a login/challenge/error payload must fail
 * loudly, not parse as an empty listing), every fetched URL is resolved and
 * pinned to the site host over https, and the domain can be overridden from
 * the source settings if the site moves (the manifest deep-link hosts stay
 * the shipped ones — Android intent filters cannot follow a preference).
 */
abstract class ImperioManhwa(
    private val defaultBaseUrl: String,
    final override val lang: String,
    final override val name: String,
    /** Search path segment (Emperor Scan uses `"buscar"`). */
    private val searchPath: String,
    /**
     * Stable source identifier. MUST equal the id reported by the previously
     * installed APK (Emperor Scan: 4562754350961964148L) or Mihon treats the
     * install as a new source and orphans every library entry.
     */
    private val sourceId: Long,
) : HttpSource(), ConfigurableSource {

    override val id: Long get() = sourceId

    override val supportsLatest: Boolean = true

    /**
     * Effective base URL: the user's domain override when it is a valid
     * https origin, otherwise the shipped default. A stored value that no
     * longer validates falls back instead of breaking every request.
     */
    override val baseUrl: String
        get() = preferences.getString(KEY_BASE_URL, null)
            ?.let(::normalizeBaseUrl)
            ?: defaultBaseUrl

    // ──────────────────────────────────────────────────────────────────────
    // Headers / client
    // ──────────────────────────────────────────────────────────────────────

    override fun headersBuilder() = super.headersBuilder()
        .set("Referer", "$baseUrl/")
        .set("Accept-Language", "es,en;q=0.8")

    // ──────────────────────────────────────────────────────────────────────
    // i18n + user preferences
    // ──────────────────────────────────────────────────────────────────────

    private val i18n by lazy { I18nBundle(javaClass.classLoader!!, lang) }

    /**
     * Source-scoped preferences, obtained via Injekt instead of the
     * `sourcePreferences()` helper: that top-level function compiles into the
     * host's `ConfigurableSourceKt` file-facade, which R8 is free to strip or
     * merge away in release builds (it did — NoClassDefFoundError on the
     * user's installed app). The file name matches the one the host's source
     * settings screen binds ("source_$id"), so the toggle set from Settings
     * and this getter share the same state.
     */
    private val preferences by lazy {
        Injekt.get<Context>().getSharedPreferences("source_$id", Context.MODE_PRIVATE)
    }

    private val hideLockedChapters: Boolean
        get() = preferences.getBoolean(KEY_HIDE_LOCKED, true)

    override fun setupPreferenceScreen(screen: PreferenceScreen) {
        SwitchPreferenceCompat(screen.context).apply {
            key = KEY_HIDE_LOCKED
            title = i18n.get("hide_locked_title")
            summary = i18n.get("hide_locked_summary")
            setDefaultValue(true)
            setOnPreferenceChangeListener { _, _ ->
                Toast.makeText(screen.context, i18n.get("hide_locked_toast"), Toast.LENGTH_SHORT).show()
                true
            }
            screen.addPreference(this)
        }
        EditTextPreference(screen.context).apply {
            key = KEY_BASE_URL
            title = i18n.get("base_url_title")
            summary = i18n.get("base_url_summary") + " " + baseUrl
            dialogTitle = i18n.get("base_url_title")
            setDefaultValue(defaultBaseUrl)
            setOnPreferenceChangeListener { _, newValue ->
                val raw = (newValue as? String)?.trim().orEmpty()
                // Empty resets to the shipped domain; anything else must be
                // a bare https origin or the change is rejected in place.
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

    // ──────────────────────────────────────────────────────────────────────
    // Request helpers
    // ──────────────────────────────────────────────────────────────────────

    private fun get(url: HttpUrl): Request = Request.Builder()
        .url(url)
        // headers is cached by HttpSource; refresh Referer so a domain
        // override takes effect without recreating the source.
        .headers(headers.newBuilder().set("Referer", "$baseUrl/").build())
        .build()

    private fun baseUrlHttp(): HttpUrl = baseUrl.toHttpUrlOrNull()
        ?: throw IOException("Invalid baseUrl: $baseUrl")

    private fun isSiteHost(host: String): Boolean {
        val siteHost = baseUrlHttp().host
        return host == siteHost || host == "www.$siteHost"
    }

    /**
     * Resolves [raw] (relative, protocol-relative or absolute) against the
     * site origin and pins it to https on the site host. Anything else —
     * another host, a downgrade to http on a foreign host, embedded
     * credentials, garbage — is rejected instead of fetched with the
     * source's headers. An http URL on the site host itself is upgraded.
     */
    private fun resolveSiteUrl(raw: String): HttpUrl {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) throw IOException("Empty URL from site payload")
        val resolved = baseUrlHttp().resolve(trimmed)
            ?: throw IOException("Unresolvable URL from site payload: $trimmed")
        if (resolved.username.isNotEmpty() || resolved.password.isNotEmpty()) {
            throw IOException("URL with credentials rejected: ${resolved.host}")
        }
        if (!isSiteHost(resolved.host)) {
            throw IOException("Unexpected host in site payload: ${resolved.host}")
        }
        return if (resolved.scheme == "https") {
            resolved
        } else {
            resolved.newBuilder().scheme("https").build()
        }
    }

    /** Like [resolveSiteUrl] but subdomains are allowed (image CDNs); null instead of throwing. */
    private fun resolveImageUrl(raw: String?): String? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val resolved = baseUrlHttp().resolve(trimmed) ?: return null
        val siteHost = baseUrlHttp().host
        if (resolved.host != siteHost && !resolved.host.endsWith(".$siteHost")) return null
        val https = if (resolved.scheme == "https") resolved else resolved.newBuilder().scheme("https").build()
        return https.toString()
    }

    /** `/manga/` or `/manga/page/N/` plus the given filter query params. */
    private fun mangaListUrl(page: Int, queryParams: List<Pair<String, String>>): HttpUrl =
        baseUrlHttp().newBuilder()
            .addPathSegment("manga")
            .apply {
                if (page > 1) {
                    addPathSegment("page")
                    addPathSegment(page.toString())
                }
            }
            .addPathSegment("") // trailing slash — Astro expects it
            .apply { queryParams.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()

    /** `/buscar/?q=<query>&page=<N>` plus any active filter params. */
    private fun searchUrl(page: Int, query: String, queryParams: List<Pair<String, String>>): HttpUrl =
        baseUrlHttp().newBuilder()
            .addPathSegment(searchPath)
            .addPathSegment("") // trailing slash
            .addQueryParameter("q", query)
            .apply { if (page > 1) addQueryParameter("page", page.toString()) }
            .apply { queryParams.forEach { (k, v) -> addQueryParameter(k, v) } }
            .build()

    // ──────────────────────────────────────────────────────────────────────
    // Popular / Latest / Search — Request/Parse pairs
    // ──────────────────────────────────────────────────────────────────────

    override fun popularMangaRequest(page: Int): Request =
        get(mangaListUrl(page, listOf("orden" to "vistas")))

    override fun popularMangaParse(response: Response): MangasPage = parseListing(response)

    override fun latestUpdatesRequest(page: Int): Request =
        // Explicit "reciente": the bare /manga/ default is "vistas" (see
        // Filters.DEFAULT_SORT_INDEX), which made Latest duplicate Popular.
        get(mangaListUrl(page, listOf("orden" to "reciente")))

    override fun latestUpdatesParse(response: Response): MangasPage = parseListing(response)

    override fun searchMangaRequest(page: Int, query: String, filters: FilterList): Request {
        val trimmed = query.trim()

        // Pasted series URL → fetch it directly, but only on the site host
        // over https; searchMangaParse detects the Series component and
        // returns a single initialized entry.
        if (trimmed.startsWith("http://") || trimmed.startsWith("https://") || trimmed.startsWith("//")) {
            return get(resolveSiteUrl(trimmed))
        }

        return if (trimmed.isNotEmpty()) {
            // Filters ride along instead of being silently discarded while
            // the UI presents them as active.
            get(searchUrl(page, trimmed, Filters.collectQueryPairs(filters)))
        } else {
            get(mangaListUrl(page, Filters.collectQueryPairs(filters)))
        }
    }

    override fun searchMangaParse(response: Response): MangasPage {
        val (component, props) = parseInertiaPage(response)
        return when {
            component.startsWith("Series/") -> {
                val series = json.decodeFromJsonElement(SeriesProps.serializer(), props)
                MangasPage(listOf(series.series.toSManga(i18n)), false)
            }
            component.startsWith("Manga/") -> parseListingProps(props)
            else -> throw unexpectedComponent(component, response)
        }
    }

    private fun parseListing(response: Response): MangasPage {
        val (component, props) = parseInertiaPage(response)
        if (!component.startsWith("Manga/")) throw unexpectedComponent(component, response)
        return parseListingProps(props)
    }

    private fun unexpectedComponent(component: String, response: Response): IOException =
        IOException(
            "Unexpected page component '$component' from ${response.request.url.host} " +
                "(login, challenge or site change?)",
        )

    private fun parseListingProps(props: JsonElement): MangasPage {
        val listing = json.decodeFromJsonElement(ListingProps.serializer(), props)
        // Per-item decode: one malformed card must not sink the whole page,
        // and a card without a usable site URL/title is dropped, not kept
        // as a broken library entry.
        val mangas = listing.series.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(MangaDto.serializer(), element) }
                .getOrNull()
                ?.takeIf { it.title.isNotBlank() }
                ?.let { dto ->
                    val path = runCatching { resolveSiteUrl(dto.url).encodedPath }.getOrNull()
                        ?: return@let null
                    SManga.create().apply {
                        url = path
                        title = dto.title.trim()
                        thumbnail_url = resolveImageUrl(dto.cover)
                    }
                }
        }.distinctBy { it.url }
        // A blank `next` is the end; treating "" as another page looped
        // requests forever. The value itself is not followed: the host API
        // only hands us a page number, so /manga/page/N/ stays the contract.
        return MangasPage(mangas, !listing.pagination.next.isNullOrBlank())
    }

    // ──────────────────────────────────────────────────────────────────────
    // Details / Chapters
    // ──────────────────────────────────────────────────────────────────────

    override fun mangaDetailsRequest(manga: SManga): Request = get(resolveSiteUrl(manga.url))

    override fun mangaDetailsParse(response: Response): SManga =
        parseSeriesProps(response).series.toSManga(i18n)

    override fun chapterListRequest(manga: SManga): Request = get(resolveSiteUrl(manga.url))

    override fun chapterListParse(response: Response): List<SChapter> {
        val props = parseSeriesProps(response)
        val inline = decodeChapters(props.chapters)
        val allChapters = if (props.pagination.last > 1) {
            inline + fetchRemainingChapters(props)
        } else {
            inline
        }.distinctBy { it.slug }
        val filtered = if (hideLockedChapters) allChapters.filter { !it.locked } else allChapters

        // Anchor altDate years to the most recent ISO date in the whole
        // list (not whichever was seen last while mapping).
        val reference = filtered.mapNotNull { it.isoDate?.let(::parseIsoDate) }.maxOrNull()
        return filtered.mapNotNull { dto -> dto.toSChapter(props.series.url, reference) }
    }

    private fun decodeChapters(elements: List<JsonElement>): List<ChapterDto> =
        elements.mapNotNull { element ->
            runCatching { json.decodeFromJsonElement(ChapterDto.serializer(), element) }.getOrNull()
        }

    /** Fetches chapter pages 2..N synchronously (runs on a background thread). */
    private fun fetchRemainingChapters(props: SeriesProps): List<ChapterDto> {
        val last = props.pagination.last
        if (last > MAX_CHAPTER_PAGES) {
            throw IOException("Chapter pagination claims $last pages; refusing to fetch them all")
        }
        // paths.chapters must be a plain relative fragment: an absolute URL
        // would send the source headers to another host.
        val fragment = props.paths.chapters.trim().trim('/')
        if (fragment.isEmpty() || fragment.contains("://") || fragment.startsWith("//") ||
            fragment.split('/').any { it == ".." || it.isBlank() }
        ) {
            throw IOException("Unexpected chapters path fragment: ${props.paths.chapters}")
        }
        val mangaPath = resolveSiteUrl(props.series.url).encodedPath.trimEnd('/') + "/"
        val mangaPathUrl = resolveSiteUrl(mangaPath)

        val out = ArrayList<ChapterDto>()
        for (n in 2..last) {
            val pageUrl = mangaPathUrl.resolve("$fragment-$n.json")
                ?: throw IOException("Cannot resolve chapter page URL for n=$n")
            if (!isSiteHost(pageUrl.host) || pageUrl.scheme != "https") {
                throw IOException("Chapter page URL left the site host: ${pageUrl.host}")
            }
            client.newCall(get(pageUrl)).execute().use { response ->
                if (!response.isSuccessful) throw IOException("HTTP ${response.code} fetching $pageUrl")
                val body = response.body.string()
                val items = json.decodeFromString(ChapterListDto.serializer(), body).items
                out += decodeChapters(items)
            }
        }
        return out
    }

    private fun parseSeriesProps(response: Response): SeriesProps {
        val (component, props) = parseInertiaPage(response)
        if (!component.startsWith("Series/")) throw unexpectedComponent(component, response)
        return json.decodeFromJsonElement(SeriesProps.serializer(), props)
    }

    private fun SeriesDto.toSManga(i18n: I18nBundle): SManga {
        if (title.isBlank()) throw IOException("Series payload without a title")
        val path = resolveSiteUrl(url).encodedPath
        return SManga.create().apply {
            url = path
            title = this@toSManga.title.trim()
            thumbnail_url = resolveImageUrl(cover)
            author = authors.map { it.trim() }.filter { it.isNotEmpty() }
                .takeIf { it.isNotEmpty() }?.joinToString(", ")
            artist = artists.map { it.trim() }.filter { it.isNotEmpty() }
                .takeIf { it.isNotEmpty() }?.joinToString(", ")
            description = buildString {
                synopsis?.takeIf { it.isNotBlank() }?.let { append(it) }
                if (altNames.isNotEmpty()) {
                    if (isNotEmpty()) append("\n\n")
                    append(i18n.get("alt_names")).append(": ").append(altNames.joinToString(", "))
                }
            }.takeIf { it.isNotEmpty() }
            // Commas inside a genre name would split into phantom genres in
            // the host, which stores genres comma-joined.
            genre = buildList {
                type?.trim()?.takeIf { it.isNotEmpty() }
                    ?.replaceFirstChar { it.titlecase(Locale.ROOT) }?.let { add(it) }
                addAll(genres.map { it.name })
                addAll(tags.map { it.name })
            }.map { it.replace(',', ' ').trim() }
                .filter { it.isNotEmpty() }
                .distinct()
                .joinToString(", ")
                .takeIf { it.isNotEmpty() }
            status = when (this@toSManga.status?.trim()?.lowercase(Locale.ROOT)) {
                "ongoing", "en curso", "en emisión", "emision", "emisión" -> SManga.ONGOING
                "completed", "finalizado", "completado" -> SManga.COMPLETED
                "hiatus", "en pausa", "pausa" -> SManga.ON_HIATUS
                "cancelled", "canceled", "cancelado" -> SManga.CANCELLED
                else -> SManga.UNKNOWN
            }
            // Only a payload that survived the checks above counts as a
            // complete ficha.
            initialized = true
        }
    }

    private fun ChapterDto.toSChapter(mangaPath: String, reference: LocalDate?): SChapter? {
        val cleanSlug = slug.trim().trim('/')
        if (cleanSlug.isEmpty() || cleanSlug.any { it == '/' || it == '?' || it == '#' || it.isWhitespace() }) {
            return null
        }
        val basePath = runCatching { resolveSiteUrl(mangaPath).encodedPath }.getOrNull() ?: return null
        return SChapter.create().apply {
            url = basePath.trimEnd('/') + "/" + cleanSlug + "/"
            name = if (locked) "🔒 $label" else label
            chapter_number = CHAPTER_NUMBER_REGEX.find(label)?.groupValues?.get(1)?.toFloatOrNull() ?: -1f
            date_upload = parseDate(reference)
        }
    }

    private fun parseIsoDate(iso: String): LocalDate? = runCatching {
        Instant.parse(iso).atZone(ZoneOffset.UTC).toLocalDate()
    }.getOrElse {
        runCatching { OffsetDateTime.parse(iso).toLocalDate() }.getOrElse {
            runCatching { LocalDate.parse(iso.take(10)) }.getOrNull()
        }
    }

    /**
     * Chapter date resolver:
     *  - `isoDate` (ISO 8601, instant/offset/date) preferred; an unparseable
     *    value falls through to `altDate` instead of returning 0.
     *  - else `altDate` like `"10 ene."` / `"10 ene 2025"`, resolved against
     *    the bilingual month table, picking the candidate year in
     *    `[refYear+1..refYear-1]` that is NOT more than 62 days after the
     *    reference date. Impossible days (00, 32, 31 abr, 29 feb in a
     *    non-leap candidate) yield 0, never a crash.
     */
    private fun ChapterDto.parseDate(reference: LocalDate?): Long {
        isoDate?.let { iso ->
            parseIsoDate(iso)?.let {
                return it.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
            }
        }
        val alt = altDate?.trim()?.takeIf { it.isNotEmpty() } ?: return 0L
        val match = DATE_REGEX.matchEntire(alt) ?: return 0L
        val day = match.groupValues[1].toIntOrNull() ?: return 0L
        val month = MONTHS[match.groupValues[2].lowercase(Locale.ROOT)] ?: return 0L
        if (day !in 1..31) return 0L

        match.groupValues[3].toIntOrNull()?.let { year ->
            val date = runCatching { LocalDate.of(year, month, day) }.getOrNull() ?: return 0L
            return date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        }

        val ref = reference ?: LocalDate.now(ZoneOffset.UTC)
        val cutoff = ref.plusDays(62)
        val candidate = (ref.year + 1 downTo ref.year - 1)
            .mapNotNull { year -> runCatching { LocalDate.of(year, month, day) }.getOrNull() }
            .firstOrNull { !it.isAfter(cutoff) }
            ?: return 0L
        return candidate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    }

    // ──────────────────────────────────────────────────────────────────────
    // Pages — decrypted by the site's reader module in a headless WebView.
    // ──────────────────────────────────────────────────────────────────────

    override fun pageListRequest(chapter: SChapter): Request = get(resolveSiteUrl(chapter.url))

    override fun pageListParse(response: Response): List<Page> {
        val document = response.asJsoup()
        val script = document.selectFirst("script[data-page=app]")
            ?: throw IOException("Missing reader payload on ${response.request.url.host}")
        val (component, propsJson) = parseInertia(script.data())
        when {
            component == "Reader/Locked" ->
                throw IOException("Chapter is locked (premium) on $name")
            !component.startsWith("Reader/") -> throw unexpectedComponent(component, response)
        }

        val props = json.decodeFromJsonElement(ReaderProps.serializer(), propsJson)
        // The module that will run with the site origin + bridge must itself
        // come from the site host over https — never from whatever script
        // tag happened to match a substring (ad, injected CDN, …).
        val entryUrl = document.select("script[type=module][src]")
            .mapNotNull { it.absUrl("src").takeIf { src -> src.isNotEmpty() } }
            .firstOrNull { src ->
                val url = src.toHttpUrlOrNull()
                url != null && url.scheme == "https" && isSiteHost(url.host) &&
                    url.encodedPath.contains("/build/assets/")
            }
            ?: throw IOException("Missing trusted reader entry script on ${response.request.url.host}")

        val input = ReaderInput(
            entry = entryUrl,
            reader = props.reader,
            chapterId = props.chapter.id,
            seriesSlug = props.series.slug,
        )

        val result = withBlockingIo { WebViewReader(baseUrl).execute(input) }

        result.error?.let { err ->
            // No sitekey/action/cdata in the message: useless to the user,
            // and it used to leak into UI/logs. A Turnstile challenge the
            // shim could not solve gets an honest, actionable error — the
            // extension has no token source to retry with.
            if (result.sitekey != null) {
                throw IOException(
                    "Reader requires a Turnstile verification this extension cannot complete; " +
                        "open the chapter on the site (WebView) and retry",
                )
            }
            throw IOException("Reader error: $err")
        }

        val pages = result.pages?.takeIf { it.isNotEmpty() }
            ?: throw IOException("Reader returned no pages (site change or sealed chapter?)")
        return pages
            .sortedBy { it.n }
            .distinctBy { it.n }
            .mapNotNull { dto ->
                val raw = dto.src?.takeIf { it.isNotBlank() } ?: bestSrcsetUrl(dto.srcset)
                val resolved = resolveImageUrl(raw)
                    ?: throw IOException("Page ${dto.n} has no trusted image URL")
                resolved
            }
            .distinct()
            .mapIndexed { index, url -> Page(index, imageUrl = url) }
            .takeIf { it.isNotEmpty() }
            ?: throw IOException("Reader returned no usable pages")
    }

    /**
     * Picks the widest `srcset` candidate. URLs may contain commas (CDN
     * transforms), so candidates are matched as `<url> <width>w` /
     * `<url> <density>x` instead of splitting on ", ".
     */
    private fun bestSrcsetUrl(srcset: String?): String? {
        val text = srcset?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val candidates = SRCSET_REGEX.findAll(text).map { match ->
            val weight = match.groupValues[2].toDoubleOrNull() ?: 0.0
            match.groupValues[1] to weight
        }.toList()
        if (candidates.isNotEmpty()) return candidates.maxByOrNull { it.second }?.first
        return text.substringBefore(' ').substringBefore(',').takeIf { it.isNotEmpty() }
    }

    override fun imageRequest(page: Page): Request =
        super.imageRequest(page).newBuilder()
            .header("Referer", "$baseUrl/")
            .build()

    // ──────────────────────────────────────────────────────────────────────
    // Inertia payload parsing
    // ──────────────────────────────────────────────────────────────────────

    private fun parseInertiaPage(response: Response): Pair<String, JsonElement> {
        val data = response.asJsoup()
            .selectFirst("script[data-page=app]")
            ?.data()
            ?: throw IOException("Missing <script data-page=app> on ${response.request.url.host}")
        return parseInertia(data)
    }

    private fun parseInertia(data: String): Pair<String, JsonElement> {
        val page = json.decodeFromString(
            InertiaPage.serializer(JsonElement.serializer()),
            data,
        )
        return page.component to page.props
    }

    // ──────────────────────────────────────────────────────────────────────
    // Filter list — cached from the home page's Inertia payload.
    // ──────────────────────────────────────────────────────────────────────

    @Volatile
    private var cachedFilterData: JsonElement? = null

    @Volatile
    private var cachedFilterDataAt: Long = 0L

    private val filterCacheLock = Any()

    override fun getFilterList(): FilterList = Filters.build(loadFilterData(), i18n)

    private fun isUsableFilterData(element: JsonElement?): Boolean {
        if (element == null) return false
        val parsed = runCatching {
            json.decodeFromJsonElement(FilterData.serializer(), element)
        }.getOrNull() ?: return false
        return parsed.genres.isNotEmpty() || parsed.sections.isNotEmpty()
    }

    private fun loadFilterData(): JsonElement? {
        val now = System.currentTimeMillis()
        cachedFilterData?.takeIf { now - cachedFilterDataAt < FILTER_CACHE_TTL_MS }?.let { return it }

        synchronized(filterCacheLock) {
            val stale = cachedFilterData
            if (stale != null && System.currentTimeMillis() - cachedFilterDataAt < FILTER_CACHE_TTL_MS) {
                return stale
            }

            // File cache: avoids refetching the home page on every app
            // start. Only a well-formed, non-empty catalog inside its TTL
            // is trusted; a poisoned/empty file is ignored and refetched.
            val cacheFile = filterCacheFile()
            var fileCache: JsonElement? = null
            if (cacheFile != null && cacheFile.isFile) {
                val parsed = runCatching {
                    json.decodeFromString(JsonElement.serializer(), cacheFile.readText())
                }.getOrNull()
                if (isUsableFilterData(parsed)) {
                    fileCache = parsed
                    if (now - cacheFile.lastModified() < FILTER_CACHE_TTL_MS) {
                        cachedFilterData = parsed
                        cachedFilterDataAt = cacheFile.lastModified()
                        return parsed
                    }
                }
            }

            // getFilterList can be called on the main thread: never do
            // synchronous network there, serve whatever cache exists.
            if (Looper.myLooper() == Looper.getMainLooper()) {
                return stale ?: fileCache
            }

            val fetched = runCatching {
                val homeUrl = baseUrlHttp().newBuilder().addPathSegment("").build()
                client.newCall(get(homeUrl)).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code} fetching $homeUrl")
                    val (component, props) = parseInertiaPage(response)
                    if (!component.startsWith("Home/")) {
                        throw IOException("Unexpected home component: $component")
                    }
                    val home = json.decodeFromJsonElement(HomeProps.serializer(), props)
                    json.encodeToJsonElement(
                        FilterData.serializer(),
                        FilterData(genres = home.genres, sections = home.content.sections),
                    )
                }
            }.getOrNull()

            if (!isUsableFilterData(fetched)) {
                // Offline / empty catalog: keep serving the stale cache
                // instead of caching emptiness forever.
                return stale ?: fileCache
            }

            cachedFilterData = fetched
            cachedFilterDataAt = System.currentTimeMillis()
            cacheFile?.let { file ->
                runCatching {
                    file.parentFile?.mkdirs()
                    val tmp = File(file.parentFile, file.name + ".tmp")
                    tmp.writeText(json.encodeToString(JsonElement.serializer(), fetched!!))
                    if (!tmp.renameTo(file)) {
                        file.writeText(tmp.readText())
                        tmp.delete()
                    }
                }
            }
            return fetched
        }
    }

    private fun filterCacheFile(): File? = runCatching {
        File(Injekt.get<Context>().cacheDir, "source_$id").resolve("filters.json")
    }.getOrNull()

    // ──────────────────────────────────────────────────────────────────────
    // Companion
    // ──────────────────────────────────────────────────────────────────────

    companion object {
        const val KEY_HIDE_LOCKED = "removePremiumChapters"
        const val KEY_BASE_URL = "baseUrlOverride"

        private const val MAX_CHAPTER_PAGES = 50
        private const val FILTER_CACHE_TTL_MS = 7L * 24 * 60 * 60 * 1000

        /**
         * Tolerates the Astro payload's loose typing (nullable fields,
         * extras). `explicitNulls` stays on so ReaderInput.token is always
         * serialized (null when absent), matching the reader.js contract.
         */
        val json = Json {
            ignoreUnknownKeys = true
            isLenient = true
            explicitNulls = true
            coerceInputValues = true
        }

        /** Matches `"10 ene."`, `"3 jan"`, `"25 dic 2025"`… (extra spaces tolerated). */
        val DATE_REGEX = Regex("""(\d{1,2})\s+(\p{L}{3})\p{L}*\.?(?:\s+(\d{4}))?""")

        val CHAPTER_NUMBER_REGEX = Regex("""(\d+(?:\.\d+)?)""")

        val SRCSET_REGEX = Regex("""([^\s,]+(?:,[^\s,]+)*)\s+(\d+(?:\.\d+)?)[wx]""")

        /** Bilingual (EN/ES) month abbreviation → 1-indexed month. */
        val MONTHS: Map<String, Int> = buildMap {
            val en = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
            val es = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")
            en.forEachIndexed { i, abbr -> put(abbr, i + 1) }
            es.forEachIndexed { i, abbr -> put(abbr, i + 1) }
        }
    }
}

/**
 * Runs [block] blocking the calling (background) thread while the WebView
 * work hops to Dispatchers.Main. If the caller IS the main thread, blocking
 * it would deadlock the very dispatcher the WebView needs — fail fast with
 * an error instead of an indefinite ANR.
 */
private inline fun <T> withBlockingIo(crossinline block: suspend () -> T): T {
    if (Looper.myLooper() == Looper.getMainLooper()) {
        throw IOException("Reader cannot run on the main thread")
    }
    return runBlocking(Dispatchers.IO) { block() }
}
