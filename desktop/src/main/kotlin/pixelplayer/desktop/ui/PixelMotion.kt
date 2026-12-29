package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import kotlinx.coroutines.flow.collectLatest
import kotlin.math.min

internal val LocalPixelMotion = staticCompositionLocalOf { true }

internal fun <T> spatialMotion(enabled: Boolean): FiniteAnimationSpec<T> =
    if (enabled) spring(dampingRatio = .68f, stiffness = 330f) else snap()

internal fun routeEnter(animated: Boolean): EnterTransition =
    if (animated) fadeIn(tween(190)) + slideInVertically(spatialMotion(true)) { it.coerceAtMost(220) / 10 }
    else EnterTransition.None

internal fun routeExit(animated: Boolean): ExitTransition =
    if (animated) fadeOut(tween(130)) + slideOutVertically(tween(170)) { -it.coerceAtMost(220) / 13 }
    else ExitTransition.None

internal fun trackEnter(animated: Boolean): EnterTransition =
    if (animated) fadeIn(tween(190)) + slideInHorizontally(spatialMotion(true)) { (it / 14).coerceAtMost(34) }
    else EnterTransition.None

internal fun trackExit(animated: Boolean): ExitTransition =
    if (animated) fadeOut(tween(145)) + slideOutHorizontally(tween(145)) { -(it / 18).coerceAtMost(26) }
    else ExitTransition.None

internal fun isLandscapePlayer(width: Float, height: Float): Boolean =
    width >= 820f || (width >= 600f && height < 490f)

internal fun isDockedPlayer(width: Float, height: Float): Boolean =
    width >= 940f && height >= 515f

internal fun dockedPlayerHeight(availableHeight: Float, width: Float, hasTrack: Boolean, scale: Float = 1f): Float {
    // Reserve room for the header, seek bar, transport, secondary controls and volume.
    val preferred = if (hasTrack) (width - 32f).coerceIn(192f, 304f) + 308f else 326f
    val minimum = if (hasTrack) 345f else 255f
    return min(availableHeight, (preferred * scale).coerceAtLeast(minimum))
}

internal fun playerArtworkEdge(width: Float, height: Float, controlsHeight: Float): Float =
    min(width, (height - controlsHeight).coerceIn(0f, 430f))

@Composable
internal fun Modifier.pressMotion(interaction: MutableInteractionSource, compress: Float = .91f): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val scale = animateFloatAsState(if (pressed) compress else 1f, spatialMotion(LocalPixelMotion.current), label = "Press")
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

@Composable
internal fun Modifier.transportPress(interaction: MutableInteractionSource): Modifier {
    if (!LocalPixelMotion.current) return this
    val scale = remember { Animatable(1f) }
    LaunchedEffect(interaction) {
        interaction.interactions.collectLatest { event ->
            when (event) {
                is PressInteraction.Press -> scale.animateTo(.89f, tween(65))
                is PressInteraction.Release -> {
                    // A quick click can finish before the press animation advances a frame.
                    scale.snapTo(scale.value.coerceAtMost(.93f))
                    scale.animateTo(1.028f, tween(125, easing = FastOutSlowInEasing))
                    scale.animateTo(1f, tween(110, easing = FastOutSlowInEasing))
                }
                is PressInteraction.Cancel -> scale.animateTo(1f, tween(140, easing = FastOutSlowInEasing))
            }
        }
    }
    return graphicsLayer {
        scaleX = scale.value
        scaleY = scale.value
    }
}

// Coordinates follow the two-piece icon in the Android MorphingPlayPauseIcon.
private val PlayLeft = floatArrayOf(.333f, .208f, .58f, .365f, .58f, .635f, .333f, .792f)
private val PlayRight = floatArrayOf(.54f, .34f, .792f, .485f, .792f, .515f, .54f, .66f)
private val PauseLeft = floatArrayOf(.25f, .208f, .417f, .208f, .417f, .792f, .25f, .792f)
private val PauseRight = floatArrayOf(.583f, .208f, .75f, .208f, .75f, .792f, .583f, .792f)

@Composable
internal fun MorphingTransportGlyph(playing: Boolean, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    val progress = animateFloatAsState(
        if (playing) 1f else 0f, spatialMotion(LocalPixelMotion.current), label = "Play to pause icon",
    )
    val label = if (playing) tr("Пауза") else tr("Воспроизвести")
    Canvas(modifier.size(size).semantics { contentDescription = label }) {
        val fraction = progress.value.coerceIn(0f, 1f)
        val path = Path()
        fun polygon(initial: FloatArray, target: FloatArray, roundNearSeam: Boolean) {
            val vertices = List(4) { index ->
                val x = index * 2
                Offset(
                    initial[x] + (target[x] - initial[x]) * fraction,
                    initial[x + 1] + (target[x + 1] - initial[x + 1]) * fraction,
                )
            }
            vertices.forEachIndexed { index, corner ->
                val previous = vertices[(index + 3) % 4]
                val next = vertices[(index + 1) % 4]
                val seam = (index == 1 || index == 2) != roundNearSeam
                val inset = if (seam) .14f * fraction else .14f
                val before = corner + (previous - corner) * inset
                val after = corner + (next - corner) * inset
                if (index == 0) path.moveTo(before.x, before.y) else path.lineTo(before.x, before.y)
                path.quadraticTo(corner.x, corner.y, after.x, after.y)
            }
            path.close()
        }
        polygon(PlayLeft, PauseLeft, roundNearSeam = false)
        polygon(PlayRight, PauseRight, roundNearSeam = true)
        scale(this.size.minDimension, pivot = Offset.Zero) { drawPath(path, tint) }
    }
}
