@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.toneshelf.presentation.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import org.toneshelf.R

@Composable
internal fun ServiceAlbumHeader(
    title: String, artist: String?, cover: String?, year: Long?, count: Int,
    edition: String? = null,
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Surface(color = colors.surfaceContainerHigh, shape = RoundedCornerShape(30.dp)) {
        Box {
            if (!cover.isNullOrBlank()) {
                AsyncImage(cover, null, Modifier.matchParentSize().blur(28.dp),
                    contentScale = ContentScale.Crop, alpha = .2f)
            }
            Column(
                Modifier.fillMaxWidth().background(Brush.linearGradient(listOf(
                    colors.primaryContainer.copy(alpha = .38f), colors.surfaceContainerHigh.copy(alpha = .88f),
                ))).padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Surface(
                        Modifier.fillMaxWidth(.41f).widthIn(max = 180.dp).aspectRatio(1f),
                        shape = RoundedCornerShape(20.dp), color = colors.surfaceContainerHighest, shadowElevation = 5.dp,
                    ) {
                        MusicServiceArtwork(cover, Modifier.fillMaxSize())
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(title, style = type.titleLarge, fontWeight = FontWeight.Bold,
                            autoSize = TextAutoSize.StepBased(16.sp, 22.sp), maxLines = 3, overflow = TextOverflow.Ellipsis)
                        if (!artist.isNullOrBlank()) Text(artist, style = type.titleSmall, color = colors.primary,
                            maxLines = 3, overflow = TextOverflow.Ellipsis)
                        val facts = listOfNotNull(year?.toString(), edition).joinToString(" · ")
                        if (facts.isNotBlank()) Text(facts, style = type.bodySmall, color = colors.onSurfaceVariant)
                        if (count > 0) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                                Icon(Icons.Rounded.Album, null, Modifier.size(16.dp), tint = colors.onSurfaceVariant)
                                Text(pluralStringResource(R.plurals.song_count, count, count),
                                    style = type.labelMedium, color = colors.onSurfaceVariant)
                            }
                        }
                    }
                }
                actions()
            }
        }
    }
}

@Composable
internal fun ServicePlaybackActions(
    onPlay: () -> Unit, onShuffle: (() -> Unit)?, enabled: Boolean = true,
) {
    val padding = PaddingValues(horizontal = 8.dp, vertical = 12.dp)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Button(
            onClick = onPlay, enabled = enabled, modifier = Modifier.weight(.45f),
            shapes = ButtonDefaults.shapes(
                RoundedCornerShape(26.dp, if (onShuffle != null) 10.dp else 26.dp, if (onShuffle != null) 10.dp else 26.dp, 26.dp),
                RoundedCornerShape(16.dp),
            ),
            contentPadding = padding,
        ) {
            Icon(Icons.Rounded.PlayArrow, null, Modifier.size(21.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.service_listen), maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, 14.sp))
        }
        if (onShuffle != null) FilledTonalButton(
            onClick = onShuffle, enabled = enabled, modifier = Modifier.weight(.55f),
            shapes = ButtonDefaults.shapes(RoundedCornerShape(10.dp, 26.dp, 26.dp, 10.dp), RoundedCornerShape(16.dp)),
            contentPadding = padding,
        ) {
            Icon(Icons.Rounded.Shuffle, null, Modifier.size(20.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.yandex_music_shuffle), maxLines = 1, autoSize = TextAutoSize.StepBased(10.sp, 14.sp))
        }
    }
}
