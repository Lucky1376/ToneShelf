package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.addOutline
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.AppearanceSettings
import pixelplayer.desktop.PlayerAlignment
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.Visualizer
import pixelplayer.desktop.audio.SoundFrame
import pixelplayer.desktop.audio.SoundMeter
import pixelplayer.desktop.i18n.tr
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.sin

@Composable
internal fun AudioVisualOptions(settings: AppearanceSettings, model: PlayerModel, contentWidth: Dp? = null) {
    Text(tr("Визуализатор"), style = MaterialTheme.typography.titleSmall)
    val modes = listOf(Visualizer.OFF to tr("Выкл."), Visualizer.WAVES to tr("Волны"),
        Visualizer.BLOOM to tr("Цветок"), Visualizer.RINGS to tr("Кольца"),
        Visualizer.LIVE_COVER to tr("Живая обложка").replace(' ', '\u00a0'), Visualizer.RAYS to tr("Лучи"),
        Visualizer.INK to tr("Чернила"), Visualizer.ORBIT to tr("Орбита"), Visualizer.STRINGS to tr("Струны"),
        Visualizer.ECHO to tr("Эхо"), Visualizer.GLOW to tr("Сияние"))
    ConnectedChoices(modes.map { Choice(it.second) }, modes.indexOfFirst { it.first == settings.visualizer }, contentWidth) {
        model.setAppearance(settings.copy(visualizer = modes[it].first))
    }
    if (settings.visualizer != Visualizer.OFF) {
        GeometrySlider(tr("Интенсивность"), settings.scene.intensity * 100f, 0f..100f, "%") {
            model.setAppearance(settings.copy(scene = settings.scene.copy(intensity = it / 100f)))
        }
    }
    SettingsSwitch(tr("Живой фон"), tr("Плавное движение оттенков обложки."), settings.liveBackground) {
        model.setAppearance(settings.copy(liveBackground = it))
    }
    if (settings.liveBackground) GeometrySlider(tr("Реакция фона на ритм"), settings.beatStrength * 100f, 0f..100f, "%") {
        model.setAppearance(settings.copy(beatStrength = it / 100f))
    }
    if (!settings.animations) Text(tr("Для движения включи анимацию в оформлении."), style = MaterialTheme.typography.bodySmall)
}

@Composable
internal fun SceneOptions(settings: AppearanceSettings, model: PlayerModel, width: Dp? = null) {
    val scene = settings.scene
    fun apply(next: pixelplayer.desktop.SceneSettings) = model.setAppearance(settings.copy(scene = next))
    GeometrySlider(tr("Размер обложки"), scene.artworkScale * 100f, 55f..115f, "%") {
        apply(scene.copy(artworkScale = it / 100f))
    }
    Text(tr("Положение обложки"), style = MaterialTheme.typography.titleSmall)
    ConnectedChoices(listOf(Choice(tr("Сверху")), Choice(tr("По центру")), Choice(tr("Снизу"))),
        scene.artworkAlignment.ordinal, width) { apply(scene.copy(artworkAlignment = PlayerAlignment.entries[it])) }
    Text(tr("Текст и управление"), style = MaterialTheme.typography.titleSmall)
    ConnectedChoices(listOf(Choice(tr("Слева")), Choice(tr("Справа"))), if (scene.textLeft) 0 else 1, width) {
        apply(scene.copy(textLeft = it == 0))
    }
    SettingsSwitch(tr("Логотип ToneShelf"), "", scene.brand) { apply(scene.copy(brand = it)) }
    SettingsSwitch(tr("Название и исполнитель"), "", scene.title) { apply(scene.copy(title = it)) }
    SettingsSwitch(tr("Шкала перемотки"), "", scene.seekBar) { apply(scene.copy(seekBar = it)) }
    SettingsSwitch(tr("Время трека"), "", scene.times) { apply(scene.copy(times = it)) }
    SettingsSwitch(tr("Скрывать кнопки без текста"), tr("Верни их движением мыши."), scene.hideControls) {
        apply(scene.copy(hideControls = it))
    }
    TextButton({ apply(pixelplayer.desktop.SceneSettings()) }) { Text(tr("Сбросить вид F11")) }
}

internal class AudioVisuals {
    var time by mutableFloatStateOf(0f)
    var elapsedTrack = 0f
    var sound by mutableStateOf(SoundMeter.Silent)
    var gain by mutableFloatStateOf(1f)
}

