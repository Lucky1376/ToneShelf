package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import pixelplayer.desktop.i18n.tr
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.nio.charset.Charset
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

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
    val explicit: Boolean = false,
    val hq: Boolean = false,
    val claimed: Boolean = false,
    val restricted: Boolean = false,
    val actionHash: String = "",
    val urlHash: String = "",
    val credits: List<VkArtist> = emptyList(),
    val release: VkPlaylist? = null,
) {
    val artists: List<VkArtist> get() = credits.ifEmpty {
        listOfNotNull(artist.takeIf(String::isNotBlank)?.let(::VkArtist))
    }
}

internal data class VkPlaylist(
    val key: String,
    val ownerId: Long,
    val id: Long,
    val title: String,
    val count: Int = 0,
    val plays: Long = 0,
    val cover: String = "",
    val accessHash: String = "",
    val author: String = "",
    val edition: String = "",
    val officialAlbum: Boolean = false,
    val artists: List<VkArtist> = emptyList(),
    val year: Long? = null,
)

internal data class VkLibraryPage(val items: List<VkTrack>, val cursor: String?)

internal data class VkSearchPage(
    val items: List<VkTrack> = emptyList(),
    val cursor: String? = null,
    val artists: List<VkArtist> = emptyList(),
    val releases: List<VkPlaylist> = emptyList(),
    val blocks: Map<VkSearchKind, String> = emptyMap(),
)

internal class VkApiException(val code: Int, message: String) : IOException(message) {
    /** VK refused the music access for this account. */
    internal val accessDenied: Boolean get() = code in ACCESS_DENIED

    private companion object {
        private val ACCESS_DENIED = setOf(7, 15, 20)
    }
}

/**
 * Music data client for the internal vk.com web endpoint (al_audio.php), the same
 * mechanism Meridius uses: a logged-in web session (cookies) + act=… commands,
 * with track URLs fetched through reload_audio and decoded by [VkUrlUnmask].
 */
internal class VkAudioClient(private val account: VkMusicAccount) {
    private val libraryPages = CatalogCache<String?, VkLibraryPage>()
    private val playlistPages = CatalogCache<Int, List<VkPlaylist>>()
    private val playlistContents = CatalogCache<Pair<String, String?>, List<VkTrack>>()
    private val recommendations = CatalogCache<Unit, VkPlaylist>()
    private val artistPages = CatalogCache<VkArtist, VkArtistPage>()
    private val searchPages = CatalogCache<String, VkSearchPage>()
    private val continuationPages = CatalogCache<String, VkSearchPage>()

    fun cachedSearchContinuation(cursor: String) = continuationPages.peek(cursor)

    suspend fun searchContinuation(cursor: String) =
        continuationPages.load(cursor, 60) { search("", cursor) }

    fun cachedSearch(query: String) = searchPages.peek(query)

    suspend fun searchOverview(query: String, refreshSeconds: Int = 60) =
        searchPages.load(query, refreshSeconds) { search(query) }

    fun cachedLibrary() = libraryPages.peek(null)
    fun cachedPlaylists() = playlistPages.peek(0)
    fun cachedPlaylist(playlist: VkPlaylist, section: String? = null) = playlistContents.peek(playlist.key to section)
    fun cachedRecommendations() = recommendations.peek(Unit)

    suspend fun libraryPage(cursor: String?, refreshSeconds: Int) =
        libraryPages.load(cursor, refreshSeconds) { library(cursor) }

    suspend fun playlistPage(offset: Int, refreshSeconds: Int) =
        playlistPages.load(offset, refreshSeconds) { playlists(offset) }

    suspend fun playlistContents(playlist: VkPlaylist, refreshSeconds: Int, section: String? = null) =
        playlistContents.load(playlist.key to section, refreshSeconds) { playlistTracks(playlist, section) }

    suspend fun recommendationPlaylist(refreshSeconds: Int): VkPlaylist = recommendations.load(Unit, refreshSeconds) {
        val userId = account.ensureSession()
        val response = runInterruptible(Dispatchers.IO) {
            callBlocking(linkedMapOf(
                "act" to "section", "is_layer" to "0", "owner_id" to userId.toString(), "section" to "general",
            ))
        }
        val responseOwner = vkLong(response["statsMeta"] as? JsonObject, "id")
        if (account.cachedUserId != userId || (responseOwner != null && responseOwner != userId)) {
            throw IOException(tr("VK не принял сессию для музыки — войди заново."))
        }
        val playlists = response.vkPayloadPair()?.second.asVkObject()?.arrayAt("playlists").orEmpty()
        parseVkForYouPlaylist(playlists) ?: throw IOException(tr("В VK пока нет подборки «Для вас»."))
    }

    suspend fun library(cursor: String?): VkLibraryPage = runInterruptible(Dispatchers.IO) { libraryBlocking(cursor) }

