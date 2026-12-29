@file:OptIn(ExperimentalMaterial3ExpressiveApi::class)

package org.toneshelf.presentation.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import org.toneshelf.R
import org.toneshelf.presentation.components.ConnectedChoiceRow
import org.toneshelf.presentation.viewmodel.DiscographyTab
import org.toneshelf.presentation.viewmodel.availableTab
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.sp
import org.toneshelf.presentation.viewmodel.ARTIST_PREVIEW_SIZE

@Composable
internal fun ServiceArtistHeader(
    name: String,
    cover: String?,
    subtitle: String?,
    canPlay: Boolean,
    onPlay: () -> Unit,
    onShuffle: () -> Unit,
    onAlbums: (() -> Unit)?,
    albumsLabel: Int = R.string.yandex_music_albums,
) {
    val colors = MaterialTheme.colorScheme
    val type = MaterialTheme.typography
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(32.dp)).background(colors.primaryContainer)) {
        if (!cover.isNullOrBlank()) {
            AsyncImage(cover, null, Modifier.matchParentSize(), contentScale = ContentScale.Crop,
                alignment = androidx.compose.ui.BiasAlignment(0f, -.4f))
        } else {
            Icon(Icons.Rounded.GraphicEq, null, Modifier.size(164.dp).align(Alignment.TopEnd).padding(10.dp),
                tint = colors.onPrimaryContainer.copy(alpha = .24f))
        }
        Box(Modifier.matchParentSize().background(Brush.verticalGradient(
            0f to Color.Transparent, .40f to Color.Black.copy(alpha = .27f), 1f to Color.Black.copy(alpha = .92f),
        )))
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Spacer(Modifier.height(126.dp))
            Text(name, Modifier.semantics { heading() }, color = Color.White, style = type.headlineLarge,
                fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = Color.White, style = type.bodyMedium, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
            }
            if (canPlay || onAlbums != null) {
                Spacer(Modifier.height(14.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (canPlay) {
                        Button(
                            onClick = onPlay, shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.buttonColors(containerColor = colors.primaryContainer,
                                contentColor = colors.onPrimaryContainer),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.PlayArrow, null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.service_listen))
                        }
                        FilledIconButton(onClick = onShuffle,
                            colors = IconButtonDefaults.filledIconButtonColors(Color.White, Color.Black)) {
                            Icon(Icons.Rounded.Shuffle, stringResource(R.string.yandex_music_shuffle))
                        }
                    }
                    if (onAlbums != null) {
                        FilledTonalButton(
                            onClick = onAlbums, shapes = ButtonDefaults.shapes(),
                            colors = ButtonDefaults.filledTonalButtonColors(Color.White.copy(alpha = .2f), Color.White),
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Rounded.Album, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(albumsLabel))
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun ServiceSectionTitle(title: Int, count: Int? = null, onAll: (() -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(stringResource(title), Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (count != null) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(count.toString(), Modifier.padding(horizontal = 12.dp, vertical = 5.dp),
                    style = MaterialTheme.typography.labelLarge)
            }
        }
        if (onAll != null) {
            FilledTonalIconButton(onClick = onAll) {
                Icon(Icons.AutoMirrored.Rounded.ArrowForward, stringResource(R.string.yandex_music_show_all))
            }
        }
    }
}

internal fun LazyListScope.artistMore(visible: Int, total: Int, onToggle: () -> Unit) {
    if (total <= ARTIST_PREVIEW_SIZE) return
    item("artist-more") {
        val haptic = LocalHapticFeedback.current
        val expanded = visible >= total
        FilledTonalButton(
            onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.ContextClick)
                onToggle()
            },
            modifier = Modifier.fillMaxWidth().animateItem(), shapes = ButtonDefaults.shapes(),
        ) {
            Icon(if (expanded) Icons.Rounded.ExpandLess else Icons.Rounded.ExpandMore, null)
            Spacer(Modifier.width(6.dp))
            Text(stringResource(if (expanded) R.string.service_collapse else R.string.yandex_music_load_more))
            Spacer(Modifier.width(10.dp))
            Text("$visible / $total", style = MaterialTheme.typography.labelMedium)
        }
    }
}

