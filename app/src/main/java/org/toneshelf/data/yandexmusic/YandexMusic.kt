package org.toneshelf.data.yandexmusic

import android.content.Context
import org.toneshelf.data.CatalogCache
import org.toneshelf.data.LibraryRefresh
import android.util.LruCache
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.toneshelf.data.model.ArtistRef
import org.toneshelf.data.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import java.io.IOException
import java.net.URI
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import javax.xml.parsers.DocumentBuilderFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

private const val MUSIC_API = "https://api.music.yandex.net"
private const val PAGE_SIZE = 30
private val musicTrackPath = Regex("""toneshelf-yandex://track/([0-9]+(?::[0-9]+)?)""")
private val trackId = Regex("""[0-9]+(?::[0-9]+)?""")
private val numericId = Regex("""[0-9]+""")

data class YandexProfile(val uid: Long, val name: String, val hasPlus: Boolean)
internal data class YandexPlaylist(val kind: Long, val title: String, val cover: String?, val trackCount: Long?)
internal data class YandexTrack(val track: Song, val cover: String?, val artists: List<YandexRelease>)
internal data class YandexTrackPage(
    val tracks: List<YandexTrack>,
    val nextPage: Int?,
    val release: YandexRelease? = null,
)
internal enum class YandexCatalog(val type: String, val label: String) {
    TRACK("track", "Треки"), ALBUM("album", "Альбомы"), ARTIST("artist", "Артисты"),
    PLAYLIST("playlist", "Плейлисты"),
}
internal data class YandexRelease(
    val id: Long,
    val title: String,
    val catalog: YandexCatalog,
    val owner: Long? = null,
    val cover: String? = null,
    val attribution: String? = null,
    val trackCount: Long? = null,
    val year: Long? = null,
    val edition: YandexEdition? = null,
)
internal enum class YandexEdition(val label: String) {
    ALBUM("Альбомы"), EP("Мини-альбомы"), SINGLE("Синглы"), COMPILATION("Сборники"),
}
internal data class YandexArtistLink(val title: String, val url: String)
internal data class YandexArtist(
    val artist: YandexRelease,
    val popular: List<YandexTrack>,
    val latest: List<YandexRelease>,
    val releases: List<YandexRelease>,
    val appearances: List<YandexRelease>,
    val similar: List<YandexRelease>,
    val playlists: List<YandexRelease>,
    val listeners: Long?,
    val description: String?,
    val links: List<YandexArtistLink>,
    val videos: List<YandexArtistLink>,
)
internal data class YandexReleasePage(val entries: List<YandexRelease>, val nextPage: Int?)
internal data class YandexWaveCursor(val sessionId: String, val requested: List<String>)
internal data class YandexWave(val tracks: List<YandexTrack>, val cursor: YandexWaveCursor?)

enum class YandexFailure { TOKEN, SUBSCRIPTION, NO_STREAM, REQUEST }

class YandexMusicException internal constructor(val reason: YandexFailure) : IOException(reason.name)

@Singleton
class YandexMusic @Inject constructor(@ApplicationContext private val context: Context) {
    private class Session(val token: String, val profile: YandexProfile, val expiresAt: Long)
    private val sessionLock = Any()
    private val artistCovers = LruCache<Long, String>(128)
    private var restored = false
    private val mutableReady = MutableStateFlow(false)
    val ready = mutableReady.asStateFlow()
    private val client = OkHttpClient.Builder()
        .callTimeout(15, TimeUnit.SECONDS)
        .connectTimeout(8, TimeUnit.SECONDS)
        .followRedirects(false)
        .followSslRedirects(false)
        .build()

    @Suppress("DEPRECATION")
    private val credentials by lazy {
        EncryptedSharedPreferences.create(
            context, "toneshelf_yandex_music",
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
        )
    }