    internal fun libraryBlocking(cursor: String?): VkLibraryPage {
        val userId = runBlocking { account.ensureSession() }
        val response = if (cursor == null) {
            callBlocking(linkedMapOf(
                "act" to "section", "is_layer" to "0", "owner_id" to userId.toString(), "section" to "all",
            ))
        } else {
            val separator = cursor.indexOf('|')
            if (separator <= 0) return VkLibraryPage(emptyList(), null)
            callBlocking(linkedMapOf(
                "act" to "load_catalog_section",
                "section_id" to cursor.substring(0, separator),
                "start_from" to cursor.substring(separator + 1),
            ))
        }
        val responseOwner = vkLong(response["statsMeta"] as? JsonObject, "id")?.takeIf { it >= 1000 }
        if (account.cachedUserId != userId || (responseOwner != null && responseOwner != userId)) {
            throw IOException(tr("VK не принял сессию для музыки — войди заново."))
        }
        val (items, more) = parseSectionPage(response)
        if (items.isEmpty() && more == null && cursor == null) {
            // Диагностика: показываем, какие куки уходили и что вернул VK.
            val cookieNames = account.sessionCookies.header("https://vk.ru/al_audio.php")
                .split("; ").mapNotNull { c -> c.substringBefore("=").takeIf { it.isNotBlank() } }
            throw IOException(tr(
                "al_audio без списка треков. Куки: {0}. Ответ VK: {1}",
                cookieNames.joinToString(",").ifBlank { "нет" },
                response.toString().take(400),
            ))
        }
        return VkLibraryPage(items, more)
    }

    suspend fun search(query: String, cursor: String? = null, block: String? = null): VkSearchPage =
        runInterruptible(Dispatchers.IO) { searchBlocking(query, cursor, block) }

    private fun searchBlocking(query: String, cursor: String?, block: String? = null): VkSearchPage {
        val userId = runBlocking { account.ensureSession() }
        val fields = when {
            cursor != null -> {
                val parts = cursor.split('|', limit = 2)
                if (parts.size != 2 || parts.any(String::isBlank)) return VkSearchPage()
                linkedMapOf("act" to "load_catalog_section", "section_id" to parts[0], "start_from" to parts[1])
            }
            block != null -> linkedMapOf(
                "act" to "load_catalog_section", "section_id" to block, "start_from" to "0",
            )
            else -> linkedMapOf(
                "act" to "section", "is_layer" to "0", "owner_id" to userId.toString(),
                "section" to "search", "q" to query,
            )
        }
        val response = callBlocking(fields)
        val (first, data) = response.vkPayloadPair() ?: return VkSearchPage()
        val html = when (first) {
            is JsonPrimitive -> first.content
            is JsonArray -> first.joinToString("") { (it as? JsonPrimitive)?.content.orEmpty() }
            else -> ""
        }
        val structured = data.asVkObject()
        val (jsonTracks, jsonCursor) = parseSectionPage(response)
        val htmlTracks = parseVkHtmlTracks(if (block == null && cursor == null) vkOnlySearchTracks(html) else html, userId)
        val tracks = when {
            htmlTracks.isNotEmpty() -> htmlTracks
            block != null || cursor != null || "CatalogBlock__search_global_" !in html -> jsonTracks
            else -> emptyList()
        }
        val next = parseVkSectionCursor(html) ?: jsonCursor
        val artists = parseVkHtmlArtists(html)
        val creditsByName = artists.groupBy { it.name.lowercase(Locale.ROOT) }
        val metadata = structured?.arrayAt("playlists").orEmpty().mapNotNull(::parsePlaylist)
        return VkSearchPage(
            items = tracks.map { track ->
                val artist = creditsByName[track.artist.lowercase(Locale.ROOT)]?.singleOrNull()
                if (track.credits.isEmpty() && artist != null) track.copy(credits = listOf(artist)) else track
            },
            cursor = next,
            artists = artists,
            releases = parseVkSearchReleases(html, metadata),
            blocks = if (cursor == null && block == null) parseVkSearchSections(html) else emptyMap(),
        )
    }

    fun cachedArtistPage(artist: VkArtist): VkArtistPage? =
        artistPages.peek(artist) ?: cachedSearch(artist.name)?.let { overview ->
            assembleArtistPage(artist, overview)
        }

    suspend fun artistPage(
        artist: VkArtist,
        refreshSeconds: Int,
        onPreview: (VkArtistPage) -> Unit = {},
    ): VkArtistPage = artistPages.load(artist, refreshSeconds) {
        val overview = searchOverview(artist.name)
        val preview = assembleArtistPage(artist, overview)
        onPreview(preview)
        val page = coroutineScope {
            val tracks = async { artistSearchSection(artist, overview, VkSearchKind.Tracks).items }
            val releases = async { artistSearchSection(artist, overview, VkSearchKind.Albums).releases }
            assembleArtistPage(artist, overview, tracks.await(), releases.await())
        }
        page.withAlbumTracks(requireArtistIdentity = overview.hasAmbiguousArtist(artist)) { album ->
            cachedPlaylist(album) ?: playlistTracks(album, section = null)
        }
    }

    private fun VkSearchPage.hasAmbiguousArtist(artist: VkArtist) =
        artists.count { it.name.equals(artist.name, ignoreCase = true) } > 1

    private suspend fun artistSearchSection(artist: VkArtist, overview: VkSearchPage, kind: VkSearchKind): VkSearchPage {
        val block = overview.blocks[kind] ?: return VkSearchPage()
        return cachedSearchContinuation("$block|0") ?: search(artist.name, block = block)
    }

    private fun assembleArtistPage(
        artist: VkArtist,
        overview: VkSearchPage,
        moreTracks: List<VkTrack> = emptyList(),
        moreReleases: List<VkPlaylist> = emptyList(),
    ): VkArtistPage {
        val profile = vkArtistProfile(artist, overview.copy(items = overview.items + moreTracks))
        val ambiguous = overview.hasAmbiguousArtist(artist)
        val tracks = (overview.items + moreTracks).filter { vkArtistMatches(it, profile, requireSlug = ambiguous) }
            .distinctBy(VkTrack::key)
        val releases = vkArtistAlbums(profile, tracks, overview.releases + moreReleases, requireTrackMatch = ambiguous)
        return VkArtistPage(profile, tracks, releases)
    }

