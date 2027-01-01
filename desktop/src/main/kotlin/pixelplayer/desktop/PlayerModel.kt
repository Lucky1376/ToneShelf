package pixelplayer.desktop

import org.toneshelf.library.mergePins
import org.toneshelf.library.inCustomOrder
import pixelplayer.desktop.i18n.tr

import pixelplayer.desktop.i18n.AppLanguage
import pixelplayer.desktop.i18n.useAppLanguage

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pixelplayer.desktop.audio.AudioEffectsSettings
import pixelplayer.desktop.audio.AudioEngine
import pixelplayer.desktop.audio.AudioEvent
import pixelplayer.desktop.audio.AudioOutputProvider
import pixelplayer.desktop.audio.AudioState
import pixelplayer.desktop.audio.FfmpegDecoder
import pixelplayer.desktop.audio.SystemAudioOutputs
import pixelplayer.desktop.audio.SoundMeter
import pixelplayer.desktop.audio.TrackPeaks
import pixelplayer.desktop.audio.isNetworkAudio
import pixelplayer.desktop.library.MusicLibrary
import pixelplayer.desktop.library.ListeningJournal
import pixelplayer.desktop.library.LyricsLocation
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.TrackStats
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.library.TrackEdits
import pixelplayer.desktop.library.parseLyrics
import pixelplayer.desktop.library.DailyMixCatalog
import pixelplayer.desktop.library.dailyMix
import pixelplayer.desktop.library.LibraryGroups
import pixelplayer.desktop.library.artistCredits
import pixelplayer.desktop.library.groupLibrary
import pixelplayer.desktop.library.probeFileInfo
import pixelplayer.desktop.library.MAX_ARTWORK_BYTES
import pixelplayer.desktop.ui.validatedArtwork
import pixelplayer.desktop.ui.DesktopLinkDeck
import pixelplayer.desktop.ui.audioFile
import pixelplayer.desktop.ui.asTrack
import pixelplayer.desktop.ui.shareLines
import pixelplayer.desktop.ui.saveSharedFile
import pixelplayer.desktop.ui.shareDetails
import pixelplayer.desktop.ui.presentLink
import pixelplayer.desktop.ui.liveId
import pixelplayer.desktop.library.byListeningDay
import pixelplayer.desktop.library.Listen
import pixelplayer.desktop.library.ListeningDay
import org.toneshelf.connect.*
import pixelplayer.desktop.online.MusicServer
import pixelplayer.desktop.online.MusicServerAuthenticationExpired
import pixelplayer.desktop.online.PlaybackCache
import pixelplayer.desktop.online.DownloadRequest
import pixelplayer.desktop.online.MusicServerUnavailable
import pixelplayer.desktop.online.OfflineCatalogDownload
import pixelplayer.desktop.online.OfflineDownloads
import pixelplayer.desktop.online.OfflineDownloadsStore
import pixelplayer.desktop.online.OfflineFile
import pixelplayer.desktop.online.OfflinePlaylist
import pixelplayer.desktop.online.OfflineTransfer
import pixelplayer.desktop.online.OfflineTrackMetadata
import pixelplayer.desktop.online.SavedServerPlaylist
import pixelplayer.desktop.online.MusicBrainz
import pixelplayer.desktop.online.MusicBrainzMatch
import pixelplayer.desktop.online.DeezerArtistArt
import pixelplayer.desktop.online.ArtistImage
import pixelplayer.desktop.online.WikimediaArtistArt
import pixelplayer.desktop.online.normalizedArtistName
import pixelplayer.desktop.online.OnlineLyrics
import pixelplayer.desktop.online.LyricsSearchResult
import pixelplayer.desktop.online.LyricsProvider
import pixelplayer.desktop.online.AiPlaylist
import pixelplayer.desktop.online.AiConnection
import pixelplayer.desktop.online.AiProvider
import pixelplayer.desktop.online.PlaylistPrompt
import pixelplayer.desktop.online.AiSettings
import pixelplayer.desktop.online.OpenAiPlaylists
import pixelplayer.desktop.online.openAiBase
import pixelplayer.desktop.platform.LinuxSecret
import pixelplayer.desktop.platform.SecretStorageUnavailable
import pixelplayer.desktop.platform.credentialStore
import pixelplayer.desktop.online.RemoteTrack
import pixelplayer.desktop.online.RemotePlaylist
import pixelplayer.desktop.online.ServerCatalog
import pixelplayer.desktop.online.ServerCatalogStore
import pixelplayer.desktop.online.ServerKind
import pixelplayer.desktop.online.SoulseekClient
import pixelplayer.desktop.online.SoulseekLoginRejected
import pixelplayer.desktop.online.SoulseekDownloadFailed
import pixelplayer.desktop.online.SoulseekMatch
import pixelplayer.desktop.online.JioSaavn
import pixelplayer.desktop.online.JioSaavnMatch
import pixelplayer.desktop.online.existingJioSaavnDownloads
import pixelplayer.desktop.online.OnlineServiceProxy
import pixelplayer.desktop.online.isJioSaavnStream
import pixelplayer.desktop.online.VkArtist
import pixelplayer.desktop.online.vkArtistProfile
import pixelplayer.desktop.online.VkAudioClient
import pixelplayer.desktop.online.VkMusicAccount
import pixelplayer.desktop.online.VkWebLoginWindow
import pixelplayer.desktop.online.VkStreamProxy
import pixelplayer.desktop.online.VkTrack
import pixelplayer.desktop.online.YandexFailure
import pixelplayer.desktop.online.YandexMusic
import pixelplayer.desktop.online.YandexMusicException
import pixelplayer.desktop.online.YandexPlaybackBuffer
import pixelplayer.desktop.online.YandexWaveCursor
import pixelplayer.desktop.online.yandexTrackId
import pixelplayer.desktop.online.YandexTrack
import pixelplayer.desktop.online.isYandexTrack
import pixelplayer.desktop.online.MAX_LIBRARY_REFRESH_SECONDS
import pixelplayer.desktop.online.downloadId
import pixelplayer.desktop.online.existingVkDownloads
import pixelplayer.desktop.online.existingVkDownloadFiles
import pixelplayer.desktop.online.DownloadService
import pixelplayer.desktop.online.StandaloneDownload
import pixelplayer.desktop.online.StandaloneDownloadRecord
import pixelplayer.desktop.online.downloadAttributes
import pixelplayer.desktop.online.scanStandaloneDownloads
import pixelplayer.desktop.online.saveVkDownload
import pixelplayer.desktop.online.savedVkArtwork
import pixelplayer.desktop.online.vkSavedDownloadMatch
import pixelplayer.desktop.online.clearVkPlaybackCache
import pixelplayer.desktop.online.prepareVkPlaybackCache
import pixelplayer.desktop.online.isVkStream
import pixelplayer.desktop.online.vkImageUri
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.attribute.BasicFileAttributes
import kotlin.io.path.nameWithoutExtension
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.ConcurrentHashMap

internal const val SERVER_TRACK_PREFIX = "pixelplayer:server-track:"

