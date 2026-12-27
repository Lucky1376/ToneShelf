package pixelplayer.desktop.online

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import java.io.IOException
import java.util.Locale

internal data class VkArtist(val name: String, val slug: String = "", val cover: String = "", val id: String = "") {
    val key: String get() = slug.ifBlank { id.ifBlank { name.lowercase(Locale.ROOT) } }
}

internal data class VkArtistPage(
    val artist: VkArtist,
    val tracks: List<VkTrack>,
    val albums: List<VkPlaylist>,
    val tracksFromAlbums: Boolean = false,
)

internal suspend fun VkArtistPage.withAlbumTracks(
    requireArtistIdentity: Boolean,
    loadAlbum: suspend (VkPlaylist) -> List<VkTrack>,
): VkArtistPage {
    if (tracks.isNotEmpty() || albums.isEmpty()) return this
    val samples = albums.filter(VkPlaylist::officialAlbum).sortedBy { it.count <= 1 }.take(3)
    val loaded = coroutineScope {
        samples.map { album ->
            async {
                try {
                    loadAlbum(album)
                } catch (_: IOException) {
                    emptyList()
                }
            }
        }.awaitAll()
    }.flatten().filter { vkArtistMatches(it, artist, requireSlug = requireArtistIdentity) }.distinctBy(VkTrack::key)
    return if (loaded.isEmpty()) this else copy(tracks = loaded, tracksFromAlbums = true)
}

internal enum class VkSearchKind(val blockName: String) {
    Tracks("audios"), Albums("albums"), Artists("artists"), Playlists("playlists")
}

internal fun parseVkForYouPlaylist(entries: List<JsonElement>): VkPlaylist? = entries.firstNotNullOfOrNull { entry ->
    val data = entry as? JsonObject ?: return@firstNotNullOfOrNull null
    val title = vkUnescape(data.stringAt("title").orEmpty()).trim().lowercase(Locale.ROOT)
    if (data.stringAt("is_generated_playlist") in setOf("true", "1") && title in setOf("для вас", "for you")) {
        parsePlaylist(data)
    } else null
}

private val artistPath = Regex("""(?:https://(?:m\.)?vk\.(?:ru|com))?/artist/([A-Za-z0-9._%-]+)(?:[?#].*)?""")
private val releasePath = Regex("""(?:https://(?:m\.)?vk\.(?:ru|com))?/music/(album|playlist)/(-?\d+)_(\d+)(?:_([A-Za-z0-9_-]+))?(?:[?#].*)?""")
private val catalogToken = Regex("[A-Za-z0-9_-]{1,2048}")
private val safeArtistSlug = Regex("[A-Za-z0-9._%-]{1,256}")
private val searchBlockPath = Regex("""/audio\?section=recoms_block&type=([A-Za-z0-9_-]+)(?:&.*)?""")
private val openingTag = Regex("""<[A-Za-z][\w-]*\b(?:[^<>"']++|"[^"]*"|'[^']*')*+>""")
private val attribute = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')""")
private val backgroundImage = Regex("""url\(\s*['"]?([^)'"]+)['"]?\s*\)""")
private val dataAudio = Regex("""\bdata-audio\s*=\s*(?:"([^"]+)"|'([^']+)')""")

private val artistAnchor = Regex("""<a\b[^<>]*?\bhref\s*=\s*(?:"([^"]+)"|'([^']+)')[^<>]*>([^<>]+)</a\s*>""")

private fun htmlArtistCredits(html: String): List<VkArtist> =
    artistAnchor.findAll(html).mapNotNull { anchor ->
        val href = vkUnescape(anchor.groups[1]?.value ?: anchor.groupValues[2])
        val slug = artistPath.matchEntire(href)?.groupValues?.get(1) ?: return@mapNotNull null
        val name = vkUnescape(anchor.groupValues[3]).trim().takeIf(String::isNotEmpty) ?: return@mapNotNull null
        VkArtist(name, slug)
    }.distinctBy(VkArtist::key).toList()

private fun htmlAttribute(tag: String, name: String): String? =
    attribute.findAll(tag).firstOrNull { it.groupValues[1] == name }
        ?.let { it.groups[2]?.value ?: it.groups[3]?.value }
        ?.let(::vkUnescape)

private fun htmlCards(html: String, marker: String): Sequence<MatchResult> =
    openingTag.findAll(html).filter { marker in it.value && htmlAttribute(it.value, "class")?.split(' ')?.contains(marker) == true }