    @Volatile private var session: Session? = null
    private val mutableProfile = MutableStateFlow<YandexProfile?>(null)
    val profile = mutableProfile.asStateFlow()
    internal val refresh = LibraryRefresh(context, "yandex")
    private val likesPages = CatalogCache<Pair<Long, Int>, YandexTrackPage>()
    private val playlistPages = CatalogCache<Long, List<YandexPlaylist>>()
    private val likesLock = Mutex()
    private val mutableLikedIds = MutableStateFlow<Set<String>?>(null)
    val likedIds = mutableLikedIds.asStateFlow()

    suspend fun restore() = withContext(Dispatchers.IO) {
        synchronized(sessionLock) {
            if (restored) return@synchronized
            restored = true
            try {
                val token = credentials.getString("token", null)
                val uid = credentials.getLong("uid", 0L)
                val expiresAt = credentials.getLong("expires_at", 0L)
                if (token != null && uid > 0 && expiresAt > System.currentTimeMillis()) {
                    val profile = YandexProfile(
                        uid, credentials.getString("name", "").orEmpty(),
                        credentials.getBoolean("plus", false),
                    )
                    setSession(Session(token, profile, expiresAt))
                }
            } catch (_: IOException) {
                // A failed credential read leaves the service disconnected.
            } catch (_: java.security.GeneralSecurityException) {
                // Restores can invalidate device-bound credentials.
            } finally {
                mutableReady.value = true
            }
        }
    }

    internal suspend fun connect(token: String, expiresInSeconds: Long) = withContext(Dispatchers.IO) {
        val profile = accountStatus(token)
        val expiry = System.currentTimeMillis() + expiresInSeconds.coerceIn(1, 366L * 24 * 3600) * 1000
        synchronized(sessionLock) {
            if (!credentials.edit()
                    .putString("token", token)
                    .putLong("uid", profile.uid)
                    .putString("name", profile.name)
                    .putBoolean("plus", profile.hasPlus)
                    .putLong("expires_at", expiry)
                    .commit()
            ) throw IOException("Could not save credentials")
            restored = true
            setSession(Session(token, profile, expiry))
            mutableReady.value = true
        }
    }

    internal suspend fun disconnect() = withContext(Dispatchers.IO) {
        synchronized(sessionLock) {
            if (!credentials.edit().clear().commit()) throw IOException("Could not clear credentials")
            restored = true
            setSession(null)
            mutableReady.value = true
        }
    }

    internal suspend fun search(query: String, page: Int = 0): YandexTrackPage = runInterruptible(Dispatchers.IO) {
        val token = authenticated().token
        val search = fetch("/search?type=track&page=$page&text=" + encode(query), token)
        val tracks = search.field("tracks")
        val results = tracks.field("results").array()
        val parsed = results.mapNotNull(::parseTrack)
        val directTracks = if (page == 0 && parsed.none { it.searchMatchPriority(query) < 2 }) {
            val artist = parsed.firstNotNullOfOrNull { hit ->
                hit.artists.firstOrNull { it.title.equals(query, ignoreCase = true) }
            }
            artist?.let { exact ->
                try {
                    fetch("/artists/${exact.id}/brief-info", token).field("popularTracks").array()
                        .mapNotNull(::parseTrack)
                        .filter { it.artists.firstOrNull()?.id == exact.id }
                        .take(5)
                } catch (_: IOException) {
                    emptyList()
                }
            }.orEmpty()
        } else emptyList()
        val ranked = (parsed + directTracks).distinctBy { it.track.path }.sortedBy { it.searchMatchPriority(query) }
        YandexTrackPage(ranked, nextYandexPage(tracks, page, results.size, pageSize(search)))
    }

    internal suspend fun searchReleases(query: String, catalog: YandexCatalog, page: Int = 0): YandexReleasePage =
        runInterruptible(Dispatchers.IO) {
            val type = catalog.type
            val search = fetch("/search?type=$type&page=$page&text=" + encode(query), authenticated().token)
            val result = search.field(type + "s")
            val items = result.field("results").array()
            val entries = items.mapNotNull { item -> parseRelease(item, catalog) }
            YandexReleasePage(entries, nextYandexPage(result, page, items.size, pageSize(search)))
        }