    /**
     * Скачивает трек в файл: локальное воспроизведение даёт мгновенную перемотку
     * (у HTTP-стрима через прокси ffmpeg сбрасывает соединение на seek). False —
     * трек не скачан (стрим HLS или VK недоступен), игрок останется на прокси-URL.
     */
    suspend fun downloadTrack(
        track: VkTrack, destination: Path, onProgress: (Float) -> Unit = {},
    ): Boolean = runInterruptible(Dispatchers.IO) {
        val key = buildString {
            append(track.ownerId).append('_').append(track.id)
            if (track.actionHash.isNotBlank()) append('_').append(track.actionHash)
            if (track.urlHash.isNotBlank()) append('_').append(track.urlHash)
        }
        val url = resolveUrlBlocking(key)
        if (url.isBlank()) {
            account.debug("downloadTrack $key: VK не дал ссылку")
            return@runInterruptible false
        }
        if (url.substringBefore('?').substringAfterLast('.').lowercase(Locale.ROOT) == "m3u8") {
            account.debug("downloadTrack $key: ссылка HLS — качать нельзя")
            return@runInterruptible false
        }
        var ok = false
        try {
            val response = send(Endpoint(vkMediaUri(url) ?: return@runInterruptible false))
            if (isAudioResponse(response) && response.statusCode() in setOf(200, 206)) {
                TimedServerBody(response.body(), Duration.ofSeconds(20)).use { input ->
                    destination.parent?.let { Files.createDirectories(it) }
                    val temp = Files.createTempFile(destination.parent, ".vk-", ".part")
                    try {
                        val length = response.headers().firstValueAsLong("Content-Length").orElse(-1)
                        if (response.statusCode() == 206 && (length <= 0 ||
                                response.headers().firstValue("Content-Range").orElse("") != "bytes 0-${length - 1}/$length")) {
                            return@runInterruptible false
                        }
                        val buffer = ByteArray(128 * 1024)
                        var received = 0L
                        var lastPercent = -1
                        Files.newOutputStream(temp).use { output ->
                            while (true) {
                                if (Thread.currentThread().isInterrupted) throw InterruptedException()
                                val count = input.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                received += count
                                if (length > 0) {
                                    val percent = (received * 100 / length).toInt().coerceIn(0, 100)
                                    if (percent != lastPercent) {
                                        onProgress(percent / 100f)
                                        lastPercent = percent
                                    }
                                }
                            }
                        }
                        if (received == 0L || (length >= 0 && received != length)) return@runInterruptible false
                        Files.move(temp, destination, java.nio.file.StandardCopyOption.REPLACE_EXISTING)
                        ok = true
                    } finally {
                        Files.deleteIfExists(temp)
                    }
                }
            } else {
                account.debug("downloadTrack $key: HTTP ${response.statusCode()}")
                response.body().use { }
            }
        } catch (e: IOException) {
            account.debug("downloadTrack $key: ошибка ${e.message}")
            ok = false
        }
        account.debug("downloadTrack $key: ${if (ok) "ok" else "не скачалось"}")
        ok
    }

    suspend fun playlists(offset: Int, count: Int = 100): List<VkPlaylist> = runInterruptible(Dispatchers.IO) {
        runBlocking { account.ensureSession() }
        val response = callBlocking(linkedMapOf(
            "act" to "owner_playlists", "is_attach" to "0", "offset" to offset.toString(),
            "owner_id" to (account.cachedUserId ?: 0).toString(), "isPlaylist" to "true",
        ))
        response.vkPayloadPair()?.first?.asVkArray()
            ?.mapNotNull(::parsePlaylist)
            ?: emptyList()
    }

    private suspend fun playlistTracks(playlist: VkPlaylist, section: String?): List<VkTrack> = runInterruptible(Dispatchers.IO) {
        val userId = runBlocking { account.ensureSession() }
        val context = section ?: when {
            playlist.ownerId == userId -> "my"
            playlist.ownerId < 0 -> "group_list"
            else -> "user_playlists"
        }
        val response = callBlocking(linkedMapOf(
            "access_hash" to playlist.accessHash,
            "act" to "load_section",
            "claim" to "0",
            "context" to context,
            "from_id" to playlist.ownerId.toString(),
            "is_loading_all" to "1",
            "is_preload" to "0",
            "offset" to "0",
            "owner_id" to playlist.ownerId.toString(),
            "playlist_id" to playlist.id.toString(),
            "type" to "playlist",
        ))
        if (section == "general") {
            val responseOwner = vkLong(response["statsMeta"] as? JsonObject, "id")
            if (account.cachedUserId != userId || (responseOwner != null && responseOwner != userId)) {
                throw IOException(tr("VK не принял сессию для музыки — войди заново."))
            }
        }
        val (first, _) = response.vkPayloadPair() ?: return@runInterruptible emptyList()
        val rawPlaylist = first.asVkObject()
        val year = playlist.year ?: rawPlaylist?.albumYear()
        val list = rawPlaylist?.getOrNull("list")?.asVkArray() ?: emptyList()
        list.mapNotNull { parseTrackArray(it, userId) }.distinctBy(VkTrack::key).map { track ->
            if (playlist.officialAlbum) {
                val credits = track.credits.map { credit ->
                    val catalogArtist = playlist.artists.singleOrNull { it.name.equals(credit.name, ignoreCase = true) }
                    if (catalogArtist == null || credit.slug.isNotBlank()) credit else credit.copy(slug = catalogArtist.slug)
                }
                val release = track.release ?: playlist
                track.copy(credits = credits,
                    release = if (release.key == playlist.key && year != null && release.year == null) release.copy(year = year) else release,
                    thumb = track.thumb.ifBlank { playlist.cover },
                    album = track.album.ifBlank { playlist.title })
            } else track
        }
    }

