package org.toneshelf.data.database

import androidx.room.DatabaseView
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "hidden_tracks")
data class HiddenTrack(@PrimaryKey val path: String, val label: String)

internal const val VISIBLE_SONGS_V8 =
    "SELECT songs.* FROM songs WHERE NOT EXISTS (SELECT 1 FROM hidden_tracks WHERE path = songs.file_path)"

@Entity(tableName = "cue_tracks", indices = [androidx.room.Index("imageId")])
data class CueTrackSource(@PrimaryKey val trackId: Long, val imageId: Long)

data class CueCandidate(val id: Long, val path: String, val duration: Long)

internal const val PHYSICAL_TRACK = "id NOT BETWEEN 1152921504606846976 AND 1729382256910270463"
internal const val VISIBLE_SONGS = VISIBLE_SONGS_V8 +
    " AND NOT EXISTS (SELECT 1 FROM cue_tracks WHERE imageId = songs.id)" +
    " AND (songs." + PHYSICAL_TRACK + " OR EXISTS (SELECT 1 FROM cue_tracks WHERE trackId = songs.id))"

// A rescan and a backup must still see the complete table, including hidden files.
@DatabaseView(value = VISIBLE_SONGS, viewName = "visible_songs")
data class VisibleSong(@Embedded val song: SongEntity)
