@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.toneshelf.presentation.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.data.model.Song
import android.animation.ValueAnimator
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.lerp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import androidx.core.graphics.drawable.toBitmap
import androidx.palette.graphics.Palette
import coil.compose.rememberAsyncImagePainter
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import org.toneshelf.data.equalizer.PlaybackPulse
import org.toneshelf.presentation.components.OptimizedAlbumArt
import org.toneshelf.presentation.components.rememberArtworkModelWithCacheVersion
import kotlin.math.*

internal enum class CoverEffect(val label: Int) {
    Off(R.string.studio_off),
    Trail(R.string.studio_trail),
    Shimmer(R.string.studio_sheen),
    Reflection(R.string.studio_reflection),
    Flower(R.string.studio_flower),
    Wave(R.string.studio_cover_wave),
    Sparks(R.string.studio_cover_sparks),
    LivingCover(R.string.studio_bloom),
    Strings(R.string.studio_strings),
    Rings(R.string.studio_rings),
}

// Indices are stored in player_studio preferences and saved styles.
internal val playerCoverEffects = listOf(CoverEffect.Off, CoverEffect.Trail, CoverEffect.Shimmer,
    CoverEffect.Reflection, CoverEffect.Flower, CoverEffect.Wave, CoverEffect.Sparks)
internal val standCoverEffects = listOf(CoverEffect.Off, CoverEffect.LivingCover, CoverEffect.Flower,
    CoverEffect.Strings, CoverEffect.Rings)

internal fun PlayerLook.coverEffect(stand: Boolean = false): CoverEffect =
    (if (stand) standCoverEffects.getOrNull(standEffect) else playerCoverEffects.getOrNull(effect)) ?: CoverEffect.Off

@Stable
internal class Motion {
    var tick by mutableIntStateOf(0)
    var bass = 0f
    var voice = 0f
    var high = 0f
    var angle = 0f
    fun update(input: PlaybackPulse?, dt: Float) {
        fun smooth(from: Float, target: Float) =
            from + (target - from) * (1f - exp(-dt * (if (target > from) 24f else 6.5f)))
        val old = bass + voice + high
        bass = smooth(bass, input?.bass ?: 0f)
        voice = smooth(voice, input?.body ?: 0f)
        high = smooth(high, input?.treble ?: 0f)
        if (bass + voice + high < .006f) {
            if (old == 0f) return
            bass = 0f; voice = 0f; high = 0f
        }
        angle = (angle + dt * (.85f * bass + .72f * voice + .25f * high)) % (PI.toFloat() * 2f)
        tick++
    }
}

internal val LocalMotion = staticCompositionLocalOf { Motion() }

@Composable
internal fun rememberMotion(id: String, active: Boolean, visible: Boolean = true): Motion {
    val motion = remember(id) { Motion() }
    val owner = LocalLifecycleOwner.current
    LaunchedEffect(motion, owner, active, visible) {
        // Keep the phase and amplitudes while covered. Resume with a fresh frame clock.
        if (!visible) return@LaunchedEffect
        if (!active || !ValueAnimator.areAnimatorsEnabled()) {
            while (motion.bass + motion.voice + motion.high > 0) {
                withFrameNanos { motion.update(null, .024f) }
            }
            return@LaunchedEffect
        }
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            PlaybackPulse.observers.incrementAndGet()
            try {
                var last = 0L
                while (isActive) withFrameNanos { now ->
                    val dt = if (last == 0L) .016f else ((now - last) / 1e9f).coerceIn(0f, .05f)
                    last = now
                    motion.update(PlaybackPulse.current(), dt)
                }
            } finally { PlaybackPulse.observers.decrementAndGet() }
        }
    }
    return motion
}

internal fun PlayerLook.accents(c: ColorScheme): Pair<Color, Color> = when (palette) {
    1 -> Color(0xFFB098F6) to Color(0xFFF793CF)
    2 -> Color(0xFF55D4B5) to Color(0xFF93C5FA)
    3 -> Color(0xFFF99378) to Color(0xFFFDD474)
    else -> c.primary to c.tertiary
}

private val coverTones = android.util.LruCache<Any, Pair<Color, Color>>(24)

