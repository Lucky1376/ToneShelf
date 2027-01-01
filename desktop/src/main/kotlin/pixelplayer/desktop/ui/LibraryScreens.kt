package pixelplayer.desktop.ui

import androidx.compose.animation.core.snap
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateDpAsState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.i18n.currentLocale
import org.toneshelf.library.*

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Density
import java.nio.file.Path
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.ServerPlaylist
import pixelplayer.desktop.library.AlbumGroup
import pixelplayer.desktop.library.AlbumKey
import pixelplayer.desktop.library.ArtistGroup
import pixelplayer.desktop.library.LibraryQuery
import pixelplayer.desktop.library.LibrarySearchResults
import pixelplayer.desktop.library.Playlist
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.artistCredits
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.library.searchLibrary
import pixelplayer.desktop.library.suggestHomeTracks
import pixelplayer.desktop.online.SoulseekMatch
import pixelplayer.desktop.online.OfflinePlaylist
import pixelplayer.desktop.online.OfflineTransfer
import pixelplayer.desktop.online.JioSaavnMatch
import pixelplayer.desktop.online.AiProvider

private fun Track.pinKey() = homeKey("song", title, artist, durationMs)
private fun AlbumGroup.pinKey() = homeKey("album", title, artist)
private fun Playlist.pinKey() = homeKey("playlist", name)
private fun PlayerModel.pin(kind: String, key: String) = updateShelf { it.copy(pins = it.pins.togglePin(kind, key)) }
private fun pinLabel(pinned: Boolean) = if (pinned) tr("Открепить от главной") else tr("Закрепить на главной")

internal fun homeLabels() = linkedMapOf(
    "main" to tr("Обложка и плеер"), "shortcuts" to tr("Быстрые действия"), "pins" to tr("Закреплённое"),
    "daily-mix" to tr("Микс дня"), "recent" to tr("Недавно слушали"), "memory" to tr("Машина времени"),
    "suggestions" to tr("Может понравиться"), "albums" to tr("Альбомы из медиатеки"),
    "artists" to tr("Исполнители"), "favorites" to tr("Избранное")
)

@Composable
private fun PinnedRail(pins: Map<String, Any>, state: PlayerState, model: PlayerModel, open: (LibraryDestination) -> Unit) {
    val items = remember(pins) { pins.entries.toList() }
    BrowseRail(tr("Закреплённое"), items.size, key = { items[it].key }) { index ->
        val (id, entry) = items[index]
        val tile = Modifier.width(156.dp)
        Box(tile) {
            when (entry) {
                is Track -> BrowseTile(entry.displayTitle(), entry.displayArtist(), tile,
                    { model.play(entry, listOf(entry)) }, current = entry.path == state.current?.path) {
                    Cover(rememberArtwork(model, entry, size = ArtworkSize.CARD), it, RoundedCornerShape(17.dp), entry)
                }
                is AlbumGroup -> AlbumTile(entry, model, tile) { open(LibraryDestination.Album(entry.key)) }
                is Playlist -> {
                    val tracks by produceState(emptyList<Track>(), entry, state.tracks, state.serverTracks) {
                        value = model.tracksInPlaylist(entry.id)
                    }
                    BrowseTile(entry.name, tr("Плейлист"), tile, { open(LibraryDestination.Playlist(entry.id)) }) {
                        PlaylistArtwork(model, tracks, it.clip(RoundedCornerShape(17.dp)))
                    }
                }
            }
            FilledTonalIconButton({
                state.shelf.pins.firstOrNull { it.key == id }?.let { model.pin(it.kind, id) }
            }, Modifier.align(Alignment.TopEnd).padding(5.dp).size(34.dp)) {
                PixelIcon(Glyph.Pin, pinLabel(true), Modifier.size(19.dp))
            }
        }
    }
}

@Composable
internal fun HomePage(
    state: PlayerState,
    model: PlayerModel,
    showLibrary: () -> Unit,
    showSettings: () -> Unit,
    edit: (Track) -> Unit,
    openLibrary: (LibraryDestination) -> Unit = { showLibrary() },
    onHeroArtworkReady: (() -> Unit)? = null,
) {

    val tracks = state.tracks
    val aiProviders by produceState(emptyList<AiProvider>(), model, state.aiSettings, state.aiCredentialRevision) {
        value = model.availableAiProviders(state.aiSettings)
    }
    var aiMixDialog by remember { mutableStateOf(false) }
    val current = state.current
    val groups = model.libraryGroups
    val recent = state.recentTracks
    val favorites = state.favoriteTracks.take(8)
    val suggestions = remember(tracks, state.favorites, recent, current) { mutableStateOf(emptyList<Track>()) }
    LaunchedEffect(suggestions) {
        suggestions.value = withContext(Dispatchers.Default) { suggestHomeTracks(tracks, state.favorites, recent, current) }
    }
    val albums = remember(groups, recent, current) {
        val played = (listOfNotNull(current) + recent).mapNotNull { track -> groups.albumByPath[track.path]?.let(groups.albumsByKey::get) }
        (played + groups.latestAlbums).filter { it.key.title.isNotBlank() }.distinctBy(AlbumGroup::key).take(16)
    }
    val artists = remember(groups, recent, favorites) {
        val active = (recent + favorites).flatMap { it.artistCredits() }.map { it.lowercase(java.util.Locale.ROOT) }
        (active.mapNotNull(groups.artistsByKey::get) + groups.mostRepresentedArtists)
            .distinctBy(ArtistGroup::key).take(16)
    }
    val sections = remember(state.shelf.home) { state.shelf.home.visible(homeLabels().keys) }
    val pins = state.shelf.pins
    val pinned by produceState(emptyMap<String, Any>(), pins, tracks, groups, state.playlists) {
        value = withContext(Dispatchers.Default) {
            val singles = pins.matching("song", tracks, Track::pinKey)
            val records = pins.matching("album", groups.albums, AlbumGroup::pinKey)
            val lists = pins.matching("playlist", state.playlists, Playlist::pinKey)
            buildMap {
                for (pin in pins) {
                    val id = pin.key
                    put(id, singles[id] ?: records[id] ?: lists[id] ?: continue)
                }
            }
        }
    }
    val scroll = rememberLazyListState()
    LaunchedEffect(sections) {
        if (sections.firstOrNull() != "main" || scroll.firstVisibleItemIndex > 0) onHeroArtworkReady?.invoke()
    }
    // Anchor the visible key when scrolled, otherwise keep newly inserted rows at the top.
    val ready = sections.filter { section ->
        when (section) {
            "pins" -> pinned.isNotEmpty()
            "daily-mix" -> state.dailyMix.isNotEmpty()
            "recent", "memory" -> recent.isNotEmpty()
            "suggestions" -> suggestions.value.isNotEmpty()
            "albums" -> albums.isNotEmpty()
            "artists" -> artists.isNotEmpty()
            "favorites" -> favorites.isNotEmpty() || albums.isEmpty() && tracks.isNotEmpty()
            else -> true
        }
    }
    var previous by remember(scroll) { mutableStateOf(ready) }
    SideEffect {
        if (previous != ready) {
            previous = ready
            if (scroll.firstVisibleItemIndex == 0 && scroll.firstVisibleItemScrollOffset == 0 && !scroll.isScrollInProgress)
                scroll.requestScrollToItem(0)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(17.dp),
        contentPadding = PaddingValues(bottom = 16.dp)) {
        for (section in sections) when (section) {
            "main" -> item("home-main") {
                HomeHero(state, current ?: albums.firstOrNull()?.tracks?.firstOrNull() ?: tracks.firstOrNull(), model, onHeroArtworkReady)
            }
            "shortcuts" -> item("home-shortcuts") {
                FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Pill(tr("Медиатека"), false, Glyph.Library, onClick = showLibrary)
                    Pill(tr("Открыть файл"), false, Glyph.Music) { selectAudio()?.let(model::openFile) }
                    val journal = LocalOpenJournal.current
                    Pill(tr("Машина времени"), false, Glyph.History) { journal(JournalRoute.Memories) }
                    Pill(tr("Папки и источники"), false, Glyph.Folder, onClick = showSettings)
                }
            }
            "pins" -> if (pinned.isNotEmpty()) item("home-pins") { PinnedRail(pinned, state, model, openLibrary) }
            "daily-mix" -> if (state.dailyMix.isNotEmpty()) item("home-daily-mix") {
                DailyMixFeature(state.dailyMix, model, state.dailyMixFromAi,
                    if (aiProviders.isNotEmpty()) ({ aiMixDialog = true }) else null)
            }
            "recent" -> if (recent.isNotEmpty()) item("home-recent") { HomeTrackRows(tr("Недавно слушали"), recent, model, state.current?.path) }
            "memory" -> if (recent.isNotEmpty()) item("home-memory") { HomeMemory(model) }
            "suggestions" -> if (suggestions.value.isNotEmpty()) item("home-suggestions") {
                HomeTrackRows(tr("Может понравиться"), suggestions.value, model, state.current?.path, recommendations = true)
            }
            "albums" -> if (albums.isNotEmpty()) item("home-albums") {
                BrowseRail(tr("Альбомы из медиатеки"), albums.size, key = { albums[it].key }) { index ->
                    val album = albums[index]
                    AlbumTile(album, model, Modifier.width(157.dp)) { openLibrary(LibraryDestination.Album(album.key)) }
                }
            }
            "artists" -> if (artists.isNotEmpty()) item("home-artists") {
                BrowseRail(tr("Исполнители"), artists.size, key = { artists[it].key }) { index ->
                    val artist = artists[index]
                    Box(Modifier.width(151.dp)) {
                        ArtistTile(artist, state, model) { openLibrary(LibraryDestination.Artist(artist.key)) }
                    }
                }
            }
            "favorites" -> if (favorites.isNotEmpty()) {
                item("home-favorites") { Text(tr("Избранное"), style = MaterialTheme.typography.titleLarge) }
                itemsIndexed(favorites, key = { _, track -> track.path }) { index, track ->
                    TrackRow(track, state, model, { model.play(track, favorites) }, edit, leading = index + 1)
                }
            } else if (albums.isEmpty() && tracks.isNotEmpty()) item("home-tracks") {
                HomeTrackRail(tr("Из медиатеки"), tracks.take(12), model, state.current?.path)
            }
        }
        if (sections.isEmpty()) item {
            TextButton(onClick = { model.updateShelf { it.copy(home = LayoutOrder()) } }) { Text(tr("Вернуть разделы главной")) }
        }
    }
    if (aiMixDialog && aiProviders.isNotEmpty()) AiDailyMixDialog(state, model, aiProviders) { aiMixDialog = false }
}

