package mihon.domain.source.interactor

import io.kotest.matchers.shouldBe
import mihon.domain.source.interactor.CoverRefreshPolicy.Plan
import mihon.domain.source.interactor.CoverRefreshPolicy.UrlChange
import org.junit.jupiter.api.Test

/**
 * Behavior tests for the cover decision of a remote manga update (orden del usuario 2026-12-02,
 * fix portadas A′; base: `docs/INFORME_INVESTIGACION_PORTADAS.md` §1–§5). Red state: they run
 * against the baseline where an update applies ANY different thumbnail URL, whether or not
 * details were requested — the bug: with «Actualizar automáticamente los metadatos» off, a
 * source returning details on the chapters path plus a CDN rotating its URLs made every
 * library update delete the cached cover and download the same image again. Cases (2) and (3)
 * fail on BEHAVIOR there; the others pin the pre-existing contract.
 *
 * Pure JVM tests of the decision layer ([CoverRefreshPolicy]). The wiring
 * (`UpdateMangaFromRemote.awaitUpdateFromSource`: cache delete, timestamp, diagnostic log) is
 * device-validated per the merge gate (`docs/VALIDACION_DISPOSITIVO.md`).
 */
class CoverRefreshPolicyTest {

    private val local = "https://cdn.example.com/covers/manga-01.jpg"

    private fun kept(plan: Plan) {
        plan.applyRemoteUrl shouldBe false
        plan.deleteCachedCover shouldBe false
        plan.stampLastModified shouldBe false
    }

    private fun refreshed(plan: Plan) {
        plan.applyRemoteUrl shouldBe true
        plan.deleteCachedCover shouldBe true
        plan.stampLastModified shouldBe true
        plan.discarded shouldBe false
    }

    // ---------------------------------------------------------------- (1)

    @Test
    fun `(1) the same URL never refreshes, with the option off or on`() {
        val off = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = local,
            fetchDetails = false,
            manualFetch = false,
        )
        kept(off)
        off.change shouldBe UrlChange.NONE
        off.discarded shouldBe false

