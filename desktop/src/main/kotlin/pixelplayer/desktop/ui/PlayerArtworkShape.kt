package pixelplayer.desktop.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt
import pixelplayer.desktop.ArtworkShape

private const val OutlineSteps = 192
private val SampleAngles = DoubleArray(OutlineSteps) { it * 2 * PI / OutlineSteps }
private val SampleX = DoubleArray(OutlineSteps) { cos(SampleAngles[it]) }
private val SampleY = DoubleArray(OutlineSteps) { sin(SampleAngles[it]) }

internal fun polarArtworkRadius(shape: ArtworkShape, angle: Double, x: Double, y: Double, corner: Double, petals: Int): Double {
    val horizontal = abs(x)
    val vertical = abs(y)
    val r = corner.coerceIn(0.0, 1.0)
    return when (shape) {
        ArtworkShape.SQUARE -> 1.0 / maxOf(horizontal, vertical)
        ArtworkShape.CIRCLE -> 1.0
        ArtworkShape.ROUNDED -> {
            val edge = 1.0 / maxOf(horizontal, vertical)
            val cornerStart = 1.0 - r
            if (r == 0.0 || horizontal * edge <= cornerStart || vertical * edge <= cornerStart) edge
            else {
                val projected = cornerStart * (horizontal + vertical)
                projected + sqrt((projected * projected - 2 * cornerStart * cornerStart + r * r).coerceAtLeast(0.0))
            }
        }
        ArtworkShape.SQUIRCLE -> {
            val exponent = 7.0 - 4.0 * r
            (horizontal.pow(exponent) + vertical.pow(exponent)).pow(-1.0 / exponent)
        }
        ArtworkShape.DIAMOND -> {
            val exponent = 1.0 + .6 * r
            (horizontal.pow(exponent) + vertical.pow(exponent)).pow(-1.0 / exponent)
        }
        ArtworkShape.BLOSSOM -> .92 + .08 * cos(petals * (angle + PI / 2))
        ArtworkShape.CLOVER -> .79 + .21 * cos(4 * angle)
        ArtworkShape.STAR -> {
            val phase = ((angle + PI / 2) * petals / (2 * PI)) % 1.0
            .63 + .37 * (2 * abs(phase - .5))
        }
        ArtworkShape.CAPSULE -> {
            val cap = .68
            val span = 1.0 - cap
            val flat = if (vertical > 0) cap / vertical else Double.POSITIVE_INFINITY
            if (flat * horizontal <= span) flat
            else span * horizontal + sqrt((cap * cap - span * span * vertical * vertical).coerceAtLeast(0.0))
        }
    }
}

private data class ArtworkOutline(val variant: ArtworkShape, val radius: Dp, val petals: Int) {
    fun samples(size: Size, density: Density): FloatArray {
        val corner = with(density) { radius.toPx() }.toDouble() / (size.minDimension / 2).coerceAtLeast(1f)
        return FloatArray(OutlineSteps) { index ->
            polarArtworkRadius(variant, SampleAngles[index], SampleX[index], SampleY[index], corner, petals).toFloat()
        }
    }
}

@Composable
internal fun rememberPlayerArtworkShape(variant: ArtworkShape, radiusDp: Dp, petals: Int, compact: Boolean = false): Shape {
    return rememberArtworkOutline(variant, radiusDp, petals, compact).value
}

@Composable
internal fun rememberArtworkOutline(variant: ArtworkShape, radiusDp: Dp, petals: Int, compact: Boolean): State<Shape> {
    val wanted = ArtworkOutline(if (compact) ArtworkShape.CIRCLE else variant, radiusDp, petals)
    val animated = LocalPixelMotion.current
    val fraction = remember { Animatable(1f) }
    var before by remember { mutableStateOf(wanted) }
    var after by remember { mutableStateOf(wanted) }
    LaunchedEffect(wanted, animated) {
        if (after != wanted) {
            before = after
            after = wanted
            fraction.snapTo(0f)
            fraction.animateTo(1f, spatialMotion(animated))
        } else if (!animated) {
            fraction.snapTo(1f)
        }
    }
    return remember {
        derivedStateOf { MorphOutline(before, after, fraction.value.coerceIn(0f, 1f)) }
    }
}

private class MorphOutline(val before: ArtworkOutline, val after: ArtworkOutline, val progress: Float) : Shape {
    override fun createOutline(size: Size, layoutDirection: LayoutDirection, density: Density): Outline {
        // Keep square covers on Skia's rounded-rectangle path throughout the morph.
        if (size.width == size.height && before.isRoundRect && after.isRoundRect) {
            val half = size.width / 2f
            fun ArtworkOutline.corner() = when (variant) {
                ArtworkShape.CIRCLE -> half
                ArtworkShape.ROUNDED -> with(density) { radius.toPx() }.coerceIn(0f, half)
                else -> 0f
            }
            val from = before.corner()
            val radius = from + (after.corner() - from) * progress
            return Outline.Rounded(RoundRect(Rect(Offset.Zero, size), CornerRadius(radius)))
        }
        if (progress >= 1f) {
            val rectangle = Rect(Offset.Zero, size)
            when (after.variant) {
                ArtworkShape.SQUARE -> return Outline.Rectangle(rectangle)
                ArtworkShape.CIRCLE -> return Outline.Generic(Path().apply { addOval(rectangle) })
                ArtworkShape.ROUNDED -> {
                    val corners = with(density) { after.radius.toPx() }.coerceIn(0f, size.minDimension / 2)
                    return Outline.Rounded(RoundRect(rectangle, CornerRadius(corners)))
                }
                else -> Unit
            }
        }
        val target = after.samples(size, density)
        val origin = if (progress < 1f) before.samples(size, density) else target
        val path = Path()
        for (i in 0 until OutlineSteps) {
            val radial = origin[i] + (target[i] - origin[i]) * progress
            val x = ((1 + SampleX[i] * radial) * size.width / 2).toFloat()
            val y = ((1 + SampleY[i] * radial) * size.height / 2).toFloat()
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        return Outline.Generic(path)
    }
}

private val ArtworkOutline.isRoundRect get() = variant == ArtworkShape.ROUNDED ||
    variant == ArtworkShape.CIRCLE || variant == ArtworkShape.SQUARE