internal fun SoundFrame.follow(next: SoundFrame, seconds: Float): SoundFrame {
    if (timeMs < 0 || next.timeMs < 0 || abs(next.timeMs - timeMs) > 180) return next
    // Same response at 60 and 144 Hz, with a faster attack than release.
    val attack = 1f - exp(-seconds * 65f)
    val release = 1f - exp(-seconds * 32f)
    fun mix(a: Float, b: Float) = a + (b - a) * if (b > a) attack else release
    return SoundFrame(next.timeMs, mix(bass, next.bass), mix(mid, next.mid), mix(high, next.high), mix(beat, next.beat))
}

internal fun nextVisualFrame(now: Long, next: Long, interval: Long): Long {
    if (interval == 0L) return now
    if (next == 0L || now - next >= interval) return now + interval
    return if (now + 250_000L < next) next else next + interval
}

@Composable
internal fun rememberAudioVisuals(state: PlayerState, model: PlayerModel): AudioVisuals {
    val source = state.current?.path
    val settings = state.appearance
    val visuals = remember(source) { AudioVisuals() }
    val limit = if (state.desktop.game) state.desktop.gameFps else 0
    val show = settings.visualizer != Visualizer.OFF && settings.scene.intensity > 0f
    val running = state.audio.playing && !state.audio.buffering && LocalPixelMotion.current &&
        (settings.liveBackground || show)
    val listen = show || settings.beatStrength > 0f
    LaunchedEffect(model, source, running, listen, limit) {
        if (!running || source == null) return@LaunchedEffect
        val meter = if (listen) SoundMeter(source) else null
        if (meter != null) model.useMeter(meter)
        try {
            var previous = 0L
            var position = -1L
            var sampleTime = 0L
            val interval = if (limit > 0) 1_000_000_000L / limit else 0L
            var next = 0L
            while (true) {
                withFrameNanos { now ->
                    if (interval > 0) {
                        val deadline = nextVisualFrame(now, next, interval)
                        if (deadline == next) return@withFrameNanos
                        next = deadline
                    }
                    val dt = if (previous == 0L) 0f else (now - previous).coerceIn(0L, 100_000_000L) / 1e9f
                    previous = now
                    visuals.time += dt
                    visuals.elapsedTrack += dt
                    val play = model.playerState.value.audio
                    val remaining = if (play.durationMs > 0L) (play.durationMs - play.positionMs) / 400f else 1f
                    visuals.gain = minOf(visuals.elapsedTrack / .48f, remaining).coerceIn(0f, 1f)
                    if (meter != null) {
                        val cursor = play.positionMs
                        if (position != cursor) {
                            position = cursor
                            sampleTime = now
                        }
                        // The device publishes its cursor every 50 ms. Read the intervening PCM frames too.
                        val elapsed = ((now - sampleTime) / 1_000_000L).coerceIn(0L, 50L)
                        visuals.sound = visuals.sound.follow(meter.at(cursor + elapsed), dt)
                    }
                }
                if (interval > 0L) {
                    // Sleep through unused frames, then align the update with the window clock.
                    val remaining = next - System.nanoTime()
                    if (remaining in 9_000_000L..interval) delay((remaining - 8_000_000L) / 1_000_000L)
                }
            }
        } finally {
            if (meter != null) model.releaseMeter(meter)
            // Keep the last frame for this track while the window is hidden.
        }
    }
    return visuals
}

@Composable
internal fun MovingLight(visuals: AudioVisuals, strength: Float, ink: Float = 0f) {
    val palette = MaterialTheme.colorScheme
    Spacer(Modifier.fillMaxSize().graphicsLayer().drawWithCache {
        val width = size.width
        val height = size.height
        val radius = size.maxDimension * .52f
        val pink = Brush.radialGradient(listOf(palette.tertiary, Color.Transparent), Offset.Zero, radius)
        val light = Brush.radialGradient(listOf(palette.primary, Color.Transparent), Offset.Zero, radius)
        onDrawBehind {
            val t = visuals.time * .18f
            val beat = visuals.sound.beat * strength * visuals.gain
            fun plume(brush: Brush, x: Float, y: Float, alpha: Float, spread: Float = 1f) {
                translate(x * width, y * height) {
                    scale(spread, pivot = Offset.Zero) { drawCircle(brush, radius, Offset.Zero, alpha = alpha) }
                }
            }
            if (ink > 0f) {
                val flow = ink * visuals.gain
                val bass = visuals.sound.bass
                repeat(6) { i ->
                    val phase = t * 1.8f + i * 1.0472f
                    val x = .48f + .44f * cos(phase + .36f * sin(t * 3f + i))
                    val y = .53f + .45f * sin(phase * 2f + cos(t + i))
                    plume(if (i % 2 == 0) pink else light, x, y,
                        (.28f + .14f * bass) * flow, .34f + .14f * bass + .11f * sin(phase + t))
                }
            }
            plume(pink, .44f + .32f * cos(t), .47f + .36f * sin(t * .81f), .16f + .12f * beat)
            plume(light, .36f + .29f * sin(t * .74f), .50f + .40f * cos(t * 1.24f), .14f + .15f * beat)
        }
    })
}

