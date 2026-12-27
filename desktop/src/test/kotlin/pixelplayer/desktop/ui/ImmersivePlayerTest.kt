@file:OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@file:Suppress("DEPRECATION", "DEPRECATION_ERROR")

package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.input.pointer.PointerButton
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.PointerKeyboardModifiers
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getAllSemanticsNodes
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.unit.dp
import java.nio.file.Path
import javax.imageio.ImageIO
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.yield
import org.junit.jupiter.api.io.TempDir
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.Visualizer
import pixelplayer.desktop.audio.SoundFrame
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track

class ImmersivePlayerTest {
    @Test
    fun surroundingEffectsFollowTheCoverCorners() = runBlocking(Dispatchers.Swing) {
        fun cornerPixels(mode: Visualizer, shape: Shape): Int {
            val scene = ImageComposeScene(200, 200, coroutineContext = Dispatchers.Swing) {
                PixelTheme(true, 252f) {
                    Spacer(Modifier.fillMaxSize().coverVisualizer(mode, AudioVisuals(), shape, 156.dp, 8))
                }
            }
            try {
                val image = scene.render().use { frame ->
                    frame.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
                }
                return (1..21).sumOf { x -> (1..21).count { y -> image.getRGB(x, y) ushr 24 != 0 } }
            } finally {
                scene.close()
            }
        }
        for (mode in listOf(Visualizer.RINGS, Visualizer.BLOOM, Visualizer.RAYS, Visualizer.GLOW, Visualizer.ECHO)) {
            assertTrue(cornerPixels(mode, RoundedCornerShape(8.dp)) > 0, mode.name)
            assertEquals(0, cornerPixels(mode, CircleShape), mode.name)
        }
    }

    @Test
    fun liveCoverClipsArtworkAndRaysRespondToSound() = runBlocking(Dispatchers.Swing) {
        for (mode in listOf(Visualizer.LIVE_COVER, Visualizer.RAYS)) {
            val live = mode == Visualizer.LIVE_COVER
            val visuals = AudioVisuals()
            val scene = ImageComposeScene(200, 200, coroutineContext = Dispatchers.Swing) {
                PixelTheme(true, 252f) {
                    val effect = Modifier.fillMaxSize().coverVisualizer(mode, visuals, CircleShape,
                        if (live) 200.dp else 156.dp, 8)
                    Spacer(if (live) effect.background(Color.Red) else effect)
                }
            }
            try {
                fun pixels() = scene.render().use { frame ->
                    val image = frame.encodeToData()!!.use { ImageIO.read(it.bytes.inputStream()) }
                    assertEquals(if (live) 255 else 0, image.getRGB(100, 100) ushr 24)
                    assertEquals(0, image.getRGB(0, 0) ushr 24)
                    (0 until 200).sumOf { x -> (0 until 200).count { y -> image.getRGB(x, y) ushr 24 > 127 } }
                }
                val quiet = pixels()
                visuals.sound = SoundFrame(10, bass = 1f, beat = 1f)
                yield()
                assertTrue(pixels() > quiet, mode.name)
            } finally {
                scene.close()
            }
        }
    }

    @Test
    fun audioResponseFollowsElapsedTimeAcrossRefreshRatesAndResetsOnSeek() {
        val start = SoundFrame(0)
        val hit = SoundFrame(10, bass = 1f, beat = 1f)
        val expected = start.follow(hit, 1f / 12)
        for (fps in listOf(60, 120, 144)) {
            var sample = start
            repeat(fps / 12) { sample = sample.follow(hit, 1f / fps) }
            assertEquals(expected.beat, sample.beat, .00001f)
            assertTrue(sample.follow(start, 1f / fps).bass in 0f..<sample.bass)
            assertEquals(SoundFrame(8000), sample.follow(SoundFrame(8000), 1f / fps))
        }
    }

    @Test
    fun openEffectsAndChangeVisualizerFromFullscreen(@TempDir profile: Path) = runBlocking(Dispatchers.Swing) {
        PlayerModel(profile).use { model ->
            withTimeout(10_000) { model.startupReady.first { it } }
            val song = Track("local", "Track", "Artist", "Album")
            val scene = ImageComposeScene(1250, 745, coroutineContext = Dispatchers.Swing) {
                val state by model.state.collectAsState()
                PixelTheme(true, 252f) {
                    CompositionLocalProvider(LocalPixelMotion provides false) {
                        ImmersivePlayer(state.copy(current = song), model, null, {}, null, emptyList(), {})
                    }
                }
            }
            try {
                var time = System.nanoTime()
                suspend fun settle() {
                    repeat(10) {
                        yield()
                        time += 50_000_000L
                        scene.render(time).close()
                    }
                }
                suspend fun click(label: String) {
                    val title = tr(label)
                    val point = scene.semanticsOwners.flatMap { it.getAllSemanticsNodes(mergingEnabled = true) }.single { node ->
                        node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.replace('\u00a0', ' ') == title } == true ||
                            node.config.getOrNull(SemanticsProperties.ContentDescription)?.contains(title) == true
                    }.boundsInWindow.center
                    scene.sendPointerEvent(PointerEventType.Move, point)
                    scene.sendPointerEvent(PointerEventType.Press, point, button = PointerButton.Primary)
                    scene.sendPointerEvent(PointerEventType.Release, point, button = PointerButton.Primary)
                    settle()
                }
                settle()
                val art = Offset(320f, 183f)
                val original = model.state.value.appearance
                scene.sendPointerEvent(PointerEventType.Scroll, art, scrollDelta = Offset(0f, -1f))
                settle()
                assertEquals(original.scene, model.state.value.appearance.scene)
                scene.sendPointerEvent(PointerEventType.Scroll, art, scrollDelta = Offset(0f, -1f),
                    keyboardModifiers = PointerKeyboardModifiers(isCtrlPressed = true))
                settle()
                assertEquals(1.05f, model.state.value.appearance.scene.artworkScale)
                scene.sendPointerEvent(PointerEventType.Press, art, button = PointerButton.Secondary)
                scene.sendPointerEvent(PointerEventType.Release, art, button = PointerButton.Secondary)
                settle()
                click("Круг")
                assertEquals(pixelplayer.desktop.ArtworkShape.CIRCLE, model.state.value.appearance.artworkShape)
                assertEquals(original.artworkCornerRadiusDp, model.state.value.appearance.artworkCornerRadiusDp)
                // Exercise the real popup. Rendering its content alone skips menu measurement.
                click("Фон и визуализатор")
                click("Волны")
                assertEquals(Visualizer.WAVES, model.state.value.appearance.visualizer)
                click("Живая обложка")
                assertEquals(Visualizer.LIVE_COVER, model.state.value.appearance.visualizer)
                click("Лучи")
                assertEquals(Visualizer.RAYS, model.state.value.appearance.visualizer)
            } finally {
                scene.close()
            }
        }
    }
}
