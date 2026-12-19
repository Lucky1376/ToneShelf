package org.toneshelf.data.jiosaavn

import android.content.ContentValues
import android.provider.OpenableColumns
import android.provider.DocumentsContract
import android.graphics.BitmapFactory
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.AndroidArtwork
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.MediaStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.toneshelf.data.model.Song
import org.toneshelf.data.stream.CloudStreamProxy
import dagger.hilt.android.qualifiers.ApplicationContext
import org.toneshelf.di.AppScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.io.OutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Credentials
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.URI
import java.util.Base64
import javax.inject.Inject
import javax.inject.Singleton

internal data class JioRoute(
    val endpoint: String = "",
    val username: String = "",
    val password: String = "",
    val bypassWithVpn: Boolean = true,
)

internal data class JioTrack(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val duration: Long,
    val media: HttpUrl,
    val artwork: HttpUrl?,
) {
    fun asSong(artworkUri: String? = null): Song {
        val token = Base64.getUrlEncoder().withoutPadding().encodeToString(media.toString().encodeToByteArray())
        val uri = "jiosaavn://stream/$token"
        return Song.emptySong().copy(
            id = "jiosaavn:$id",
            title = title,
            artist = artist,
            album = album,
            duration = duration,
            path = uri,
            contentUriString = uri,
            mimeType = "audio/mp4",
            albumArtUriString = artworkUri,
        )
    }
}

internal sealed interface JioDownloadState {
    data class Downloading(val fraction: Float?) : JioDownloadState
    data class Saved(val uri: Uri, val title: String, val artist: String, val bytes: Long = 0L) : JioDownloadState
    data object Failed : JioDownloadState
}

internal fun Map<String, JioDownloadState>.stateFor(id: String, title: String, artist: String): JioDownloadState? =
    get(id) ?: values.filterIsInstance<JioDownloadState.Saved>().firstOrNull {
        it.title.equals(title, ignoreCase = true) && it.artist.equals(artist, ignoreCase = true)
    }