@Composable
private fun HomeHero(state: PlayerState, artTrack: Track?, model: PlayerModel, onArtworkReady: (() -> Unit)?) {
    val colors = MaterialTheme.colorScheme
    val current = state.current
    val playing = state.audio.playing
    val populated = state.tracks.isNotEmpty()
    val cover = rememberArtwork(model, artTrack, size = ArtworkSize.CARD,
        quality = if (current != null) ArtworkQuality.ORIGINAL else LocalArtworkQuality.current,
        onLoaded = onArtworkReady)
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(38.dp)).background(colors.primaryContainer)) {
        val wide = maxWidth >= 500.dp
        val motion = LocalPixelMotion.current
        val angle by animateFloatAsState(if (playing) -7f else 0f, spatialMotion(motion), label = "Home cover")
        val artwork = (maxWidth * (if (wide) .31f else .36f)).coerceIn(106.dp, 206.dp)
        val accents = Brush.linearGradient(listOf(colors.primaryContainer, colors.tertiaryContainer))
        Box(Modifier.matchParentSize().background(accents))
        Column(Modifier.fillMaxWidth().padding(horizontal = if (wide) 25.dp else 16.dp, vertical = if (wide) 24.dp else 18.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                PixelIcon(if (current != null) Glyph.Music else Glyph.Library, null, Modifier.size(18.dp), colors.onPrimaryContainer)
                Text(
                    when {
                        current == null && populated -> tr("Медиатека · {0} треков", state.tracks.size)
                        current == null -> tr("Локальная медиатека")
                        playing -> tr("Сейчас играет")
                        else -> tr("Продолжить прослушивание")
                    },
                    style = MaterialTheme.typography.labelLarge, color = colors.onPrimaryContainer,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(if (wide) 17.dp else 7.dp)) {
                Column(Modifier.weight(1f).then(searchArrival(current?.path ?: "library", motion)), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        current?.displayTitle() ?: if (populated) tr("Твоя музыка") else tr("Музыка на компьютере"),
                        style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineSmall,
                        color = colors.onPrimaryContainer, maxLines = 3, overflow = TextOverflow.Ellipsis,
                    )
                    val subtitle = current?.displayArtist()
                        ?: if (populated) artTrack?.album?.takeIf(String::isNotBlank) else tr("Выбери папку с музыкой")
                    if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onPrimaryContainer,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    if (current != null && state.audio.durationMs > 0) {
                        val duration = state.audio.durationMs
                        val position by model.collectPlaybackPosition(current.path)
                        LinearProgressIndicator(
                            progress = { (position.toFloat() / duration).coerceIn(0f, 1f) },
                            modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                            color = colors.onPrimaryContainer, trackColor = colors.onPrimaryContainer.copy(alpha = .18f),
                        )
                    }
                }
                Box(Modifier.size(artwork + 12.dp), contentAlignment = Alignment.Center) {
                    Box(Modifier.size(artwork * .95f).offset(x = 4.dp, y = 5.dp).rotate(16f)
                        .clip(RoundedCornerShape(28.dp)).background(colors.onPrimaryContainer.copy(alpha = .12f)))
                    Cover(cover, Modifier.graphicsLayer { rotationZ = angle }.size(artwork), Blossom, artTrack, true)
                }
            }
            val action = when {
                current != null -> if (playing) tr("Пауза") else tr("Продолжить")
                populated -> tr("Перемешать")
                else -> tr("Добавить папку")
            }
            val interaction = remember { MutableInteractionSource() }
            val radius by animateDpAsState(if (playing) 15.dp else 26.dp, spatialMotion(motion), label = "Home transport")
            Button(
                modifier = Modifier.heightIn(min = 46.dp).pressMotion(interaction, .94f)
                    .semantics { contentDescription = action },
                interactionSource = interaction,
                shape = RoundedCornerShape(radius),
                onClick = {
                    when {
                        current != null -> model.togglePlayback()
                        populated -> model.playCollection(state.tracks, shuffle = true)
                        else -> selectFolder()?.let(model::addFolder)
                    }
                },
            ) {
                if (current != null) MorphingTransportGlyph(playing, colors.onPrimary, 20.dp)
                else PixelIcon(if (populated) Glyph.Shuffle else Glyph.FolderAdd, null, Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                // Measure both localized labels so the button never clips the fading text.
                Box(Modifier.clearAndSetSemantics {}, contentAlignment = Alignment.Center) {
                    if (current == null) Text(action)
                    else {
                        val progress by animateFloatAsState(if (playing) 1f else 0f,
                            if (motion) tween(220) else snap(), label = "Home playback label")
                        Text(tr("Пауза"), Modifier.graphicsLayer { alpha = (progress * 2f - 1f).coerceAtLeast(0f) })
                        Text(tr("Продолжить"), Modifier.graphicsLayer { alpha = (1f - progress * 2f).coerceAtLeast(0f) })
                    }
                }
            }
        }
    }
}
@Composable
private fun HomeTrackRail(title: String, tracks: List<Track>, model: PlayerModel, currentPath: String?) {
    BrowseRail(title, tracks.size, key = { tracks[it].path }) { index ->
        val track = tracks[index]
        val art = rememberArtwork(model, track, size = ArtworkSize.CARD)
        BrowseTile(track.displayTitle(), track.displayArtist(), Modifier.width(146.dp), { model.play(track, tracks) },
            current = track.path == currentPath) {
            Cover(art, it, RoundedCornerShape(17.dp), track)
        }
    }
}


internal enum class LibraryTab(private val sourceLabel: String, val glyph: Glyph) {
    Songs("Треки", Glyph.Music), Albums("Альбомы", Glyph.Library), Artists("Исполнители", Glyph.Headphones),
    Playlists("Плейлисты", Glyph.Playlist), Favorites("Избранное", Glyph.Favorite), Genres("Жанры", Glyph.Spectrum),
    Folders("Папки", Glyph.Folder), Server("Сервер", Glyph.Cable), Moments("Моменты", Glyph.Bookmark),
    Smart("Умные плейлисты", Glyph.SmartMix), Check("Проверка", Glyph.Check);

    val label: String get() = tr(sourceLabel)
}

internal sealed interface LibraryDestination {
    data class Section(val tab: LibraryTab = LibraryTab.Songs) : LibraryDestination
    data class Album(val key: AlbumKey) : LibraryDestination
    data class Artist(val key: String) : LibraryDestination
    data class Playlist(val id: Long) : LibraryDestination
    data class ServerPlaylist(val id: String) : LibraryDestination
    data class OfflinePlaylist(val id: String) : LibraryDestination
    data class Group(val tab: LibraryTab, val key: String) : LibraryDestination
}

internal enum class LibrarySort(private val sourceLabel: String) {
    Original("По порядку"), Title("По названию"), Artist("По исполнителю"), Date("По году"),
    Count("По числу треков"), Duration("По длительности");

    val label: String get() = tr(sourceLabel)
}

