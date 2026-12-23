package org.toneshelf.data.vkmusic

import android.content.Context
import org.toneshelf.data.CatalogCache
import org.toneshelf.data.LibraryRefresh
import android.content.ContentValues
import android.provider.MediaStore
import android.net.Uri
import androidx.webkit.ProfileStore
import androidx.webkit.WebViewFeature
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.*
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.toneshelf.data.model.ArtistRef
import org.toneshelf.data.model.Song
import org.toneshelf.data.offline.OnlineDownloadFolders
import org.toneshelf.data.offline.OnlineDownloadSource
import org.toneshelf.data.offline.coverBytes
import org.toneshelf.data.offline.writeTrackTags
import java.io.File
import java.io.IOException
import java.io.OutputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton

internal const val VK_PROFILE = "ToneShelfVK"
private const val ENDPOINT = "https://vk.ru/al_audio.php"

// Signed VK stream links live far longer than this; the Windows proxy uses the same TTL.
private const val VK_URL_TTL = 20 * 60 * 1000L

private class ResolvedStream(val url: String, val fetchedAt: Long)

internal fun allowsVkLogin(uri: Uri): Boolean =
    uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
        uri.host in setOf("vk.ru", "vk.com", "m.vk.ru", "m.vk.com", "id.vk.ru", "id.vk.com",
            "login.vk.ru", "login.vk.com", "oauth.vk.ru", "oauth.vk.com", "vk.me")

internal class VkSignInRequired : IOException()

internal class VkStreamUnavailable : IOException("No direct VK audio stream")

internal fun vkPayload(text: String, expectedOwner: Long?): JsonObject {
    val result = try {
        Json.parseToJsonElement(text.removePrefix("<!--").trim()) as? JsonObject
    } catch (_: IllegalArgumentException) {
        null
    } ?: throw IOException("Invalid VK response")
    val owner = result.objectAt("statsMeta")?.longAt("id")
    val status = (result.arrayAt("payload").firstOrNull() as? JsonPrimitive)?.contentOrNull
    if (status == "3" || (expectedOwner != null && owner != null && owner != expectedOwner)) throw VkSignInRequired()
    if (status != "0") throw IOException("VK request rejected")
    return result
}

private fun JsonObject.body() = arrayAt("payload").getOrNull(1).asVkArray()
    ?: throw IOException("Missing VK response body")

internal fun VkArtist.localId() = id.toLongOrNull()?.takeIf { it > 0 }
    ?: (key.hashCode().toLong() and 0xffffffffL) + 1

internal fun VkTrack.song(uid: Long): Song {
    val uri = "toneshelf-vk://track/$uid/$key"
    return Song(
        id = "vk:$uid:$key", path = uri, contentUriString = uri, title = title, artist = artist,
        artistId = artists.firstOrNull()?.localId() ?: -1,
        artists = artists.mapIndexed { i, a ->
            ArtistRef(a.localId(), a.name, isPrimary = i == 0, imageUrl = vkMediaUri(a.cover)?.toString())
        },
        album = album, albumId = release?.id ?: -1, albumArtUriString = vkMediaUri(thumb)?.toString(),
        duration = durationMs.coerceAtLeast(0), mimeType = null, bitrate = null, sampleRate = null,
    )
}

