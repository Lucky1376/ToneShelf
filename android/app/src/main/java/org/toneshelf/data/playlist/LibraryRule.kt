package org.toneshelf.data.playlist

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.toneshelf.data.DailyMixManager
import org.toneshelf.data.model.SMART_PLAYLIST_SOURCE_PREFIX
import org.toneshelf.data.model.Song
import org.toneshelf.utils.GenreParser
import java.util.concurrent.TimeUnit

/** Stored with the existing playlist so a backup carries the recipe, not just its last results. */
@Serializable
internal data class LibraryRule(
    val genre: String = "",
    val favorites: Boolean = false,
    val neverPlayed: Boolean = false,
    val quietDays: Int = 0,
    val addedDays: Int = 0,
    val source: Int = 0,
) {
    fun encode(): String = PREFIX + Json.encodeToString(this)

    fun select(
        songs: List<Song>, favoritesById: Set<String>,
        plays: Map<String, DailyMixManager.SongEngagementStats>,
        now: Long = System.currentTimeMillis()
    ): List<Song> {
        val addedAfter = now - TimeUnit.DAYS.toMillis(addedDays.toLong())
        val heardBefore = now - TimeUnit.DAYS.toMillis(quietDays.toLong())
        return songs.asSequence().filter { song ->
            val last = plays[song.id]
            val stamp = if (song.dateAdded in 1..9_999_999_999L) song.dateAdded * 1000 else song.dateAdded
            (!favorites || song.id in favoritesById) &&
                (!neverPlayed || ((last?.playCount ?: 0) == 0 && (last?.lastPlayedTimestamp ?: 0L) == 0L)) &&
                (quietDays == 0 || (last?.lastPlayedTimestamp ?: 0L) < heardBefore) &&
                (addedDays == 0 || stamp in addedAfter..now) &&
                (source == 0 || if (source == 1) !song.isServer else song.isServer) &&
                (genre.isBlank() || GenreParser.matches(song.genre, genre.trim()))
        }.sortedWith(compareByDescending<Song> { it.dateAdded }.thenBy { it.id }).distinctBy { it.id }
            .take(100).toList()
    }

    companion object {
        private const val PREFIX = SMART_PLAYLIST_SOURCE_PREFIX + "filter1:"
        fun decode(source: String): LibraryRule? {
            if (!source.startsWith(PREFIX) || source.length > 1024) return null
            return runCatching { Json.decodeFromString<LibraryRule>(source.removePrefix(PREFIX)) }.getOrNull()
                ?.takeIf { it.genre.length <= 80 && it.quietDays in 0..3650 && it.addedDays in 0..3650 && it.source in 0..2 }
        }
    }
}

internal val Song.isServer: Boolean get() = navidromeId != null || jellyfinId != null ||
    contentUriString.startsWith("navidrome://") || contentUriString.startsWith("jellyfin://")