@Composable
internal fun LibraryPage(
    state: PlayerState,
    model: PlayerModel,
    edit: (Track) -> Unit,
    destination: LibraryDestination,
    onOpen: (LibraryDestination) -> Unit,
    onBack: () -> Unit,
) {
    var showName by remember { mutableStateOf(false) }
    var showAi by remember { mutableStateOf(false) }
    var name by remember { mutableStateOf("") }
    var renameId by remember { mutableStateOf<Long?>(null) }
    var offlineToRemove by remember { mutableStateOf<OfflinePlaylist?>(null) }
    val library = state.tracks
    val tabs = if (state.serverLabel == null) LibraryTab.entries.filterNot { it == LibraryTab.Server } else LibraryTab.entries
    val colors = MaterialTheme.colorScheme
    val playlistFilter = remember { FileNameExtensionFilter(tr("Плейлисты M3U"), "m3u8", "m3u") }

    fun renamePlaylist(playlist: Playlist) {
        renameId = playlist.id
        name = playlist.name
        showName = true
    }

    fun exportPlaylist(playlist: Playlist) {
        choosePath(tr("Сохранить плейлист"), save = true, defaultName = "playlist.m3u8", filter = playlistFilter)?.let {
            val path = if (it.fileName.toString().endsWith(".m3u8", true)) it else it.resolveSibling(it.fileName.toString() + ".m3u8")
            model.exportPlaylist(playlist.id, path)
        }
    }

    fun downloadPlaylist(playlist: ServerPlaylist) {
        model.downloadServerPlaylist(playlist.id)
    }

    val catalog = model.libraryGroups
    val sectionState = rememberSaveableStateHolder()
    val section = destination as? LibraryDestination.Section
    if (section == null) {
        when (destination) {
            is LibraryDestination.Album -> {
                val album = catalog.albumsByKey[destination.key]
                if (album != null) AlbumDetail(album, state, model, edit, onBack)
                else MissingLibraryGroup(tr("Альбом не найден"), onBack)
            }
            is LibraryDestination.Artist -> {
                val artist = catalog.artistsByKey[destination.key]
                if (artist != null) sectionState.SaveableStateProvider("artist:${artist.key}") {
                    ArtistDetail(artist, catalog.albumsByKey, state, model, edit,
                        openAlbum = { onOpen(LibraryDestination.Album(it)) }, back = onBack,
                        photoActions = { ArtistPhotoMenu(artist, state, model) })
                }
                else MissingLibraryGroup(tr("Исполнитель не найден"), onBack)
            }
            is LibraryDestination.Group -> {
                val tracks = remember(library, destination) {
                    library.filter { it.sectionGroup(destination.tab) == destination.key }
                }
                TrackGroup(destination.key, tracks, state, model, edit, onBack)
            }
            is LibraryDestination.Playlist -> {
                val playlist = state.playlists.firstOrNull { it.id == destination.id }
                LaunchedEffect(destination.id) {
                    if (state.selectedPlaylist != destination.id) model.selectPlaylist(destination.id)
                }
                if (playlist == null) MissingLibraryGroup(tr("Плейлист не найден"), onBack)
                else {
                    val tracks = state.playlistTracks.takeIf { state.selectedPlaylist == destination.id }.orEmpty()
                    TrackGroup(playlist.name, tracks, state, model, edit, onBack,
                        localPlaylist = playlist.id,
                        remove = { model.removeFromPlaylist(playlist.id, it) },
                        playPlaylist = { model.playPlaylist(playlist.id, shuffle = it) },
                    ) {
                        LocalPlaylistMenu(playlist, state, model, rename = { renamePlaylist(playlist) }, export = { exportPlaylist(playlist) }) {
                            model.deletePlaylist(playlist.id)
                            onBack()
                        }
                    }
                }
            }
            is LibraryDestination.ServerPlaylist -> {
                val playlist = state.serverPlaylists.firstOrNull { it.id == destination.id }
                if (playlist == null) MissingLibraryGroup(tr("Плейлист не найден"), onBack)
                else {
                    val status = ServerPlaylistDownload(playlist, state)
                    val download = { downloadPlaylist(playlist) }
                    TrackGroup(playlist.name, playlist.tracks, state, model, edit, onBack,
                        playPlaylist = { model.playOfflinePlaylist(playlist.tracks, shuffle = it) },
                        keepOccurrences = true,
                        titleStatus = { if (status.allReady) DownloadedBadge() },
                        extraControl = {
                            if (status.canDownload) {
                                DownloadTooltip(status.action) {
                                    FilledTonalIconButton(enabled = !status.pending, onClick = download, modifier = Modifier.size(40.dp)) {
                                        PixelIcon(Glyph.Download, status.action, Modifier.size(18.dp))
                                    }
                                }
                            }
                        },
                        playlistActions = {
                            if (status.inQueue || status.ready > 0 && !status.allReady) {
                                Text(tr("{0} из {1}", status.ready, status.total), style = MaterialTheme.typography.labelMedium)
                                if (status.inQueue && status.total > 0) {
                                    LinearProgressIndicator({ status.ready.toFloat() / status.total }, Modifier.fillMaxWidth())
                                }
                            }
                        },
                    ) {
                        ServerPlaylistMenu(status, download, { model.cancelServerPlaylistDownload(playlist.offlineId) }) {
                            offlineToRemove = it
                        }
                    }
                }
            }
            is LibraryDestination.OfflinePlaylist -> {
                val playlist = state.offlinePlaylists.firstOrNull { it.id == destination.id }
                if (playlist == null) MissingLibraryGroup(tr("Плейлист не найден"), onBack)
                else {
                    TrackGroup(playlist.name, playlist.tracks, state, model, edit, onBack,
                        playPlaylist = { model.playOfflinePlaylist(playlist.tracks, shuffle = it) },
                        keepOccurrences = true,
                        titleStatus = { if (playlist.tracks.size == playlist.total) DownloadedBadge() },
                        playlistActions = {
                            Text(tr("{0} из {1}", playlist.tracks.size, playlist.total), style = MaterialTheme.typography.labelMedium)
                        },
                    ) {
                        ToolIcon(Glyph.Close, tr("Удалить загрузку")) { offlineToRemove = playlist }
                    }
                }
            }
            is LibraryDestination.Section -> Unit
        }
    } else {
    val tab = section.tab
    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val addFolder: @Composable () -> Unit = {
                FilledTonalIconButton(onClick = { selectFolder()?.let(model::addFolder) }) {
                    PixelIcon(Glyph.FolderAdd, tr("Добавить папку"))
                }
            }
            if (maxWidth < 610.dp || maxHeight < 495.dp) {
                var sectionsOpen by remember { mutableStateOf(false) }
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        FilledTonalButton({ sectionsOpen = true }) {
                            PixelIcon(Glyph.Library, tr("Медиатека"))
                            Text(tab.label, Modifier.padding(horizontal = 10.dp), style = MaterialTheme.typography.titleMedium)
                            PixelIcon(Glyph.More, tr("Разделы медиатеки"))
                        }
                        PlayerMenu(sectionsOpen, { sectionsOpen = false }) {
                            tabs.forEach { target ->
                                PlayerMenuItem(text = { Text(target.label) },
                                    leadingIcon = { PixelIcon(if (tab == target) Glyph.Check else target.glyph, null) },
                                    onClick = {
                                        sectionsOpen = false
                                        if (target != tab) onOpen(LibraryDestination.Section(target))
                                    })
                            }
                        }
                    }
                    addFolder()
                }
            } else Column {
                ScreenTitle(tr("Медиатека"), Glyph.Library, if (library.isEmpty()) null else tr("Треков · {0}", library.size)) {
                    addFolder()
                }
                ConnectedChoices(tabs.map { Choice(it.label, it.glyph) }, tabs.indexOf(tab)) {
                    onOpen(LibraryDestination.Section(tabs[it]))
                }
            }
        }
    sectionState.SaveableStateProvider(tab.name) {
    when (tab) {
        LibraryTab.Moments -> return@SaveableStateProvider MomentsPage(state, model)
        LibraryTab.Smart -> return@SaveableStateProvider SmartPage(state, model, edit)
        LibraryTab.Check -> return@SaveableStateProvider CheckLibraryPage(state, model, edit)
        else -> Unit
    }
    var downloadedOnly by rememberSaveable { mutableStateOf(false) }
    val browsing = state.libraryBrowsing.section(tab.name)
    val query = browsing.query
    val descending = browsing.descending
    val albumGrid = state.libraryBrowsing.albumGrid
    val hasTiles = tab in setOf(LibraryTab.Albums, LibraryTab.Artists, LibraryTab.Playlists, LibraryTab.Genres)
    val tiles = if (tab == LibraryTab.Albums) albumGrid else browsing.tiles
    val matcher = remember(query) { LibraryQuery(query) }
    val scroll = rememberLazyListState()
    val gridScroll = if (hasTiles) rememberLazyGridState() else null
    // Override the lazy layout's stable-key anchoring when the user requests a new result order.
    fun resetSectionScroll() {
        scroll.requestScrollToItem(0)
        gridScroll?.requestScrollToItem(0)
    }
    Column(Modifier.fillMaxSize().then(searchArrival(tab, LocalPixelMotion.current))) {
        val sortOptions = when (tab) {
            LibraryTab.Songs, LibraryTab.Favorites, LibraryTab.Server ->
                listOf(LibrarySort.Title, LibrarySort.Artist, LibrarySort.Duration, LibrarySort.Date) +
                    if (tab == LibraryTab.Favorites) listOf(LibrarySort.Original) else emptyList()
            LibraryTab.Playlists -> listOf(LibrarySort.Title, LibrarySort.Count, LibrarySort.Original)
            LibraryTab.Albums -> listOf(LibrarySort.Title, LibrarySort.Artist, LibrarySort.Count, LibrarySort.Date)
            else -> listOf(LibrarySort.Title, LibrarySort.Count)
        }
        val sort = sortOptions.firstOrNull { it.name == browsing.sort } ?: LibrarySort.Title
        var reorder by remember(tab) { mutableStateOf(false) }
        var favoriteOrder by remember(tab) { mutableStateOf<List<Track>?>(null) }
        if (reorder && tab == LibraryTab.Playlists) {
            val choices = remember(state.playlists) { state.playlists.associate { it.id.toString() to it.name } }
            OrderEditor(tab.label, choices, LayoutOrder(state.shelf.playlists), currentLocale.language == "ru",
                { reorder = false }, hide = false) { updated ->
                resetSectionScroll()
                model.updateLibrarySection(tab.name) { it.copy(sort = LibrarySort.Original.name, descending = false) }
                model.updateShelf { it.copy(playlists = updated.order) }
            }
        }
        if (favoriteOrder == null) {
            LibraryListControls(
                query, { value -> model.updateLibrarySection(tab.name) { it.copy(query = value) } },
                sort, { value -> model.updateLibrarySection(tab.name) { it.copy(sort = value.name) } },
                descending, { model.updateLibrarySection(tab.name) { it.copy(descending = !it.descending) } },
                sortOptions, resetScroll = ::resetSectionScroll,
                reorder = when {
                    tab == LibraryTab.Playlists && !downloadedOnly && state.playlists.size > 1 -> ({ reorder = true })
                    tab == LibraryTab.Favorites && state.favoriteTracks.size > 1 -> ({
                        favoriteOrder = state.favoriteTracks.sortedTracks(sort, descending)
                    })
                    else -> null
                },
            )
        }
        favoriteOrder?.let { order ->
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Свой порядок"), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                TextButton({ favoriteOrder = null }) { Text(tr("Отмена")) }
                Button({
                    model.updateLibrarySection(tab.name) { it.copy(sort = LibrarySort.Original.name, descending = false) }
                    model.updateShelf { it.copy(liked = order.map(Track::path)) }
                    favoriteOrder = null
                }) { Text(tr("Готово")) }
            }
            FavoriteOrderList(order, state, model, edit, scroll, Modifier.weight(1f)) { from, to ->
                favoriteOrder = favoriteOrder?.toMutableList()?.apply { add(to, removeAt(from)) }
            }
            return@Column
        }
        if (hasTiles) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                listOf(true to tr("Плитки"), false to tr("Список")).forEach { (showTiles, label) ->
                    Pill(label, tiles == showTiles, compact = true) {
                        if (tab == LibraryTab.Albums) model.setAlbumGrid(showTiles)
                        else model.updateLibrarySection(tab.name) { it.copy(tiles = showTiles) }
                    }
                }
            }
        }
        when (tab) {
            LibraryTab.Playlists -> {
                Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = downloadedOnly, onClick = {
                        downloadedOnly = !downloadedOnly
                        resetSectionScroll()
                    },
                        label = { Text(tr("Скачанные")) })
                    FilledTonalButton(onClick = { renameId = null; name = ""; showName = true }) {
                        PixelIcon(Glyph.PlaylistAdd, null, Modifier.size(19.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr("Создать плейлист"))
                    }
                    TextButton(onClick = {
                        choosePath(tr("Импорт плейлиста"), filter = playlistFilter)?.let(model::importPlaylist)
                    }) { Text(tr("Импорт M3U")) }
                    TextButton(onClick = { showAi = true }, enabled = library.isNotEmpty() || state.serverTracks.isNotEmpty()) {
                        Text(tr("Плейлист от ИИ"))
                    }
                }
                val entries = remember(state.playlists, matcher, sort, descending) {
                    state.playlists.filter { matcher.matches(it.name) }.sortedForDisplay(
                        sort, descending, title = { it.name }, count = { it.trackCount },
                    )
                }
                val serverEntries = remember(state.serverPlaylists, matcher, sort, descending) {
                    state.serverPlaylists.filter { matcher.matches(it.name) }.sortedForDisplay(
                        sort, descending, title = { it.name }, count = { it.tracks.size },
                    )
                }
                val downloadedEntries = state.offlinePlaylists.filter { matcher.matches(it.name) }.sortedForDisplay(
                    sort, descending, title = { it.name }, count = { it.tracks.size },
                )
                if (downloadedOnly) {
                    val queuedKeys = remember(state.offlineTransfers) {
                        state.offlineTransfers.filter { it.failure == null }.mapTo(hashSetOf(), OfflineTransfer::key)
                    }
                    if (downloadedEntries.isEmpty()) EmptyLibraryList(matcher.active, tr("Скачанные плейлисты"),
                        tr("Скачай трек или плейлист с музыкального сервера."), Glyph.Playlist)
                    else CollectionGrid(tiles, 245.dp, checkNotNull(gridScroll)) {
                        items(downloadedEntries, key = { "offline:${it.id}" }) { list ->
                            PlaylistCard(list.name, list.total, list.tracks, model,
                                open = { onOpen(LibraryDestination.OfflinePlaylist(list.id)) },
                                play = { model.playOfflinePlaylist(list.tracks) },
                                shuffle = { model.playOfflinePlaylist(list.tracks, shuffle = true) },
                                source = tr("{0} из {1}", list.tracks.size, list.total),
                                progress = {
                                    if (list.tracks.size < list.total && list.keys.any { it in queuedKeys }) {
                                        PlaylistDownloadProgress(list.tracks.size, list.keys, state.offlineTransfers, showCount = false)
                                    }
                                },
                            ) {
                                PlaylistOptions { close ->
                                    PlayerMenuItem(text = { Text(tr("Удалить загрузку")) }, onClick = {
                                        close()
                                        offlineToRemove = list
                                    })
                                }
                            }
                        }
                    }
                } else if (entries.isEmpty() && serverEntries.isEmpty()) EmptyLibraryList(matcher.active, tr("Здесь будут плейлисты"), tr("Добавляй песни через меню рядом с треком."), Glyph.Playlist)
                else CollectionGrid(tiles, 245.dp, checkNotNull(gridScroll)) {
                    items(entries, key = { it.id }) { list ->
                        val tracks by produceState(emptyList<Track>(), model, list, state.tracks, state.serverTracks) {
                            value = model.tracksInPlaylist(list.id)
                        }
                        PlaylistCard(list.name, list.trackCount, tracks, model,
                            open = { onOpen(LibraryDestination.Playlist(list.id)) },
                            play = { model.playPlaylist(list.id, shuffle = false) },
                            shuffle = { model.playPlaylist(list.id, shuffle = true) },
                        ) {
                            LocalPlaylistMenu(list, state, model, rename = { renamePlaylist(list) }, export = { exportPlaylist(list) }) {
                                model.deletePlaylist(list.id)
                            }
                        }
                    }
                    items(serverEntries, key = { "server:${it.id}" }) { list ->
                        val status = ServerPlaylistDownload(list, state)
                        PlaylistCard(list.name, list.tracks.size, list.tracks, model,
                            open = { onOpen(LibraryDestination.ServerPlaylist(list.id)) },
                            play = { model.playOfflinePlaylist(list.tracks) },
                            shuffle = { model.playOfflinePlaylist(list.tracks, shuffle = true) },
                            source = when {
                                status.allReady -> tr("Скачано")
                                status.ready > 0 -> tr("Скачано {0} из {1}", status.ready, status.total)
                                else -> state.serverLabel
                            },
                            progress = {
                                if (status.saved != null && status.inQueue) {
                                    PlaylistDownloadProgress(status.ready, list.downloadKeys, state.offlineTransfers)
                                }
                            },
                        ) {
                            ServerPlaylistMenu(status, { downloadPlaylist(list) }, { model.cancelServerPlaylistDownload(list.offlineId) }) {
                                offlineToRemove = it
                            }
                        }
                    }
                }
            }
            LibraryTab.Albums -> {
                val entries = rememberCatalogList(catalog, matcher, sort, descending) {
                    catalog.albums.filter { matcher.matches(it.title, it.artist) }.sortedForDisplay(
                        sort, descending, title = { it.title }, artist = { it.artist },
                        count = { it.tracks.size }, year = { it.tracks.firstOrNull()?.year.orEmpty() },
                    )
                }
                if (entries == null) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    return@Column
                }
                val albumScroll = checkNotNull(gridScroll)
                if (albumGrid) {
                    PrefetchLibraryArtwork(entries, albumScroll, {
                        albumScroll.layoutInfo.visibleItemsInfo.let { visible ->
                            if (visible.isEmpty()) null else visible.minOf { it.index }..visible.maxOf { it.index }
                        }
                    }) { release, revision, quality ->
                        prefetchTrackArtwork(model, release.tracks.firstOrNull(), revision, quality, ArtworkSize.CARD)
                    }
                } else {
                    PrefetchLibraryArtwork(entries, scroll, { scroll.artworkViewport() }) { release, revision, quality ->
                        prefetchTrackArtwork(model, release.tracks.firstOrNull(), revision, quality, ArtworkSize.THUMBNAIL)
                    }
                }
                if (entries.isEmpty()) EmptyLibraryList(matcher.active)
                else if (albumGrid) LazyVerticalGrid(
                    columns = GridCells.Adaptive(124.dp),
                    modifier = Modifier.fillMaxWidth(),
                    state = albumScroll,
                    horizontalArrangement = Arrangement.spacedBy(9.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp),
                    contentPadding = PaddingValues(bottom = 9.dp),
                ) {
                    items(entries, key = AlbumGroup::key) { release ->
                        AlbumTile(release, model) { onOpen(LibraryDestination.Album(release.key)) }
                    }
                } else LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(entries, key = { _, release -> release.key }) { _, release ->
                        AlbumRow(release, model) { onOpen(LibraryDestination.Album(release.key)) }
                    }
                }
            }
            LibraryTab.Artists -> {
                val entries = rememberCatalogList(catalog, matcher, sort, descending) {
                    catalog.artists.filter { matcher.matches(it.name) }.sortedForDisplay(
                        sort, descending, title = { it.name }, count = { it.tracks.size },
                    )
                }
                if (entries == null) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                    return@Column
                }
                if (!state.artistArtworkOnline && !tiles) {
                    PrefetchLibraryArtwork(entries, scroll, { scroll.artworkViewport() }) { artist, revision, quality ->
                        val fallback = artist.tracks.firstOrNull().takeIf { state.appearance.artistAlbumCoverFallback }
                        val key = artistArtworkKey(artist.key, revision, false, fallback, ArtworkSize.THUMBNAIL, quality)
                        loadArtistArtwork(model, artist.key, artist.name, fallback, false, key, prefetch = true)
                    }
                }
                if (entries.isEmpty()) EmptyLibraryList(matcher.active)
                else if (tiles) CollectionGrid(true, 142.dp, checkNotNull(gridScroll)) {
                    items(entries, key = ArtistGroup::key) { artist ->
                        ArtistTile(artist, state, model) { onOpen(LibraryDestination.Artist(artist.key)) }
                    }
                } else LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(entries, key = { _, groupArtist -> groupArtist.key }) { _, groupArtist ->
                        ArtistRow(groupArtist, state, model) { onOpen(LibraryDestination.Artist(groupArtist.key)) }
                    }
                }
            }
            LibraryTab.Genres, LibraryTab.Folders -> {
                val entries = rememberCatalogList(library, tab, matcher, sort, descending) {
                    library.groupBy { ensureActive(); it.sectionGroup(tab) }.entries.filter { matcher.matches(it.key) }
                        .sortedForDisplay(sort, descending, title = { it.key }, count = { it.value.size })
                }
                if (entries == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                else if (entries.isEmpty()) EmptyLibraryList(matcher.active)
                else if (tab == LibraryTab.Genres && tiles) CollectionGrid(true, 212.dp, checkNotNull(gridScroll)) {
                    items(entries, key = { it.key }) { (title, tracks) ->
                        GenreTile(title, tracks, model) { onOpen(LibraryDestination.Group(tab, title)) }
                    }
                } else LazyColumn(state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    itemsIndexed(entries, key = { _, pair -> pair.key }) { _, (title, tracks) ->
                        val folder = tab == LibraryTab.Folders
                        val art = if (folder) null else rememberArtwork(model, tracks.first())
                        GroupRow(title, tr("Треков · {0}", tracks.size), art,
                            if (folder) Glyph.Folder else Glyph.Music) { onOpen(LibraryDestination.Group(tab, title)) }
                    }
                }
            }
            else -> {
                val downloadedPaths = state.downloadedPaths.takeIf { tab == LibraryTab.Server && downloadedOnly }
                val source = when (tab) {
                    LibraryTab.Favorites -> state.favoriteTracks
                    LibraryTab.Server -> state.serverTracks
                    else -> library
                }
                val server = if (tab == LibraryTab.Songs) state.navidromeTracks else emptyList()
                val result = rememberTrackList(source, matcher, sort, descending, server, downloadedPaths)
                val tracks = result.orEmpty()
                if (tab == LibraryTab.Server || tracks.isNotEmpty()) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (tab == LibraryTab.Server) {
                            FilterChip(selected = downloadedOnly, onClick = {
                                downloadedOnly = !downloadedOnly
                                resetSectionScroll()
                            }, label = { Text(tr("Скачанные")) }, modifier = Modifier.align(Alignment.CenterVertically))
                            FilledTonalButton(
                                onClick = model::syncServer,
                                enabled = !state.serverBusy && !state.serverNeedsLogin,
                                modifier = Modifier.align(Alignment.CenterVertically),
                            ) {
                                if (state.serverBusy) {
                                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(tr(if (state.serverBusy) "Синхронизация…" else "Синхронизировать"))
                            }
                        }
                        if (tracks.isNotEmpty()) {
                            FilledTonalButton(
                                onClick = { model.playCollection(tracks, shuffle = true) },
                                colors = ButtonDefaults.filledTonalButtonColors(containerColor = colors.tertiaryContainer),
                                modifier = Modifier.align(Alignment.CenterVertically),
                            ) {
                                PixelIcon(Glyph.Shuffle, null, Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(tr("Перемешать"))
                            }
                        }
                        if (tab == LibraryTab.Server && state.serverTracks.isNotEmpty()) {
                            Box(Modifier.align(Alignment.CenterVertically)) { ServerCatalogDownloadAction(state, model) }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                }
                if (tracks.isNotEmpty()) {
                    TrackList(tracks, state, model, edit, modifier = Modifier.weight(1f), remote = tab == LibraryTab.Server, scroll = scroll)
                } else if (result == null) {
                    LinearWavyProgressIndicator(Modifier.fillMaxWidth())
                } else if (downloadedPaths != null) {
                    EmptyLibraryList(matcher.active, tr("Скачанных треков пока нет"),
                        tr("Скачай трек или плейлист с музыкального сервера."), Glyph.Download)
                } else {
                    val message = when (tab) {
                        LibraryTab.Favorites -> tr("Нажми сердечко возле любимого трека.")
                        LibraryTab.Server -> tr("Синхронизируй медиатеку, чтобы получить треки с сервера.")
                        else -> tr("Добавь папку с музыкой или открой файл.")
                    }
                    EmptyLibraryList(matcher.active, tr("Здесь пока пусто"), message, Glyph.Library)
                }
            }
        }
    }
    }
    }

    }
    offlineToRemove?.let { playlist ->
        val keys = playlist.keys.toSet()
        val shared = state.offlinePlaylists.any { other ->
            other.id != playlist.id && other.keys.any { it in keys && it in state.downloadedServerKeys }
        }
        RemoveSavedPlaylistDialog(playlist.name, keys.count { it in state.downloadedServerKeys }, shared, { offlineToRemove = null }) {
            offlineToRemove = null
            model.removeOfflinePlaylist(playlist.id, keys)
            if (destination == LibraryDestination.OfflinePlaylist(playlist.id)) onBack()
        }
    }
    if (showAi) AiPlaylistDialog(state, model) { showAi = false }
    if (showName) {
        AlertDialog(
            onDismissRequest = { showName = false },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(if (renameId == null) tr("Новый плейлист") else tr("Имя плейлиста")) },
            text = { OutlinedTextField(name, { name = it }, singleLine = true, label = { Text(tr("Название")) }) },
            confirmButton = {
                Button(enabled = name.isNotBlank(), onClick = {
                    val id = renameId
                    if (id == null) model.createPlaylist(name.trim()) else model.renamePlaylist(id, name.trim())
                    showName = false
                }) { Text(tr("Сохранить")) }
            },
            dismissButton = { TextButton(onClick = { showName = false }) { Text(tr("Отмена")) } },
        )
    }
}

