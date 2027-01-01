package pixelplayer.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

private val LocalMenuCount = staticCompositionLocalOf<MutableIntState?> { null }

@Composable
internal fun MenuPresence() {
    val count = LocalMenuCount.current ?: return
    DisposableEffect(count) {
        count.intValue++
        onDispose { count.intValue-- }
    }
}

@Composable
internal fun MenuBackdrop(enabled: Boolean, content: @Composable () -> Unit) {
    val count = remember { mutableIntStateOf(0) }
    val amount by animateFloatAsState(if (enabled && count.intValue > 0) 7f else 0f, tween(145), label = "Menu blur")
    CompositionLocalProvider(LocalMenuCount provides count) {
        Box(Modifier.fillMaxSize().graphicsLayer {
            val radius = amount.dp.toPx()
            renderEffect = if (radius > .5f) BlurEffect(radius, radius, TileMode.Clamp) else null
        }) { content() }
    }
}
