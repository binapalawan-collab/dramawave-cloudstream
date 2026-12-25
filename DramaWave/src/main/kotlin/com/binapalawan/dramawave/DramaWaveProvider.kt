package com.binapalawan.dramawave

import com.lagradost.cloudstream3.*
import com.lagradost.cloudstream3.utils.*
import com.lagradost.cloudstream3.utils.AppUtils.tryParseJson
import com.fasterxml.jackson.annotation.JsonIgnoreProperties
import java.net.URLEncoder

// Prototype based on the public DramaBos documentation, not a verified official API.
// Only explicitly unlocked episodes are eligible for playback; fail closed otherwise.
class DramaWaveProvider : MainAPI() {
    override var name = "DramaWave (Beta)"
    override var mainUrl = "https://dramabos.live/dramawave/api/v1"
    override var lang = "en"
    override val hasMainPage = true
    override val hasDownloadSupport = false
    override val supportedTypes = setOf(TvType.TvSeries)
    override val mainPage = mainPageOf("home" to "DramaWave")

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")
    private fun validId(s: String) = s.matches(Regex("[A-Za-z0-9_-]{1,128}"))
    private fun secureUrl(s: String?) = s?.takeIf { it.startsWith("https://") }

    private suspend fun catalogRequest(url: String): String {
        val response = app.get(url)
        if (response.code !in 200..299) {
            throw IllegalStateException("DramaWave catalogue: HTTP ${response.code}" +
                if (response.code == 401 || response.code == 403) " — API authorization required" else "")
        }
        return response.text
    }

    private fun toResult(d: Drama): SearchResponse? {
        val id = d.id?.takeIf(::validId) ?: return null
        val title = d.title?.takeIf { it.isNotBlank() } ?: return null
        return newTvSeriesSearchResponse(title, "$mainUrl/detail/$id", TvType.TvSeries) {
            posterUrl = secureUrl(d.cover)
        }
    }

    override suspend fun search(query: String): List<SearchResponse> {
        val body = catalogRequest("$mainUrl/search?keyword=${enc(query)}")
        val catalogue = tryParseJson<Catalog>(body)
        val items = catalogue?.results ?: catalogue?.data
            ?: throw IllegalStateException("DramaWave search: unexpected API response")
        return items.mapNotNull(::toResult)
    }

    override suspend fun getMainPage(page: Int, request: MainPageRequest): HomePageResponse {
        val body = catalogRequest("$mainUrl/home?lang=en&page=$page")
        val feed = tryParseJson<Feed>(body)
        val rows = feed?.sections.orEmpty().mapNotNull { section ->
            val items = section.items.orEmpty().mapNotNull(::toResult)
            if (items.isEmpty()) null else HomePageList(section.title ?: name, items)
        }
        if (rows.isEmpty()) throw IllegalStateException("DramaWave catalogue: no readable sections returned by API")
        return newHomePageResponse(rows, false)
    }

    private suspend fun episodes(id: String): List<EpisodeInfo> {
        val body = app.get("$mainUrl/episodes/$id").text
        return tryParseJson<EpisodeList>(body)?.episodes.orEmpty()
    }

    override suspend fun load(url: String): LoadResponse? {
        if (!url.startsWith("$mainUrl/detail/")) return null
        val id = url.substringAfterLast('/').takeIf(::validId) ?: return null
        val d = tryParseJson<Detail>(app.get("$mainUrl/detail/$id").text)?.drama ?: return null
        val title = d.title ?: return null
        val entries = episodes(id).filter { it.locked == false && (it.number ?: 0) > 0 }
            .distinctBy { it.number }.sortedBy { it.number }.map {
                newEpisode("$id/${it.number}") {
                    name = it.title ?: "Episode ${it.number}"
                    episode = it.number
                    posterUrl = secureUrl(it.thumbnail)
                }
            }
        return newTvSeriesLoadResponse(title, url, TvType.TvSeries, entries) {
            posterUrl = secureUrl(d.cover)
            plot = d.synopsis
        }
    }

    override suspend fun loadLinks(data: String, isCasting: Boolean,
        subtitleCallback: (SubtitleFile) -> Unit, callback: (ExtractorLink) -> Unit): Boolean {
        val parts = data.split("/")
        if (parts.size != 2) return false
        val id = parts[0].takeIf(::validId) ?: return false
        val ep = parts[1].toIntOrNull()?.takeIf { it > 0 } ?: return false
        // Recheck entitlement at playback, never assume a missing flag means unlocked.
        if (episodes(id).none { it.number == ep && it.locked == false }) return false
        val stream = tryParseJson<Stream>(app.get("$mainUrl/play/$id/$ep").text) ?: return false
        val video = secureUrl(stream.streamUrl) ?: return false
        if (!video.substringBefore('?').endsWith(".m3u8", true)) return false
        stream.subtitles.orEmpty().forEach { sub ->
            secureUrl(sub.url)?.let { subtitleCallback(SubtitleFile(sub.lang ?: "Unknown", it)) }
        }
        callback(newExtractorLink(name, name, video, type = ExtractorLinkType.M3U8))
        return true
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Drama(val id: String? = null, val title: String? = null, val cover: String? = null, val synopsis: String? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Catalog(val data: List<Drama>? = null, val results: List<Drama>? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Section(val title: String? = null, val items: List<Drama>? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Feed(val sections: List<Section>? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Detail(val drama: Drama? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class EpisodeInfo(val number: Int? = null, val title: String? = null, val thumbnail: String? = null, val locked: Boolean? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class EpisodeList(val episodes: List<EpisodeInfo>? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Caption(val lang: String? = null, val url: String? = null)
    @JsonIgnoreProperties(ignoreUnknown = true)
    data class Stream(val streamUrl: String? = null, val subtitles: List<Caption>? = null)
}