    internal suspend fun artistCover(id: Long): String? =
        artistCovers.get(id) ?: artist(id).artist.cover

    internal suspend fun artist(id: Long): YandexArtist = runInterruptible(Dispatchers.IO) {
        val result = fetch("/artists/$id/brief-info", authenticated().token)
        val info = result.field("artist")
        val entry = parseRelease(info, YandexCatalog.ARTIST) ?: throw YandexMusicException(YandexFailure.REQUEST)
        entry.cover?.let { artistCovers.put(id, it) }
        fun releases(key: String, catalog: YandexCatalog = YandexCatalog.ALBUM) =
            result.field(key).array().mapNotNull { parseRelease(it, catalog) }.distinctBy { it.id to it.owner }
        val description = info.field("description").field("text").str()
            ?: result.field("description").field("text").str()
        YandexArtist(
            artist = entry,
            popular = result.field("popularTracks").array().mapNotNull(::parseTrack).distinctBy { it.track.path },
            latest = releases("lastReleases"),
            releases = releases("albums"),
            appearances = releases("alsoAlbums"),
            similar = releases("similarArtists", YandexCatalog.ARTIST),
            playlists = releases("playlists", YandexCatalog.PLAYLIST),
            listeners = result.field("stats").field("lastMonthListeners").number(),
            description = description?.takeIf(String::isNotBlank),
            links = (result.field("links").array() + info.field("links").array())
                .mapNotNull { parseArtistLink(it, "url") }.distinctBy(YandexArtistLink::url),
            videos = (result.field("videos").array() + result.field("clips").array())
                .mapNotNull { parseArtistLink(it, "embedUrl") ?: parseArtistLink(it, "url") }
                .distinctBy(YandexArtistLink::url),
        )
    }

    internal suspend fun artistReleases(id: Long, page: Int = 0): YandexReleasePage = runInterruptible(Dispatchers.IO) {
        val result = fetch("/artists/$id/direct-albums?sort-by=year&page=$page&page-size=30", authenticated().token)
        val items = result.field("albums").array()
        YandexReleasePage(items.mapNotNull { parseRelease(it, YandexCatalog.ALBUM) },
            nextYandexPage(result, page, items.size))
    }

    internal suspend fun release(release: YandexRelease, page: Int = 0): YandexTrackPage = runInterruptible(Dispatchers.IO) {
        val token = authenticated().token
        val id = release.id
        when (release.catalog) {
            YandexCatalog.ALBUM -> {
                val album = fetch("/albums/$id/with-tracks", token)
                val tracks = album.field("volumes").array().flatMap { it.array() }.mapNotNull(::parseTrack)
                YandexTrackPage(tracks, null, parseRelease(album, YandexCatalog.ALBUM))
            }
            YandexCatalog.ARTIST -> artistTracksPage(id, page, token)
            YandexCatalog.PLAYLIST -> {
                val owner = release.owner ?: authenticated().profile.uid
                val items = playlistTracks(owner, id, token)
                YandexTrackPage(items, null, release.copy(trackCount = items.size.toLong()))
            }
            YandexCatalog.TRACK -> YandexTrackPage(emptyList(), null)
        }
    }