@Composable
private fun PlaylistDownloadProgress(ready: Int, keys: List<String>, transfers: List<OfflineTransfer>, showCount: Boolean = true) {
    if (keys.isEmpty()) return
    val active = transfers.firstOrNull { it.active && it.total > 0 }
    val partial = if (active == null) 0.0 else {
        (active.received.toDouble() / active.total).coerceIn(0.0, 1.0) * keys.count { it == active.key }
    }
    val progress = ((ready + partial) / keys.size).toFloat().coerceIn(0f, 1f)
    if (showCount) {
        Text(tr("{0} из {1}", ready, keys.size), style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
}

@Composable
private fun ServerCatalogDownloadAction(state: PlayerState, model: PlayerModel) {
    val batch = state.offlineCatalogDownload
    val transfers = state.offlineTransfers.filter { batch != null && it.key in batch.keys }
    if (batch != null && transfers.any { it.failure == null }) {
        val active = transfers.firstOrNull { it.active && it.total > 0 }
        val partial = if (active == null) 0.0 else (active.received.toDouble() / active.total).coerceIn(0.0, 1.0)
        val fraction = ((batch.ready + partial) / batch.keys.size).toFloat().coerceIn(0f, 1f)
        val colors = MaterialTheme.colorScheme
        Surface(shape = SoftCorner, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
            Row(
                Modifier.width(176.dp).padding(start = 10.dp, end = 2.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                PixelIcon(Glyph.Download, tr("Скачивается"), Modifier.size(16.dp))
                Column(Modifier.weight(1f).padding(vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("{0} из {1}", batch.ready, batch.keys.size), style = MaterialTheme.typography.labelSmall,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                    LinearProgressIndicator(
                        { fraction }, Modifier.fillMaxWidth().height(4.dp),
                        color = colors.primary, trackColor = colors.outlineVariant, gapSize = 0.dp,
                        drawStopIndicator = {},
                    )
                }
                val cancel = tr("Отменить массовую загрузку")
                DownloadTooltip(cancel) {
                    ToolIcon(Glyph.Close, cancel, Modifier.size(36.dp), onClick = model::cancelServerCatalogDownload)
                }
            }
        }
    } else {
        val allSaved = state.serverTracks.all { it.path in state.downloadedPaths }
        FilledTonalButton(enabled = !allSaved, onClick = model::downloadServerCatalog) {
            PixelIcon(if (allSaved) Glyph.Check else Glyph.Download, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (allSaved) tr("Всё скачано") else tr("Скачать всё"), maxLines = 1)
        }
    }
}

private class ServerPlaylistDownload(playlist: ServerPlaylist, state: PlayerState) {
    val saved = state.offlinePlaylists.firstOrNull { it.id == playlist.offlineId }
    val total = playlist.tracks.size + playlist.unresolvedCount
    private val missing = playlist.tracks.filterNot { it.path in state.downloadedPaths }
    val ready = playlist.tracks.size - missing.size
    val allReady = total > 0 && ready == total
    val removable = if (saved != null || ready > 0) OfflinePlaylist(
        playlist.offlineId, playlist.name, saved?.tracks.orEmpty(), (playlist.downloadKeys + saved?.keys.orEmpty()).distinct(),
    ) else null
    private val updated = saved != null && (saved.keys != playlist.downloadKeys || saved.name != playlist.name)
    private val complete = saved != null && !updated && allReady
    val canCancel = state.downloadsByPlaylist[playlist.offlineId].orEmpty().isNotEmpty()
    val inQueue = missing.any { it.path in state.queuedDownloadPaths }
    val pending = state.offlineFolder != null && saved != null && !updated && missing.isNotEmpty() &&
        missing.all { it.path in state.queuedDownloadPaths }
    val canDownload = playlist.unresolvedCount == 0 && ((!complete && total > 0) || updated)
    val action: String get() = when {
        updated -> tr("Обновить загрузку")
        saved != null -> tr("Доскачать")
        else -> tr("Скачать плейлист")
    }
}

@Composable
private fun PlaylistOptions(actions: @Composable (close: () -> Unit) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    val close = { expanded = false }
    Box {
        ToolIcon(Glyph.More, tr("Действия с плейлистом")) { expanded = true }
        PlayerMenu(expanded, close) { actions(close) }
    }
}

@Composable
private fun LocalPlaylistMenu(list: Playlist, state: PlayerState, model: PlayerModel,
    rename: () -> Unit, export: () -> Unit, delete: () -> Unit) {
    PlaylistOptions { close ->
        val id = list.pinKey()
        TrackAction(pinLabel(state.shelf.pins.isPinned(id)), if (state.shelf.pins.isPinned(id)) Glyph.PinFilled else Glyph.Pin) { close(); model.pin("playlist", id) }
        PlayerMenuItem(text = { Text(tr("Переименовать")) }, onClick = { close(); rename() })
        PlayerMenuItem(text = { Text(tr("Экспорт M3U8")) }, onClick = { close(); export() })
        PlayerMenuItem(text = { Text(tr("Удалить плейлист")) }, onClick = { close(); delete() })
    }
}

@Composable
private fun ServerPlaylistMenu(
    status: ServerPlaylistDownload, download: () -> Unit, cancel: () -> Unit, remove: (OfflinePlaylist) -> Unit,
) {
    PlaylistOptions { close ->
        if (status.canDownload || status.saved == null) {
            PlayerMenuItem(text = { Text(status.action) }, enabled = status.canDownload && !status.pending, onClick = {
                close()
                download()
            })
        }
        if (status.canCancel) {
            PlayerMenuItem(text = { Text(tr("Отменить загрузку")) }, onClick = {
                close()
                cancel()
            })
        }
        status.removable?.let { saved ->
            PlayerMenuItem(text = { Text(tr("Удалить загрузку")) }, onClick = {
                close()
                remove(saved)
            })
        }
    }
}

private fun AlbumGroup.subtitle(): String = listOfNotNull(artist.takeIf(String::isNotBlank), tr("Треков · {0}", tracks.size))
    .joinToString("  •  ")

private fun Track.sectionGroup(tab: LibraryTab): String = when (tab) {
    LibraryTab.Genres -> genre.ifBlank { tr("Без жанра") }
    else -> runCatching { Path.of(path).parent?.toString() }.getOrNull().orEmpty().ifBlank { tr("Неизвестная папка") }
}

private fun <T> List<T>.sortedForDisplay(
    sort: LibrarySort, descending: Boolean, title: (T) -> String, artist: (T) -> String = title,
    count: (T) -> Int = { 0 }, year: (T) -> String = { "" }, duration: (T) -> Long = { 0 },
): List<T> {
    val byTitle = compareBy(String.CASE_INSENSITIVE_ORDER, title)
    if (sort == LibrarySort.Original) return if (descending) asReversed() else this
    val comparator = when (sort) {
        LibrarySort.Artist -> compareBy(String.CASE_INSENSITIVE_ORDER, artist).then(byTitle)
        LibrarySort.Count -> compareBy(count).then(byTitle)
        LibrarySort.Date -> compareBy(year).then(byTitle)
        LibrarySort.Duration -> compareBy(duration).then(byTitle)
        LibrarySort.Title, LibrarySort.Original -> byTitle
    }
    return sortedWith(if (descending) comparator.reversed() else comparator)
}

internal fun List<Track>.sortedTracks(sort: LibrarySort, descending: Boolean): List<Track> {
    if (sort == LibrarySort.Artist) {
        // Splitting featured artists for every comparison makes a large sort disproportionately expensive.
        val byArtist = compareBy(String.CASE_INSENSITIVE_ORDER) { entry: Pair<Track, String> -> entry.second }
            .thenBy(String.CASE_INSENSITIVE_ORDER) { it.first.displayTitle() }
        return map { it to it.displayArtist() }.sortedWith(if (descending) byArtist.reversed() else byArtist)
            .map { it.first }
    }
    return sortedForDisplay(sort, descending, title = Track::displayTitle, year = Track::year, duration = Track::durationMs)
}

@Composable
private fun rememberTrackList(
    source: List<Track>, matcher: LibraryQuery, sort: LibrarySort, descending: Boolean,
    server: List<Track> = emptyList(), downloaded: Set<String>? = null,
): List<Track>? {
    if (!matcher.active && downloaded == null && server.isEmpty() && sort == LibrarySort.Original) {
        return remember(source, descending) { if (descending) source.asReversed() else source }
    }
    return rememberCatalogList(source, server, matcher, sort, descending, downloaded) {
        val catalog = if (server.isEmpty()) source else pixelplayer.desktop.library.DailyMixCatalog(source, server).tracks
        val filtered = if (!matcher.active && downloaded == null) catalog else catalog.filter { track ->
            ensureActive()
            (downloaded == null || track.path in downloaded) && matcher.matches(track)
        }
        filtered.sortedTracks(sort, descending)
    }
}

// Each query owns its result, so a cancelled sort can never replace a newer catalog or filter.
@Composable
private fun <T> rememberCatalogList(
    vararg keys: Any?, build: suspend kotlinx.coroutines.CoroutineScope.() -> List<T>,
): List<T>? {
    val result = remember(*keys) { mutableStateOf<List<T>?>(null) }
    LaunchedEffect(result) { result.value = withContext(Dispatchers.Default, build) }
    return result.value
}

@Composable
internal fun LibraryListControls(
    query: String, onQuery: (String) -> Unit, sort: LibrarySort, onSort: (LibrarySort) -> Unit,
    descending: Boolean, reverse: () -> Unit, options: List<LibrarySort>,
    resetScroll: () -> Unit,
    reorder: (() -> Unit)? = null,
) {
    var menu by remember { mutableStateOf(false) }
    val updateQuery: (String) -> Unit = { value ->
        if (value != query) {
            resetScroll()
            onQuery(value)
        }
    }
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically) {
        MusicSearchField(query, updateQuery, tr("Фильтр списка"), Modifier.weight(1f))
        if (reorder != null) FilledTonalIconButton(reorder) { PixelIcon(Glyph.Reorder, tr("Свой порядок")) }
        Box {
            FilledTonalButton(onClick = { menu = true }) { Text(sort.label, maxLines = 1) }
            PlayerMenu(expanded = menu, onDismissRequest = { menu = false }) {
                options.forEach { option ->
                    PlayerMenuItem(text = { Text(option.label) }, chosen = option == sort, onClick = {
                        if (option != sort) {
                            resetScroll()
                            onSort(option)
                        }
                        menu = false
                    })
                }
            }
        }
        val direction = if (descending) tr("Убывание") else tr("Возрастание")
        FilledTonalIconButton(
            onClick = {
                resetScroll()
                reverse()
            },
            modifier = Modifier.semantics { contentDescription = tr("Порядок сортировки · {0}", direction) },
        ) {
            Text(if (descending) "↓" else "↑", style = MaterialTheme.typography.titleMedium)
        }
    }
}

@Composable
private fun EmptyLibraryList(
    filtered: Boolean, title: String = tr("Медиатека пуста"), message: String = tr("Добавь папку с музыкой."), icon: Glyph = Glyph.Folder,
) {
    if (filtered) Hint(tr("Совпадений нет"), tr("Попробуй изменить фильтр."), Glyph.Search, Modifier.fillMaxSize())
    else Hint(title, message, icon, Modifier.fillMaxSize())
}

@Composable
private fun MissingLibraryGroup(title: String, back: () -> Unit) {
    Column(Modifier.fillMaxSize()) {
        ToolIcon(Glyph.Back, tr("Назад"), onClick = back)
        Hint(title, tr("Элемент больше не доступен в медиатеке."), Glyph.Library, Modifier.fillMaxSize())
    }
}

@Composable
private fun AlbumRow(album: AlbumGroup, model: PlayerModel, open: () -> Unit) {
    val art = rememberArtwork(model, album.tracks.firstOrNull())
    GroupRow(album.title, album.subtitle(), art, Glyph.Music, open = open)
}

@Composable
private fun AlbumTile(album: AlbumGroup, model: PlayerModel, modifier: Modifier = Modifier, open: () -> Unit) {
    val track = album.tracks.firstOrNull()
    val art = rememberArtwork(model, track, size = ArtworkSize.CARD)
    BrowseTile(album.title, album.artist.ifBlank { tr("Треков · {0}", album.tracks.size) }, modifier, open) {
        Cover(art, it, RoundedCornerShape(18.dp), track)
    }
}

@Composable
internal fun rememberArtistPortrait(artist: ArtistGroup, state: PlayerState, model: PlayerModel, size: ArtworkSize): CoverData? =
    rememberArtistArtwork(model, artist.key, artist.name,
        artist.tracks.firstOrNull().takeIf { state.appearance.artistAlbumCoverFallback }, size)

@Composable
private fun ArtistRow(artist: ArtistGroup, state: PlayerState, model: PlayerModel, open: () -> Unit) {
    val art = rememberArtistPortrait(artist, state, model, ArtworkSize.THUMBNAIL)
    GroupRow(artist.name, tr("Треков · {0}", artist.tracks.size), art, Glyph.Music, CircleShape, artistPicture = true, open = open)
}

@Composable
private fun CollectionGrid(tiles: Boolean, minimumWidth: Dp, state: LazyGridState, content: LazyGridScope.() -> Unit) {
    LazyVerticalGrid(
        columns = if (tiles) GridCells.Adaptive(minimumWidth) else GridCells.Fixed(1),
        state = state, horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 8.dp),
        content = content,
    )
}

@Composable
private fun RemoveSavedPlaylistDialog(
    name: String, downloaded: Int, shared: Boolean, dismiss: () -> Unit, remove: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = dismiss,
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить загрузку")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(tr("Удалить с диска все скачанные треки плейлиста «{0}»?", name))
                Text(tr("Скачано треков · {0}", downloaded), style = MaterialTheme.typography.bodyMedium)
                if (shared) Text(tr("Общие треки также исчезнут из офлайна других плейлистов."))
            }
        },
        confirmButton = { TextButton(onClick = remove) { Text(tr(if (shared) "Удалить и общие треки" else "Удалить загрузку")) } },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена")) } },
    )
}

