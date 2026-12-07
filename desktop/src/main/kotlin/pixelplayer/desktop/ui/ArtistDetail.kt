package pixelplayer.desktop.ui

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.AlbumGroup
import pixelplayer.desktop.library.AlbumKey
import pixelplayer.desktop.library.ArtistGroup
import pixelplayer.desktop.library.LibraryQuery
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist

private val ReleaseSorts = listOf(LibrarySort.Date, LibrarySort.Title, LibrarySort.Count, LibrarySort.Duration)
private val ArtistTrackSorts = listOf(LibrarySort.Original, LibrarySort.Title, LibrarySort.Date, LibrarySort.Duration)

@Composable
internal fun ArtistDetail(
    artist: ArtistGroup,
    albums: List<AlbumGroup>,
    state: PlayerState,
    model: PlayerModel,
    edit: (Track) -> Unit,
    openAlbum: (AlbumKey) -> Unit,
    back: () -> Unit,
    photoActions: @Composable () -> Unit,
) {
    val discography = remember(artist, albums) { artistDiscography(artist, albums) }
    val years = remember(discography) {
        (discography.mapNotNull(ArtistRelease::year) + artist.tracks.mapNotNull(Track::releaseYear)).distinct().sortedDescending()
    }
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    var tracksMode by rememberSaveable { mutableStateOf(discography.isEmpty()) }
    var query by rememberSaveable { mutableStateOf("") }
    var selectedYear by rememberSaveable { mutableStateOf<Int?>(null) }
    var releaseSort by rememberSaveable { mutableStateOf(LibrarySort.Date.name) }
    var descendingReleases by rememberSaveable { mutableStateOf(true) }
    var trackSort by rememberSaveable { mutableStateOf(LibrarySort.Original.name) }
    var descendingTracks by rememberSaveable { mutableStateOf(false) }
    var defaultExpanded by rememberSaveable { mutableStateOf(false) }
    var expansionOverrides by rememberSaveable { mutableStateOf(arrayListOf<String>()) }
    val scroll = rememberLazyListState()
    val compact by remember(scroll) { derivedStateOf { scroll.firstVisibleItemIndex > 0 } }
    val matcher = remember(query) { LibraryQuery(query) }
    val sort = LibrarySort.valueOf(if (tracksMode) trackSort else releaseSort)
    val descending = if (tracksMode) descendingTracks else descendingReleases
    val releaseYears = remember(discography, matcher, releaseSort, descendingReleases, selectedYear) {
        filterArtistDiscography(discography, matcher, LibrarySort.valueOf(releaseSort), descendingReleases)
            .filter { selectedYear == null || it.year == selectedYear }
    }
    val tracks = remember(artist.tracks, matcher, trackSort, descendingTracks, selectedYear) {
        artist.tracks.filter { track ->
            (selectedYear == null || track.releaseYear() == selectedYear) &&
                (!matcher.active || matcher.matches(track.title, track.displayArtist(), track.album, track.albumArtist, track.genre, track.year))
        }.sortedTracks(LibrarySort.valueOf(trackSort), descendingTracks)
    }
    val artistDuration = remember(artist.tracks) { artist.tracks.sumOf(Track::durationMs) }
    val releaseList = remember(releaseYears) { releaseYears.flatMap(ArtistReleaseYear::releases) }
    val expandedByDefault = defaultExpanded || matcher.active
    fun expanded(release: ArtistRelease) = expandedByDefault xor (release.stableKey() in expansionOverrides)
    val allExpanded = releaseList.isNotEmpty() && releaseList.all(::expanded)
    fun resetResults() {
        // Keep the avatar visible while filtering at the top, and keep the compact header elsewhere.
        scroll.requestScrollToItem(if (compact) 1 else 0)
    }
    val art = rememberArtistPortrait(artist, state, model, ArtworkSize.HERO)
    LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item("artist-hero") {
            ArtistHero(artist, art, model, back, photoActions)
        }
        stickyHeader(key = "artist-controls") {
            Column(
                Modifier.fillMaxWidth().background(colors.background).padding(top = 7.dp, bottom = 4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (compact) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        FilledTonalIconButton(onClick = back, modifier = Modifier.size(36.dp)) {
                            PixelIcon(Glyph.Back, tr("Назад"), Modifier.size(19.dp))
                        }
                        Text(artist.name, Modifier.weight(1f).padding(horizontal = 10.dp), style = MaterialTheme.typography.titleLarge,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        photoActions()
                    }
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Pill(tr("Релизы"), !tracksMode, compact = true) {
                        if (tracksMode) { resetResults(); tracksMode = false }
                    }
                    Pill(tr("Треки"), tracksMode, compact = true) {
                        if (!tracksMode) { resetResults(); tracksMode = true }
                    }
                    Spacer(Modifier.weight(1f))
                    if (years.isNotEmpty()) ArtistYearSelect(years, selectedYear) { year ->
                        if (year != selectedYear) { resetResults(); selectedYear = year }
                    }
                }
                LibraryListControls(
                    query, {
                        query = it
                        // Search opens matching releases so that individual matches are discoverable.
                        expansionOverrides = arrayListOf()
                    }, sort, { if (tracksMode) trackSort = it.name else releaseSort = it.name },
                    descending, { if (tracksMode) descendingTracks = !descendingTracks else descendingReleases = !descendingReleases },
                    if (tracksMode) ArtistTrackSorts else ReleaseSorts, resetScroll = ::resetResults,
                )
            }
        }
        item("artist-results-info") {
            Row(
                Modifier.fillMaxWidth().padding(start = 9.dp, end = 5.dp, bottom = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val count = if (tracksMode) tr("Треков · {0}", tracks.size) else tr("Релизов · {0}", releaseList.size)
                val duration = if (tracksMode) tracks.sumOf(Track::durationMs) else artistDuration
                Text(
                    listOfNotNull(count, duration.takeIf { it > 0 }?.let(::formatClock)).joinToString("  •  "),
                    Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant,
                )
                if (!tracksMode && releaseList.isNotEmpty()) {
                    TextButton(onClick = {
                        defaultExpanded = !allExpanded
                        // Matching releases are expanded by default, so collapsing all is an explicit override.
                        expansionOverrides = if (allExpanded && matcher.active) ArrayList(releaseList.map(ArtistRelease::stableKey)) else arrayListOf()
                    }) {
                        Text(if (allExpanded) tr("Свернуть все релизы") else tr("Раскрыть все релизы"))
                    }
                }
            }
        }
        if (tracksMode) {
            if (tracks.isEmpty()) item("artist-empty") { ArtistEmpty(matcher.active || selectedYear != null, tracksMode) }
            itemsIndexed(tracks, key = { _, track -> track.path }) { index, track ->
                TrackRow(track, state, model, { model.play(track, tracks) }, edit, leading = index + 1)
            }
        } else {
            if (releaseList.isEmpty()) item("artist-empty") { ArtistEmpty(matcher.active || selectedYear != null, tracksMode) }
            releaseYears.forEach { section ->
                item("year:${section.year}") {
                    ReleaseYearHeading(section)
                }
                section.releases.forEach { release ->
                    val key = release.stableKey()
                    val open = expanded(release)
                    item(key) {
                        ArtistReleaseCard(
                            release, open, onToggle = {
                                expansionOverrides = ArrayList(
                                    if (key in expansionOverrides) expansionOverrides - key else expansionOverrides + key,
                                )
                            }, model, openAlbum = { openAlbum(release.album.key) },
                            modifier = Modifier.animateItem(fadeInSpec = null, placementSpec = if (motion) spatialMotion(true) else null),
                        )
                    }
                    if (open) itemsIndexed(release.tracks, key = { _, track -> "$key:${track.path}" }) { index, track ->
                        val bottom = index == release.tracks.lastIndex
                        Box(
                            Modifier.fillMaxWidth().padding(start = 37.dp, end = 0.dp)
                                .animateItem(placementSpec = if (motion) spatialMotion(true) else null)
                                .clip(RoundedCornerShape(topStart = 5.dp, topEnd = 5.dp,
                                    bottomStart = if (bottom) 22.dp else 5.dp, bottomEnd = if (bottom) 22.dp else 5.dp))
                                .background(colors.surfaceContainer).padding(horizontal = 5.dp, vertical = 2.dp),
                        ) {
                            TrackRow(track, state, model, { model.play(track, release.tracks) }, edit,
                                leading = track.number.takeIf { it > 0 } ?: index + 1)
                        }
                    }
                }
            }
        }
        item("artist-bottom") { Spacer(Modifier.height(9.dp)) }
    }
}

