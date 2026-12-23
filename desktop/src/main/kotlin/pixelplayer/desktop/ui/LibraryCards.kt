package pixelplayer.desktop.ui

import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.ArtistGroup
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.artistCredits
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle

@Composable
internal fun PlaylistArtwork(model: PlayerModel, tracks: List<Track>, modifier: Modifier) {
    val covers = remember(tracks) {
        tracks.distinctBy { it.album.ifBlank { it.path } to it.artist }.take(4)
    }
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(18.dp)
    Box(modifier.aspectRatio(1f).clip(shape).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
        if (covers.isEmpty()) {
            PixelIcon(Glyph.Playlist, null, Modifier.size(36.dp), colors.onSecondaryContainer)
        } else if (covers.size == 1) {
            val track = covers.first()
            Cover(rememberArtwork(model, track, size = ArtworkSize.CARD), Modifier.fillMaxSize(), shape, track)
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                covers.chunked(2).forEach { row ->
                    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                        row.forEach { track ->
                            Cover(rememberArtwork(model, track, size = ArtworkSize.CARD),
                                Modifier.weight(1f).fillMaxHeight(), RoundedCornerShape(0.dp), track)
                        }
                    }
                }
            }
        }
    }
}

internal fun playlistArtists(tracks: List<Track>): String =
    tracks.asSequence().flatMap { it.artistCredits().asSequence() }
        .distinctBy(String::lowercase).take(4).joinToString(" · ")

