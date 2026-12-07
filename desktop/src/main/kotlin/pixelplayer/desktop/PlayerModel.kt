package pixelplayer.desktop

import pixelplayer.desktop.i18n.tr

import pixelplayer.desktop.i18n.AppLanguage
import pixelplayer.desktop.i18n.useAppLanguage

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import pixelplayer.desktop.audio.AudioEffectsSettings
import pixelplayer.desktop.audio.AudioEngine
import pixelplayer.desktop.audio.AudioEvent
import pixelplayer.desktop.audio.AudioState
import pixelplayer.desktop.library.MusicLibrary
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.TrackEdits
import pixelplayer.desktop.library.parseLyrics
import pixelplayer.desktop.library.probeFileInfo
import pixelplayer.desktop.library.MAX_ARTWORK_BYTES
import pixelplayer.desktop.ui.prepareArtistImage
import pixelplayer.desktop.online.MusicServer
import pixelplayer.desktop.online.MusicBrainz
import pixelplayer.desktop.online.MusicBrainzMatch
import pixelplayer.desktop.online.DeezerArtistArt
import pixelplayer.desktop.online.OnlineLyrics
import pixelplayer.desktop.online.LyricsSearchResult
import pixelplayer.desktop.online.RemoteTrack
import pixelplayer.desktop.online.ServerKind
import java.nio.file.Files
import java.nio.file.Path
import java.time.LocalDate
import java.time.ZoneId

class PlayerModel(private val dataDir: Path, initialInput: Path? = null) : AutoCloseable {
    private val job = SupervisorJob()
    private val scope = CoroutineScope(job + Dispatchers.Swing)
    private val disk = Dispatchers.IO.limitedParallelism(1)
    private val library by lazy { MusicLibrary(dataDir) }
    private val storage = PreferencesStore(dataDir.resolve("preferences.json"))
    private val engine = AudioEngine()
    val audioOutputs = engine.audioOutputs
    private val queue = PlaybackQueue<String>()
    private val mutable = MutableStateFlow(PlayerState())
    val state = mutable.asStateFlow()
    private val startupComplete = MutableStateFlow(false)
    val startupReady = startupComplete.asStateFlow()
    private val ui get() = mutable.value
    private val known = mutableMapOf<String, Track>()
    private val external = mutableMapOf<String, Track>()
    private var server: MusicServer? = null
    private var remote = emptyMap<String, RemoteTrack>()
    private var statsDays = 30
    private var restoredPosition: Long? = null
    private val lyricsOffsets = mutableMapOf<String, Long>()
    private var fileInfoJob: kotlinx.coroutines.Job? = null
    private var listeningMs = 0L
    private var previousTick = System.nanoTime()
    private var previousPosition: Long? = null
    private var lastSave: Preferences? = null
    private var ready = false
    private var closed = false

