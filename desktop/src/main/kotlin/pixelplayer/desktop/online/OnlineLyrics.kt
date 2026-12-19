package pixelplayer.desktop.online

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.net.URI
import java.time.Duration
import java.text.Normalizer
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.abs
import kotlin.math.roundToLong
import kotlin.io.encoding.Base64
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.artistCredits
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.library.parseLyrics
import pixelplayer.desktop.library.splitArtistCredits

enum class LyricsProvider(val label: String) {
    LRCLIB("LRCLIB"), BETTER_LYRICS("BetterLyrics"), LRC_RED("lrc.red"),
    PAXSENIX("Paxsenix"), KUGOU("KuGou"), NETEASE("NetEase"), LYRICS_OVH("Lyrics.ovh"),
}

private val metadataSeparator = Regex("[^\\p{L}\\p{N}]+")
private fun lyricsIdentity(value: String): String =
    Normalizer.normalize(value, Normalizer.Form.NFKC).lowercase(Locale.ROOT)
        .replace('ё', 'е').replace(metadataSeparator, " ").trim()

internal fun selectPlaybackLyrics(track: Track, matches: List<LyricsSearchResult>): LyricsSearchResult? {
    val title = lyricsIdentity(track.displayTitle())
    val originalTitle = lyricsIdentity(track.title)
    val artists = track.artistCredits().map(::lyricsIdentity).filter(String::isNotEmpty).toSet()
    val duration = track.durationMs
    if (title.isEmpty() || artists.isEmpty()) return null

    return matches.mapNotNull { match ->
        if (match.instrumental || (match.synced.isNullOrBlank() && match.plain.isNullOrBlank())) return@mapNotNull null
        val candidateTitle = lyricsIdentity(match.title)
        if (candidateTitle != title && candidateTitle != originalTitle) return@mapNotNull null
        val credit = splitArtistCredits(match.artist).map(::lyricsIdentity).toSet()
        val artistMatches = artists.intersect(credit).size
        if (artistMatches == 0) return@mapNotNull null
        val difference = match.durationMs?.takeIf { it > 0 && duration > 0 }?.let { abs(it - duration) }
        val hasTiming = !match.synced.isNullOrBlank()
        val tolerance = if (hasTiming) (duration * .02).toLong().coerceIn(5_000, 8_000)
            else (duration * .04).toLong().coerceIn(8_000, 15_000)
        if (difference != null && difference > tolerance) return@mapNotNull null
        val rank = (if (hasTiming) 100 else 0) + (if (difference == null) 0 else 30) + artistMatches * 4
        Triple(match, rank, difference ?: Long.MAX_VALUE)
    }.minWithOrNull(compareByDescending<Triple<LyricsSearchResult, Int, Long>> { it.second }.thenBy { it.third })?.first
}

data class LyricsSearchResult(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long?,
    val plain: String?,
    val synced: String?,
    val instrumental: Boolean,
    val provider: LyricsProvider = LyricsProvider.LRCLIB,
) {
    val hasWordTiming: Boolean by lazy { synced?.let(::parseLyrics)?.any { it.words.isNotEmpty() } == true }
}

object OnlineLyrics {
    internal suspend fun findForPlayback(track: Track, providers: Set<LyricsProvider>): String? {
        val title = track.displayTitle()
        val credits = track.artistCredits()
        val primary = credits.firstOrNull() ?: return null
        if (title.isBlank() || providers.isEmpty()) return null

        return coroutineScope {
            val completed = Channel<LyricsSearchResult?>(providers.size)
            val workers = providers.map { provider ->
                launch {
                    val result = try {
                        withTimeoutOrNull(12_000) {
                            runInterruptible(Dispatchers.IO) {
                                val artists = if (provider == LyricsProvider.LRCLIB) {
                                    (credits.take(2) + "").distinct()
                                } else listOf(primary)
                                var best: LyricsSearchResult? = null
                                for (artist in artists) {
                                    val matches = search(provider, title, artist)
                                    best = selectPlaybackLyrics(track, listOfNotNull(best) + matches)
                                    if (!best?.synced.isNullOrBlank() && best?.durationMs != null) break
                                }
                                best
                            }
                        }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        null
                    }
                    completed.send(result)
                }
            }
            var best: LyricsSearchResult? = null
            repeat(providers.size) {
                best = selectPlaybackLyrics(track, listOfNotNull(best, completed.receive()))
                if (!best?.synced.isNullOrBlank() && best?.durationMs != null) {
                    workers.forEach { it.cancel() }
                    return@coroutineScope best?.synced
                }
            }
            best?.synced?.takeIf(String::isNotBlank) ?: best?.plain?.takeIf(String::isNotBlank)
        }
    }