    internal suspend fun allArtistTracks(id: Long): List<YandexTrack> = runInterruptible(Dispatchers.IO) {
        val connected = authenticated()
        val tracks = linkedMapOf<String, YandexTrack>()
        var page: Int? = 0
        while (page != null) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            val result = artistTracksPage(id, page, connected.token)
            val previousSize = tracks.size
            for (item in result.tracks) tracks.putIfAbsent(item.track.path, item)
            // Backends that repeat the previous page must not keep the queue loading forever.
            if (result.tracks.isNotEmpty() && tracks.size == previousSize) break
            page = result.nextPage
        }
        if (session !== connected) throw YandexMusicException(YandexFailure.TOKEN)
        tracks.values.toList()
    }

    private fun artistTracksPage(id: Long, page: Int, token: String): YandexTrackPage {
        val result = fetch("/artists/$id/tracks?page=$page&page-size=50", token)
        val items = result.field("tracks").array()
        return YandexTrackPage(items.mapNotNull(::parseTrack), nextYandexPage(result, page, items.size, 50))
    }

    internal suspend fun createPlaylist(title: String) = runInterruptible(Dispatchers.IO) {
        val connected = authenticated()
        val created = fetch("/users/" + connected.profile.uid + "/playlists/create", connected.token,
            "title=" + encode(title.trim()) + "&visibility=private")
        playlistPages.clear()
        if (created.field("kind").number() == null) throw YandexMusicException(YandexFailure.REQUEST)
    }

    internal suspend fun addToPlaylist(kind: Long, song: Song): Boolean = runInterruptible(Dispatchers.IO) {
        val connected = authenticated()
        val path = "/users/" + connected.profile.uid + "/playlists/$kind"
        val id = yandexTrackId(song.path)?.substringBefore(':')?.toLongOrNull()
            ?: throw YandexMusicException(YandexFailure.REQUEST)
        val current = fetch(path, connected.token)
        val form = playlistInsertForm(current, kind, id, song.albumId) ?: return@runInterruptible false
        if (session !== connected) throw YandexMusicException(YandexFailure.TOKEN)
        val changed = fetch("$path/change", connected.token, form)
        playlistPages.clear()
        if (!changed.containsTrack(id) && !fetch(path, connected.token).containsTrack(id)) {
            throw YandexMusicException(YandexFailure.REQUEST)
        }
        true
    }

    internal suspend fun refreshLikedIds() = likesLock.withLock {
        runInterruptible(Dispatchers.IO) { readLikes(authenticated()) }
        Unit
    }

    internal suspend fun toggleLiked(track: Song, remove: Boolean = false): Boolean = likesLock.withLock {
        runInterruptible(Dispatchers.IO) {
            val id = yandexTrackId(track.path) ?: throw YandexMusicException(YandexFailure.REQUEST)
            val connected = authenticated()
            val current = mutableLikedIds.value ?: run {
                readLikes(connected)
                mutableLikedIds.value.orEmpty()
            }
            val key = id.substringBefore(':')
            if (remove && key !in current) return@runInterruptible false
            val liked = key !in current
            val action = if (liked) "add-multiple" else "remove"
            fetch("/users/" + connected.profile.uid + "/likes/tracks/$action", connected.token, "track-ids=" + encode(id))
            likesPages.clear()
            if (session === connected) mutableLikedIds.value = if (liked) current + key else current - key
            liked
        }
    }

    internal suspend fun likes(page: Int = 0, force: Boolean = false): YandexTrackPage = likesLock.withLock {
        val connected = authenticated()
        if (force) likesPages.clear()
        likesPages.load(connected.profile.uid to page, refresh.seconds) {
            runInterruptible(Dispatchers.IO) {
                val refs = readLikes(connected)
                val ids = refs.drop(page * PAGE_SIZE).take(PAGE_SIZE)
                val tracks = tracksById(ids, connected.token)
                YandexTrackPage(tracks, (page + 1).takeIf { it * PAGE_SIZE < refs.size })
            }
        }
    }

    internal suspend fun allLikedTracks(): List<YandexTrack> = runInterruptible(Dispatchers.IO) {
        val connected = authenticated()
        val refs = readLikes(connected)
        val tracks = refs.chunked(PAGE_SIZE).flatMap { ids ->
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            tracksById(ids, connected.token)
        }
        if (session !== connected) throw YandexMusicException(YandexFailure.TOKEN)
        tracks
    }

    private fun tracksById(ids: List<String>, token: String): List<YandexTrack> =
        if (ids.isEmpty()) emptyList() else fetch(
            "/tracks?track-ids=" + encode(ids.joinToString(",")), token,
        ).array().mapNotNull(::parseTrack)

    private fun readLikes(connected: Session): List<String> {
        val refs = fetch("/users/" + connected.profile.uid + "/likes/tracks", connected.token)
            .field("library").field("tracks").array().mapNotNull { item ->
                val id = item.field("id").str()?.takeIf(numericId::matches) ?: return@mapNotNull null
                val album = item.field("albumId").str()?.takeIf(numericId::matches)
                if (album == null) id else "$id:$album"
            }
        if (session === connected) mutableLikedIds.value = refs.mapTo(hashSetOf()) { it.substringBefore(':') }
        return refs
    }

    internal suspend fun playlists(force: Boolean = false): List<YandexPlaylist> {
        val connected = authenticated()
        return playlistPages.load(connected.profile.uid, if (force) 0 else refresh.seconds) {
            loadPlaylists(connected)
        }
    }

    private suspend fun loadPlaylists(connected: Session): List<YandexPlaylist> = runInterruptible(Dispatchers.IO) {
        fetch("/users/" + connected.profile.uid + "/playlists/list", connected.token).array().mapNotNull { item ->
            val kind = item.field("kind").number() ?: return@mapNotNull null
            val title = item.field("title").str()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
            YandexPlaylist(kind, title, yandexCover(item), item.field("trackCount").number())
        }
    }

    internal suspend fun playlist(kind: Long): List<YandexTrack> = runInterruptible(Dispatchers.IO) {
        val connected = authenticated()
        playlistTracks(connected.profile.uid, kind, connected.token)
    }

    private fun playlistTracks(owner: Long, kind: Long, token: String): List<YandexTrack> =
        fetch("/users/$owner/playlists/$kind", token)
            .field("tracks").array().mapNotNull { parseTrack(it.field("track")) }

    internal suspend fun wave(after: YandexWaveCursor? = null): YandexWave = runInterruptible(Dispatchers.IO) {
        val connected = authenticated()
        if (!connected.profile.hasPlus) throw YandexMusicException(YandexFailure.SUBSCRIPTION)
        val result = if (after == null) {
            fetch("/rotor/session/new", connected.token,
                """{"seeds":["user:onyourwave"],"interactive":true,"includeTracksInResponse":true}""")
        } else {
            val queue = JsonArray(after.requested.map(::JsonPrimitive))
            fetch("/rotor/session/" + encode(after.sessionId) + "/tracks", connected.token,
                JsonObject(mapOf("queue" to queue)).toString())
        }
        if (result.field("unknownSession").flag() == true || result.field("terminated").flag() == true) {
            throw YandexMusicException(YandexFailure.REQUEST)
        }
        val tracks = result.field("sequence").array().mapNotNull { parseTrack(it.field("track")) }
        val id = after?.sessionId ?: result.field("radioSessionId").str()
        if (id.isNullOrBlank() || tracks.isEmpty()) throw YandexMusicException(YandexFailure.REQUEST)
        val requested = (after?.requested.orEmpty() + tracks.mapNotNull { yandexTrackId(it.track.path) })
            .distinct().takeLast(100)
        YandexWave(tracks, YandexWaveCursor(id, requested))
    }

    fun playbackUrl(source: String): String {
        val id = yandexTrackId(source) ?: throw YandexMusicException(YandexFailure.NO_STREAM)
        val connected = authenticated()
        if (!connected.profile.hasPlus) throw YandexMusicException(YandexFailure.SUBSCRIPTION)
        val variant = fetch("/tracks/$id/download-info", connected.token).array()
            .filter { it.field("codec").str() == "mp3" && it.field("preview").flag() == false }
            .sortedByDescending { it.field("bitrateInKbps").number() ?: 0L }
            .firstNotNullOfOrNull { yandexCdn(it.field("downloadInfoUrl").str()) }
            ?: throw YandexMusicException(YandexFailure.NO_STREAM)
        val manifest = request(variant, null, null)
        val stream = yandexStreamFromManifest(manifest)
        if (session !== connected) throw YandexMusicException(YandexFailure.TOKEN)
        return stream
    }

    private fun setSession(value: Session?) {
        likesPages.clear()
        playlistPages.clear()
        mutableLikedIds.value = null
        session = value
        mutableProfile.value = value?.profile
    }

    private fun authenticated(): Session {
        val current = session ?: throw YandexMusicException(YandexFailure.TOKEN)
        if (current.expiresAt <= System.currentTimeMillis()) {
            invalidate(current.token)
            throw YandexMusicException(YandexFailure.TOKEN)
        }
        return current
    }

    private fun invalidate(token: String) {
        synchronized(sessionLock) {
            if (session?.token == token) {
                credentials.edit().clear().apply()
                setSession(null)
            }
        }
    }

    private fun accountStatus(token: String): YandexProfile {
        val result = fetch("/account/status", token)
        val account = result.field("account")
        val uid = account.field("uid").number()?.takeIf { it > 0 }
            ?: throw YandexMusicException(YandexFailure.TOKEN)
        val name = listOf("displayName", "fullName", "login").firstNotNullOfOrNull { key ->
            account.field(key).str()?.takeIf(String::isNotBlank)
        }.orEmpty()
        return YandexProfile(uid, name, result.field("plus").field("hasPlus").flag() == true)
    }

    private fun fetch(path: String, token: String, form: String? = null): JsonElement {
        val body = request(URI.create(MUSIC_API + path), token, form)
        val response = try {
            Json.parseToJsonElement(body)
        } catch (_: IllegalArgumentException) {
            throw YandexMusicException(YandexFailure.REQUEST)
        }
        return response.field("result") ?: throw YandexMusicException(YandexFailure.REQUEST)
    }

    private fun request(uri: URI, token: String?, form: String?): String {
        if (token != null && uri.host != "api.music.yandex.net") {
            throw YandexMusicException(YandexFailure.REQUEST)
        }
        val builder = Request.Builder().url(uri.toString())
        if (token != null) builder.header("Authorization", "OAuth $token")
        if (form != null) {
            val contentType = if (form.startsWith('{')) "application/json" else "application/x-www-form-urlencoded"
            builder.post(form.toRequestBody(contentType.toMediaType()))
        }
        client.newCall(builder.build()).execute().use { response ->
            return when (response.code) {
                200 -> response.body.string()
                401 -> {
                    if (token != null) invalidate(token)
                    throw YandexMusicException(YandexFailure.TOKEN)
                }
                403, 404 -> throw YandexMusicException(
                    if (token == null || uri.path.endsWith("/download-info")) YandexFailure.NO_STREAM
                    else if (uri.path == "/account/status") YandexFailure.TOKEN else YandexFailure.REQUEST
                )
                else -> throw YandexMusicException(YandexFailure.REQUEST)
            }
        }
    }
}