@Composable
private fun TrackGroup(
    title: String, tracks: List<Track>, state: PlayerState, model: PlayerModel, edit: (Track) -> Unit, back: () -> Unit,
    remove: ((Track) -> Unit)? = null, playPlaylist: ((Boolean) -> Unit)? = null,
    keepOccurrences: Boolean = false,
    localPlaylist: Long? = null,
    titleStatus: @Composable () -> Unit = {},
    extraControl: @Composable () -> Unit = {},
    playlistActions: @Composable () -> Unit = {},
    actions: @Composable () -> Unit = {},
) {
    var query by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(LibrarySort.Original.name) }
    var descending by rememberSaveable { mutableStateOf(false) }
    val matcher = remember(query) { LibraryQuery(query) }
    val sort = LibrarySort.valueOf(sortName)
    val scroll = rememberLazyListState()
    val entries = rememberTrackList(tracks, matcher, sort, descending)
    Column(Modifier.fillMaxSize()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            ToolIcon(Glyph.Back, tr("Назад"), onClick = back)
            Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(title, Modifier.weight(1f, fill = false), style = MaterialTheme.typography.titleLarge,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                titleStatus()
            }
            actions()
        }
        if (playPlaylist != null) {
            val colors = MaterialTheme.colorScheme
            Row(
                Modifier.fillMaxWidth().padding(vertical = 8.dp).clip(LargeCorner)
                    .background(Brush.horizontalGradient(listOf(colors.surfaceContainer, colors.secondaryContainer))).padding(14.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically,
            ) {
                PlaylistArtwork(model, tracks, Modifier.width(112.dp))
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Text(tr("Треков · {0}", tracks.size), style = MaterialTheme.typography.labelLarge)
                    val credits = remember(tracks) { playlistArtists(tracks) }
                    if (credits.isNotEmpty()) Text(credits, style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    PlaylistControls(tracks.isNotEmpty(), { playPlaylist(false) }, { playPlaylist(true) }, extraControl)
                    if (localPlaylist != null) {
                        val key = localPlaylist.toString()
                        val selected = state.shelf.playlistPresets[key]
                        val presets = pixelplayer.desktop.audio.EqualizerPreset.entries
                        var expanded by remember { mutableStateOf(false) }
                        Box {
                            TextButton(onClick = { expanded = true }) {
                                PixelIcon(Glyph.Spectrum, null, Modifier.size(19.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(presets.find { it.name == selected }?.label ?: tr("Звук устройства"))
                            }
                            PlayerMenu(expanded, { expanded = false }) {
                                for (preset in listOf(null) + presets) {
                                    PlayerMenuItem(text = { Text(preset?.label ?: tr("Звук устройства")) },
                                        leadingIcon = { if (preset?.name == selected) PixelIcon(Glyph.Check, null) },
                                        onClick = {
                                            model.updateShelf { it.copy(playlistPresets = if (preset == null) it.playlistPresets - key
                                                else it.playlistPresets + (key to preset.name)) }
                                            expanded = false
                                        })
                                }
                            }
                        }
                    }
                    playlistActions()
                }
            }
        }
        LibraryListControls(query, { query = it }, sort, { sortName = it.name }, descending, { descending = !descending },
            listOf(LibrarySort.Original, LibrarySort.Title, LibrarySort.Artist, LibrarySort.Duration),
            resetScroll = { scroll.requestScrollToItem(0) })
        if (entries == null) LinearWavyProgressIndicator(Modifier.fillMaxWidth())
        else if (entries.isEmpty()) EmptyLibraryList(matcher.active, tr("Нет треков"), tr("Треки появятся здесь после добавления."))
        else TrackList(entries, state, model, edit, modifier = Modifier.weight(1f), scroll = scroll, remove = remove,
            keepOccurrences = keepOccurrences, localPlaylist = localPlaylist)
    }
}

@Composable
private fun AlbumDetail(album: AlbumGroup, state: PlayerState, model: PlayerModel, edit: (Track) -> Unit, back: () -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var sortName by rememberSaveable { mutableStateOf(LibrarySort.Original.name) }
    var descending by rememberSaveable { mutableStateOf(false) }
    val matcher = remember(query) { LibraryQuery(query) }
    val sort = LibrarySort.valueOf(sortName)
    val scroll = rememberLazyListState()
    val result = rememberTrackList(album.tracks, matcher, sort, descending)
    val entries = result.orEmpty()
    val discGroups = remember(entries, sort) {
        if (sort == LibrarySort.Original) entries.groupBy { it.disc.coerceAtLeast(1) } else mapOf(1 to entries)
    }
    val art = rememberArtwork(model, album.tracks.firstOrNull(), size = ArtworkSize.HERO)
    LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        item("album-header") {
            DetailHeader(
                title = album.title,
                albumKey = album.key,
                pinKey = album.pinKey(),
                pins = state.shelf.pins,
                subtitle = album.subtitle(),
                art = art,
                track = album.tracks.firstOrNull(),
                shape = RoundedCornerShape(35.dp),
                tracks = album.tracks,
                model = model,
                back = back,
            )
        }
        item("album-filters") {
            LibraryListControls(query, { query = it }, sort, { sortName = it.name }, descending, { descending = !descending },
                listOf(LibrarySort.Original, LibrarySort.Title, LibrarySort.Artist, LibrarySort.Duration),
                resetScroll = { scroll.requestScrollToItem(0) })
        }
        if (result == null) item("album-loading") { LinearWavyProgressIndicator(Modifier.fillMaxWidth()) }
        else if (entries.isEmpty()) item("album-empty") { SearchResultHeading(tr("Совпадений нет")) }
        discGroups.forEach { (disc, tracks) ->
            if (discGroups.size > 1) item("disc-$disc") {
                Text(tr("Диск {0}", disc), Modifier.padding(start = 11.dp, top = 14.dp, bottom = 5.dp),
                    style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            itemsIndexed(tracks, key = { _, track -> track.path }) { index, track ->
                TrackRow(track, state, model, { model.play(track, entries) }, edit,
                    leading = track.number.takeIf { it > 0 } ?: index + 1)
            }
        }
    }
}

@Composable
private fun DetailHeader(
    title: String, subtitle: String, art: CoverData?, track: Track?, shape: Shape,
    albumKey: pixelplayer.desktop.library.AlbumKey, pinKey: String, pins: List<HomePin>,
    tracks: List<Track>, model: PlayerModel, back: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    BoxWithConstraints(Modifier.fillMaxWidth().clip(RoundedCornerShape(36.dp)).background(colors.surfaceContainerHigh)) {
        val wide = maxWidth >= 500.dp
        val backdrop = Brush.horizontalGradient(listOf(colors.surfaceContainerHigh, colors.primaryContainer))
        Box(Modifier.matchParentSize().background(backdrop))
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                FilledTonalIconButton(onClick = back) { PixelIcon(Glyph.Back, tr("Назад")) }
                Spacer(Modifier.weight(1f))
                val journal = LocalOpenJournal.current
                val pinned = pins.isPinned(pinKey)
                val label = pinLabel(pinned)
                DownloadTooltip(label) {
                    ToolIcon(if (pinned) Glyph.PinFilled else Glyph.Pin, label,
                        modifier = Modifier.clip(CircleShape).background(
                            if (pinned) colors.primaryContainer else colors.surfaceContainerHigh),
                        tint = if (pinned) colors.onPrimaryContainer else colors.onSurfaceVariant) {
                        model.pin("album", pinKey)
                    }
                }
                Spacer(Modifier.width(6.dp))
                Pill(tr("Статистика"), false, Glyph.Stats) { journal(JournalRoute.Details(albumKey.title, albumKey)) }
            }
            val text: @Composable () -> Unit = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(title, style = if (wide) MaterialTheme.typography.displaySmall else MaterialTheme.typography.headlineMedium,
                        color = colors.onSurface, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                    PlayActions(tracks.isNotEmpty()) { model.playCollection(tracks, shuffle = it) }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(26.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) { text() }
                    Cover(art, Modifier.size(192.dp), shape, track, true)
                }
            } else {
                val picture = Modifier.align(Alignment.CenterHorizontally).size(145.dp)
                Cover(art, picture, shape, track, true)
                text()
            }
        }
    }
}

