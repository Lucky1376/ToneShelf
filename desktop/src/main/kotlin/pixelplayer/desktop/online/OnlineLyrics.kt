package pixelplayer.desktop.online

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.net.URI
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.doubleOrNull
import kotlin.math.roundToLong

data class LyricsSearchResult(
    val id: Long,
    val title: String,
    val artist: String,
    val album: String,
    val durationMs: Long?,
    val plain: String?,
    val synced: String?,
    val instrumental: Boolean,
)

object OnlineLyrics {
    fun search(title: String, artist: String): List<LyricsSearchResult> =
        search(title, artist, URI.create("https://lrclib.net"))

    internal fun search(title: String, artist: String, base: URI): List<LyricsSearchResult> {
        require(title.isNotBlank()) { tr("Введи название композиции") }
        val params = buildMap {
            put("track_name", title.trim())
            if (artist.isNotBlank()) put("artist_name", artist.trim())
        }
        val response = send(Endpoint(appendUrl(base, "/api/search", params)), accept = "application/json")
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
            LyricsSearchResult(
                id = id,
                title = trackName,
                artist = record.stringAt("artistName").orEmpty(),
                album = record.stringAt("albumName").orEmpty(),
                durationMs = seconds?.takeIf { it.isFinite() && it >= 0 }?.times(1000)?.roundToLong(),
                plain = record.stringAt("plainLyrics"),
                synced = record.stringAt("syncedLyrics"),
                instrumental = (record["instrumental"] as? JsonPrimitive)?.content == "true",
            )
        }.distinctBy { it.id }
    }

    private const val MAX_RESPONSE_BYTES = 2 * 1024 * 1024
}
