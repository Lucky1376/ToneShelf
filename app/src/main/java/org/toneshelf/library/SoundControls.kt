package org.toneshelf.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.roundToInt

@Composable
internal fun SoundCompare(
    hold: String, bypassed: String, undo: String, canUndo: Boolean,
    compare: (Boolean) -> Unit, restore: () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val focused = LocalWindowInfo.current.isWindowFocused
    val change by rememberUpdatedState(compare)
    var cancelled by remember { mutableStateOf(false) }
    val active = pressed && focused && !cancelled
    LaunchedEffect(pressed, focused) {
        if (!pressed) cancelled = false else if (!focused) cancelled = true
        change(pressed && focused && !cancelled)
    }
    DisposableEffect(Unit) { onDispose { change(false) } }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(onClick = {}, interactionSource = interaction, modifier = Modifier.weight(1f),
            colors = if (active) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()) {
            Text(if (active) bypassed else hold, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
        OutlinedButton(onClick = restore, enabled = canUndo && !active) { Text(undo) }
    }
}

internal fun bandAt(x: Float, width: Float) = (x * 10 / width.coerceAtLeast(1f)).toInt().coerceIn(0, 9)
internal fun gainAt(y: Float, height: Float, inset: Float) =
    (15 - 30 * (y - inset) / (height - inset * 2).coerceAtLeast(1f)).roundToInt().coerceIn(-15, 15)

@Composable
internal fun SoundCurve(levels: List<Int>, enabled: Boolean, change: (Int, Int) -> Unit) {
    val colors = MaterialTheme.colorScheme
    val accent = if (enabled) colors.primary else colors.outline
    val labels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
    val update by rememberUpdatedState(change)
    var active by remember { mutableIntStateOf(-1) }
    val values = List(10) { levels.getOrElse(it) { 0 }.coerceIn(-15, 15) }
    Column(Modifier.fillMaxWidth().background(colors.surfaceContainerHigh, RoundedCornerShape(24.dp)).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().height(172.dp)) {
            Canvas(Modifier.matchParentSize()
                .pointerInput(enabled) {
                    if (enabled) detectTapGestures(onDoubleTap = { update(bandAt(it.x, size.width.toFloat()), 0) })
                }
                .pointerInput(enabled) {
                    if (!enabled) return@pointerInput
                    val margin = 16.dp.toPx()
                    detectDragGestures(
                        onDragStart = { active = bandAt(it.x, size.width.toFloat()) },
                        onDragEnd = { active = -1 }, onDragCancel = { active = -1 }
                    ) { event, _ ->
                        event.consume()
                        if (active >= 0) update(active, gainAt(event.position.y, size.height.toFloat(), margin))
                    }
                }) {
                val inset = 16.dp.toPx()
                val height = size.height - 2 * inset
                val width = size.width / 10
                for (line in 0..4) {
                    val y = inset + height * line / 4
                    drawLine(colors.onSurface.copy(alpha = if (line == 2) .22f else .08f), Offset(0f, y), Offset(size.width, y), 1.dp.toPx())
                }
                val points = values.mapIndexed { i, db -> Offset((i + .5f) * width, inset + (15 - db) * height / 30f) }
                val path = Path().apply {
                    moveTo(points.first().x, points.first().y)
                    points.zipWithNext { a, b ->
                        val mid = (a.x + b.x) / 2f
                        cubicTo(mid, a.y, mid, b.y, b.x, b.y)
                    }
                }
                drawPath(path, accent, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                path.lineTo(points.last().x, size.height)
                path.lineTo(points.first().x, size.height)
                path.close()
                drawPath(path, Brush.verticalGradient(listOf(accent.copy(alpha = .26f), accent.copy(alpha = 0f))))
                points.forEachIndexed { index, point ->
                    if (active == index) drawCircle(accent.copy(alpha = .2f), 15.dp.toPx(), point)
                    drawCircle(colors.surfaceContainerHigh, 8.dp.toPx(), point)
                    drawCircle(accent, (if (active == index) 8.dp else 6.dp).toPx(), point)
                }
            }
            Row(Modifier.matchParentSize()) {
                labels.forEachIndexed { i, name ->
                    Box(Modifier.weight(1f).fillMaxHeight().semantics {
                        contentDescription = name + " Hz"
                        progressBarRangeInfo = ProgressBarRangeInfo(values[i].toFloat(), -15f..15f, 29)
                        if (enabled) setProgress { update(i, it.roundToInt().coerceIn(-15, 15)); true } else disabled()
                    })
                }
            }
        }
        Row(Modifier.fillMaxWidth()) {
            labels.forEachIndexed { index, label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(if (index == active) values[index].toString() else label, fontSize = 10.sp, maxLines = 1,
                        color = if (index == active) accent else colors.onSurfaceVariant)
                }
            }
        }
    }
}