internal fun flowerTones(swatches: List<Pair<Color, Int>>): Pair<Color, Color>? {
    val first = swatches.maxByOrNull { it.second }?.first ?: return null
    // Keep a second paint color from the artwork, without choosing a tiny outlier pixel.
    val minimumPopulation = swatches.sumOf { it.second } * .035f
    fun distance(color: Color): Float {
        val r = color.red - first.red
        val g = color.green - first.green
        val b = color.blue - first.blue
        return r * r + g * g + b * b
    }
    val second = swatches.asSequence()
        .filter { it.second >= minimumPopulation && distance(it.first) >= .055f }
        .maxByOrNull { (color, count) -> distance(color) * sqrt(count.toFloat()) }?.first
    return second?.let { first to it }
}

@Composable
private fun rememberFlowerTones(model: Any?): Pair<Color, Color>? {
    model ?: return null
    val context = LocalContext.current
    return key(model) {
        val tones by produceState(coverTones.get(model), model) {
            if (value == null) value = withContext(Dispatchers.IO) {
                val art = context.imageLoader.execute(
                    ImageRequest.Builder(context).data(model).size(80).allowHardware(false).build()
                ).drawable?.toBitmap() ?: return@withContext null
                val palette = Palette.from(art).resizeBitmapArea(80 * 80).maximumColorCount(12).generate()
                flowerTones(palette.swatches.map { Color(it.rgb) to it.population })
                    ?.also { coverTones.put(model, it) }
            }
        }
        tones
    }
}

private const val POINTS = 112
private val angles = FloatArray(POINTS) { (it * PI * 2 / POINTS).toFloat() }
private val horizontal = FloatArray(POINTS) { cos(angles[it]) }
private val vertical = FloatArray(POINTS) { sin(angles[it]) }

// Intersect a unit ray with the very same corner radius as the cover, including a square.
private fun edgeScale(shape: Int, x: Float, y: Float, angle: Float, corner: Float): Float {
    when (shape) {
        1 -> return 1f
        2 -> return .924f + .076f * cos(10f * angle)
        3 -> return 1f / sqrt(sqrt(x*x*x*x + y*y*y*y))
    }
    val major = max(abs(x), abs(y))
    val minor = min(abs(x), abs(y))
    val flat = 1f - corner
    if (minor <= flat * major) return 1f / major
    val distance = flat * (major - minor)
    return flat * (major + minor) + sqrt((corner * corner - distance * distance).coerceAtLeast(0f))
}

private fun Path.outline(size: Size, shape: Int, phase: Float = 0f, swell: Float = 0f,
                         petals: Int = 0, inset: Float = 0f, corner: Float = 0f) {
    rewind()
    val r = size.minDimension / 2f
    for (i in angles.indices) {
        val x = horizontal[i]
        val y = vertical[i]
        val a = angles[i]
        val contour = edgeScale(shape, x, y, a, corner)
        val lobe = if (petals == 0) 0f else (.5f + .5f * cos(a * petals - phase)) *
            (.75f + .25f * cos(a * 2f + phase))
        val dist = (r - inset + swell * lobe) * contour
        val px = size.width / 2f + dist * x
        val py = size.height / 2f + dist * y
        if (i == 0) moveTo(px, py) else lineTo(px, py)
    }
    close()
}

internal fun PlayerLook.coverShape(): Shape = when (shape) {
    0 -> RoundedCornerShape(corner.dp)
    1 -> CircleShape
    4 -> RoundedCornerShape(0.dp)
    else -> GenericShape { size, _ -> outline(size, shape) }
}