private fun ArtistRelease.stableKey() = with(album.key) { "release:${title.length}:$title:$credit" }

@Composable
private fun ArtistEmpty(filtered: Boolean, tracksMode: Boolean) {
    Text(
        when {
            filtered -> tr("Совпадений нет")
            tracksMode -> tr("Нет треков")
            else -> tr("Нет релизов")
        },
        Modifier.fillMaxWidth().padding(20.dp),
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ArtistYearSelect(years: List<Int>, selected: Int?, select: (Int?) -> Unit) {
    var menu by remember { mutableStateOf(false) }
    Box {
        FilledTonalButton(onClick = { menu = true }) { Text(selected?.toString() ?: tr("Все годы"), maxLines = 1) }
        PlayerMenu(expanded = menu, onDismissRequest = { menu = false }) {
            PlayerMenuItem(text = { Text(tr("Все годы")) }, chosen = selected == null, onClick = { menu = false; select(null) })
            years.forEach { year ->
                PlayerMenuItem(text = { Text(year.toString()) }, chosen = selected == year, onClick = { menu = false; select(year) })
            }
        }
    }
}

@Composable
private fun ReleaseYearHeading(section: ArtistReleaseYear) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().padding(start = 7.dp, top = 14.dp, end = 8.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(section.year?.toString() ?: tr("Год неизвестен"), style = MaterialTheme.typography.titleLarge)
        HorizontalDivider(Modifier.weight(1f), color = colors.outlineVariant)
        Text(tr("Релизов · {0}", section.releases.size), style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
    }
}

@Composable
private fun ArtistReleaseCard(
    release: ArtistRelease,
    expanded: Boolean,
    onToggle: () -> Unit,
    model: PlayerModel,
    openAlbum: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val album = release.album
    val track = album.tracks.firstOrNull()
    val art = rememberArtwork(model, track, size = ArtworkSize.THUMBNAIL)
    val expandLabel = if (expanded) tr("Свернуть релиз") else tr("Раскрыть релиз")
    val chevron by animateFloatAsState(if (expanded) -90f else 90f, spatialMotion(LocalPixelMotion.current), label = "Release chevron")
    val shape = if (expanded) RoundedCornerShape(topStart = 22.dp, topEnd = 22.dp, bottomStart = 22.dp, bottomEnd = 7.dp)
        else RoundedCornerShape(22.dp)
    Row(
        modifier.fillMaxWidth().clip(shape).background(colors.surfaceContainer)
            .clickable(role = Role.Button, onClickLabel = expandLabel, onClick = onToggle).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp),
    ) {
        Box(
            Modifier.size(57.dp).clip(RoundedCornerShape(13.dp))
                .clickable(role = Role.Button, onClickLabel = tr("Открыть альбом"), onClick = openAlbum)
        ) { Cover(art, Modifier.matchParentSize(), RoundedCornerShape(13.dp), track) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(album.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val meta = listOfNotNull(
                tr("Треков · {0}", release.tracks.size),
                release.genre.takeIf(String::isNotBlank),
                album.artist.takeIf(String::isNotBlank),
            ).joinToString("  •  ")
            Text(meta, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FilledTonalIconButton(
            onClick = { release.tracks.firstOrNull()?.let { model.play(it, release.tracks) } },
            modifier = Modifier.size(40.dp), shape = CircleShape,
        ) {
            PixelIcon(Glyph.Play, tr("Играть {0}", album.title), Modifier.size(20.dp))
        }
        ToolIcon(Glyph.Forward, expandLabel, Modifier.size(34.dp).rotate(chevron), onClick = onToggle)
    }
}
