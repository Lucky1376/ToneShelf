package org.toneshelf.library

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import androidx.compose.ui.unit.sp
import kotlinx.serialization.Serializable
import kotlin.math.roundToInt

@Serializable
data class LineType(val face: String = "", val size: Int = 100, val weight: Int = 0, val outline: Int = 0) {
    fun style(base: TextStyle): TextStyle {
        val scale = size.coerceIn(65, 155) / 100f
        return base.copy(
            fontFamily = readingFace(face) ?: base.fontFamily,
            fontWeight = if (weight in 300..900) FontWeight(weight) else base.fontWeight,
            fontSize = if (base.fontSize.isSpecified) base.fontSize * scale else base.fontSize,
            lineHeight = if (base.lineHeight.isSpecified && base.lineHeight.isSp) base.lineHeight * scale else base.lineHeight
        )
    }
}

@Serializable
data class ReadingStyle(
    val title: String = "",
    val active: LineType = LineType(),
    val other: LineType = LineType()
) {
    fun line(activeLine: Boolean) = if (activeLine) active else other
}

val LocalReadingStyle = compositionLocalOf { ReadingStyle() }

fun Typography.titles(face: String): Typography {
    val font = readingFace(face) ?: return this
    return copy(
        displayLarge = displayLarge.copy(fontFamily = font, textGeometricTransform = null),
        displayMedium = displayMedium.copy(fontFamily = font, textGeometricTransform = null),
        displaySmall = displaySmall.copy(fontFamily = font, textGeometricTransform = null),
        headlineLarge = headlineLarge.copy(fontFamily = font),
        headlineMedium = headlineMedium.copy(fontFamily = font),
        headlineSmall = headlineSmall.copy(fontFamily = font)
    )
}

fun Modifier.lyricStroke(width: Int, ink: Color, layout: () -> TextLayoutResult?): Modifier {
    if (width <= 0) return this
    val border = if (ink.luminance() > .38f) Color.Black.copy(.78f) else Color.White.copy(.86f)
    return drawWithContent {
        layout()?.let { drawText(it, color = border, drawStyle = Stroke((width.coerceAtMost(6) * .5f).dp.toPx())) }
        drawContent()
    }
}

@Composable
fun LyricText(text: String, modifier: Modifier, color: Color, style: TextStyle, outline: Int,
              onTextLayout: ((TextLayoutResult) -> Unit)? = null) {
    if (outline <= 0) {
        Text(text, modifier, style = style, color = color, onTextLayout = onTextLayout)
    } else {
        val layout = remember(text) { mutableStateOf<TextLayoutResult?>(null) }
        Text(text, modifier.lyricStroke(outline, color) { layout.value }, style = style, color = color,
            onTextLayout = { layout.value = it; onTextLayout?.invoke(it) })
    }
}

private fun faces(ru: Boolean) = linkedMapOf(
    "" to if (ru) "Как в плеере" else "Player default",
    "round" to if (ru) "Округлый" else "Rounded",
    "narrow" to if (ru) "Узкий" else "Narrow",
    "wide" to if (ru) "Широкий" else "Wide",
    "serif" to if (ru) "С засечками" else "Serif",
    "system" to if (ru) "Системный" else "System"
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FaceOptions(face: String, ru: Boolean, change: (String) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp)) {
        faces(ru).forEach { (key, name) ->
            FilterChip(selected = key == face, onClick = { change(key) },
                label = { Text(name, fontFamily = readingFace(key)) })
        }
    }
}

@Composable
fun TitleOptions(face: String, ru: Boolean, change: (String) -> Unit) {
    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(if (ru) "Шрифт заголовков" else "Title font", style = MaterialTheme.typography.titleMedium)
        Text(if (ru) "Моя медиатека" else "My library", style = MaterialTheme.typography.headlineMedium,
            fontFamily = readingFace(face))
        FaceOptions(face, ru, change)
    }
}

@Composable
fun LineOptions(current: ReadingStyle, ru: Boolean, baseSp: Float, save: (ReadingStyle) -> Unit) {
    var editing by remember { mutableStateOf(false) }
    val title = if (ru) "Оформление строк" else "Line styles"
    FilledTonalButton(onClick = { editing = true }, modifier = Modifier.fillMaxWidth().padding(10.dp)) { Text(title) }
    if (!editing) return
    var draft by remember { mutableStateOf(current) }
    var active by remember { mutableStateOf(true) }
    val type = draft.line(active)
    fun update(next: LineType) { draft = if (active) draft.copy(active = next) else draft.copy(other = next) }
    AlertDialog(
        onDismissRequest = { editing = false },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(title) },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.secondaryContainer) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        for (selected in listOf(false, true)) {
                            val line = draft.line(selected)
                            val text = if (selected) { if (ru) "Звучит сейчас" else "Singing now" }
                                else if (ru) "Предыдущая строка" else "Previous line"
                            val base = MaterialTheme.typography.titleLarge.copy(
                                fontSize = baseSp.sp, lineHeight = (baseSp * 1.24f).sp, textAlign = TextAlign.Center,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                            LyricText(text, Modifier.fillMaxWidth(), LocalContentColor.current.copy(alpha = if (selected) 1f else .68f),
                                line.style(base), line.outline)
                        }
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(active, { active = true }, label = { Text(if (ru) "Активная" else "Current") })
                    FilterChip(!active, { active = false }, label = { Text(if (ru) "Остальные" else "Others") })
                }
                FaceOptions(type.face, ru) { update(type.copy(face = it)) }
                StyleNumber(if (ru) "Размер" else "Size", type.size, 65, 155, 5, "%") { update(type.copy(size = it)) }
                StyleNumber(if (ru) "Жирность" else "Weight", type.weight.takeIf { it > 0 } ?: if (active) 700 else 400,
                    300, 900, 100, "") { update(type.copy(weight = it)) }
                StyleNumber(if (ru) "Обводка" else "Outline", type.outline, 0, 6, 1, "") { update(type.copy(outline = it)) }
                TextButton(onClick = { update(LineType()) }) { Text(if (ru) "Сбросить строку" else "Reset line") }
            }
        },
        confirmButton = { Button(onClick = { save(draft); editing = false }) { Text(if (ru) "Сохранить" else "Save") } },
        dismissButton = { TextButton(onClick = { editing = false }) { Text(if (ru) "Отмена" else "Cancel") } }
    )
}

@Composable
private fun StyleNumber(label: String, value: Int, min: Int, max: Int, step: Int, suffix: String, change: (Int) -> Unit) {
    Text(label + " · " + value + suffix, style = MaterialTheme.typography.labelLarge)
    Slider(value.toFloat(), { change(it.roundToInt()) }, valueRange = min.toFloat()..max.toFloat(),
        steps = (max - min) / step - 1)
}
