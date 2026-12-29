package pixelplayer.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pixelplayer.desktop.online.replaceFile
import java.nio.file.Files
import java.nio.file.Path

@Serializable
data class PlayerStyle(
    val name: String,
    val theme: Boolean?,
    val appearance: AppearanceSettings,
    val lyrics: PlaybackSettings,
) {
    internal fun normalized(): PlayerStyle = copy(
        name = name.trim(),
        appearance = appearance.normalized().copy(minimizeBehavior = MinimizeBehavior.TASKBAR,
            artistAlbumCoverFallback = false, artworkQuality = ArtworkQuality.BALANCED),
        lyrics = lyrics.normalized().copy(rememberPosition = true, seekStepSeconds = 5),
    )

    internal fun applyTo(state: PlayerState): PlayerState = state.copy(
        dark = theme,
        appearance = appearance.normalized().copy(minimizeBehavior = state.appearance.minimizeBehavior,
            artistAlbumCoverFallback = state.appearance.artistAlbumCoverFallback, artworkQuality = state.appearance.artworkQuality),
        playback = lyrics.normalized().copy(rememberPosition = state.playback.rememberPosition,
            seekStepSeconds = state.playback.seekStepSeconds),
    )

    internal fun write(path: Path) {
        require(validStyleName(name))
        writeExport(path) { Files.writeString(it, Json.encodeToString(normalized())) }
    }

    companion object {
        internal fun capture(name: String, state: PlayerState) =
            PlayerStyle(name, state.dark, state.appearance, state.playback).normalized()

        internal fun read(path: Path): PlayerStyle {
            require(Files.isRegularFile(path))
            val bytes = Files.newInputStream(path).use { it.readNBytes(32_769) }
            require(bytes.size in 1..32_768)
            val preset = Json.decodeFromString<PlayerStyle>(bytes.decodeToString(throwOnInvalidSequence = true)).normalized()
            require(validStyleName(preset.name))
            return preset
        }
    }
}

internal fun validStyleName(name: String) = name.isNotBlank() && name.length <= 64 && name.none(Char::isISOControl)

internal fun writeExport(path: Path, write: (Path) -> Unit) {
    val target = path.toAbsolutePath()
    val temp = Files.createTempFile(target.parent, ".toneshelf-", ".tmp")
    try {
        write(temp)
        replaceFile(temp, target)
    } finally {
        Files.deleteIfExists(temp)
    }
}