    /** Fresh direct URL for a proxy key ("ownerId_id[_actionHash[_urlHash]]"). */
    internal fun resolveUrlBlocking(key: String): String {
        val response = callBlocking(linkedMapOf("act" to "reload_audio", "ids" to key))
        val userId = account.cachedUserId ?: 0
        val (first, _) = response.vkPayloadPair() ?: return ""
        val list = first.asVkArray() ?: JsonArray(emptyList())
        for (element in list) {
            val track = parseTrackArray(element, userId) ?: continue
            if (track.url.isNotBlank()) return track.url
        }
        return ""
    }

    // -------- core request --------

    private fun callBlocking(fields: Map<String, String>): JsonObject {
        runBlocking { account.ensureSession() }
        val text = postForm("https://vk.ru/al_audio.php", LinkedHashMap(fields).apply {
            putIfAbsent("al", "1")
            putIfAbsent("claim", "0")
        }, mapOf("X-Requested-With" to "XMLHttpRequest"), account.sessionCookies)
        val cleaned = if (text.startsWith("<!--")) text.removePrefix("<!--") else text
        val parsed = runCatching { Json.parseToJsonElement(cleaned) }.getOrNull().asVkObject()
            ?: throw IOException(tr("Не удалось прочитать ответ VK."))
        if (cleaned.contains("Access denied", ignoreCase = true)) {
            throw VkApiException(15, tr("VK закрыл доступ к музыке для этой сессии."))
        }
        return parsed
    }

    /** Tracks + pagination cursor ("sectionId|nextFrom") of a section/load_catalog_section response. */
    private fun parseSectionPage(response: JsonObject): Pair<List<VkTrack>, String?> {
        val (_, data) = response.vkPayloadPair() ?: return emptyList<VkTrack>() to null
        val dataObject = data.asVkObject() ?: return emptyList<VkTrack>() to null
        val playlist = dataObject.sectionPlaylist()
        val trackUserId = account.cachedUserId ?: 0
        val items = playlist?.arrayAt("list").orEmpty().mapNotNull { parseTrackArray(it, trackUserId) }
        val sectionId = dataObject.stringAt("section_id") ?: dataObject.stringAt("sectionId") ?: return items to null
        val nextFrom = dataObject.stringAt("next_from") ?: dataObject.stringAt("nextFrom")
            ?: dataObject.stringAt("nextOffset") ?: playlist?.stringAt("nextOffset")
            ?: return items to null
        if (nextFrom.isBlank()) return items to null
        return items to "$sectionId|$nextFrom"
    }

    private fun JsonObject.getOrNull(key: String): JsonElement? = when (val value = this[key]) {
        null, is JsonNull -> null
        else -> value
    }
}

// ---------------------------------- parsing ----------------------------------

private fun JsonObject.vkPayloadPair(): Pair<JsonElement, JsonElement>? {
    val body = this["payload"].asVkArray()?.getOrNull(1).asVkArray() ?: return null
    return (body.firstOrNull() ?: return null) to (body.getOrNull(1) ?: JsonObject(emptyMap()))
}

private fun JsonObject.sectionPlaylist() = objectAt("playlist") ?: objectAt("playlistData")

internal fun JsonObject.vkLibraryPreview(): List<String> =
    vkPayloadPair()?.second.asVkObject()?.sectionPlaylist()?.arrayAt("list").orEmpty()
        .asSequence().mapNotNull { item ->
            fun field(key: String, index: Int) = vkUnescape(item.asVkObject()?.stringAt(key)
                ?: (item.asVkArray()?.getOrNull(index) as? JsonPrimitive)?.content.orEmpty()).trim()
            val title = field("title", 3).ifBlank { return@mapNotNull null }
            val artist = field("artist", 4)
            if (artist.isBlank()) title else "$title — $artist"
        }.take(3).toList()

