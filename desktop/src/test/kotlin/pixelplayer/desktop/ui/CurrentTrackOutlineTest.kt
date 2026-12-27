@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.jupiter.api.io.TempDir
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.Track
import java.nio.file.Path

class CurrentTrackOutlineTest {
    @Test
    fun miniPlayerKeepsAlbumAndTitleTargetsSeparate(@TempDir profile: Path) = runBlocking(Dispatchers.Swing) {
        PlayerModel(profile).use { model ->
            withTimeout(10_000) { model.startupReady.first { it } }
            val state = PlayerState(current = Track("local", "Track", "Artist", "Album"))
            var albums = 0
            var players = 0
            val scene = ImageComposeScene(520, 90, coroutineContext = Dispatchers.Swing) {
                PixelTheme(true, 252f) {
                    CompositionLocalProvider(LocalPixelMotion provides false) {
                        MiniPlayer(state, model, null, open = { players++ }, openAlbum = { albums++ })
                    }
                }
            }
            try {
                suspend fun coverPixel(): Int {
                    repeat(4) { yield(); scene.render().close() }
                    return scene.render().use { image ->
                        image.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()).getRGB(25, 40) }
                    }
                }
                val before = coverPixel()
                val art = Offset(40f, 40f)
                scene.sendPointerEvent(PointerEventType.Move, art)
                assertEquals(before, coverPixel())
                for (target in listOf(art, Offset(130f, 32f))) {
                    scene.sendPointerEvent(PointerEventType.Press, target, button = PointerButton.Primary)
                    scene.sendPointerEvent(PointerEventType.Release, target, button = PointerButton.Primary)
                }
                assertEquals(1, albums)
                assertEquals(1, players)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun currentRowKeepsItsPillAndTintWhenPlaybackControlsTakeFocus() = runBlocking(Dispatchers.Swing) {
        var current by mutableStateOf(true)
        var playing by mutableStateOf(true)
        val control = FocusRequester()
        val scene = ImageComposeScene(440, 140, coroutineContext = Dispatchers.Swing) {
            PixelTheme(true, 252f) {
                CompositionLocalProvider(LocalPixelMotion provides false) {
                    Column {
                        MusicTrackRow("Track", "Artist", "1:36", 1, current, playing, true, {}, {}, {}) {}
                        ToolIcon(Glyph.Pause, "Pause", Modifier.focusRequester(control)) { playing = false }
                    }
                }
            }
        }
        try {
            fun frame(): java.awt.image.BufferedImage {
                scene.render().close()
                return scene.render().use { image ->
                    image.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
                }
            }
            val initial = frame()
            val tint = initial.getRGB(220, 8)
            assertEquals(tint, initial.getRGB(220, 1))
            assertEquals(0, initial.getRGB(7, 6) ushr 24)
            control.requestFocus()
            val button = Offset(24f, 85f)
            scene.sendPointerEvent(PointerEventType.Press, button, button = PointerButton.Primary)
            scene.sendPointerEvent(PointerEventType.Release, button, button = PointerButton.Primary)
            val paused = frame()
            assertEquals(tint, paused.getRGB(220, 8))
            assertEquals(0, paused.getRGB(7, 6) ushr 24)
            assertEquals(false, playing)
            current = false
            val inactive = frame()
            assertNotEquals(tint, inactive.getRGB(220, 8))
            assertEquals(255, inactive.getRGB(7, 6) ushr 24)
        } finally {
            scene.close()
        }
    }
}
