package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*
import org.toneshelf.connect.*
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.RepeatMode
import pixelplayer.desktop.audio.*
import pixelplayer.desktop.library.*
import java.awt.Toolkit
import java.awt.datatransfer.StringSelection
import java.io.File
import java.io.OutputStream
import java.nio.file.Files
import java.nio.file.Path
@Composable internal fun DesktopLinkDialog(hub: LinkHub, library: () -> Unit, devices: () -> Unit) {
    LinkAlerts(hub)
    val page by remember(hub) { hub.state.map { if(it.panel) it.tab else -1 }.distinctUntilChanged() }.collectAsState(-1)
    LaunchedEffect(page) { if (page == 1) devices() }
    if (page != 0) return
    Dialog(onDismissRequest = hub::hide, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        pixelplayer.desktop.ui.MenuPresence()
        var keyboard by remember { mutableStateOf(false) }
        Surface(Modifier.widthIn(max = 540.dp).fillMaxWidth(.96f).heightIn(max = 780.dp).fillMaxHeight(.95f)
            .trackInputMode { keyboard = it },
            shape = RoundedCornerShape(30.dp), tonalElevation = 3.dp) {
            CompositionLocalProvider(LocalKeyboardFocus provides keyboard) {
                DesktopLinkContent(hub, hub::hide) { hub.hide(); library() }
            }
        }
    }
}

@Composable internal fun DesktopDeviceSettings(hub: LinkHub, back: () -> Unit) {
    DisposableEffect(hub) {
        hub.open(1)
        onDispose { if (hub.state.value.tab == 1) hub.hide() }
    }
    LaunchedEffect(hub) {
        hub.state.first { it.panel && it.tab == 0 }
        back()
    }
    DesktopLinkContent(hub, back, back)
}

@Composable private fun DesktopLinkContent(hub: LinkHub, back: () -> Unit, library: () -> Unit) {
    LinkPane(hub, Modifier.fillMaxSize().padding(vertical = 12.dp),
        folder = { selectFolder()?.let { hub.folder(it.toString(), it.toString()) } },
        copy = { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(it), null) },
        back = back, library = library)
}

internal val Media.liveId get() = "pixelplayer:room:" + key.digest() + if (cover.isEmpty()) "" else ":art" + cover.hashCode().toString(16)
internal val Track.live get() = path.startsWith("pixelplayer:room:")

internal fun PlayerState.presentLink(link: LinkUi): PlayerState {
    if (!link.takesPlayback) return this
    val now = link.now
    val media = now.media
    val track = media?.let { Track(it.liveId, it.title, it.artist, it.album, it.duration) }
    val lines = media?.lines.orEmpty().map { row ->
        var cursor = 0
        val words = row.words.mapIndexedNotNull { i, part ->
            val text = part.text.trim()
            val index = row.text.indexOf(text, cursor)
            if (index < 0 || text.isEmpty()) return@mapIndexedNotNull null
            cursor = index + text.length
            LyricWord(part.ms, text, index, row.words.getOrNull(i+1)?.ms)
        }
        LyricLine(row.ms.takeIf { it >= 0 }, row.text, words)
    }
    return copy(current = track, audio = AudioState(track?.path, now.position, media?.duration ?: 0L, link.playingHere, now.buffered),
        volume = if (link.remote != null && !link.mirror) now.volume else link.outputVolume,
        queue = if (link.hasOverride) queue else emptyList(), shuffle = false, repeat = RepeatMode.OFF,
        section = null, lyrics = lines, lyricsText = lines.joinToString("\n") { it.text }, lyricsOffsetMs = 0L, fileInfo = null)
}

internal fun Track.audioFile() = LocalAudio(path, File(path), title, artist, album, durationMs)
internal fun LocalAudio.asTrack() = Track(id, title, artist, album, duration)
internal fun List<LyricLine>.shareLines(offset: Long = 0L) = map { line ->
    Line(line.timeMs?.plus(offset) ?: -1, line.text, line.words.map { Word(it.timeMs + offset, it.text) })
}

internal fun MusicLibrary.shareDetails(track: Track, media: Media, localArtwork: (Track) -> ByteArray?): Media {
    val cover = runCatching { localArtwork(track)?.let(::linkCover) }.getOrNull().orEmpty()
    val lines = runCatching { parseLyrics(lyrics(track).orEmpty()).shareLines() }.getOrDefault(emptyList())
    return media.copy(cover = cover, lines = lines)
}

internal suspend fun saveSharedFile(folder: String, device: String, song: Media, write: suspend (OutputStream) -> Unit): LocalAudio {
    val root = Path.of(folder).toRealPath()
    val dir = Files.createDirectories(root.resolve(safeName(device))).toRealPath()
    require(dir.parent == root && song.valid())
    val tmp = Files.createTempFile(dir, ".toneshelf-", ".part")
    try {
        Files.newOutputStream(tmp).buffered().use { write(it) }
        require(Files.size(tmp) == song.bytes)
        val base = song.filename.substringBeforeLast('.')
        // Linux port: duplicate names follow filesystem case sensitivity here and in PlayerModel.existingSize.
        var file = dir.resolve(song.filename)
        var i = 1
        while (Files.exists(file)) file = dir.resolve("$base (" + ++i + ")." + song.ext)
        Files.move(tmp, file)
        return LocalAudio(file.toString(), file.toFile(), song.title, song.artist, song.album, song.duration)
    } finally {
        Files.deleteIfExists(tmp)
    }
}

// Linux port: the room and remote mirror use the main player's selected route in shared mode.
// Verify that the Linux sink reports presented frames across pause, seek and route changes.
internal class DesktopLinkDeck(
    scope: CoroutineScope, outputs: AudioOutputProvider, route: StateFlow<AudioOutputSelection>
) : LinkDeck {
    @Volatile private var durationMs = 0L
    @Volatile private var speed = 1f
    private val engine = AudioEngine(FfmpegDecoder(serverDurationMs = { durationMs.takeIf { it > 0 } }),
        object : AudioOutputProvider {
            override fun inventory() = outputs.inventory()
            override fun open(id: String?) = RoomOutput(outputs.open(id)) { speed }
        })
    private var current = ""
    private var stopped: AudioEvent? = null
    private val routing = scope.launch(start = CoroutineStart.UNDISPATCHED) {
        route.collect { engine.followOutput(it) }
    }
    private val events = scope.launch {
        engine.events.collect { if (it.source == current) stopped = it }
    }

    override fun open(url: String, ms: Long, play: Boolean, duration: Long) {
        durationMs = duration
        current = url
        stopped = null
        engine.play(url, ms)
        if (!play) engine.pause()
    }
    override fun sample() = engine.state.value.let {
        DeckTime(it.positionMs, it.playing, it.buffering, stopped is AudioEvent.Ended, stopped is AudioEvent.Failed)
    }
    override fun seek(ms: Long) { stopped = null; engine.seek(ms) }
    override fun play(on: Boolean) { if (on) engine.resume() else engine.pause() }
    override fun volume(value: Float) { engine.setVolume(value) }
    override fun rate(value: Float) { speed = value }
    override fun stop() { current = ""; engine.stop() }
    override fun close() { routing.cancel(); events.cancel(); engine.close() }
}