@Composable
internal fun CoverAtmosphere(
    song: Song, look: PlayerLook, motion: Motion, stand: Boolean, modifier: Modifier,
) {
    val type = look.coverEffect(stand)
    val level = if (stand) look.standAmount else look.amount
    if (level <= 0f || type == CoverEffect.Off || type == CoverEffect.Shimmer || type == CoverEffect.LivingCover) return
    val fromArtwork = type == CoverEffect.Flower && look.palette == 0
    val model = if (type == CoverEffect.Trail || fromArtwork)
        rememberArtworkModelWithCacheVersion(song.albumArtUriString) else null
    val fallback = look.accents(MaterialTheme.colorScheme)
    val (primary, secondary) = (if (fromArtwork) rememberFlowerTones(model) else null) ?: fallback
    val texture = if (type == CoverEffect.Trail && model != null) {
        val context = LocalContext.current
        rememberAsyncImagePainter(remember(context, model) {
            ImageRequest.Builder(context).data(model).size(240).crossfade(false).build()
        })
    } else null
    val path = remember { Path() }
    Canvas(modifier) {
        motion.tick
        val r = size.minDimension / 2
        if (r <= 0f) return@Canvas
        val corner = if (look.shape == 0) (look.corner.dp.toPx() / r).coerceIn(0f, 1f) else 0f
        val phase = motion.angle
        val low = level * motion.bass
        val mid = level * motion.voice
        val high = level * motion.high
        val width = min(r * .16f, 27.dp.toPx())
        when (type) {
            CoverEffect.Trail, CoverEffect.Flower -> {
                if (stand) {
                    repeat(3) { i ->
                        path.outline(size, look.shape, phase * (if (i == 1) -2 else 1) + i * 2f,
                            width * (level * .28f + low + .43f * mid), 5 + i, -width * (2 - i) * .12f, corner)
                        drawPath(path, lerp(primary, secondary, i * .5f).copy(alpha = level * (.28f + i * .12f)))
                    }
                    return@Canvas
                }
                val lift = width * (.16f * level + .94f * low + .25f * mid)
                path.outline(size, look.shape, -phase * 2 + .75f, lift, 6, corner = corner)
                drawPath(path, secondary.copy(alpha = .56f * level + .17f * mid))
                path.outline(size, look.shape, phase * 2, lift * .84f, 6, corner = corner)
                drawPath(path, primary.copy(alpha = .65f * level + .13f * high))
                if (texture != null) clipPath(path) {
                    translate(-lift, -lift) {
                        with(texture) { draw(Size(size.width + lift*2, size.height + lift*2), .78f + .18f * high) }
                    }
                }
            }
            CoverEffect.Reflection -> {
                for (i in 0..3) {
                    val half = r * (.19f + .4f * mid + .33f * low) * (1f - i * .12f)
                    val py = size.height + (3 + 3*i).dp.toPx()
                    val dx = sin(phase + i * .35f) * r * .19f
                    drawLine(lerp(primary, secondary, i / 3f).copy(alpha = (.55f - .11f*i)*level),
                        Offset(center.x + dx - half, py), Offset(center.x + dx + half, py),
                        (2.4f - .35f * i).dp.toPx(), StrokeCap.Round)
                }
            }
            CoverEffect.Wave -> {
                val crest = width * (.27f * level + .72f * low + .39f * mid)
                val drift = .68f * sin(phase * 2f)
                translate(-crest * (.48f + drift * .2f), crest * drift) {
                    path.outline(size, look.shape, phase * 2f, crest, 2, corner = corner)
                    drawPath(path, secondary.copy(alpha = .52f * level + .15f * low))
                }
                translate(crest * (.48f - drift * .2f), -crest * drift) {
                    path.outline(size, look.shape, phase * 2f + PI.toFloat(), crest * .8f, 2, corner = corner)
                    drawPath(path, primary.copy(alpha = .65f * level + .11f * mid))
                }
            }
            CoverEffect.Sparks -> for (i in angles.indices step 7) {
                val x = horizontal[i]
                val y = vertical[i]
                val twinkle = .5f + .5f * sin(phase * 5f + angles[i] * 5f)
                val edge = r * edgeScale(look.shape, x, y, angles[i], corner)
                val gap = width * (.14f + .34f * twinkle + low * .49f + high * .25f)
                val dot = min(3.2.dp.toPx(), r * .05f) * (.44f + twinkle * .29f + high * .52f)
                drawCircle(lerp(primary, secondary, twinkle).copy(alpha = level * (.27f + .44f * twinkle)),
                    dot, Offset(center.x + x * (edge + gap + dot), center.y + y * (edge + gap + dot)))
            }
            CoverEffect.Strings -> for (i in 0 until 54) {
                val a = i * 360f / 54f
                val wave = .5f + .5f * sin(i*1.63f + phase*4)
                val len = width * (.15f*level + wave * mid + (1f-wave)*low + .3f*high)
                val angle = a * PI.toFloat() / 180
                val edge = r * edgeScale(look.shape, cos(angle), sin(angle), angle, corner)
                rotate(a) {
                    drawLine(lerp(primary, secondary, wave).copy(alpha = .8f*level), Offset(center.x + edge + 5f, center.y),
                        Offset(center.x + edge + 5f + len, center.y), min(4.dp.toPx(), r*.022f), StrokeCap.Round)
                }
            }
            CoverEffect.Rings -> repeat(3) { i ->
                path.outline(size, look.shape, phase + i*2f, width*.33f*mid, 4,
                    -width * (.12f + i*.27f + low * .52f), corner)
                drawPath(path, lerp(primary, secondary, i*.5f).copy(alpha = (.87f - .19f*i)*level),
                    style = Stroke((3f-i*.6f).dp.toPx()))
            }
            CoverEffect.Off, CoverEffect.Shimmer, CoverEffect.LivingCover -> Unit
        }
    }
}

