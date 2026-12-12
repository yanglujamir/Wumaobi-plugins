package com.lagradost

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.app
import android.content.Context
import android.net.Uri
import com.lagradost.cloudstream3.HomePageResponse
import com.lagradost.cloudstream3.LoadResponse
import com.lagradost.cloudstream3.MainAPI
import com.lagradost.cloudstream3.MainPageRequest
import com.lagradost.cloudstream3.SearchResponse
import com.lagradost.cloudstream3.SearchResponseList
import com.lagradost.cloudstream3.SubtitleFile
import com.lagradost.cloudstream3.TvType
import com.lagradost.cloudstream3.newHomePageResponse
import com.lagradost.cloudstream3.newMovieLoadResponse
import com.lagradost.cloudstream3.newMovieSearchResponse
import com.lagradost.cloudstream3.newSearchResponseList
import com.lagradost.cloudstream3.plugins.CloudstreamPlugin
import com.lagradost.cloudstream3.plugins.Plugin
import com.lagradost.cloudstream3.utils.ExtractorLink
import com.lagradost.cloudstream3.utils.ExtractorLinkType
import com.lagradost.cloudstream3.utils.newExtractorLink
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element

@CloudstreamPlugin
class WumaobiPlugin : Plugin() {
    override fun load(context: Context) {
        registerMainAPI(WumaobiProvider())
    }
}

class WumaobiProvider : MainAPI() {
    override var mainUrl = "https://wumaobi.com"
    override var name = "Wumaobi"
    override val supportedTypes = setOf(TvType.NSFW)
    override var lang = "zh"
    override val hasMainPage = true

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val pageUrl = if (page <= 1) mainUrl else "$mainUrl/page-$page.html"
        val document = app.get(pageUrl).document
        val results = parseCards(document)
        return newHomePageResponse(request.name, results)
    }

    override suspend fun search(query: String): List<SearchResponse> {
        return searchPage(query, 1)
    }

    override suspend fun search(query: String, page: Int): SearchResponseList {
        val results = searchPage(query, page)
        return newSearchResponseList(results, hasNext = results.isNotEmpty())
    }

    private suspend fun searchPage(query: String, page: Int): List<SearchResponse> {
        val encodedQuery = Uri.encode(query)
        val searchUrl = buildString {
            append(mainUrl)
            append(encodedQuery)
            append('/')
            if (page > 1) append("page-$page.html")
        }
        return parseCards(app.get(searchUrl).document)
    }

    override suspend fun load(url: String): LoadResponse? {
        val document = app.get(url).document
        val title = document.selectFirst("h2.video-title")?.text()?.takeIf { it.isNotBlank() }
            ?: return null
        val poster = document.selectFirst("video#playerCnt")?.absUrl("poster")
            ?.takeIf { it.isNotBlank() }
        val tags = document.select("div.post-meta a").map { it.text() }.filter { it.isNotBlank() }
        val recommendations = parseCards(document)

        return newMovieLoadResponse(title, url, TvType.NSFW, url) {
            this.posterUrl = poster
            this.tags = tags
            this.recommendations = recommendations
        }
    }

    override suspend fun loadLinks(
        data: String,
        isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit,
        callback: (ExtractorLink) -> Unit
    ): Boolean {
        val document = app.get(data).document
        val sourceArray = Regex(
            """QUALITY_SOURCE\s*=\s*\[(.*?)]""",
            RegexOption.DOT_MATCHES_ALL
        ).find(document.html())?.groupValues?.get(1) ?: return false

        val urls = Regex("""url\s*:\s*["']([^"']+)["']""")
            .findAll(sourceArray)
            .map { it.groupValues[1].replace("\\/", "/") }
            .filter { it.substringBefore('?').endsWith(".mp4", ignoreCase = true) }
            .toList()

        urls.forEachIndexed { index, videoUrl ->
            callback(
                newExtractorLink(
                    source = name,
                    name = "Wumaobi ${index + 1}",
                    url = videoUrl,
                    type = ExtractorLinkType.VIDEO
                ) {
                    referer = data
                }
            )
        }
        return urls.isNotEmpty()
    }

    private fun parseCards(document: Document): List<SearchResponse> =
        document.select("div.row > div.col > div.card").mapNotNull { card ->
            card.toSearchResponse()
        }

    private fun Element.toSearchResponse(): SearchResponse? {
        val link = selectFirst("a[href]")?.absUrl("href")?.takeIf { it.isNotBlank() }
            ?: return null
        val title = selectFirst("h3.card-title")?.text()?.takeIf { it.isNotBlank() }
            ?: return null
        val poster = selectFirst("img.card-img-top")?.absUrl("src")
            ?.takeIf { it.isNotBlank() }
        return newMovieSearchResponse(title, link, TvType.NSFW) {
            this.posterUrl = poster
        }
    }
}
