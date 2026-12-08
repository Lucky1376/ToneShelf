// SPDX-License-Identifier: GPL-3.0-or-later
// Desktop adaptation of PixelPlayerOSS's presentation/splash/PixelPlayerSplash.kt.
package pixelplayer.desktop

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.Morph
import androidx.graphics.shapes.RoundedPolygon
import kotlin.math.hypot
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DesktopSplash(
    darkOverride: Boolean?,
    animate: Boolean,
    contentReady: Boolean,
    onEntranceFinished: () -> Unit,
    onFinished: () -> Unit,
) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    val scheme = MaterialTheme.colorScheme
    val assets by produceState<SplashAssets?>(null) {
        value = withContext(Dispatchers.Default) {
            SplashAssets(
                readGlyph(),
                morphs(MaterialShapes.SoftBurst, MaterialShapes.Cookie9Sided, MaterialShapes.Cookie12Sided, MaterialShapes.Circle),
                morphs(MaterialShapes.Cookie12Sided, MaterialShapes.SoftBurst, MaterialShapes.Cookie9Sided, MaterialShapes.Circle),
            )
        }
    }
    val shapePath = remember { Path() }
    val blend = remember { Animatable(0f) }
    val enter = remember { Animatable(0f) }
    val settle = remember { Animatable(0f) }
    val spin = remember { Animatable(0f) }
    val morph = remember { Animatable(0f) }
    val noteBeat = remember { Animatable(0f) }
    val emblemBeat = remember { Animatable(0f) }
    val reveal = remember { Animatable(0f) }

    var entranceFinished by remember { mutableStateOf(false) }
    LaunchedEffect(assets, animate) {
        if (assets == null && animate) return@LaunchedEffect
        if (!animate) {
            blend.snapTo(1f)
            enter.snapTo(1f)
            settle.snapTo(1f)
        } else {
        coroutineScope {
            launch { blend.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
            launch { enter.animateTo(1f, spring(dampingRatio = .55f, stiffness = 300f)) }
            launch { settle.animateTo(1f, spring(dampingRatio = .8f, stiffness = 320f)) }
            launch { spin.animateTo(1f, tween(1180, easing = LinearOutSlowInEasing)) }
            launch {
                morph.animateTo(2f, tween(700, easing = FastOutSlowInEasing))
            }
            launch {
                delay(170)
                noteBeat.animateTo(1f, tween(130, easing = FastOutSlowInEasing))
                noteBeat.animateTo(0f, spring(dampingRatio = .3f, stiffness = 380f))
            }
            launch {
                delay(500)
                emblemBeat.animateTo(1f, tween(110, easing = FastOutSlowInEasing))
                emblemBeat.animateTo(0f, spring(dampingRatio = .4f, stiffness = 420f))
            }
        }
        }
        entranceFinished = true
        onEntranceFinished()
    }
    LaunchedEffect(entranceFinished, contentReady) {
        if (!entranceFinished || !contentReady) return@LaunchedEffect
        if (animate) coroutineScope {
            launch { morph.animateTo(3f, tween(420, easing = FastOutSlowInEasing)) }
            reveal.animateTo(1f, tween(420, easing = CubicBezierEasing(.3f, 0f, .8f, .15f)))
        }
        onFinished()
    }

    Box(Modifier.fillMaxSize()) {
    Canvas(
        Modifier.fillMaxSize().clearAndSetSemantics { }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
                }
            }
            .graphicsLayer {
                compositingStrategy = if (reveal.value > 0f) CompositingStrategy.Offscreen else CompositingStrategy.Auto
            },
    ) {
        val t = blend.value
        val r = reveal.value
        val background = lerp(if (dark) Color(0xff141218) else Color(0xfffdf7ff), scheme.surface, t)
        val glyphColor = lerp(if (dark) Color(0xffd0bcff) else Color(0xff6750a4), scheme.onPrimaryContainer, t)
        drawRect(background)
        val (glyph, shell, halo) = assets ?: return@Canvas

        val emblemAlpha = (1f - r / .6f).coerceIn(0f, 1f)
        val emblemScale = (1f + .07f * emblemBeat.value) * (1f + .6f * r)
        val unit = 70.dp.toPx() / glyph.extent
        val size = glyph.extent * unit * .6f * 1.85f
        val shellRotation = -70f + 160f * spin.value
        if (r > 0f) {
            val start = size * .45f
            val end = hypot(this.size.width, this.size.height) * 1.05f
            drawMorph(shell, morph.value, shapePath, start + (end - start) * r,
                shellRotation, Color.Black, BlendMode.Clear)
        }
        if (emblemAlpha == 0f) return@Canvas
        drawMorph(halo, morph.value, shapePath, size * 1.24f * enter.value * emblemScale,
            40f - 130f * spin.value, scheme.tertiary.copy(alpha = .22f * emblemAlpha * t))
        drawMorph(shell, morph.value, shapePath, size * enter.value * emblemScale,
            shellRotation, scheme.primaryContainer.copy(alpha = emblemAlpha))

        val glyphScale = (1f - .4f * settle.value) * emblemScale
        val color = glyphColor.copy(alpha = emblemAlpha)
        withTransform({
            translate(center.x, center.y)
            scale(unit * glyphScale, unit * glyphScale, pivot = Offset.Zero)
            translate(-glyph.center.x, -glyph.center.y)
        }) {
            drawPath(glyph.body, color)
            val beat = noteBeat.value
            withTransform({
                translate(0f, -glyph.noteLift * beat)
                rotate(-12f * beat, pivot = glyph.notePivot)
                scale(1f + .22f * beat, 1f + .22f * beat, pivot = glyph.notePivot)
            }) {
                drawPath(glyph.note, color)
            }
        }
    }
        if (entranceFinished && !contentReady) {
            CircularProgressIndicator(Modifier.align(Alignment.Center).offset(y = 85.dp).size(24.dp), strokeWidth = 2.dp)
        }
    }
}

