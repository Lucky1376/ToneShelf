package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

private const val DefaultAccentRgb = 0xD6AE3E
private val hexAccent = Regex("[0-9a-fA-F]{6}")
private val accentPresets get() = listOf(
    DefaultAccentRgb to tr("Янтарный"),
    0xA38AF4 to tr("Лавандовый"),
    0xE88268 to tr("Персиковый"),
    0xBD639B to tr("Розовый"),
    0x489F82 to tr("Мятный"),
    0x458ECA to tr("Синий"),
    0x29A5A4 to tr("Бирюзовый"),
    0x839D45 to tr("Оливковый"),
)

internal fun parseAccentHex(input: String): Int? =
    input.trim().removePrefix("#").takeIf(hexAccent::matches)?.toInt(16)

private fun Int.accentHex(): String = "#%06X".format(this)

@Composable
internal fun AccentPalette(selectedRgb: Int?, onSelect: (Int) -> Unit) {
    val selected = selectedRgb ?: DefaultAccentRgb
    var input by remember { mutableStateOf(selected.accentHex()) }
    val inputRgb = parseAccentHex(input)
    LaunchedEffect(selected) {
        if (parseAccentHex(input) != selected) input = selected.accentHex()
    }

    androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        accentPresets.forEach { (rgb, name) ->
            val checked = rgb == selected
            Box(
                Modifier.size(36.dp).clip(CircleShape)
                    .background(Color(rgb or 0xFF000000.toInt()))
                    .border(
                        if (checked) 2.dp else 1.dp,
                        if (checked) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        CircleShape,
                    )
                    .semantics { contentDescription = name }
                    .selectable(selected = checked, role = Role.RadioButton) {
                        input = rgb.accentHex()
                        onSelect(rgb)
                    },
            )
        }
    }
    OutlinedTextField(
        value = input,
        onValueChange = { value ->
            input = value
            parseAccentHex(value)?.let(onSelect)
        },
        modifier = Modifier.fillMaxWidth(),
        label = { Text(tr("Цвет HEX")) },
        placeholder = { Text("#A38AF4") },
        supportingText = if (inputRgb == null) ({ Text(tr("Введите цвет в формате #RRGGBB")) }) else null,
        singleLine = true,
        isError = input.isNotEmpty() && inputRgb == null,
        shape = SoftCorner,
    )
}