internal fun yandexTrackId(source: String): String? = musicTrackPath.matchEntire(source)?.groupValues?.get(1)
internal fun isYandexTrack(source: String): Boolean = yandexTrackId(source) != null

internal fun Song.isYandexMusicSong(): Boolean =
    id.startsWith("yandex:") || isYandexTrack(path) || isYandexTrack(contentUriString)

private fun JsonElement.containsTrack(id: Long) = field("tracks").array().any {
    (it.field("id") ?: it.field("track").field("id")).str()?.substringBefore(':')?.toLongOrNull() == id
}

internal fun playlistInsertForm(playlist: JsonElement, kind: Long, track: Long, album: Long): String? {
    if (playlist.containsTrack(track)) return null
    val revision = playlist.field("revision").number()
    val count = playlist.field("trackCount").number() ?: playlist.field("tracks").array().size.toLong()
    if (revision == null || revision < 0 || count < 0 || kind <= 0 || track <= 0 || album <= 0 ||
        playlist.field("kind").number() != kind) throw YandexMusicException(YandexFailure.REQUEST)
    val diff = """[{"op":"insert","at":$count,"tracks":[{"id":$track,"album_id":$album}]}]"""
    return "kind=$kind&revision=$revision&diff=" + encode(diff)
}

private fun parseRelease(item: JsonElement?, catalog: YandexCatalog): YandexRelease? {
    val title = item.field("title").str() ?: item.field("name").str() ?: return null
    if (catalog == YandexCatalog.PLAYLIST) {
        val kind = item.field("kind").number() ?: return null
        val ownerInfo = item.field("owner")
        val owner = ownerInfo.field("uid").number() ?: item.field("uid").number() ?: return null
        return YandexRelease(kind, title, catalog, owner, yandexCover(item),
            ownerInfo.field("displayName").str() ?: ownerInfo.field("name").str(), item.field("trackCount").number())
    }
    val id = item.field("id").number()?.takeIf { it > 0 } ?: return null
    val artists = item.field("artists").array().mapNotNull { it.field("name").str() }.joinToString(", ")
    val count = item.field("trackCount").number() ?: item.field("counts").field("tracks").number()
    val edition = if (catalog == YandexCatalog.ALBUM) {
        val type = item.field("type").str() ?: item.field("metaType").str()
        when (type?.lowercase()) {
            "single" -> YandexEdition.SINGLE
            "ep" -> YandexEdition.EP
            "compilation", "collection" -> YandexEdition.COMPILATION
            else -> YandexEdition.ALBUM
        }
    } else null
    return YandexRelease(id, title, catalog, cover = yandexCover(item),
        attribution = artists.takeIf(String::isNotBlank), trackCount = count, year = item.field("year").number(), edition = edition)
}