internal fun Modifier.livingCover(look: PlayerLook, motion: Motion, stand: Boolean, tint: Color): Modifier {
    val effect = look.coverEffect(stand)
    if (effect == CoverEffect.LivingCover && look.standAmount > 0f) {
        return clip(look.coverShape()).drawWithCache {
            val mask = Path()
            val corner = if (look.shape == 0) (2 * look.corner.dp.toPx() / size.minDimension.coerceAtLeast(1f)).coerceIn(0f, 1f) else 0f
            onDrawWithContent {
                motion.tick
                val excursion = size.minDimension * look.standAmount * (.026f + .075f*motion.bass + .03f*motion.voice)
                mask.outline(size, look.shape, motion.angle, excursion, 8, excursion, corner)
                clipPath(mask) { this@onDrawWithContent.drawContent() }
            }
        }
    }
    val clipped = clip(look.coverShape())
    if (effect != CoverEffect.Shimmer || look.amount <= 0f) return clipped
    return clipped.drawWithContent {
        motion.tick
        drawContent()
        val point = Offset(center.x + cos(motion.angle) * center.x, center.y + sin(motion.angle)*center.y)
        drawRect(Brush.radialGradient(listOf(tint.copy(alpha = look.amount * (.3f + motion.trebleLight())), Color.Transparent),
            point, size.minDimension * (.26f + .15f * motion.bass)))
    }
}

private fun Motion.trebleLight() = high * .32f + voice * .16f

@Composable
internal fun StudioCover(song: Song, look: PlayerLook, motion: Motion, stand: Boolean, modifier: Modifier,
                         target: coil.size.Size = org.toneshelf.presentation.components.SafeOriginalAlbumArtSize) {
    val tint = look.accents(MaterialTheme.colorScheme).first
    Box(modifier.aspectRatio(1f), contentAlignment = Alignment.Center) {
        CoverAtmosphere(song, look, motion, stand, Modifier.matchParentSize())
        OptimizedAlbumArt(song.albumArtUriString, song.title,
            Modifier.fillMaxSize().livingCover(look, motion, stand, tint), target)
    }
}

@Composable
internal fun StudioCoverPreview(song: Song, look: PlayerLook, playing: Boolean, stand: Boolean) {
    val amount = if (stand) look.standAmount else look.amount
    val motion = rememberMotion(song.id, playing && look.coverEffect(stand) != CoverEffect.Off && amount > 0f)
    val (a, b) = look.accents(MaterialTheme.colorScheme)
    Box(Modifier.fillMaxWidth().height(166.dp).clip(RoundedCornerShape(30.dp))
        .background(Brush.linearGradient(listOf(a.copy(.18f), b.copy(.20f)))), contentAlignment = Alignment.Center) {
        StudioCover(song, look, motion, stand, Modifier.size(124.dp), coil.size.Size(428, 428))
    }
}

@Composable
internal fun Modifier.lineGlimmer(line: Int, color: Color, enabled: Boolean): Modifier {
    if (!enabled || line < 0 || !ValueAnimator.areAnimatorsEnabled()) return this
    val sweep = remember { Animatable(1f) }
    LaunchedEffect(line) { sweep.snapTo(0f); sweep.animateTo(1f, tween(680)) }
    return drawWithContent {
        drawContent()
        val t = sweep.value
        if (t < 1f) {
            val x = size.width * t
            drawCircle(Brush.radialGradient(listOf(color.copy(alpha = .29f * sin(PI.toFloat()*t)), Color.Transparent),
                Offset(x, 0f), size.height * .76f), size.height*.76f, Offset(x, 0f))
        }
    }
}
