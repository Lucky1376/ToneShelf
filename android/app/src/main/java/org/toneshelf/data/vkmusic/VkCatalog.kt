package org.toneshelf.data.vkmusic

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.serialization.json.*
import java.io.IOException
import java.net.URI
import java.util.Locale

// VK Music catalog format shared with the Windows 1.1.0 client.
internal data class VkTrack(
    val key: String,
    val ownerId: Long,
    val id: Long,
    val title: String,
    val artist: String,
    val durationMs: Long,
    val album: String = "",
    val thumb: String = "",
    val url: String = "",
    val actionHash: String = "",
    val urlHash: String = "",
    val credits: List<VkArtist> = emptyList(),
    val release: VkPlaylist? = null,
) {
    val artists: List<VkArtist> get() = credits.ifEmpty {
        listOfNotNull(artist.takeIf(String::isNotBlank)?.let(::VkArtist))
    }
}

// A search card and the structured section can carry different fields for the same VK track.
internal fun mergeVkTrackSources(cards: List<VkTrack>, section: List<VkTrack>): List<VkTrack> {
    if (cards.isEmpty()) return section
    if (section.isEmpty()) return cards
    val byKey = section.associateBy(VkTrack::key)
    return cards.map { card ->
        val entry = byKey[card.key] ?: return@map card
        card.copy(
            url = card.url.ifBlank { entry.url },
            actionHash = card.actionHash.ifBlank { entry.actionHash },
            urlHash = card.urlHash.ifBlank { entry.urlHash },
            release = card.release ?: entry.release,
        )
    }
}

internal data class VkPlaylist(
    val key: String,
    val ownerId: Long,
    val id: Long,
    val title: String,
    val count: Int = 0,
    val cover: String = "",
    val accessHash: String = "",
    val author: String = "",
    val officialAlbum: Boolean = false,
    val artists: List<VkArtist> = emptyList(),
    val year: Long? = null,
)

internal data class VkSearchPage(
    val items: List<VkTrack> = emptyList(),
    val cursor: String? = null,
    val artists: List<VkArtist> = emptyList(),
    val releases: List<VkPlaylist> = emptyList(),
    val blocks: Map<VkSearchKind, String> = emptyMap(),
    val profile: VkArtist? = null,
)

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

private fun htmlCards(html: String, marker: String): Sequence<MatchResult> = sequence {
    // Look up the handful of matching tags instead of tokenising the whole page for each class.
    var from = 0
    while (true) {
        val index = html.indexOf(marker, from)
        if (index < 0) break
        from = index + marker.length
        val start = html.lastIndexOf('<', index)
        if (start < 0) continue
        val tag = openingTag.matchAt(html, start) ?: continue
        if (index > tag.range.last) continue
        from = tag.range.last + 1
        if (htmlAttribute(tag.value, "class")?.split(' ')?.contains(marker) == true) yield(tag)
    }
}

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

private fun artistImage(value: String?): String? {
    val raw = value?.let(::vkUnescape)?.trim() ?: return null
    return vkMediaUri(if (raw.startsWith("//")) "https:$raw" else raw)?.toString()
}