        val on = CoverRefreshPolicy.plan(localUrl = local, remoteUrl = local, fetchDetails = true, manualFetch = false)
        kept(on)
    }

    // ---------------------------------------------------------------- (2)

    @Test
    fun `(2) a cosmetic change - same host and path, rotated query token - does not refresh with the option off`() {
        val rotated = "$local?token=deadbeef&expires=1700000000"
        CoverRefreshPolicy.classifyChange(localUrl = local, remoteUrl = rotated) shouldBe UrlChange.COSMETIC

        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = rotated,
            fetchDetails = false,
            manualFetch = false,
        )
        kept(plan)
        plan.change shouldBe UrlChange.COSMETIC
        plan.discarded shouldBe true
    }

    // ---------------------------------------------------------------- (3)

    @Test
    fun `(3) a real change - another path - is not applied with the option off`() {
        val newPath = "https://cdn.example.com/covers/manga-01-v2.jpg"
        CoverRefreshPolicy.classifyChange(localUrl = local, remoteUrl = newPath) shouldBe UrlChange.REAL

        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = newPath,
            fetchDetails = false,
            manualFetch = false,
        )
        kept(plan)
        plan.change shouldBe UrlChange.REAL
        plan.discarded shouldBe true
    }

    @Test
    fun `(3) a real change from another host is not applied with the option off either`() {
        val anotherHost = "https://other-cdn.example.net/covers/manga-01.jpg"
        CoverRefreshPolicy.classifyChange(localUrl = local, remoteUrl = anotherHost) shouldBe UrlChange.REAL

        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = anotherHost,
            fetchDetails = false,
            manualFetch = false,
        )
        kept(plan)
        plan.change shouldBe UrlChange.REAL
        plan.discarded shouldBe true
    }

    // ---------------------------------------------------------------- (4)

    @Test
    fun `(4) a real change with the option on is applied - cache delete, timestamp and new URL`() {
        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = "https://cdn.example.com/covers/manga-01-v2.jpg",
            fetchDetails = true,
            manualFetch = false,
        )
        refreshed(plan)
        plan.change shouldBe UrlChange.REAL
    }

    @Test
    fun `(4) a cosmetic change with the option on is applied too - the pre-existing behavior`() {
        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = "$local?token=deadbeef",
            fetchDetails = true,
            manualFetch = false,
        )
        refreshed(plan)
        plan.change shouldBe UrlChange.COSMETIC
    }

    // ---------------------------------------------------------------- (5)

    @Test
    fun `(5) a manual fetch always refreshes - even when the URL is the same`() {
        val same = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = local,
            fetchDetails = false,
            manualFetch = true,
        )
        refreshed(same)
        same.change shouldBe UrlChange.NONE

        val changed = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = "$local?token=deadbeef",
            fetchDetails = false,
            manualFetch = true,
        )
        refreshed(changed)
        changed.discarded shouldBe false
    }

    // ---------------------------------------------------------------- (6)

    @Test
    fun `(6) an empty remote URL never refreshes - the existing cover is kept`() {
        for (empty in listOf(null, "")) {
            val plan = CoverRefreshPolicy.plan(
                localUrl = local,
                remoteUrl = empty,
                fetchDetails = true,
                manualFetch = true,
            )
            kept(plan)
            plan.change shouldBe UrlChange.NONE
        }
    }

    // ---------------------------------------------------------------- (7)

    @Test
    fun `(7) a new URL with a custom cover removes only the URL-keyed cache file - never the cover the user picked`() {
        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = "https://cdn.example.com/covers/manga-01-v2.jpg",
            fetchDetails = true,
            manualFetch = false,
            isLocal = false,
            hasCustomCover = true,
        )
        plan.applyRemoteUrl shouldBe true
        plan.deleteCachedCover shouldBe true
        plan.deleteCustomCover shouldBe false
        plan.stampLastModified shouldBe false
    }

    @Test
    fun `(8) a local source keeps its branch - timestamp only, no cache delete`() {
        val plan = CoverRefreshPolicy.plan(
            localUrl = local,
            remoteUrl = "https://cdn.example.com/covers/manga-01-v2.jpg",
            fetchDetails = true,
            manualFetch = false,
            isLocal = true,
        )
        plan.applyRemoteUrl shouldBe true
        plan.deleteCachedCover shouldBe false
        plan.stampLastModified shouldBe true
    }

    // ------------------------------------------------------- classification

    @Test
    fun `classify - the same resource under another query, fragment or notation is COSMETIC`() {
        val cosmetic = listOf(
            "$local?token=deadbeef&expires=1700000000",
            "$local#v2",
            "HTTPS://CDN.EXAMPLE.COM:443/covers/manga-01.jpg",
            "https://user:pw@cdn.example.com/covers/manga-01.jpg",
            "https://cdn.example.com/covers/manga-01.jpg?",
        )
        for (url in cosmetic) {
            CoverRefreshPolicy.classifyChange(localUrl = local, remoteUrl = url) shouldBe UrlChange.COSMETIC
        }
    }

    @Test
    fun `classify - another scheme, host, port or path is REAL, and so is anything unparsable`() {
        val real = listOf(
            "http://cdn.example.com/covers/manga-01.jpg",
            "https://cdn.example.com:8443/covers/manga-01.jpg",
            "https://other-cdn.example.net/covers/manga-01.jpg",
            "https://cdn.example.com/covers/manga-01-v2.jpg",
            "/covers/manga-01.jpg",
            "file:///storage/emulated/0/covers/manga-01.jpg",
            "data:image/jpeg;base64,AAAA",
        )
        for (url in real) {
            CoverRefreshPolicy.classifyChange(localUrl = local, remoteUrl = url) shouldBe UrlChange.REAL
        }
        CoverRefreshPolicy.classifyChange(localUrl = null, remoteUrl = local) shouldBe UrlChange.REAL
        CoverRefreshPolicy.classifyChange(localUrl = local, remoteUrl = "") shouldBe UrlChange.REAL
    }

    @Test
    fun `classify - two missing URLs are the same cover`() {
        CoverRefreshPolicy.classifyChange(localUrl = null, remoteUrl = null) shouldBe UrlChange.NONE
        CoverRefreshPolicy.classifyChange(localUrl = "", remoteUrl = "") shouldBe UrlChange.NONE
    }

    @Test
    fun `hostOf - the host of a cover URL for the diagnostic log`() {
        CoverRefreshPolicy.hostOf("https://CDN.example.com:443/covers/a.jpg?token=1") shouldBe "cdn.example.com"
        CoverRefreshPolicy.hostOf("https://user:pw@cdn.example.com:8443/covers/a.jpg") shouldBe "cdn.example.com:8443"
        CoverRefreshPolicy.hostOf("/covers/a.jpg") shouldBe null
        CoverRefreshPolicy.hostOf(null) shouldBe null
    }
}
