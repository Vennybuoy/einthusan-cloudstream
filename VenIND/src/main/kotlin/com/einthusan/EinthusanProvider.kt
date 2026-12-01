package com.einthusan

import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import com.fasterxml.jackson.annotation.JsonProperty
import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.CommonActivity
import com.lagradost.cloudstream3.LoadResponse.Companion.addTrailer
import com.lagradost.cloudstream3.utils.AppUtils.parseJson
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Element

class EinthusanProvider : MainAPI() {
    override var mainUrl = "https://einthusan.tv"
    override var name = "VenIND"
    override var lang = "te"
    override val hasMainPage = true
    override val supportedTypes = setOf(TvType.Movie)

    private val languages = listOf(
        "telugu", "tamil", "hindi", "malayalam", "kannada",
        "bengali", "marathi", "punjabi",
    )

    // Telugu first, matching the page you browse on the site.
    override val mainPage = mainPageOf(
        "find=Popularity&lang=telugu&ptype=View&tp=l30d" to "Telugu - Popular (30 days)",
        "find=Recent&lang=telugu" to "Telugu - Recently Added",
        "find=Popularity&lang=tamil&ptype=View&tp=l30d" to "Tamil - Popular (30 days)",
        "find=Popularity&lang=hindi&ptype=View&tp=l30d" to "Hindi - Popular (30 days)",
        "find=Popularity&lang=malayalam&ptype=View&tp=l30d" to "Malayalam - Popular (30 days)",
        "find=Popularity&lang=kannada&ptype=View&tp=l30d" to "Kannada - Popular (30 days)",
    )

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val doc = app.get("$mainUrl/movie/results/?${request.data}&page=$page").document
        val items = doc.select("#UIMovieSummary > ul > li").mapNotNull { it.toSearchResult() }
        val hasNext = doc.select("div.pagination a").any { it.text().contains("Next", true) }
        return newHomePageResponse(request.name, items, hasNext)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        // The site's search is per language, so query every language.
        return languages.amap { lang ->
            app.get("$mainUrl/movie/results/", params = mapOf("lang" to lang, "query" to query))
                .document.select("#UIMovieSummary > ul > li")
                .mapNotNull { it.toSearchResult() }
        }.flatten()
    }

    private fun Element.toSearchResult(): SearchResponse? {
        val href = selectFirst("a.title")?.attr("href")?.takeIf { it.startsWith("/movie/watch/") }
            ?: return null
        val title = selectFirst("a.title h3")?.text() ?: return null
        val poster = selectFirst("div.block1 img")?.attr("src")?.let { fixUrl(it) }
        val year = selectFirst("div.info p")?.ownText()?.trim()?.toIntOrNull()
        return newMovieSearchResponse(title, fixUrl(href), TvType.Movie) {
            posterUrl = poster
            this.year = year
        }
    }

    override suspend fun load(url: String): LoadResponse {
        val doc = app.get(url).document
        val summary = doc.selectFirst("#UIMovieSummary li")
        val title = summary?.selectFirst("h3")?.text()
            ?: doc.selectFirst("#UIVideoPlayer")?.attr("data-content-title")
            ?: throw ErrorLoadingException("Movie not found")
        val cast = summary?.select("div.professionals div.prof")?.map { prof ->
            val img = prof.parent()?.selectFirst("img")?.attr("src")?.let { fixUrl(it) }
            ActorData(Actor(prof.selectFirst("p")?.text() ?: "", img), roleString = prof.selectFirst("label")?.text())
        }
        val trailer = summary?.select("div.extras a")
            ?.firstOrNull { it.text().contains("Trailer", true) }?.attr("href")

        return newMovieLoadResponse(title, url, TvType.Movie, url) {
            posterUrl = summary?.selectFirst("div.block1 img")?.attr("src")?.let { fixUrl(it) }
            year = summary?.selectFirst("div.info p")?.ownText()?.trim()?.toIntOrNull()
            plot = summary?.selectFirst("p.synopsis")?.text()
            actors = cast
            tags = listOfNotNull(doc.selectFirst("#UIVideoPlayer")?.attr("data-genre")?.ifBlank { null })
            if (trailer != null) addTrailer(trailer)
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean = try {
        CommonActivity.showToast("VenIND: getting links...", Toast.LENGTH_SHORT)
        // The site sometimes rejects the first try (HTTP 403), so retry a few times.
        var error: String? = null
        for (attempt in 1..3) {
            error = fetchLinks(data, callback) ?: break
            Log.i(TAG, "attempt $attempt failed: $error")
        }
        if (error == null) true else fail(error)
    } catch (e: Throwable) {
        if (e is java.util.concurrent.CancellationException) throw e
        fail("error: ${e.javaClass.simpleName}: ${e.message}")
    }

    /** Returns null on success, or the reason it failed. */
    private suspend fun fetchLinks(data: String, callback: (ExtractorLink) -> Unit): String? {
        Log.i(TAG, "loadLinks: $data")
        // A unique throwaway parameter forces a fresh page: a cached copy carries an old token
        // that no longer matches the site's cookie, and the site then answers 403.
        val sep = if ('?' in data) '&' else '?'
        val page = app.get("$data${sep}_=${System.currentTimeMillis()}", cacheTime = 0)
        val doc = page.document
        val player = doc.selectFirst("#UIVideoPlayer")
            ?: return "movie page has no player (HTTP ${page.code})"
        val contentId = player.attr("data-content-id")
        val csrf = doc.selectFirst("html")?.attr("data-pageid")
            ?: return "movie page has no token"
        val lang = Regex("lang=([a-z]+)").find(data)?.groupValues?.get(1) ?: "telugu"
        // The site's script path carries its current versions, e.g. "jscache/12.365/arc65.js".
        val versions = Regex("""jscache/(\d+)\.(\d+)/arc""").find(page.text)?.groupValues
        val arcVersion = versions?.get(1) ?: "12"
        val appVersion = versions?.get(2) ?: "365"

        // The real stream links come from this ajax call; the ones in the HTML are placeholders.
        Log.i(TAG, "id=$contentId lang=$lang versions=$arcVersion.$appVersion cookies=${page.cookies.keys}")
        val ajax = app.post(
            "$mainUrl/ajax/movie/watch/$contentId/?lang=$lang",
            data = mapOf(
                "xEvent" to "UIVideoPlayer.PingOutcome",
                "xJson" to """{"EJOutcomes":"${player.attr("data-ejpingables")}","NativeHLS":false}""",
                "arcVersion" to arcVersion,
                "appVersion" to appVersion,
                "tabID" to csrf + (0..999).random(),
                "gorilla.csrf.Token" to csrf,
            ),
            headers = mapOf("X-Requested-With" to "XMLHttpRequest"),
            referer = data,
            cookies = page.cookies,
        )
        val body = ajax.text
        Log.i(TAG, "ajax ${ajax.code}: ${body.take(300)}")
        val ejLinks = ajax.parsedSafe<AjaxResponse>()?.data?.ejLinks
            ?: return "site reply (HTTP ${ajax.code}, cookies ${page.cookies.keys}): ${body.take(150)}"

        val links = parseJson<EJLinks>(decode(ejLinks))
        Log.i(TAG, "hls=${links.hlsLink} mp4=${links.mp4Link}")
        links.hlsLink?.takeIf { it.isNotBlank() }?.let {
            callback(newExtractorLink(name, "$name HLS", it, ExtractorLinkType.M3U8) {
                referer = "$mainUrl/"
            })
        }
        links.mp4Link?.takeIf { it.isNotBlank() }?.let {
            callback(newExtractorLink(name, "$name MP4", it, ExtractorLinkType.VIDEO) {
                referer = "$mainUrl/"
            })
        }
        if (links.hlsLink.isNullOrBlank() && links.mp4Link.isNullOrBlank()) {
            return "site sent empty links"
        }
        return null
    }

    // Shows why playback failed on screen (easier than Logcat on a TV), and logs it.
    // Delayed so CloudStream's own "No links found" toast doesn't replace it.
    private fun fail(reason: String): Boolean {
        Log.i(TAG, reason)
        val handler = Handler(Looper.getMainLooper())
        listOf(2500L, 6500L).forEach { delay ->
            handler.postDelayed({ CommonActivity.showToast("VenIND: $reason", Toast.LENGTH_LONG) }, delay)
        }
        return false
    }

    companion object {
        private const val TAG = "VenIND"
    }

    // Site's obfuscation: the char at index 10-11 is swapped with the last char before base64.
    private fun decode(s: String): String =
        base64Decode(s.substring(0, 10) + s.last() + s.substring(12, s.length - 1))

    // The site uses capitalized JSON keys; Jackson would otherwise expect lowercase ones.
    data class AjaxResponse(@JsonProperty("Data") val data: AjaxData?)
    data class AjaxData(@JsonProperty("EJLinks") val ejLinks: String?)
    data class EJLinks(
        @JsonProperty("MP4Link") val mp4Link: String?,
        @JsonProperty("HLSLink") val hlsLink: String?,
    )
}