private data class SplashAssets(val glyph: SplashGlyph, val shell: List<Morph>, val halo: List<Morph>)

private fun morphs(vararg shapes: RoundedPolygon) = shapes.asList().zipWithNext { a, b -> Morph(a, b) }

private fun DrawScope.drawMorph(
    morphs: List<Morph>, progress: Float, path: Path, diameter: Float, rotation: Float,
    color: Color, blendMode: BlendMode = BlendMode.SrcOver,
) {
    if (diameter <= 0f) return
    val index = progress.toInt().coerceIn(0, morphs.lastIndex)
    path.reset()
    var first = true
    morphs[index].forEachCubic((progress - index).coerceIn(0f, 1f)) { cubic ->
        if (first) {
            path.moveTo(cubic.anchor0X, cubic.anchor0Y)
            first = false
        }
        path.cubicTo(cubic.control0X, cubic.control0Y, cubic.control1X, cubic.control1Y, cubic.anchor1X, cubic.anchor1Y)
    }
    path.close()
    withTransform({
        translate(center.x, center.y)
        rotate(rotation, pivot = Offset.Zero)
        scale(diameter, diameter, pivot = Offset.Zero)
        translate(-.5f, -.5f)
    }) {
        drawPath(path, color, blendMode = blendMode)
    }
}

private class SplashGlyph(val body: Path, val note: Path) {
    private val bodyBounds = body.getBounds()
    private val noteBounds = note.getBounds()
    val center = Offset(
        (minOf(bodyBounds.left, noteBounds.left) + maxOf(bodyBounds.right, noteBounds.right)) / 2f,
        (minOf(bodyBounds.top, noteBounds.top) + maxOf(bodyBounds.bottom, noteBounds.bottom)) / 2f,
    )
    val extent = maxOf(bodyBounds.width, bodyBounds.height)
    val notePivot = Offset(noteBounds.center.x, noteBounds.bottom)
    val noteLift = noteBounds.height * .12f
}

private fun readGlyph(): SplashGlyph {
    val xml = SplashGlyph::class.java.getResourceAsStream("/branding/splash_icon.xml")!!.bufferedReader().use { it.readText() }
    val paths = Regex("""android:pathData="([^"]+)"""").findAll(xml)
        .map { PathParser().parsePathString(it.groupValues[1]).toPath() }.toList()
    return SplashGlyph(paths.first(), paths.last())
}
