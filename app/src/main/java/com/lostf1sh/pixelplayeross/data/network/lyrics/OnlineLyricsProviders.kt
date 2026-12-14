package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URI
import kotlin.io.encoding.Base64

enum class LyricsProvider(val label: String) {
    LRCLIB("LRCLIB"), BETTER_LYRICS("BetterLyrics"), LRC_RED("lrc.red"),
    PAXSENIX("Paxsenix"), KUGOU("KuGou"), NETEASE("NetEase"), LYRICS_OVH("Lyrics.ovh"),
}

internal class OnlineLyricsProviders(client: OkHttpClient) {
    private val http = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    fun search(provider: LyricsProvider, title: String, artist: String): List<LrcLibResponse> {
        if (title.isBlank()) return emptyList()
        val name = title.trim()
        val performer = artist.trim()
        val query = listOf(name, performer).filter(String::isNotBlank).joinToString(" ")
        return when (provider) {
            LyricsProvider.LRCLIB -> error("Use the existing LRCLIB search")
            LyricsProvider.BETTER_LYRICS -> if (performer.isBlank()) emptyList() else {
                val data = lyricsJson("https://lyrics-api.boidu.dev", "/getLyrics", mapOf("s" to name, "a" to performer))
                listOfNotNull(candidate(0, name, performer, data?.stringAt("ttml"), true))
            }
            LyricsProvider.LRC_RED -> {
                val base = "https://lrc.red"
                lyricsJson(base, "/search.json", mapOf("q" to query))?.arrayAt("hits").orEmpty().take(4)
                    .mapIndexedNotNull { index, raw ->
                        val hit = raw as? JsonObject ?: return@mapIndexedNotNull null
                        val isrc = hit.stringAt("isrc")?.takeIf { it.matches(Regex("[A-Za-z0-9]{12}")) }
                            ?: return@mapIndexedNotNull null
                        val data = lyricsJson(base, "/s/$isrc.json") ?: return@mapIndexedNotNull null
                        val files = data.objectAt("files") ?: return@mapIndexedNotNull null
                        val text = listOf("ttml", "lrc").firstNotNullOfOrNull { format ->
                            files.stringAt(format)?.let { link ->
                                val uri = URI.create(link)
                                if (uri.scheme == "https" && uri.host == "lrc.red" &&
                                    uri.userInfo == null && uri.port in listOf(-1, 443)) lyricsText(uri.toString()) else null
                            }
                        }
                        candidate(index.toLong(), data.stringAt("title") ?: name,
                            data.stringAt("artist") ?: performer, text, true, data.stringAt("album").orEmpty())
                    }
            }
            LyricsProvider.PAXSENIX -> paxsenix(query)
            LyricsProvider.KUGOU -> {
                val keyword = listOf(performer, name).filter(String::isNotBlank).joinToString(" - ")
                lyricsJson("https://krcs.kugou.com", "/search",
                    mapOf("ver" to "1", "man" to "yes", "client" to "mobi", "keyword" to keyword))
                    ?.arrayAt("candidates").orEmpty().take(4).mapIndexedNotNull { index, raw ->
                        val hit = raw as? JsonObject ?: return@mapIndexedNotNull null
                        val id = hit.stringAt("id") ?: return@mapIndexedNotNull null
                        val access = hit.stringAt("accesskey") ?: return@mapIndexedNotNull null
                        val payload = lyricsJson("https://lyrics.kugou.com", "/download",
                            mapOf("ver" to "1", "client" to "pc", "id" to id, "accesskey" to access,
                                "fmt" to "lrc", "charset" to "utf8"))?.stringAt("content")
                        val text = payload?.let { runCatching { Base64.Mime.decode(it).decodeToString() }.getOrNull() }
                        candidate(index.toLong(), hit.stringAt("song") ?: name,
                            hit.stringAt("singer") ?: performer, text, true, duration = hit.longAt("duration"))
                    }
            }
            LyricsProvider.NETEASE -> {
                val base = "https://music.163.com"
                val songs = lyricsJson(base, "/api/search/get",
                    mapOf("s" to query, "type" to "1", "offset" to "0", "limit" to "4"), base)
                    ?.objectAt("result")?.arrayAt("songs").orEmpty()
                songs.take(4).mapNotNull { raw ->
                    val hit = raw as? JsonObject ?: return@mapNotNull null
                    val id = hit.longAt("id") ?: return@mapNotNull null
                    val text = lyricsJson(base, "/api/song/lyric",
                        mapOf("os" to "pc", "id" to id.toString(), "lv" to "-1"), base)
                        ?.objectAt("lrc")?.stringAt("lyric")
                    val artists = hit.arrayAt("artists").mapNotNull { (it as? JsonObject)?.stringAt("name") }
                    candidate(id, hit.stringAt("name") ?: name, artists.joinToString(", ").ifBlank { performer },
                        text, true, hit.objectAt("album")?.stringAt("name").orEmpty(), hit.longAt("duration"))
                }
            }
            LyricsProvider.LYRICS_OVH -> if (performer.isBlank()) emptyList() else {
                val url = "https://api.lyrics.ovh".toHttpUrl().newBuilder()
                    .addPathSegment("v1").addPathSegment(performer).addPathSegment(name).build()
                val text = lyricsText(url.toString(), "application/json")
                val data = text?.let { Json.parseToJsonElement(it) as? JsonObject }
                listOfNotNull(candidate(0, name, performer, data?.stringAt("lyrics"), false))
            }
        }
    }

