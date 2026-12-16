package com.lostf1sh.pixelplayeross.presentation.viewmodel

import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.media.AudioMetadataReader
import com.lostf1sh.pixelplayeross.data.media.SongMetadataEditor
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.LyricsSourcePreference
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.LyricsSearchResult
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import com.lostf1sh.pixelplayeross.data.repository.NoLyricsFoundException
import com.lostf1sh.pixelplayeross.utils.LyricsImportSecurity
import com.lostf1sh.pixelplayeross.utils.LyricsImportValidationResult
import com.lostf1sh.pixelplayeross.utils.LyricsUtils
import com.lostf1sh.pixelplayeross.utils.ValidatedLyricsImport
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.collections.immutable.toImmutableList

/**
 * Callback interface for lyrics loading results.
 * Used to update StablePlayerState in PlayerViewModel.
 */
interface LyricsLoadCallback {
    fun onLoadingStarted(songId: String)
    fun onLyricsLoaded(songId: String, lyrics: Lyrics?)
}

/**
 * Manages lyrics loading, search state, and sync offset.
 * Extracted from PlayerViewModel to improve modularity.
 */
@Singleton
class LyricsStateHolder @Inject constructor(
    private val musicRepository: MusicRepository,
    private val userPreferencesRepository: UserPreferencesRepository,
    private val songMetadataEditor: SongMetadataEditor
) {
    private var scope: CoroutineScope? = null
    private var loadingJob: Job? = null
    private var syncedOnlySearch = false
    /** The scope [loadingJob] runs in. */
    private var loadingScope: CoroutineScope? = null
    /** The automatic load [loadingJob] is running, so a handover can restart it. */
    private var pendingLoad: Pair<Song, LyricsSourcePreference>? = null
    private var loadCallback: LyricsLoadCallback? = null
    private val owners = OwnerStack<Pair<CoroutineScope, LyricsLoadCallback>> { it.first }

    private val _currentSongSyncOffset = MutableStateFlow(0)
    val currentSongSyncOffset: StateFlow<Int> = _currentSongSyncOffset.asStateFlow()

    private val _searchUiState = MutableStateFlow<LyricsSearchUiState>(LyricsSearchUiState.Idle)
    val searchUiState: StateFlow<LyricsSearchUiState> = _searchUiState.asStateFlow()

    private val _songUpdates = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Song, Lyrics?>>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val songUpdates = _songUpdates.asSharedFlow()

    private val _fileRequests = kotlinx.coroutines.flow.MutableSharedFlow<Pair<Song, String>>()
    val fileRequests = _fileRequests.asSharedFlow()
    private val _fileMessages = kotlinx.coroutines.flow.MutableSharedFlow<Int>(extraBufferCapacity = 1)
    val fileMessages = _fileMessages.asSharedFlow()
    private val _messageEvents = kotlinx.coroutines.flow.MutableSharedFlow<String>(
        extraBufferCapacity = 1,
        onBufferOverflow = kotlinx.coroutines.channels.BufferOverflow.DROP_OLDEST
    )
    val messageEvents = _messageEvents.asSharedFlow()

    /**
     * Initialize with coroutine scope and callback from ViewModel.
     */
    fun initialize(
        coroutineScope: CoroutineScope,
        callback: LyricsLoadCallback,
        stablePlayerState: StateFlow<com.lostf1sh.pixelplayeross.presentation.viewmodel.StablePlayerState>
    ) {
        owners.push(coroutineScope to callback)
        scope = coroutineScope
        loadCallback = callback

        coroutineScope.launch {
            stablePlayerState
                .map { it.currentSong?.id }
                .distinctUntilChanged()
                .collect { songId ->
                    if (songId != null) {
                        updateSyncOffsetForSong(songId)
                    }
                }
        }
    }

    /**
     * Load lyrics for a song.
     * @param song The song to load lyrics for
     * @param sourcePreference The preferred source for lyrics
     */
    fun loadLyricsForSong(song: Song, sourcePreference: LyricsSourcePreference) {
        loadingJob?.cancel()
        val targetSongId = song.id
        val request = song to sourcePreference
        pendingLoad = request
        loadingScope = scope

        loadingJob = scope?.launch {
            loadCallback?.onLoadingStarted(targetSongId)

            val fetchedLyrics = try {
                withContext(Dispatchers.IO) {
                    musicRepository.getLyrics(
                        song = song,
                        sourcePreference = sourcePreference
                    )
                }
            } catch (cancellation: CancellationException) {
                throw cancellation
            } catch (_: Exception) {
                null
            }

            if (pendingLoad === request) pendingLoad = null
            loadCallback?.onLyricsLoaded(targetSongId, fetchedLyrics)
            if (fetchedLyrics?.areFromRemote == true && song.id.toLongOrNull()?.let { it > 0 } == true &&
                userPreferencesRepository.writeLyricsToAudio.first()
            ) {
                val synced = fetchedLyrics.synced
                val raw = if (!synced.isNullOrEmpty()) {
                    LyricsUtils.toEnhancedLrc(synced, includeWordTimings = synced.any { !it.words.isNullOrEmpty() })
                } else fetchedLyrics.plain.orEmpty().joinToString("\n")
                if (raw.isNotBlank()) writeToFileWithAccess(song, raw)
            }
        }
    }

    /**
     * Cancel any ongoing lyrics loading.
     */
    fun cancelLoading() {
        loadingJob?.cancel()
        pendingLoad = null
    }

    /**
     * Set sync offset for a song.
     */
    fun setSyncOffset(songId: String, offsetMs: Int) {
        scope?.launch {
            userPreferencesRepository.setLyricsSyncOffset(songId, offsetMs)
            _currentSongSyncOffset.value = offsetMs
        }
    }

    /**
     * Update sync offset from song ID (called when song changes).
     */
    suspend fun updateSyncOffsetForSong(songId: String) {
        val offset = userPreferencesRepository.getLyricsSyncOffset(songId)
        _currentSongSyncOffset.value = offset
    }

    /**
     * Reset the lyrics search state to idle.
     */
    fun resetSearchState() {
        syncedOnlySearch = false
        val state = _searchUiState.value
        if (state is LyricsSearchUiState.Loading || (state is LyricsSearchUiState.PickResult && state.isSearching)) {
            cancelLoading()
        }
        _searchUiState.value = LyricsSearchUiState.Idle
    }

    /**
     * Fetch lyrics for the given song, respecting the user's source preference.
     */
    fun fetchLyricsForSong(
        song: Song,
        forcePickResults: Boolean,
        sourcePreference: LyricsSourcePreference,
        writeToFile: Boolean = false,
        contextHelper: (Int) -> String
    ) {
        syncedOnlySearch = false
        loadingJob?.cancel()
        pendingLoad = null
        loadingScope = scope
        loadingJob = scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Loading

            if (!forcePickResults) {
                val storedLyrics = withContext(Dispatchers.IO) {
                    musicRepository.getStoredLyrics(song)
                }
                if (storedLyrics != null) {
                    val (lyrics, rawLyrics) = storedLyrics
                    _searchUiState.value = LyricsSearchUiState.Success(lyrics)
                    _songUpdates.emit(song.withPersistedLyrics(rawLyrics, refreshedAlbumArtUri = null) to lyrics)
                    if (writeToFile) saveToFile(song, rawLyrics)
                    _messageEvents.emit(contextHelper(R.string.lyrics_already_available))
                    return@launch
                }
            }

            val localSourceChecks: List<suspend () -> Pair<String, Int>?> = when (sourcePreference) {
                LyricsSourcePreference.API_FIRST -> emptyList()
                LyricsSourcePreference.EMBEDDED_FIRST -> listOf(
                    { readEmbeddedLyricsFromFile(song)?.let { it to R.string.lyrics_embedded_already_available } },
                    { readLocalLyricsFile(song)?.let { it to R.string.local_lrc_already_available } }
                )
                LyricsSourcePreference.LOCAL_FIRST -> listOf(
                    { readLocalLyricsFile(song)?.let { it to R.string.local_lrc_already_available } },
                    { readEmbeddedLyricsFromFile(song)?.let { it to R.string.lyrics_embedded_already_available } }
                )
            }

            if (!forcePickResults) for (sourceCheck in localSourceChecks) {
                val result = withContext(Dispatchers.IO) { sourceCheck() }
                if (result != null) {
                    val (rawLyrics, messageResId) = result
                    val parsed = LyricsUtils.parseLyrics(rawLyrics)
                    if (hasValidLyrics(parsed)) {
                        val lyrics = parsed.copy(areFromRemote = false)
                        _searchUiState.value = LyricsSearchUiState.Success(lyrics)

                        val songId = song.id.toLongOrNull()
                        if (songId != null) {
                            musicRepository.updateLyrics(songId, rawLyrics)
                        }

                        _songUpdates.emit(song.copy(lyrics = rawLyrics) to lyrics)
                        if (writeToFile && messageResId == R.string.local_lrc_already_available) saveToFile(song, rawLyrics)
                        _messageEvents.emit(contextHelper(messageResId))
                        return@launch
                    }
                }
            }

            val severalProviders = userPreferencesRepository.onlineLyricsProvidersFlow.first().size > 1
            if (forcePickResults || severalProviders) {
                musicRepository.searchRemoteLyrics(song, ::publishPartialResults)
                    .onSuccess { (query, results) ->
                        _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList())
                    }
                    .onFailure { error ->
                        handleError(error)
                    }
            } else {
                musicRepository.getLyricsFromRemote(song)
                    .onSuccess { (lyrics, rawLyrics) ->
                        _searchUiState.value = LyricsSearchUiState.Success(lyrics)
                        if (writeToFile) saveToFile(song, rawLyrics)
                        val updatedSong = song.withPersistedLyrics(rawLyrics, null)
                        _songUpdates.emit(updatedSong to lyrics)
                    }
                    .onFailure { error ->
                        if (error is NoLyricsFoundException) {
                            musicRepository.searchRemoteLyrics(song, ::publishPartialResults)
                                .onSuccess { (query, results) ->
                                    _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList())
                                }
                                .onFailure { searchError -> handleError(searchError) }
                        } else {
                            handleError(error)
                        }
                    }
            }
        }
    }

    fun findSyncedLyrics(song: Song) {
        syncedOnlySearch = true
        startLyricsSearch(syncedOnly = true) { onPartial ->
            musicRepository.searchRemoteLyrics(song, onPartial)
        }
    }

    fun searchLyricsManually(title: String, artist: String?) {
        if (title.isBlank()) return
        startLyricsSearch(syncedOnlySearch) { onPartial ->
            musicRepository.searchRemoteLyricsByQuery(title, artist, onPartial)
        }
    }

    private fun startLyricsSearch(
        syncedOnly: Boolean,
        search: suspend ((String, List<LyricsSearchResult>) -> Unit) -> Result<Pair<String, List<LyricsSearchResult>>>,
    ) {
        fun eligible(results: List<LyricsSearchResult>): List<LyricsSearchResult> =
            if (syncedOnly) results.filter(LyricsSearchResult::hasSyncedLyrics) else results

        loadingJob?.cancel()
        pendingLoad = null
        loadingScope = scope
        loadingJob = scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Loading
            search { query, results ->
                val matches = eligible(results)
                if (matches.isNotEmpty()) publishPartialResults(query, matches)
            }.onSuccess { (query, results) ->
                val matches = eligible(results)
                _searchUiState.value = if (matches.isEmpty()) LyricsSearchUiState.NotFound(syncedOnly)
                    else LyricsSearchUiState.PickResult(query, matches.toImmutableList())
            }.onFailure { error ->
                if (error is NoLyricsFoundException) {
                    _searchUiState.value = LyricsSearchUiState.NotFound(syncedOnly)
                } else {
                    handleError(error)
                }
            }
        }
    }

    private fun publishPartialResults(query: String, results: List<LyricsSearchResult>) {
        _searchUiState.value = LyricsSearchUiState.PickResult(query, results.toImmutableList(), isSearching = true)
    }

    /**
     * Accept a search result.
     */
    fun acceptLyricsSearchResult(result: LyricsSearchResult, currentSong: Song, writeToFile: Boolean = false) {
        cancelLoading()
        scope?.launch {
            _searchUiState.value = LyricsSearchUiState.Success(result.lyrics)

            val songId = currentSong.id.toLongOrNull()
            if (songId == null) {
                musicRepository.updateStreamLyrics(currentSong, result.lyrics)
            } else {
                musicRepository.updateLyrics(songId, result.rawLyrics)
            }

            if (writeToFile) saveToFile(currentSong, result.rawLyrics)
            val updatedSong = currentSong.withPersistedLyrics(result.rawLyrics, null)

            _songUpdates.emit(updatedSong to result.lyrics)
        }
    }

    /**
     * Import from file.
     */
    fun importLyricsFromFile(songId: String, validatedImport: ValidatedLyricsImport, currentSong: Song?, writeToFile: Boolean = false) {
        scope?.launch {
            val sanitizedContent = validatedImport.sanitizedContent
            val parsedLyrics = validatedImport.parsedLyrics

            val localId = songId.toLongOrNull()
            if (localId != null) musicRepository.updateLyrics(localId, sanitizedContent)
            else if (currentSong?.id == songId) musicRepository.updateStreamLyrics(currentSong, parsedLyrics)

            if (currentSong?.id == songId) {
                if (writeToFile) saveToFile(currentSong, sanitizedContent)
                val updatedSong = currentSong.copy(lyrics = sanitizedContent)
                _songUpdates.emit(updatedSong to parsedLyrics.takeIf(::hasValidLyrics))
            }

            if (!writeToFile) _fileMessages.emit(R.string.ts_lyrics_imported)
        }
    }

    fun resetLyrics(songId: String, failureMessage: String) {
        resetImportedLyrics(failureMessage) {
            val localId = songId.toLongOrNull()
            if (localId == null) musicRepository.resetStreamLyrics(songId)
            else musicRepository.resetLyrics(localId)
            songId
        }
    }

    fun resetAllLyrics(failureMessage: String, currentSongId: () -> String?) {
        resetImportedLyrics(failureMessage) {
            musicRepository.resetAllLyrics()
            currentSongId()
        }
    }

    private fun resetImportedLyrics(
        failureMessage: String,
        reset: suspend () -> String?,
    ) {
        val activeLoad = loadingJob
        cancelLoading()
        resetSearchState()
        scope?.launch {
            activeLoad?.cancelAndJoin()
            try {
                reset()?.let { clearedId ->
                    _songUpdates.emit(Song.emptySong().copy(id = clearedId) to null)
                }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _messageEvents.emit(failureMessage)
            }
        }
    }

    private fun handleError(error: Throwable) {
        _searchUiState.value = if (error is NoLyricsFoundException) {
            LyricsSearchUiState.NotFound()
        } else {
            LyricsSearchUiState.Error(error.message ?: "Unknown error")
        }
    }

    private fun hasValidLyrics(lyrics: Lyrics?): Boolean {
        if (lyrics == null) return false
        return !lyrics.synced.isNullOrEmpty() || !lyrics.plain.isNullOrEmpty()
    }

    private fun readEmbeddedLyricsFromFile(song: Song): String? {
        song.lyrics
            ?.trim()
            ?.takeIf { it.isNotBlank() }
            ?.let { return it }

        return runCatching {
            AudioMetadataReader.read(File(song.path))
                ?.lyrics
                ?.trim()
                ?.takeIf { it.isNotBlank() }
        }.getOrNull()
    }

    private fun readLocalLyricsFile(song: Song): String? {
        return runCatching {
            val songFile = File(song.path)
            val directory = songFile.parentFile ?: return@runCatching null
            for (extension in LyricsImportSecurity.supportedFileExtensions()) {
                val lyricsFile = File(directory, "${songFile.nameWithoutExtension}.$extension")
                if (!lyricsFile.exists() || !lyricsFile.canRead()) continue

                when (val validation = LyricsImportSecurity.validateLocalLyricsFile(lyricsFile)) {
                    is LyricsImportValidationResult.Valid -> return@runCatching validation.value.sanitizedContent
                    is LyricsImportValidationResult.Invalid -> continue
                }
            }
            null
        }.getOrNull()
    }

    private suspend fun saveToFile(song: Song, rawLyrics: String) {
        if (rawLyrics.isNotBlank() && (song.id.toLongOrNull() ?: 0L) > 0) _fileRequests.emit(song to rawLyrics)
    }

    suspend fun writeToFileWithAccess(song: Song, rawLyrics: String) {
        val id = song.id.toLongOrNull()?.takeIf { it > 0 } ?: return
        if (rawLyrics.isBlank()) return
        val saved = try {
            songMetadataEditor.writeLyrics(id, song.path, rawLyrics.trim())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
        _fileMessages.emit(if (saved) R.string.ts_lyrics_written else R.string.ts_lyrics_write_failed)
    }

    fun clearTrackLyrics(song: Song, failureMessage: String) {
        resetImportedLyrics(failureMessage) {
            val id = song.id.toLongOrNull()
            if (id == null) {
                musicRepository.resetStreamLyrics(song.id)
            } else {
                if (id > 0) check(songMetadataEditor.writeLyrics(id, song.path, ""))
                musicRepository.clearTrackLyrics(id)
            }
            song.id
        }
    }

    /**
     * A stale PlayerViewModel clearing leaves the newer binding alone; the current one clearing
     * hands lyric loading back to the previous live PlayerViewModel. Its sync-offset collector
     * from [initialize] is still running in its own scope.
     */
    fun onCleared(owner: CoroutineScope) {
        owners.remove(owner) { next ->
            if (next == null) loadingJob?.cancel()
            scope = next?.first
            loadCallback = next?.second
        }
        // A load dies with the scope it was launched in. An interrupted automatic load would
        // leave the song's lyrics loading, and the survivor doesn't reload an unchanged song,
        // so restart it in the scope that is current now.
        if (loadingScope === owner) {
            val interrupted = pendingLoad
            loadingJob = null
            loadingScope = null
            pendingLoad = null
            if (interrupted != null && scope != null) {
                loadLyricsForSong(interrupted.first, interrupted.second)
            }
        }
    }
}

internal fun Song.withPersistedLyrics(rawLyrics: String, refreshedAlbumArtUri: String?): Song {
    return copy(
        lyrics = rawLyrics,
        albumArtUriString = refreshedAlbumArtUri ?: albumArtUriString
    )
}
