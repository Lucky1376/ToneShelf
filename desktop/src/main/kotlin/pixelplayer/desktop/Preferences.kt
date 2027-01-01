package pixelplayer.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import kotlinx.serialization.json.encodeToStream
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import pixelplayer.desktop.i18n.AppLanguage
import pixelplayer.desktop.online.LyricsProvider
import pixelplayer.desktop.online.AiSettings
import pixelplayer.desktop.online.PlaybackCache
import pixelplayer.desktop.online.DEFAULT_LIBRARY_REFRESH_SECONDS

@Serializable
internal data class Preferences(
    val theme: Boolean? = null,
    val volume: Float = 0.8f,
    val shuffle: Boolean = false,
    val repeat: RepeatMode = RepeatMode.OFF,
    val track: String? = null,
    val queue: List<String> = emptyList(),
    val positionMs: Long = 0,
    val crossfadeMs: Long = 0,
    val lyricsOnline: Boolean = false,
    val equalizer: Boolean = false,
    val bands: List<Int> = List(10) { 0 },
    val bassEnabled: Boolean = false,
    val bass: Int = 0,
    val spaceEnabled: Boolean = false,
    val space: Int = 0,
    val loudnessEnabled: Boolean = false,
    val loudness: Int = 0,
    val artistArtworkOnline: Boolean = false,
    val appearance: AppearanceSettings = AppearanceSettings(),
    val playback: PlaybackSettings = PlaybackSettings(),
    val lyricsOffsets: Map<String, Long> = emptyMap(),
    val libraryBrowsing: LibraryBrowsingSettings = LibraryBrowsingSettings(),
    val outputDeviceId: String? = null,
    val exclusiveAudioOutput: Boolean = false,
    val language: AppLanguage = AppLanguage.SYSTEM,
    val artistHeroViews: Map<String, ArtistHeroView> = emptyMap(),
    val notifyUpdatesAtStartup: Boolean = true,
    val lyricsProviders: Set<LyricsProvider> = setOf(LyricsProvider.LRCLIB),
    val openAiUrl: String = "",
    val openAiModel: String = "",
    val aiSettings: AiSettings? = null,
    val dailyMixDay: String? = null,
    val dailyMixPaths: List<String> = emptyList(),
    val artistPhotoSource: ArtistPhotoSource = ArtistPhotoSource.DEEZER,
    val soulseekUsername: String? = null,
    val soulseekSearch: Boolean = false,
    val soulseekDownloadFolder: String? = null,
    val jioSaavnSearch: Boolean = false,
    val jioSaavnSearchArtwork: Boolean = false,
    val searchScale: Float = 1.15f,
    val jioSaavnDownloadFolder: String? = null,
    val vkDownloadFolder: String? = null,
    val yandexRefreshSeconds: Int = DEFAULT_LIBRARY_REFRESH_SECONDS,
    val vkRefreshSeconds: Int = DEFAULT_LIBRARY_REFRESH_SECONDS,
    val onlineServiceProxy: String? = null,
    val onlineServiceProxyUsername: String = "",
    val useOnlineServiceProxy: Boolean = false,
    val dailyMixFromAi: Boolean = false,
    val navidromeRemembered: Boolean = false,
    val playbackCacheEnabled: Boolean = false,
    val playbackCacheLimit: Long = PlaybackCache.DEFAULT_LIMIT,
    val downloadQuality: DownloadQuality = DownloadQuality.ORIGINAL,
    val styles: List<PlayerStyle> = emptyList(),
    val desktop: DesktopSettings = DesktopSettings(),
    val moments: List<SongMoment> = emptyList(),
    val smartRules: List<pixelplayer.desktop.library.SmartRule> = emptyList(),
    val separateSound: Boolean = false,
    val shelf: org.toneshelf.library.ShelfOptions = org.toneshelf.library.ShelfOptions(),
    val activePlaylist: Long? = null,
    val bookmarks: Map<String, Long> = emptyMap(),
    val manualQueue: Set<Int> = emptySet(),
    val automaticQueue: Set<Int> = emptySet(),
    val currentSource: QueueSource = QueueSource.COLLECTION,
    val lastQueue: Set<Int> = emptySet(),
    val deviceSounds: Map<String, pixelplayer.desktop.audio.DeviceSound> = emptyMap(),
)

@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
internal class PreferencesStore(private val path: Path) {
    private val json = Json { ignoreUnknownKeys = true }
    @Synchronized fun read(): Preferences {
        if (Files.isRegularFile(path)) runCatching {
            Files.newInputStream(path).buffered().use { json.decodeFromStream<Preferences>(it) }
        }.getOrNull()?.let { return it }
        return Preferences(appearance = AppearanceSettings.Default)
    }

    fun decode(encoded: String): Preferences = json.decodeFromString(encoded)
    fun encode(value: Preferences): String = json.encodeToString(value)

    @Synchronized fun write(prefs: Preferences) {
        Files.createDirectories(path.parent)
        val temp = Files.createTempFile(path.parent, "preferences-", ".tmp")
        try {
            Files.newOutputStream(temp).buffered().use { json.encodeToStream(prefs, it) }
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}
