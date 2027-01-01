package pixelplayer.desktop.platform

import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.TypeRef
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusProperty
import org.freedesktop.dbus.annotations.DBusProperty.Access.READ
import org.freedesktop.dbus.annotations.PropertiesEmitsChangedSignal.EmitChangeSignal.FALSE
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.errors.InvalidMethodArgument
import org.freedesktop.dbus.errors.NotSupported
import org.freedesktop.dbus.errors.PropertyReadOnly
import org.freedesktop.dbus.errors.UnknownInterface
import org.freedesktop.dbus.errors.UnknownProperty
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.Variant
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.RepeatMode
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.artistCredits

private const val MEDIA_ROOT = "org.mpris.MediaPlayer2"
private const val MEDIA_PLAYER = "org.mpris.MediaPlayer2.Player"
private const val MEDIA_PATH = "/org/mpris/MediaPlayer2"

@DBusInterfaceName(MEDIA_ROOT)
@DBusProperty(name = "Identity", type = String::class, access = READ)
@DBusProperty(name = "DesktopEntry", type = String::class, access = READ)
@DBusProperty(name = "CanRaise", type = Boolean::class, access = READ)
@DBusProperty(name = "CanQuit", type = Boolean::class, access = READ)
@DBusProperty(name = "HasTrackList", type = Boolean::class, access = READ)
@DBusProperty(name = "SupportedUriSchemes", type = Array<String>::class, access = READ)
@DBusProperty(name = "SupportedMimeTypes", type = Array<String>::class, access = READ)
internal interface MprisRoot : DBusInterface {
    fun Raise()
    fun Quit()
}

@DBusInterfaceName(MEDIA_PLAYER)
@DBusProperty(name = "PlaybackStatus", type = String::class, access = READ)
@DBusProperty(name = "Metadata", type = MprisPlayer.MetadataType::class, access = READ)
@DBusProperty(name = "Position", type = Long::class, access = READ, emitChangeSignal = FALSE)
@DBusProperty(name = "Rate", type = Double::class)
@DBusProperty(name = "MinimumRate", type = Double::class, access = READ)
@DBusProperty(name = "MaximumRate", type = Double::class, access = READ)
@DBusProperty(name = "Volume", type = Double::class)
@DBusProperty(name = "LoopStatus", type = String::class)
@DBusProperty(name = "Shuffle", type = Boolean::class)
@DBusProperty(name = "CanControl", type = Boolean::class, access = READ, emitChangeSignal = FALSE)
@DBusProperty(name = "CanPlay", type = Boolean::class, access = READ)
@DBusProperty(name = "CanPause", type = Boolean::class, access = READ)
@DBusProperty(name = "CanGoNext", type = Boolean::class, access = READ)
@DBusProperty(name = "CanGoPrevious", type = Boolean::class, access = READ)
@DBusProperty(name = "CanSeek", type = Boolean::class, access = READ)
internal interface MprisPlayer : DBusInterface {
    interface MetadataType : TypeRef<Map<String, Variant<*>>>
    class Seeked(path: String, val position: Long) : DBusSignal(path, position)

    fun Play()
    fun Pause()
    fun PlayPause()
    fun Stop()
    fun Next()
    fun Previous()
    fun Seek(offset: Long)
    fun SetPosition(trackId: DBusPath, position: Long)
    fun OpenUri(uri: String)
}

internal class LinuxMediaSession(
    model: PlayerModel,
    raise: () -> Unit,
    quit: () -> Unit,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        scope.launch {
            try {
                DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
                    val player = MediaObject(model, scope, raise, quit)
                    bus.exportObject(player)
                    bus.requestBusName("$MEDIA_ROOT.toneshelf.instance${ProcessHandle.current().pid()}")
                    coroutineScope {
                        launch { player.publishArtwork() }
                        launch { model.seekEvents.collect { bus.sendMessage(MprisPlayer.Seeked(MEDIA_PATH, it.micros())) } }
                        var previous = player.playerChanges(model.playerState.value, player.artwork.value)
                        val mediaState = model.playerState.distinctUntilChanged(::sameMediaProperties)
                        combine(mediaState, player.artwork, player::playerChanges)
                            .distinctUntilChanged().collect { current ->
                                val changed = current.filter { (name, value) -> previous[name] != value }
                                previous = current
                                if (changed.isNotEmpty()) {
                                    bus.sendMessage(Properties.PropertiesChanged(MEDIA_PATH, MEDIA_PLAYER, changed, emptyList()))
                                }
                            }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                logger.log(System.Logger.Level.DEBUG, "Linux media controls unavailable", e)
            } catch (e: LinkageError) {
                logger.log(System.Logger.Level.DEBUG, "Linux media controls unavailable", e)
            }
        }
    }

    override fun close() = scope.cancel()

    private companion object {
        val logger: System.Logger = System.getLogger(LinuxMediaSession::class.java.name)
    }
}

