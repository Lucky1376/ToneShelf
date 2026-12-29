@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.toneshelf.presentation.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import org.toneshelf.R
import org.toneshelf.data.LibraryRefresh
import org.toneshelf.data.MAX_REFRESH_SECONDS
import org.toneshelf.data.REFRESH_STEP_SECONDS
import org.toneshelf.presentation.components.ExpressiveSettingsSlider
import kotlin.math.roundToInt

@Composable
internal fun ServiceHeaderArt() {
    val colors = MaterialTheme.colorScheme
    Box(Modifier.size(56.dp).rotate(12f).background(colors.primaryContainer, MaterialShapes.SoftBurst.toShape()),
        contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Headphones, null, Modifier.size(29.dp), tint = colors.onPrimaryContainer)
    }
}

@Composable
internal fun MusicAccountCard(
    name: String,
    logo: Int,
    account: String?,
    description: String,
    connectText: String,
    onConnect: () -> Unit,
    onDisconnect: () -> Unit,
    refresh: LibraryRefresh,
    busy: Boolean = false,
    canConnect: Boolean = true,
    message: Int? = null,
) {
    val colors = MaterialTheme.colorScheme
    val isVk = logo == R.drawable.ic_vk_music
    val accent = if (isVk) Color(0xFF0077FF) else Color(0xFFFFCC00)
    val ink = if (isVk) Color.White else Color(0xFF18140B)
    val tint = lerp(colors.surfaceContainer, accent, .18f)
    var confirm by remember(account) { mutableStateOf(false) }
    var seconds by remember(refresh) { mutableIntStateOf(refresh.seconds) }

    Surface(shape = RoundedCornerShape(30.dp), color = colors.surfaceContainer) {
        Column(
            Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(tint, colors.surfaceContainer)))
                .animateContentSize(spring()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Box(Modifier.size(60.dp).background(accent, RoundedCornerShape(19.dp)),
                    contentAlignment = Alignment.Center) {
                    Icon(painterResource(logo), null, Modifier.size(49.dp), tint = ink)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    if (account != null) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            Icon(Icons.Rounded.CheckCircle, stringResource(R.string.service_connected),
                                Modifier.size(16.dp), tint = colors.primary)
                            Text(account, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (busy) {
                LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
            } else if (account == null) {
                Text(description, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                if (canConnect) Button(
                    onClick = onConnect, modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = accent, contentColor = ink),
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Icon(Icons.Rounded.Add, null)
                    Spacer(Modifier.width(8.dp))
                    Text(connectText)
                }
            } else {
                Column(Modifier.fillMaxWidth().background(colors.surface.copy(alpha = .7f), RoundedCornerShape(20.dp))
                    .padding(horizontal = 14.dp, vertical = 10.dp)) {
                    ExpressiveSettingsSlider(
                        title = stringResource(R.string.service_interval),
                        accessibilityLabel = stringResource(R.string.service_interval_label, name),
                        icon = Icons.Rounded.Timer,
                        value = seconds.toFloat() / MAX_REFRESH_SECONDS,
                        segments = MAX_REFRESH_SECONDS / REFRESH_STEP_SECONDS,
                        format = {
                            val count = (it * MAX_REFRESH_SECONDS).roundToInt()
                            if (count == 0) stringResource(R.string.service_each_open)
                            else stringResource(R.string.service_seconds, count)
                        },
                        onCommit = {
                            seconds = (it * MAX_REFRESH_SECONDS).roundToInt()
                            refresh.seconds = seconds
                        },
                    )
                }
                FilledTonalButton(
                    onClick = { confirm = true }, modifier = Modifier.fillMaxWidth(),
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.filledTonalButtonColors(
                        containerColor = lerp(colors.surfaceContainerHighest, accent, .13f), contentColor = colors.onSurface,
                    ),
                ) {
                    Icon(Icons.Rounded.LinkOff, null, Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.yandex_music_disconnect))
                }
            }
            message?.let { Text(stringResource(it), color = colors.error, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    if (confirm) AlertDialog(
        onDismissRequest = { confirm = false },
        icon = { Icon(Icons.Rounded.LinkOff, null) },
        title = { Text(stringResource(R.string.service_disconnect_title, name)) },
        text = { Text(stringResource(R.string.service_disconnect_info)) },
        confirmButton = {
            Button(onClick = { confirm = false; onDisconnect() }) {
                Text(stringResource(R.string.yandex_music_disconnect))
            }
        },
        dismissButton = {
            TextButton(onClick = { confirm = false }) { Text(stringResource(R.string.yandex_music_cancel)) }
        },
    )
}