/** Parses an al_audio track array (indices fixed by the web client layout). */
internal fun parseTrackArray(element: JsonElement, userId: Long): VkTrack? {
    val array = element as? JsonArray ?: element.asVkObject()?.let { obj ->
        // Some responses deliver objects instead of arrays; normalize field-by-field.
        val id = obj.longAt("id") ?: return null
        val ownerId = obj.longAt("owner_id") ?: return null
        return VkTrack(
            key = "${ownerId}_$id", ownerId = ownerId, id = id,
            title = vkUnescape(obj.stringAt("title").orEmpty()).ifBlank { tr("Без названия") },
            artist = vkUnescape(obj.stringAt("artist").orEmpty()),
            durationMs = (obj.longAt("duration") ?: 0) * 1000,
            thumb = obj.objectAt("album")?.objectAt("thumb")?.stringAt("photo_300").orEmpty(),
            album = obj.objectAt("album")?.stringAt("title")?.let(::vkUnescape).orEmpty(),
            url = obj.stringAt("url").orEmpty(),
            credits = (parseVkArtistCredits(obj.arrayAt("main_artists")) + parseVkArtistCredits(obj.arrayAt("featured_artists")))
                .distinctBy(VkArtist::key),
            release = obj.objectAt("album")?.let(::parsePlaylist)?.copy(officialAlbum = true),
        )
    }
    if (array == null || array.size < 5) return null
    fun at(index: Int): JsonElement? = array.getOrNull(index)?.takeIf { it !is JsonNull }

    val id = (at(0) as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
    val ownerId = (at(1) as? JsonPrimitive)?.content?.toLongOrNull() ?: return null
    // data-audio формат: [2] пуст, стримы — заэкранированный JSON в [12]
    val streamsRaw = (at(12) as? JsonPrimitive)?.content.orEmpty()
    val streamUrl = streamsRaw.takeIf { it.startsWith("{") }?.let { raw ->
        (runCatching { Json.parseToJsonElement(raw) }.getOrNull() as? JsonObject)
            ?.get("audio_streams")?.asVkArray()?.firstOrNull()?.asVkObject()?.stringAt("url")
    }.orEmpty()
    val rawUrl = (at(2) as? JsonPrimitive)?.content.orEmpty().ifBlank { streamUrl }
    val flags = (at(10) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0
    val hashes = (at(13) as? JsonPrimitive)?.content.orEmpty().split("/")
    val covers = (at(14) as? JsonPrimitive)?.content.orEmpty()
        .replace("&amp;", "&").split(",").map { it.trim() }
    val album = at(19)?.asVkObject()
    val url = VkUrlUnmask.unmask(rawUrl, userId)
    val credits = (parseVkArtistCredits(at(17)?.asVkArray()) + parseVkArtistCredits(at(18)?.asVkArray()))
        .distinctBy(VkArtist::key)
    val artistRaw = (at(4) as? JsonPrimitive)?.content.orEmpty()
    return VkTrack(
        key = "${ownerId}_$id",
        ownerId = ownerId,
        id = id,
        title = vkUnescape((at(3) as? JsonPrimitive)?.content.orEmpty()).ifBlank { tr("Без названия") },
        artist = vkUnescape(artistRaw).ifBlank { credits.joinToString(", ") { it.name } },
        durationMs = ((at(5) as? JsonPrimitive)?.content?.toLongOrNull() ?: 0) * 1000,
        album = vkUnescape(album?.stringAt("title").orEmpty()),
        thumb = (album?.objectAt("thumb")?.stringAt("photo_300")
            ?: album?.objectAt("thumb")?.stringAt("photo_270")
            ?: covers.getOrNull(1) ?: covers.getOrNull(0)).orEmpty(),
        url = url,
        explicit = flags and 1024L != 0L,
        hq = flags and 16L != 0L,
        claimed = flags and 4L != 0L,
        restricted = url.isBlank(),
        actionHash = hashes.getOrNull(2).orEmpty(),
        urlHash = hashes.getOrNull(5).orEmpty(),
        credits = credits,
        release = album?.let(::parsePlaylist)?.copy(officialAlbum = true),
    )
}

private fun JsonObject.albumYear(): Long? =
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
        title = vkUnescape(obj.stringAt("title").orEmpty()).ifBlank { tr("Без названия") },
        count = (obj.longAt("size") ?: obj.longAt("totalCount") ?: obj.longAt("count"))?.toInt() ?: 0,
        plays = obj.longAt("listens") ?: 0,
        cover = cover?.stringAt("photo_300") ?: cover?.stringAt("photo_270")
            ?: cover?.stringAt("photo_135") ?: obj.stringAt("coverUrl")
            ?: obj.stringAt("thumb").orEmpty(),
        accessHash = obj.stringAt("access_hash") ?: obj.stringAt("accessHash").orEmpty(),
        author = obj.stringAt("authorName")?.let(::vkUnescape).orEmpty(),
        edition = obj.stringAt("subTitle")?.let(::vkUnescape).orEmpty(),
        year = obj.albumYear(),
        officialAlbum = obj.stringAt("isOfficial") in setOf("1", "true"),
    )
}

private fun JsonElement?.asVkArray(): JsonArray? = this as? JsonArray

// ---------------------------------- URL unmasking (ExposeSource) ----------------------------------

/**
 * Restores direct audio links from `https://vk.com/audio_api_unavailable?extra=…`,
 * the same algorithm the vk.com web player and Meridius (EasyVK-AudioAPI) use.
 */
internal object VkUrlUnmask {
    private const val ALPHABET = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMN0PQRSTUVWXYZO123456789+/"

    fun unmask(rawUrl: String, userId: Long): String {
        if (!rawUrl.contains("audio_api_unavailable")) return rawUrl
        val extra = rawUrl.substringAfter("?extra=", "")
        val (masked, opsEncoded) = if (extra.isNotEmpty()) {
            val parts = extra.split("#")
            parts[0] to parts.getOrElse(1) { "" }
        } else {
            rawUrl.substringBefore("?extra") to ""
        }
        var value = vkBase64Decode(masked) ?: return rawUrl
        if (opsEncoded.isEmpty()) return value.takeIf { it.startsWith("http") } ?: rawUrl
        val decodedOps = vkBase64Decode(opsEncoded) ?: return rawUrl
        for (op in decodedOps.split('\t').reversed()) {
            val segments = op.split('\u000B')
            val name = segments.first()
            val args = segments.drop(1)
            value = when (name) {
                "v" -> value.reversed()
                "s" -> shuffle(value, args.firstOrNull()?.toIntOrNull() ?: return rawUrl)
                "i" -> shuffle(value, (args.firstOrNull()?.toIntOrNull() ?: return rawUrl) xor userId.toInt())
                else -> return rawUrl
            }
        }
        return value.takeIf { it.startsWith("http") } ?: rawUrl
    }

