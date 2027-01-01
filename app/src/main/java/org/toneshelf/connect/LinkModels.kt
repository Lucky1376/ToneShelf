package org.toneshelf.connect

import java.io.File
import java.io.OutputStream
import java.io.RandomAccessFile
import java.security.KeyStore
import java.security.MessageDigest
import java.util.Base64
import java.util.UUID
import java.util.Locale
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

internal const val MAX_COVER_CHARS = 262_144
internal const val MAX_COVER_SIDE = 1536

// Keep the existing frame budget, even for detailed photos and older peers.
internal fun encodeLinkCover(sourceSide: Int, jpeg: (Int, Int) -> ByteArray?): String {
    var side = minOf(sourceSide, MAX_COVER_SIDE)
    var quality = 92
    while (side > 0) {
        val bytes = jpeg(side, quality) ?: return ""
        if (bytes.size in 1..MAX_COVER_CHARS / 4 * 3) return Base64.getEncoder().encodeToString(bytes)
        if (side <= 384) break
        side = side * 4 / 5
        quality = (quality - 4).coerceAtLeast(80)
    }
    return ""
}

internal val wireJson = Json { ignoreUnknownKeys = true }
internal fun newToken() = UUID.randomUUID().toString()
internal fun ByteArray.hex() = joinToString("") { "%02x".format(Locale.ROOT, it) }
internal fun String.digest() = MessageDigest.getInstance("SHA-256").digest(toByteArray()).hex()
internal fun String.label(limit: Int = 50) = replace(Regex("[\\p{Cc}\\p{Cf}]+"), " ").trim().take(limit)
internal val formats = setOf("mp3","aac","m4a","flac","m4b","wav","ogg","opus","alac","aiff","aif","aifc","wma","ape","wv","oga")
internal fun safeName(text: String): String {
    val part = text.label(110).replace(Regex("""[\\/:*?"<>|]+"""), "_").trim('.', ' ')
    return if (part.isEmpty() || part.substringBefore('.').matches(Regex("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]"))) "ToneShelf" else part
}

@Serializable internal data class Word(val ms: Long, val text: String)
@Serializable internal data class Line(val ms: Long, val text: String, val words: List<Word> = emptyList())
@Serializable internal data class Media(
    val key: String, val title: String, val artist: String = "", val album: String = "",
    val duration: Long = 0, val bytes: Long = 0, val ext: String = "", val hash: String = "",
    val cover: String = "", val lines: List<Line> = emptyList(),
) {
    fun valid() = key.length in 1..96 && title.length in 1..256 && artist.length <= 256 && album.length <= 256 &&
        duration in 0..604_800_000L && bytes in 1..8_589_934_592L && ext in formats &&
        cover.length <= MAX_COVER_CHARS && lines.size <= 3000 && lines.all { it.text.length <= 4096 && it.words.size <= 512 }
    fun brief() = copy(lines = emptyList(), cover = "")
    val filename get() = safeName(listOf(artist,title).filter { it.isNotBlank() }.joinToString(" – ")) + "." + ext
}

internal data class LocalAudio(
    val id: String, val file: File, val title: String, val artist: String, val album: String, val duration: Long,
) {
    fun info(key: String = newToken()) = Media(key, title.label(256).ifEmpty { "Track" }, artist.label(256),
        album.label(256), duration.coerceAtLeast(0), file.length(), file.extension.lowercase(Locale.ROOT))
    fun available() = file.extension.lowercase(Locale.ROOT) in formats && file.isFile && file.canRead() && file.length() > 0
    fun similar(other: Media) = title.trim().equals(other.title.trim(),true) &&
        artist.trim().equals(other.artist.trim(),true) && kotlin.math.abs(duration-other.duration) <= 3000
    fun block(at: Long): ByteArray = RandomAccessFile(file, "r").use {
        require(at in 0 until it.length())
        it.seek(at)
        ByteArray(minOf(BLOCK.toLong(), it.length() - at).toInt()).also(it::readFully)
    }
}

@Serializable internal data class RoomEntry(
    val key: String, val title: String, val artist: String = "", val by: String = "", val duration: Long = 0,
) {
    val label get() = listOf(title, artist, by).filter { it.isNotBlank() }.joinToString(" · ")
    fun valid() = key.length in 1..96 && title.length in 1..256 && artist.length <= 256 && by.length <= 50 &&
        duration in 0..604_800_000L
}

@Serializable internal data class Playback(
    val media: Media? = null, val position: Long = 0, val playing: Boolean = false,
    val by: String = "", val queue: List<String> = emptyList(), val download: Boolean = false,
    val volume: Float = 1f, val buffered: Boolean = false,
)
internal data class Sample(val track: LocalAudio?, val position: Long, val playing: Boolean,
    val queue: List<String> = emptyList(), val volume: Float = 1f, val service: Boolean = false,
    val lyrics: List<Line> = emptyList())
internal data class DeckTime(val position: Long, val playing: Boolean, val buffering: Boolean = false, val ended: Boolean = false, val failed: Boolean = false)
internal interface LinkDeck {
    fun open(url: String, ms: Long, play: Boolean, duration: Long)
    fun sample(): DeckTime
    fun seek(ms: Long)
    fun play(on: Boolean)
    fun volume(value: Float)
    fun rate(value: Float)
    fun stop()
    fun close()
}

