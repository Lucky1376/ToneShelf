package com.lostf1sh.pixelplayeross.presentation.viewmodel

import app.cash.turbine.test
import com.google.common.truth.Truth.assertThat
import com.lostf1sh.pixelplayeross.data.media.SongMetadataEditor
import com.lostf1sh.pixelplayeross.data.model.Lyrics
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.model.SyncedLine
import com.lostf1sh.pixelplayeross.data.network.lyrics.LrcLibResponse
import com.lostf1sh.pixelplayeross.data.preferences.UserPreferencesRepository
import com.lostf1sh.pixelplayeross.data.repository.LyricsSearchResult
import com.lostf1sh.pixelplayeross.data.repository.MusicRepository
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class LyricsStateHolderTest {

    @Test
    fun withPersistedLyrics_replacesAlbumArtUriWhenMetadataWriteRefreshesArtworkPath() {
        val originalSong = testSong(albumArtUriString = "file:///cache/song_art_1_old.jpg")

        val updatedSong = originalSong.withPersistedLyrics(
            rawLyrics = "New lyrics",
            refreshedAlbumArtUri = "file:///cache/song_art_1_new.jpg"
        )

        assertThat(updatedSong.lyrics).isEqualTo("New lyrics")
        assertThat(updatedSong.albumArtUriString).isEqualTo("file:///cache/song_art_1_new.jpg")
    }

    @Test
    fun withPersistedLyrics_keepsExistingAlbumArtUriWhenMetadataWriteDoesNotReturnOne() {
        val originalSong = testSong(albumArtUriString = "content://art/song_art_1.jpg")

        val updatedSong = originalSong.withPersistedLyrics(
            rawLyrics = "Imported lyrics",
            refreshedAlbumArtUri = null
        )

        assertThat(updatedSong.lyrics).isEqualTo("Imported lyrics")
        assertThat(updatedSong.albumArtUriString).isEqualTo("content://art/song_art_1.jpg")
    }

    @Test
    fun fetchLyricsForSong_usesStoredLyricsWithoutRemoteFetch() = runTest {
        val musicRepository = mockk<MusicRepository>(relaxed = true)
        val userPreferencesRepository = mockk<UserPreferencesRepository>(relaxed = true)
        val songMetadataEditor = mockk<SongMetadataEditor>(relaxed = true)
        val holder = LyricsStateHolder(
            musicRepository = musicRepository,
            userPreferencesRepository = userPreferencesRepository,
            songMetadataEditor = songMetadataEditor
        )
        val callback = RecordingLyricsLoadCallback()
        val state = MutableStateFlow(StablePlayerState())
        val song = testSong(albumArtUriString = "content://art/song_art_1.jpg").copy(
            lyrics = "Stored lyrics"
        )
        val storedLyrics = Lyrics(plain = listOf("Stored lyrics"), areFromRemote = false)

        holder.initialize(backgroundScope, callback, state)
        coEvery { musicRepository.getStoredLyrics(song) } returns (storedLyrics to "Stored lyrics")

        holder.searchUiState.test {
            assertThat(awaitItem()).isEqualTo(LyricsSearchUiState.Idle)

            holder.fetchLyricsForSong(
                song = song,
                forcePickResults = false,
                sourcePreference = com.lostf1sh.pixelplayeross.data.model.LyricsSourcePreference.API_FIRST
            ) { "Lyrics already available" }

            assertThat(awaitItem()).isEqualTo(LyricsSearchUiState.Loading)
            assertThat(awaitItem()).isEqualTo(LyricsSearchUiState.Success(storedLyrics))
            cancelAndIgnoreRemainingEvents()
        }

        assertThat(holder.searchUiState.value).isEqualTo(LyricsSearchUiState.Success(storedLyrics))
        coVerify(exactly = 1) { musicRepository.getStoredLyrics(song) }
        coVerify(exactly = 0) { musicRepository.getLyricsFromRemote(any()) }
        coVerify(exactly = 0) { musicRepository.searchRemoteLyrics(any()) }
    }

    @Test
    fun resetLyrics_emitsClearedSongOnlyAfterRepositoryReset() = runTest {
        val musicRepository = mockk<MusicRepository>(relaxed = true)
        val holder = LyricsStateHolder(musicRepository, mockk(relaxed = true), mockk(relaxed = true))
        holder.initialize(backgroundScope, RecordingLyricsLoadCallback(), MutableStateFlow(StablePlayerState()))

        val persisted = CompletableDeferred<Unit>()
        coEvery { musicRepository.resetLyrics(1L) } coAnswers { persisted.await() }
        holder.songUpdates.test {
            holder.resetLyrics("1", "Reset failed")
            testScheduler.runCurrent()
            expectNoEvents()
            persisted.complete(Unit)
            val (song, lyrics) = awaitItem()
            assertThat(song.id).isEqualTo("1")
            assertThat(lyrics).isNull()
        }
        coVerify(exactly = 1) { musicRepository.resetLyrics(1L) }
    }

    @Test
    fun manualRetryKeepsSyncedOnlyModeUntilDialogResets() = runTest {
        val repository = mockk<MusicRepository>()
        val holder = LyricsStateHolder(repository, mockk(relaxed = true), mockk(relaxed = true))
        holder.initialize(backgroundScope, RecordingLyricsLoadCallback(), MutableStateFlow(StablePlayerState()))
        val song = testSong(null)
        val record = LrcLibResponse(1, song.title, song.artist, song.album, 295.0, "Plain", null)
        val plain = LyricsSearchResult(record, Lyrics(plain = listOf("Plain")), "Plain")
        val synced = LyricsSearchResult(
            record.copy(id = 2),
            Lyrics(synced = listOf(SyncedLine(5_000, "Timed"))),
            "[00:05.00]Timed",
        )

        coEvery { repository.searchRemoteLyrics(song, any()) } returns Result.success(song.title to listOf(plain))
        coEvery { repository.searchRemoteLyricsByQuery("Edited title", "Artist", any()) } returns
            Result.success("Edited title Artist" to listOf(plain, synced))

        holder.findSyncedLyrics(song)
        testScheduler.runCurrent()
        assertThat(holder.searchUiState.value).isEqualTo(LyricsSearchUiState.NotFound(syncedOnly = true))

        holder.searchLyricsManually("Edited title", "Artist")
        testScheduler.runCurrent()
        assertThat((holder.searchUiState.value as LyricsSearchUiState.PickResult).results).containsExactly(synced)

        holder.resetSearchState()
        holder.searchLyricsManually("Edited title", "Artist")
        testScheduler.runCurrent()
        assertThat((holder.searchUiState.value as LyricsSearchUiState.PickResult).results).containsExactly(plain, synced)
    }

    private fun testSong(albumArtUriString: String?): Song {
        return Song(
            id = "1",
            title = "Indian Summer",
            artist = "Blood Cultures",
            album = "Happy Birthday",
            path = "/music/indian-summer.mp3",
            contentUriString = "content://media/external/audio/media/1",
            albumArtUriString = albumArtUriString,
            duration = 295_000L,
            mimeType = "audio/mpeg",
            bitrate = 320_000,
            sampleRate = 44_100,
            artistId = 1L,
            albumId = 1L
        )
    }

    private class RecordingLyricsLoadCallback : LyricsLoadCallback {
        override fun onLoadingStarted(songId: String) = Unit

        override fun onLyricsLoaded(songId: String, lyrics: Lyrics?) = Unit
    }
}
