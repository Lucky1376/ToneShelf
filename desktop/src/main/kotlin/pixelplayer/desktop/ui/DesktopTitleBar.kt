package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.material3.ColorScheme
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.hoverable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.draw.clip
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.platform.TITLE_BAR_HEIGHT
import pixelplayer.desktop.platform.TITLE_BUTTON_WIDTH

@Composable
internal fun DesktopTitleBar(
    maximized: Boolean,
    maximizeHovered: Boolean,
    colors: ColorScheme,
    onMinimize: () -> Unit,
    onMaximize: () -> Unit,
    onClose: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().height(TITLE_BAR_HEIGHT.dp).background(colors.surfaceContainer),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Spacer(Modifier.weight(1f))
        TitleButton(tr("Свернуть"), TitleIcon.Minimize, colors, onClick = onMinimize)
        TitleButton(if (maximized) tr("Восстановить") else tr("Развернуть"),
            if (maximized) TitleIcon.Restore else TitleIcon.Maximize, colors, maximizeHovered, onMaximize)
        TitleButton(tr("Закрыть"), TitleIcon.Close, colors, onClick = onClose)
    }
}

private enum class TitleIcon { Minimize, Maximize, Restore, Close }

@Composable
private fun TitleButton(label: String, icon: TitleIcon, colors: ColorScheme, highlighted: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val active = hovered || highlighted
    val isClose = icon == TitleIcon.Close
    val tint = if (active && isClose) colors.onErrorContainer else colors.onSurface
    Box(
        Modifier
            .size(width = TITLE_BUTTON_WIDTH.dp, height = TITLE_BAR_HEIGHT.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(if (!active) Color.Transparent else if (isClose) colors.errorContainer else colors.surfaceContainerHighest)
            .hoverable(source)
            .semantics { contentDescription = label }
            .clickable(interactionSource = source, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Canvas(Modifier.size(12.dp)) {
            val color = tint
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