private fun parseArtistLink(item: JsonElement?, urlField: String): YandexArtistLink? {
    val title = item.field("title").str()?.takeIf(String::isNotBlank) ?: return null
    val url = item.field(urlField).str() ?: return null
    val uri = runCatching { URI.create(url) }.getOrNull() ?: return null
    if (uri.scheme != "https" || uri.host == null || uri.userInfo != null) return null
    return YandexArtistLink(title, uri.toString())
}

// Keep the service's order within each group, including matches from other metadata.
private fun YandexTrack.searchMatchPriority(query: String): Int {
    val title = track.title.substringBeforeLast(" (", track.title)
    return when {
        track.title.equals(query, ignoreCase = true) || title.equals(query, ignoreCase = true) -> 0
        artists.firstOrNull()?.title.equals(query, ignoreCase = true) -> 1
        artists.any { it.title.equals(query, ignoreCase = true) } -> 2
        track.title.contains(query, ignoreCase = true) ||
            artists.any { it.title.contains(query, ignoreCase = true) } -> 3
        else -> 4
    }
}

private fun parseTrack(item: JsonElement?): YandexTrack? {
    val id = item.field("id").str()?.takeIf(trackId::matches) ?: return null
    val title = item.field("title").str()?.takeIf(String::isNotBlank) ?: return null
    val album = item.field("albums").array().firstOrNull()
    val credits = item.field("artists").array()
    val artists = credits.mapNotNull { entry ->
        val artistId = entry.field("id").number()?.takeIf { it > 0 } ?: return@mapNotNull null
        val name = entry.field("name").str()?.takeIf(String::isNotBlank) ?: return@mapNotNull null
        YandexRelease(artistId, name, YandexCatalog.ARTIST, cover = yandexCover(entry))
    }.distinctBy(YandexRelease::id)
    val version = item.field("version").str()?.takeIf(String::isNotBlank)
    val source = "toneshelf-yandex://track/$id"
    val cover = yandexCover(item) ?: yandexCover(album)
    val track = Song(
        id = "yandex:$id",
        path = source,
        contentUriString = source,
        title = version?.let { "$title ($it)" } ?: title,
        artist = credits.mapNotNull { it.field("name").str() }.joinToString(", "),
        artistId = artists.firstOrNull()?.id ?: -1,
        artists = artists.mapIndexed { index, artist ->
            ArtistRef(artist.id, artist.title, isPrimary = index == 0, imageUrl = artist.cover)
        },
        album = album.field("title").str().orEmpty(),
        albumId = album.field("id").number()?.takeIf { it > 0 } ?: -1,
        albumArtUriString = cover,
        duration = item.field("durationMs").number()?.coerceAtLeast(0) ?: 0,
        mimeType = "audio/mpeg",
        bitrate = null,
        sampleRate = null,
    )
    return YandexTrack(track, cover, artists)
}