    fun search(provider: LyricsProvider, title: String, artist: String): List<LyricsSearchResult> {
        require(title.isNotBlank())
        val name = title.trim()
        val performer = artist.trim()
        val query = listOf(name, performer).filter(String::isNotBlank).joinToString(" ")
        return when (provider) {
            LyricsProvider.LRCLIB -> search(name, performer, URI.create("https://lrclib.net"))
            LyricsProvider.BETTER_LYRICS -> if (performer.isBlank()) emptyList() else {
                val data = lyricsJson("https://lyrics-api.boidu.dev", "/getLyrics", mapOf("s" to name, "a" to performer))
                listOfNotNull(candidate(provider, 0, name, performer, data?.stringAt("ttml"), true))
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
                                    uri.userInfo == null && uri.port in listOf(-1, 443)) lyricsText(uri) else null
                            }
                        }
                        candidate(provider, index.toLong(), data.stringAt("title") ?: name,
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
                        candidate(provider, index.toLong(), hit.stringAt("song") ?: name,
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
                    candidate(provider, id, hit.stringAt("name") ?: name, artists.joinToString(", ").ifBlank { performer },
                        text, true, hit.objectAt("album")?.stringAt("name").orEmpty(), hit.longAt("duration"))
                }
            }
            LyricsProvider.LYRICS_OVH -> if (performer.isBlank()) emptyList() else {
                val uri = URI("https", "api.lyrics.ovh", "/v1/${performer.replace("/", "%2F")}/${name.replace("/", "%2F")}", null)
                val text = lyricsText(URI.create(uri.toASCIIString().replace("%252F", "%2F")), "application/json")
                val data = text?.let { Json.parseToJsonElement(it) as? JsonObject }
                listOfNotNull(candidate(provider, 0, name, performer, data?.stringAt("lyrics"), false))
            }
        }
    }

    private fun paxsenix(query: String): List<LyricsSearchResult> {
        val provider = LyricsProvider.PAXSENIX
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
            candidate(provider, id, title, song.stringAt("artistName").orEmpty(), lyrics, true,
                song.stringAt("collectionName").orEmpty(), song.longAt("trackTimeMillis"))
        }.distinctBy { it.id }
        if (results.isEmpty()) failure?.let { throw it }
        return results
    }

    private fun candidate(
        provider: LyricsProvider, id: Long, title: String, artist: String,
        text: String?, timed: Boolean, album: String = "", duration: Long? = null,
    ): LyricsSearchResult? {
        if (text.isNullOrBlank()) return null
        val lines = parseLyrics(text)
        if (lines.none { it.text.isNotBlank() }) return null
        val synced = text.takeIf { timed && lines.any { it.timeMs != null } }
        val plain = if (synced == null) text else lines.joinToString("\n") { it.text }
        return LyricsSearchResult(id, title, artist, album, duration, plain, synced, false, provider)
    }

    private fun lyricsJson(base: String, path: String, params: Map<String, String> = emptyMap(), referer: String? = null): JsonObject? =
        lyricsText(appendUrl(URI.create(base), path, params), "application/json", referer)
            ?.let { Json.parseToJsonElement(it) as? JsonObject ?: throw IOException(tr("Не удалось прочитать ответ сервера")) }

    private fun lyricsText(uri: URI, accept: String = "*/*", referer: String? = null): String? {
        val response = send(Endpoint(uri), accept = accept, timeout = Duration.ofSeconds(9), referer = referer)
        return response.body().use { body ->
            if (response.statusCode() == 404) return null
            if (response.statusCode() != 200) throw IOException(tr("Сервер ответил с ошибкой HTTP {0}", response.statusCode()))
            val bytes = body.readNBytes(MAX_RESPONSE_BYTES + 1)
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException(tr("Слишком большой ответ сервера"))
            bytes.decodeToString()
        }
    }

    internal fun search(title: String, artist: String, base: URI): List<LyricsSearchResult> {
        require(title.isNotBlank()) { tr("Введи название композиции") }
        val params = buildMap {
            put("track_name", title.trim())
            if (artist.isNotBlank()) put("artist_name", artist.trim())
        }
        val response = send(Endpoint(appendUrl(base, "/api/search", params)), accept = "application/json", timeout = Duration.ofSeconds(9))
        val records = response.body().use { body ->
            when (val status = response.statusCode()) {
                200 -> Unit
                429 -> throw IOException(tr("LRCLIB ограничил число запросов. Попробуй чуть позже."))
                else -> throw IOException(tr("LRCLIB вернул ошибку HTTP {0}.", status))
            }
            val bytes = body.readNBytes(MAX_RESPONSE_BYTES + 1)
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException(tr("Ответ LRCLIB слишком большой."))
            try {
                Json.parseToJsonElement(bytes.decodeToString()) as? JsonArray
                    ?: throw IOException(tr("Не удалось прочитать результаты LRCLIB."))
            } catch (_: IllegalArgumentException) {
                throw IOException(tr("Не удалось прочитать результаты LRCLIB."))
            }
        }
        return records.mapNotNull { raw ->
            val record = raw as? JsonObject ?: return@mapNotNull null
            val id = record.longAt("id") ?: return@mapNotNull null
            val trackName = record.stringAt("trackName") ?: record.stringAt("name") ?: return@mapNotNull null
            val seconds = (record["duration"] as? JsonPrimitive)?.doubleOrNull
            val lyricsfile = LyricsfileParser.toEnhancedLrc(record.stringAt("lyricsfile"))
            val ordinarySync = record.stringAt("syncedLyrics")?.takeUnless(String::isBlank)
            val wordSync = lyricsfile?.takeIf { text -> parseLyrics(text).any { it.words.isNotEmpty() } }
            LyricsSearchResult(
                id = id,
                title = trackName,
                artist = record.stringAt("artistName").orEmpty(),
                album = record.stringAt("albumName").orEmpty(),
                durationMs = seconds?.takeIf { it.isFinite() && it >= 0 }?.times(1000)?.roundToLong(),
                plain = record.stringAt("plainLyrics"),
                synced = wordSync ?: ordinarySync ?: lyricsfile,
                instrumental = (record["instrumental"] as? JsonPrimitive)?.content == "true",
            )
        }.distinctBy { it.id }
    }

    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
}
