package pixelplayer.desktop

import kotlinx.serialization.Serializable
import pixelplayer.desktop.audio.RepeatSection

@Serializable
data class SongMoment(
    val path: String,
    val atMs: Long,
    val name: String,
    val title: String,
    val artist: String,
    val endMs: Long? = null,
) {
    // Server URLs can contain credentials. Persist the library's stable key instead.
    internal fun valid() = path.isNotBlank() && "://" !in path &&
        (path.startsWith(SERVER_TRACK_PREFIX) || !path.startsWith("pixelplayer:")) &&
        atMs >= 0 && name.isNotBlank() && (endMs == null || endMs > atMs && endMs - atMs >= 500)

    internal fun section() = endMs?.takeIf { valid() }?.let { RepeatSection(atMs, it) }
}