internal fun <T> LazyListScope.discography(
    groups: Map<DiscographyTab, List<T>>,
    preferred: DiscographyTab,
    onSelect: (DiscographyTab) -> Unit,
    card: @Composable (T, Modifier) -> Unit,
) {
    val selected = groups.availableTab(preferred) ?: return
    item("discography-tabs") {
        ConnectedChoiceRow(
            options = groups.keys.toList(),
            selected = selected,
            onSelect = onSelect,
            modifier = Modifier.padding(top = 14.dp, bottom = 8.dp),
            enabled = { groups.getValue(it).isNotEmpty() },
        ) { tab ->
            val label = stringResource(when (tab) {
                DiscographyTab.Albums -> R.string.yandex_music_albums
                DiscographyTab.Releases -> R.string.service_releases
                DiscographyTab.Appearances -> R.string.service_appearances
            })
            val full = if (tab == DiscographyTab.Appearances) stringResource(R.string.yandex_music_feat) else label
            val compact = groups.size > 2
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(label, Modifier.weight(1f, fill = false).clearAndSetSemantics { contentDescription = full },
                    style = MaterialTheme.typography.labelLarge, maxLines = 1,
                    autoSize = TextAutoSize.StepBased(10.sp, if (compact) 13.sp else 14.sp))
                Surface(shape = CircleShape, color = LocalContentColor.current.copy(alpha = .14f),
                    contentColor = LocalContentColor.current) {
                    Text(groups.getValue(tab).size.toString(),
                        Modifier.padding(horizontal = if (compact) 5.dp else 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelMedium)
                }
            }
        }
    }
    val rows = groups.getValue(selected).chunked(2)
    // Animate visible pairs only. A long discography stays lazy during the transition.
    items(rows.size, key = { "discography-$it" }) { index ->
        AnimatedContent(
            targetState = selected to rows[index],
            contentKey = { it.first },
            modifier = Modifier.animateItem(),
            transitionSpec = {
                val direction = if (targetState.first > initialState.first) 1 else -1
                (slideInHorizontally(spring(dampingRatio = .8f, stiffness = 510f)) { direction * it / 6 } +
                    fadeIn(tween(190))) togetherWith
                    (slideOutHorizontally(tween(150)) { -direction * it / 6 } + fadeOut(tween(125)))
            },
            label = "Discography",
        ) { (_, row) -> ReleaseRow(row, card) }
    }
}

internal fun <T> LazyListScope.releaseGallery(
    section: String, title: Int, releases: List<T>, key: (T) -> String,
    card: @Composable (T, Modifier) -> Unit,
) {
    if (releases.isEmpty()) return
    item("$section-title") { ServiceSectionTitle(title, releases.size) }
    items(releases.chunked(2), key = { section + key(it.first()) }) { ReleaseRow(it, card) }
}

@Composable
private fun <T> ReleaseRow(row: List<T>, card: @Composable (T, Modifier) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        row.forEach { card(it, Modifier.weight(1f)) }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

@Composable
internal fun ServiceReleaseCard(
    title: String, subtitle: String, cover: String?, modifier: Modifier,
    artist: Boolean = false, onClick: () -> Unit,
) {
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val scale by animateFloatAsState(if (pressed) .94f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy), label = "Release press")
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier.graphicsLayer { scaleX = scale; scaleY = scale },
        shape = RoundedCornerShape(22.dp), color = colors.surfaceContainerLow,
        interactionSource = source, onClick = onClick,
    ) {
        Column {
            MusicServiceArtwork(cover, Modifier.fillMaxWidth().aspectRatio(1f)
                .clip(if (artist) CircleShape else RoundedCornerShape(22.dp))
                .background(colors.surfaceContainerHighest))
            Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}