@Serializable internal data class ListenEvent(
    val event: String, val source: String, val device: String, val hash: String,
    val start: Long, val length: Long, val counted: Boolean, val skip: Boolean = false,
)
internal data class LocalListen(val track: String, val at: Long, val length: Long, val counted: Boolean, val skip: Boolean = false)
@Serializable internal data class Packet(
    val type: String, val id: String = "", val text: String = "", val key: String = "",
    val number: Long = 0L, val flag: Boolean = false, val media: Media? = null, val now: Playback? = null,
    val list: List<String> = emptyList(), val events: List<ListenEvent> = emptyList(),
    val tracks: List<RoomEntry> = emptyList(),
    val pinSync: Boolean = false, val pins: List<org.toneshelf.library.HomePin> = emptyList(),
)
@Serializable internal data class PeerSettings(
    val id: String, val name: String, val address: String, val enabled: Boolean = true,
    val stats: Boolean = false, val files: Boolean = false, val remote: Boolean = false,
    val lastSync: Long = 0, val pins: Boolean = false,
)
@Serializable internal data class LinkOptions(
    val name: String, val nick: String = "", val avatar: Int = 0, val enabled: Boolean = false,
    val folder: String = "", val folderLabel: String = "", val peers: List<PeerSettings> = emptyList(),
    val roomName: String = "", val visible: Boolean = true, val downloads: Boolean = false,
    val showHistory: Boolean = true,
)
internal data class Nearby(val name: String, val address: String, val room: Boolean, val stamp: Long, val id: String)
internal data class Visitor(val id: String, val name: String, val avatar: Int, val permitted: Boolean = false)
internal data class Pending(val id: String, val name: String, val code: String, val room: Boolean, val incoming: Boolean)
internal data class Duplicate(val peer: String, val track: Media, val existing: String)
@Serializable internal data class Played(val title: String, val artist: String, val by: String, val at: Long)
internal data class LinkUi(
    val options: LinkOptions, val ready: Boolean = false, val panel: Boolean = false, val tab: Int = 0,
    val addresses: List<String> = emptyList(), val nearby: List<Nearby> = emptyList(),
    val hosting: Boolean = false, val host: String? = null, val visitors: List<Visitor> = emptyList(),
    val requests: List<Pending> = emptyList(), val connected: Set<String> = emptySet(),
    val allowed: Boolean = false, val roomTitle: String = "", val hostName: String = "",
    val remote: String? = null, val mirror: Boolean = false, val watching: Set<String> = emptySet(),
    val handoff: Pair<String, String>? = null,
    val availableRemote: Set<String> = emptySet(), val availableFiles: Set<String> = emptySet(),
    val queue: List<RoomEntry> = emptyList(), val ownQueue: List<String> = emptyList(),
    val now: Playback = Playback(), val history: List<Played> = emptyList(),
    val message: String = "", val progress: Float? = null, val duplicate: Duplicate? = null,
    val reaction: String = "", val syncing: Boolean = false, val local: LocalAudio? = null,
    val localService: Boolean = false, val loading: Boolean = false, val addressing: Boolean = false,
    val receiving: Boolean = false, val hasOverride: Boolean = false,
    val invite: Invitation? = null, val downloadKey: String? = null, val savedKey: String? = null,
    val folderIssue: Boolean = false, val outputVolume: Float = .8f, val listeningPaused: Boolean = false,
) {
    val room get() = hosting || host != null
    val takesPlayback get() = host != null || hasOverride || remote != null
    val canControl get() = host == null
    val hasSharedQueue get() = takesPlayback || hosting && queue.isNotEmpty()
    val nextUp get() = queue + now.queue.map { title -> RoomEntry("", title.label(130)) }
    val playingHere get() = now.playing && !listeningPaused
    val sendableSong get() = local?.takeIf {
        !takesPlayback && !localService && options.enabled && options.peers.any { peer -> peer.enabled }
    }
    val canDownload get() = host != null && now.download && now.media != null
    val active get() = room || remote != null || watching.isNotEmpty()
}

internal interface LinkPlatform {
    val root: File
    val name: String
    val ru: Boolean
    fun identity(): KeyStore.PrivateKeyEntry
    fun multicast(enabled: Boolean) {}
    fun snapshot(): Sample
    fun localTracks(): List<LocalAudio>
    fun historyTracks(): List<LocalAudio> = localTracks()
    fun command(name: String, value: Long)
    fun startHere(track: LocalAudio, position: Long)
    fun feedback(message: String)
    fun deck(): LinkDeck
    suspend fun details(local: LocalAudio, media: Media): Media
    fun homePins(): List<org.toneshelf.library.HomePin> = emptyList()
    fun mergePins(entries: List<org.toneshelf.library.HomePin>) {}
    suspend fun history(): List<LocalListen>
    fun updated()
    fun checkFolder(folder: String, size: Long): Boolean
    // null means no match. A match with an unknown size (-1) still needs confirmation.
    fun existingSize(folder: String, device: String, song: Media): Long? = null
    suspend fun save(folder: String, device: String, song: Media, write: suspend (OutputStream) -> Unit): LocalAudio?
}

internal const val BLOCK = 262144
internal const val LAN_PORT = 42157
internal const val LINK_VERSION = "TS12"