@Suppress("DEPRECATION")
@Singleton
class JioSaavn @Inject constructor(
    @ApplicationContext private val context: Context,
    baseClient: OkHttpClient,
    @AppScope private val scope: CoroutineScope,
    private val downloadFolders: org.toneshelf.data.offline.OnlineDownloadFolders,
) {
    private val direct = baseClient.newBuilder().followRedirects(false).followSslRedirects(false).build()
    private val preferences by lazy {
        EncryptedSharedPreferences.create(
            context, "toneshelf_jiosaavn",
            MasterKey.Builder(context).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build(),
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM,
        )
    }

    private val downloadIndex = context.getSharedPreferences("toneshelf_online_downloads", Context.MODE_PRIVATE)
    private val _downloads = MutableStateFlow(
        downloadIndex.all.mapNotNull { (id, value) ->
            runCatching {
                val json = JSONObject(value as String)
                id to JioDownloadState.Saved(Uri.parse(json.getString("uri")), json.getString("title"), json.getString("artist"), json.optLong("bytes"))
            }.getOrNull()
        }.toMap<String, JioDownloadState>()
    )
    internal val downloads = _downloads.asStateFlow()

    init {
        scope.launch(Dispatchers.IO) { recoverMediaStoreDownloads() }
    }

    private fun recoverMediaStoreDownloads() {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val columns = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.DISPLAY_NAME, MediaStore.Audio.Media.SIZE)
        val where = "${MediaStore.Audio.Media.RELATIVE_PATH} = ? AND ${MediaStore.Audio.Media.IS_PENDING} = 0"
        val indexed = _downloads.value
        indexed.forEach { (key, state) ->
            if (state is JioDownloadState.Saved) {
                val size = savedSize(state.uri)
                if (size != null) {
                    _downloads.update { current ->
                        if (current[key] == state) current + (key to state.copy(bytes = size)) else current
                    }
                }
            }
        }
        val recovered = runCatching {
            context.contentResolver.query(collection, columns, where, arrayOf("Music/ToneShelf/JioSaavn/"), null)
                ?.use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) {
                            val uri = android.content.ContentUris.withAppendedId(collection, cursor.getLong(0))
                            val filename = cursor.getString(1)?.removeSuffix(".m4a") ?: continue
                            val artist = filename.substringBefore(" - ", "")
                            val title = filename.substringAfter(" - ", filename)
                            add(JioDownloadState.Saved(uri, title, artist, cursor.getLong(2)))
                        }
                    }
                }.orEmpty()
        }.getOrDefault(emptyList())
        _downloads.update { current ->
            val known = current.values.filterIsInstance<JioDownloadState.Saved>().mapTo(hashSetOf()) { it.uri }
            current + recovered.filter { it.uri !in known }.associateBy { it.uri.toString() }
        }
    }

    private fun isAlreadyDownloaded(track: JioTrack): Boolean =
        _downloads.value.stateFor(track.id, track.title, track.artist) is JioDownloadState.Saved


    internal fun download(song: Song) {
        val uri = Uri.parse(song.contentUriString)
        if (!song.id.startsWith("jiosaavn:") || uri.scheme != "jiosaavn") return
        val media = uri.lastPathSegment?.let(::decodeMediaToken) ?: return
        download(JioTrack(song.id.removePrefix("jiosaavn:"), song.title, song.displayArtist, song.album, song.duration, media, null), song.albumArtUriString)
    }

    @Synchronized
    internal fun download(track: JioTrack, coverUri: String? = null) {
        if (_downloads.value[track.id] is JioDownloadState.Downloading ||
            isAlreadyDownloaded(track)
        ) return
        setDownload(track.id, JioDownloadState.Downloading(null))
        scope.launch {
            try {
                downloadFolders.requireWritableFolder(org.toneshelf.data.offline.OnlineDownloadSource.JIOSAAVN)
                val (uri, bytes) = saveAudio(track, coverUri) { setDownload(track.id, JioDownloadState.Downloading(it)) }
                downloadIndex.edit().putString(track.id, JSONObject()
                    .put("uri", uri.toString()).put("title", track.title).put("artist", track.artist).put("bytes", bytes)
                    .toString()).apply()
                setDownload(track.id, JioDownloadState.Saved(uri, track.title, track.artist, bytes))
            } catch (cancelled: CancellationException) {
                _downloads.update { it - track.id }
                throw cancelled
            } catch (_: Exception) {
                setDownload(track.id, JioDownloadState.Failed)
            }
        }
    }

    private fun savedSize(uri: Uri): Long? =
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null }
        }.getOrNull()

    internal suspend fun deleteDownload(track: JioDownloadState.Saved) = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val removed = if (DocumentsContract.isDocumentUri(context, track.uri)) {
            DocumentsContract.deleteDocument(resolver, track.uri)
        } else {
            resolver.delete(track.uri, null, null) > 0
        }
        check(removed)
        val edit = downloadIndex.edit()
        _downloads.value.filterValues { it is JioDownloadState.Saved && it.uri == track.uri }.keys.forEach(edit::remove)
        edit.apply()
        _downloads.update { all -> all.filterValues { it !is JioDownloadState.Saved || it.uri != track.uri } }
    }

    private fun setDownload(id: String, state: JioDownloadState) {
        _downloads.update { it + (id to state) }
    }

    internal suspend fun route(): JioRoute = withContext(Dispatchers.IO) {
        JioRoute(
            preferences.getString("endpoint", "").orEmpty(),
            preferences.getString("username", "").orEmpty(),
            preferences.getString("password", "").orEmpty(),
            preferences.getBoolean("bypass_with_vpn", !preferences.getBoolean("with_vpn", false)),
        )
    }

    internal suspend fun saveRoute(route: JioRoute) = withContext(Dispatchers.IO) {
        val endpoint = route.endpoint.trim()
        val user = route.username.trim()
        if (endpoint.isNotEmpty()) {
            val parsed = proxyUri(endpoint) ?: throw IllegalArgumentException("Invalid proxy")
            require(user.isEmpty() == route.password.isEmpty())
            require(user.none(Char::isISOControl) && route.password.none(Char::isISOControl))
            require(user.encodeToByteArray().size <= 255 && route.password.encodeToByteArray().size <= 255)
            require(parsed.scheme != "http" || ':' !in user)
        }
        check(preferences.edit().putString("endpoint", endpoint)
            .putString("username", user.takeIf { endpoint.isNotEmpty() }.orEmpty())
            .putString("password", route.password.takeIf { endpoint.isNotEmpty() }.orEmpty())
            .putBoolean("bypass_with_vpn", route.bypassWithVpn).remove("with_vpn").commit())
    }

    internal suspend fun client(): OkHttpClient {
        val route = route()
        val endpoint = proxyUri(route.endpoint) ?: return direct
        val connectivity = context.getSystemService(ConnectivityManager::class.java)
        val onVpn = connectivity?.getNetworkCapabilities(connectivity.activeNetwork)
            ?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true
        if (onVpn && route.bypassWithVpn) return direct
        return getProxyClient(route, endpoint)
    }

    private var activeRoute: Pair<JioRoute, OkHttpClient>? = null

    @Synchronized
    private fun getProxyClient(route: JioRoute, endpoint: URI): OkHttpClient {
        activeRoute?.takeIf { it.first == route }?.let { return it.second }
        val builder = direct.newBuilder()
        val alternative = if (endpoint.scheme == "socks5") {
            val sockets = Socks5SocketFactory(
                InetSocketAddress(endpoint.host, endpoint.port),
                route.username.encodeToByteArray(),
                route.password.encodeToByteArray(),
            )
            builder.proxy(Proxy.NO_PROXY).socketFactory(sockets).dns(sockets.proxyDns).build()
        } else {
            builder.proxy(Proxy(Proxy.Type.HTTP, InetSocketAddress.createUnresolved(endpoint.host, endpoint.port)))
            .apply {
                if (route.username.isNotBlank()) {
                    proxyAuthenticator { _, response ->
                        if (response.request.header("Proxy-Authorization") != null) null
                        else response.request.newBuilder()
                            .header("Proxy-Authorization", Credentials.basic(route.username, route.password, Charsets.UTF_8))
                            .build()
                    }
                }
            }.build()
        }
        activeRoute = route to alternative
        return alternative
    }

    private val artworkMutex = kotlinx.coroutines.sync.Mutex()

    internal suspend fun artworkUri(track: JioTrack): String? = withContext(Dispatchers.IO) {
        val item = artworkFile(track) ?: return@withContext null
        val directory = checkNotNull(item.parentFile).apply { mkdirs() }
        if (!item.isFile) {
            val bytes = artwork(track) ?: return@withContext null
            artworkMutex.withLock {
                if (!item.isFile) {
                    val partial = java.io.File.createTempFile("cover-", ".part", directory)
                    try {
                        partial.writeBytes(bytes)
                        check(partial.renameTo(item))
                    } finally {
                        partial.delete()
                    }
                    val stale = directory.listFiles().orEmpty().filter { it.extension == "jpg" && it != item }
                        .sortedByDescending { it.lastModified() }.drop(159)
                    stale.forEach { it.delete() }
                }
            }
        }
        item.setLastModified(System.currentTimeMillis())
        artworkReference(track)
    }

    internal fun artworkReference(track: JioTrack): String? = artworkFile(track)?.let { image ->
        androidx.core.content.FileProvider.getUriForFile(context, "${context.packageName}.provider", image).toString()
    }

    private fun artworkFile(track: JioTrack): java.io.File? {
        val artwork = track.artwork ?: return null
        val key = java.security.MessageDigest.getInstance("SHA-256")
            .digest(artwork.toString().encodeToByteArray()).joinToString("") { "%02x".format(it.toInt() and 0xff) }
        return java.io.File(context.cacheDir, "jiosaavn-artwork/$key.jpg")
    }

    private suspend fun artwork(track: JioTrack): ByteArray? = withContext(Dispatchers.IO) {
        val artwork = track.artwork ?: return@withContext null
        client().newCall(Request.Builder().url(artwork).build()).execute().use { response ->
            if (!response.isSuccessful || response.body.contentType()?.type != "image") return@use null
            val source = response.body.source()
            if (source.request(2_097_153L)) return@use null
            source.readByteArray()
        }
    }

    internal suspend fun search(query: String): List<JioTrack> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        val url = "https://melotune.harshbits.com/api/search/songs".toHttpUrl().newBuilder()
            .addQueryParameter("query", query.trim().take(200))
            .addQueryParameter("page", "0").addQueryParameter("limit", "25").build()
        client().newCall(Request.Builder().url(url).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Catalog request failed")
            val source = response.body.source()
            if (source.request(1_048_577L)) throw IOException("Catalog response is too large")
            val results = JSONObject(source.readUtf8()).getJSONObject("data").getJSONArray("results")
            (0 until minOf(results.length(), 50)).mapNotNull { results.optJSONObject(it)?.let(::parseTrack) }
                .distinctBy(JioTrack::id)
        }
    }

    private suspend fun saveAudio(
        track: JioTrack,
        coverUri: String?,
        onProgress: (Float) -> Unit,
    ): Pair<Uri, Long> = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val rawName = listOf(track.artist, track.title).filter(String::isNotBlank).joinToString(" - ")
        val filename = rawName.map { if (it.isISOControl() || it in "/\\" ) '_' else it }.joinToString("").take(140) + ".m4a"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.TITLE, track.title)
            put(MediaStore.Audio.Media.ARTIST, track.artist)
            put(MediaStore.Audio.Media.ALBUM, track.album)
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ToneShelf/JioSaavn")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val temporary = java.io.File.createTempFile("jio-download-", ".m4a", context.cacheDir)
        try {
            client().newCall(Request.Builder().url(track.media).build()).execute().use { response ->
                if (!response.isSuccessful) throw IOException("Audio request failed")
                val length = response.body.contentLength()
                val limit = 150L * 1024 * 1024
                if (length == 0L || length > limit) throw IOException("Invalid track size")
                val source = response.body.source()
                val header = source.readByteArray(12)
                if (header.decodeToString(4, 8) != "ftyp") throw IOException("Invalid MP4 track")
                suspend fun copyAudio(output: OutputStream) {
                    output.write(header)
                    var size = header.size.toLong()
                    var reported = -1
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > limit) throw IOException("The track exceeded its size limit")
                        output.write(buffer, 0, count)
                        if (length > 0) {
                            val percent = (size * 100 / length).toInt().coerceIn(0, 100)
                            if (percent != reported) {
                                reported = percent
                                onProgress(percent / 100f)
                            }
                        }
                    }
                    if (length >= 0L && length != size) throw IOException("Incomplete download")
                }
                temporary.outputStream().buffered().use { copyAudio(it) }
            }

            val cachedCover = coverUri?.let { Uri.parse(it) }
                ?.takeIf { it.authority == "${context.packageName}.provider" }
            val image = cachedCover?.let { uri ->
                runCatching { resolver.openInputStream(uri)?.use { it.readBytes() } }.getOrNull()
            } ?: artwork(track)
            writeTrackTags(temporary, track, image)
            val bytes = temporary.length()
            fun copyTaggedFile(output: OutputStream) {
                temporary.inputStream().buffered().use { it.copyTo(output) }
            }
            downloadFolders.writeIfSelected(
                org.toneshelf.data.offline.OnlineDownloadSource.JIOSAAVN, filename, "audio/mp4", ::copyTaggedFile,
            )?.let { return@withContext it to bytes }

            val item = resolver.insert(collection, values) ?: throw IOException("Cannot create download")
            try {
                (resolver.openOutputStream(item) ?: throw IOException("Cannot write download")).use(::copyTaggedFile)
                check(resolver.update(item, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) == 1)
                item to bytes
            } catch (error: Exception) {
                resolver.delete(item, null, null)
                throw error
            }
        } finally {
            temporary.delete()
        }
    }

    private fun writeTrackTags(file: java.io.File, track: JioTrack, image: ByteArray?) {
        val audio = AudioFileIO.read(file)
        val tag = audio.tag ?: audio.createDefaultTag().also { audio.tag = it }
        tag.setField(FieldKey.TITLE, track.title)
        if (track.artist.isNotBlank()) tag.setField(FieldKey.ARTIST, track.artist)
        if (track.album.isNotBlank()) tag.setField(FieldKey.ALBUM, track.album)
        image?.let { bytes ->
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
            if (bounds.outWidth > 0 && bounds.outHeight > 0) {
                tag.deleteArtworkField()
                tag.setField(AndroidArtwork().apply {
                    binaryData = bytes
                    mimeType = bounds.outMimeType ?: "image/jpeg"
                    pictureType = 3
                    width = bounds.outWidth
                    height = bounds.outHeight
                })
            }
        }
        audio.commit()
    }

    private fun parseTrack(entry: JSONObject): JioTrack? {
        val id = entry.optString("id").takeIf { it.isNotBlank() } ?: return null
        val title = entry.optString("name").takeIf { it.isNotBlank() } ?: return null
        val media = entry.optJSONArray("downloadUrl").objects()
            .sortedByDescending { it.optString("quality").substringBefore("kbps").toIntOrNull() ?: 0 }
            .firstNotNullOfOrNull { saavnMedia(it.optString("url").ifBlank { it.optString("link") }) }
            ?: return null
        val artists = entry.optJSONObject("artists")?.optJSONArray("primary").objects()
            .map { it.optString("name") }.filter(String::isNotBlank).distinct()
        val album = entry.optJSONObject("album")?.optString("name").orEmpty()
        val duration = entry.optLong("duration").coerceIn(0, 86_400) * 1000
        val cover = entry.optJSONArray("image").objects().asReversed().firstNotNullOfOrNull { candidate ->
            candidate.optString("url").ifBlank { candidate.optString("link") }.toHttpUrlOrNull()?.takeIf {
                it.isHttps && it.port == 443 && it.host == "c.saavncdn.com" &&
                    it.username.isEmpty() && it.password.isEmpty() && it.fragment == null
            }
        }
        return JioTrack(id, title, artists.joinToString(", "), album, duration, media, cover)
    }

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList()
        else (0 until length()).mapNotNull(::optJSONObject)
}

