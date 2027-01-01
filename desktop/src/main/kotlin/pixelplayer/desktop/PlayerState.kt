package pixelplayer.desktop

import pixelplayer.desktop.audio.AudioEffectsSettings
import pixelplayer.desktop.audio.AudioState
import pixelplayer.desktop.library.DailyMixCatalog
import pixelplayer.desktop.library.LyricLine
import pixelplayer.desktop.library.Playlist
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.TrackStats
import pixelplayer.desktop.library.ListeningDay
import pixelplayer.desktop.online.MusicBrainzMatch
import pixelplayer.desktop.online.ServerKind
import pixelplayer.desktop.online.LyricsProvider
import pixelplayer.desktop.online.AiSettings
import pixelplayer.desktop.online.OfflineFile
import pixelplayer.desktop.online.OfflinePlaylist
import pixelplayer.desktop.online.OfflineTransfer
import pixelplayer.desktop.online.StandaloneDownload
import pixelplayer.desktop.online.DEFAULT_LIBRARY_REFRESH_SECONDS
import pixelplayer.desktop.i18n.AppLanguage

data class PlayerState(
    val tracks: List<Track> = emptyList(),
    val folders: List<String> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val favoriteTracks: List<Track> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val selectedPlaylist: Long? = null,
    val playlistTracks: List<Track> = emptyList(),
    val stats: List<TrackStats> = emptyList(),
    val queue: List<QueueEntry<Track>> = emptyList(),
    val current: Track? = null,
    val audio: AudioState = AudioState(),
    val volume: Float = 0.8f,
    val separateSound: Boolean = false,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val lyrics: List<LyricLine> = emptyList(),
    val lyricsText: String = "",
    val dark: Boolean? = null,
    val busy: Boolean = false,
    val error: String? = null,
    val crossfadeMs: Long = 0,
    val sleepAt: Long? = null,
    val lyricsOnline: Boolean = false,
    val speed: Float = 1f,
    val undoEffects: AudioEffectsSettings? = null,
    val activePlaylist: Long? = null,
    val effects: AudioEffectsSettings = AudioEffectsSettings(),
    val serverTracks: List<Track> = emptyList(),
    val serverPlaylists: List<ServerPlaylist> = emptyList(),
    val serverLabel: String? = null,
    val serverKind: ServerKind? = null,
    val serverBusy: Boolean = false,
    val serverSyncError: String? = null,
    val serverNeedsLogin: Boolean = false,
    val offlineFiles: List<OfflineFile> = emptyList(),
    internal val standaloneDownloads: List<StandaloneDownload> = emptyList(),
    val offlinePlaylists: List<OfflinePlaylist> = emptyList(),
    val offlineTransfers: List<OfflineTransfer> = emptyList(),
    val downloadsByPlaylist: Map<String, Set<String>> = emptyMap(),
    val offlineFolder: String? = null,
    val offlineAutoDownloadFavorites: Boolean = false,
    val downloadedPaths: Set<String> = emptySet(),
    val downloadedServerKeys: Set<String> = emptySet(),
    val queuedDownloadPaths: Set<String> = emptySet(),
    val queuedStandaloneDownloadPaths: Set<String> = emptySet(),
    val offlineCatalogDownload: pixelplayer.desktop.online.OfflineCatalogDownload? = null,
    val autoDownloadPlaylists: Set<String> = emptySet(),
    val navidromeRemembered: Boolean = false,
    val notice: String? = null,
    val metadataMatches: List<MusicBrainzMatch>? = null,
    val artistArtworkOnline: Boolean = false,
    val artistPhotoSource: ArtistPhotoSource = ArtistPhotoSource.DEEZER,
    val artworkRevision: Long = 0,
    val appearance: AppearanceSettings = AppearanceSettings.Default,
    val desktop: DesktopSettings = DesktopSettings(),
    val moments: List<SongMoment> = emptyList(),
    val smartRules: List<pixelplayer.desktop.library.SmartRule> = emptyList(),
    val section: pixelplayer.desktop.audio.RepeatSection? = null,
    val presenting: Boolean = false,
    val lyricWindow: Boolean = false,
    val searchShortcutUnavailable: Boolean = false,
    val styles: List<PlayerStyle> = emptyList(),
    val shelf: org.toneshelf.library.ShelfOptions = org.toneshelf.library.ShelfOptions(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val downloadQuality: DownloadQuality = DownloadQuality.ORIGINAL,
    val lyricsOffsetMs: Long = 0,
    val fileInfo: SongFileInfo? = null,
    val recentTracks: List<Track> = emptyList(),
    val listeningDays: List<ListeningDay> = emptyList(),
    val statsPeriodDays: Int = 30,
    val customArtistArtworkKeys: Set<String> = emptySet(),
    val libraryBrowsing: LibraryBrowsingSettings = LibraryBrowsingSettings(),
    val language: AppLanguage = AppLanguage.SYSTEM,
    val artistHeroViews: Map<String, ArtistHeroView> = emptyMap(),
    val notifyUpdatesAtStartup: Boolean = true,
    val lyricsProviders: Set<LyricsProvider> = setOf(LyricsProvider.LRCLIB),
    val lyricsWriting: Boolean = false,
    val lyricsWriteProgress: Pair<Int, Int>? = null,
    val dailyMix: List<Track> = emptyList(),
    val aiSettings: AiSettings = AiSettings(),
    val aiCredentialRevision: Int = 0,
    val soulseekUsername: String? = null,
    val soulseekSearch: Boolean = false,
    val soulseekDownloadFolder: String? = null,
    val jioSaavnSearch: Boolean = false,
    val jioSaavnSearchArtwork: Boolean = false,
    val searchScale: Float = 1.15f,
    val jioSaavnDownloaded: Set<String> = emptySet(),
    val jioSaavnDownloadFolder: String? = null,
    val vkDownloadFolder: String? = null,
    val yandexRefreshSeconds: Int = DEFAULT_LIBRARY_REFRESH_SECONDS,
    val vkRefreshSeconds: Int = DEFAULT_LIBRARY_REFRESH_SECONDS,
    val vkDownloaded: Set<String> = emptySet(),
    val onlineServiceProxy: String? = null,
    val onlineServiceProxyUsername: String = "",
    val onlineServiceProxyRevision: Int = 0,
    val useOnlineServiceProxy: Boolean = false,
    val dailyMixFromAi: Boolean = false,
) {
    internal val aiCatalog get() = (tracks + serverTracks).distinctBy(Track::path)
    internal val navidromeTracks get() = serverTracks.takeIf { serverKind == ServerKind.SUBSONIC }.orEmpty()
    internal val dailyMixCatalog get() = DailyMixCatalog(tracks, navidromeTracks)
}

data class ServerPlaylist(
    val id: String, val name: String, val tracks: List<Track>, val offlineId: String, val downloadKeys: List<String>,
    val unresolvedCount: Int = 0,
)

data class SongFileInfo(
    val codec: String,
    val sampleRateHz: Int,
    val bitDepth: Int,
    val channels: Int,
    val bitrateKbps: Int,
    val sizeBytes: Long,
    val chapters: List<org.toneshelf.data.chapters.SongChapter> = emptyList(),
)

internal fun PlayerState.chaptersAt(position: Long): org.toneshelf.data.chapters.SongChapters? {
    val path = current?.path ?: return null
    val entries = fileInfo?.chapters?.takeIf { it.isNotEmpty() } ?: return null
    return org.toneshelf.data.chapters.SongChapters(path, entries, org.toneshelf.data.chapters.chapterIndexAt(entries, position), shelf.chapters)
}