private fun yandexCover(item: JsonElement?): String? {
    val cover = item.field("cover")
    return sequenceOf(
        item.field("coverUri").str(),
        cover.field("uri").str(),
        cover.field("itemsUri").array().firstOrNull().str(),
        item.field("ogImage").str(),
    ).filterNotNull().firstNotNullOfOrNull { address ->
        val uri = when {
            address.startsWith("https://") -> address
            address.startsWith("//") -> "https:$address"
            else -> "https://$address"
        }
        yandexCdn(uri.replace("%%", "400x400"))?.toString()
    }
}

private fun yandexCdn(url: String?): URI? {
    val uri = url?.let { runCatching { URI.create(it) }.getOrNull() } ?: return null
    val host = uri.host?.lowercase() ?: return null
    return uri.takeIf {
        it.scheme == "https" && it.userInfo == null && it.port == -1 && it.fragment == null &&
            (host.endsWith(".yandex.net") || host.endsWith(".yandex.ru") || host.endsWith(".yastatic.net"))
    }
}

internal fun yandexStreamFromManifest(manifest: String): String {
    if (manifest.length > 32_768) throw YandexMusicException(YandexFailure.NO_STREAM)
    val root = try {
        require(!manifest.contains("<!DOCTYPE", ignoreCase = true) && !manifest.contains("<!ENTITY", ignoreCase = true))
        DocumentBuilderFactory.newInstance().apply {
            isExpandEntityReferences = false
        }.newDocumentBuilder().parse(manifest.byteInputStream()).documentElement
    } catch (_: Exception) {
        throw YandexMusicException(YandexFailure.NO_STREAM)
    }
    if (root.tagName != "download-info") throw YandexMusicException(YandexFailure.NO_STREAM)
    fun field(name: String) = root.getElementsByTagName(name).item(0)?.textContent.orEmpty()
    val host = field("host")
    val path = field("path")
    val timestamp = field("ts")
    val salt = field("s")
    // The CDN returns an opaque value in ts, including values that are not decimal timestamps.
    if (!host.matches(Regex("""[A-Za-z0-9.-]+""")) || !path.startsWith('/') ||
        !timestamp.matches(Regex("""[A-Za-z0-9_-]{1,128}""")) || salt.isEmpty() || path.any { it == '?' || it == '#' }
    ) throw YandexMusicException(YandexFailure.NO_STREAM)

    // The CDN expects the legacy signature for an authorized download-info manifest.
    val sign = MessageDigest.getInstance("MD5").digest(("XGRlBW9FXlekgbPrRHuSiA" + path.drop(1) + salt).toByteArray())
    return yandexCdn("https://$host/get-mp3/" + sign.joinToString("") { "%02x".format(it.toInt() and 0xff) } + "/$timestamp$path")?.toString()
        ?: throw YandexMusicException(YandexFailure.NO_STREAM)
}

private fun pageSize(result: JsonElement?) = result.field("perPage").number()?.toInt()
    ?.takeIf { it > 0 } ?: PAGE_SIZE

private fun nextYandexPage(result: JsonElement?, page: Int, size: Int, defaultSize: Int = PAGE_SIZE): Int? {
    val pager = result.field("pager") ?: result
    val perPage = pager.field("perPage").number()?.takeIf { it > 0 } ?: defaultSize.toLong()
    val total = pager.field("total").number()
    val hasMore = if (total != null) (page + 1L) * perPage < total else size >= perPage
    return (page + 1).takeIf { hasMore }
}

private fun encode(value: String) = URLEncoder.encode(value, Charsets.UTF_8.name())
private fun JsonElement?.field(name: String) = (this as? JsonObject)?.get(name)
private fun JsonElement?.array() = (this as? JsonArray).orEmpty()
private fun JsonElement?.str() = (this as? JsonPrimitive)?.contentOrNull
private fun JsonElement?.number() = (this as? JsonPrimitive)?.longOrNull
private fun JsonElement?.flag() = (this as? JsonPrimitive)?.booleanOrNull