private fun sliceBetweenCards(html: String, cards: List<MatchResult>, index: Int): String =
    html.substring(cards[index].range.last + 1, cards.getOrNull(index + 1)?.range?.first ?: html.length)

internal fun parseVkHtmlTracks(html: String, userId: Long): List<VkTrack> =
    dataAudio.findAll(html).mapNotNull { match ->
        val raw = match.groups[1]?.value ?: match.groups[2]?.value ?: return@mapNotNull null
        // Decode the attribute once so an entity inside a JSON string stays escaped.
        val decoded = raw.replace("&quot;", "\"").replace("&#34;", "\"").replace("&#47;", "/")
            .replace("&#39;", "'").replace("&apos;", "'").replace("&amp;", "&")
        val element = runCatching { Json.parseToJsonElement(decoded) }.getOrNull() ?: return@mapNotNull null
        val track = parseTrackArray(element, userId) ?: return@mapNotNull null
        val start = match.range.last + 1
        val end = dataAudio.find(html, start)?.range?.first ?: html.length
        val candidates = htmlArtistCredits(html.substring(start, end))
        val credits = if (track.credits.isEmpty()) {
            candidates.filter { it.name.equals(track.artist, ignoreCase = true) }
        } else {
            track.credits.map { credit ->
                val linked = candidates.filter { it.name.equals(credit.name, ignoreCase = true) }.singleOrNull()
                if (linked == null) credit else credit.copy(slug = linked.slug)
            }
        }
        track.copy(credits = credits)
    }.distinctBy { it.key }.toList()

private fun vkArtistSlug(value: String): String =
    artistPath.matchEntire(value)?.groupValues?.get(1)
        ?: value.takeIf { safeArtistSlug.matches(it) && it !in setOf(".", "..") }.orEmpty()

internal fun parseVkArtistCredits(value: List<JsonElement>?): List<VkArtist> =
    value.orEmpty().mapNotNull { raw ->
        val artist = raw as? JsonObject ?: return@mapNotNull null
        val name = artist.stringAt("name")?.let(::vkUnescape)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val slug = sequenceOf("domain", "slug", "url").mapNotNull { artist.stringAt(it) }
            .map(::vkArtistSlug).firstOrNull(String::isNotBlank).orEmpty()
        val id = artist.stringAt("id")?.takeIf { it.length <= 20 && it.all(Char::isDigit) }.orEmpty()
        VkArtist(name, slug, id = id)
    }.distinctBy(VkArtist::key)

internal fun parseVkHtmlArtists(html: String): List<VkArtist> {
    val cards = htmlCards(html, "audio_block_small_item--artist").toList()
    return cards.mapIndexedNotNull { index, card ->
        val name = htmlAttribute(card.value, "data-title")?.takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null
        val imageTag = htmlCards(sliceBetweenCards(html, cards, index), "audio_block_small_item__img")
            .firstOrNull()?.value ?: return@mapIndexedNotNull null
        val slug = htmlAttribute(imageTag, "href")?.let(::vkArtistSlug)?.takeIf(String::isNotBlank)
            ?: return@mapIndexedNotNull null
        val style = htmlAttribute(imageTag, "style").orEmpty()
        val cover = backgroundImage.find(style)?.groupValues?.get(1)?.trim().orEmpty()
        VkArtist(name, slug, cover, id = slug.takeIf { it.all(Char::isDigit) }.orEmpty())
    }.distinctBy(VkArtist::key)
}

internal fun parseVkSearchSections(html: String): Map<VkSearchKind, String> =
    VkSearchKind.entries.mapNotNull { kind ->
        val header = htmlCards(html, "CatalogBlock__search_global_${kind.blockName}_header")
            .firstOrNull() ?: return@mapNotNull null
        val next = html.indexOf("CatalogBlock__content", header.range.last + 1)
        val headerContent = html.substring(header.range.last + 1, if (next < 0) html.length else next)
        val block = openingTag.findAll(headerContent)
            .firstNotNullOfOrNull { tag ->
                htmlAttribute(tag.value, "href")?.let(searchBlockPath::matchEntire)?.groupValues?.get(1)
            } ?: return@mapNotNull null
        kind to block
    }.toMap()

internal fun parseVkSectionCursor(html: String): String? =
    htmlCards(html, "CatalogBlock__content").firstNotNullOfOrNull { card ->
        val start = htmlAttribute(card.value, "data-next")?.takeIf { catalogToken.matches(it) }
            ?: return@firstNotNullOfOrNull null
        val id = htmlAttribute(card.value, "data-id")?.takeIf { catalogToken.matches(it) }
            ?: return@firstNotNullOfOrNull null
        "$id|$start"
    }