@Composable
private fun ArtistPhotoMenu(artist: ArtistGroup, state: PlayerState, model: PlayerModel) {
    var open by remember { mutableStateOf(false) }
    val filter = remember { FileNameExtensionFilter(tr("Изображения"), "png", "jpg", "jpeg", "webp") }
    Box {
        FilledTonalIconButton(onClick = { open = true }) { PixelIcon(Glyph.Edit, tr("Фото исполнителя")) }
        PlayerMenu(open, { open = false }) {
            PlayerMenuItem(text = { Text(tr("Выбрать фото…")) }, onClick = {
                open = false
                choosePath(tr("Фото исполнителя"), filter = filter)?.let { path -> model.setArtistArtwork(artist.key, path) }
            })
            if (artist.key in state.customArtistArtworkKeys) {
                PlayerMenuItem(text = { Text(tr("Убрать своё фото")) }, onClick = {
                    open = false
                    model.setArtistArtwork(artist.key, null)
                })
            }
        }
    }
}

@Composable
internal fun SearchPage(
    state: PlayerState, model: PlayerModel, focus: FocusRequester, edit: (Track) -> Unit, onOpen: (LibraryDestination) -> Unit,
    autofocus: Boolean = true,
) {
    val density = LocalDensity.current
    CompositionLocalProvider(LocalDensity provides Density(density.density * state.searchScale, density.fontScale)) {
        SearchContents(state, model, focus, edit, onOpen, autofocus)
    }
}

