package org.toneshelf.presentation.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

@Composable
internal fun ExpressiveSettingsSlider(
    title: String,
    icon: ImageVector,
    value: Float,
    format: @Composable (Float) -> String,
    onCommit: (Float) -> Unit,
    segments: Int = 0,
    accessibilityLabel: String = title,
    onDrag: (Float) -> Unit = {},
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val dragged by source.collectIsDraggedAsState()
    val haptics = LocalHapticFeedback.current
    var draft by remember { mutableStateOf<Float?>(null) }
    val target = draft ?: value
    val label = format(target)
    val motion by animateFloatAsState(
        if (pressed || dragged) 1f else 0f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "Slider press",
    )
    val progress by animateFloatAsState(
        target, spring(dampingRatio = 0.74f, stiffness = if (dragged) 2400f else 650f),
        label = "Slider position",
    )
    val slider = rememberSyncedSliderState(progress.coerceIn(0f, 1f), (segments - 1).coerceAtLeast(0))
    SideEffect { slider.shouldAutoSnap = false }
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, Modifier.size(20.dp), tint = colors.primary)
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Surface(
            shape = CircleShape,
            color = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
            modifier = Modifier.widthIn(max = 144.dp).graphicsLayer {
                scaleX = 1f + motion * .08f
                scaleY = scaleX
                translationY = -motion * 3.dp.toPx()
            },
        ) {
            AnimatedContent(label, label = "Slider label") {
                Text(it, Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
    Slider(
        state = slider,
        interactionSource = source,
        onValueChange = { raw ->
            val next = if (segments > 0) (raw * segments).roundToInt().toFloat() / segments else raw
            val ticks = if (segments > 0) segments else 20
            val last = draft ?: value
            if ((last * ticks).roundToInt() != (next * ticks).roundToInt()) {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
            }
            draft = next
            if (next != last) onDrag(next)
        },
        onValueChangeFinished = {
            draft?.let(onCommit)
            draft = null
        },
        modifier = Modifier.fillMaxWidth().semantics {
            contentDescription = accessibilityLabel
            stateDescription = label
        },
        thumb = {
            SliderDefaults.Thumb(interactionSource = source, modifier = Modifier.graphicsLayer {
                scaleX = 1f + motion * .7f
                scaleY = 1f + motion * .22f
            })
        },
        track = { state ->
            SliderDefaults.Track(
                sliderState = state, modifier = Modifier.height(14.dp),
                thumbTrackGapSize = 3.dp, trackInsideCornerSize = 3.dp,
            )
        },
    )
}
