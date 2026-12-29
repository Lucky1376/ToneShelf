package pixelplayer.desktop.library

import pixelplayer.desktop.i18n.tr

import java.nio.file.Path
import java.util.Locale

internal data class AlbumKey(val title: String, val credit: String)
internal data class AlbumGroup(val key: AlbumKey, private val taggedTitle: String, val artist: String, val tracks: List<Track>) {
    val title: String get() = taggedTitle.ifEmpty { tr("Без альбома") }
}
internal data class ArtistGroup(val key: String, private val creditedName: String, val tracks: List<Track>, val releaseKeys: List<AlbumKey>) {
    val name: String get() = creditedName.ifEmpty { tr("Неизвестный исполнитель") }
}
internal data class LibraryGroups(
    val albums: List<AlbumGroup>,
    val artists: List<ArtistGroup>,
    val albumByPath: Map<String, AlbumKey>,
) {
    // Build these once on the library worker, before Home or the player needs them.
    val albumsByKey = albums.associateBy(AlbumGroup::key)
    val artistsByKey = artists.associateBy(ArtistGroup::key)
    val latestAlbums = albums.filter { it.key.title.isNotBlank() }.sortedByDescending {
        it.tracks.firstOrNull()?.year?.take(4)?.toIntOrNull() ?: 0
    }.take(16)
    val mostRepresentedArtists = artists.sortedByDescending { it.tracks.size }.take(16)
}

private val unknown = setOf("", "<unknown>", "unknown", "unknown artist", "unknown album", "неизвестный исполнитель")
private fun String.knownTag() = trim().takeUnless { identity(it) in unknown }.orEmpty()
private fun identity(value: String) = value.trim().lowercase(Locale.ROOT)

// Defaults and the double-backslash escape are from PixelPlayerOSS Extensions.kt and UserPreferencesRepository.kt.
private val delimiters = listOf("/", ";", ",", "+", "&")
private val escapes = delimiters.mapIndexed { index, delimiter -> "\u0001$index\u0001" to delimiter }
private const val words = """featuring|feat\.?|ft\.?|vs\.?|versus|with|prod\.?"""
private val separators = Regex("""\s+(?:$words)(?:\s+|$)|^(?:$words)\s+|\s+[x×]\s+|[/;,&]|(?<=\s)\+(?=\s)""", RegexOption.IGNORE_CASE)
private val featured = Regex("""[(\[]\s*(?:featuring|feat\.?|ft\.?|with|prod\.?)\s+(.+?)\s*[)\]]""", RegexOption.IGNORE_CASE)

internal fun splitArtistCredits(text: String): List<String> {
    val original = text.knownTag()
    if (original.isEmpty()) return emptyList()
    val escaped = "\\\\" in original
    var protected = original
    if (escaped) for ((placeholder, delimiter) in escapes) protected = protected.replace("\\\\$delimiter", placeholder)
    return separators.split(protected).map { part ->
        if (!escaped) part.trim()
        else escapes.fold(part) { restored, (placeholder, delimiter) -> restored.replace(placeholder, delimiter) }.trim()
    }.filter(String::isNotEmpty).distinctBy(::identity).ifEmpty { listOf(original) }
}

private fun String.mayHaveFeature() = '(' in this || '[' in this

internal fun Track.artistCredits(): List<String> {
    val main = splitArtistCredits(artist)
    if (!title.mayHaveFeature()) return main
    return (main + featured.findAll(title).flatMap { splitArtistCredits(it.groupValues[1]) }).distinctBy(::identity)
}

internal fun Track.displayTitle(): String =
    (if (title.mayHaveFeature()) featured.replace(title, "") else title).trim().ifBlank { title }
internal fun Track.displayArtist(): String = artistCredits().joinToString(", ").ifBlank { tr("Неизвестный исполнитель") }

