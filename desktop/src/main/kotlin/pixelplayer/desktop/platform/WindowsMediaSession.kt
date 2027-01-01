package pixelplayer.desktop.platform

import com.sun.jna.Native
import com.sun.jna.Platform
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.RepeatMode
import java.awt.Window
import java.util.concurrent.Executors

/**
 * Publishes the active player, including the room or remote track, through Windows SMTC.
 * Linux port: check the equivalent playerState and media key handling in LinuxMediaSession (MPRIS).
 */
internal class WindowsMediaSession(
    model: PlayerModel,
    window: Window,
) : AutoCloseable {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Swing)

    init {
        if (Platform.isWindows()) {
            scope.launch {
                while (!window.isDisplayable) delay(50)
                val hwnd = try {
                    Native.getComponentPointer(window)
                } catch (_: IllegalStateException) {
                    return@launch
                }
                val worker = Executors.newSingleThreadExecutor { task ->
                    Thread(task, "pixelplayer-windows-media").apply { isDaemon = true }
                }.asCoroutineDispatcher()
                var session: Smtc? = null
                try {
                    withContext(worker) {
                        session = Smtc.open(hwnd) { action ->
                            scope.launch {
                                when (action) {
                                    MediaAction.PLAY -> if (!model.playerState.value.audio.playing) model.togglePlayback()
                                    MediaAction.PAUSE -> if (model.playerState.value.audio.playing) model.togglePlayback()
                                    MediaAction.NEXT -> model.next()
                                    MediaAction.PREVIOUS -> model.previous()
                                }
                            }
                        }
                    }
                    val native = checkNotNull(session)
                    launch {
                        model.playerState.map { it.current }.distinctUntilChanged().collectLatest { track ->
                            if (track != null) {
                                try {
                                    withContext(worker) { native.updateMetadata(track.title, track.artist, track.album) }
                                    model.artwork(track)?.let { image ->
                                        withContext(worker) { native.updateMetadata(track.title, track.artist, track.album, image) }
                                    }
                                } catch (e: CancellationException) {
                                    throw e
                                } catch (e: Exception) {
                                    logger.log(System.Logger.Level.DEBUG, "Could not publish track information to Windows", e)
                                }
                            }
                        }
                    }
                    model.playerState.map {
                        MediaPlayback(it.audio.playing, it.current != null, it.queue.isNotEmpty() || it.repeat == RepeatMode.ALL)
                    }.distinctUntilChanged().collect { state ->
                        withContext(worker) { native.updatePlayback(state.playing, state.hasTrack, state.hasNext) }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    logger.log(System.Logger.Level.DEBUG, "Windows media controls unavailable", e)
                } catch (e: LinkageError) {
                    logger.log(System.Logger.Level.DEBUG, "Windows media controls unavailable", e)
                } finally {
                    try {
                        withContext(NonCancellable + worker) { session?.close() }
                    } finally {
                        worker.close()
                    }
                }
            }
        }
    }

    override fun close() {
        scope.cancel()
    }

    private data class MediaPlayback(val playing: Boolean, val hasTrack: Boolean, val hasNext: Boolean)

    private companion object {
        val logger: System.Logger = System.getLogger(WindowsMediaSession::class.java.name)
    }
}
