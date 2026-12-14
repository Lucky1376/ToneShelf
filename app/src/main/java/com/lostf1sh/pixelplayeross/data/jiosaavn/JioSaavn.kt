package com.lostf1sh.pixelplayeross.data.jiosaavn

import android.content.ContentValues
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.provider.MediaStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import com.lostf1sh.pixelplayeross.data.model.Song
import com.lostf1sh.pixelplayeross.data.stream.CloudStreamProxy
import dagger.hilt.android.qualifiers.ApplicationContext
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

@Suppress("DEPRECATION")
@Singleton
class JioSaavn @Inject constructor(
    @ApplicationContext private val context: Context,
    baseClient: OkHttpClient,
    private val downloadFolders: com.lostf1sh.pixelplayeross.data.offline.OnlineDownloadFolders,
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

    internal suspend fun download(track: JioTrack) = withContext(Dispatchers.IO) {
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL_PRIMARY)
        val rawName = listOf(track.artist, track.title).filter(String::isNotBlank).joinToString(" - ")
        val filename = rawName.map { if (it.isISOControl() || it in "/\\" ) '_' else it }.joinToString("").take(140) + ".m4a"
        val values = ContentValues().apply {
            put(MediaStore.Audio.Media.DISPLAY_NAME, filename)
            put(MediaStore.Audio.Media.MIME_TYPE, "audio/mp4")
            put(MediaStore.Audio.Media.RELATIVE_PATH, "Music/ToneShelf/JioSaavn")
            put(MediaStore.Audio.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        client().newCall(Request.Builder().url(track.media).build()).execute().use { response ->
            if (!response.isSuccessful) throw IOException("Audio request failed")
            val length = response.body.contentLength()
            val limit = 150L * 1024 * 1024
            if (length == 0L || length > limit) throw IOException("Invalid track size")
            val source = response.body.source()
            val header = source.readByteArray(12)
            if (header.decodeToString(4, 8) != "ftyp") throw IOException("Invalid MP4 track")
            downloadFolders.writeIfSelected(
                com.lostf1sh.pixelplayeross.data.offline.OnlineDownloadSource.JIOSAAVN, filename, "audio/mp4"
            ) { output ->
                output.write(header)
                var size = header.size.toLong()
                val buffer = ByteArray(64 * 1024)
                while (true) {
                    ensureActive()
                    val count = source.read(buffer)
                    if (count < 0) break
                    size += count
                    if (size > limit) throw IOException("The track exceeded its size limit")
                    output.write(buffer, 0, count)
                }
                if (length >= 0L && length != size) throw IOException("Incomplete download")
            }.takeIf { it }?.let { return@withContext }

            val item = resolver.insert(collection, values) ?: throw IOException("Cannot create download")
            try {
                (resolver.openOutputStream(item) ?: throw IOException("Cannot write download")).use { out ->
                    out.write(header)
                    var size = header.size.toLong()
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        ensureActive()
                        val count = source.read(buffer)
                        if (count < 0) break
                        size += count
                        if (size > limit) throw IOException("The track exceeded its size limit")
                        out.write(buffer, 0, count)
                    }
                    if (length >= 0L && length != size) throw IOException("Incomplete download")
                }
                check(resolver.update(item, ContentValues().apply { put(MediaStore.Audio.Media.IS_PENDING, 0) }, null, null) == 1)
            } catch (error: Exception) {
                resolver.delete(item, null, null)
                throw error
            }
        }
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
        runCatching { Base64.getUrlDecoder().decode(id).decodeToString() }.getOrNull()?.let(::saavnMedia)?.toString()
    override suspend fun selectStreamingClient(): OkHttpClient = saavn.client()
}