    /** VK's custom-alphabet base64 (alphabet with shuffled O/0/N…); returns null when undecodable. */
    private fun vkBase64Decode(input: String): String? {
        if (input.isEmpty() || input.length % 4 == 1) return null
        val bytes = ByteArray(input.length)
        var written = 0
        var bits = 0
        var count = 0
        for (char in input) {
            val index = ALPHABET.indexOf(char)
            if (index < 0) continue
            bits = if (count % 4 != 0) 64 * bits + index else index
            if (count++ % 4 != 0) {
                bytes[written++] = (255 and (bits shr (-2 * count and 6))).toByte()
            }
        }
        return String(bytes, 0, written, Charsets.ISO_8859_1)
    }

    /** The `s` operation: char permutation derived from the seed. */
    private fun shuffle(value: String, seed: Int): String {
        if (value.isEmpty()) return value
        val length = value.length
        val permutation = IntArray(length)
        var state = kotlin.math.abs(seed)
        for (o in length - 1 downTo 0) {
            state = ((length * o + length) xor (state + o)) % length
            permutation[o] = state
        }
        val chars = value.toCharArray()
        for (o in 1 until length) {
            val swapWith = permutation[length - 1 - o]
            val tmp = chars[swapWith]
            chars[swapWith] = chars[o]
            chars[o] = tmp
        }
        return String(chars)
    }
}

internal fun isVkStream(path: String): Boolean {
    if (!path.startsWith("http://127.0.0.1:")) return false
    val rest = path.removePrefix("http://127.0.0.1:")
    if (rest.substringBefore('/').toIntOrNull() == null) return false
    return rest.substringAfter('/', "").startsWith("vk")
}