private data class Artwork(val track: Track, val file: Path)

private class MediaObject(
    private val model: PlayerModel,
    private val scope: CoroutineScope,
    private val raise: () -> Unit,
    private val quit: () -> Unit,
) : MprisRoot, MprisPlayer, Properties {
    val artwork = MutableStateFlow<Artwork?>(null)
    private val state get() = model.playerState.value

    private val rootProperties = mapOf(
        "Identity" to Variant("ToneShelf"),
        "DesktopEntry" to Variant("toneshelf-ToneShelf"),
        "CanRaise" to Variant(true),
        "CanQuit" to Variant(true),
        "HasTrackList" to Variant(false),
        "SupportedUriSchemes" to Variant(emptyList<String>(), "as"),
        "SupportedMimeTypes" to Variant(emptyList<String>(), "as"),
    )

    override fun getObjectPath() = MEDIA_PATH

    override fun Raise() = perform(raise)
    override fun Quit() = perform(quit)
    override fun Play() = perform { if (!state.audio.playing) model.togglePlayback() }
    override fun Pause() = perform { if (state.audio.playing) model.togglePlayback() }
    override fun PlayPause() = perform(model::togglePlayback)
    override fun Stop() = perform(model::stopPlayback)
    override fun Next() = perform(model::nextFromMediaSession)
    override fun Previous() = perform { model.previousTrack(preservePlayback = true) }

    override fun Seek(offset: Long) = perform {
        val current = state
        val duration = current.durationMs()
        if (duration > 0) {
            val position = current.audio.positionMs + offset / 1000
            if (position > duration) model.nextFromMediaSession() else model.seek(position)
        }
    }

    override fun SetPosition(trackId: DBusPath, position: Long) = perform {
        val current = state
        val duration = current.durationMs()
        if (current.current.trackId() == trackId && duration > 0 && position in 0..duration.micros()) {
            model.seek(position / 1000)
        }
    }

    override fun OpenUri(uri: String): Unit = throw NotSupported("ToneShelf does not open files from MPRIS")

    @Suppress("UNCHECKED_CAST")
    override fun <A : Any?> Get(interfaceName: String, propertyName: String): A =
        properties(interfaceName)[propertyName]?.value as? A ?: throw UnknownProperty(propertyName)

    override fun GetAll(interfaceName: String): Map<String, Variant<*>> = properties(interfaceName)

    override fun <A : Any?> Set(interfaceName: String, propertyName: String, value: A) {
        if (propertyName !in properties(interfaceName)) throw UnknownProperty(propertyName)
        if (interfaceName == MEDIA_ROOT) throw PropertyReadOnly(propertyName)
        when (propertyName) {
            "Volume" -> {
                val volume = (value as? Double)?.takeIf(Double::isFinite) ?: throw InvalidMethodArgument(propertyName)
                perform { model.setVolume(volume.coerceIn(0.0, 1.0).toFloat()) }
            }
            "Shuffle" -> {
                val enabled = value as? Boolean ?: throw InvalidMethodArgument(propertyName)
                perform { if (state.shuffle != enabled) model.toggleShuffle() }
            }
            "LoopStatus" -> {
                val repeat = when (value) {
                    "None" -> RepeatMode.OFF
                    "Playlist" -> RepeatMode.ALL
                    "Track" -> RepeatMode.ONE
                    else -> throw InvalidMethodArgument(propertyName)
                }
                perform { repeat(RepeatMode.entries.size) { if (state.repeat != repeat) model.cycleRepeat() } }
            }
            "Rate" -> if (value != 1.0) throw NotSupported("ToneShelf uses a fixed playback rate")
            else -> throw PropertyReadOnly(propertyName)
        }
    }

    fun properties(interfaceName: String): Map<String, Variant<*>> = when (interfaceName) {
        MEDIA_ROOT -> rootProperties
        MEDIA_PLAYER -> state.let { playerChanges(it, artwork.value) + ("Position" to Variant(it.audio.positionMs.micros())) }
        else -> throw UnknownInterface(interfaceName)
    }

    fun playerChanges(state: PlayerState, artwork: Artwork?): Map<String, Variant<*>> {
        val track = state.current
        val hasTrack = track != null
        return mapOf(
            "PlaybackStatus" to Variant(when {
                state.audio.playing -> "Playing"
                hasTrack && (state.audio.source != null || state.audio.positionMs > 0) -> "Paused"
                else -> "Stopped"
            }),
            "Metadata" to Variant(metadata(state, artwork), "a{sv}"),
            "Rate" to Variant(1.0),
            "MinimumRate" to Variant(1.0),
            "MaximumRate" to Variant(1.0),
            "Volume" to Variant(state.volume.toDouble()),
            "Shuffle" to Variant(state.shuffle),
            "LoopStatus" to Variant(when (state.repeat) {
                RepeatMode.OFF -> "None"
                RepeatMode.ALL -> "Playlist"
                RepeatMode.ONE -> "Track"
            }),
            "CanControl" to Variant(true),
            "CanPlay" to Variant(hasTrack || state.tracks.isNotEmpty()),
            "CanPause" to Variant(hasTrack),
            "CanSeek" to Variant(hasTrack && state.durationMs() > 0),
            "CanGoNext" to Variant(hasTrack && (state.queue.isNotEmpty() || state.repeat == RepeatMode.ALL)),
            "CanGoPrevious" to Variant(hasTrack),
        )
    }

    suspend fun publishArtwork() {
        try {
            model.playerState.map { it.current to it.artworkRevision }.distinctUntilChanged().collectLatest { (track, _) ->
                removeArtwork()
                if (track == null) return@collectLatest
                val bytes = withContext(Dispatchers.Swing) { model.artwork(track) } ?: return@collectLatest
                runCatching {
                    val file = Files.createTempFile("toneshelf-cover-", null)
                    try {
                        Files.write(file, bytes)
                        artwork.value = Artwork(track, file)
                    } finally {
                        if (artwork.value?.file != file) Files.deleteIfExists(file)
                    }
                }
            }
        } finally {
            removeArtwork()
        }
    }

    private fun removeArtwork() {
        val previous = artwork.value
        artwork.value = null
        if (previous != null) runCatching { Files.deleteIfExists(previous.file) }
    }

    private fun perform(action: () -> Unit) {
        scope.launch(Dispatchers.Swing) { action() }
    }
}