@Composable
internal fun Modifier.coverVisualizer(
    mode: Visualizer, visuals: AudioVisuals, shape: Shape, artSize: Dp, petals: Int, intensity: Float = 1f,
): Modifier {
    if (mode == Visualizer.OFF || mode == Visualizer.INK || intensity == 0f) return this
    val c = MaterialTheme.colorScheme
    return graphicsLayer().drawWithCache {
        val edge = size.minDimension
        if (edge < 1f) return@drawWithCache onDrawBehind {}
        fun power() = intensity * visuals.gain
        if (mode == Visualizer.STRINGS) {
            val path = Path()
            val colors = listOf(c.tertiary, c.secondary, c.primary)
            return@drawWithCache onDrawBehind {
                val sound = visuals.sound
                val t = visuals.time
                repeat(3) { band ->
                    val energy = when (band) { 0 -> sound.bass; 1 -> sound.mid; else -> sound.high }
                    path.reset()
                    for (i in 0..144) {
                        val x = i / 144f
                        val wave = sin(PI.toFloat() * x) * sin((10f + 6f * band) * x - (2f + band) * t + band)
                        val y = edge * (.942f + wave * (.013f + .035f * energy))
                        if (i == 0) path.moveTo(0f, y) else path.lineTo(x * edge, y)
                    }
                    drawPath(path, colors[band], alpha = (.65f + .3f * energy) * power(),
                        style = Stroke((edge * .004f).coerceAtLeast(1f), cap = StrokeCap.Round))
                }
            }
        }
        if (mode == Visualizer.WAVES) {
            val step = edge / 71
            val colors = List(71) { lerp(c.primary, c.tertiary, (it + .5f) / 71f) }
            return@drawWithCache onDrawBehind {
                val audio = visuals.sound
                val t = visuals.time
                repeat(71) { i ->
                    val f = (i + .5f) / 71f
                    val envelope = sin(PI.toFloat() * f)
                    val x = f * edge
                    val y = edge * (.947f + .009f * sin(f * 12f + t * 1.5f))
                    val amp = .46f * audio.bass * (1 + sin(f * 17 - t * 3)) +
                        .27f * audio.mid * (1 + cos(f * 36 + t * 2)) + .27f * audio.high * (1 + sin(f * 80 + t * 4))
                    val h = edge * (.0025f + .023f * envelope * amp)
                    drawLine(colors[i], Offset(x, y - h), Offset(x, y + h), step * .62f, StrokeCap.Round, alpha = .84f * power())
                }
            }
        }

        // Reuse the image clip, including its corner radius, instead of assuming a circular cover.
        val side = artSize.roundToPx().toFloat().coerceIn(1f, edge)
        val outline = shape.createOutline(Size(side, side), layoutDirection, this)
        val contour = Path().apply {
            addOutline(outline)
            translate(Offset((size.width - side) / 2, (size.height - side) / 2))
        }
        if (mode == Visualizer.GLOW) {
            val gradient = Brush.sweepGradient(listOf(c.primary, c.tertiary, c.secondary, c.primary))
            return@drawWithCache onDrawBehind {
                val sound = visuals.sound
                val spread = (.10f + .075f * sound.bass + .035f * sound.beat) * edge
                repeat(16) { i ->
                    val f = (i + 1) / 16f
                    drawPath(contour, gradient, alpha = .117f * (1f - f) * power(),
                        style = Stroke(spread * f, join = StrokeJoin.Round))
                }
            }
        }
        if (mode == Visualizer.ECHO) {
            val pulses = FloatArray(4) { -10f }
            var slot = 0
            var last = -10f
            return@drawWithCache onDrawBehind {
                val t = visuals.time
                if (t - last > 1.2f || (visuals.sound.beat > .16f && t - last > .24f)) {
                    pulses[slot] = t
                    slot = (slot + 1) % pulses.size
                    last = t
                }
                for (start in pulses) {
                    val age = (t - start) / 1.2f
                    if (age !in 0f..1f) continue
                    scale(1.025f + age * .24f) {
                        drawPath(contour, lerp(c.primary, c.tertiary, age),
                            alpha = .65f * (1f - age) * power(), style = Stroke(edge * (.018f - .014f * age), join = StrokeJoin.Round))
                    }
                }
            }
        }
        if (mode == Visualizer.RINGS) {
            val colors = List(4) { lerp(c.primary, c.tertiary, it / 3f) }
            return@drawWithCache onDrawBehind {
                val audio = visuals.sound
                repeat(4) { i ->
                    val energy = when (i) { 0 -> audio.bass; 1 -> audio.mid; 2 -> audio.high; else -> audio.beat }
                    val factor = (.822f + i * .042f + .028f * energy) * edge / side
                    scale(factor) {
                        drawPath(contour, colors[i], alpha = (.75f - i * .14f) * power(),
                            style = Stroke(edge * (.006f + .006f * energy) / factor, join = StrokeJoin.Round))
                    }
                }
            }
        }

        val measure = PathMeasure().apply { setPath(contour, true) }
        val origin = Offset(size.width / 2, size.height / 2)
        val count = if (mode == Visualizer.RAYS) 128 else 256
        val step = measure.length / count
        val points = Array(count) { measure.getPosition(it * step) - origin }
        if (mode == Visualizer.ORBIT) {
            val colors = listOf(c.primary, c.secondary, c.tertiary)
            return@drawWithCache onDrawBehind {
                val t = visuals.time
                val audio = visuals.sound
                repeat(54) { i ->
                    val phase = (i * count / 54f + t * (11f + i % 5 * 3f)) % count
                    val j = phase.toInt()
                    val p = points[j] + (points[(j + 1) % count] - points[j]) * (phase - j)
                    val distance = 1.13f + .064f * sin(t * 1.3f + i * 4f) + .032f * audio.bass
                    val radius = edge * (.0035f + .0016f * (i % 5) + .004f * audio.beat)
                    drawCircle(colors[i % 3], radius, origin + p * distance, alpha = (.56f + .4f * cos(i + t)) * power())
                }
            }
        }
        if (mode == Visualizer.RAYS) {
            val colors = Brush.sweepGradient(listOf(c.primary, c.tertiary, c.primary), origin)
            val angle = (2 * PI / count).toFloat()
            return@drawWithCache onDrawBehind {
                val audio = visuals.sound
                val t = visuals.time
                for (i in points.indices) {
                    val a = angle * i
                    val energy = .22f * audio.bass * (1 + sin(3 * a - 2 * t)) +
                        .12f * audio.mid * (1 + cos(9 * a + 3 * t)) +
                        .09f * audio.high * (1 + sin(21 * a - 4 * t)) + .14f * audio.beat
                    drawLine(colors, origin + points[i] * 1.045f, origin + points[i] * (1.095f + .16f * energy),
                        strokeWidth = edge * .009f, cap = StrokeCap.Round, alpha = (.72f + .28f * energy) * power())
                }
            }
        }

        val phaseStep = (2 * PI * petals / points.size).toFloat()
        val path = Path()
        fun flower(phase: Float, audio: SoundFrame) {
            path.reset()
            val radius = if (mode == Visualizer.LIVE_COVER) .87f + .033f * audio.bass + .023f * audio.beat
                else .89f + .036f * audio.bass
            val depth = .044f + .028f * audio.mid
            for (i in points.indices) {
                val factor = radius + depth * sin(i * phaseStep + phase)
                val extent = if (mode == Visualizer.LIVE_COVER) 1f - (1f - factor) * power() else factor
                val p = origin + points[i] * (extent * edge / side)
                if (i == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
            }
            path.close()
        }
        if (mode == Visualizer.LIVE_COVER) {
            return@drawWithCache onDrawWithContent {
                flower(visuals.time * 1.4f, visuals.sound)
                clipPath(path) { this@onDrawWithContent.drawContent() }
            }
        }
        onDrawBehind {
            val audio = visuals.sound
            repeat(2) { layer ->
                flower(if (layer == 0) visuals.time * 1.4f else 2.4f - visuals.time, audio)
                drawPath(path, if (layer == 0) c.tertiary else c.primary, alpha = (.34f + audio.beat * .13f) * power())
            }
        }
    }
}
