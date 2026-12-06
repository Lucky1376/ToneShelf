package pixelplayer.desktop.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import pixelplayer.desktop.platform.TITLE_BAR_HEIGHT
import pixelplayer.desktop.platform.TITLE_BUTTON_WIDTH

@Composable
internal fun DesktopTitleBar(
    title: String,
    icon: Painter?,
    maximized: Boolean,
    maximizeHovered: Boolean,
    onMinimize: () -> Unit,
    onMaximize: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(TITLE_BAR_HEIGHT.dp).background(Color(0xFF161819)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Spacer(Modifier.width(14.dp))
            Image(icon, contentDescription = null, modifier = Modifier.size(18.dp))
        }
        Text(title, Modifier.padding(start = 9.dp), color = Color(0xFFE2E3E4),
            fontSize = 12.sp, fontFamily = PixelInterfaceFont, fontWeight = FontWeight.Medium, maxLines = 1)
        Spacer(Modifier.weight(1f))
        TitleButton("Свернуть", TitleIcon.Minimize, onClick = onMinimize)
        TitleButton(if (maximized) "Восстановить" else "Развернуть",
            if (maximized) TitleIcon.Restore else TitleIcon.Maximize, maximizeHovered, onMaximize)
        TitleButton("Закрыть", TitleIcon.Close, onClick = onClose)
    }
}

private enum class TitleIcon { Minimize, Maximize, Restore, Close }

@Composable
private fun TitleButton(label: String, icon: TitleIcon, highlighted: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .size(width = TITLE_BUTTON_WIDTH.dp, height = TITLE_BAR_HEIGHT.dp)
            .background(if (highlighted) Color(0xFF343638) else Color.Transparent)
            .semantics { contentDescription = label }
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(12.dp)) {
            val color = Color(0xFFE2E3E4)
            val strokeWidth = 1.15.dp.toPx()
            val margin = size.width * .11f
            when (icon) {
                TitleIcon.Minimize -> drawLine(color, Offset(margin, center.y), Offset(size.width - margin, center.y), strokeWidth)
                TitleIcon.Maximize -> drawRect(color, Offset(margin, margin),
                    Size(size.width - margin * 2, size.height - margin * 2), style = Stroke(strokeWidth))
                TitleIcon.Restore -> {
                    val small = size.width * .67f
                    drawLine(color, Offset(size.width - small, margin), Offset(size.width - margin, margin), strokeWidth)
                    drawLine(color, Offset(size.width - margin, margin), Offset(size.width - margin, small), strokeWidth)
                    drawRect(color, Offset(margin, size.height - small - margin), Size(small, small), style = Stroke(strokeWidth))
                }
                TitleIcon.Close -> {
                    drawLine(color, Offset(margin, margin), Offset(size.width - margin, size.height - margin), strokeWidth)
                    drawLine(color, Offset(size.width - margin, margin), Offset(margin, size.height - margin), strokeWidth)
                }
            }
        }
    }
}