class PlayerModel internal constructor(
    private val dataDir: Path,
    initialInput: Path?,
    outputProvider: AudioOutputProvider,
) : AutoCloseable {
    constructor(dataDir: Path, initialInput: Path? = null) : this(dataDir, initialInput, SystemAudioOutputs)

    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Swing)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val library by lazy { MusicLibrary(dataDir, engine::replaceAudioFile) }
    private val storage = PreferencesStore(dataDir.resolve("preferences.json"))
    private val playbackCache = PlaybackCache(dataDir.resolve("playback-cache"))
    internal val playbackCacheStatus = playbackCache.status
    private val legacyServerDownloads by lazy { Files.createDirectories(dataDir).toRealPath().resolve("downloads") }
    private val offlineStore = OfflineDownloadsStore(dataDir.resolve("offline-downloads.json"))
    private val offlineLock = Mutex()
    private val offlineFileLock = Mutex()
    @Volatile private var offline = OfflineDownloads()
    private var offlineStoreReadable = true
    @Volatile private var offlineFiles = emptyMap<String, OfflineFile>()
    private var offlineWorker: Job? = null
    private var clearingOfflineFolder = false
    private var cancelingCatalogDownload = false
    private var liveCatalogConnection: MusicServer? = null
    @Volatile private var activeTransfer: OfflineTransfer? = null
    private val navidromeSecret = credentialStore(dataDir.resolve("navidrome-connection.dat"))
    private val serverCatalogStore = ServerCatalogStore(dataDir.resolve("server-catalog.json"))
    private val soulseek = SoulseekClient()
    private val proxySecret = credentialStore(dataDir.resolve("online-proxy-password.dat"))
    @Volatile private var configuredProxy: OnlineServiceProxy? = null
    private val activeServiceProxy get() = configuredProxy.takeIf { ui.useOnlineServiceProxy }
    private val serviceProxy get() = activeServiceProxy?.also {
        if (proxySecret is LinuxSecret && it.credentials?.password?.isEmpty() == true) {
            throw SecretStorageUnavailable()
        }
    }
    private fun soulseekClient() = serviceProxy?.let { SoulseekClient(proxy = it) } ?: soulseek
    private val soulseekSecret = credentialStore(dataDir.resolve("soulseek-password.dat"))
    private val soulseekSession = Mutex()
    private val soulseekTransfer = MutableStateFlow<SoulseekTransfer?>(null)
    internal val soulseekDownload = soulseekTransfer.asStateFlow()
    private var soulseekDownloadJob: Job? = null
    internal val yandexMusic = YandexMusic(dataDir)
    private val yandexCovers = ConcurrentHashMap<String, String>()
    private val yandexCatalogTracks = mutableMapOf<String, YandexTrack>()
    private val mutableYandexRestoreError = MutableStateFlow<YandexFailure?>(null)
    internal val yandexMusicRestoreError = mutableYandexRestoreError.asStateFlow()
    private val mutableYandexWave = MutableStateFlow(YandexWaveState())
    internal val yandexWave = mutableYandexWave.asStateFlow()
    private var yandexWaveJob: Job? = null
    private var yandexWaveCursor: YandexWaveCursor? = null
    private val yandexBuffer = YandexPlaybackBuffer(yandexMusic)
    private var yandexBufferJob: Job? = null
    private var yandexBufferTargets = emptySet<String>()
    private val mutableYandexLikeBusy = MutableStateFlow(false)
    internal val yandexLikeBusy = mutableYandexLikeBusy.asStateFlow()
    private val jioSaavnService = lazy { JioSaavn() }
    private val jioSaavn by jioSaavnService
    private val jioSaavnTransfer = MutableStateFlow<JioSaavnTransfer?>(null)
    internal val jioSaavnDownload = jioSaavnTransfer.asStateFlow()
    private val lastJioSaavnFailure = MutableStateFlow<String?>(null)
    internal val failedJioSaavnDownload = lastJioSaavnFailure.asStateFlow()
    private var jioSaavnDownloadJob: Job? = null
    @Volatile private var jioSaavnSearchMatches = emptyMap<String, JioSaavnMatch>()
    @Volatile private var jioSaavnPlayingMatches = emptyMap<String, JioSaavnMatch>()
    @Volatile private var vkMusicAccount: VkMusicAccount? = null
    private var vkOwner: String? = null
    private var vkAudio: VkAudioClient? = null
    private var vkProxy: VkStreamProxy? = null
    @Volatile private var vkPlayingMatches = emptyMap<String, VkTrack>()
    private val vkLocalFiles = ConcurrentHashMap<String, Path>()
    private val vkPlayDir = dataDir.resolve("vk-play")
    private val vkArtworkDir = dataDir.resolve("vk-artwork")
    private val vkCacheLocks = Array(32) { Mutex() }
    private val vkTransfer = MutableStateFlow<VkDownloadTransfer?>(null)
    internal val vkDownload = vkTransfer.asStateFlow()
    private var vkDownloadJob: Job? = null
    private var standaloneScanJob: Job? = null
    private var standaloneFilenameTracks = emptyMap<String, Track>()
    @Volatile private var lastVkSource: String? = null
    private var vkPrefetchJob: Job? = null
    private var vkPrefetchTargets = emptyList<String>()
    private fun aiSecret(provider: AiProvider) = credentialStore(dataDir.resolve(
        if (provider == AiProvider.OPENAI) "openai-token.dat" else "compatible-ai-token.dat"
    ))
    private val engine = AudioEngine(FfmpegDecoder(
        allowSequentialSeek = ::isJioSaavnStream,
        serverDurationMs = { remote[it]?.durationMs },
    ) { source ->
        val downloaded = remote[source]?.downloadKey?.let(::downloadedTrack)
        when {
            downloaded != null -> downloaded.path
            isJioSaavnStream(source) -> serviceProxy?.let { jioSaavn.playbackUrl(source, it) } ?: source
            isVkStream(source) -> vkLocalOrDownload(source)
            isYandexTrack(source) -> yandexBuffer.file(source)?.toString() ?: yandexMusic.playbackUrl(source)
            else -> source
        }
    }, outputProvider)
    val audioOutputs = engine.audioOutputs
    internal fun useMeter(meter: SoundMeter) { engine.meter = meter }
    internal fun releaseMeter(meter: SoundMeter) {
        if (engine.meter === meter) engine.meter = null
    }
    private val mutableWaveform = MutableStateFlow<Pair<String, FloatArray>?>(null)
    internal val waveform = mutableWaveform.asStateFlow()
    private val queue = PlaybackQueue<String>()
    private var queueFill: kotlinx.coroutines.Job? = null
    private var savedQueue = SavedQueue()
    private val bookmarks = linkedMapOf<String, Long>()
    private var autoJob: kotlinx.coroutines.Job? = null
    private var autoDismissed = false
    private val resumePrompt = kotlinx.coroutines.flow.MutableStateFlow<Pair<Track, Long>?>(null)
    internal val resumeRequest = resumePrompt.asStateFlow()
    private var resumeAction: ((Long) -> Unit)? = null
    private val mutable = MutableStateFlow(PlayerState())
    val state = mutable.asStateFlow()
    private val seeks = MutableSharedFlow<Long>(extraBufferCapacity = 1, onBufferOverflow = BufferOverflow.DROP_OLDEST)
    internal val seekEvents = seeks.asSharedFlow()
    internal var libraryGroups = LibraryGroups(emptyList(), emptyList(), emptyMap())
        private set
    private val startupComplete = MutableStateFlow(false)
    val startupReady = startupComplete.asStateFlow()
    private val firstScreen = MutableStateFlow(false)
    internal val firstScreenReady = firstScreen.asStateFlow()
    private val ui get() = mutable.value
    private val known = mutableMapOf<String, Track>()
    private val external = mutableMapOf<String, Track>()
    private var server: MusicServer? = null
    private var retryServerAction: (suspend () -> Unit)? = null
    private var serverJob: Job? = null
    @Volatile private var remote = emptyMap<String, RemoteTrack>()
    private var remoteByKey = emptyMap<String, RemoteTrack>()
    private var statsDays = 30
    private var restoredPosition: Long? = null
    private val lyricsOffsets = mutableMapOf<String, Long>()
    private var fileInfoJob: kotlinx.coroutines.Job? = null
    private var listeningMs = 0L
    private var listeningStartedAt = 0L
    private var cachedJournal = java.lang.ref.SoftReference<ListeningJournal>(null)
    private var previousTick = System.nanoTime()
    private var previousPosition: Long? = null
    private var lastSave: Preferences? = null
    private var ready = false
    private var dailyMixDate: LocalDate? = null
    private var dailyMixLibrary: List<Track>? = null
    private var savedAiMixPaths = emptyList<String>()
    private var closed = false

    private fun savedVkPath(path: String) = " [VK " in path &&
        runCatching { vkSavedDownloadMatch(Path.of(path)) != null }.getOrDefault(false)

    private fun servicePath(path: String) = path.isNetworkAudio() || path.startsWith("pixelplayer:") ||
        offlineFiles.values.any { it.track.path == path }

    private fun refuse(track: Track, request: Boolean = false): Boolean {
        if (!links.active) return false
        if (org.toneshelf.data.cue.cueRegion(track.path) != null) {
            links.notice(tr("Дорожку CUE можно слушать отдельно. В комнате нужен отдельный аудиофайл."))
            return true
        }
        if (servicePath(track.path)) return links.blockService()
        if (request && links.state.value.host != null) {
            links.offer(track.audioFile())
            return true
        }
        return links.blockPersonal()
    }

    internal val links = LinkHub(object : LinkPlatform {
        override val root = dataDir.resolve("links").toFile()
        override val name = System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: "ToneShelf PC"
        override val ru get() = pixelplayer.desktop.i18n.currentLocale.language == "ru"
        override fun identity() = desktopIdentity(root)
        override fun snapshot(): Sample {
            val state = ui
            val track = state.current
            val service = track != null && servicePath(track.path)
            val local = track?.takeUnless { service || org.toneshelf.data.cue.cueRegion(it.path) != null }?.audioFile()?.let {
                if (it.duration > 0) it else it.copy(duration = duration(track))
            }
            return Sample(local, state.audio.positionMs, state.audio.playing,
                state.queue.asSequence().map { it.track }.filterNot { servicePath(it.path) }.take(50).map { it.title }.toList(),
                state.volume, service, if (service) emptyList() else state.lyrics.shareLines(state.lyricsOffsetMs))
        }
        override fun localTracks(): List<LocalAudio> {
            val state = ui
            return (state.tracks + state.standaloneDownloads.map { it.file.track })
                .distinctBy { it.path }.filterNot { servicePath(it.path) }.map { it.audioFile() }
        }
        override fun historyTracks(): List<LocalAudio> {
            val exclude = offlineFiles.values.mapTo(hashSetOf()) { it.track.path } + offline.standaloneFiles.keys
            val standalone = ui.standaloneDownloads.mapTo(hashSetOf()) { it.file.track.path }
            return ui.tracks.filterNot { it.path in exclude || it.path in standalone || savedVkPath(it.path) ||
                it.path.isNetworkAudio() || it.path.startsWith("pixelplayer:") }
                .map { it.audioFile() }
        }
        override fun command(name: String, value: Long) {
            when (name) {
                "play" -> if (!ui.audio.playing) togglePlayback()
                "pause" -> {
                    engine.pause()
                    mutable.update { it.copy(audio = it.audio.copy(playing = false)) }
                }
                "next","advanceAndPlay" -> nextTrack(false)
                "previous" -> previous()
                "seek" -> seek(value)
                "volume" -> setVolume(value / 100f)
            }
        }
        override fun startHere(track: LocalAudio, position: Long) {
            val song = ui.tracks.find { it.path == track.id } ?: track.asTrack()
            startQueue(song, listOf(song), false, startMs = position)
        }
        override fun feedback(message: String) = this@PlayerModel.notify(message)
        override fun deck() = DesktopLinkDeck(scope, outputProvider, audioOutputs)
        override suspend fun details(local: LocalAudio, media: Media) = withContext(disk) { library.shareDetails(local.asTrack(), media, ::localArtwork) }
        override fun homePins() = ui.shelf.pins
        override fun mergePins(entries: List<org.toneshelf.library.HomePin>) {
            updateShelf { it.copy(pins = it.pins.mergePins(entries)) }
        }
        override suspend fun history() = withContext(disk) {
            library.listeningHistory().map { LocalListen(it.track.path, it.atMs, it.listenedMs, it.counted, it.skipped) }
        }
        override fun updated() { scope.launch { refreshStats() } }
        override fun checkFolder(folder: String, size: Long) = java.io.File(folder).run {
            isDirectory && canWrite() && usableSpace >= size
        }
        override fun existingSize(folder: String, device: String, song: Media): Long? = runCatching {
            val root = Path.of(folder).toRealPath()
            val dir = root.resolve(safeName(device)).toRealPath()
            if (dir.parent != root) return null
            val file = Files.readAttributes(dir.resolve(song.filename), BasicFileAttributes::class.java, NOFOLLOW_LINKS)
            if (file.isRegularFile) file.size() else -1L
        }.getOrNull()
        override suspend fun save(folder: String, device: String, song: Media, write: suspend (java.io.OutputStream) -> Unit): LocalAudio {
            val track = saveSharedFile(folder, device, song, write)
            scope.launch { addFolder(track.file.parentFile.toPath()) }
            return track
        }
    })

    // Library, statistics and persistence keep the personal queue while the room owns the player.
    internal val playerState = combine(state, links.state) { local, link -> local.presentLink(link) }
        .stateIn(scope, SharingStarted.Eagerly, state.value)
    internal val displayState = playerState.distinctUntilChanged { previous, next ->
        previous.audio == next.audio.copy(positionMs = previous.audio.positionMs) &&
            previous == next.copy(audio = previous.audio)
    }

    init {
        scope.launch {
            links.state.map { it.active to it.queue.isNotEmpty() }.distinctUntilChanged().drop(1).collect { (active, _) ->
                if (active && ui.speed != 1f) {
                    if (restoredPosition == null) engine.setTempo(1f)
                    mutable.update { it.copy(speed = 1f) }
                }
                rebuildQueue()
            }
        }
        scope.launch {
            engine.sound.collect { sound ->
                if (links.outputVolume() != sound.volume) links.volume(sound.volume)
                mutable.update { it.copy(volume = sound.volume, effects = sound.effects) }
                applyPlaylistEffects()
            }
        }
        scope.launch {
            state.map { s ->
                val track = s.current
                if (track == null || !s.appearance.realWaveform) null
                else track.path to (s.audio.durationMs.takeIf { it > 0 } ?: track.durationMs)
            }.distinctUntilChanged().collectLatest { request ->
                mutableWaveform.value = null
                if (request == null || request.second <= 0) return@collectLatest
                val (source, duration) = request
                val live = TrackPeaks(source, duration)
                engine.peaks = live
                try {
                    delay(450)
                    // Never start a second network request just to display a waveform.
                    val file = when {
                        !source.isNetworkAudio() -> source
                        isVkStream(source) -> vkLocalFiles[source]?.toString()
                        isYandexTrack(source) -> yandexBuffer.file(source)?.toString()
                        else -> remote[source]?.downloadKey?.let(::downloadedTrack)?.path
                    }
                    val levels = if (file == null) null else try {
                        withContext(Dispatchers.IO) { TrackPeaks(source, duration).scanFile(file) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) { null }
                    if (levels != null) mutableWaveform.value = source to levels
                    else while (true) {
                        live.snapshot()?.let { mutableWaveform.value = source to it }
                        delay(240)
                    }
                } finally {
                    engine.peaks = null
                }
            }
        }
        scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { yandexMusic.restore() }
            } catch (e: YandexMusicException) {
                mutableYandexRestoreError.value = e.reason
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                mutableYandexRestoreError.value = YandexFailure.TOKEN
            }
        }
        scope.launch {
            // хвосты незавершённых закачек от прошлых запусков не нужны
            withContext(Dispatchers.IO) {
                runCatching {
                    clearVkPlaybackCache(vkPlayDir)
                }
            }
        }
        scope.launch {
            while (true) {
                withContext(Dispatchers.IO) { engine.refreshOutputs() }
                delay(2_000)
            }
        }
        scope.launch {
            engine.state.collect { audio ->
                if (audio.source != null && audio.source == ui.current?.path) {
                    mutable.update { it.copy(audio = audio) }
                    if (audio.source != lastVkSource) {
                        lastVkSource = audio.source
                        cleanupVkLocal()
                    }
                }
            }
        }
        scope.launch {
            engine.events.collect { event ->
                when (event) {
                    is AudioEvent.Ended -> if (ui.current?.path == event.source && !links.state.value.hasOverride && !links.hostNext()) nextTrack(true)
                    is AudioEvent.Failed -> if (ui.current?.path == event.source) {
                        error(if (isJioSaavnStream(event.source)) tr("Не удалось воспроизвести аудио JioSaavn.")
                            else if (isVkStream(event.source)) tr("Не удалось воспроизвести трек VK.")
                            else if (isYandexTrack(event.source)) when {
                                yandexMusic.profile.value == null -> YandexFailure.TOKEN.label()
                                yandexMusic.profile.value?.hasPlus == false -> YandexFailure.SUBSCRIPTION.label()
                                else -> event.message.takeIf { message ->
                                    YandexFailure.entries.any { it.label() == message }
                                } ?: YandexFailure.NO_STREAM.label()
                            }
                            else tr("Не удалось воспроизвести «{0}». {1}", ui.current?.title, event.message))
                        mutable.update { it.copy(audio = it.audio.copy(playing = false), section = null) }
                    }
                    is AudioEvent.Transitioned -> if (ui.current?.path == event.source) {
                        val next = queue.peek(ui.repeat, automatic = true)
                        if (next == event.nextSource) {
                            storeListening(completed = true)
                            queue.advance(ui.repeat, automatic = true)
                            startKnown(next, transitioned = true)
                        } else {
                            nextTrack(true)
                        }
                    }
                }
            }
        }
        scope.launch {
            try {
                try {
                    offline = withContext(disk) { offlineStore.read() }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: IOException) {
                    offlineStoreReadable = false
                    error(tr("Не удалось прочитать очередь загрузок."))
                } catch (_: IllegalArgumentException) {
                    offlineStoreReadable = false
                    error(tr("Не удалось прочитать очередь загрузок."))
                }
                val prefs = withContext(disk) { storage.read() }
                mutable.update { it.copy(shelf = prefs.shelf) }
                withContext(disk) { syncListeningSources(offline) }
                val downloads = scanStandaloneLibrary(standaloneFolders(
                    prefs.soulseekDownloadFolder, prefs.jioSaavnDownloadFolder, prefs.vkDownloadFolder,
                ))
                refreshOfflineLibrary(cleanOrphans = true)
                val associated = offline.singles + offline.playlists.flatMap { it.keys } + offline.queue.map { it.key } +
                    offline.catalogDownloads.values.flatten()
                val oldDownloads = offlineFiles.keys - associated
                if (offlineStoreReadable && oldDownloads.isNotEmpty()) editOffline { it.copy(singles = it.singles + oldDownloads) }
                mutable.update { it.copy(navidromeRemembered = prefs.navidromeRemembered) }
                applyPreferences(prefs)
                publishStandaloneDownloads(downloads)
                refreshVkDownloads()
                ready = true
                if (initialInput != null) {
                    if (withContext(disk) { Files.isDirectory(initialInput) }) {
                        withContext(disk) { library.scan(initialInput) }
                        refreshLibrary()
                    } else {
                        val track = withContext(disk) { library.readTrack(initialInput) }
                        external[track.path] = track
                        play(track, listOf(track))
                    }
                }
                // Compose and warm the first route while the journal and recommendations load.
                firstScreen.value = true
                if (prefs.navidromeRemembered) restoreNavidrome()
                refreshStats()
                refreshDailyMix()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(e.message ?: tr("Не удалось открыть медиатеку."))
            } finally {
                firstScreen.value = true
                startupComplete.value = true
            }
        }
        scope.launch {
            var ticks = 0
            while (true) {
                delay(500)
                sampleListening()
                if (ui.sleepAt?.let { it <= System.currentTimeMillis() } == true) {
                    engine.pause()
                    setSleep(null)
                }
                if (++ticks % 4 == 0 && ready) persistAsync()
            }
        }
        scope.launch {
            while (true) {
                delay(60_000)
                if (ready && dailyMixDate != LocalDate.now()) libraryAction(false) { refreshDailyMix() }
            }
        }
    }

    fun play(track: Track, context: List<Track> = emptyList(), shuffle: Boolean = ui.shuffle) {
        val playable = resolveListeningTrack(track) ?: return
        startQueue(playable, context.mapNotNull(::resolveListeningTrack), shuffle)
    }

    private fun startQueue(
        track: Track, context: List<Track>, shuffle: Boolean, occurrence: Int? = null, keepYandexWave: Boolean = false,
        startMs: Long = 0, section: pixelplayer.desktop.audio.RepeatSection? = null, playlist: Long? = null,
    ) {
        if (refuse(track, request = true)) return
        resumeAction = null
        resumePrompt.value = null
        if (!keepYandexWave) resetYandexWave()
        if (ui.current?.path == track.path && context.isEmpty()) {
            togglePlayback()
            return
        }
        if (startMs == 0L && section == null && !links.active && ui.shelf.resume != "off") {
            val position = org.toneshelf.library.resumablePosition(track.durationMs, bookmarks[track.path] ?: 0L)
            if (position != null) {
                if (ui.shelf.resume == "ask") {
                    resumeAction = { offset ->
                        bookmarks.remove(track.path)
                        startQueue(track, context, shuffle, occurrence, keepYandexWave, offset, null, playlist)
                    }
                    resumePrompt.value = track to position
                    return
                }
                return startQueue(track, context, shuffle, occurrence, keepYandexWave, position, null, playlist)
            }
        }
        autoDismissed = false
        (context + track).forEach { known[it.path] = it }
        storeListening(skipped = ui.audio.playing && ui.current?.path != track.path)
        queue.start(track.path, context.map(Track::path), shuffle, occurrence)
        mutable.update { it.copy(shuffle = shuffle, activePlaylist = playlist) }
        startKnown(track.path, startMs = startMs, section = section)
    }

    internal fun answerResume(resume: Boolean?) {
        val request = resumePrompt.value ?: return
        val action = resumeAction
        resumePrompt.value = null
        resumeAction = null
        if (resume != null) action?.invoke(if (resume) request.second else 0L)
    }

    internal fun playCollection(tracks: List<Track>, shuffle: Boolean = false) {
        val first = tracks.firstOrNull() ?: return
        play(if (shuffle) tracks.random() else first, tracks, shuffle)
    }

    internal fun playOfflinePlaylist(tracks: List<Track>, shuffle: Boolean = false, index: Int? = null) {
        if (tracks.isEmpty()) return
        val occurrence = index ?: if (shuffle) tracks.indices.random() else 0
        startQueue(tracks[occurrence], tracks, shuffle, occurrence)
    }

    fun togglePlayback() {
        if (links.takesPlayback) {
            links.togglePlayback()
            return
        }
        if (!ui.audio.playing && ui.current?.let { refuse(it) } == true) return
        val track = ui.current ?: run {
            if (queue.peek(ui.repeat) != null) nextTrack(false)
            else ui.tracks.firstOrNull()?.let { play(it, ui.tracks) }
            return
        }
        when {
            ui.audio.playing -> engine.pause()
            restoredPosition != null -> {
                previousPosition = restoredPosition
                engine.play(track.path, restoredPosition ?: 0L, ui.section, ui.speed)
                restoredPosition = null
            }
            engine.state.value.source == track.path && engine.state.value.positionMs < duration(track) -> engine.resume()
            else -> {
                previousPosition = 0
                engine.play(track.path)
            }
        }
        rebuildQueue()
    }

    internal fun stopPlayback() {
        if (ui.current == null) return
        storeListening()
        previousPosition = null
        restoredPosition = 0
        engine.stop()
        mutable.update { it.copy(audio = AudioState(), section = null) }
        persistAsync()
    }

    fun next() = skipForward(preservePlayback = false)

    internal fun nextFromMediaSession() = skipForward(preservePlayback = true)

    private fun skipForward(preservePlayback: Boolean) {
        if (links.takesPlayback) return links.command("next")
        if (links.hostNext()) return
        val at = ui.audio.positionMs
        val chapter = ui.chaptersAt(at)?.nextStartMs(at)
        if (chapter != null) seek(chapter) else nextTrack(automatic = false, preservePlayback = preservePlayback)
    }

    private fun nextTrack(automatic: Boolean, preservePlayback: Boolean = false) {
        val candidate = queue.peek(ui.repeat, automatic)
        if (!automatic && candidate == null) return
        if (candidate?.let(known::get)?.let { refuse(it) } == true) {
            if (automatic) {
                storeListening(completed = true)
                engine.pause()
                mutable.update { it.copy(audio = it.audio.copy(playing = false)) }
            }
            return
        }
        storeListening(completed = automatic, skipped = !automatic && ui.audio.playing)
        val next = queue.advance(ui.repeat, automatic)
        if (next != null) {
            startKnown(next, preservePlayback = preservePlayback)
        } else if (automatic) {
            val at = duration(ui.current)
            restoredPosition = 0
            mutable.update { it.copy(audio = it.audio.copy(positionMs = at, playing = false)) }
            rebuildQueue()
        }
    }

    fun previous() {
        if (links.takesPlayback) return links.command("previous")
        val at = ui.audio.positionMs
        val chapter = ui.chaptersAt(at)?.previousStartMs(at) { it > 3_000 }
        if (chapter != null) return seek(chapter)
        if (at > 3_000) {
            seek(0)
            return
        }
        if (!previousTrack()) seek(0)
    }

    internal fun previousTrack(preservePlayback: Boolean = false): Boolean {
        if (links.takesPlayback) {
            links.command("previous")
            return true
        }
        if (queue.peekBack()?.let(known::get)?.let { refuse(it) } == true) return true
        val previous = queue.back() ?: return false
        storeListening(skipped = ui.audio.playing)
        startKnown(previous, preservePlayback = preservePlayback)
        return true
    }

    fun seek(ms: Long) {
        if (links.takesPlayback) return links.command("seek", ms)
        val track = ui.current ?: return
        val position = ms.coerceIn(0, duration(track).takeIf { it > 0 } ?: Long.MAX_VALUE)
        ui.section?.let { if (position !in it.startMs until it.endMs) clearSection() }
        sampleListening()
        links.markSeek(position)
        previousPosition = position
        if (restoredPosition != null || engine.state.value.source != track.path) {
            restoredPosition = position
            mutable.update { it.copy(audio = it.audio.copy(positionMs = position)) }
        } else {
            engine.seek(position)
        }
        seeks.tryEmit(position)
    }

    internal fun saveMoment(moment: SongMoment, before: SongMoment? = null) {
        if (!moment.valid()) return
        mutable.update { state ->
            state.copy(moments = listOf(moment) + state.moments.filterNot {
                it == before || (it.path == moment.path && it.atMs == moment.atMs)
            })
        }
        persistAsync()
    }

    internal fun deleteMoment(moment: SongMoment) {
        mutable.update { it.copy(moments = it.moments - moment) }
        persistAsync()
    }

    internal fun momentTrack(path: String): Track? {
        ui.current?.let { if (playlistEntry(it.path) == path) return it }
        if (!path.startsWith(SERVER_TRACK_PREFIX)) return known[path]
        return resolveListeningTrack(Track(path, ""))
    }

    internal suspend fun externalMomentTrack(path: String): Track? {
        if (path.startsWith("pixelplayer:") || "://" in path) return null
        return withContext(Dispatchers.IO) {
            runCatching { Path.of(path).takeIf { it.isAbsolute }?.let(library::readTrack) }.getOrNull()
        }
    }

    internal fun playMoment(track: Track, atMs: Long, section: pixelplayer.desktop.audio.RepeatSection? = null) {
        if (refuse(track)) return
        val total = if (track.path == ui.current?.path) duration(track) else track.durationMs
        if (total > 0 && (atMs >= total || (section?.endMs ?: 0L) > total)) {
            error(tr("Фрагмент выходит за пределы трека."))
            return
        }
        if (track.path != ui.current?.path) {
            startQueue(track, listOf(track), ui.shuffle, startMs = atMs, section = section)
            return
        }
        sampleListening()
        previousPosition = atMs
        restoredPosition = null
        mutable.update { it.copy(section = section, audio = it.audio.copy(positionMs = atMs)) }
        engine.play(track.path, atMs, section)
        rebuildQueue()
        seeks.tryEmit(atMs)
    }

    internal fun clearSection() {
        mutable.update { it.copy(section = null) }
        rebuildQueue()
    }

    fun setAudioOutput(id: String?) {
        engine.setOutputDevice(id)
        if (ready) persistAsync()
    }

    fun setExclusiveAudioOutput(exclusive: Boolean) {
        engine.setExclusiveOutput(exclusive)
        if (ready) persistAsync()
    }

    fun setVolume(value: Float) {
        if (!value.isFinite()) return
        val link = links.state.value
        if (link.takesPlayback && link.remote != null) {
            if (link.mirror) links.volume(value) else links.command("volume", (value * 100).toLong())
            return
        }
        val volume = value.coerceIn(0f, 1f)
        engine.setVolume(volume)
        mutable.update { it.copy(volume = volume) }
    }

    internal fun setSeparateSound(enabled: Boolean) {
        engine.configureProfiles(enabled)
        mutable.update { it.copy(separateSound = enabled, volume = engine.sound.value.volume, effects = engine.sound.value.effects) }
        persistAsync()
    }

    fun toggleShuffle() {
        val enabled = !ui.shuffle
        queue.setShuffle(enabled)
        mutable.update { it.copy(shuffle = enabled) }
        rebuildQueue()
    }

    fun cycleRepeat() {
        mutable.update { it.copy(repeat = RepeatMode.entries[(it.repeat.ordinal + 1) % RepeatMode.entries.size]) }
        rebuildQueue()
    }

    fun queueNext(track: Track) {
        if (refuse(track, request = true)) return
        if (ui.current == null) return play(track)
        known[track.path] = track
        queue.insertNext(track.path)
        rebuildQueue()
    }

    fun enqueue(track: Track) {
        if (refuse(track, request = true)) return
        if (ui.current == null) return play(track)
        known[track.path] = track
        queue.enqueue(track.path)
        rebuildQueue()
    }

    fun enqueueLast(track: Track) {
        if (refuse(track, request = true)) return
        if (ui.current == null) return play(track)
        known[track.path] = track
        queue.append(track.path)
        rebuildQueue()
    }

    fun clearSuggestions() {
        autoDismissed = true
        queue.clearAutomatic()
        rebuildQueue()
    }

    fun playFromQueue(id: Long) {
        if (ui.queue.firstOrNull { it.id == id }?.track?.let { refuse(it) } == true) return
        val path = queue.playOccurrence(id) ?: return
        storeListening(skipped = ui.audio.playing && ui.current?.path != path)
        startKnown(path)
    }

    fun removeFromQueue(id: Long) {
        queue.remove(id)
        rebuildQueue()
    }

    fun moveInQueue(id: Long, targetId: Long) {
        queue.move(id, targetId)
        rebuildQueue()
    }

    private fun startKnown(path: String, transitioned: Boolean = false, preservePlayback: Boolean = false,
                           startMs: Long = 0L, section: pixelplayer.desktop.audio.RepeatSection? = null) {
        val track = known[path] ?: return
        if (refuse(track)) {
            engine.pause()
            return
        }
        val startPlayback = !preservePlayback || ui.audio.playing
        val stopped = !startPlayback && ui.audio.source == null && ui.audio.positionMs == 0L
        restoredPosition = if (startPlayback) null else 0
        previousTick = System.nanoTime()
        previousPosition = if (transitioned) engine.state.value.positionMs else startMs
        val waitingForStream = startPlayback && path.isNetworkAudio()
        val audio = if (transitioned) engine.state.value else AudioState(
            source = path.takeUnless { stopped }, durationMs = track.durationMs, positionMs = startMs,
            playing = waitingForStream, buffering = waitingForStream,
        )
        val offset = lyricsOffsets[lyricsSource(track).path] ?: 0L
        mutable.update {
            it.copy(current = track, audio = audio, section = section, speed = 1f, lyrics = emptyList(), lyricsText = "", lyricsOffsetMs = offset, fileInfo = null)
        }
        applyPlaylistEffects()
        if (!transitioned) {
            if (startPlayback) engine.play(path, startMs, section) else engine.stop()
        }
        rebuildQueue()
        loadLyrics(track)
        loadFileInfo(track)
    }

    internal fun trackLocation(track: Track): String {
        val path = track.path
        org.toneshelf.data.cue.cueRegion(path)?.let { return it.image }
        remote[path]?.let { remoteTrack ->
            return downloadedTrack(remoteTrack.downloadKey)?.path ?: ui.serverLabel ?: tr("Музыкальный сервер")
        }
        return when {
            isJioSaavnStream(path) -> "JioSaavn"
            isVkStream(path) || path in vkPlayingMatches -> "VK Music"
            isYandexTrack(path) -> tr("Яндекс Музыка")
            path.isNetworkAudio() -> tr("Онлайн-поток")
            else -> path
        }
    }

    private fun loadFileInfo(track: Track) {
        fileInfoJob?.cancel()
        // VK-треки (прокси и локальные копии) не зондируем: метаданных в скачанном файле нет
        if (track.path in remote || isJioSaavnStream(track.path) || isVkStream(track.path) ||
            track.path in vkPlayingMatches || isYandexTrack(track.path)
        ) return
        fileInfoJob = scope.launch {
            val info = withContext(Dispatchers.IO) {
                val cue = org.toneshelf.data.cue.cueRegion(track.path)
                val details = runCatching { probeFileInfo(Path.of(cue?.image ?: track.path)) }.getOrNull()
                if (cue == null) details else details?.copy(chapters = emptyList())
            }
            if (ui.current?.path == track.path) mutable.update { it.copy(fileInfo = info) }
        }
    }

    fun setLyricsOffset(track: Track, offsetMs: Long) {
        val path = lyricsSource(track).path
        val value = offsetMs.coerceIn(-30_000L, 30_000L)
        if (value == 0L) lyricsOffsets.remove(path) else lyricsOffsets[path] = value
        if (ui.current?.path == track.path) mutable.update { it.copy(lyricsOffsetMs = value) }
    }

    private fun suggestNext() {
        autoJob?.cancel()
        if (!ui.shelf.autoplay || autoDismissed || queue.size > 2 || queue.hasAutomatic() ||
            ui.repeat != RepeatMode.OFF || ui.section != null || links.takesPlayback) return
        val seed = ui.current ?: return
        if (servicePath(seed.path) || seed.path.isNetworkAudio()) return
        val excluded = queue.excluded()
        val tracks = ui.tracks
        autoJob = scope.launch {
            val picks = withContext(Dispatchers.Default) {
                org.toneshelf.library.similarTracks(seed, tracks, excluded, Track::path, Track::artist, Track::genre, Track::album)
            }
            if (picks.isNotEmpty() && ui.current?.path == seed.path && ui.tracks === tracks && !links.takesPlayback) {
                queue.suggest(picks.map { it.path })
                autoJob = null
                rebuildQueue()
            }
        }
    }

    private fun rebuildQueue() {
        suggestNext()
        queueFill?.cancel()
        val entries = queue.entries
        savedQueue = entries.savedQueue(::localQueuePath)
        val rows = ArrayList<QueueEntry<Track>>(entries.size)
        fun append(index: Int) {
            val item = entries[index]
            known[item.track]?.let { rows.add(QueueEntry(item.id, it, item.source)) }
        }
        if (!ready && entries.size > 512) {
            repeat(16, ::append)
            mutable.update { it.copy(queue = rows.toList()) }
            queueFill = scope.launch {
                for (i in 16 until entries.size) {
                    if ((i - 16) % 512 == 0) kotlinx.coroutines.yield()
                    append(i)
                }
                mutable.update { it.copy(queue = rows) }
            }
        } else {
            repeat(entries.size, ::append)
            mutable.update { it.copy(queue = rows) }
        }
        val section = ui.section
        if (links.state.value.queue.isNotEmpty()) engine.setNext(null)
        else if (section != null) engine.setNext(ui.current?.path, section)
        else engine.setNext(queue.peek(ui.repeat, automatic = true)?.takeUnless { links.active && servicePath(it) })
        prefetchYandexTracks()
        prefetchVkTracks()
        if (queue.size <= 2 && ui.current?.path?.let(::isYandexTrack) == true) {
            yandexWaveCursor?.let { loadYandexWave(it) }
        }
    }

    private fun duration(track: Track?): Long = ui.audio.durationMs.takeIf { it > 0 } ?: track?.durationMs ?: 0

    fun addFolder(path: Path) = libraryAction {
        val result = withContext(disk) { library.scan(path) }
        refreshLibrary()
        notify(if (result.warnings.isEmpty()) tr("Треков в папке: {0}", result.trackCount)
            else tr("Треков в папке: {0} · замечаний: {1}", result.trackCount, result.warnings.size))
    }

    fun rescan() = libraryAction {
        val downloads = scanStandaloneLibrary(standaloneFolders())
        withContext(disk) { library.rescan() }
        refreshLibrary()
        publishStandaloneDownloads(downloads)
        mutable.update { it.copy(artworkRevision = it.artworkRevision + 1) }
    }

    fun removeFolder(path: Path) = libraryAction {
        withContext(disk) { library.removeFolder(path) }
        refreshLibrary()
    }

    fun openFile(path: Path) = libraryAction {
        val track = withContext(disk) { library.readTrack(path) }
        external[track.path] = track
        play(track, listOf(track))
    }

    fun toggleFavorite(track: Track) = libraryAction {
        if (isYandexTrack(track.path)) {
            toggleYandexFavorite(track)
            return@libraryAction
        }
        val identity = playlistEntry(track.path)
        val aliases = serverTrackAliases(identity) + track.path
        val added = withContext(disk) { library.toggleFavorite(identity, aliases) }
        refreshCollections()
        if (added && offline.autoDownloadFavorites && offline.folder != null && track.path in remote) download(track)
    }

    fun selectPlaylist(id: Long?) {
        mutable.update { it.copy(selectedPlaylist = id, playlistTracks = emptyList()) }
        libraryAction { refreshCollections() }
    }

    fun createPlaylist(name: String, paths: List<String> = emptyList()) = libraryAction {
        createNamedPlaylist(name, paths)
    }

    internal suspend fun saveAiPlaylist(name: String, tracks: List<Track>) =
        createNamedPlaylist(name, tracks.map(Track::path))

    private suspend fun createNamedPlaylist(name: String, paths: List<String>) {
        val entries = paths.map(::playlistEntry)
        val id = withContext(disk) { library.createPlaylist(name, entries) }
        mutable.update { it.copy(selectedPlaylist = id) }
        refreshCollections()
    }

    fun renamePlaylist(id: Long, name: String) = libraryAction {
        withContext(disk) { library.renamePlaylist(id, name) }
        refreshCollections()
    }

    fun deletePlaylist(id: Long) = libraryAction {
        withContext(disk) { library.deletePlaylist(id) }
        if (ui.selectedPlaylist == id) mutable.update { it.copy(selectedPlaylist = null) }
        refreshCollections()
    }

    fun addToPlaylist(id: Long, track: Track) = libraryAction {
        val entry = playlistEntry(track.path)
        withContext(disk) { library.addToPlaylist(id, entry) }
        refreshCollections()
    }

    fun removeFromPlaylist(id: Long, track: Track) = libraryAction {
        val entries = serverTrackAliases(playlistEntry(track.path)) + track.path
        withContext(disk) { library.removeFromPlaylist(id, entries) }
        refreshCollections()
    }

    private fun downloadedTrack(key: String): Track? = offlineFiles[key]?.track?.takeIf {
        MusicServer.managedDownloadKey(Path.of(it.path)) == key
    }

    internal fun playlistEntry(path: String): String {
        remote[path]?.let { return it.localKey }
        val key = path.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
        return if (offlineFiles[key]?.track?.path == path) "$SERVER_TRACK_PREFIX$key" else path
    }

    private fun serverTrackAliases(identity: String): Set<String> {
        if (!identity.startsWith(SERVER_TRACK_PREFIX)) return setOf(identity)
        val key = identity.removePrefix(SERVER_TRACK_PREFIX)
        return setOfNotNull(identity, offlineFiles[key]?.track?.path, remote.values.firstOrNull { it.downloadKey == key }?.streamUrl)
    }

    internal suspend fun tracksInPlaylist(id: Long): List<Track> {
        val saved = withContext(disk) { library.playlistTracks(id) }
        val connected = ui.serverTracks.associateBy { playlistEntry(it.path) }
        return saved.mapNotNull { track ->
            if (track.path in ui.shelf.hidden) return@mapNotNull null
            if (track.path.startsWith(SERVER_TRACK_PREFIX)) {
                connected[track.path] ?: downloadedTrack(track.path.removePrefix(SERVER_TRACK_PREFIX))
            } else known[track.path] ?: track
        }
    }

    internal fun playPlaylist(id: Long, shuffle: Boolean) = libraryAction {
        val tracks = tracksInPlaylist(id)
        val first = tracks.firstOrNull() ?: return@libraryAction
        startQueue(if (shuffle) tracks.random() else first, tracks, shuffle, playlist = id)
    }

    internal fun playPlaylistEntry(id: Long, tracks: List<Track>, index: Int) {
        val track = tracks.getOrNull(index) ?: return
        startQueue(track, tracks, ui.shuffle, occurrence = index, playlist = id)
    }

    fun importPlaylist(path: Path) = libraryAction {
        val result = withContext(disk) { library.importPlaylist(path) }
        mutable.update { it.copy(selectedPlaylist = result.id) }
        refreshLibrary()
        notify(tr("Импортировано: {0} · пропущено: {1}", result.imported, result.skipped))
    }

    fun exportPlaylist(id: Long, path: Path) = libraryAction {
        val skipped = withContext(disk) {
            library.exportPlaylist(id, path) { track ->
                if (track.path.startsWith(SERVER_TRACK_PREFIX)) downloadedTrack(track.path.removePrefix(SERVER_TRACK_PREFIX))
                else track
            }
        }
        notify(if (skipped == 0) tr("Плейлист сохранён") else tr("Плейлист сохранён · пропущено: {0}", skipped))
    }

    private fun localArtwork(track: Track) = library.artwork(track) { file ->
        vkSavedDownloadMatch(file)?.groupValues?.get(1)?.let { savedVkArtwork(vkArtworkDir, it) { null } }
    }

    suspend fun artwork(track: Track): ByteArray? {
        if (track.path.startsWith("pixelplayer:room:")) {
            val song = links.state.value.now.media?.takeIf { it.liveId == track.path } ?: return null
            return withContext(Dispatchers.IO) {
                val own = links.ownTrack(song)
                own?.let { runCatching { localArtwork(it.asTrack()) }.getOrNull() }
                    ?: song.cover.takeIf { it.isNotBlank() }?.let { runCatching { java.util.Base64.getDecoder().decode(it) }.getOrNull() }
            }
        }
        val serverKey = if (track.path.startsWith(SERVER_TRACK_PREFIX)) track.path.removePrefix(SERVER_TRACK_PREFIX) else null
        val remoteTrack = serverKey?.let(remoteByKey::get) ?: remote[track.path]
        val onlineArtwork = jioSaavnMatch(track.path)?.artwork
        return withContext(Dispatchers.IO) {
            try {
                when {
                    isJioSaavnStream(track.path) -> onlineArtwork?.let { jioSaavn.artwork(it, serviceProxy) }
                    isYandexTrack(track.path) -> yandexCovers[track.path]?.let(ArtworkFetch::read)
                    vkPlayingMatches[track.path]?.thumb != null -> vkPlayingMatches[track.path]?.thumb
                        ?.takeIf { vkImageUri(it) != null }?.let(ArtworkFetch::read)
                    remoteTrack != null -> downloadedTrack(remoteTrack.downloadKey)?.let(library::artwork)
                        ?: remoteTrack.artworkUrl?.let(ArtworkFetch::read)
                    serverKey != null -> downloadedTrack(serverKey)?.let(library::artwork)
                    else -> localArtwork(track)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    internal suspend fun artistArtwork(name: String): ArtistImage? {
        val state = ui
        if (!state.artistArtworkOnline || name.isBlank()) return null
        val photo = try {
            when (state.artistPhotoSource) {
                ArtistPhotoSource.DEEZER -> runInterruptible(Dispatchers.IO) {
                    DeezerArtistArt.lookup(name, dataDir.resolve("artist-art"), serviceProxy)?.let { ArtistImage(Files.readAllBytes(it)) }
                }
                ArtistPhotoSource.WIKIMEDIA -> {
                    val normalized = normalizedArtistName(name)
                    val candidates = libraryGroups.artists.firstOrNull { normalizedArtistName(it.name) == normalized }?.tracks.orEmpty()
                    val ids = withContext(disk) {
                        candidates.asSequence()
                            .filter { it.artistCredits().singleOrNull()?.let(::normalizedArtistName) == normalized }
                            .take(16)
                            .mapNotNull { library.musicBrainz(it.path)?.artistIds?.singleOrNull() }
                            .toSet()
                    }
                    if (ids.size > 1) null else runInterruptible(Dispatchers.IO) {
                        WikimediaArtistArt.lookup(name, ids.singleOrNull(), dataDir.resolve("artist-art-wikimedia"), serviceProxy)
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            null
        }
        return photo ?: if (state.artistPhotoSource == ArtistPhotoSource.WIKIMEDIA) {
            cachedDeezerArtistArtwork(name)?.let { ArtistImage(it) }
        } else null
    }

    internal suspend fun cachedDeezerArtistArtwork(name: String): ByteArray? = withContext(Dispatchers.IO) {
        try {
            DeezerArtistArt.cachedPhoto(name, dataDir.resolve("artist-art"))?.let(Files::readAllBytes)
        } catch (_: java.io.IOException) {
            null
        }
    }

    suspend fun manualArtistArtwork(key: String): ByteArray? = withContext(disk) { library.manualArtistArtwork(key) }

    fun setArtistArtwork(key: String, image: Path?) = libraryAction {
        val keys = withContext(disk) {
            val bytes = image?.let { path ->
                require(Files.size(path) in 1..MAX_ARTWORK_BYTES.toLong()) { tr("Выбери изображение размером до 10 МБ.") }
                validatedArtwork(Files.readAllBytes(path))
                    ?: throw IllegalArgumentException(tr("Не удалось открыть выбранное изображение."))
            }
            library.setArtistArtwork(key, bytes)
            library.artistArtworkKeys()
        }
        mutable.update { it.copy(customArtistArtworkKeys = keys, artworkRevision = it.artworkRevision + 1) }
    }

    fun saveLyrics(track: Track, text: String?) = libraryAction {
        val source = lyricsSource(track)
        withContext(disk) { library.saveLyrics(source, text) }
        if (track.path == ui.current?.path) loadLyrics(track)
    }

    private var lyricsRequest = 0L
    private var playbackLyricsJob: Job? = null
    private val playbackLyricsCache = object : LinkedHashMap<Pair<String, Set<LyricsProvider>>, String>(32, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Pair<String, Set<LyricsProvider>>, String>?): Boolean =
            size > 96
    }

    private fun loadLyrics(track: Track) = libraryAction(false) { readLyrics(track) }

    private suspend fun readLyrics(track: Track) {
        val source = lyricsSource(track)
        if (ui.current?.path != track.path) return
        val request = ++lyricsRequest
        playbackLyricsJob?.cancel()
        val text = withContext(disk) { library.lyrics(source) }.orEmpty()
        if (request != lyricsRequest || ui.current?.path != track.path) return
        val providers = activeLyricsProviders().takeIf { text.isBlank() && isYandexTrack(track.path) }.orEmpty()
        val cacheKey = track.path to providers
        val cached = playbackLyricsCache[cacheKey]
        showLyrics(track, cached ?: text, request)
        if (providers.isEmpty() || cached != null) return

        playbackLyricsJob = scope.launch {
            val found = OnlineLyrics.findForPlayback(track, providers) ?: return@launch
            if (request != lyricsRequest || activeLyricsProviders() != providers || ui.current?.path != track.path) return@launch
            playbackLyricsCache[cacheKey] = found
            showLyrics(track, found, request)
        }
    }

    private fun lyricsSource(track: Track): Track =
        remote[track.path]?.let { track.copy(path = it.localKey) } ?: track

    private suspend fun showLyrics(track: Track, text: String, request: Long = ++lyricsRequest) {
        if (request != lyricsRequest || ui.current?.path != track.path) return
        val lines = if (text.isEmpty()) emptyList() else withContext(Dispatchers.Default) { parseLyrics(text) }
        if (request == lyricsRequest && ui.current?.path == track.path) {
            mutable.update { it.copy(lyricsText = text, lyrics = lines) }
        }
    }

    private suspend fun <T> writeMetadata(track: Track, toFile: Boolean = true, write: () -> T): T {
        val registered = offline.standaloneFiles[track.path]
        if (!toFile || registered == null) return withContext(disk) { write() }
        val (result, newRecord) = withContext(disk) {
            val file = Path.of(track.path)
            val before = downloadAttributes(file)
            val result = write()
            val record = registered.takeIf {
                before != null && before.size() == it.size && before.lastModifiedTime().toMillis() == it.modifiedAt
            }?.let {
                downloadAttributes(file)?.let { attrs ->
                    it.copy(size = attrs.size(), modifiedAt = attrs.lastModifiedTime().toMillis())
                }
            }
            result to record
        }
        if (newRecord != null && newRecord != registered && offlineStoreReadable) {
            editOffline { data ->
                if (data.standaloneFiles[track.path] != registered) data
                else data.copy(standaloneFiles = data.standaloneFiles + (track.path to newRecord))
            }
            if (offline.standaloneFiles[track.path] == newRecord) mutable.update { state ->
                state.copy(standaloneDownloads = state.standaloneDownloads.map { download ->
                    val file = download.file
                    if (file.track.path != track.path) download
                    else download.copy(file = file.copy(bytes = newRecord.size, modifiedAt = newRecord.modifiedAt))
                })
            }
        }
        return result
    }

    fun updateTags(track: Track, changes: TrackEdits) = libraryAction {
        val updated = writeMetadata(track) { library.updateTags(track, changes) }
        if (track.path in external) external[track.path] = updated
        known[updated.path] = updated
        refreshLibrary()
        if (standaloneFolders().isNotEmpty()) refreshStandaloneDownloads()
        mutable.update { it.copy(artworkRevision = it.artworkRevision + 1) }
    }

    private var metadataRequest = 0L

    fun lookupMetadata(track: Track) = libraryAction {
        val request = ++metadataRequest
        val matches = withContext(Dispatchers.IO) { MusicBrainz.lookup(track.title, track.artist, track.album, track.durationMs) }
        if (request == metadataRequest) mutable.update { it.copy(metadataMatches = matches) }
    }

    fun applyMetadataMatch(track: Track, match: MusicBrainzMatch) = libraryAction {
        withContext(disk) { library.saveMusicBrainz(track.path, match.recordingId, match.releaseId, match.artistIds) }
        if (ui.artistArtworkOnline && ui.artistPhotoSource == ArtistPhotoSource.WIKIMEDIA) {
            mutable.update { it.copy(artworkRevision = it.artworkRevision + 1) }
        }
        dismissMetadataMatches()
        notify(tr("Идентификаторы MusicBrainz сохранены"))
    }

    fun dismissMetadataMatches() {
        metadataRequest++
        mutable.update { it.copy(metadataMatches = null) }
    }

    fun setTheme(dark: Boolean?) = mutable.update { it.copy(dark = dark) }

    fun setAppearance(value: AppearanceSettings) = mutable.update { it.copy(appearance = value.normalized()) }
    internal fun setDesktop(value: DesktopSettings) = mutable.update { it.copy(desktop = value.normalized()) }
    internal fun present(enabled: Boolean) = mutable.update { it.copy(presenting = enabled) }
    internal fun showLyricWindow(enabled: Boolean) = mutable.update { it.copy(lyricWindow = enabled) }
    internal fun searchShortcutUnavailable(failed: Boolean) = mutable.update { it.copy(searchShortcutUnavailable = failed) }
    internal fun lyricPassThroughUnavailable() = mutable.update {
        it.copy(desktop = it.desktop.copy(clickThrough = false), notice = tr("Не удалось включить пропуск нажатий."))
    }
    internal fun displayUnavailable() = mutable.update {
        it.copy(presenting = false, notice = tr("Выбранный монитор недоступен. Выбери другой в настройках оформления."))
    }

    internal fun applyStyle(style: PlayerStyle) = mutable.update(style::applyTo)

    internal fun saveStyle(style: PlayerStyle) {
        val saved = style.normalized()
        if (!validStyleName(saved.name) || ui.styles.any { it.name.equals(saved.name, ignoreCase = true) }) return
        mutable.update { it.copy(styles = it.styles + saved) }
        persistAsync()
    }

    internal fun removeStyle(style: PlayerStyle) {
        mutable.update { it.copy(styles = it.styles - style) }
        persistAsync()
    }

    internal fun importStyle(path: Path, ready: (PlayerStyle) -> Unit) = libraryAction(false) {
        try {
            ready(withContext(disk) { PlayerStyle.read(path) })
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            error(tr("Не удалось прочитать стиль. Выбери файл оформления ToneShelf."))
        }
    }

    internal fun exportStyle(style: PlayerStyle, path: Path) = libraryAction(false) {
        withContext(disk) { style.write(path) }
        notify(tr("Стиль сохранён в файл"))
    }
    fun setLanguage(value: AppLanguage) {
        useAppLanguage(value)
        mutable.update { it.copy(language = value, error = null, notice = null) }
        persistAsync()
    }

    fun updateShelf(transform: (org.toneshelf.library.ShelfOptions) -> org.toneshelf.library.ShelfOptions) {
        val old = ui.shelf
        val next = transform(old)
        engine.fadeInMs = next.fadeIn.coerceIn(0, 3000)
        engine.fadeOutMs = next.fadeOut.coerceIn(0, 3000)
        mutable.update { it.copy(shelf = next) }
        when {
            old.hidden != next.hidden -> libraryAction { refreshLibrary() }
            old.liked != next.liked || old.playlists != next.playlists -> libraryAction(false) { refreshCollections() }
        }
        if (old.playlistPresets != next.playlistPresets) applyPlaylistEffects()
        if (old.autoplay != next.autoplay) {
            autoDismissed = false
            if (!next.autoplay) queue.clearAutomatic()
            rebuildQueue()
        }
        if (next.resume == "off") bookmarks.clear()
        if (ready) persistAsync()
    }

    fun setPlayback(value: PlaybackSettings) = mutable.update { it.copy(playback = value.normalized()) }

    fun setDownloadQuality(value: DownloadQuality) {
        mutable.update { it.copy(downloadQuality = value) }
        persistAsync()
    }
    internal fun resizeLyrics(step: Float) = mutable.update {
        it.copy(playback = it.playback.copy(lyricsFontSizeSp = it.playback.lyricsFontSizeSp + step).normalized())
    }
    internal fun updateLibrarySection(id: String, edit: (LibrarySectionSettings) -> LibrarySectionSettings) {
        mutable.update { it.copy(libraryBrowsing = it.libraryBrowsing.updateSection(id, edit)) }
    }

    internal fun setAlbumGrid(enabled: Boolean) {
        mutable.update { it.copy(libraryBrowsing = it.libraryBrowsing.copy(albumGrid = enabled)) }
    }

    fun seekByStep(direction: Int) = seek(ui.audio.positionMs + direction * ui.playback.seekStepSeconds * 1000L)

    fun setCrossfade(ms: Long) {
        val value = ms.coerceIn(0, 12_000)
        engine.setCrossfade(value)
        mutable.update { it.copy(crossfadeMs = value) }
    }

    fun setSleep(minutes: Int?) {
        mutable.update { it.copy(sleepAt = minutes?.let { min -> System.currentTimeMillis() + min * 60_000L }) }
    }

    fun setLyricsOnline(enabled: Boolean) {
        if (ui.lyricsOnline == enabled) return
        mutable.update { it.copy(lyricsOnline = enabled) }
        ui.current?.takeIf { isYandexTrack(it.path) }?.let(::loadLyrics)
    }

    fun setLyricsProvider(provider: LyricsProvider, enabled: Boolean) {
        if ((provider in ui.lyricsProviders) == enabled) return
        mutable.update {
            it.copy(lyricsProviders = if (enabled) it.lyricsProviders + provider else it.lyricsProviders - provider)
        }
        ui.current?.takeIf { isYandexTrack(it.path) }?.let(::loadLyrics)
    }

    internal suspend fun connectSoulseek(username: String, password: String) = soulseekSession.withLock {
        val user = username.trim()
        require(user.isNotBlank() && user.encodeToByteArray().size <= 64 && user.none(Char::isISOControl) &&
            password.isNotBlank() && password.encodeToByteArray().size <= 256 && password.none(Char::isISOControl)) {
            tr("Проверь имя пользователя и пароль Soulseek.")
        }
        try {
            soulseekClient().login(user, password)
        } catch (e: IOException) {
            throw IllegalStateException(soulseekError(e))
        }
        withContext(NonCancellable) {
            withContext(disk) { soulseekSecret.write(user, password) }
            mutable.update { it.copy(soulseekUsername = user, soulseekSearch = it.soulseekSearch && it.soulseekUsername == user) }
            persistAsync()
        }
    }

    internal suspend fun disconnectSoulseek() = soulseekSession.withLock {
        withContext(NonCancellable) {
            withContext(disk) { soulseekSecret.clear() }
            mutable.update { it.copy(soulseekUsername = null, soulseekSearch = false) }
            persistAsync()
        }
    }

    internal fun setSoulseekSearch(enabled: Boolean) {
        mutable.update { it.copy(soulseekSearch = enabled && it.soulseekUsername != null) }
        persistAsync()
    }

    internal fun setSoulseekDownloadFolder(folder: Path?) {
        mutable.update { it.copy(soulseekDownloadFolder = folder?.toAbsolutePath()?.normalize()?.toString()) }
        refreshStandaloneDownloads()
        persistAsync()
    }

    internal fun downloadSoulseek(match: SoulseekMatch) {
        val folder = ui.soulseekDownloadFolder ?: return error(downloadFolderMessage("Soulseek"))
        val user = ui.soulseekUsername ?: return
        if (soulseekTransfer.value != null) return
        soulseekTransfer.value = SoulseekTransfer(match, null)
        soulseekDownloadJob = scope.launch {
            try {
                val file = soulseekSession.withLock {
                    if (ui.soulseekUsername != user || ui.soulseekDownloadFolder != folder) return@launch
                    val password = readSoulseekPassword(user)
                    checkNotNull(password) { tr("Подключи аккаунт Soulseek в настройках.") }
                    val directory = Path.of(folder)
                    check(withContext(disk) { Files.isDirectory(directory) }) { tr("Папка загрузок Soulseek недоступна.") }
                    soulseekClient().download(user, password, match, directory) { received ->
                        soulseekTransfer.value = SoulseekTransfer(match, received)
                    }
                }
                notify(tr("Трек сохранён: {0}", file.fileName.toString()))
                registerStandaloneDownload(file, DownloadService.Soulseek)
                indexOnlineDownload(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(when (e) {
                    is SoulseekDownloadFailed -> when (e.reason) {
                        "offline" -> tr("Пользователь Soulseek недоступен.")
                        "denied" -> tr("Пользователь Soulseek отклонил загрузку.")
                        "timeout" -> tr("Пользователь Soulseek не начал передачу.")
                        else -> tr("Размер файла изменился. Найди трек ещё раз.")
                    }
                    is SoulseekLoginRejected -> soulseekError(e)
                    is SecretStorageUnavailable -> e.message.orEmpty()
                    is IllegalStateException -> e.message ?: tr("Не удалось скачать трек из Soulseek.")
                    else -> tr("Не удалось скачать трек из Soulseek.")
                })
            } finally {
                soulseekTransfer.value = null
            }
        }
    }

    internal fun cancelSoulseekDownload() {
        soulseekDownloadJob?.cancel()
    }

    internal fun setJioSaavnSearch(enabled: Boolean) {
        if (enabled && links.blockService()) return
        mutable.update { it.copy(jioSaavnSearch = enabled) }
        persistAsync()
    }

    internal fun setSearchScale(scale: Float) {
        mutable.update { it.copy(searchScale = scale.coerceIn(.85f, 1.55f)) }
        persistAsync()
    }

    internal fun setJioSaavnSearchArtwork(enabled: Boolean) {
        mutable.update { it.copy(jioSaavnSearchArtwork = enabled) }
        persistAsync()
    }

    internal fun storedOnlineProxyPassword() = configuredProxy?.credentials?.password.orEmpty()

    internal suspend fun setOnlineServiceProxy(enabled: Boolean, proxy: OnlineServiceProxy?) = withContext(NonCancellable) {
        if (enabled && proxy == null) return@withContext
        val previous = activeServiceProxy
        val active = proxy.takeIf { enabled }
        withContext(disk) {
            val credentials = proxy?.credentials
            if (proxy != null && credentials != null) {
                proxySecret.write("${proxy.uri}|${credentials.username}", credentials.password)
            } else if (proxySecret !is LinuxSecret || ui.onlineServiceProxyUsername.isNotEmpty()) {
                proxySecret.clear()
            }
        }
        configuredProxy = proxy
        mutable.update {
            it.copy(onlineServiceProxy = proxy?.uri?.toString(), useOnlineServiceProxy = enabled,
                onlineServiceProxyUsername = proxy?.credentials?.username.orEmpty(),
                onlineServiceProxyRevision = it.onlineServiceProxyRevision + 1,
                artworkRevision = it.artworkRevision + if (previous != active) 1 else 0)
        }
        if (previous != activeServiceProxy) {
            cancelSoulseekDownload()
            cancelJioSaavnDownload()
            val current = ui.current
            if (current != null && isJioSaavnStream(current.path)) {
                val audio = ui.audio
                if (audio.playing) engine.play(current.path, audio.positionMs, ui.section)
                else {
                    engine.stop()
                    restoredPosition = audio.positionMs
                }
            }
        }
        persistAsync()
    }

    internal fun setJioSaavnDownloadFolder(folder: Path?) {
        val directory = folder?.toAbsolutePath()?.normalize()?.toString()
        if (directory != ui.jioSaavnDownloadFolder) lastJioSaavnFailure.value = null
        mutable.update { it.copy(jioSaavnDownloadFolder = directory, jioSaavnDownloaded = emptySet()) }
        val matches = (jioSaavnPlayingMatches + jioSaavnSearchMatches).values
        scope.launch { refreshJioDownloads(matches) }
        refreshStandaloneDownloads()
        persistAsync()
    }

    internal suspend fun searchJioSaavn(query: String): List<JioSaavnMatch> {
        if (!ui.jioSaavnSearch) return emptyList()
        val matches = jioSaavn.search(query, serviceProxy)
        refreshJioDownloads(jioSaavnPlayingMatches.values + matches)
        jioSaavnSearchMatches = matches.associateBy { it.track.path }
        return matches
    }

    private suspend fun refreshJioDownloads(matches: Collection<JioSaavnMatch>) {
        val folder = ui.jioSaavnDownloadFolder
        val previous = ui.jioSaavnDownloaded
        val ids = matches.mapTo(hashSetOf(), JioSaavnMatch::id)
        val saved = if (folder == null || ids.isEmpty()) emptySet() else withContext(disk) {
            runCatching { existingJioSaavnDownloads(Path.of(folder), matches) }.getOrDefault(emptySet())
        }
        if (folder == ui.jioSaavnDownloadFolder) mutable.update {
            it.copy(jioSaavnDownloaded = (it.jioSaavnDownloaded - ids) + saved + (it.jioSaavnDownloaded - previous))
        }
    }

    internal fun jioSaavnMatch(path: String?) = jioSaavnPlayingMatches[path] ?: jioSaavnSearchMatches[path]

    internal fun playJioSaavn(match: JioSaavnMatch, results: List<JioSaavnMatch>) {
        if (links.blockService()) return
        if (ui.current?.path == match.track.path) {
            togglePlayback()
            return
        }
        jioSaavnPlayingMatches = (results + match).associateBy { it.track.path }
        play(match.track, results.map(JioSaavnMatch::track), shuffle = false)
    }

    internal suspend fun yandexCatalogArtwork(url: String): ByteArray? = runInterruptible(Dispatchers.IO) {
        try {
            ArtworkFetch.read(url)
        } catch (_: IOException) {
            null
        }
    }

    internal fun rememberYandexTracks(items: List<YandexTrack>) {
        for (item in items) {
            val path = item.track.path
            val previous = yandexCatalogTracks[path]
            item.cover?.let { yandexCovers[path] = it }
            yandexCatalogTracks[path] = item.copy(
                artists = item.artists.ifEmpty { previous?.artists.orEmpty() },
                album = item.album ?: previous?.album,
            )
        }
    }

    internal fun cachedYandexTrack(path: String): YandexTrack? = yandexCatalogTracks[path]

    internal suspend fun loadYandexTrack(path: String): YandexTrack? =
        cachedYandexTrack(path) ?: try {
            yandexMusic.trackDetails(path)?.also { item ->
                rememberYandexTracks(listOf(item))
                // The queue and history can contain the track ID with or without the album suffix.
                yandexCatalogTracks[path] = item
            }
        } catch (_: YandexMusicException) {
            null
        }

    internal fun playYandexTrack(item: YandexTrack, context: List<YandexTrack>) {
        if (links.blockService()) return
        if (yandexMusic.profile.value?.hasPlus != true) return
        rememberYandexTracks(context)
        play(item.track, context.map(YandexTrack::track))
    }

    internal fun playYandexCollection(items: List<YandexTrack>, shuffle: Boolean) {
        if (links.blockService()) return
        if (yandexMusic.profile.value?.hasPlus != true) return
        rememberYandexTracks(items)
        playCollection(items.map(YandexTrack::track), shuffle)
    }

    internal fun enqueueYandexTrack(item: YandexTrack) {
        if (links.blockService()) return
        if (yandexMusic.profile.value?.hasPlus != true) return
        rememberYandexTracks(listOf(item))
        enqueue(item.track)
    }

    internal fun isYandexLiked(path: String?, ids: Set<String>?): Boolean =
        path?.let(::yandexTrackId)?.substringBefore(':') in ids.orEmpty()

    internal suspend fun toggleYandexFavorite(track: Track) {
        if (yandexLikeBusy.value) return
        mutableYandexLikeBusy.value = true
        try {
            val liked = yandexMusic.toggleLiked(track)
            notify(tr(if (liked) "Добавлено в «Мне нравится»" else "Убрано из «Мне нравится»"))
        } catch (e: YandexMusicException) {
            error(e.reason.label())
        } finally {
            mutableYandexLikeBusy.value = false
        }
    }

    private fun prefetchYandexTracks() {
        if (links.active) return
        val targets = queue.nearbyTracks().filter(::isYandexTrack).toSet().takeIf { yandexMusic.profile.value?.hasPlus == true }.orEmpty()
        if (targets == yandexBufferTargets) return
        yandexBufferTargets = targets
        yandexBufferJob?.cancel()
        yandexBuffer.retain(targets)
        yandexBufferJob = scope.launch {
            for (source in targets) launch {
                try {
                    withTimeoutOrNull(18_000) {
                        runInterruptible(Dispatchers.IO) { yandexBuffer.prepare(source) }
                    }
                } catch (_: IOException) {
                    // The decoder can still open the remote stream when the buffer is unavailable.
                }
            }
            delay(1_500)
            yandexBuffer.prune()
        }
    }

    internal fun startYandexWave() {
        if (links.blockService()) return
        if (yandexMusic.profile.value?.hasPlus != true) return
        resetYandexWave()
        loadYandexWave(null)
    }

    internal fun playFromYandexWave(item: YandexTrack) {
        if (links.blockService()) return
        if (yandexMusic.profile.value?.hasPlus != true) return
        startQueue(item.track, yandexWave.value.tracks.map(YandexTrack::track), shuffle = false, keepYandexWave = true)
    }

    private fun resetYandexWave() {
        yandexWaveJob?.cancel()
        yandexWaveJob = null
        yandexWaveCursor = null
        mutableYandexWave.value = YandexWaveState()
    }

    private fun loadYandexWave(after: YandexWaveCursor?) {
        if (yandexWave.value.loading) return
        mutableYandexWave.value = yandexWave.value.copy(loading = true, error = null)
        yandexWaveJob = scope.launch {
            try {
                val batch = yandexMusic.wave(after)
                val previous = yandexWave.value.tracks
                val seen = previous.mapTo(hashSetOf()) { it.track.path }
                val next = batch.tracks.filter { seen.add(it.track.path) }
                rememberYandexTracks(next)
                yandexWaveCursor = batch.cursor?.takeIf { next.isNotEmpty() }
                mutableYandexWave.value = YandexWaveState((previous + next).takeLast(100))
                if (after == null) {
                    next.firstOrNull()?.let(::playFromYandexWave)
                } else {
                    next.forEach { item ->
                        known[item.track.path] = item.track
                        queue.append(item.track.path)
                    }
                    rebuildQueue()
                    if (ui.current?.path?.let(::isYandexTrack) == true && !ui.audio.playing &&
                        ui.audio.positionMs > 0 && ui.audio.positionMs >= duration(ui.current)
                    ) nextTrack(automatic = true)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: YandexMusicException) {
                yandexWaveCursor = null
                mutableYandexWave.value = yandexWave.value.copy(loading = false, error = e.reason)
            }
        }
    }

    internal suspend fun disconnectYandexMusic() {
        runInterruptible(Dispatchers.IO) { yandexMusic.disconnect() }
        mutableYandexRestoreError.value = null
        resetYandexWave()
        if (ui.current?.path?.let(::isYandexTrack) == true) {
            stopPlayback()
            queue.remap { it.takeUnless(::isYandexTrack) }
            mutable.update { it.copy(current = null, lyrics = emptyList(), lyricsText = "", lyricsOffsetMs = 0, fileInfo = null) }
            if (queue.peek() != null) nextTrack(automatic = false, preservePlayback = true)
        } else {
            queue.removeAll(::isYandexTrack)
        }
        yandexCovers.clear()
        yandexCatalogTracks.clear()
        rebuildQueue()
        persistAsync()
    }

    internal fun installVkBrowser(account: VkMusicAccount) {
        scope.launch { account.installBrowser() }
    }

    internal fun removeVkBrowser(account: VkMusicAccount) {
        scope.launch { account.removeBrowser() }
    }

    internal fun attachVkMusic(account: VkMusicAccount) {
        val owner = account.profile.value?.handle
        if (vkMusicAccount === account && vkOwner == owner) return
        val switching = vkOwner != null && vkOwner != owner
        vkOwner = owner
        vkMusicAccount = account
        if (switching) {
            vkPrefetchJob?.cancel()
            val stop = ui.current?.path?.let(::isVkStream) == true
            if (stop) stopPlayback()
            queue.remap { it.takeUnless(::isVkStream) }
            if (stop) {
                mutable.update { it.copy(current = null, lyrics = emptyList(), lyricsText = "", lyricsOffsetMs = 0, fileInfo = null) }
                if (queue.peek() != null) nextTrack(automatic = false, preservePlayback = true)
            }
            rebuildQueue()
            persistAsync()
        }
        vkAudio = null
        vkProxy?.close()
        vkProxy = null
        vkPlayingMatches = emptyMap()
    }

    private fun vkAudioClient(): VkAudioClient = vkAudio
        ?: VkAudioClient(checkNotNull(vkMusicAccount) { "VK account is not attached" }).also { vkAudio = it }

    private fun vkStreamProxy(): VkStreamProxy =
        vkProxy ?: VkStreamProxy(vkAudioClient(), playbackCache).also { vkProxy = it }

    /** Convert a VK track to the app model with a stable loopback stream URL. */
    internal suspend fun vkArtistCover(artist: VkArtist): String? {
        val client = vkMusicAccount?.catalogClient?.value ?: return null
        val results = client.cachedSearch(artist.name) ?: client.searchOverview(artist.name)
        return vkArtistProfile(artist, results).cover
    }

    internal fun rememberVkTrack(track: VkTrack): Track? {
        if (vkMusicAccount == null) return null
        val proxy = vkStreamProxy()
        val converted = Track(proxy.trackUrl(track), track.title, track.artist, track.album, track.durationMs)
        vkPlayingMatches = vkPlayingMatches + (converted.path to track)
        return converted
    }

    internal fun playVk(track: VkTrack, list: List<VkTrack>, shuffle: Boolean = false, restartQueue: Boolean = false) {
        if (links.blockService()) return
        val first = rememberVkTrack(track) ?: return
        if (!restartQueue && ui.current?.path?.let(vkPlayingMatches::get)?.downloadId == track.downloadId) {
            togglePlayback()
            return
        }
        play(first, list.mapNotNull(::rememberVkTrack), shuffle)
    }

    private fun cleanupVkLocal() {
        val engineSource = engine.state.value.source
        val keep = queue.nearbyTracks().toSet() + setOfNotNull(engineSource)
        for ((url, file) in vkLocalFiles) {
            if (url in keep || file.toString() == engineSource) continue
            // A reloaded VK URL can refer to the same local track file.
            if (keep.any { vkLocalFiles[it] == file }) continue
            val lock = vkCacheLock(file)
            if (!lock.tryLock()) continue
            try {
                if (runCatching { Files.deleteIfExists(file) }.isSuccess) vkLocalFiles.remove(url, file)
            } finally {
                lock.unlock()
            }
        }
    }

    private fun prefetchVkTracks() {
        if (links.active) return
        val targets = queue.nearbyTracks().filter { it != queue.current && it in vkPlayingMatches }
        if (targets == vkPrefetchTargets) return
        vkPrefetchTargets = targets
        vkPrefetchJob?.cancel()
        cleanupVkLocal()
        if (targets.isEmpty()) return
        vkPrefetchJob = scope.launch {
            for (path in targets) {
                val track = vkPlayingMatches[path] ?: continue
                if (vkLocalFiles[path] != null) continue
                try {
                    withTimeoutOrNull(30_000) { ensureVkLocal(track) }
                } catch (_: IOException) {
                    continue
                }
            }
        }
    }

    /** Локальная копия для VK-пути; если предзагрузка не успела — докачиваем на месте. */
    private fun vkLocalOrDownload(source: String): String {
        val track = vkPlayingMatches[source] ?: return source
        ui.vkDownloadFolder?.let { folder ->
            runCatching { existingVkDownloadFiles(Path.of(folder)) }.getOrDefault(emptyMap())
                .entries.firstOrNull { it.value == track.downloadId }
                ?.let { return it.key.toString() }
        }
        vkLocalFiles[source]?.let { file ->
            if (Files.exists(file)) return file.toString()
            vkLocalFiles.remove(source, file)
        }
        val file = runCatching { runBlocking { withTimeout(20_000) { ensureVkLocal(track) } } }.getOrNull()
        return file?.toString() ?: source
    }

    private fun vkCacheLock(file: Path): Mutex =
        vkCacheLocks[(file.hashCode() and Int.MAX_VALUE) % vkCacheLocks.size]

    private suspend fun ensureVkLocal(track: VkTrack): Path? {
        val stream = vkProxy?.trackUrl(track) ?: return null
        return withVkLocal(track, stream) { it }
    }

    private suspend fun <T> withVkLocal(
        track: VkTrack,
        stream: String,
        onProgress: (Float) -> Unit = {},
        use: suspend (Path?) -> T,
    ): T {
        val path = vkPlayDir.resolve("${track.downloadId}.audio")
        return vkCacheLock(path).withLock {
            val cached = withContext(Dispatchers.IO) {
                prepareVkPlaybackCache(vkPlayDir)
                downloadAttributes(path) != null
            }
            val file = path.takeIf { cached || vkAudioClient().downloadTrack(track, path, onProgress) }
            if (file != null) vkLocalFiles[stream] = file
            use(file)
        }
    }

    internal fun vkTrack(path: String?) = vkPlayingMatches[path]

    internal fun setVkDownloadFolder(folder: Path?) {
        val directory = folder?.toAbsolutePath()?.normalize()?.toString()
        mutable.update { it.copy(vkDownloadFolder = directory, vkDownloaded = emptySet()) }
        refreshVkDownloads()
        refreshStandaloneDownloads()
        persistAsync()
    }

    internal fun setYandexRefreshSeconds(seconds: Int) {
        mutable.update { it.copy(yandexRefreshSeconds = seconds.coerceIn(0, MAX_LIBRARY_REFRESH_SECONDS)) }
        persistAsync()
    }

    internal fun setVkRefreshSeconds(seconds: Int) {
        mutable.update { it.copy(vkRefreshSeconds = seconds.coerceIn(0, MAX_LIBRARY_REFRESH_SECONDS)) }
        persistAsync()
    }

    internal fun refreshVkDownloads() {
        val folder = ui.vkDownloadFolder ?: return
        val previouslySaved = ui.vkDownloaded
        scope.launch {
            val saved = withContext(disk) {
                runCatching { existingVkDownloads(Path.of(folder)) }.getOrDefault(emptySet())
            }
            mutable.update {
                if (it.vkDownloadFolder != folder) it else
                    it.copy(vkDownloaded = saved + (it.vkDownloaded - previouslySaved))
            }
        }
    }

    internal suspend fun downloadedVkArtwork(track: VkTrack): ByteArray? = runInterruptible(Dispatchers.IO) {
        try {
            savedVkArtwork(vkArtworkDir, track.downloadId) {
                track.thumb.takeIf { vkImageUri(it) != null }?.let(ArtworkFetch::read)?.let(::validatedArtwork)
            }
        } catch (_: IOException) {
            null
        }
    }

    internal fun downloadVk(track: VkTrack) {
        val folder = ui.vkDownloadFolder ?: return error(downloadFolderMessage("VK Music"))
        val id = track.downloadId
        if (vkTransfer.value != null || id in ui.vkDownloaded || vkMusicAccount == null) return
        vkTransfer.value = VkDownloadTransfer(track)
        vkDownloadJob = scope.launch {
            try {
                val directory = Path.of(folder)
                if (!withContext(disk) { Files.isDirectory(directory) }) {
                    error(tr("Папка загрузок VK Music недоступна."))
                    return@launch
                }
                val stream = vkStreamProxy().trackUrl(track)
                val saved = withTimeout(120_000L) {
                    withVkLocal(track, stream, { fraction -> vkTransfer.value = VkDownloadTransfer(track, fraction) }) { cached ->
                        if (cached == null) null else saveVkDownload(track, directory, cached, stream)
                    } ?: saveVkDownload(track, directory, null, stream)
                }
                mutable.update {
                    if (it.vkDownloadFolder != folder) it else it.copy(vkDownloaded = it.vkDownloaded + id)
                }
                notify(tr("Трек сохранён: {0}", saved.fileName.toString()))
                scope.launch { downloadedVkArtwork(track) }
                indexOnlineDownload(saved)
            } catch (_: TimeoutCancellationException) {
                error(tr("Не удалось скачать аудио VK Music."))
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                error(tr("Не удалось скачать аудио VK Music."))
            } finally {
                vkTransfer.value = null
            }
        }
    }

    internal fun cancelVkDownload() {
        vkDownloadJob?.cancel()
    }

    internal fun isVkTrack(path: String): Boolean = isVkStream(path) || path in vkPlayingMatches

    internal fun downloadJioSaavn(match: JioSaavnMatch) {
        if (jioSaavnTransfer.value != null || match.id in ui.jioSaavnDownloaded) return
        val folder = ui.jioSaavnDownloadFolder ?: return error(downloadFolderMessage("JioSaavn"))
        if (lastJioSaavnFailure.value == match.id) lastJioSaavnFailure.value = null
        jioSaavnTransfer.value = JioSaavnTransfer(match)
        jioSaavnDownloadJob = scope.launch {
            try {
                val directory = Path.of(folder)
                if (!withContext(disk) { Files.isDirectory(directory) }) {
                    lastJioSaavnFailure.value = match.id
                    error(tr("Папка загрузок JioSaavn недоступна."))
                    return@launch
                }
                val file = jioSaavn.download(match, directory, serviceProxy) { progress ->
                    jioSaavnTransfer.value = JioSaavnTransfer(match, progress)
                }
                if (folder == ui.jioSaavnDownloadFolder) mutable.update {
                    it.copy(jioSaavnDownloaded = it.jioSaavnDownloaded + match.id)
                }
                notify(tr("Трек сохранён: {0}", file.fileName.toString()))
                registerStandaloneDownload(file, DownloadService.JioSaavn)
                indexOnlineDownload(file)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastJioSaavnFailure.value = match.id
                error(if (e is SecretStorageUnavailable) e.message.orEmpty() else tr("Не удалось скачать аудио JioSaavn."))
            } finally {
                jioSaavnTransfer.value = null
            }
        }
    }

    internal fun cancelJioSaavnDownload() {
        jioSaavnDownloadJob?.cancel()
    }

    private suspend fun indexOnlineDownload(file: Path) {
        val libraryFolder = ui.folders.asSequence().map(Path::of)
            .filter { file.startsWith(it) }.maxByOrNull { it.nameCount }
        if (libraryFolder != null) withContext(disk) { library.scan(libraryFolder) }
        refreshStandaloneDownloads()
    }

    private fun standaloneFolders(
        soulseek: String? = ui.soulseekDownloadFolder,
        jioSaavn: String? = ui.jioSaavnDownloadFolder,
        vk: String? = ui.vkDownloadFolder,
    ) = mapOf(DownloadService.Soulseek to soulseek, DownloadService.JioSaavn to jioSaavn, DownloadService.VkMusic to vk)
        .mapNotNull { (service, folder) ->
            folder?.takeIf(String::isNotBlank)?.let { path ->
                runCatching { Path.of(path) }.getOrNull()?.let { service to it }
            }
        }.toMap()

    internal fun refreshStandaloneDownloads() {
        standaloneScanJob?.cancel()
        val folders = standaloneFolders()
        standaloneScanJob = scope.launch {
            try {
                val files = scanStandaloneLibrary(folders)
                refreshLibrary()
                if (folders == standaloneFolders()) publishStandaloneDownloads(files)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(e.message ?: tr("Не удалось выполнить операцию с библиотекой."))
            }
        }
    }

    private suspend fun scanStandaloneLibrary(folders: Map<DownloadService, Path>): List<StandaloneDownload> {
        val registered = offline.standaloneFiles
        val files = runInterruptible(disk) {
            library.scanDownloadFolders(folders.values)
            scanStandaloneDownloads(folders, registered)
        }
        standaloneFilenameTracks = files.associate { it.file.track.path to it.file.track }
        return files
    }

    private fun publishStandaloneDownloads(files: List<StandaloneDownload>) {
        val indexed = files.map { download ->
            val track = known[download.file.track.path] ?: return@map download
            download.copy(file = download.file.copy(track = track))
        }
        mutable.update { it.copy(standaloneDownloads = indexed) }
    }

    private suspend fun registerStandaloneDownload(path: Path, service: DownloadService) {
        val entry = withContext(disk) {
            val canonical = path.parent.toRealPath().resolve(path.fileName)
            val attributes = downloadAttributes(canonical) ?: return@withContext null
            canonical.toString() to StandaloneDownloadRecord(service, attributes.size(), attributes.lastModifiedTime().toMillis())
        }
        if (entry != null && offlineStoreReadable) {
            editOffline { it.copy(standaloneFiles = it.standaloneFiles + entry) }
        }
    }

    internal fun removeVkDownload(track: VkTrack) = libraryAction(false) {
        val folder = ui.vkDownloadFolder ?: return@libraryAction
        val files = withContext(disk) {
            existingVkDownloadFiles(Path.of(folder)).filterValues { it == track.downloadId }.keys
        }
        if (ui.vkDownloadFolder == folder) deleteStandaloneFiles(files)
    }

    internal fun removeStandaloneDownload(download: StandaloneDownload) = libraryAction(false) {
        val path = Path.of(download.file.track.path)
        val folders = standaloneFolders()
        val stillSelected = withContext(disk) {
            download.services.any { service ->
                val root = folders[service] ?: return@any false
                runCatching { root.toRealPath() == path.parent }.getOrDefault(false)
            }
        }
        if (!stillSelected || folders != standaloneFolders()) return@libraryAction
        deleteStandaloneFiles(setOf(path), download)
        if (DownloadService.JioSaavn in download.services) {
            refreshJioDownloads((jioSaavnPlayingMatches + jioSaavnSearchMatches).values)
        }
    }

    private suspend fun deleteStandaloneFiles(files: Set<Path>, expected: StandaloneDownload? = null) {
        val paths = files.mapTo(hashSetOf(), Path::toString)
        if (ui.current?.path in paths) stopPlayback()
        val removed = linkedSetOf<String>()
        try {
            withContext(disk) {
                for (file in files) {
                    if (file.parent.toRealPath() != file.parent) continue
                    val attributes = downloadAttributes(file) ?: continue
                    if (expected != null && (attributes.size() != expected.file.bytes ||
                            attributes.lastModifiedTime().toMillis() != expected.file.modifiedAt)) {
                        throw IOException(tr("Файл изменился. Открой удаление ещё раз."))
                    }
                    if (Files.deleteIfExists(file)) removed.add(file.toString())
                }
            }
        } finally {
            refreshVkDownloads()
            if (removed.isNotEmpty()) {
                if (offlineStoreReadable) editOffline { it.copy(standaloneFiles = it.standaloneFiles - removed) }
                queue.remap { it.takeUnless(removed::contains) }
                removed.forEach { path ->
                    external.remove(path)
                    known.remove(path)
                }
                mutable.update {
                    if (it.current?.path in removed) it.copy(
                        current = null, lyricsText = "", lyrics = emptyList(), lyricsOffsetMs = 0, fileInfo = null,
                    ) else it
                }
                rebuildQueue()
                persistAsync()
                val folders = ui.folders.map(Path::of).filter { folder ->
                    removed.any { Path.of(it).startsWith(folder) }
                }
                if (folders.isNotEmpty()) {
                    withContext(disk) { folders.forEach(library::scan) }
                    refreshLibrary()
                }
            }
            refreshStandaloneDownloads()
        }
    }

    internal suspend fun searchSoulseek(user: String, query: String) = soulseekSession.withLock {
        if (!ui.soulseekSearch || ui.soulseekUsername != user) return@withLock emptyList()
        val password = readSoulseekPassword(user)
        checkNotNull(password) { tr("Подключи аккаунт Soulseek в настройках.") }
        try {
            soulseekClient().search(user, password, query)
        } catch (e: IOException) {
            throw IllegalStateException(soulseekError(e))
        }
    }

    private suspend fun readSoulseekPassword(user: String) = withContext(disk) {
        if (soulseekSecret is LinuxSecret) soulseekSecret.read(user)
        else runCatching { soulseekSecret.read(user) }.getOrNull()
    }

    private fun soulseekError(error: IOException): String = when {
        error !is SoulseekLoginRejected -> tr("Не удалось связаться с Soulseek. Попробуй ещё раз.")
        error.reason == "INVALIDPASS" -> tr("Это имя уже занято или пароль неверный.")
        error.reason == "INVALIDUSERNAME" -> tr("Soulseek не принимает это имя пользователя.")
        else -> tr("Soulseek отклонил вход. Проверь имя пользователя и пароль.")
    }

    internal suspend fun saveAi(settings: AiSettings, token: String) {
        val connection = settings.connection
        val provider = settings.provider
        val url = connection.url.trim().takeIf(String::isNotBlank)?.let(::openAiBase)?.toString().orEmpty()
        val prior = ui.aiSettings.connections[provider]?.url
        val secret = aiSecret(provider)
        val cleanToken = token.trim()
        require(cleanToken.length <= 2048 && cleanToken.none(Char::isISOControl)) {
            tr("Проверь формат токена API.")
        }
        withContext(disk) {
            if (url.isNotEmpty() && cleanToken.isNotEmpty()) secret.write(url, cleanToken)
            else if ((url.isEmpty() || prior != url) && (secret !is LinuxSecret || !prior.isNullOrEmpty())) secret.clear()
        }
        val connections = ui.aiSettings.connections + (provider to AiConnection(url, connection.model.trim()))
        mutable.update { it.copy(aiSettings = settings.copy(connections = connections).normalized(),
            aiCredentialRevision = it.aiCredentialRevision + 1) }
        persistAsync()
    }

    internal suspend fun storedAiToken(provider: AiProvider, address: String): String? {
        val base = runCatching { openAiBase(address) }.getOrNull() ?: return null
        return withContext(disk) { aiSecret(provider).read(base.toString()) }
    }

    internal suspend fun aiModels(provider: AiProvider, address: String, token: String, timeoutSeconds: Int): List<String> =
        openAiClient(provider, address, token, timeoutSeconds).models()

    internal suspend fun availableAiProviders(settings: AiSettings): List<AiProvider> =
        AiProvider.entries.filter { provider ->
            val connection = settings.connections[provider]
            connection?.configured == true && runCatching { storedAiToken(provider, connection.url) }.getOrNull() != null
        }

    internal suspend fun generateAiPlaylist(
        provider: AiProvider, wish: String, trackLimit: Int? = null, progress: (Int) -> Unit,
    ): AiPlaylist = generateAiSelection(provider, wish, forDailyMix = false, trackLimit, progress)

    internal suspend fun generateAiDailyMix(provider: AiProvider, progress: (Int) -> Unit): List<Track> =
        useAiDailyMix(previewAiDailyMix(provider, progress))

    internal suspend fun previewAiDailyMix(provider: AiProvider, progress: (Int) -> Unit): List<Track> {
        val day = LocalDate.now()
        val selection = generateAiSelection(provider,
            tr("Составь микс дня до 30 треков из медиатеки. Чередуй исполнителей и подбери порядок для цельного прослушивания."),
            forDailyMix = true, trackLimit = 30, progress)
        check(LocalDate.now() == day) { tr("День сменился. Запусти подборку для нового дня.") }
        return playableDailyMix(selection.tracks)
    }

    private fun playableDailyMix(tracks: List<Track>): List<Track> {
        val catalog = ui.dailyMixCatalog
        val library = catalog.tracks.associateBy(Track::path)
        return tracks.mapNotNull(::resolveListeningTrack).map(catalog::representative)
            .mapNotNull { library[it.path] }.distinctBy(Track::path).take(30)
    }

    internal fun useAiDailyMix(tracks: List<Track>): List<Track> {
        val mix = playableDailyMix(tracks)
        check(mix.isNotEmpty()) { tr("ИИ не нашёл подходящих треков.") }
        dailyMixDate = LocalDate.now()
        dailyMixLibrary = ui.dailyMixCatalog.tracks
        savedAiMixPaths = mix.map { playlistEntry(it.path) }
        mutable.update { it.copy(dailyMix = mix, dailyMixFromAi = true) }
        persistAsync()
        return mix
    }

    private suspend fun generateAiSelection(
        provider: AiProvider, wish: String, forDailyMix: Boolean, trackLimit: Int?, progress: (Int) -> Unit,
    ): AiPlaylist {
        val state = ui
        val mixCatalog = if (forDailyMix) state.dailyMixCatalog else null
        val catalog = mixCatalog?.tracks ?: state.aiCatalog
        check(catalog.isNotEmpty()) { tr("Сначала добавь музыку в медиатеку.") }
        val settings = state.aiSettings.copy(provider = provider).let {
            if (forDailyMix) it.copy(prompt = PlaylistPrompt.CUSTOM, systemPrompt = "", customPromptId = null) else it
        }
        val connection = settings.connection
        check(connection.model.isNotBlank()) { tr("Выбери модель в настройках ИИ.") }
        val preferred = if (mixCatalog != null && settings.economy) rankedDailyMix(state, mixCatalog, LocalDate.now()) else state.dailyMix
        val candidates = settings.candidates(wish, catalog, preferred)
        val serverKeys = remote.mapValues { it.value.localKey }
        val playlist = openAiClient(provider, connection.url, "", settings.requestTimeoutSeconds).generate(
            connection.model, wish, candidates, progress, settings, trackLimit,
        ) { batch ->
            withContext(disk) {
                batch.mapNotNull { track ->
                    val lyrics = library.lyricsForAi(serverKeys[track.path]?.let { track.copy(path = it) } ?: track)
                        ?: return@mapNotNull null
                    val text = parseLyrics(lyrics).joinToString("\n") { it.text }.trim()
                    if (text.isEmpty()) null else track.path to text.take(2400)
                }.toMap()
            }
        }
        return playlist.copy(tracks = playlist.tracks.map { track ->
            serverKeys[track.path]?.let { track.copy(path = it) } ?: track
        })
    }

    private suspend fun openAiClient(
        provider: AiProvider, address: String, suppliedToken: String, timeoutSeconds: Int,
    ): OpenAiPlaylists {
        val base = openAiBase(address)
        val token = suppliedToken.trim().takeIf(String::isNotBlank)
            ?: withContext(disk) { aiSecret(provider).read(base.toString()) }
        check(!token.isNullOrBlank() && token.length <= 2048 && token.none(Char::isISOControl)) {
            tr("Введи токен API для этого адреса.")
        }
        return OpenAiPlaylists(base, token, timeoutSeconds)
    }
    fun setArtistArtworkOnline(enabled: Boolean) {
        mutable.update { it.copy(artistArtworkOnline = enabled, artworkRevision = it.artworkRevision + 1) }
        persistAsync()
    }

    fun setArtistPhotoSource(source: ArtistPhotoSource) {
        mutable.update { it.copy(artistPhotoSource = source, artworkRevision = it.artworkRevision + 1) }
        persistAsync()
    }
    fun setNotifyUpdatesAtStartup(enabled: Boolean) = mutable.update { it.copy(notifyUpdatesAtStartup = enabled) }

    internal fun setArtistHeroView(artistKey: String, view: ArtistHeroView) {
        mutable.update { state ->
            val views = state.artistHeroViews
            state.copy(artistHeroViews = if (view == ArtistHeroView()) views - artistKey else views + (artistKey to view))
        }
    }

    private var lastEditMs = 0L
    private var lastEditKey: String? = null

    fun setEffects(settings: AudioEffectsSettings, gesture: String? = null) {
        val before = engine.sound.value.effects
        if (before == settings) return
        val now = System.nanoTime() / 1_000_000L
        val grouped = gesture != null && gesture == lastEditKey && now - lastEditMs < 350
        lastEditMs = now
        lastEditKey = gesture
        engine.setEffects(settings)
        mutable.update { it.copy(effects = engine.sound.value.effects, undoEffects = if (grouped) it.undoEffects else before) }
    }

    internal fun undoSound() {
        val before = ui.undoEffects ?: return
        lastEditKey = null
        engine.setEffects(before)
        mutable.update { it.copy(effects = before, undoEffects = null) }
    }

    internal fun compareSound(dry: Boolean) { engine.compareDry = dry }

    private fun applyPlaylistEffects() {
        val playlist = ui.activePlaylist.takeIf { queue.currentSource == QueueSource.COLLECTION }
        val preset = playlist?.let { ui.shelf.playlistPresets[it.toString()] }
        val levels = pixelplayer.desktop.audio.EqualizerPreset.entries.find { it.name == preset }?.bandLevels
        engine.playlistEffects = levels?.let { ui.effects.copy(equalizerEnabled = true, bandLevelsDb = it) }
    }

    internal fun setTrackSpeed(value: Float) {
        val track = ui.current ?: return
        if (links.active || track.path.isNetworkAudio() || !value.isFinite() || value !in .5f..2f) return
        if (restoredPosition == null) engine.setTempo(value)
        mutable.update { it.copy(speed = value) }
    }

    fun activeLyricsProviders(): Set<LyricsProvider> = ui.lyricsProviders.takeIf { ui.lyricsOnline }.orEmpty()

    suspend fun searchLyrics(
        title: String, artist: String,
        onResult: (LyricsProvider, List<LyricsSearchResult>, String?) -> Unit,
    ) = coroutineScope {
        activeLyricsProviders().map { provider ->
            async {
                val matches = try {
                    withTimeout(15_000) {
                        runInterruptible(Dispatchers.IO) { OnlineLyrics.search(provider, title, artist) }
                    }
                } catch (_: TimeoutCancellationException) {
                    onResult(provider, emptyList(), tr("Сервер не ответил вовремя"))
                    return@async
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    onResult(provider, emptyList(), e.message ?: tr("Не удалось выполнить поиск."))
                    return@async
                }
                onResult(provider, matches, null)
            }
        }.awaitAll()
    }

    fun embedSavedLyrics() {
        if (ui.lyricsWriting) return
        mutable.update { it.copy(lyricsWriting = true) }
        libraryAction(false) {
            try {
                val pending = withContext(disk) { library.savedLyricsFiles() }
                var saved = 0
                var skipped = 0
                mutable.update { it.copy(lyricsWriteProgress = 0 to pending.size) }
                pending.forEachIndexed { index, (track, text) ->
                    val written = try {
                        writeMetadata(track) { library.embedSavedLyrics(track, text) }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (_: Exception) {
                        false
                    }
                    if (written) {
                        saved++
                        if (ui.current?.path == track.path) loadLyrics(track)
                    } else skipped++
                    mutable.update { it.copy(lyricsWriteProgress = index + 1 to pending.size) }
                }
                notify(tr("Тексты записаны: {0} · пропущено: {1}", saved, skipped))
            } finally {
                mutable.update { it.copy(lyricsWriting = false, lyricsWriteProgress = null) }
            }
        }
    }

    internal suspend fun lyricsFileWriteRestriction(track: Track): String? {
        val source = lyricsSource(track)
        return withContext(disk) { library.lyricsFileWriteRestriction(source) }
    }

    internal suspend fun removableLyrics(track: Track): Set<LyricsLocation> {
        val source = lyricsSource(track)
        return withContext(disk) { library.removableLyrics(source) }
    }

    internal suspend fun removeLyrics(track: Track, locations: Set<LyricsLocation>) {
        val source = lyricsSource(track)
        val remaining = writeMetadata(source, toFile = LyricsLocation.AUDIO_FILE in locations) {
            library.removeLyrics(source, locations)
            library.lyrics(source).orEmpty()
        }
        if (ui.current?.path == track.path) showLyrics(track, remaining)
        notify(tr("Текст удалён."))
    }

    suspend fun storeSearchedLyrics(track: Track, text: String, embed: Boolean) {
        val source = lyricsSource(track)
        writeMetadata(track, toFile = embed) {
            if (embed) {
                library.embedLyrics(track, text)
                library.saveLyrics(source, null)
            } else {
                library.saveLyrics(source, text)
            }
        }
        if (ui.current?.path == track.path) showLyrics(track, text)
        notify(if (embed) tr("Текст записан в аудиофайл") else tr("Текст сохранён в плеере"))
    }

    fun reloadStats(days: Int) = libraryAction(false) {
        statsDays = days
        refreshStats()
    }

    fun backup(path: Path) = libraryAction {
        val prefs = snapshot().copy(navidromeRemembered = false)
        withContext(disk) {
            BackupArchive.write(path, storage.encode(prefs), library::backup)
        }
        notify(tr("Резервная копия сохранена"))
    }

    fun restore(path: Path) = libraryAction {
        val prefs = withContext(disk) {
            BackupArchive.read(path, storage::decode, library::restore)
        }
        engine.stop()
        listeningMs = 0L
        standaloneScanJob?.cancel()
        val downloads = scanStandaloneLibrary(standaloneFolders(
            prefs.soulseekDownloadFolder, prefs.jioSaavnDownloadFolder, prefs.vkDownloadFolder,
        ))
        refreshLibrary()
        applyPreferences(prefs)
        publishStandaloneDownloads(downloads)
        refreshDailyMix()
        persistAsync()
        notify(tr("Резервная копия восстановлена"))
    }

    fun connectServer(kind: ServerKind, baseUrl: String, user: String, password: String) = serverAction {
        var pending: MusicServer? = null
        try {
            val connection = runInterruptible(Dispatchers.IO) {
                MusicServer.connect(kind, baseUrl, user, password).also { pending = it }
            }
            val catalog = runInterruptible(Dispatchers.IO) { connection.catalog() }
            installServer(connection, catalog)
            try {
                saveNavidrome(if (kind == ServerKind.SUBSONIC) NavidromeLogin(baseUrl, user, password) else null)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(tr("Не удалось сохранить настройки подключения Navidrome. {0}", e.message.orEmpty()))
            }
            serverRefreshComplete(connection, catalog)
        } finally {
            pending?.takeUnless { it === server }?.close()
        }
    }

    internal fun restoreNavidrome() = serverAction {
        server?.takeIf { it.kind == ServerKind.SUBSONIC }?.let {
            refreshServer(it)
            return@serverAction
        }
        val login = withContext(disk) {
            navidromeSecret.read("navidrome")?.let { stored ->
                runCatching { Json.decodeFromString<NavidromeLogin>(stored) }.getOrNull()
            }
        } ?: throw IOException(tr("Подключись к Navidrome заново, чтобы сохранить пароль."))
        var pending: MusicServer? = null
        try {
            val connection = runInterruptible(Dispatchers.IO) {
                MusicServer.prepareSubsonic(login.url, login.user, login.password).also { pending = it }
            }
            val cached = withContext(Dispatchers.IO) { serverCatalogStore.read(connection.downloadNamespace) }
            if (cached != null) installServer(connection, cached)
            refreshServer(connection)
        } finally {
            pending?.takeUnless { it === server }?.close()
        }
    }

    private suspend fun saveNavidrome(login: NavidromeLogin?) {
        if (login == null && !ui.navidromeRemembered) return
        withContext(disk) {
            if (login == null) navidromeSecret.clear()
            else navidromeSecret.write("navidrome", Json.encodeToString(login))
        }
        mutable.update { it.copy(navidromeRemembered = login != null) }
        persistAsync()
    }

    private suspend fun installServer(connection: MusicServer, catalog: ServerCatalog) {
        val tracks = withContext(Dispatchers.IO) { connection.tracks(catalog) }
        closeServer()
        connection.playbackCache = playbackCache
        server = connection
        replaceRemote(connection, tracks, catalog.playlists)
        publishOffline()
    }

    fun disconnectServer() {
        scope.launch {
            serverJob?.cancelAndJoin()
            val forgetLogin = ui.navidromeRemembered
            serverAction {
                closeServer()
                mutable.update { it.copy(navidromeRemembered = false, serverNeedsLogin = false) }
                if (forgetLogin) persistAsync()
                try {
                    if (forgetLogin) withContext(disk) { navidromeSecret.clear() }
                } finally {
                    withContext(Dispatchers.IO) { serverCatalogStore.clear() }
                }
            }
        }
    }

    internal fun cancelServerSync() {
        serverJob?.cancel()
    }

    private suspend fun closeServer() {
        offlineWorker?.cancelAndJoin()
        val oldRemote = remote
        queue.remap { path ->
            val entry = oldRemote[path]
            if (entry == null) path else offlineFiles[entry.downloadKey]?.track?.path
        }
        val entry = ui.current?.path?.let(oldRemote::get)
        if (entry != null) {
            storeListening()
            val local = downloadedTrack(entry.downloadKey)
            val audio = engine.state.value.takeIf { it.source == ui.current?.path } ?: ui.audio
            val position = restoredPosition ?: audio.positionMs
            engine.stop()
            previousPosition = null
            if (local == null) {
                listeningMs = 0
                restoredPosition = null
                queue.remap { path -> path.takeUnless { it == offlineFiles[entry.downloadKey]?.track?.path } }
                mutable.update { it.copy(current = null, audio = AudioState(), section = null, lyrics = emptyList(), lyricsText = "", fileInfo = null) }
            } else {
                known[local.path] = local
                restoredPosition = position.takeUnless { audio.playing }
                mutable.update { it.copy(current = local, audio = audio.copy(source = local.path, positionMs = position)) }
                if (audio.playing) engine.play(local.path, position, ui.section)
                loadFileInfo(local)
            }
        }
        remote = emptyMap()
        remoteByKey = emptyMap()
        oldRemote.keys.forEach { known.remove(it) }
        server?.close()
        server = null
        liveCatalogConnection = null
        mutable.update { it.copy(serverLabel = null, serverKind = null, serverTracks = emptyList(), serverPlaylists = emptyList()) }
        publishOffline()
        libraryAction(false) {
            refreshCollections()
            refreshStats()
            refreshDailyMix()
        }
        rebuildQueue()
        persistAsync()
    }

    fun syncServer() = serverAction {
        val connection = server ?: return@serverAction
        refreshServer(connection)
        notify(tr("Серверная медиатека обновлена"))
    }

    private suspend fun refreshServer(connection: MusicServer) {
        val catalog = try {
            runInterruptible(Dispatchers.IO) { connection.catalog() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (liveCatalogConnection === connection) {
                liveCatalogConnection = null
                offlineWorker?.cancelAndJoin()
                publishOffline()
            }
            throw e
        }
        if (server === connection) {
            val tracks = withContext(Dispatchers.IO) { connection.tracks(catalog) }
            replaceRemote(connection, tracks, catalog.playlists)
        } else {
            installServer(connection, catalog)
        }
        serverRefreshComplete(connection, catalog)
    }

    private suspend fun serverRefreshComplete(connection: MusicServer, catalog: ServerCatalog) {
        liveCatalogConnection = connection
        if (connection.kind == ServerKind.SUBSONIC) {
            withContext(Dispatchers.IO) {
                try {
                    serverCatalogStore.write(catalog)
                } catch (_: IOException) {
                    // Catalog caching is optional when the local data directory cannot be written.
                }
            }
        }
        offlineFileLock.withLock {
            editOffline { it.saveCompletedCatalogPlaylists(connection.downloadNamespace) }
            publishOffline()
            syncAutoDownloadPlaylists()
            startOfflineQueue()
        }
    }

    private fun offlineFileAction(action: suspend () -> Unit) =
        libraryAction(false) { offlineFileLock.withLock { action() } }

    internal fun setServerDownloadFolder(folder: Path?) = offlineFileAction {
        val knownFolders = offline.pastFolders
        val selected = folder?.let {
            withContext(disk) {
                val base = it.toRealPath()
                require(Files.isDirectory(base) && Files.isWritable(base)) { tr("Папка загрузок недоступна.") }
                val directory = knownFolders.asSequence().map(Path::of).firstOrNull {
                    it.parent == base && availableDownloadRoot(it) && Files.isWritable(it)
                } ?: try {
                    Files.createDirectory(base.resolve("ToneShelf-Offline"))
                } catch (_: java.nio.file.FileAlreadyExistsException) {
                    Files.createTempDirectory(base, "ToneShelf-Offline-")
                }
                require(availableDownloadRoot(directory) && Files.isWritable(directory)) { tr("Папка загрузок недоступна.") }
                directory.toString()
            }
        }
        editOffline { data ->
            data.copy(folder = selected, pastFolders = data.pastFolders + listOfNotNull(selected),
                autoDownloadFavorites = selected != null && data.autoDownloadFavorites)
        }
        offlineWorker?.cancelAndJoin()
        refreshOfflineLibrary()
        syncAutoDownloadPlaylists()
        startOfflineQueue()
    }

    internal fun setAutoDownloadFavorites(enabled: Boolean) = libraryAction(false) {
        if (enabled) requireServerDownloadFolder()
        editOffline { it.copy(autoDownloadFavorites = enabled) }
    }

    private fun requireServerDownloadFolder() {
        check(offline.folder != null) { downloadFolderMessage(tr("Музыкальный сервер")) }
    }

    private fun downloadFolderMessage(source: String) =
        tr("Открой Настройки → Скачанное и офлайн → Папки загрузок и выбери папку в строке «{0}».", source)

    private fun availableDownloadRoot(root: Path): Boolean = runCatching {
        Files.isDirectory(root, java.nio.file.LinkOption.NOFOLLOW_LINKS) && root.toRealPath() == root
    }.getOrDefault(false)

    private fun downloadRoots(data: OfflineDownloads) =
        (data.pastFolders.map(Path::of) + legacyServerDownloads).filter(::availableDownloadRoot).toSet()

    internal fun serverDownloadKey(path: String): String? = remote[path]?.downloadKey

    fun download(track: Track) = offlineFileAction {
        requireServerDownloadFolder()
        val connection = server ?: return@offlineFileAction
        val entry = remote[track.path] ?: return@offlineFileAction
        editOffline { it.enqueue(listOf(entry.downloadRequest(connection))) }
        startOfflineQueue()
    }

    internal fun downloadServerCatalog() = offlineFileAction {
        if (cancelingCatalogDownload) return@offlineFileAction
        requireServerDownloadFolder()
        val connection = server ?: return@offlineFileAction
        val tracks = remote.values
        val keys = tracks.mapTo(linkedSetOf(), RemoteTrack::downloadKey)
        if (keys.isEmpty()) return@offlineFileAction
        val missing = tracks.filterNot { it.downloadKey in offlineFiles }
            .map { it.downloadRequest(connection).copy(catalogOnly = true) }
        editOffline { data ->
            data.enqueue(missing).copy(
                catalogDownloads = data.catalogDownloads + (connection.downloadNamespace to keys),
            ).saveCompletedCatalogPlaylists(connection.downloadNamespace)
        }
        startOfflineQueue()
    }

    internal fun cancelServerCatalogDownload() = offlineFileAction {
        val account = server?.downloadNamespace ?: return@offlineFileAction
        if (cancelingCatalogDownload || account !in offline.catalogDownloads) return@offlineFileAction
        cancelingCatalogDownload = true
        try {
            var canceled = emptySet<String>()
            editOffline { data ->
                val batch = data.catalogDownloads[account].orEmpty()
                canceled = data.queue.filter { it.key in batch && !data.isStandalone(it) && data.playlistOwners(it).isEmpty() }
                    .mapTo(hashSetOf(), DownloadRequest::key)
                data.copy(queue = data.queue.filterNot { it.key in canceled })
            }
            if (activeTransfer?.key in canceled) {
                offlineWorker?.cancelAndJoin()
                refreshOfflineLibrary()
            }
            editOffline { data ->
                data.saveCompletedCatalogPlaylists(account, finishing = true)
            }
            notify(tr("Массовая загрузка отменена. Скачанные треки сохранены."))
        } finally {
            cancelingCatalogDownload = false
            startOfflineQueue()
        }
    }

    private fun OfflineDownloads.saveCompletedCatalogPlaylists(account: String, finishing: Boolean = false): OfflineDownloads {
        val batch = catalogDownloads[account] ?: return this
        val files = offlineFiles
        val saved = playlists.associateByTo(linkedMapOf(), SavedServerPlaylist::id)
        val removed = hashSetOf<String>()
        for (playlist in ui.serverPlaylists) {
            val keys = playlist.downloadKeys
            if (playlist.unresolvedCount > 0 || keys.isEmpty() || keys.any { it !in batch || it !in files }) continue
            val current = SavedServerPlaylist(playlist.offlineId, playlist.name, keys)
            val previous = saved.put(playlist.offlineId, current) ?: continue
            if (previous != current) removed += (previous.keys - keys.toHashSet()).filter { hasRegisteredCopy(it) }
        }
        val finished = finishing || batch.all { it in files }
        val captured = if (finished) {
            batch.filter { hasRegisteredCopy(it) }.toSet() - saved.values.flatMap { it.keys }.toSet()
        } else emptySet()
        return copy(
            playlists = saved.values.toList(),
            singles = singles + removed + captured,
            catalogDownloads = if (finished) catalogDownloads - account else catalogDownloads,
        )
    }

    private fun OfflineDownloads.hasRegisteredCopy(key: String) =
        key in offlineFiles || metadata[key]?.roots?.isNotEmpty() == true

    internal fun downloadServerPlaylist(id: String) = offlineFileAction {
        requireServerDownloadFolder()
        val connection = server ?: return@offlineFileAction
        val playlist = ui.serverPlaylists.firstOrNull { it.id == id } ?: return@offlineFileAction
        check(playlist.unresolvedCount == 0) { tr("Некоторые треки плейлиста недоступны на сервере.") }
        editOffline { it.saveOfflinePlaylist(playlist, connection, retryMissing = true) }
        resumeAfterChangingQueue()
    }

    internal fun cancelServerPlaylistDownload(offlineId: String) = offlineFileAction {
        editOffline { it.removePlaylistRequests(offlineId) }
        resumeAfterChangingQueue()
    }

    internal fun setAutoDownloadPlaylist(id: String, enabled: Boolean) = offlineFileAction {
        if (enabled) requireServerDownloadFolder()
        editOffline { data ->
            data.copy(autoDownloadPlaylists = if (enabled) data.autoDownloadPlaylists + id else data.autoDownloadPlaylists - id)
        }
        if (enabled) syncAutoDownloadPlaylists()
    }

    private suspend fun syncAutoDownloadPlaylists() {
        val connection = server ?: return
        if (offline.folder == null || offline.autoDownloadPlaylists.isEmpty()) return
        editOffline { data ->
            ui.serverPlaylists.filter { it.offlineId in data.autoDownloadPlaylists }.fold(data) { queue, playlist ->
                queue.saveOfflinePlaylist(playlist, connection, retryMissing = false)
            }
        }
        resumeAfterChangingQueue()
    }

    private fun OfflineDownloads.saveOfflinePlaylist(
        playlist: ServerPlaylist, connection: MusicServer, retryMissing: Boolean,
    ): OfflineDownloads {
        if (playlist.unresolvedCount > 0) return this
        val items = playlist.tracks.mapNotNull { remote[it.path] }
        val previous = playlists.firstOrNull { it.id == playlist.offlineId }
        if (items.isEmpty() && previous == null) return this
        val saved = SavedServerPlaylist(playlist.offlineId, playlist.name, items.map(RemoteTrack::downloadKey))
        if (!retryMissing && previous == saved) return this
        val before = previous?.keys.orEmpty().toHashSet()
        val missing = items.filter {
            it.downloadKey !in offlineFiles && (retryMissing || it.downloadKey !in before)
        }.map { it.downloadRequest(connection) }
        val removed = before - saved.keys.toSet()
        return removePlaylistRequests(playlist.offlineId, removed).enqueue(missing, saved)
            .copy(singles = singles + removed.filter { hasRegisteredCopy(it) })
    }

    private fun RemoteTrack.downloadRequest(connection: MusicServer) =
        DownloadRequest(downloadKey, connection.downloadNamespace, title, artist)

    internal fun retryOfflineDownload(key: String) = libraryAction(false) {
        requireServerDownloadFolder()
        val account = liveCatalogConnection?.downloadNamespace ?: return@libraryAction
        editOffline { data -> data.copy(queue = data.queue.map {
            if (it.key == key && it.account == account) it.copy(failure = null) else it
        }) }
        startOfflineQueue()
    }

    internal fun retryFailedDownloads() = libraryAction(false) {
        requireServerDownloadFolder()
        val account = liveCatalogConnection?.downloadNamespace ?: return@libraryAction
        editOffline { data -> data.copy(queue = data.queue.map { if (it.account == account) it.copy(failure = null) else it }) }
        startOfflineQueue()
    }

    internal fun cancelStandaloneDownload(key: String) = offlineFileAction {
        editOffline { it.removeStandaloneRequest(key) }
        resumeAfterChangingQueue()
    }

    internal fun cancelOfflineDownload(key: String) = offlineFileAction {
        editOffline { data ->
            val saved = data.removeBatchKeys(setOf(key)).copy(queue = data.queue.filterNot { it.key == key })
            data.queue.firstOrNull { it.key == key }?.let { saved.saveCompletedCatalogPlaylists(it.account) } ?: saved
        }
        resumeAfterChangingQueue()
    }

    private suspend fun resumeAfterChangingQueue() {
        val active = activeTransfer
        if (active != null && offline.queue.none { it.key == active.key }) offlineWorker?.cancelAndJoin()
        startOfflineQueue()
    }

    internal fun removeOfflineTrack(track: Track) = libraryAction(false) {
        val key = remote[track.path]?.downloadKey
            ?: offlineFiles.entries.firstOrNull { it.value.track.path == track.path }?.key ?: return@libraryAction
        removeOfflineCopies({ setOf(key) }) { it }
    }

    internal fun removeOfflinePlaylist(id: String, confirmedKeys: Set<String>) = libraryAction(false) {
        val removed = removeOfflineCopies({ data ->
            val savedKeys = data.playlists.firstOrNull { it.id == id }?.keys.orEmpty()
            check(confirmedKeys.containsAll(savedKeys)) {
                tr("Состав загрузки изменился. Открой удаление ещё раз.")
            }
            val serverKeys = ui.serverPlaylists.firstOrNull { it.offlineId == id }?.downloadKeys.orEmpty()
            confirmedKeys.intersect(savedKeys + serverKeys)
        }) { data ->
            data.removePlaylistRequests(id).copy(
                autoDownloadPlaylists = data.autoDownloadPlaylists - id,
                playlists = data.playlists.filterNot { it.id == id },
            )
        }
        notify(tr("Удалено файлов · {0}", removed))
    }

    internal fun clearOfflineDownloads() = offlineFileAction {
        requireServerDownloadFolder()
        check(offlineStoreReadable) { tr("Не удалось прочитать очередь загрузок.") }
        val root = Path.of(checkNotNull(offline.folder))
        val account = server?.downloadNamespace
        clearingOfflineFolder = true
        try {
            check(withContext(disk) { availableDownloadRoot(root) }) { tr("Папка загрузок недоступна.") }
            offlineWorker?.cancelAndJoin()
            val data = offline
            val keys = data.singles + data.playlists.flatMap { it.keys } + data.queue.map { it.key } +
                data.catalogDownloads.values.flatten()
            withContext(disk) { deleteDownloadFiles(root, keys) }
            editOffline { updated ->
                val metadata = updated.metadata.mapValues { (_, track) ->
                    track.copy(roots = track.roots - root.toString())
                }
                if (account == null) updated.copy(metadata = metadata)
                else {
                    val retained = updated.catalogDownloads[account].orEmpty().filter { key ->
                        metadata[key]?.roots?.isNotEmpty() == true ||
                            offlineFiles[key]?.track?.path?.let(Path::of)?.parent?.let { it != root } == true
                    }
                    updated.copy(metadata = metadata, queue = updated.queue.filterNot { it.account == account },
                        catalogDownloads = updated.catalogDownloads - account, singles = updated.singles + retained)
                }
            }
        } finally {
            clearingOfflineFolder = false
            refreshOfflineLibrary()
            startOfflineQueue()
        }
    }

    private suspend fun removeOfflineCopies(
        removableKeys: (OfflineDownloads) -> Set<String>,
        update: (OfflineDownloads) -> OfflineDownloads,
    ) = offlineFileLock.withLock {
        check(offlineStoreReadable) { tr("Не удалось прочитать очередь загрузок.") }
        clearingOfflineFolder = true
        try {
            offlineWorker?.cancelAndJoin()
            val data = offline
            val keys = removableKeys(data)
            val removed = withContext(disk) {
                if (keys.isEmpty()) 0 else {
                    val roots = downloadRoots(data)
                    val unavailable = (data.pastFolders.map(Path::of) + legacyServerDownloads).toSet() - roots
                    val indexedInUnavailableRoot = unavailable.isNotEmpty() && library.tracks().any { track ->
                        val path = Path.of(track.path)
                        path.parent in unavailable && path.fileName.toString().substringBeforeLast('.') in keys
                    }
                    val recordedInUnavailableRoot = keys.any { key ->
                        data.metadata[key]?.roots.orEmpty().any { Path.of(it) in unavailable }
                    }
                    check(!indexedInUnavailableRoot && !recordedInUnavailableRoot) { tr("Папка загрузок недоступна.") }
                    roots.sumOf { deleteDownloadFiles(it, keys) }
                }
            }
            editOffline { current ->
                val updated = update(current.removeBatchKeys(keys))
                updated.copy(queue = updated.queue.filterNot { it.key in keys }, singles = updated.singles - keys,
                    metadata = updated.metadata - keys)
            }
            removed
        } finally {
            clearingOfflineFolder = false
            refreshOfflineLibrary()
            startOfflineQueue()
        }
    }

    private fun deleteDownloadFiles(root: Path, keys: Set<String>): Int {
        var removed = 0
        Files.newDirectoryStream(root).use { paths ->
            for (path in paths) {
                if (MusicServer.managedDownloadKey(path, requireComplete = false) in keys && Files.deleteIfExists(path)) {
                    removed++
                }
            }
        }
        return removed
    }

    private fun syncListeningSources(downloads: OfflineDownloads) {
        library.setServiceDownloads(downloads.standaloneFiles.filterValues { it.service != DownloadService.Soulseek }.keys)
    }

    private suspend fun editOffline(change: (OfflineDownloads) -> OfflineDownloads) {
        withContext(NonCancellable) {
            offlineLock.withLock {
                val next = change(offline)
                if (next != offline) {
                    check(offlineStoreReadable) { tr("Не удалось прочитать очередь загрузок.") }
                    withContext(disk) {
                        offlineStore.write(next)
                        if (next.standaloneFiles != offline.standaloneFiles) syncListeningSources(next)
                    }
                    offline = next
                    publishOffline()
                }
            }
        }
    }

    private fun startOfflineQueue() {
        if (clearingOfflineFolder || cancelingCatalogDownload) return
        val connection = liveCatalogConnection?.takeIf { it === server } ?: return
        val folder = offline.folder ?: return
        if (offlineWorker != null || offline.queue.none { it.account == connection.downloadNamespace && it.failure == null }) return
        val worker = scope.launch(start = CoroutineStart.LAZY) { drainOfflineQueue(connection, folder) }
        offlineWorker = worker
        worker.start()
    }

    private suspend fun drainOfflineQueue(connection: MusicServer, folder: String) {
        val directory = Path.of(folder)
        var filesChanged = false
        var savedCount = 0
        var completed = false
        var catalog = emptyMap<String, RemoteTrack>()
        var byKey = emptyMap<String, RemoteTrack>()
        var retryKey: String? = null
        var retries = 0
        try {
            while (server === connection && offline.folder == folder) {
                val request = offline.queue.firstOrNull { it.account == connection.downloadNamespace && it.failure == null } ?: break
                if (retryKey != request.key) {
                    retryKey = request.key
                    retries = 0
                }
                if (catalog !== remote) {
                    catalog = remote
                    byKey = catalog.values.associateBy(RemoteTrack::downloadKey)
                }
                val item = byKey[request.key]
                if (item == null) {
                    failOfflineDownload(request, tr("Трек больше не найден на сервере."))
                    continue
                }
                val transfer = OfflineTransfer(request.key, request.title, request.artist, true, false, 0, -1, null)
                activeTransfer = transfer
                publishOffline()
                try {
                    val file = runInterruptible(Dispatchers.IO) {
                        var lastUpdate = 0L
                        val existing = offlineFiles[request.key]?.track?.path?.let(Path::of)
                        if (existing != null && MusicServer.managedDownloadKey(existing) == request.key) return@runInterruptible existing
                        if (!availableDownloadRoot(directory) || !Files.isWritable(directory)) {
                            throw IOException(tr("Папка загрузок недоступна."))
                        }
                        connection.download(item, directory, quality = state.value.downloadQuality) { received, total ->
                            val now = System.nanoTime()
                            if (received == total || now - lastUpdate >= 100_000_000L) {
                                lastUpdate = now
                                activeTransfer = transfer.copy(received = received, total = total)
                                mutable.update { state ->
                                    state.copy(offlineTransfers = state.offlineTransfers.map {
                                        if (it.key == request.key) it.copy(received = received, total = total) else it
                                    })
                                }
                            }
                        }
                    }
                    filesChanged = true
                    val downloaded = withContext(disk) {
                        val indexed = library.readTrack(file)
                        val metadata = OfflineTrackMetadata(request.title, request.artist)
                        offlineFile(metadata.applyTo(indexed, request.key), file)
                    }
                    offlineFiles = offlineFiles + (request.key to downloaded)
                    savedCount++
                    editOffline { data ->
                        val roots = data.metadata[request.key]?.roots.orEmpty() + file.parent.toString()
                        val currentRequest = data.queue.firstOrNull { it.key == request.key }
                        data.copy(
                            queue = data.queue.filterNot { it.key == request.key },
                            singles = if (currentRequest?.let(data::isStandalone) == true) data.singles + request.key else data.singles,
                            metadata = data.metadata + (request.key to OfflineTrackMetadata(request.title, request.artist, roots)),
                        )
                            .saveCompletedCatalogPlaylists(connection.downloadNamespace)
                    }
                } catch (e: MusicServerUnavailable) {
                    currentCoroutineContext().ensureActive()
                    if (retries < 2) {
                        activeTransfer = transfer.copy(active = false, waiting = true)
                        publishOffline()
                        delay(1_000L * ++retries)
                    } else {
                        failOfflineDownload(request, e.message ?: tr("Не удалось скачать трек."))
                    }
                } catch (e: IOException) {
                    currentCoroutineContext().ensureActive()
                    failOfflineDownload(request, e.message ?: tr("Не удалось скачать трек."))
                } catch (_: IllegalArgumentException) {
                    currentCoroutineContext().ensureActive()
                    failOfflineDownload(request, tr("Не удалось открыть скачанный трек."))
                }
            }
            completed = true
            if (savedCount > 0) notify(tr("Доступно офлайн · {0} треков", savedCount))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            error(e.message ?: tr("Не удалось скачать трек."))
        } finally {
            activeTransfer = null
            try {
                if (filesChanged && !closed) withContext(NonCancellable) { refreshOfflineLibrary() }
            } catch (e: Exception) {
                error(e.message ?: tr("Не удалось открыть медиатеку."))
            } finally {
                offlineWorker = null
                publishOffline()
                if (completed) startOfflineQueue()
            }
        }
    }

    private suspend fun failOfflineDownload(request: DownloadRequest, message: String) {
        editOffline { data ->
            data.copy(queue = data.queue.map { if (it.key == request.key) it.copy(failure = message) else it })
        }
        currentCoroutineContext().ensureActive()
        if (offline.queue.any { it.key == request.key && it.failure == message }) error(message)
    }

    private suspend fun refreshOfflineLibrary(cleanOrphans: Boolean = false) {
        val data = offline
        withContext(disk) {
            for (root in downloadRoots(data)) {
                if (cleanOrphans && root != legacyServerDownloads) {
                    runCatching {
                        Files.newDirectoryStream(root, ".downloading-*.part").use { paths ->
                            paths.filter { Files.isRegularFile(it, java.nio.file.LinkOption.NOFOLLOW_LINKS) }
                                .forEach { Files.deleteIfExists(it) }
                        }
                    }
                }
                try {
                    library.scan(root)
                } catch (e: java.nio.file.NoSuchFileException) {
                    if (availableDownloadRoot(root)) throw e
                }
            }
        }
        refreshLibrary()
    }

    private fun offlineFile(track: Track, path: Path) =
        OfflineFile(track, Files.size(path), Files.getLastModifiedTime(path).toMillis())

    private fun publishOffline() {
        val files = offlineFiles
        val paths = files.values.mapTo(hashSetOf()) { it.track.path }
        remote.forEach { (path, item) -> if (item.downloadKey in files) paths += path }
        val downloadsByPlaylist = buildMap<String, MutableSet<String>> {
            for (request in offline.queue) {
                for (id in offline.playlistOwners(request)) getOrPut(id) { hashSetOf() }.add(request.key)
            }
        }
        val collections = offline.playlists.mapNotNull { list ->
            val tracks = list.keys.mapNotNull { files[it]?.track }
            if (tracks.isEmpty() && downloadsByPlaylist[list.id].isNullOrEmpty()) return@mapNotNull null
            OfflinePlaylist(list.id, list.name, tracks, list.keys)
        }
        val active = activeTransfer
        val transfers = offline.queue.map { request ->
            if (active != null && request.key == active.key && request.failure == null) active else
                OfflineTransfer(request.key, request.title, request.artist, false,
                    request.account != liveCatalogConnection?.downloadNamespace || offline.folder == null, 0, -1, request.failure,
                    retryable = request.failure != null && request.account == liveCatalogConnection?.downloadNamespace && offline.folder != null)
        }
        val pending = offline.queue.filter { it.failure == null }
        val queuedKeys = pending.mapTo(hashSetOf(), DownloadRequest::key)
        val standaloneKeys = pending.filter(offline::isStandalone).mapTo(hashSetOf(), DownloadRequest::key)
        val queuedPaths = remote.filterValues { it.downloadKey in queuedKeys }.keys
        val standalonePaths = remote.filterValues { it.downloadKey in standaloneKeys }.keys
        val catalog = offline.catalogDownloads[server?.downloadNamespace]?.let { keys ->
            OfflineCatalogDownload(keys, keys.count { it in files })
        }
        mutable.update {
            it.copy(offlineFiles = files.values.toList(), offlinePlaylists = collections, downloadsByPlaylist = downloadsByPlaylist,
                offlineTransfers = transfers, downloadedPaths = paths, downloadedServerKeys = files.keys, offlineFolder = offline.folder,
                offlineAutoDownloadFavorites = offline.autoDownloadFavorites, queuedDownloadPaths = queuedPaths,
                queuedStandaloneDownloadPaths = standalonePaths,
                offlineCatalogDownload = catalog, autoDownloadPlaylists = offline.autoDownloadPlaylists)
        }
    }

    private fun replaceRemote(connection: MusicServer, tracks: List<RemoteTrack>, lists: List<RemotePlaylist>) {
        val previous = remote.keys
        remote = tracks.associateBy(RemoteTrack::streamUrl)
        remoteByKey = tracks.associateBy(RemoteTrack::downloadKey)
        val dropped = previous - remote.keys - setOfNotNull(ui.current?.path)
        dropped.forEach { known.remove(it) }
        queue.removeAll { it in dropped }
        val results = tracks.map {
            Track(it.streamUrl, it.title, it.artist, it.album, it.durationMs, it.genre, it.disc, it.number)
        }
        results.forEach { known[it.path] = it }
        val byId = tracks.indices.associate { tracks[it].id to results[it] }
        val playlists = lists.map { list ->
            val entries = list.trackIds.mapNotNull(byId::get)
            ServerPlaylist(list.id, list.name, entries, "${connection.downloadNamespace}:${list.id}",
                entries.map { remote.getValue(it.path).downloadKey }, unresolvedCount = list.trackIds.size - entries.size)
        }
        mutable.update { state ->
            state.copy(
                serverKind = connection.kind,
                serverLabel = if (connection.kind == ServerKind.SUBSONIC) "Navidrome / Subsonic" else "Jellyfin",
                serverTracks = results,
                serverPlaylists = playlists,
                artworkRevision = state.artworkRevision + 1,
            )
        }
        libraryAction(false) {
            withContext(disk) { library.rememberServerTracks(tracks.map { it.localKey }) }
            refreshCollections()
            refreshStats()
            refreshDailyMix()
        }
        rebuildQueue()
    }

    internal fun showAlreadyOpenNotice() = notify(tr("ToneShelf уже открыт."))
    fun dismissError() = mutable.update { it.copy(error = null, notice = null) }
    private fun error(message: String) = mutable.update { it.copy(error = message) }
    private fun notify(message: String) = mutable.update { it.copy(notice = message) }

    private fun libraryAction(showBusy: Boolean = true, action: suspend () -> Unit) {
        scope.launch {
            if (showBusy) {
                activeLibraryActions++
                mutable.update { it.copy(busy = true) }
            }
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(e.message ?: tr("Не удалось выполнить операцию с библиотекой."))
            } finally {
                if (showBusy && --activeLibraryActions == 0) mutable.update { it.copy(busy = false) }
            }
        }
    }

    private var activeLibraryActions = 0

    internal fun retryServerSync() {
        val action = retryServerAction ?: return
        serverAction(action)
    }

    private fun serverAction(action: suspend () -> Unit) {
        if (ui.serverBusy || serverJob?.isActive == true) return
        serverJob = scope.launch {
            retryServerAction = null
            mutable.update { it.copy(serverBusy = true, serverSyncError = null) }
            try {
                action()
                mutable.update { it.copy(serverNeedsLogin = false) }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val needsLogin = e is MusicServerAuthenticationExpired || ui.serverNeedsLogin
                if (!needsLogin) retryServerAction = action
                mutable.update {
                    it.copy(serverNeedsLogin = needsLogin,
                        serverSyncError = e.message ?: tr("Не удалось подключиться к серверу."))
                }
            } finally {
                mutable.update { it.copy(serverBusy = false) }
            }
        }
    }

    private suspend fun refreshLibrary() {
        val data = offline
        val downloadNames = standaloneFilenameTracks
        val (tracks, folders, groups) = withContext(disk) {
            val roots = downloadRoots(data)
            val managed = data.singles + data.playlists.flatMap { it.keys } + data.queue.map { it.key } +
                data.catalogDownloads.values.flatten()
            val files = linkedMapOf<String, OfflineFile>()
            val catalog = library.tracks().map { tags ->
                val fallback = downloadNames[tags.path]
                val track = if (fallback == null) tags else tags.copy(
                    title = tags.title.takeUnless { it == Path.of(tags.path).nameWithoutExtension } ?: fallback.title,
                    artist = tags.artist.ifBlank { fallback.artist },
                )
                val path = Path.of(track.path)
                if (path.parent !in roots) return@map track
                val key = MusicServer.managedDownloadKey(path) ?: return@map track
                if (path.parent != legacyServerDownloads && key !in managed) return@map track
                val named = data.metadata[key]?.applyTo(track, key) ?: track
                runCatching { offlineFile(named, path) }.getOrNull()?.let { files[key] = it }
                named
            }
            offlineFiles = files
            val hidden = ui.shelf.hidden
            val visible = if (hidden.isEmpty()) catalog else catalog.filterNot { it.path in hidden }
            Triple(visible, library.folders().filterNot { Path.of(it) in roots }, groupLibrary(visible))
        }
        val old = ui.tracks.mapTo(HashSet(), Track::path)
        val newOfflineFiles = offlineFiles.values.any { it.track.path !in old }
        val newPaths = tracks.mapTo(HashSet(), Track::path)
        val removed = old - newPaths - external.keys - setOfNotNull(ui.current?.path)
        removed.forEach { known.remove(it) }
        queue.removeAll { it in removed }
        tracks.forEach { known[it.path] = it }
        known.putAll(external.filterKeys { path -> path !in newPaths })
        libraryGroups = groups
        mutable.update {
            it.copy(tracks = tracks, folders = folders, current = it.current?.let { current -> known[current.path] ?: current },
                artworkRevision = it.artworkRevision + if (newOfflineFiles) 1 else 0)
        }
        publishOffline()
        refreshCollections()
        val artworkKeys = withContext(disk) { library.artistArtworkKeys() }
        mutable.update { it.copy(customArtistArtworkKeys = artworkKeys) }
        if (ready) {
            refreshStats()
            refreshDailyMix()
        }
        rebuildQueue()
    }

    private fun resolveListeningTrack(track: Track): Track? {
        if (isVkStream(track.path) && track.path !in vkPlayingMatches) return null
        if (!track.path.startsWith(SERVER_TRACK_PREFIX)) return track
        val key = track.path.removePrefix(SERVER_TRACK_PREFIX)
        val url = remoteByKey[key]?.streamUrl
        return url?.let(known::get) ?: downloadedTrack(key)
    }

    private suspend fun rankedDailyMix(state: PlayerState, catalog: DailyMixCatalog, day: LocalDate): List<Track> {
        val since = day.minusDays(89).atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val history = withContext(disk) { library.listeningStats(since) }
        val stats = listeningStatsFor(history) { track -> catalog.representative(track) }
        val favorites = state.favoriteTracks.map { catalog.representative(it).path }.toSet() + state.favorites
        val recent = state.recentTracks.map(catalog::representative)
        return withContext(Dispatchers.Default) { dailyMix(catalog.tracks, favorites, stats, recent, day) }
    }

    private suspend fun refreshDailyMix() {
        val day = LocalDate.now()
        val state = ui
        val catalog = withContext(Dispatchers.Default) { state.dailyMixCatalog }
        if (state.tracks !== ui.tracks || state.navidromeTracks !== ui.navidromeTracks) return
        if (dailyMixDate != day) savedAiMixPaths = emptyList()
        if (savedAiMixPaths.isNotEmpty()) {
            val available = (state.tracks + state.navidromeTracks).associateBy { playlistEntry(it.path) }
            val existing = savedAiMixPaths.mapNotNull(available::get).map(catalog::representative).distinctBy(Track::path)
            if (existing.isNotEmpty()) {
                dailyMixLibrary = catalog.tracks
                if (existing != state.dailyMix || !state.dailyMixFromAi) {
                    mutable.update { it.copy(dailyMix = existing, dailyMixFromAi = true) }
                }
                return
            }
        }
        if (dailyMixDate == day && dailyMixLibrary == catalog.tracks) return
        val snapshot = savedAiMixPaths
        val mix = rankedDailyMix(state, catalog, day)
        if (state.tracks == ui.tracks && state.navidromeTracks == ui.navidromeTracks &&
            LocalDate.now() == day && savedAiMixPaths == snapshot) {
            dailyMixDate = day
            dailyMixLibrary = catalog.tracks
            mutable.update { it.copy(dailyMix = mix, dailyMixFromAi = false) }
        }
    }

    private suspend fun refreshCollections() {
        val selected = ui.selectedPlaylist
        val (favorites, playlists) = withContext(disk) {
            library.favorites() to library.playlists()
        }
        val tracks = selected?.let { tracksInPlaylist(it) }.orEmpty()
        mutable.update {
            val identities = favorites.mapTo(hashSetOf(), ::playlistEntry)
            val available = (it.tracks + it.serverTracks).filter { track -> playlistEntry(track.path) in identities }
            it.copy(favorites = favorites + available.map(Track::path), favoriteTracks = available.distinctBy { track -> playlistEntry(track.path) }
                    .inCustomOrder(it.shelf.liked, Track::path),
                playlists = playlists.inCustomOrder(it.shelf.playlists) { list -> list.id.toString() }, playlistTracks = if (selected == it.selectedPlaylist) tracks else it.playlistTracks)
        }
    }

    private fun listeningRepresentative(track: Track): Track {
        val identity = playlistEntry(track.path)
        return resolveListeningTrack(if (identity == track.path) track else track.copy(path = identity)) ?: track
    }

    private fun listeningStatsFor(rows: List<TrackStats>, select: (Track) -> Track = { it }): List<TrackStats> =
        rows.groupBy { select(listeningRepresentative(it.track)).path }.values.map { group ->
            val representative = select(listeningRepresentative(group.first().track))
            TrackStats(representative, group.sumOf(TrackStats::listenedMs), group.sumOf(TrackStats::playCount))
        }.sortedByDescending(TrackStats::listenedMs)

    private suspend fun refreshStats() {
        val since = if (statsDays == 0) 0L else LocalDate.now().minusDays((statsDays - 1).coerceAtLeast(0).toLong())
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val range = statsDays
        val (stats, days, recent) = withContext(disk) {
            cachedJournal.clear()
            val shared = linkedListens().byListeningDay().filter { it.atMs >= since }
            val all = library.listeningStats(since) + shared.map { TrackStats(it.track, it.listenedMs, if (it.counted) 1 else 0) }
            val days = (library.listeningDays(since) + shared.map { ListeningDay(it.date, it.listenedMs, if (it.counted) 1 else 0) })
                .groupBy { it.date }.map { (date, rows) -> ListeningDay(date, rows.sumOf { it.listenedMs }, rows.sumOf { it.plays }) }
                .sortedBy { it.date }
            Triple(all, days, library.recentTracks())
        }
        if (statsDays == range) mutable.update {
            it.copy(stats = listeningStatsFor(stats), listeningDays = days, statsPeriodDays = range,
                recentTracks = recent.map(::listeningRepresentative).mapNotNull(::resolveListeningTrack)
                    .filterNot { track -> track.path in it.shelf.hidden }.distinctBy(Track::path))
        }
    }

    internal suspend fun inspectCollection(state: PlayerState, progress: (Int, Int) -> Unit) =
        withContext(Dispatchers.IO) {
            val paths = library.personalAdditions().keys - state.offlineFiles.map { it.track.path }.toSet()
            val roots = state.folders.map { Path.of(it) }
            val saved = library.savedLocalPaths() + state.moments.map { it.path }
            val retained = paths.filter { path ->
                !path.startsWith(SERVER_TRACK_PREFIX) && (path in saved ||
                    runCatching { Path.of(path) }.getOrNull()?.let { file -> roots.any(file::startsWith) } == true)
            }
            pixelplayer.desktop.library.checkCollection(state.tracks.filter { it.path in paths },
                retained + saved.filter { it !in paths && !it.startsWith("pixelplayer:") && "://" !in it }, progress)
        }

    internal fun setSmartRules(rules: List<pixelplayer.desktop.library.SmartRule>) {
        mutable.update { state -> state.copy(smartRules = rules.filter { it.valid() }.distinctBy { it.name.lowercase() }) }
        persistAsync()
    }

    internal suspend fun smartCollection(state: PlayerState): pixelplayer.desktop.library.SmartCollection {
        val sources = remote
        val files = offlineFiles
        val history = listeningJournal()
        return withContext(disk) {
            val catalog = linkedMapOf<String, Track>()
            val local = files.entries.associate { it.value.track.path to "$SERVER_TRACK_PREFIX${it.key}" }
            for (song in state.tracks) catalog[local[song.path] ?: song.path] = song
            for (song in state.serverTracks) {
                sources[song.path]?.let { catalog.putIfAbsent(it.localKey, song) }
            }
            val added = library.personalAdditions()
            val missing = catalog.keys.filter { it.startsWith(SERVER_TRACK_PREFIX) && it !in added }
            if (missing.isNotEmpty()) library.rememberServerTracks(missing)
            pixelplayer.desktop.library.SmartCollection(catalog, if (missing.isEmpty()) added else library.personalAdditions(),
                state.favorites, history)
        }
    }

    private fun linkedListens(): List<Listen> {
        val events = importedListens(links.platform.root)
        if (events.isEmpty()) return emptyList()
        val byPath = ui.tracks.associateBy { it.path }
        return events.mapNotNull { (path, e) ->
            val track = byPath[path] ?: return@mapNotNull null
            if (servicePath(path) || savedVkPath(path) || path in offline.standaloneFiles || ui.standaloneDownloads.any { it.file.track.path == path } ||
                !verifiedListen(java.io.File(path), e.hash)) return@mapNotNull null
            Listen(track, e.start, e.length, e.counted, e.skip, source = e.source, device = e.device)
        }
    }

    internal suspend fun listeningJournal(): ListeningJournal {
        val albums = libraryGroups.albumByPath
        return withContext(disk) {
            cachedJournal.get()?.takeIf { it.today == LocalDate.now() }
                ?: ListeningJournal((library.listeningHistory() + linkedListens()).sortedBy { it.atMs }, libraryAlbums = albums).also {
                    cachedJournal = java.lang.ref.SoftReference(it)
                }
        }
    }

    internal fun replayHistory(tracks: List<Track>, from: Int = 0) = libraryAction(false) {
        val selection = tracks.drop(from)
        if (selection.isEmpty()) return@libraryAction
        val saved = withContext(disk) {
            selection.asSequence().map(Track::path).distinct()
                .filterNot { it.isNetworkAudio() || it.startsWith("pixelplayer:") }
                .filter { runCatching { Files.isRegularFile(Path.of(it)) }.getOrDefault(false) }.toSet()
        }
        val resolved = selection.mapNotNull { item ->
            when {
                item.path.startsWith(SERVER_TRACK_PREFIX) -> resolveListeningTrack(item)
                item.path in saved || item.path in remote -> item
                else -> null
            }
        }
        if (resolved.isEmpty()) return@libraryAction error(tr("Треки из истории сейчас недоступны."))
        startQueue(resolved.first(), resolved, shuffle = false, occurrence = 0)
        if (resolved.size < selection.size) notify(tr("Недоступных треков пропущено · {0}", selection.size - resolved.size))
    }

    private data class ListeningSample(val track: Track, val elapsed: Long, val qualified: Boolean, val atMs: Long)

    private fun rememberPosition(completed: Boolean = false) {
        val track = ui.current ?: return
        if (ui.shelf.resume == "off" || links.takesPlayback || servicePath(track.path) || track.path.isNetworkAudio()) return
        val position = if (completed) null else org.toneshelf.library.resumablePosition(duration(track), restoredPosition ?: ui.audio.positionMs)
        bookmarks.remove(track.path)
        if (position != null) bookmarks[track.path] = position
        if (bookmarks.size > 256) bookmarks.remove(bookmarks.keys.first())
    }

    private fun takeListening(completed: Boolean): ListeningSample? {
        rememberPosition(completed)
        val track = ui.current ?: return null
        sampleListening()
        val elapsed = listeningMs
        listeningMs = 0
        val threshold = minOf(30_000L, (duration(track) / 2).takeIf { it > 0 } ?: 30_000L)
        if (elapsed < 500) return null
        // Only personal servers have a stable library key. No service links enter history.
        val path = playlistEntry(track.path)
        if (path.isNetworkAudio()) return null
        return ListeningSample(track.copy(path = path), elapsed, completed || elapsed >= threshold, listeningStartedAt)
    }

    private fun sampleListening() {
        val now = System.nanoTime()
        val elapsed = (now - previousTick) / 1_000_000
        previousTick = now
        val audio = engine.state.value
        val position = audio.positionMs.takeIf { audio.source != null && audio.source == ui.current?.path }
        val before = previousPosition
        previousPosition = position
        if (position == null || before == null || elapsed !in 1..1_500) return
        val played = (position - before).let { delta ->
            val section = ui.section
            if (delta < 0L && section != null && audio.playing) delta + section.endMs - section.startMs else delta
        }
        if (played in 1..((elapsed * ui.speed).toLong() + 200)) {
            if (listeningMs == 0L) listeningStartedAt = System.currentTimeMillis() - played
            listeningMs += if (ui.speed == 1f) played else minOf(elapsed, (played / ui.speed).toLong())
        }
    }

    private fun storeListening(completed: Boolean = false, skipped: Boolean = false) {
        val sample = takeListening(completed) ?: return
        libraryAction(false) {
            withContext(disk) { recordListening(sample, skipped) }
            refreshStats()
        }
    }

    private fun recordListening(sample: ListeningSample, skipped: Boolean = false) {
        val (track, elapsed, qualified, atMs) = sample
        library.recordListening(track.path, elapsed, qualified, atMs, skipped, track)
    }

    internal fun setPlaybackCacheEnabled(enabled: Boolean) = libraryAction(false) {
        withContext(disk) { playbackCache.configure(enabled, playbackCacheStatus.value.limit) }
        persistAsync()
    }

    internal fun setPlaybackCacheLimit(limit: Long) = libraryAction(false) {
        withContext(disk) { playbackCache.configure(playbackCacheStatus.value.enabled, limit) }
        persistAsync()
    }

    internal fun clearPlaybackCache() = libraryAction(false) {
        withContext(disk) { playbackCache.clear() }
    }

    private suspend fun applyPreferences(prefs: Preferences) {
        withContext(disk) { playbackCache.configure(prefs.playbackCacheEnabled, prefs.playbackCacheLimit) }
        useAppLanguage(prefs.language)
        val proxy = prefs.onlineServiceProxy?.let(OnlineServiceProxy::parse)
        configuredProxy = proxy?.let {
            val login = prefs.onlineServiceProxyUsername
            val password = if (login.isEmpty()) "" else withContext(disk) {
                runCatching { proxySecret.read("${it.uri}|$login") }.getOrNull().orEmpty()
            }
            it.withCredentials(login, password)
        }
        val proxyError = if (prefs.useOnlineServiceProxy && proxySecret is LinuxSecret &&
            configuredProxy?.credentials?.password?.isEmpty() == true) SecretStorageUnavailable().message else null
        val restoredMix = if (prefs.dailyMixDay == LocalDate.now().toString()) {
            val catalog = ui.tracks.associateBy(Track::path)
            prefs.dailyMixPaths.distinct().take(30).mapNotNull(catalog::get)
        } else emptyList()
        savedAiMixPaths = if (prefs.dailyMixFromAi && prefs.dailyMixDay == LocalDate.now().toString()) {
            prefs.dailyMixPaths.distinct().take(30)
        } else emptyList()
        val hasMix = restoredMix.isNotEmpty()
        dailyMixDate = if (hasMix || savedAiMixPaths.isNotEmpty()) LocalDate.now() else null
        dailyMixLibrary = if (hasMix) ui.tracks else null
        queue.clear()
        lyricsOffsets.clear()
        bookmarks.clear()
        bookmarks.putAll(prefs.bookmarks)
        prefs.lyricsOffsets.forEach { (key, value) -> lyricsOffsets[key] = value.coerceIn(-30_000L, 30_000L) }
        val track = prefs.track?.let(known::get)
        val position = if (prefs.playback.rememberPosition) {
            prefs.positionMs.coerceIn(0, track?.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
        } else 0
        restoredPosition = track?.let { position }
        mutable.update {
            it.copy(
                shelf = prefs.shelf, activePlaylist = prefs.activePlaylist, speed = 1f, undoEffects = null, dark = prefs.theme, repeat = prefs.repeat, shuffle = prefs.shuffle, current = track,
                audio = AudioState(source = track?.path, durationMs = track?.durationMs ?: 0L, positionMs = position),
                lyricsOnline = prefs.lyricsOnline, lyricsText = "", lyrics = emptyList(),
                artistArtworkOnline = prefs.artistArtworkOnline,
                artistPhotoSource = prefs.artistPhotoSource,
                artworkRevision = it.artworkRevision + if (it.artistArtworkOnline != prefs.artistArtworkOnline ||
                    it.artistPhotoSource != prefs.artistPhotoSource) 1 else 0,
                appearance = prefs.appearance.normalized(), playback = prefs.playback.normalized(),
                desktop = prefs.desktop.normalized(), presenting = false, lyricWindow = false,
                moments = prefs.moments.filter { it.valid() }.distinctBy { it.path to it.atMs }, section = null,
                smartRules = prefs.smartRules.filter { it.valid() }.distinctBy { it.name.lowercase() },
                styles = prefs.styles.filter { preset -> validStyleName(preset.name) }.map(PlayerStyle::normalized)
                    .distinctBy { preset -> preset.name.lowercase() },
                downloadQuality = prefs.downloadQuality,
                libraryBrowsing = prefs.libraryBrowsing,
                language = prefs.language,
                artistHeroViews = prefs.artistHeroViews,
                notifyUpdatesAtStartup = prefs.notifyUpdatesAtStartup,
                lyricsProviders = prefs.lyricsProviders,
                soulseekUsername = prefs.soulseekUsername,
                soulseekSearch = prefs.soulseekSearch && prefs.soulseekUsername != null,
                soulseekDownloadFolder = prefs.soulseekDownloadFolder?.takeIf(String::isNotBlank),
                jioSaavnSearch = prefs.jioSaavnSearch,
                jioSaavnSearchArtwork = prefs.jioSaavnSearchArtwork,
                searchScale = prefs.searchScale.takeIf(Float::isFinite)?.coerceIn(.85f, 1.55f) ?: 1.15f,
                jioSaavnDownloadFolder = prefs.jioSaavnDownloadFolder?.takeIf(String::isNotBlank),
                vkDownloadFolder = prefs.vkDownloadFolder?.takeIf(String::isNotBlank),
                yandexRefreshSeconds = prefs.yandexRefreshSeconds.coerceIn(0, MAX_LIBRARY_REFRESH_SECONDS),
                vkRefreshSeconds = prefs.vkRefreshSeconds.coerceIn(0, MAX_LIBRARY_REFRESH_SECONDS),
                onlineServiceProxy = proxy?.uri?.toString(),
                onlineServiceProxyUsername = configuredProxy?.credentials?.username.orEmpty(),
                onlineServiceProxyRevision = it.onlineServiceProxyRevision + 1,
                useOnlineServiceProxy = prefs.useOnlineServiceProxy && proxy != null,
                error = proxyError ?: it.error,
                aiSettings = (prefs.aiSettings ?: AiSettings(connections = mapOf(
                    AiProvider.OPENAI to AiConnection(prefs.openAiUrl, prefs.openAiModel),
                ))).normalized(),
                dailyMix = restoredMix,
                dailyMixFromAi = hasMix && prefs.dailyMixFromAi,
                lyricsOffsetMs = track?.let { lyricsOffsets[lyricsSource(it).path] } ?: 0L, fileInfo = null,
            )
        }
        if (track != null) {
            val valid = prefs.queue.indices.filter { prefs.queue[it] in known }
            fun indices(set: Set<Int>) = if (set.isEmpty()) emptySet() else valid.indices.filterTo(hashSetOf()) { valid[it] in set }
            queue.restore(track.path, valid.map(prefs.queue::get), prefs.shuffle,
                indices(prefs.manualQueue), indices(prefs.automaticQueue), indices(prefs.lastQueue), prefs.currentSource)
            loadLyrics(track)
            loadFileInfo(track)
        }
        engine.fadeInMs = prefs.shelf.fadeIn.coerceIn(0, 3000)
        engine.fadeOutMs = prefs.shelf.fadeOut.coerceIn(0, 3000)
        engine.setOutputDevice(prefs.outputDeviceId)
        engine.setExclusiveOutput(prefs.exclusiveAudioOutput)
        setCrossfade(prefs.crossfadeMs)
        val effects = AudioEffectsSettings(prefs.equalizer, prefs.bands, prefs.bassEnabled, prefs.bass,
            prefs.spaceEnabled, prefs.space, prefs.loudnessEnabled, prefs.loudness)
        engine.configureProfiles(prefs.separateSound, prefs.deviceSounds,
            pixelplayer.desktop.audio.DeviceSound(prefs.volume.takeIf { it.isFinite() } ?: 0.8f, effects))
        mutable.update { it.copy(separateSound = prefs.separateSound, volume = engine.sound.value.volume,
            effects = engine.sound.value.effects) }
        applyPlaylistEffects()
        rebuildQueue()
    }

    private fun localQueuePath(path: String): String? = if (path.isNetworkAudio()) {
        remote[path]?.downloadKey?.let { offlineFiles[it]?.track?.path }
    } else path

    private fun snapshot(): Preferences {
        val state = ui
        val cache = playbackCacheStatus.value
        val current = state.current?.path?.let(::localQueuePath)
        val fx = state.effects
        return Preferences(
            state.dark, state.volume, state.shuffle, state.repeat, current,
            savedQueue.paths,
            if (current == null || !state.playback.rememberPosition) 0 else restoredPosition ?: state.audio.positionMs,
            state.crossfadeMs, state.lyricsOnline, fx.equalizerEnabled, fx.bandLevelsDb,
            fx.bassBoostEnabled, fx.bassBoostStrength, fx.virtualizerEnabled, fx.virtualizerStrength,
            fx.loudnessEnabled, fx.loudnessGainMb,
            state.artistArtworkOnline,
            state.appearance, state.playback,
            lyricsOffsets.toMap(),
            state.libraryBrowsing,
            outputDeviceId = audioOutputs.value.preferredId,
        exclusiveAudioOutput = audioOutputs.value.exclusiveRequested,
            separateSound = state.separateSound,
            deviceSounds = engine.profiles,
            language = state.language,
            artistHeroViews = state.artistHeroViews,
            notifyUpdatesAtStartup = state.notifyUpdatesAtStartup,
            lyricsProviders = state.lyricsProviders,
            openAiUrl = state.aiSettings.connections[AiProvider.OPENAI]?.url.orEmpty(),
            openAiModel = state.aiSettings.connections[AiProvider.OPENAI]?.model.orEmpty(),
            aiSettings = state.aiSettings,
            dailyMixDay = dailyMixDate?.toString(),
            dailyMixPaths = savedAiMixPaths.ifEmpty { state.dailyMix.map(Track::path) },
            dailyMixFromAi = savedAiMixPaths.isNotEmpty() || state.dailyMixFromAi,
            artistPhotoSource = state.artistPhotoSource,
            soulseekUsername = state.soulseekUsername,
            soulseekSearch = state.soulseekSearch,
            soulseekDownloadFolder = state.soulseekDownloadFolder,
            jioSaavnSearch = state.jioSaavnSearch,
            jioSaavnSearchArtwork = state.jioSaavnSearchArtwork,
            searchScale = state.searchScale,
            jioSaavnDownloadFolder = state.jioSaavnDownloadFolder,
            vkDownloadFolder = state.vkDownloadFolder,
            yandexRefreshSeconds = state.yandexRefreshSeconds,
            vkRefreshSeconds = state.vkRefreshSeconds,
            onlineServiceProxy = state.onlineServiceProxy,
            onlineServiceProxyUsername = state.onlineServiceProxyUsername,
            useOnlineServiceProxy = state.useOnlineServiceProxy,
            navidromeRemembered = state.navidromeRemembered,
            playbackCacheEnabled = cache.enabled,
            playbackCacheLimit = cache.limit,
            downloadQuality = state.downloadQuality,
            styles = state.styles,
            desktop = state.desktop,
            moments = state.moments,
            smartRules = state.smartRules,
            shelf = state.shelf, activePlaylist = state.activePlaylist, bookmarks = bookmarks.toMap(),
            currentSource = queue.currentSource,
            manualQueue = savedQueue.manual, automaticQueue = savedQueue.automatic, lastQueue = savedQueue.last,
        )
    }

    private fun persistAsync() {
        val prefs = snapshot()
        if (lastSave == prefs) return
        lastSave = prefs
        libraryAction(false) {
            try {
                withContext(disk) { storage.write(prefs) }
            } catch (e: Exception) {
                if (lastSave == prefs) lastSave = null
                throw e
            }
        }
    }

    override fun close() {
        if (closed) return
        closed = true
        links.close()
        val lastListening = takeListening(completed = false)
        scope.cancel()
        engine.close()
        yandexBuffer.close()
        if (jioSaavnService.isInitialized()) jioSaavn.close()
        vkProxy?.close()
        if (vkMusicAccount != null) VkWebLoginWindow.close()
        server?.close()
        if (ready) runCatching { storage.write(snapshot()) }
        runCatching {
            lastListening?.let { recordListening(it) }
            if (ready) library.close()
        }
    }
}

@Serializable
private class NavidromeLogin(val url: String, val user: String, val password: String)

internal data class YandexWaveState(
    val tracks: List<YandexTrack> = emptyList(),
    val loading: Boolean = false,
    val error: YandexFailure? = null,
)

internal data class SoulseekTransfer(val match: SoulseekMatch, val received: Long?)
internal data class JioSaavnTransfer(val match: JioSaavnMatch, val progress: Float? = null)
internal data class VkDownloadTransfer(val track: VkTrack, val progress: Float? = null) {
    val id get() = track.downloadId
}

internal object ArtworkFetch {
    private val client = java.net.http.HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(5)).build()

    fun read(url: String): ByteArray? {
        val request = java.net.http.HttpRequest.newBuilder(java.net.URI.create(url))
            .timeout(java.time.Duration.ofSeconds(10)).build()
        val response = client.send(request, java.net.http.HttpResponse.BodyHandlers.ofInputStream())
        return response.body().use { body ->
            if (response.statusCode() != 200) null
            else body.readNBytes(8_000_001).takeIf { it.size <= 8_000_000 }
        }
    }
}