internal fun Track.albumKey(): AlbumKey {
    val title = album.knownTag()
    val credit = albumArtist.knownTag()
    val identity = when {
        credit.isNotBlank() -> splitArtistCredits(credit).map(::identity).sorted().joinToString("\u0001")
        else -> artistCredits().firstOrNull()?.takeIf(String::isNotBlank)?.let(::identity)
            ?: runCatching { Path.of(path).parent?.toString()?.let(::identity) }.getOrNull().orEmpty()
    }
    return AlbumKey(identity(title), identity)
}

private val discFolder = Regex("""(?:cd|disc|disk|volume|vol)[-_ .]*\d{1,2}""", RegexOption.IGNORE_CASE)

private fun Track.releaseFolder(): String? = runCatching {
    val folder = Path.of(path).parent?.normalize() ?: return null
    val release = if (discFolder.matches(folder.fileName?.toString().orEmpty())) folder.parent ?: folder else folder
    identity(release.toString())
}.getOrNull()

internal fun resolveAlbumKeys(tracks: List<Track>): Map<String, AlbumKey> = buildMap {
    for ((title, members) in tracks.groupBy { identity(it.album.knownTag()) }) {
        val explicit = members.filter { it.albumArtist.knownTag().isNotBlank() }.groupBy(Track::albumKey)
        explicit.forEach { (key, tracks) -> tracks.forEach { put(it.path, key) } }
        for (track in members) {
            if (track.path in this) continue
            val ownKey = track.albumKey()
            val folder = if (title.isNotBlank() && explicit.isNotEmpty()) track.releaseFolder() else null
            val inherited = if (folder != null) {
                val credits = splitArtistCredits(track.artist).map(::identity).toSet()
                explicit.entries.filter { (key, siblings) ->
                    siblings.any { it.releaseFolder() == folder } &&
                        (credits.isEmpty() || key.credit.split('\u0001').any { it in credits }) &&
                        siblings.none { sibling ->
                            track.number > 0 && sibling.number == track.number &&
                                sibling.disc.coerceAtLeast(1) == track.disc.coerceAtLeast(1) &&
                                !sibling.displayTitle().equals(track.displayTitle(), ignoreCase = true)
                        }
                }.singleOrNull()?.key
            } else null
            put(track.path, inherited ?: ownKey)
        }
    }
}

internal fun groupLibrary(tracks: List<Track>): LibraryGroups {
    val ordered = tracks.distinctBy(Track::path)
    val albumByPath = resolveAlbumKeys(ordered)
    val albums = ordered.groupBy { albumByPath.getValue(it.path) }.map { (key, members) ->
        val orderedTracks = members.sortedWith(
            compareBy<Track> { it.disc.coerceAtLeast(1) }.thenBy { it.number.takeIf { number -> number > 0 } ?: Int.MAX_VALUE }
                .thenBy { identity(it.title) },
        )
        val title = orderedTracks.first().album.knownTag()
        val credit = orderedTracks.firstNotNullOfOrNull { it.albumArtist.knownTag().takeIf(String::isNotEmpty) }
            ?.let { splitArtistCredits(it).joinToString(", ") }
            ?: orderedTracks.first().artistCredits().firstOrNull()
        AlbumGroup(key, title, credit.orEmpty(), orderedTracks)
    }.sortedWith(compareBy<AlbumGroup> { identity(it.title) }.thenBy { identity(it.artist) })

    val contributions = linkedMapOf<String, Pair<String, MutableList<Track>>>()
    for (track in ordered) {
        val main = track.artistCredits()
        val credits = (if (track.artist == track.albumArtist || track.albumArtist.isBlank()) main
            else (main + splitArtistCredits(track.albumArtist)).distinctBy(::identity)).ifEmpty { listOf("") }
        for (credit in credits) {
            contributions.getOrPut(identity(credit).ifEmpty { "неизвестный исполнитель" }) { credit to mutableListOf() }.second.add(track)
        }
    }
    val artists = contributions.map { (key, value) ->
        val (name, members) = value
        val releases = members.map { albumByPath.getValue(it.path) }.filter { it.title.isNotBlank() }.distinct()
        ArtistGroup(key, name, members, releases)
    }.sortedBy(ArtistGroup::key)
    return LibraryGroups(albums, artists, albumByPath)
}