@Composable
internal fun PlaylistCard(
    name: String, trackCount: Int, tracks: List<Track>, model: PlayerModel, open: () -> Unit,
    play: () -> Unit, shuffle: () -> Unit, source: String? = null,
    progress: @Composable () -> Unit = {},
    actions: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(26.dp)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer)
            .interactiveCard(shape, name, open).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PlaylistArtwork(model, tracks, Modifier.width(91.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(tr("Треков · {0}", trackCount), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                if (source != null) Text(source, style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                val credits = remember(tracks) { playlistArtists(tracks) }
                if (credits.isNotEmpty()) Text(credits, style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            PlaylistControls(tracks.isNotEmpty(), play, shuffle)
            actions()
        }
        progress()
    }
}

@Composable
internal fun PlaylistControls(enabled: Boolean, play: () -> Unit, shuffle: () -> Unit, extra: @Composable () -> Unit = {}) {
    val playSource = remember { MutableInteractionSource() }
    val shuffleSource = remember { MutableInteractionSource() }
    Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalButton(onClick = play, enabled = enabled, interactionSource = playSource,
            modifier = Modifier.pressMotion(playSource, .95f), shape = RoundedCornerShape(22.dp, 7.dp, 7.dp, 22.dp),
            contentPadding = PaddingValues(horizontal = 12.dp)) {
            PixelIcon(Glyph.Play, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(tr("Играть"), maxLines = 1)
        }
        FilledIconButton(onClick = shuffle, enabled = enabled, interactionSource = shuffleSource,
            modifier = Modifier.size(40.dp).pressMotion(shuffleSource), shape = RoundedCornerShape(7.dp, 22.dp, 22.dp, 7.dp)) {
            PixelIcon(Glyph.Shuffle, tr("Перемешать"), Modifier.size(18.dp))
        }
        extra()
    }
}

@Composable
internal fun ArtistTile(artist: ArtistGroup, state: PlayerState, model: PlayerModel, open: () -> Unit) {
    val art = rememberArtistPortrait(artist, state, model, ArtworkSize.CARD)
    val colors = MaterialTheme.colorScheme
    val color = art?.hue?.let { pixelColorScheme(state.dark ?: true, it, null).primaryContainer }
        ?: colors.secondaryContainer
    Column(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp))
            .background(Brush.verticalGradient(listOf(lerp(colors.surfaceContainer, color, .48f), colors.surfaceContainer)))
            .pointerHoverIcon(PointerIcon.Hand).interactiveCard(RoundedCornerShape(24.dp), artist.name, open)
            .padding(12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        val shape = when (Math.floorMod(artist.key.hashCode(), 3)) {
            0 -> CircleShape
            1 -> Blossom
            else -> RoundedCornerShape(32.dp)
        }
        ArtistPicture(art, Modifier.fillMaxWidth(.83f).aspectRatio(1f)
            .border(1.dp, colors.onSurface.copy(alpha = .14f), shape), shape)
        Text(artist.name, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(tr("Треков · {0}", artist.tracks.size), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
internal fun GenreTile(title: String, tracks: List<Track>, model: PlayerModel, open: () -> Unit) {
    val track = tracks.first()
    val cover = rememberArtwork(model, track, size = ArtworkSize.CARD)
    val shade = pixelColorScheme(false, Math.floorMod(title.hashCode(), 360).toFloat(), null)
    Box(Modifier.fillMaxWidth().height(116.dp).clip(RoundedCornerShape(25.dp))
        .background(Brush.horizontalGradient(listOf(shade.primaryContainer, shade.tertiaryContainer)))
        .interactiveCard(RoundedCornerShape(25.dp), title, open)) {
        Cover(cover, Modifier.align(Alignment.BottomEnd).offset(x = 10.dp, y = 11.dp)
            .rotate(17f).size(92.dp).border(1.dp, shade.onPrimaryContainer.copy(alpha = .22f), SoftCorner),
            SoftCorner, track)
        Column(Modifier.align(Alignment.CenterStart).fillMaxWidth(.62f).padding(start = 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = shade.onPrimaryContainer,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(tr("Треков · {0}", tracks.size), style = MaterialTheme.typography.labelMedium,
                color = shade.onPrimaryContainer.copy(alpha = .78f))
        }
    }
}

@Composable
internal fun DailyMixFeature(tracks: List<Track>, model: PlayerModel, fromAi: Boolean, generateWithAi: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp))
        .background(Brush.horizontalGradient(listOf(colors.tertiaryContainer, colors.secondaryContainer)))) {
        val wide = maxWidth >= 500.dp
        val edge = (maxWidth * .22f).coerceIn(66.dp, 168.dp)
        val artwork = remember(tracks) {
            (tracks.distinctBy { it.album.ifBlank { it.path } to it.artist } + tracks).distinctBy(Track::path).take(5)
        }
        Row(Modifier.fillMaxWidth().padding(if (wide) 24.dp else 15.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                Text(if (fromAi) tr("Микс дня от ИИ") else tr("Микс дня"),
                    style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall,
                    color = colors.onTertiaryContainer)
                Text(tr("Треков · {0}", tracks.size), style = MaterialTheme.typography.labelLarge, color = colors.onTertiaryContainer)
                PlaylistControls(true, { model.playCollection(tracks) },
                    { model.playCollection(tracks, shuffle = true) })
                if (generateWithAi != null) {
                    TextButton(onClick = generateWithAi) {
                        Text(if (fromAi) tr("Подобрать заново") else tr("Составить с ИИ"))
                    }
                }
            }
            Box(Modifier.width(edge * 1.9f).height(edge * 1.54f), contentAlignment = Alignment.Center) {
                for (index in artwork.indices.reversed()) {
                    val track = artwork[index]
                    val shape = when (index) {
                        0 -> Blossom
                        3 -> CircleShape
                        else -> RoundedCornerShape(edge * if (index % 2 == 0) .18f else .10f)
                    }
                    val (x, y, angle) = DailyMixCoverPlacement[index]
                    Box(Modifier.offset(edge * x, edge * y).rotate(angle)
                        .size(edge * if (index == 0) .86f else .66f)
                        .clip(shape).background(colors.surfaceContainerLowest)
                        .border(1.5.dp, lerp(colors.onSurface, colors.surfaceContainerHigh, .48f), shape)
                        .padding(if (wide) 4.dp else 3.dp)) {
                        Cover(rememberArtwork(model, track, size = ArtworkSize.CARD), Modifier.fillMaxSize(), shape, track)
                    }
                }
            }
        }
    }
}

private val DailyMixCoverPlacement = listOf(
    Triple(.01f, .01f, -8f),
    Triple(-.48f, -.23f, -16f),
    Triple(.48f, .29f, 19f),
    Triple(-.40f, .28f, 13f),
    Triple(.44f, -.27f, 11f),
)

@Composable
internal fun HomeTrackRows(title: String, tracks: List<Track>, model: PlayerModel, currentPath: String?, recommendations: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 520.dp
        Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            tracks.take(if (wide) 6 else 3).chunked(if (wide) 2 else 1).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    row.forEach { track ->
                        val shape = if (recommendations) RoundedCornerShape(22.dp) else RoundedCornerShape(15.dp)
                        Row(Modifier.weight(1f).clip(shape)
                            .background(if (recommendations) colors.secondaryContainer else colors.surfaceContainerLow)
                            .trackOutline(currentPath == track.path, shape)
                            .interactiveCard(shape, track.displayTitle()) { model.play(track, tracks) }.padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                            Cover(rememberArtwork(model, track), Modifier.size(43.dp),
                                if (recommendations) Blossom else RoundedCornerShape(9.dp), track)
                            val text = if (recommendations) colors.onSecondaryContainer else colors.onSurface
                            Column(Modifier.weight(1f)) {
                                Text(track.displayTitle(), style = MaterialTheme.typography.titleSmall, color = text,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.displayArtist(), style = MaterialTheme.typography.bodySmall, color = text.copy(alpha = .74f),
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            TrackDownloadBadge(track)
                            PixelIcon(Glyph.Play, null, Modifier.size(16.dp), text)
                        }
                    }
                    if (wide && row.size == 1) Spacer(Modifier.weight(1f))
                }
            }
        }
    }
}