/** Stable loopback URL per VK track; the real CDN link is resolved (and refreshed) per request. */
internal class VkStreamProxy internal constructor(
    private val client: VkAudioClient,
    private val playbackCache: PlaybackCache? = null,
) : AutoCloseable {
    private val closed = AtomicBoolean(false)
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val proxy = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = this@VkStreamProxy.executor
    }
    private val urls = ConcurrentHashMap<String, CachedUrl>()
    private val segments = object : LinkedHashMap<String, String>(64, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, String>?) = size > 4096
    }
    internal val baseUrl = "http://127.0.0.1:${proxy.address.port}"

    init {
        proxy.createContext("/vk/") { exchange -> proxyMedia(exchange) }
        proxy.createContext("/vkmedia/") { exchange -> proxyMediaPassThrough(exchange) }
        proxy.start()
    }

    internal fun trackUrl(track: VkTrack): String {
        val key = buildString {
            append(track.ownerId).append('_').append(track.id)
            if (track.actionHash.isNotBlank()) append('_').append(track.actionHash)
            if (track.urlHash.isNotBlank()) append('_').append(track.urlHash)
        }
        return "$baseUrl/vk/$key"
    }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        proxy.stop(0)
        executor.shutdownNow()
    }

    private fun proxyMedia(exchange: HttpExchange) {
        val method = exchange.requestMethod
        if (method != "GET" && method != "HEAD") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        val key = exchange.requestURI.rawPath.removePrefix("/vk/")
        if (!VK_KEY.matches(key) || exchange.requestURI.rawQuery != null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val range = exchange.requestHeaders.getFirst("Range")
        if (range != null && !RANGE.matches(range)) {
            exchange.sendResponseHeaders(416, -1)
            return
        }
        val cacheKey = sha256("vk:$key")
        playbackCache?.open(cacheKey)?.use { channel ->
            if (serveCached(exchange, channel, range)) return
        }
        var upstreamUrl = resolve(key)
        if (upstreamUrl.substringBefore('?').substringAfterLast('.').lowercase(Locale.ROOT) == "m3u8") {
            servePlaylist(exchange, upstreamUrl, method)
            return
        }
        var response = try {
            upstream(upstreamUrl, range)
        } catch (_: IOException) {
            exchange.sendResponseHeaders(502, -1)
            return
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        if (response.statusCode() in EXPIRED_STATUSES) {
            // The CDN link expired mid-session: force a fresh one and retry once.
            response.body().use { }
            urls.remove(key)
            upstreamUrl = try {
                freshUrl(key)
            } catch (_: IOException) {
                exchange.sendResponseHeaders(502, -1)
                return
            }
            response = try {
                upstream(upstreamUrl, range)
            } catch (_: IOException) {
                exchange.sendResponseHeaders(502, -1)
                return
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
                return
            }
        }
        if (response.statusCode() !in setOf(200, 206) || !isAudioResponse(response)) {
            if (response.statusCode() == 416) copyResponseHeader(response, exchange, "Content-Range")
            response.body().use { }
            exchange.sendResponseHeaders(if (response.statusCode() in setOf(404, 416)) response.statusCode() else 502, -1)
            return
        }
        streamUpstream(exchange, response, method, range, cacheKey)
    }

    /** Raw pass-through for HLS segments and AES keys referenced by a rewritten playlist. */
    private fun proxyMediaPassThrough(exchange: HttpExchange) {
        val method = exchange.requestMethod
        if (method != "GET" && method != "HEAD") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        val token = exchange.requestURI.rawPath.removePrefix("/vkmedia/")
        val upstreamUrl = synchronized(segments) { segments[token] }
        if (upstreamUrl == null || exchange.requestURI.rawQuery != null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val range = exchange.requestHeaders.getFirst("Range")
        val response = try {
            upstream(upstreamUrl, range)
        } catch (_: IOException) {
            exchange.sendResponseHeaders(502, -1)
            return
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        if (response.statusCode() !in setOf(200, 206)) {
            response.body().use { }
            exchange.sendResponseHeaders(502, -1)
            return
        }
        streamUpstream(exchange, response, method, range, cacheKey = null)
    }

    /** Fetches an m3u8 playlist and rewrites segment/key URIs to loopback pass-through URLs. */
    private fun servePlaylist(exchange: HttpExchange, playlistUrl: String, method: String) {
        val response = try {
            upstream(playlistUrl, range = null)
        } catch (_: IOException) {
            exchange.sendResponseHeaders(502, -1)
            return
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        if (response.statusCode() != 200) {
            response.body().use { }
            exchange.sendResponseHeaders(502, -1)
            return
        }
        val playlist = TimedServerBody(response.body(), Duration.ofSeconds(20)).use { body ->
            val bytes = body.readNBytes(4 * 1024 * 1024 + 1)
            if (bytes.size > 4 * 1024 * 1024) throw IOException(tr("VK вернул слишком большой плейлист."))
            val charset = vkContentCharset(response) ?: Charsets.UTF_8
            String(bytes, charset)
        }
        val rewritten = playlist.lines().joinToString("\n") { line ->
            val trimmed = line.trim()
            when {
                trimmed.isEmpty() || trimmed.startsWith("#") -> {
                    // Rewrite URI="…" attributes (AES keys) but keep directives.
                    if (trimmed.startsWith("#") && trimmed.contains("URI=\"")) {
                        trimmed.replace(Regex("URI=\"([^\"]+)\"")) { match ->
                            "URI=\"${passThroughUrl(playlistUrl, match.groupValues[1])}\""
                        }
                    } else trimmed
                }
                else -> passThroughUrl(playlistUrl, trimmed)
            }
        }
        val payload = rewritten.toByteArray(Charsets.UTF_8)
        exchange.responseHeaders.set("Content-Type", "application/vnd.apple.mpegurl")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        exchange.responseHeaders.set("X-Content-Type-Options", "nosniff")
        if (method == "HEAD") {
            exchange.responseHeaders.set("Content-Length", payload.size.toString())
            exchange.sendResponseHeaders(200, -1)
        } else {
            exchange.sendResponseHeaders(200, payload.size.toLong())
            exchange.responseBody.use { it.write(payload) }
        }
    }

    private fun passThroughUrl(playlistUrl: String, reference: String): String {
        val absolute = runCatching { URI(playlistUrl).resolve(reference).toString() }.getOrNull()
        val uri = absolute?.let(::vkMediaUri) ?: throw IOException(tr("Трек недоступен в VK."))
        val token = UUID.randomUUID().toString()
        synchronized(segments) { segments[token] = uri.toString() }
        return "$baseUrl/vkmedia/$token"
    }

    private fun streamUpstream(
        exchange: HttpExchange,
        response: HttpResponse<InputStream>,
        method: String,
        range: String?,
        cacheKey: String?,
    ) {
        TimedServerBody(response.body(), Duration.ofSeconds(20)).use { body ->
            exchange.responseHeaders.set("X-Content-Type-Options", "nosniff")
            exchange.responseHeaders.set("Cache-Control", "no-store")
            // VK-CDN не шлёт Accept-Ranges; без него ffmpeg считает поток незeekable
            // и при перемотке уходит в drain с повторным запросом на том же сокете —
            // что заканчивается сбросом соединения. Явно объявляем поддержку Range.
            exchange.responseHeaders.set("Accept-Ranges", "bytes")
            for (name in MEDIA_HEADERS) copyResponseHeader(response, exchange, name)
            val length = response.headers().firstValueAsLong("Content-Length").orElse(-1)
            if (method == "HEAD") {
                copyResponseHeader(response, exchange, "Content-Length")
                exchange.sendResponseHeaders(response.statusCode(), -1)
                return
            }
            exchange.sendResponseHeaders(response.statusCode(), length.coerceAtLeast(0))
            val completeLength = if (cacheKey != null) fullResponseLength(response, length) else null
            val pending = if (cacheKey != null && completeLength != null) playbackCache?.begin(cacheKey, completeLength) else null
            try {
                pending.use {
                    exchange.responseBody.use { output ->
                        if (pending == null) body.transferTo(output)
                        else {
                            val buffer = ByteArray(64 * 1024)
                            while (true) {
                                val count = body.read(buffer)
                                if (count < 0) break
                                output.write(buffer, 0, count)
                                pending.append(buffer, count)
                            }
                        }
                    }
                    pending?.commit()
                }
            } catch (_: IOException) {
                // Seeking and advancing a track can close the decoder's current request.
            }
        }
    }

    private fun resolve(key: String): String {
        val cached = urls[key]
        if (cached != null && cached.fetchedAt + URL_TTL > System.currentTimeMillis()) return cached.url
        return try {
            freshUrl(key)
        } catch (e: IOException) {
            cached?.url ?: throw e // serve the stale link rather than nothing
        }
    }

    private fun freshUrl(key: String): String = client.resolveUrlBlocking(key)
        .also { url -> if (url.isNotBlank()) urls[key] = CachedUrl(url, System.currentTimeMillis()) }
        .ifBlank { throw IOException(tr("Трек недоступен в VK.")) }

    private fun upstream(url: String, range: String?, redirects: Int = 0): HttpResponse<InputStream> {
        val uri = vkMediaUri(url) ?: throw IOException(tr("Трек недоступен в VK."))
        val response = send(Endpoint(uri), range = range)
        if (response.statusCode() in 300..399 && redirects < 2) {
            response.body().use { }
            val location = response.headers().firstValue("Location").orElse(null) ?: return response
            return upstream(uri.resolve(location).toString(), range, redirects + 1)
        }
        return response
    }

    private fun serveCached(exchange: HttpExchange, input: SeekableByteChannel, range: String?): Boolean {
        val size = try { input.size() } catch (_: IOException) { return false }
        if (size == 0L) return false
        val startText = range?.substringAfter("bytes=")?.substringBefore('-').orEmpty()
        val endText = range?.substringAfter('-').orEmpty()
        val endNumber = endText.toLongOrNull()
        val start = when {
            range == null -> 0
            startText.isEmpty() -> if (endNumber == null || endNumber == 0L) size else (size - endNumber).coerceAtLeast(0)
            else -> startText.toLongOrNull() ?: size
        }
        val end = if (startText.isEmpty()) size - 1 else (endNumber ?: Long.MAX_VALUE).coerceAtMost(size - 1)
        if (start > end) {
            exchange.responseHeaders.set("Content-Range", "bytes */$size")
            exchange.sendResponseHeaders(416, -1)
            return true
        }
        try { input.position(start) } catch (_: IOException) { return false }
        val length = end - start + 1
        val head = exchange.requestMethod == "HEAD"
        exchange.responseHeaders.set("Content-Type", "audio/mpeg")
        exchange.responseHeaders.set("Accept-Ranges", "bytes")
        exchange.responseHeaders.set("X-Content-Type-Options", "nosniff")
        exchange.responseHeaders.set("Cache-Control", "no-store")
        if (range != null) exchange.responseHeaders.set("Content-Range", "bytes $start-$end/$size")
        if (head) exchange.responseHeaders.set("Content-Length", length.toString())
        exchange.sendResponseHeaders(if (range == null) 200 else 206, if (head) -1 else length)
        if (!head) exchange.responseBody.use { output ->
            val buffer = ByteBuffer.allocate(64 * 1024)
            var remaining = length
            while (remaining > 0) {
                buffer.clear()
                buffer.limit(minOf(remaining, buffer.capacity().toLong()).toInt())
                val count = input.read(buffer)
                if (count < 0) break
                output.write(buffer.array(), 0, count)
                remaining -= count
            }
        }
        return true
    }

    private fun fullResponseLength(response: HttpResponse<InputStream>, length: Long): Long? {
        val headers = response.headers()
        val encoding = headers.firstValue("Content-Encoding").orElse("identity")
        if (!encoding.equals("identity", ignoreCase = true)) return null
        val contentRange = headers.firstValue("Content-Range").orElse(null)
        if (response.statusCode() == 200) {
            if (contentRange != null) return null
            if (length < 0 && response.version() == java.net.http.HttpClient.Version.HTTP_1_1 &&
                !headers.firstValue("Transfer-Encoding").orElse("").equals("chunked", ignoreCase = true)
            ) return null
            return length
        }
        val match = COMPLETE_RANGE.matchEntire(contentRange ?: return null) ?: return null
        val end = match.groupValues[1].toLongOrNull() ?: return null
        val total = match.groupValues[2].toLongOrNull() ?: return null
        return total.takeIf { end == it - 1 && (length < 0 || length == it) }
    }

    private data class CachedUrl(val url: String, val fetchedAt: Long)

    private companion object {
        const val URL_TTL = 20 * 60 * 1000L
        val VK_KEY = Regex("[0-9]{1,20}(_[0-9A-Za-z]{1,64}){0,3}")
        val EXPIRED_STATUSES = setOf(403, 404, 410)
        val RANGE = Regex("bytes=[0-9]{0,20}-[0-9]{0,20}")
        val COMPLETE_RANGE = Regex("bytes 0-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)
        val MEDIA_HEADERS = listOf("Content-Type", "Content-Range", "Accept-Ranges")

        private fun copyResponseHeader(response: HttpResponse<InputStream>, exchange: HttpExchange, name: String) {
            response.headers().firstValue(name).ifPresent { exchange.responseHeaders.set(name, it) }
        }

        private fun String.matchContentCharset(): String? =
            substringAfter("charset=", "").substringBefore(';').trim().takeIf { it.isNotEmpty() }
    }
}

private fun isAudioResponse(response: HttpResponse<InputStream>): Boolean {
    val type = response.headers().firstValue("Content-Type").orElse("application/octet-stream")
        .substringBefore(';').trim().lowercase(Locale.ROOT)
    return type.startsWith("audio/") ||
        type in setOf("application/octet-stream", "application/ogg", "video/webm", "video/mp4")
}

internal fun vkImageUri(url: String): URI? = vkMediaUri(url)

private fun vkMediaUri(url: String): URI? {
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

private fun vkContentCharset(response: HttpResponse<InputStream>): java.nio.charset.Charset? {
    val contentType = response.headers().firstValue("Content-Type").orElse("")
    val name = Regex("charset=([a-zA-Z0-9_-]+)").find(contentType)?.groupValues?.get(1) ?: return null
    return runCatching { Charset.forName(name) }.getOrNull()
}
