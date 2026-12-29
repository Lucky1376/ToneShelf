package org.toneshelf.presentation.studio

import android.content.Context
import android.net.Uri
import org.toneshelf.utils.AlbumArtUtils
import org.toneshelf.utils.LocalArtworkUri
import androidx.lifecycle.ViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.*
import org.toneshelf.data.DailyMixManager
import org.toneshelf.data.model.Song
import org.toneshelf.data.playlist.isServer
import org.toneshelf.data.repository.MusicRepository
import org.toneshelf.data.stats.*
import java.io.File
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId
import javax.inject.Inject

internal data class LibrarySnapshot(
    val songs: List<Song>,
    val favorites: Set<String>,
    val plays: Map<String, DailyMixManager.SongEngagementStats>,
)
internal data class Memory(
    val first: Long, val peak: YearMonth, val duration: Long, val total: Int
)

@HiltViewModel
internal class JournalViewModel @Inject constructor(
    private val stats: PlaybackStatsRepository,
    private val music: MusicRepository,
    private val mix: DailyMixManager,
    @param:ApplicationContext private val context: Context
) : ViewModel() {
    val refresh = stats.refreshFlow

    suspend fun journal(): ListeningJournal = withContext(Dispatchers.IO) {
        val events = stats.journalEvents()
        val ids = events.mapTo(hashSetOf()) { it.songId }
        val songs = music.getSongsByIdsOnce(ids).associateByTo(mutableMapOf()) { it.id }
        // Older direct server queues may have used prefixed IDs before syncing the library.
        if (ids.any { it.startsWith("navidrome_") || it.startsWith("jellyfin_") }) {
            for (song in music.getAllSongsOnce()) {
                val alias = when {
                    song.navidromeId != null -> "navidrome_${song.navidromeId}"
                    song.jellyfinId != null -> "jellyfin_${song.jellyfinId}"
                    else -> continue
                }
                if (alias in ids) songs[alias] = song
            }
        }
        ListeningJournal(events, songs)
    }

    suspend fun memory(songs: List<Song>): Memory? = withContext(Dispatchers.Default) {
        val ids = songs.filter { it.isPersonalTrack() }.mapTo(hashSetOf()) { it.id }
        val plays = stats.journalEvents().filter { it.skipped != true && it.durationMs > 0 && it.songId in ids }
        val first = plays.minOfOrNull { it.startTimestamp ?: it.timestamp - it.durationMs } ?: return@withContext null
        val zone = ZoneId.systemDefault()
        val peak = plays.groupBy { YearMonth.from(Instant.ofEpochMilli(it.startTimestamp ?: it.timestamp).atZone(zone)) }
            .maxBy { (_, items) -> items.sumOf { it.durationMs } }.key
        Memory(first, peak, plays.sumOf { it.durationMs }, plays.size)
    }

    suspend fun library() = withContext(Dispatchers.IO) {
        LibrarySnapshot(music.getAllSongsOnce(), music.getFavoriteSongIdsOnce(), mix.getAllEngagementStats())
    }

    private fun available(song: Song): Boolean {
        if (song.isServer) return true
        if (song.path.startsWith("/") && File(song.path).canRead()) return true
        val uri = Uri.parse(song.contentUriString)
        if (uri.scheme != "content" && uri.scheme != "file") return false
        return runCatching { context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } == true }.getOrDefault(false)
    }

    suspend fun playable(songs: List<Song>): List<Song> = withContext(Dispatchers.IO) {
        val checks = hashMapOf<String, Boolean>()
        songs.filter { song ->
            ensureActive()
            checks.getOrPut(song.id) { available(song) }
        }
    }

    suspend fun diagnostics(songs: List<Song>): List<List<Song>> = withContext(Dispatchers.IO) {
        val duplicates = songs.groupBy { Triple(it.title.trim().lowercase(), it.artist.trim().lowercase(), it.duration / 1000L) }
            .values.filter { it.size > 1 }.flatten()
        val artwork = songs.filter { song ->
            ensureActive()
            val uri = song.albumArtUriString
            if (uri.isNullOrBlank()) return@filter true
            val localId = LocalArtworkUri.parseSongId(uri)
            when {
                song.isServer -> false
                localId != null && song.path.startsWith("/") ->
                    runCatching { AlbumArtUtils.getAlbumArtUri(context, song.path, localId, false) == null }.getOrDefault(false)
                uri.startsWith("/") -> !File(uri).isFile
                uri.startsWith("file://") -> Uri.parse(uri).path?.let { !File(it).isFile } == true
                else -> false
            }
        }
        val tags = songs.filter { listOf(it.title, it.artist, it.album).any { value ->
            value.isBlank() || value.equals("<unknown>", true) || value.equals("Unknown Artist", true) || value.equals("Unknown Album", true)
        } }
        val missing = songs.filter { ensureActive(); !available(it) }
        listOf(duplicates, artwork, tags, missing)
    }
}