private fun metadata(state: PlayerState, artwork: Artwork?): Map<String, Variant<*>> {
    val track = state.current ?: return emptyMap()
    return buildMap {
        put("mpris:trackid", Variant(track.trackId()))
        put("xesam:title", Variant(track.title))
        put("xesam:artist", Variant(track.artistCredits(), "as"))
        put("xesam:album", Variant(track.album))
        val duration = state.durationMs()
        if (duration > 0) put("mpris:length", Variant(duration.micros()))
        if (artwork?.track == track) put("mpris:artUrl", Variant(artwork.file.toUri().toASCIIString()))
    }
}

private fun PlayerState.durationMs(): Long =
    audio.durationMs.takeIf { audio.source == current?.path && it > 0 } ?: current?.durationMs ?: 0

private fun sameMediaProperties(first: PlayerState, second: PlayerState): Boolean =
    first.current == second.current &&
        first.audio.playing == second.audio.playing &&
        (first.audio.source != null || first.audio.positionMs > 0) ==
        (second.audio.source != null || second.audio.positionMs > 0) &&
        first.durationMs() == second.durationMs() &&
        first.volume == second.volume &&
        first.shuffle == second.shuffle &&
        first.repeat == second.repeat &&
        first.tracks.isEmpty() == second.tracks.isEmpty() &&
        first.queue.isEmpty() == second.queue.isEmpty()

private fun Track?.trackId(): DBusPath = DBusPath(
    if (this == null) "$MEDIA_PATH/TrackList/NoTrack"
    else "$MEDIA_PATH/track_${UUID.nameUUIDFromBytes(path.encodeToByteArray()).toString().replace('-', '_')}"
)

private fun Long.micros(): Long = coerceIn(0L, Long.MAX_VALUE / 1000) * 1000