@Composable
private fun SearchContents(
    state: PlayerState, model: PlayerModel, focus: FocusRequester, edit: (Track) -> Unit, onOpen: (LibraryDestination) -> Unit,
    autofocus: Boolean,
) {
    var query by rememberSaveable { mutableStateOf("") }
    var tabName by rememberSaveable { mutableStateOf(SearchResultTab.All.name) }
    val soulseekUser = state.soulseekUsername.takeIf { state.soulseekSearch }
    val transfer by model.soulseekDownload.collectAsState()
    val jioDownload by model.jioSaavnDownload.collectAsState()
    val proxy = state.onlineServiceProxyRevision.takeIf { state.useOnlineServiceProxy }
    val tabs = SearchResultTab.entries.filter {
        when (it) {
            SearchResultTab.Soulseek -> soulseekUser != null
            SearchResultTab.JioSaavn -> state.jioSaavnSearch
            else -> true
        }
    }
    val selected = SearchResultTab.valueOf(tabName)
        .takeIf { it in tabs } ?: SearchResultTab.All
    // A new query owns its scroll anchor, including when its results arrive later.
    val scroll = remember(query, selected) { LazyListState() }
    val updateQuery: (String) -> Unit = { query = it }
    LaunchedEffect(focus, autofocus) { if (autofocus) focus.requestFocus() }
    val catalog = model.libraryGroups
    // This state belongs to this query and catalog revision. Outdated work cannot publish into it.
    val resultState = remember(query, catalog, state.tracks, state.serverTracks) {
        mutableStateOf<LibrarySearchResults?>(null)
    }
    LaunchedEffect(resultState) {
        if (query.isBlank()) return@LaunchedEffect
        resultState.value = withContext(Dispatchers.Default) {
            searchLibrary(query, state.tracks + state.serverTracks, catalog) { ensureActive() }
        }
    }
    val results = resultState.value
    val remotePaths = remember(state.serverTracks) { state.serverTracks.mapTo(hashSetOf(), Track::path) }
    val tracks = results?.tracks?.takeIf { selected == SearchResultTab.All || selected == SearchResultTab.Tracks }.orEmpty()
    val albums = results?.albums?.takeIf { selected == SearchResultTab.All || selected == SearchResultTab.Albums }.orEmpty()
    val artists = results?.artists?.takeIf { selected == SearchResultTab.All || selected == SearchResultTab.Artists }.orEmpty()
    val linked = org.toneshelf.connect.linkActive(model.links)
    val songQuery = query.trim().take(512).takeIf { !linked && it.length >= 3 }
    val sharedSearch = selected == SearchResultTab.All || selected == SearchResultTab.Tracks
    val soulseekQuery = songQuery.takeIf { soulseekUser != null && (sharedSearch || selected == SearchResultTab.Soulseek) }
    val jioQuery = songQuery.takeIf { state.jioSaavnSearch && (sharedSearch || selected == SearchResultTab.JioSaavn) }
    var jioRetry by remember(jioQuery) { mutableIntStateOf(0) }
    var jioMatches by remember(jioQuery, jioRetry, proxy) { mutableStateOf<List<JioSaavnMatch>?>(null) }
    var jioError by remember(jioQuery, jioRetry, proxy) { mutableStateOf(false) }
    LaunchedEffect(jioQuery, jioRetry, proxy) {
        if (jioQuery == null) return@LaunchedEffect
        delay(400)
        try {
            jioMatches = model.searchJioSaavn(jioQuery)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            jioError = true
        }
    }
    var retry by remember(soulseekQuery, soulseekUser) { mutableIntStateOf(0) }
    var soulseekMatches by remember(soulseekQuery, soulseekUser, retry, proxy) { mutableStateOf<List<SoulseekMatch>?>(null) }
    var soulseekError by remember(soulseekQuery, soulseekUser, retry, proxy) { mutableStateOf<String?>(null) }
    LaunchedEffect(soulseekQuery, soulseekUser, retry, proxy) {
        if (soulseekQuery == null || soulseekUser == null) return@LaunchedEffect
        delay(850)
        try {
            soulseekMatches = model.searchSoulseek(soulseekUser, soulseekQuery)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            soulseekError = e.message ?: tr("Не удалось связаться с Soulseek. Попробуй ещё раз.")
        }
    }
    val motion = LocalPixelMotion.current
    val localArrival = key(resultState, selected) { searchArrival(results, motion) }
    val jioArrival = key(jioQuery) { searchArrival(jioMatches, motion) }
    val soulseekArrival = key(soulseekQuery) { searchArrival(soulseekMatches, motion) }
    Column(Modifier.fillMaxSize().pointerInput(model) {
        awaitPointerEventScope {
            while (true) {
                val event = awaitPointerEvent(PointerEventPass.Initial)
                if (event.type != PointerEventType.Scroll || !event.keyboardModifiers.isCtrlPressed) continue
                val delta = event.changes.firstOrNull()?.scrollDelta?.y ?: continue
                if (delta == 0f) continue
                event.changes.forEach { it.consume() }
                model.setSearchScale(model.state.value.searchScale - kotlin.math.sign(delta) * .10f)
            }
        }
    }) {
        ScreenTitle(tr("Поиск"), Glyph.Search) {
            Pill(state.desktop.searchShortcut.label, false, Glyph.Search, compact = true, onClick = LocalQuickSearch.current)
        }
        MusicSearchField(query, updateQuery, tr("Название, исполнитель, альбом"), Modifier.fillMaxWidth().focusRequester(focus))
        if (query.isNotBlank()) {
            Box(Modifier.padding(vertical = 8.dp)) {
                ConnectedChoices(tabs.map { Choice(it.label) }, tabs.indexOf(selected)) {
                    val target = tabs[it]
                    if ((target != SearchResultTab.Soulseek && target != SearchResultTab.JioSaavn) || !model.links.blockService()) {
                        tabName = target.name
                    }
                }
            }
        }
        transfer?.let { active ->
            Surface(Modifier.fillMaxWidth().padding(bottom = 8.dp), shape = SoftCorner,
                color = MaterialTheme.colorScheme.surfaceContainerLow) {
                Row(Modifier.padding(start = 13.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                        Text(active.match.filename, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.titleSmall)
                        val received = active.received
                        if (received == null) {
                            Text(tr("Ожидание передачи Soulseek…"), style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator(Modifier.fillMaxWidth())
                        } else {
                            val progress = (received.toDouble() / active.match.size).toFloat().coerceIn(0f, 1f)
                            Text(tr("Скачивание · {0}%", (progress * 100).toInt()), style = MaterialTheme.typography.bodySmall)
                            LinearProgressIndicator({ progress }, Modifier.fillMaxWidth())
                        }
                    }
                    TextButton(onClick = model::cancelSoulseekDownload) { Text(tr("Отмена")) }
                }
            }
        }
        jioDownload?.let { active ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                Text(tr("Загрузка JioSaavn · {0}", active.match.track.title), Modifier.weight(1f), maxLines = 1,
                    overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = model::cancelJioSaavnDownload) { Text(tr("Отмена")) }
            }
        }
        val localPending = query.isNotBlank() && results == null && selected in
            listOf(SearchResultTab.All, SearchResultTab.Tracks, SearchResultTab.Albums, SearchResultTab.Artists)
        if (localPending) {
            Spacer(Modifier.weight(1f))
        } else if (tracks.isEmpty() && albums.isEmpty() && artists.isEmpty() && soulseekQuery == null && jioQuery == null) {
            val text = if (query.isBlank()) tr("Ищи в медиатеке") else tr("Совпадений нет")
            val detail = when {
                query.isBlank() -> tr("Введи название композиции, альбома или исполнителя.")
                linked && (selected == SearchResultTab.Soulseek || selected == SearchResultTab.JioSaavn) -> model.links.serviceNotice
                selected == SearchResultTab.Soulseek -> tr("Введи хотя бы 3 символа для поиска в Soulseek.")
                selected == SearchResultTab.JioSaavn -> tr("Введи хотя бы 3 символа для поиска в JioSaavn.")
                else -> tr("Попробуй другой запрос.")
            }
            Hint(text, detail, Glyph.Search, Modifier.fillMaxWidth().weight(1f))
        } else LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = scroll, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (albums.isNotEmpty()) item("album-heading") { SearchResultHeading(tr("Альбомы"), localArrival) }
            itemsIndexed(albums, key = { _, album -> album.key }) { _, album ->
                Box(localArrival) { AlbumRow(album, model) { onOpen(LibraryDestination.Album(album.key)) } }
            }
            if (artists.isNotEmpty()) item("artist-heading") { SearchResultHeading(tr("Исполнители"), localArrival) }
            itemsIndexed(artists, key = { _, artist -> "artist:" + artist.key }) { _, artist ->
                Box(localArrival) { ArtistRow(artist, state, model) { onOpen(LibraryDestination.Artist(artist.key)) } }
            }
            if (tracks.isNotEmpty()) item("track-heading") { SearchResultHeading(tr("Треки"), localArrival) }
            itemsIndexed(tracks, key = { _, track -> "track:" + track.path }) { index, track ->
                Box(localArrival) {
                    TrackRow(track, state, model, { model.play(track, tracks) }, edit,
                        leading = index + 1, remote = track.path in remotePaths)
                }
            }
            if (jioQuery != null) {
                val matches = jioMatches
                item("jiosaavn-heading") { SearchResultHeading("JioSaavn") }
                if (!matches.isNullOrEmpty() && state.jioSaavnDownloadFolder == null) item("jiosaavn-folder-hint") {
                    Text(tr("Выбери папку загрузок в настройках JioSaavn."), Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (matches.isNullOrEmpty()) item("jiosaavn-status") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!jioError && matches == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        Text(when {
                            jioError -> tr("Каталог JioSaavn недоступен.")
                            matches == null -> tr("Ищем в JioSaavn…")
                            else -> tr("В JioSaavn совпадений нет")
                        }, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                        if (jioError || matches != null) TextButton(onClick = { jioRetry++ }) { Text(tr("Повторить")) }
                    }
                }
                itemsIndexed(matches.orEmpty(), key = { _, match -> "jiosaavn:${match.id}" }) { _, match ->
                    val current = state.current?.path == match.track.path
                    Surface(jioArrival.fillMaxWidth().trackSurface(current, MaterialTheme.colorScheme.surfaceContainerLow),
                        color = Color.Transparent, contentColor = MaterialTheme.colorScheme.onSurface) {
                        Row(Modifier.heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            val playing = current && state.audio.playing
                            FilledTonalIconButton(
                                onClick = { model.playJioSaavn(match, matches.orEmpty()) },
                                modifier = Modifier.size(48.dp), shape = RoundedCornerShape(14.dp),
                            ) {
                                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                    val cover = if (state.jioSaavnSearchArtwork) rememberArtwork(model, match.track) else null
                                    if (cover != null) {
                                        Cover(cover, Modifier.fillMaxSize(), RoundedCornerShape(14.dp), match.track)
                                        Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.scrim.copy(alpha = .46f)))
                                    }
                                    PixelIcon(if (playing) Glyph.Pause else Glyph.Play,
                                        if (playing) tr("Пауза") else tr("Воспроизвести"),
                                        tint = if (cover != null) Color.White else LocalContentColor.current)
                                }
                            }
                            Column(Modifier.weight(1f)) {
                                Text(match.track.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(listOf(match.track.artist, match.track.album).filter(String::isNotBlank).joinToString(" · "),
                                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                                Text("JioSaavn", Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            if (match.id !in state.jioSaavnDownloaded) {
                                TextButton(enabled = jioDownload == null,
                                    onClick = { model.downloadJioSaavn(match) }) { Text(tr("Скачать")) }
                            }
                        }
                    }
                }
            }
            if (soulseekQuery != null) {
                val matches = soulseekMatches
                val error = soulseekError
                item("soulseek-heading") { SearchResultHeading("Soulseek") }
                if (!matches.isNullOrEmpty() && state.soulseekDownloadFolder == null) item("soulseek-folder-hint") {
                    Text(tr("Выбери папку загрузок в настройках Soulseek."), Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
                }
                if (matches.isNullOrEmpty()) item("soulseek-status") {
                    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (matches == null && error == null) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        val status = when {
                            matches != null -> tr("В Soulseek совпадений нет")
                            transfer != null -> tr("Поиск Soulseek продолжится после загрузки.")
                            else -> tr("Ищем в Soulseek…")
                        }
                        Text(error ?: status,
                            Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant,
                            style = MaterialTheme.typography.bodyMedium)
                        if (error != null || matches != null) TextButton(onClick = { retry++ }) { Text(tr("Повторить")) }
                    }
                }
                itemsIndexed(matches.orEmpty(), key = { _, match -> "soulseek:${match.user.length}:${match.user}:${match.path}" }) { _, match ->
                    Surface(soulseekArrival.fillMaxWidth(), shape = SoftCorner, color = MaterialTheme.colorScheme.surfaceContainerLow) {
                        Row(Modifier.heightIn(min = 66.dp).padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            Box(Modifier.size(48.dp).background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(14.dp)),
                                contentAlignment = Alignment.Center) {
                                PixelIcon(Glyph.Music, null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(match.filename, style = MaterialTheme.typography.titleMedium,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(match.user, style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.tertiaryContainer) {
                                Text("Soulseek", Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    style = MaterialTheme.typography.labelSmall)
                            }
                            TextButton(
                                enabled = transfer == null,
                                onClick = { model.downloadSoulseek(match) },
                            ) { Text(tr("Скачать")) }
                        }
                    }
                }
            }
        }
    }
}

private enum class SearchResultTab(private val sourceLabel: String) {
    All("Все"), Tracks("Треки"), Albums("Альбомы"), Artists("Исполнители"), Soulseek("Soulseek"), JioSaavn("JioSaavn");

    val label: String get() = tr(sourceLabel)
}

@Composable
internal fun searchArrival(results: Any?, motion: Boolean): Modifier {
    val progress = remember(results) { Animatable(0f) }
    LaunchedEffect(progress, motion) {
        if (results != null) {
            if (motion) progress.animateTo(1f, tween(190)) else progress.snapTo(1f)
        }
    }
    return if (!motion) Modifier else Modifier.graphicsLayer {
        alpha = progress.value
        translationY = 6.dp.toPx() * (1f - progress.value)
    }
}

@Composable
private fun SearchResultHeading(text: String, modifier: Modifier = Modifier) {
    Text(text, modifier.padding(start = 9.dp, top = 7.dp, bottom = 3.dp), style = MaterialTheme.typography.titleMedium)
}

@Composable
internal fun TrackList(
    tracks: List<Track>, state: PlayerState, model: PlayerModel, edit: (Track) -> Unit,
    modifier: Modifier = Modifier,
    remote: Boolean = false,
    scroll: LazyListState = rememberLazyListState(),
    remove: ((Track) -> Unit)? = null,
    keepOccurrences: Boolean = false,
    localPlaylist: Long? = null,
) {
    if (tracks.isEmpty()) {
        Hint(tr("Нет треков"), tr("Треки появятся здесь после добавления."))
        return
    }
    val remotePaths = remember(state.serverTracks) { state.serverTracks.mapTo(hashSetOf(), Track::path) }
    if (!remote) {
        PrefetchLibraryArtwork(tracks, scroll, { scroll.artworkViewport() }) { track, revision, quality ->
            if (track.path !in remotePaths) prefetchTrackArtwork(model, track, revision, quality, ArtworkSize.THUMBNAIL)
        }
    }
    LazyColumn(modifier.fillMaxWidth(), state = scroll, verticalArrangement = Arrangement.spacedBy(4.dp)) {
        itemsIndexed(tracks, key = { index, track -> track.path + "#" + index }) { index, track ->
            TrackRow(track, state, model, {
                if (localPlaylist != null) model.playPlaylistEntry(localPlaylist, tracks, index)
                else if (keepOccurrences) model.playOfflinePlaylist(tracks, index = index)
                else model.play(track, tracks)
            }, edit, leading = index + 1,
                remote = remote || track.path in remotePaths, remove = remove?.let { { it(track) } })
        }
    }
}

internal fun songMenuLabels() = linkedMapOf(
    "next" to tr("Играть сразу следующим"), "queue" to tr("После добавленных вручную"), "last" to tr("В конец очереди"),
    "liked" to tr("Избранное"), "pin" to tr("Закрепить на главной"), "send" to tr("Отправить на устройство"),
    "edit" to tr("Изменить теги"), "download" to tr("Загрузка трека"), "remove" to tr("Убрать из плейлиста"),
    "hide" to tr("Скрыть из медиатеки"), "playlist" to tr("Добавить в плейлист")
)

@Composable
internal fun SongMenuEditor(state: PlayerState, model: PlayerModel, dismiss: () -> Unit) {
    OrderEditor(tr("Меню трека"), songMenuLabels(), state.shelf.menu, currentLocale.language == "ru", dismiss) { order ->
        model.updateShelf { it.copy(menu = order) }
    }
}

@Composable
internal fun TrackRow(
    track: Track, state: PlayerState, model: PlayerModel, play: () -> Unit, edit: (Track) -> Unit,
    leading: Int? = null, remote: Boolean = false, remove: (() -> Unit)? = null,
    reordering: Boolean = false,
) {
    val favorite = track.path in state.favorites
    val current = state.current?.path == track.path
    var dialog by remember(track.path) { mutableStateOf("") }
    when (dialog) {
        "menu" -> SongMenuEditor(state, model) { dialog = "" }
        "send" -> org.toneshelf.connect.SendTrackDialog(model.links, track.audioFile()) { dialog = "" }
        "hide" -> AlertDialog(
            onDismissRequest = { dialog = "" },
            title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Скрыть из медиатеки")) },
            text = { Text(tr("Файл останется на диске. Вернуть трек можно в настройках медиатеки.")) },
            confirmButton = { Button({
                dialog = ""
                model.updateShelf { it.copy(hidden = it.hidden + (track.path to (track.displayTitle() + " · " + track.displayArtist()))) }
            }) { Text(tr("Скрыть")) } },
            dismissButton = { TextButton({ dialog = "" }) { Text(tr("Отмена")) } },
        )
    }
    MusicTrackRow(track.displayTitle(), track.displayArtist(), if (track.durationMs > 0) formatClock(track.durationMs) else "",
        leading, current, state.audio.playing, !reordering, play, togglesCurrent = false, allowActions = !reordering,
        artwork = { Cover(rememberArtwork(model, track), it, track = track) }, quick = {
            TrackDownloadBadge(track)
            if (favorite) PixelIcon(Glyph.Favorite, tr("В избранном"), Modifier.size(17.dp), MaterialTheme.colorScheme.primary)
        }) { close ->
        val serverTrack = remote || model.serverDownloadKey(track.path) != null
        val local = !serverTrack && track.path !in state.downloadedPaths
        val linked by model.links.state.collectAsState()
        val guest = linked.host != null
        val virtual = org.toneshelf.data.cue.cueRegion(track.path) != null
        val labels = songMenuLabels()
        for (command in state.shelf.menu.visible(labels.keys)) when (command) {
            "next" -> if (!guest) TrackAction(labels.getValue(command), Glyph.Next) { close(); model.queueNext(track) }
            "queue" -> if (!guest || local && !virtual && linked.allowed) TrackAction(
                if (guest) tr("В очередь комнаты") else labels.getValue(command), Glyph.Queue
            ) { close(); model.enqueue(track) }
            "last" -> if (!guest) TrackAction(labels.getValue(command), Glyph.Queue) { close(); model.enqueueLast(track) }
            "liked" -> TrackAction(if (favorite) tr("Убрать из избранного") else tr("В избранное"),
                if (favorite) Glyph.Favorite else Glyph.FavoriteBorder) { close(); model.toggleFavorite(track) }
            "pin" -> if (local) {
                val id = track.pinKey()
                TrackAction(pinLabel(state.shelf.pins.isPinned(id)), if (state.shelf.pins.isPinned(id)) Glyph.PinFilled else Glyph.Pin) { close(); model.pin("song", id) }
            }
            "send" -> if (local && !virtual) TrackAction(labels.getValue(command), Glyph.Share) { close(); dialog = "send" }
            "edit" -> if (!serverTrack && !virtual) TrackAction(labels.getValue(command), Glyph.Edit) { close(); edit(track) }
            "download" -> if (track.path in state.downloadedPaths) {
                TrackAction(tr("Удалить загрузку"), Glyph.Close) { close(); model.removeOfflineTrack(track) }
            } else if (serverTrack) {
                if (track.path in state.queuedStandaloneDownloadPaths) {
                    TrackAction(tr("Отменить загрузку"), Glyph.Close) {
                        close()
                        model.serverDownloadKey(track.path)?.let(model::cancelStandaloneDownload)
                    }
                } else {
                    val label = if (track.path in state.queuedDownloadPaths) tr("Скачать отдельно") else tr("Скачать трек")
                    TrackAction(label, Glyph.Download) { close(); model.download(track) }
                }
            }
            "remove" -> remove?.let { action -> TrackAction(labels.getValue(command), Glyph.Close) { close(); action() } }
            "hide" -> if (local) TrackAction(labels.getValue(command), Glyph.Close) { close(); dialog = "hide" }
            "playlist" -> state.playlists.forEach { list ->
                TrackAction(tr("В плейлист «{0}»", list.name), Glyph.PlaylistAdd) {
                    close()
                    model.addToPlaylist(list.id, track)
                }
            }
        }
        HorizontalDivider()
        TrackAction(tr("Настроить меню"), Glyph.Settings) { close(); dialog = "menu" }
    }
}

@Composable
private fun GroupRow(
    title: String, subtitle: String?, art: CoverData?, icon: Glyph,
    artShape: Shape = RoundedCornerShape(14.dp),
    artistPicture: Boolean = false,
    open: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(63.dp).clip(RoundedCornerShape(18.dp)).background(colors.surfaceContainerLow)
            .interactiveCard(RoundedCornerShape(18.dp), title, open).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (artistPicture) ArtistPicture(art, Modifier.size(44.dp), artShape)
        else if (art != null) Cover(art, Modifier.size(44.dp), artShape)
        else Box(Modifier.size(44.dp).clip(artShape).background(colors.secondaryContainer), contentAlignment = Alignment.Center) {
            PixelIcon(icon, null, tint = colors.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
        }
        PixelIcon(Glyph.Forward, null, Modifier.size(18.dp), colors.onSurfaceVariant)
    }
}