    private fun paxsenix(query: String): List<LrcLibResponse> {
        val songs = lyricsJson("https://itunes.apple.com", "/search",
            mapOf("term" to query, "entity" to "song", "limit" to "3"))?.arrayAt("results").orEmpty()
        var failure: IOException? = null
        val results = songs.mapNotNull { raw ->
            val song = raw as? JsonObject ?: return@mapNotNull null
            val id = song.longAt("trackId") ?: return@mapNotNull null
            val title = song.stringAt("trackName") ?: return@mapNotNull null
            val data = try {
                lyricsJson("https://lyrics.paxsenix.org", "/apple-music/lyrics",
                    mapOf("id" to id.toString(), "ttml" to "true", "v" to "2"))
            } catch (e: IOException) {
                failure = e
                return@mapNotNull null
            }
            val lyrics = listOf("ttml", "lrc", "content", "lyrics").firstNotNullOfOrNull { field ->
                (data?.get(field) as? JsonPrimitive)?.takeIf { it.isString && it.content.isNotBlank() }?.content
            }
            candidate(id, title, song.stringAt("artistName").orEmpty(), lyrics, true,
                song.stringAt("collectionName").orEmpty(), song.longAt("trackTimeMillis"))
        }.distinctBy { it.id }
        if (results.isEmpty()) failure?.let { throw it }
        return results
    }

    private fun candidate(
        id: Long,
        title: String,
        artist: String,
        text: String?,
        timed: Boolean,
        album: String = "",
        duration: Long? = null,
    ): LrcLibResponse? {
        if (text.isNullOrBlank()) return null
        val parsed = LyricsUtils.parseLyrics(text)
        if (parsed.synced.isNullOrEmpty() && parsed.plain.isNullOrEmpty()) return null
        return LrcLibResponse(
            id = (id xor (id ushr 32)).toInt(),
            name = title,
            artistName = artist,
            albumName = album,
            duration = duration?.div(1000.0) ?: 0.0,
            plainLyrics = text.takeUnless { timed && !parsed.synced.isNullOrEmpty() },
            syncedLyrics = text.takeIf { timed && !parsed.synced.isNullOrEmpty() },
        )
    }

    private fun lyricsJson(
        base: String,
        path: String,
        params: Map<String, String> = emptyMap(),
        referer: String? = null,
    ): JsonObject? {
        val url = base.toHttpUrl().newBuilder().encodedPath(path).apply {
            params.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        return lyricsText(url.toString(), "application/json", referer)?.let {
            Json.parseToJsonElement(it) as? JsonObject ?: throw IOException("Invalid lyrics response")
        }
    }

    private fun lyricsText(url: String, accept: String = "*/*", referer: String? = null): String? {
        val request = Request.Builder().url(url).header("Accept", accept).apply {
            if (referer != null) header("Referer", referer)
        }.build()
        return http.newCall(request).execute().use { response ->
            if (response.code == 404) return null
            if (!response.isSuccessful) throw IOException("Lyrics HTTP ${response.code}")
            val source = response.body.source()
            if (source.request(2_097_153L)) throw IOException("Lyrics response exceeded 2 MiB")
            source.readUtf8()
        }
    }

    private fun JsonObject.stringAt(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull
    private fun JsonObject.longAt(key: String) = (get(key) as? JsonPrimitive)?.longOrNull
    private fun JsonObject.objectAt(key: String) = get(key) as? JsonObject
    private fun JsonObject.arrayAt(key: String) = (get(key) as? JsonArray).orEmpty()
}