@Singleton
class VkMusic @Inject constructor(
    @param:ApplicationContext private val context: Context,
    private val downloadFolders: OnlineDownloadFolders,
) {
    internal val refresh = LibraryRefresh(context, "vk")
    internal val browsePages = CatalogCache<String, VkSearchPage>()
    private val artistOverviews = CatalogCache<Pair<Long, String>, VkSearchPage>()
    private val preferences = context.getSharedPreferences("vk_music", Context.MODE_PRIVATE)
    private val owner = MutableStateFlow(preferences.getLong("uid", 0).takeIf { it > 0 })
    val uid = owner.asStateFlow()
    private val client by lazy {
        OkHttpClient.Builder().followRedirects(false).callTimeout(25, TimeUnit.SECONDS).build()
    }
    private val tracks = android.util.LruCache<String, VkTrack>(3000)
    private val resolved = android.util.LruCache<String, ResolvedStream>(256)
    private val profiles get() = ProfileStore.getInstance()

    internal suspend fun connect() {
        val result = request(null, "act" to "section", "is_layer" to "0", "section" to "all")
        val id = result.objectAt("statsMeta")?.longAt("id")?.takeIf { it > 0 } ?: throw VkSignInRequired()
        browsePages.clear()
        artistOverviews.clear()
        tracks.evictAll()
        resolved.evictAll()
        preferences.edit().putLong("uid", id).apply()
        owner.value = id
    }

    internal fun disconnect() {
        owner.value = null
        preferences.edit().remove("uid").apply()
        browsePages.clear()
        artistOverviews.clear()
        tracks.evictAll()
        resolved.evictAll()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) {
            profiles.getProfile(VK_PROFILE)?.cookieManager?.removeAllCookies(null)
        }
    }

    private suspend fun request(expected: Long?, vararg fields: Pair<String, String>): JsonObject {
        if (expected != owner.value) throw VkSignInRequired()
        val manager = withContext(Dispatchers.Main.immediate) {
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE)) throw VkSignInRequired()
            profiles.getProfile(VK_PROFILE)?.cookieManager ?: throw VkSignInRequired()
        }
        // Only the app's VK profile talks to this fixed origin. No redirects or credentials on CDN requests.
        return runInterruptible(Dispatchers.IO) {
            val form = FormBody.Builder().add("al", "1").add("claim", "0")
            fields.forEach { (key, value) -> form.add(key, value) }
            val request = Request.Builder().url(ENDPOINT)
                .header("Cookie", manager.getCookie(ENDPOINT) ?: throw VkSignInRequired())
                .header("Origin", "https://vk.ru").header("Referer", "https://vk.ru/audio")
                .header("X-Requested-With", "XMLHttpRequest").post(form.build()).build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) throw IOException("VK HTTP ${response.code}")
                val result = vkPayload(response.body.string(), expected)
                if (owner.value != expected) throw VkSignInRequired()
                response.headers("Set-Cookie").forEach { manager.setCookie(ENDPOINT, it) }
                result
            }
        }
    }

    internal suspend fun library(user: Long, cursor: String?): VkSearchPage {
        val response = if (cursor == null) {
            request(user, "act" to "section", "is_layer" to "0", "owner_id" to "$user", "section" to "all")
        } else more(user, cursor)
        return parseSection(response, user)
    }

    private suspend fun more(user: Long, cursor: String): JsonObject {
        val parts = cursor.split('|', limit = 2)
        if (parts.size != 2 || parts.any(String::isBlank)) throw IOException("Invalid VK cursor")
        return request(user, "act" to "load_catalog_section", "section_id" to parts[0], "start_from" to parts[1])
    }

    private fun parseSection(response: JsonObject, user: Long): VkSearchPage {
        val data = response.body().getOrNull(1).asVkObject() ?: return VkSearchPage()
        val playlist = data.objectAt("playlist") ?: data.objectAt("playlistData")
        val tracks = playlist?.arrayAt("list").orEmpty().mapNotNull { parseTrackArray(it, user) }
        val id = data.stringAt("section_id") ?: data.stringAt("sectionId")
        val next = data.stringAt("next_from") ?: data.stringAt("nextFrom") ?: data.stringAt("nextOffset")
            ?: playlist?.stringAt("nextOffset")
        return VkSearchPage(tracks, if (id.isNullOrBlank() || next.isNullOrBlank()) null else "$id|$next")
    }

    internal suspend fun playlists(user: Long, offset: Int): VkSearchPage {
        val result = request(user, "act" to "owner_playlists", "owner_id" to "$user",
            "is_attach" to "0", "isPlaylist" to "true", "offset" to "$offset")
        val entries = result.body().firstOrNull().asVkArray().orEmpty().mapNotNull(::parsePlaylist)
        return VkSearchPage(releases = entries, cursor = if (entries.isEmpty()) null else (offset + entries.size).toString())
    }

    internal suspend fun recommendations(user: Long): VkSearchPage {
        val result = request(user, "act" to "section", "is_layer" to "0", "owner_id" to "$user", "section" to "general")
        val list = result.body().getOrNull(1).asVkObject()?.arrayAt("playlists").orEmpty()
        val forYou = parseVkForYouPlaylist(list) ?: return VkSearchPage()
        return VkSearchPage(items = playlistTracks(user, forYou, "general"))
    }

    internal suspend fun playlistTracks(user: Long, playlist: VkPlaylist, section: String? = null): List<VkTrack> {
        val source = section ?: when {
            playlist.ownerId == user -> "my"
            playlist.ownerId < 0 -> "group_list"
            else -> "user_playlists"
        }
        val result = request(user, "act" to "load_section", "access_hash" to playlist.accessHash,
            "context" to source, "from_id" to playlist.ownerId.toString(), "is_loading_all" to "1",
            "is_preload" to "0", "offset" to "0", "owner_id" to playlist.ownerId.toString(),
            "playlist_id" to playlist.id.toString(), "type" to "playlist")
        val details = result.body().firstOrNull().asVkObject() ?: return emptyList()
        val year = playlist.year ?: details.albumYear()
        return details.arrayAt("list").orEmpty()
            .mapNotNull { parseTrackArray(it, user) }.distinctBy(VkTrack::key).map { track ->
                if (!playlist.officialAlbum) return@map track
                val release = track.release ?: playlist
                track.copy(
                    release = if (release.key == playlist.key && year != null && release.year == null)
                        release.copy(year = year) else release,
                    album = track.album.ifBlank { playlist.title },
                    thumb = track.thumb.ifBlank { playlist.cover },
                )
            }
    }

    internal suspend fun search(user: Long, query: String, cursor: String? = null): VkSearchPage {
        val response = if (cursor != null) more(user, cursor) else request(user,
            "act" to "section", "is_layer" to "0", "owner_id" to "$user", "section" to "search", "q" to query)
        val body = response.body()
        val html = when (val first = body.firstOrNull()) {
            is JsonPrimitive -> first.content
            is JsonArray -> first.joinToString("") { (it as? JsonPrimitive)?.content.orEmpty() }
            else -> ""
        }
        val page = parseSection(response, user)
        val htmlTracks = parseVkHtmlTracks(if (cursor == null) vkOnlySearchTracks(html) else html, user)
        val metadata = body.getOrNull(1).asVkObject()?.arrayAt("playlists").orEmpty().mapNotNull(::parsePlaylist)
        return VkSearchPage(
            items = mergeVkTrackSources(htmlTracks, page.items),
            cursor = parseVkSectionCursor(html) ?: page.cursor,
            artists = parseVkHtmlArtists(html),
            releases = parseVkSearchReleases(html, metadata),
            blocks = if (cursor == null) parseVkSearchSections(html) else emptyMap(),
        )
    }

    private suspend fun artistOverview(user: Long, artist: VkArtist, force: Boolean) =
        artistOverviews.load(user to artist.name, if (force) 0 else refresh.seconds) {
            search(user, artist.name)
        }

    // A portrait already shown by the picker can remain visible during a catalog refresh.
    internal fun cachedArtist(user: Long, artist: VkArtist): VkArtist? =
        artistOverviews.peek(user to artist.name)?.let { vkArtistProfile(artist, it) }

    internal suspend fun artistCover(path: String, id: Long): String? = withContext(Dispatchers.IO) {
        val user = owner.value ?: return@withContext null
        if (vkTrackKey(path, user) == null) return@withContext null
        val artist = track(path)?.artists?.firstOrNull { it.localId() == id } ?: return@withContext null
        val profile = vkArtistProfile(artist, artistOverview(user, artist, false))
        vkMediaUri(profile.cover)?.toString()?.takeIf { owner.value == user }
    }

    internal suspend fun artist(
        user: Long,
        artist: VkArtist,
        force: Boolean,
        onPreview: suspend (VkSearchPage) -> Unit,
    ): VkSearchPage = coroutineScope {
        val page = artistOverview(user, artist, force)
        val profile = vkArtistProfile(artist, page)
        val ambiguous = page.artists.count { it.name.equals(artist.name, true) } > 1
        val firstTracks = page.items.filter { vkArtistMatches(it, profile, ambiguous) }
        val firstAlbums = vkArtistAlbums(profile, firstTracks, page.releases, ambiguous)
        onPreview(VkSearchPage(items = firstTracks, releases = firstAlbums, profile = profile))
        suspend fun section(kind: VkSearchKind) = page.blocks[kind]?.let { search(user, artist.name, "$it|0") }
        val albumPage = async { section(VkSearchKind.Albums) }
        val extra = section(VkSearchKind.Tracks)?.items.orEmpty()
        val tracks = (firstTracks + extra.filter { vkArtistMatches(it, profile, ambiguous) }).distinctBy(VkTrack::key)
        val albums = vkArtistAlbums(profile, tracks, page.releases + albumPage.await()?.releases.orEmpty(), ambiguous)
        val result = VkArtistPage(profile, tracks, albums).withAlbumTracks(ambiguous) { playlistTracks(user, it) }
        VkSearchPage(items = result.tracks, releases = albums, profile = profile)
    }

    internal fun rememberTracks(user: Long, items: List<VkTrack>) {
        if (user == owner.value) items.forEach { tracks.put("$user/${it.key}", it) }
    }

    internal fun track(path: String): VkTrack? =
        tracks.get(path.removePrefix("toneshelf-vk://track/"))

    internal suspend fun download(song: Song) {
        val user = owner.value ?: throw VkSignInRequired()
        val source = OnlineDownloadSource.VK
        downloadFolders.requireWritableFolder(source)
        val url = playbackUrl(song.path)
        if (url.substringBefore('?').endsWith(".m3u8", true)) throw IOException("Streaming only")
        withContext(Dispatchers.IO) {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                val type = response.body.contentType()?.subtype
                if (response.code != 200 || type !in setOf("mpeg", "mp3", "mp4")) throw IOException("No audio")
                val extension = if (type == "mp4") "m4a" else "mp3"
                val artist = song.displayArtist.ifBlank { song.artist }
                val filename = "$artist - ${song.title}".replace('/', '_').replace('\\', '_').take(100)
                val name = "$filename.$extension"
                val mime = if (type == "mp4") "audio/mp4" else "audio/mpeg"
                val temporary = File.createTempFile("vk-download-", ".$extension", context.cacheDir)
                try {
                    runInterruptible {
                        val bytes = temporary.outputStream().buffered().use { response.body.byteStream().copyTo(it) }
                        val length = response.body.contentLength()
                        if (bytes == 0L || length >= 0 && bytes != length) throw IOException("Incomplete")
                    }
                    writeTrackTags(temporary, song.title, artist, song.album, downloadCover(song))
                    suspend fun copyAudio(output: OutputStream): Unit = runInterruptible {
                        val bytes = temporary.inputStream().buffered().use { it.copyTo(output) }
                        if (bytes != temporary.length() || owner.value != user) throw IOException("Incomplete")
                    }
                    if (downloadFolders.writeIfSelected(source, name, mime, ::copyAudio) != null) return@withContext

                    val resolver = context.contentResolver
                    val values = ContentValues().apply {
                        put(MediaStore.Audio.Media.DISPLAY_NAME, name)
                        put(MediaStore.Audio.Media.MIME_TYPE, mime)
                        put(MediaStore.Audio.Media.TITLE, song.title)
                        put(MediaStore.Audio.Media.ARTIST, artist)
                        if (song.album.isNotBlank()) put(MediaStore.Audio.Media.ALBUM, song.album)
                        put(MediaStore.Audio.Media.RELATIVE_PATH, source.defaultPath)
                        put(MediaStore.Audio.Media.IS_PENDING, 1)
                    }
                    val uri = resolver.insert(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, values)
                        ?: throw IOException("Cannot create track")
                    try {
                        (resolver.openOutputStream(uri) ?: throw IOException("Cannot open track")).use { copyAudio(it) }
                        values.clear()
                        values.put(MediaStore.Audio.Media.IS_PENDING, 0)
                        if (resolver.update(uri, values, null, null) != 1) throw IOException("Cannot publish track")
                    } catch (e: Exception) {
                        resolver.delete(uri, null, null)
                        throw e
                    }
                } finally {
                    temporary.delete()
                }
            }
        }
    }

    private fun downloadCover(song: Song): ByteArray? {
        val uri = vkMediaUri(song.albumArtUriString.orEmpty()) ?: return null
        return try {
            client.newCall(Request.Builder().url(uri.toString()).build()).execute().use { it.coverBytes() }
        } catch (_: IOException) {
            null
        }
    }

    internal suspend fun playbackUrl(path: String): String {
        val user = owner.value ?: throw VkSignInRequired()
        resolved.get(path)?.takeIf { it.fetchedAt + VK_URL_TTL > System.currentTimeMillis() }?.let { return it.url }
        val key = vkTrackKey(path, user) ?: throw VkSignInRequired()
        // The restored queue contains stable VK IDs, not the previous playback URLs.
        if (tracks.size() == 0) {
            try {
                rememberTracks(user, library(user, null).items)
            } catch (e: VkSignInRequired) {
                throw e
            } catch (_: IOException) {
                // A saved playlist track may still resolve by its own ID.
            }
        }
        val cached = track(path)
        val id = listOf(key, cached?.actionHash, cached?.urlHash).filterNot { it.isNullOrBlank() }.joinToString("_")
        val response = request(user, "act" to "reload_audio", "ids" to id)
        val entries = response.body().firstOrNull().asVkArray().orEmpty()
        if (owner.value != user) throw VkSignInRequired()
        return vkPlaybackStream(key, entries, cached, user) ?: run {
            // Serve the stale link rather than nothing, matching the Windows proxy.
            if (owner.value == user) resolved.get(path)?.url?.let { return it }
            throw VkStreamUnavailable()
        }
    }

    /**
     * Resolves queue neighbours ahead of the media session so switching to a
     * preloaded track skips the al_audio round trip (the Windows client prefetches
     * current + 2 upcoming + 2 previous the same way).
     */
    internal suspend fun prefetch(user: Long, paths: List<String>) {
        for (path in paths) {
            if (owner.value != user) return
            if (vkTrackKey(path, user) == null) continue
            val cached = resolved.get(path)
            if (cached != null && cached.fetchedAt + VK_URL_TTL > System.currentTimeMillis()) continue
            try {
                playbackUrl(path)
            } catch (_: VkSignInRequired) {
                return
            } catch (_: IOException) {
                // Best effort: the item resolves on demand at playback time.
            }
        }
    }
}

internal fun vkTrackKey(path: String, user: Long): String? {
    val prefix = "toneshelf-vk://track/$user/"
    return path.takeIf { it.startsWith(prefix) }?.removePrefix(prefix)?.takeIf { it.matches(Regex("-?[0-9]+_[0-9]+")) }
}

internal fun vkPlaybackStream(key: String, entries: List<JsonElement>, cached: VkTrack?, userId: Long): String? =
    (entries.asSequence().mapNotNull { parseTrackArray(it, userId) } + listOfNotNull(cached))
        .filter { it.key == key }
        .firstNotNullOfOrNull { vkStreamUri(it.url)?.toString() }