internal fun vkOnlySearchTracks(html: String): String {
    val tracks = htmlCards(html, "CatalogBlock__search_global_audios").firstOrNull()
        ?: return if ("CatalogBlock__search_global_" in html) "" else html
    val nextBlock = html.indexOf("CatalogBlock__content", tracks.range.last + 1)
    return html.substring(tracks.range.last + 1, if (nextBlock < 0) html.length else nextBlock)
}

internal fun parseVkSearchReleases(html: String, metadata: List<VkPlaylist>): List<VkPlaylist> {
    val metadataByKey = metadata.associateBy(VkPlaylist::key)
    val cards = htmlCards(html, "audio_pl_item2").toList()
    if (cards.isEmpty()) return metadata
    val parsed = cards.mapIndexedNotNull { index, _ ->
        val content = sliceBetweenCards(html, cards, index)
        val coverTag = htmlCards(content, "audio_pl__cover").firstOrNull()?.value ?: return@mapIndexedNotNull null
        val link = htmlAttribute(coverTag, "href")?.let(releasePath::matchEntire) ?: return@mapIndexedNotNull null
        val (kind, owner, id, hash) = link.destructured
        val key = "${owner}_$id"
        val image = openingTag.findAll(content).firstOrNull { it.value.startsWith("<img ") }?.value
        val release = metadataByKey[key] ?: VkPlaylist(
            key, owner.toLongOrNull() ?: return@mapIndexedNotNull null, id.toLongOrNull() ?: return@mapIndexedNotNull null,
            image?.let { htmlAttribute(it, "alt") }?.takeIf(String::isNotBlank) ?: return@mapIndexedNotNull null,
        )
        release.copy(
            cover = release.cover.ifBlank { image?.let { htmlAttribute(it, "src") }.orEmpty() },
            accessHash = release.accessHash.ifBlank { hash },
            officialAlbum = kind == "album",
            artists = if (kind == "album") htmlArtistCredits(content) else emptyList(),
        )
    }
    return (parsed + metadata).distinctBy(VkPlaylist::key)
}

internal fun vkArtistProfile(artist: VkArtist, overview: VkSearchPage): VkArtist {
    val aliases = overview.items.asSequence().flatMap { it.credits.asSequence() }.filter {
        artist.id.isNotBlank() && it.id == artist.id
    }.map(VkArtist::slug).filter(String::isNotBlank).toSet()
    val candidates = overview.artists.filter { it.name.equals(artist.name, ignoreCase = true) }
    val match = candidates.firstOrNull { candidate ->
        candidate.slug.isNotBlank() && (candidate.slug.equals(artist.slug, ignoreCase = true) ||
            aliases.any { it.equals(candidate.slug, ignoreCase = true) }) ||
            candidate.id.isNotBlank() && candidate.id == artist.id
    } ?: candidates.singleOrNull()?.takeIf { candidate ->
        artist.slug.isBlank() && aliases.isEmpty() &&
            (artist.id.isBlank() || candidate.id.isBlank() || candidate.id == artist.id)
    }
    return match?.copy(id = match.id.ifBlank { artist.id }, cover = match.cover.ifBlank { artist.cover }) ?: artist
}

internal fun vkArtistMatches(track: VkTrack, artist: VkArtist, requireSlug: Boolean = false): Boolean =
    track.artists.any { credit ->
        when {
            artist.id.isNotBlank() && credit.id.isNotBlank() -> credit.id == artist.id
            artist.slug.isNotBlank() && credit.slug.isNotBlank() -> credit.slug.equals(artist.slug, ignoreCase = true)
            requireSlug -> false
            else -> credit.name.equals(artist.name, ignoreCase = true)
        }
    }

internal fun vkArtistAlbums(
    artist: VkArtist,
    tracks: List<VkTrack>,
    releases: List<VkPlaylist>,
    requireTrackMatch: Boolean = false,
): List<VkPlaylist> {
    val trackAlbums = tracks.mapNotNull(VkTrack::release)
    val matching = releases.filter { item ->
        item.officialAlbum && (trackAlbums.any { it.key == item.key } ||
            item.artists.any { it.key.equals(artist.key, ignoreCase = true) } ||
            !requireTrackMatch && item.author.equals(artist.name, ignoreCase = true))
    }
    return (matching + trackAlbums).distinctBy(VkPlaylist::key)
}
