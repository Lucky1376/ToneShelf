package org.toneshelf.library

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.ui.window.DialogProperties
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex

@Composable
internal fun OrderEditor(
    title: String, choices: Map<String, String>, layout: LayoutOrder, ru: Boolean, dismiss: () -> Unit,
    hide: Boolean = true, note: String = "", apply: (LayoutOrder) -> Unit,
) {
    var order by remember { mutableStateOf(layout.arranged(choices.keys)) }
    var hidden by remember { mutableStateOf(layout.hidden) }
    val scroll = rememberLazyListState()
    var moving by remember { mutableStateOf<String?>(null) }
    var dragCenter by remember { mutableFloatStateOf(0f) }
    fun move(key: String, target: Int) {
        val from = order.indexOf(key)
        if (from >= 0 && target in order.indices && from != target) {
            order = order.toMutableList().apply { add(target, removeAt(from)) }
        }
    }
    fun t(russian: String, english: String) = if (ru) russian else english
    LaunchedEffect(moving) {
        val id = moving ?: return@LaunchedEffect
        while (true) {
            withFrameNanos { }
            val info = scroll.layoutInfo
            val row = info.visibleItemsInfo.firstOrNull { it.key == id } ?: break
            val edge = row.size * .6f
            val delta = when {
                dragCenter < info.viewportStartOffset + edge -> -edge / 4
                dragCenter > info.viewportEndOffset - edge -> edge / 4
                else -> 0f
            }
            if (delta != 0f) scroll.scrollBy(delta)
            val neighbor = scroll.layoutInfo.visibleItemsInfo.minByOrNull { kotlin.math.abs(it.offset + it.size / 2f - dragCenter) }
            if (neighbor != null && neighbor.key != id) move(id, neighbor.index)
        }
    }
    val colors = MaterialTheme.colorScheme
    AlertDialog(
        onDismissRequest = dismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.padding(horizontal = 12.dp).widthIn(max = 560.dp).fillMaxWidth(),
        title = { Text(title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodyMedium)
                LazyColumn(Modifier.fillMaxWidth().heightIn(max = 440.dp), state = scroll,
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(order, key = { _, id -> id }) { index, id ->
                        val label = choices[id] ?: return@itemsIndexed
                        val active = moving == id
                        val enabled = id !in hidden
                        val row = if (active) Modifier.zIndex(1f).graphicsLayer {
                            val slot = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                            translationY = if (slot != null) dragCenter - slot.offset - slot.size / 2f else 0f
                            scaleX = .985f
                        } else Modifier.animateItem()
                        val item = row.fillMaxWidth().clip(RoundedCornerShape(if (active) 22.dp else 15.dp))
                            .background(if (active) colors.primaryContainer else colors.surfaceContainerHighest)
                        val action = if (!hide) item else item.toggleable(enabled, role = Role.Checkbox) { visible ->
                            hidden = if (visible) hidden - id else hidden + id
                        }
                        Row(action.padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                            Canvas(Modifier.width(38.dp).height(48.dp)
                                .semantics { contentDescription = t("Перетащить", "Drag") + " " + label }
                                .pointerInput(id) {
                                    detectDragGestures(
                                        onDragStart = {
                                            val item = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.key == id }
                                            if (item != null) { dragCenter = item.offset + item.size / 2f; moving = id }
                                        },
                                        onDragEnd = { moving = null }, onDragCancel = { moving = null }
                                    ) { change, distance -> change.consume(); dragCenter += distance.y }
                                }) {
                                for (i in -1..1) for (j in listOf(-1, 1)) drawCircle(colors.onSurfaceVariant, 1.65.dp.toPx(),
                                    Offset(size.width / 2 + j * 3.dp.toPx(), size.height / 2 + i * 6.dp.toPx()))
                            }
                            Text(label, Modifier.weight(1f), color = if (enabled) colors.onSurface else colors.outline,
                                style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
                            if (hide) Checkbox(enabled, onCheckedChange = null, modifier = Modifier.width(44.dp))
                            for (step in listOf(-1, 1)) {
                                val direction = if (step < 0) t("Выше", "Up") else t("Ниже", "Down")
                                IconButton(onClick = { move(id, index + step) }, enabled = index + step in order.indices,
                                    modifier = Modifier.semantics { contentDescription = direction + " · " + label }) {
                                    val tint = LocalContentColor.current
                                    Canvas(Modifier.size(20.dp)) {
                                        for (sign in listOf(-1, 1)) drawLine(tint,
                                            Offset(size.width / 2 + sign * 5.dp.toPx(), size.height / 2 - step * 2.5.dp.toPx()),
                                            Offset(size.width / 2, size.height / 2 + step * 2.5.dp.toPx()),
                                            2.dp.toPx(), StrokeCap.Round)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(onClick = { apply(LayoutOrder(order, hidden)); dismiss() }) { Text(t("Готово", "Done")) }
        },
        dismissButton = {
            Row {
                IconButton(onClick = { order = choices.keys.toList(); hidden = emptySet() }) {
                    Icon(Icons.Rounded.RestartAlt, contentDescription = t("Сбросить", "Reset"))
                }
                TextButton(onClick = dismiss) { Text(t("Отмена", "Cancel")) }
            }
        }
    )
}