private fun proxyUri(text: String): URI? = runCatching { URI(text) }.getOrNull()?.takeIf {
    it.scheme in setOf("http", "socks5") && it.host != null && it.port in 1..65535 &&
        it.userInfo == null && it.fragment == null && it.query == null && it.path in setOf("", "/")
}

private fun decodeMediaToken(token: String): HttpUrl? =
    runCatching { Base64.getUrlDecoder().decode(token).decodeToString() }.getOrNull()?.let(::saavnMedia)

private fun saavnMedia(raw: String): HttpUrl? = raw.toHttpUrlOrNull()?.takeIf {
    it.isHttps && it.port == 443 && it.host == "aac.saavncdn.com" && it.username.isEmpty() &&
        it.password.isEmpty() && it.fragment == null && it.encodedPath.endsWith(".mp4", ignoreCase = true)
}

@Singleton
class JioSaavnStream @Inject constructor(
    private val saavn: JioSaavn,
    okHttp: OkHttpClient,
) : CloudStreamProxy<String>(okHttp) {
    override val allowedHostSuffixes = setOf("aac.saavncdn.com")
    override val cacheExpirationMs = 30_000L
    override val proxyTag = "JioSaavnStream"
    override val routePath = "/jiosaavn/{token}"
    override val routeParamName = "token"
    override val uriScheme = "jiosaavn"
    override val routePrefix = "/jiosaavn"
    override fun parseRouteParam(value: String) = value
    override fun validateId(id: String) = id.length in 1..2048 && id.all { it.isLetterOrDigit() || it == '-' || it == '_' }
    override fun extractIdFromUri(uri: Uri): String? = uri.lastPathSegment
    override fun formatIdForUrl(id: String) = id
    override suspend fun resolveStreamUrl(id: String): String? =
        decodeMediaToken(id)?.toString()
    override suspend fun selectStreamingClient(): OkHttpClient = saavn.client()
}
