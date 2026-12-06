package pixelplayer.desktop.library

data class ListeningDay(val date: java.time.LocalDate, val listenedMs: Long, val plays: Long)

data class Track(
    val path: String,
    val title: String,
    val artist: String = "",
    val album: String = "",
    val durationMs: Long = 0,
    val genre: String = "",
    val disc: Int = 0,
    val number: Int = 0,
    val albumArtist: String = "",
    val year: String = "",
    val composer: String = "",
    val comment: String = "",
)

data class TrackEdits(
    val title: String? = null,
    val artist: String? = null,
    val album: String? = null,
    val genre: String? = null,
    val disc: Int? = null,
    val number: Int? = null,
    val albumArtist: String? = null,
    val year: String? = null,
    val composer: String? = null,
    val comment: String? = null,
    val artworkFile: java.nio.file.Path? = null,
    val removeArtwork: Boolean = false,
    val lyrics: String? = null,
)

data class Playlist(val id: Long, val name: String, val trackCount: Int)
data class PlaylistImportResult(val id: Long, val imported: Int, val skipped: Int)

data class MusicBrainzIds(val recordingId: String, val releaseId: String?, val artistIds: List<String>)

data class TrackStats(val track: Track, val listenedMs: Long, val playCount: Long) {
    val path: String get() = track.path
    val title: String get() = track.title
    val artist: String get() = track.artist
}

data class ScanResult(val folder: String, val trackCount: Int, val warnings: List<String> = emptyList())