internal fun parseVkArtistCredits(value: List<JsonElement>?): List<VkArtist> =
    value.orEmpty().mapNotNull { raw ->
        val artist = raw as? JsonObject ?: return@mapNotNull null
        val name = artist.stringAt("name")?.let(::vkUnescape)?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        val slug = sequenceOf("domain", "slug", "url").mapNotNull { artist.stringAt(it) }
            .map(::vkArtistSlug).firstOrNull(String::isNotBlank).orEmpty()
        val id = artist.stringAt("id")?.takeIf { it.length <= 20 && it.all(Char::isDigit) }.orEmpty()
        val cover = artist.arrayAt("photo").mapNotNull { it.asVkObject() }
            .sortedByDescending { it.longAt("width") ?: 0 }
            .firstNotNullOfOrNull { artistImage(it.stringAt("url")) }
            ?: artistImage(artist.stringAt("photo"))
        VkArtist(name, slug, cover.orEmpty(), id = id)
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
        VkArtist(name, slug, artistImage(cover).orEmpty(), id = slug.takeIf { it.all(Char::isDigit) }.orEmpty())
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
            artists = if (kind == "album") htmlArtistCredits(content).ifEmpty { release.artists } else emptyList(),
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

private fun vkAudioUrl(url: String?, metadata: JsonElement?, userId: Long): String {
    fun playable(value: String?): String? {
        val raw = value?.trim()?.replace("&amp;", "&") ?: return null
        val link = if (raw.startsWith("//")) "https:$raw" else raw
        val unmasked = VkUrlUnmask.unmask(link, userId)
        return unmasked.takeIf { vkStreamUri(it) != null }
    }
    playable(url)?.let { return it }
    val info = when (metadata) {
        is JsonObject -> metadata
        is JsonPrimitive -> metadata.content.trim().takeIf { it.startsWith("{") }?.let {
            runCatching { Json.parseToJsonElement(if ("&quot;" in it) vkUnescape(it) else it) as? JsonObject }.getOrNull()
        }
        else -> null
    }
    return info?.arrayAt("audio_streams")?.firstNotNullOfOrNull { stream ->
        playable((stream as? JsonPrimitive)?.contentOrNull ?: stream.asVkObject()?.stringAt("url"))
    }.orEmpty()
}

/** Parses an al_audio track array (indices fixed by the web client layout). */
internal fun parseTrackArray(element: JsonElement, userId: Long): VkTrack? {
    val array = element as? JsonArray ?: element.asVkObject()?.let { obj ->
        // Some responses deliver objects instead of arrays; normalize field-by-field.
        val id = obj.longAt("id") ?: return null
        val ownerId = obj.longAt("owner_id") ?: return null
        return VkTrack(
            key = "${ownerId}_$id", ownerId = ownerId, id = id,
            title = vkUnescape(obj.stringAt("title").orEmpty()).ifBlank { "—" },
            artist = vkUnescape(obj.stringAt("artist").orEmpty()),
            durationMs = (obj.longAt("duration") ?: 0) * 1000,
            thumb = obj.objectAt("album")?.objectAt("thumb")?.stringAt("photo_300").orEmpty(),
            album = obj.objectAt("album")?.stringAt("title")?.let(::vkUnescape).orEmpty(),
            url = vkAudioUrl(obj.stringAt("url"), obj, userId),
            credits = (parseVkArtistCredits(obj.arrayAt("main_artists")) + parseVkArtistCredits(obj.arrayAt("featured_artists")))
                .distinctBy(VkArtist::key),
            release = obj.objectAt("album")?.let(::parsePlaylist)?.copy(officialAlbum = true),
        )
    }
    if (array == null || array.size < 5) return null
    fun at(index: Int): JsonElement? = array.getOrNull(index)?.takeIf { it !is JsonNull }

    val id = (at(0) as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
    val ownerId = (at(1) as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
    val url = vkAudioUrl((at(2) as? JsonPrimitive)?.contentOrNull, at(12), userId)
    val hashes = (at(13) as? JsonPrimitive)?.content.orEmpty().split("/")
    val covers = (at(14) as? JsonPrimitive)?.content.orEmpty()
        .replace("&amp;", "&").split(",").map { it.trim() }
    val album = at(19)?.asVkObject()
    val credits = (parseVkArtistCredits(at(17)?.asVkArray()) + parseVkArtistCredits(at(18)?.asVkArray()))
        .distinctBy(VkArtist::key)
    val artistRaw = (at(4) as? JsonPrimitive)?.content.orEmpty()
    return VkTrack(
        key = "${ownerId}_$id",
        ownerId = ownerId,
        id = id,
        title = vkUnescape((at(3) as? JsonPrimitive)?.content.orEmpty()).ifBlank { "—" },
        artist = vkUnescape(artistRaw).ifBlank { credits.joinToString(", ") { it.name } },
        durationMs = ((at(5) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0) * 1000,
        album = vkUnescape(album?.stringAt("title").orEmpty()),
        thumb = (album?.objectAt("thumb")?.stringAt("photo_300")
            ?: album?.objectAt("thumb")?.stringAt("photo_270")
            ?: covers.getOrNull(1) ?: covers.getOrNull(0)).orEmpty(),
        url = url,
        actionHash = hashes.getOrNull(2).orEmpty(),
        urlHash = hashes.getOrNull(5).orEmpty(),
        credits = credits,
        release = album?.let(::parsePlaylist)?.copy(officialAlbum = true),
    )
}

internal fun JsonObject.albumYear(): Long? =
    (longAt("year") ?: longAt("release_year") ?: longAt("releaseYear"))?.takeIf { it in 1000L..9999L }

internal fun parsePlaylist(element: JsonElement): VkPlaylist? {
    val obj = element.asVkObject() ?: return null
    val id = obj.longAt("playlist_id") ?: obj.longAt("id") ?: return null
    val ownerId = obj.longAt("owner_id") ?: obj.longAt("ownerId") ?: return null
    val cover = obj.objectAt("cover") ?: obj.objectAt("thumb")
    return VkPlaylist(
        key = "${ownerId}_$id",
        ownerId = ownerId,
        id = id,
        title = vkUnescape(obj.stringAt("title").orEmpty()).ifBlank { "—" },
        count = (obj.longAt("size") ?: obj.longAt("totalCount") ?: obj.longAt("count"))?.toInt() ?: 0,
        cover = cover?.stringAt("photo_300") ?: cover?.stringAt("photo_270")
            ?: cover?.stringAt("photo_135") ?: obj.stringAt("coverUrl")
            ?: obj.stringAt("thumb").orEmpty(),
        accessHash = obj.stringAt("access_hash") ?: obj.stringAt("accessHash").orEmpty(),
        author = obj.stringAt("authorName")?.let(::vkUnescape).orEmpty(),
        year = obj.albumYear(),
        artists = parseVkArtistCredits(obj.arrayAt("main_artists")),
        officialAlbum = obj.stringAt("isOfficial") in setOf("1", "true"),
    )
}

internal fun JsonElement?.asVkArray(): JsonArray? = this as? JsonArray

internal fun vkMediaUri(url: String): URI? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    val cdn = listOf(
        "userapi.com", "vkuser.net", "vkuseraudio.net", "vkuseraudio.ru", "vkuserphoto.ru", "vkuserphoto.com",
        "vkcdn.ru", "vk-cdn.net", "mycdn.me", "vk.com", "vk.ru",
    )
    return uri.takeIf {
        it.scheme == "https" && it.userInfo == null && (it.port == -1 || it.port == 443) &&
            cdn.any { domain -> host == domain || host.endsWith(".$domain") }
    }
}

internal fun vkStreamUri(url: String): URI? = vkMediaUri(url)?.takeIf {
    !it.path.isNullOrBlank() && !it.path.contains("audio_api_unavailable")
}

internal fun JsonElement?.asVkObject() = this as? JsonObject
internal fun JsonObject.stringAt(key: String) = (this[key] as? JsonPrimitive)?.contentOrNull
internal fun JsonObject.longAt(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
internal fun JsonObject.objectAt(key: String) = this[key] as? JsonObject
internal fun JsonObject.arrayAt(key: String) = (this[key] as? JsonArray).orEmpty()

internal fun vkUnescape(text: String): String {
    if (!text.contains('&')) return text
    return text.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("&#x([0-9a-fA-F]{1,6});")) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace(Regex("&#(\\d{1,7});")) { runCatching { it.groupValues[1].toInt().toChar() }.getOrNull()?.toString() ?: "" }
}
