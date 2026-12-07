package pixelplayer.desktop.online

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.net.URI
import java.time.Duration
import java.time.Instant
import java.time.format.DateTimeFormatter
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlin.math.abs

data class MusicBrainzMatch(
    val title: String,
    val artist: String,
    val album: String,
    val recordingId: String,
    val releaseId: String?,
    val artistIds: List<String>,
    val durationMs: Long?,
    val score: Int,
    val year: Int,
)

object MusicBrainz {
    private val client = MusicBrainzClient(URI.create("https://musicbrainz.org"))

    fun lookup(title: String, artist: String, album: String, durationMs: Long): List<MusicBrainzMatch> =
        client.lookup(title, artist, album, durationMs)

    internal fun lookup(title: String, artist: String, album: String, durationMs: Long, base: URI): List<MusicBrainzMatch> =
        MusicBrainzClient(base).lookup(title, artist, album, durationMs)
}

internal class MusicBrainzUnavailable(val retryAt: Instant) :
    IOException(tr("MusicBrainz временно ограничил запросы."))

internal class MusicBrainzClient(private val base: URI) {
    private val lock = ReentrantLock()
    private var lastRequestAt: Long? = null
    private var retryAt: Instant? = null

    fun lookup(title: String, artist: String, album: String, durationMs: Long): List<MusicBrainzMatch> {
        if (title.isBlank() || artist.isBlank()) return emptyList()
        val query = "recording:\"${escapeLucene(title)}\" AND artist:\"${escapeLucene(artist)}\""
        val url = appendUrl(base, "/ws/2/recording", mapOf("query" to query, "fmt" to "json", "limit" to "12"))
        lock.lockInterruptibly()
        val response = try {
            retryAt?.takeIf { it.isAfter(Instant.now()) }?.let { throw MusicBrainzUnavailable(it) }
            lastRequestAt?.let {
                val wait = MIN_INTERVAL - (System.nanoTime() - it)
                if (wait > 0) TimeUnit.NANOSECONDS.sleep(wait)
            }
            lastRequestAt = System.nanoTime()
            requestRecordings(url)
        } finally {
            lock.unlock()
        }
        return rank(response, artist, album, durationMs)
    }

    private fun requestRecordings(url: URI): JsonObject {
        val response = send(Endpoint(url), accept = "application/json")
        return response.body().use { body ->
            when (val status = response.statusCode()) {
                200 -> Unit
                429, 503 -> {
                    val now = Instant.now()
                    val delay = musicBrainzRetryDelay(response.headers().firstValue("Retry-After").orElse(null), now)
                    val nextRequest = now.plus(delay)
                    retryAt = nextRequest
                    throw MusicBrainzUnavailable(nextRequest)
                }
                else -> throw IOException(tr("MusicBrainz ответил с ошибкой HTTP {0}.", status))
            }
            val bytes = body.readNBytes(MAX_RESPONSE_BYTES + 1)
            if (bytes.size > MAX_RESPONSE_BYTES) throw IOException(tr("Ответ MusicBrainz слишком большой."))
            try {
                Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
                    ?: throw IOException(tr("Не удалось прочитать ответ MusicBrainz."))
            } catch (_: IllegalArgumentException) {
                throw IOException(tr("Не удалось прочитать ответ MusicBrainz."))
            }
        }
    }

    private fun rank(response: JsonObject, artist: String, album: String, durationMs: Long): List<MusicBrainzMatch> {
        val matches = response.arrayAt("recordings").mapNotNull { item ->
            val recording = item as? JsonObject ?: return@mapNotNull null
            val id = recording.stringAt("id") ?: return@mapNotNull null
            val recordingTitle = recording.stringAt("title") ?: return@mapNotNull null
            val artistCredits = recording.arrayAt("artist-credit").filterIsInstance<JsonObject>()
            val creditedArtist = buildString {
                for (credit in artistCredits) {
                    append(credit.stringAt("name") ?: credit.objectAt("artist")?.stringAt("name").orEmpty())
                    val join = credit["joinphrase"] as? kotlinx.serialization.json.JsonPrimitive
                    append(join?.content?.takeIf { join.isString }.orEmpty())
                }
            }
            val artistIds = artistCredits.mapNotNull { it.objectAt("artist")?.stringAt("id") }
            val releases = recording.arrayAt("releases").filterIsInstance<JsonObject>()
            val release = releases.firstOrNull { it.stringAt("title").equals(album, ignoreCase = true) }
                ?: releases.firstOrNull { it.stringAt("status").equals("Official", ignoreCase = true) }
                ?: releases.firstOrNull()
            val date = release?.stringAt("date") ?: recording.stringAt("first-release-date").orEmpty()
            MusicBrainzMatch(
                title = recordingTitle,
                artist = creditedArtist,
                album = release?.stringAt("title").orEmpty(),
                recordingId = id,
                releaseId = release?.stringAt("id"),
                artistIds = artistIds,
                durationMs = recording.longAt("length")?.takeIf { it > 0 },
                score = (recording.longAt("score") ?: 0).coerceIn(0, 100).toInt(),
                year = date.take(4).toIntOrNull() ?: 0,
            )
        }
        return matches.distinctBy { it.recordingId }.sortedByDescending { match ->
            val albumBonus = if (album.isNotBlank() && match.album.equals(album, ignoreCase = true)) 12 else 0
            val artistBonus = if (match.artist.equals(artist, ignoreCase = true)) 8 else 0
            val durationBonus = if (durationMs <= 0 || match.durationMs == null) 0 else
                when (abs(match.durationMs - durationMs)) {
                    in 0..2500 -> 15
                    in 2501..10_000 -> 5
                    else -> -15
                }
            match.score + albumBonus + artistBonus + durationBonus
        }.take(8)
    }

    private fun escapeLucene(input: String): String = buildString {
        input.trim().forEach { char ->
            if (char in "+-&|!(){}[]^\"~*?:\\/") append('\\')
            append(char)
        }
    }

    companion object {
        private val MIN_INTERVAL = TimeUnit.MILLISECONDS.toNanos(1100)
        private const val MAX_RESPONSE_BYTES = 16 * 1024 * 1024
    }
}

internal fun musicBrainzRetryDelay(header: String?, now: Instant): Duration {
    val value = header?.trim().orEmpty()
    value.toLongOrNull()?.takeIf { it >= 0L }?.let { seconds ->
        return Duration.ofSeconds(seconds.coerceAtMost(Instant.MAX.epochSecond - now.epochSecond))
    }
    val date = runCatching { Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(value)) }.getOrNull()
    return if (date != null) Duration.between(now, date).coerceAtLeast(Duration.ZERO) else Duration.ofSeconds(15)
}
