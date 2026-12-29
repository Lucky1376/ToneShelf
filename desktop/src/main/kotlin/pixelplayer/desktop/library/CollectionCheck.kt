package pixelplayer.desktop.library

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.nameWithoutExtension
import kotlin.math.abs
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive

internal enum class CollectionIssue { Copies, Artwork, Tags, Missing }

internal data class Finding(
    val kind: CollectionIssue, val track: Track,
    val other: Track? = null, val exact: Boolean = false, val fields: List<String> = emptyList(),
)

private fun validReleaseDate(value: String) = runCatching {
    val date = value.trim().replace('/', '-').replace('.', '-')
    val year = when (date.length) {
        4 -> java.time.Year.parse(date).value
        7 -> java.time.YearMonth.parse(date).year
        else -> java.time.LocalDate.parse(date.substringBefore('T')).year
    }
    year in 1000..2999
}.getOrDefault(false)

private fun suspectTags(track: Track): List<String> = buildList {
    fun bad(s: String) = s.isBlank() || '�' in s || s.trim().lowercase() in setOf("unknown", "неизвестно", "<unknown>")
    if (bad(track.title)) add("Название")
    if (bad(track.artist)) add("Исполнитель")
    if (bad(track.album)) add("Альбом")
    if (track.year.isNotBlank() && !validReleaseDate(track.year)) add("Год")
    if (track.number < 0 || track.disc < 0) add("Номер трека")
}

internal suspend fun checkCollection(
    tracks: List<Track>, retained: List<String>, progress: (Int, Int) -> Unit,
): List<Finding> {
    val result = mutableListOf<Finding>()
    val bySize = mutableMapOf<Long, MutableList<Track>>()
    val byTags = mutableMapOf<Pair<String, String>, MutableList<Track>>()
    val indexed = tracks.associateBy { it.path }
    val paths = (indexed.keys + retained).filter { path ->
        !path.startsWith("pixelplayer:") && "://" !in path && runCatching { Path.of(path).isAbsolute }.getOrDefault(false)
    }
    paths.forEachIndexed { index, path ->
        currentCoroutineContext().ensureActive()
        val file = Path.of(path)
        val track = indexed[path]
        if (!Files.isRegularFile(file) || !Files.isReadable(file)) {
            result += Finding(CollectionIssue.Missing, track ?: Track(path, file.nameWithoutExtension))
        } else if (track != null) {
            val size = runCatching { Files.size(file) }.getOrNull()
            if (size == null) {
                result += Finding(CollectionIssue.Missing, track)
            } else {
                val sameSize = bySize.getOrPut(size) { mutableListOf() }
                val copy = sameSize.firstOrNull {
                    currentCoroutineContext().ensureActive()
                    runCatching { Files.mismatch(file, Path.of(it.path)) == -1L }.getOrDefault(false)
                }
                val key = track.title.trim().lowercase() to track.artist.trim().lowercase()
                val sameTags = byTags.getOrPut(key) { mutableListOf() }
                val similar = if (key.first.isNotBlank() && key.second.isNotBlank() && track.durationMs > 0)
                    sameTags.firstOrNull { it.durationMs > 0 && abs(it.durationMs - track.durationMs) <= 1500 } else null
                if (copy != null || similar != null) result += Finding(CollectionIssue.Copies, track, copy ?: similar, copy != null)
                if (copy == null) sameSize += track
                sameTags += track
                val fields = suspectTags(track)
                if (fields.isNotEmpty()) result += Finding(CollectionIssue.Tags, track, fields = fields)
                if (runCatching { readFolderArtwork(file) ?: readEmbeddedArtwork(file) }.getOrNull() == null) {
                    result += Finding(CollectionIssue.Artwork, track)
                }
            }
        }
        if (index % 8 == 0 || index == paths.lastIndex) progress(index + 1, paths.size)
    }
    return result
}