    init {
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
                }
            }
        }
        scope.launch {
            engine.events.collect { event ->
                when (event) {
                    is AudioEvent.Ended -> if (ui.current?.path == event.source) nextTrack(true)
                    is AudioEvent.Failed -> if (ui.current?.path == event.source) {
                        error(tr("Не удалось воспроизвести «{0}». {1}", ui.current?.title, event.message))
                        mutable.update { it.copy(audio = it.audio.copy(playing = false)) }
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
                refreshLibrary()
                val prefs = withContext(disk) { storage.read() }
                applyPreferences(prefs)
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
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(e.message ?: tr("Не удалось открыть медиатеку."))
            } finally {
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
    }

    fun play(track: Track, context: List<Track> = emptyList()) {
        if (ui.current?.path == track.path && context.isEmpty()) {
            togglePlayback()
            return
        }
        (context + track).forEach { known[it.path] = it }
        storeListening()
        queue.start(track.path, context.map(Track::path), ui.shuffle)
        startKnown(track.path)
    }

    fun togglePlayback() {
        val track = ui.current ?: return ui.tracks.firstOrNull()?.let { play(it, ui.tracks) } ?: Unit
        when {
            ui.audio.playing -> engine.pause()
            restoredPosition != null -> {
                engine.play(track.path, restoredPosition ?: 0L)
                restoredPosition = null
            }
            engine.state.value.source == track.path && engine.state.value.positionMs < duration(track) -> engine.resume()
            else -> engine.play(track.path)
        }
        rebuildQueue()
    }

    fun next() = nextTrack(false)

    private fun nextTrack(automatic: Boolean) {
        if (!automatic && queue.peek(ui.repeat) == null) return
        storeListening(completed = automatic)
        val next = queue.advance(ui.repeat, automatic)
        if (next != null) {
            startKnown(next)
        } else if (automatic) {
            val at = duration(ui.current)
            restoredPosition = 0
            mutable.update { it.copy(audio = it.audio.copy(positionMs = at, playing = false)) }
            rebuildQueue()
        }
    }

    fun previous() {
        if (ui.audio.positionMs > 3_000) {
            seek(0)
            return
        }
        val previous = queue.back() ?: return seek(0)
        storeListening()
        startKnown(previous)
    }

    fun seek(ms: Long) {
        val track = ui.current ?: return
        val position = ms.coerceIn(0, duration(track).takeIf { it > 0 } ?: Long.MAX_VALUE)
        sampleListening()
        previousPosition = null
        if (restoredPosition != null || engine.state.value.source != track.path) {
            restoredPosition = position
            mutable.update { it.copy(audio = it.audio.copy(positionMs = position)) }
        } else {
            engine.seek(position)
        }
    }

    fun setAudioOutput(id: String?) {
        engine.setOutputDevice(id)
        if (ready) persistAsync()
    }

    fun setVolume(value: Float) {
        val volume = value.coerceIn(0f, 1f)
        engine.setVolume(volume)
        mutable.update { it.copy(volume = volume) }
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
        if (ui.current == null) return play(track)
        known[track.path] = track
        queue.insertNext(track.path)
        rebuildQueue()
    }

    fun enqueue(track: Track) {
        if (ui.current == null) return play(track)
        known[track.path] = track
        queue.append(track.path)
        rebuildQueue()
    }

    fun playFromQueue(id: Long) {
        val path = queue.playOccurrence(id) ?: return
        storeListening()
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

    private fun startKnown(path: String, transitioned: Boolean = false) {
        val track = known[path] ?: return
        restoredPosition = null
        previousTick = System.nanoTime()
        previousPosition = null
        val audio = if (transitioned) engine.state.value else AudioState(source = path, durationMs = track.durationMs)
        val offset = lyricsOffsets[lyricsSource(track).path] ?: 0L
        mutable.update {
            it.copy(current = track, audio = audio, lyrics = emptyList(), lyricsText = "", lyricsOffsetMs = offset, fileInfo = null)
        }
        if (!transitioned) engine.play(path)
        rebuildQueue()
        loadLyrics(track)
        loadFileInfo(track)
    }

    private fun loadFileInfo(track: Track) {
        fileInfoJob?.cancel()
        if (track.path in remote) return
        fileInfoJob = scope.launch {
            val info = withContext(Dispatchers.IO) { runCatching { probeFileInfo(Path.of(track.path)) }.getOrNull() }
            if (ui.current?.path == track.path) mutable.update { it.copy(fileInfo = info) }
        }
    }

    fun setLyricsOffset(track: Track, offsetMs: Long) {
        val path = lyricsSource(track).path
        val value = offsetMs.coerceIn(-30_000L, 30_000L)
        if (value == 0L) lyricsOffsets.remove(path) else lyricsOffsets[path] = value
        if (ui.current?.path == track.path) mutable.update { it.copy(lyricsOffsetMs = value) }
    }

    private fun rebuildQueue() {
        mutable.update {
            it.copy(queue = queue.entries.mapNotNull { item -> known[item.track]?.let { track -> QueueEntry(item.id, track) } })
        }
        engine.setNext(queue.peek(ui.repeat, automatic = true))
    }

    private fun duration(track: Track?): Long = ui.audio.durationMs.takeIf { it > 0 } ?: track?.durationMs ?: 0

    fun addFolder(path: Path) = libraryAction {
        val result = withContext(disk) { library.scan(path) }
        refreshLibrary()
        notify(if (result.warnings.isEmpty()) tr("Треков в папке: {0}", result.trackCount)
            else tr("Треков в папке: {0} · замечаний: {1}", result.trackCount, result.warnings.size))
    }

    fun rescan() = libraryAction {
        withContext(disk) { library.rescan() }
        refreshLibrary()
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
        withContext(disk) { library.setFavorite(track.path, track.path !in ui.favorites) }
        refreshCollections()
    }

    fun selectPlaylist(id: Long?) {
        mutable.update { it.copy(selectedPlaylist = id, playlistTracks = emptyList()) }
        libraryAction { refreshCollections() }
    }

    fun createPlaylist(name: String) = libraryAction {
        val id = withContext(disk) { library.createPlaylist(name) }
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
        withContext(disk) { library.addToPlaylist(id, track.path) }
        refreshCollections()
    }

    fun removeFromPlaylist(id: Long, track: Track) = libraryAction {
        withContext(disk) { library.removeFromPlaylist(id, track.path) }
        refreshCollections()
    }

    fun importPlaylist(path: Path) = libraryAction {
        val result = withContext(disk) { library.importPlaylist(path) }
        mutable.update { it.copy(selectedPlaylist = result.id) }
        refreshLibrary()
        notify(tr("Импортировано: {0} · пропущено: {1}", result.imported, result.skipped))
    }

    fun exportPlaylist(id: Long, path: Path) = libraryAction {
        withContext(disk) { library.exportPlaylist(id, path) }
        notify(tr("Плейлист сохранён"))
    }

    suspend fun artwork(track: Track): ByteArray? {
        val remoteTrack = remote[track.path]
        return withContext(Dispatchers.IO) {
            try {
                if (remoteTrack == null) library.artwork(track)
                else remoteTrack.artworkUrl?.let(ArtworkFetch::read)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun artistArtwork(name: String): ByteArray? {
        if (!ui.artistArtworkOnline || name.isBlank()) return null
        return withContext(Dispatchers.IO) {
            try {
                DeezerArtistArt.lookup(name, dataDir.resolve("artist-art"))?.let(Files::readAllBytes)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
        }
    }

    suspend fun manualArtistArtwork(key: String): ByteArray? = withContext(disk) { library.manualArtistArtwork(key) }

    fun setArtistArtwork(key: String, image: Path?) = libraryAction {
        val keys = withContext(disk) {
            val bytes = image?.let { path ->
                require(Files.size(path) in 1..MAX_ARTWORK_BYTES.toLong()) { tr("Выбери изображение размером до 10 МБ.") }
                prepareArtistImage(Files.readAllBytes(path))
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

    private fun loadLyrics(track: Track) = libraryAction(false) {
        val source = lyricsSource(track)
        val text = withContext(disk) { library.lyrics(source) }.orEmpty()
        if (ui.current?.path == track.path) showLyrics(text)
    }

    private fun lyricsSource(track: Track): Track =
        remote[track.path]?.let { track.copy(path = it.localKey) } ?: track

    private fun showLyrics(text: String) {
        mutable.update { it.copy(lyricsText = text, lyrics = parseLyrics(text)) }
    }

    fun updateTags(track: Track, changes: TrackEdits) = libraryAction {
        val updated = withContext(disk) { library.updateTags(track, changes) }
        if (track.path in external) external[track.path] = updated
        known[updated.path] = updated
        refreshLibrary()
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
        dismissMetadataMatches()
        notify(tr("Идентификаторы MusicBrainz сохранены"))
    }

    fun dismissMetadataMatches() {
        metadataRequest++
        mutable.update { it.copy(metadataMatches = null) }
    }

    fun setTheme(dark: Boolean?) = mutable.update { it.copy(dark = dark) }

    fun setAppearance(value: AppearanceSettings) = mutable.update { it.copy(appearance = value.normalized()) }
    fun setLanguage(value: AppLanguage) {
        useAppLanguage(value)
        mutable.update { it.copy(language = value, error = null, notice = null) }
        persistAsync()
    }

    fun setPlayback(value: PlaybackSettings) = mutable.update { it.copy(playback = value.normalized()) }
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

    fun setLyricsOnline(enabled: Boolean) = mutable.update { it.copy(lyricsOnline = enabled) }
    fun setArtistArtworkOnline(enabled: Boolean) = mutable.update { it.copy(artistArtworkOnline = enabled) }
    fun setNotifyUpdatesAtStartup(enabled: Boolean) = mutable.update { it.copy(notifyUpdatesAtStartup = enabled) }

    internal fun setArtistHeroView(artistKey: String, view: ArtistHeroView) {
        mutable.update { state ->
            val views = state.artistHeroViews
            state.copy(artistHeroViews = if (view == ArtistHeroView()) views - artistKey else views + (artistKey to view))
        }
    }

    fun setEffects(settings: AudioEffectsSettings) {
        engine.setEffects(settings)
        mutable.update { it.copy(effects = settings) }
    }

    suspend fun searchLyrics(title: String, artist: String): List<LyricsSearchResult> {
        check(ui.lyricsOnline) { tr("Включи поиск текстов через LRCLIB в настройках.") }
        return runInterruptible(Dispatchers.IO) { OnlineLyrics.search(title, artist) }
    }

    suspend fun canEmbedLyrics(track: Track): Boolean =
        track.path !in remote && withContext(disk) { library.canEmbedLyrics(track) }

    suspend fun storeSearchedLyrics(track: Track, text: String, embed: Boolean) {
        val source = lyricsSource(track)
        withContext(disk) {
            if (embed) {
                library.embedLyrics(track, text)
                library.saveLyrics(source, null)
            } else {
                library.saveLyrics(source, text)
            }
        }
        if (ui.current?.path == track.path) showLyrics(text)
        notify(if (embed) tr("Текст записан в аудиофайл") else tr("Текст сохранён в плеере"))
    }

    fun reloadStats(days: Int) = libraryAction(false) {
        statsDays = days
        refreshStats()
    }

    fun backup(path: Path) = libraryAction {
        val prefs = snapshot()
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
        refreshLibrary()
        applyPreferences(prefs)
        persistAsync()
        notify(tr("Резервная копия восстановлена"))
    }

    fun connectServer(kind: ServerKind, baseUrl: String, user: String, password: String) = serverAction {
        val connection = withContext(Dispatchers.IO) { MusicServer.connect(kind, baseUrl, user, password) }
        val tracks = try {
            withContext(Dispatchers.IO) { connection.tracks() }
        } catch (e: Exception) {
            connection.close()
            throw e
        }
        disconnectServer()
        server = connection
        replaceRemote(tracks)
        mutable.update { it.copy(serverLabel = if (kind == ServerKind.SUBSONIC) "Navidrome / Subsonic" else "Jellyfin") }
    }

    fun disconnectServer() {
        val paths = remote.keys
        if (ui.current?.path in paths) {
            engine.stop()
            listeningMs = 0
            queue.clear()
            mutable.update { it.copy(current = null, audio = AudioState(), lyrics = emptyList(), lyricsText = "") }
        } else queue.removeAll { it in paths }
        remote = emptyMap()
        paths.forEach { known.remove(it) }
        server?.close()
        server = null
        mutable.update { it.copy(serverLabel = null, serverTracks = emptyList()) }
        rebuildQueue()
    }

    fun syncServer() = serverAction {
        val connection = server ?: return@serverAction
        val tracks = withContext(Dispatchers.IO) { connection.tracks() }
        if (server === connection) replaceRemote(tracks)
    }

    fun download(track: Track) = serverAction {
        val connection = server ?: return@serverAction
        val item = remote[track.path] ?: return@serverAction
        val directory = dataDir.resolve("downloads")
        withContext(Dispatchers.IO) { connection.download(item, directory) }
        withContext(disk) { library.scan(directory) }
        refreshLibrary()
        notify(tr("Трек добавлен в локальную библиотеку"))
    }

    private fun replaceRemote(tracks: List<RemoteTrack>) {
        val previous = remote.keys
        remote = tracks.associateBy(RemoteTrack::streamUrl)
        val dropped = previous - remote.keys - setOfNotNull(ui.current?.path)
        dropped.forEach { known.remove(it) }
        queue.removeAll { it in dropped }
        val results = tracks.map {
            Track(it.streamUrl, it.title, it.artist, it.album, it.durationMs, it.genre, it.disc, it.number)
        }
        results.forEach { known[it.path] = it }
        mutable.update { it.copy(serverTracks = results) }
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

    private fun serverAction(action: suspend () -> Unit) {
        scope.launch {
            if (ui.serverBusy) return@launch
            mutable.update { it.copy(serverBusy = true) }
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error(e.message ?: tr("Не удалось подключиться к серверу."))
            } finally {
                mutable.update { it.copy(serverBusy = false) }
            }
        }
    }

    private suspend fun refreshLibrary() {
        val (tracks, folders) = withContext(disk) { library.tracks() to library.folders() }
        val old = ui.tracks.mapTo(HashSet(), Track::path)
        val removed = old - tracks.mapTo(HashSet(), Track::path) - external.keys - setOfNotNull(ui.current?.path)
        removed.forEach { known.remove(it) }
        queue.removeAll { it in removed }
        tracks.forEach { known[it.path] = it }
        known.putAll(external.filterKeys { path -> tracks.none { it.path == path } })
        mutable.update { it.copy(tracks = tracks, folders = folders, current = it.current?.let { current -> known[current.path] ?: current }) }
        refreshCollections()
        val artworkKeys = withContext(disk) { library.artistArtworkKeys() }
        mutable.update { it.copy(customArtistArtworkKeys = artworkKeys) }
        refreshStats()
        rebuildQueue()
    }

    private suspend fun refreshCollections() {
        val selected = ui.selectedPlaylist
        val (favorites, playlists, tracks) = withContext(disk) {
            Triple(library.favorites(), library.playlists(), selected?.let(library::playlistTracks).orEmpty())
        }
        mutable.update {
            it.copy(favorites = favorites, playlists = playlists, playlistTracks = if (selected == it.selectedPlaylist) tracks else it.playlistTracks)
        }
    }

    private suspend fun refreshStats() {
        val since = if (statsDays == 0) 0L else LocalDate.now().minusDays((statsDays - 1).coerceAtLeast(0).toLong())
            .atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
        val range = statsDays
        val (stats, days, recent) = withContext(disk) {
            Triple(library.listeningStats(since), library.listeningDays(since), library.recentTracks())
        }
        if (statsDays == range) mutable.update {
            it.copy(stats = stats, listeningDays = days, statsPeriodDays = range, recentTracks = recent)
        }
    }

    private fun takeListening(completed: Boolean): Triple<String, Long, Boolean>? {
        val track = ui.current ?: return null
        sampleListening()
        val elapsed = listeningMs
        listeningMs = 0
        val threshold = minOf(30_000L, (duration(track) / 2).takeIf { it > 0 } ?: 30_000L)
        if (elapsed < 500 || track.path in remote) return null
        return Triple(track.path, elapsed, completed || elapsed >= threshold)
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
        val played = position - before
        if (played in 1..(elapsed + 200)) listeningMs += played
    }

    private fun storeListening(completed: Boolean = false) {
        val (path, elapsed, qualified) = takeListening(completed) ?: return
        libraryAction(false) {
            withContext(disk) { library.recordListening(path, elapsed, qualified) }
            refreshStats()
        }
    }

    private fun applyPreferences(prefs: Preferences) {
        useAppLanguage(prefs.language)
        queue.clear()
        lyricsOffsets.clear()
        prefs.lyricsOffsets.forEach { (key, value) -> lyricsOffsets[key] = value.coerceIn(-30_000L, 30_000L) }
        val track = prefs.track?.let(known::get)
        val position = if (prefs.playback.rememberPosition) {
            prefs.positionMs.coerceIn(0, track?.durationMs?.takeIf { it > 0 } ?: Long.MAX_VALUE)
        } else 0
        restoredPosition = track?.let { position }
        mutable.update {
            it.copy(
                dark = prefs.theme, repeat = prefs.repeat, shuffle = prefs.shuffle, current = track,
                audio = AudioState(source = track?.path, durationMs = track?.durationMs ?: 0L, positionMs = position),
                lyricsOnline = prefs.lyricsOnline, lyricsText = "", lyrics = emptyList(),
                artistArtworkOnline = prefs.artistArtworkOnline,
                appearance = prefs.appearance.normalized(), playback = prefs.playback.normalized(),
                libraryBrowsing = prefs.libraryBrowsing,
                language = prefs.language,
                artistHeroViews = prefs.artistHeroViews,
                notifyUpdatesAtStartup = prefs.notifyUpdatesAtStartup,
                lyricsOffsetMs = track?.let { lyricsOffsets[lyricsSource(it).path] } ?: 0L, fileInfo = null,
            )
        }
        if (track != null) {
            queue.restore(track.path, prefs.queue.filter { it in known }, prefs.shuffle)
            loadLyrics(track)
            loadFileInfo(track)
        }
        engine.setOutputDevice(prefs.outputDeviceId)
        setVolume(prefs.volume.takeIf { it.isFinite() } ?: 0.8f)
        setCrossfade(prefs.crossfadeMs)
        setEffects(
            AudioEffectsSettings(
                prefs.equalizer, List(10) { prefs.bands.getOrElse(it) { 0 }.coerceIn(-15, 15) },
                prefs.bassEnabled, prefs.bass.coerceIn(0, 1000), prefs.spaceEnabled, prefs.space.coerceIn(0, 1000),
                prefs.loudnessEnabled, prefs.loudness.coerceIn(0, 1000),
            )
        )
        rebuildQueue()
    }

    private fun snapshot(): Preferences {
        val state = ui
        val current = state.current?.path?.takeUnless { it in remote }
        val fx = state.effects
        return Preferences(
            state.dark, state.volume, state.shuffle, state.repeat, current,
            queue.upcoming.filterNot { it in remote },
            if (current == null || !state.playback.rememberPosition) 0 else restoredPosition ?: state.audio.positionMs,
            state.crossfadeMs, state.lyricsOnline, fx.equalizerEnabled, fx.bandLevelsDb,
            fx.bassBoostEnabled, fx.bassBoostStrength, fx.virtualizerEnabled, fx.virtualizerStrength,
            fx.loudnessEnabled, fx.loudnessGainMb,
            state.artistArtworkOnline,
            state.appearance, state.playback,
            lyricsOffsets.toMap(),
            state.libraryBrowsing,
            outputDeviceId = audioOutputs.value.preferredId,
            language = state.language,
            artistHeroViews = state.artistHeroViews,
            notifyUpdatesAtStartup = state.notifyUpdatesAtStartup,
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
        val lastListening = takeListening(completed = false)
        scope.cancel()
        engine.close()
        server?.close()
        if (ready) runCatching { storage.write(snapshot()) }
        runCatching {
            lastListening?.let { (path, ms, count) -> library.recordListening(path, ms, count) }
            if (ready) library.close()
        }
    }
}

private object ArtworkFetch {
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
