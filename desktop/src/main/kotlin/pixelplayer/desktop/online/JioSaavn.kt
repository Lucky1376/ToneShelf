package pixelplayer.desktop.online

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.StandardArtwork
import pixelplayer.desktop.library.Track
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ServerSocket
import java.net.Socket
import java.net.URI
import java.net.URLEncoder
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.Executors
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream

internal data class JioSaavnMatch(val id: String, val track: Track, val artwork: String?) {
    val filename: String get() = listOf(track.artist, track.title).filter(String::isNotBlank).joinToString(" - ") + ".m4a"
}

internal fun existingJioSaavnDownloads(folder: Path, matches: Collection<JioSaavnMatch>): Set<String> {
    if (!Files.isDirectory(folder)) return emptySet()
    val filenames = Files.newDirectoryStream(folder, "*.m4a").use { files ->
        files.associateBy { it.fileName.toString().lowercase() }
    }
    return matches.filterTo(linkedSetOf()) { match ->
        val filename = safeDownloadedFilename(match.filename).lowercase()
        val numbered = Regex(Regex.escape(filename.substringBeforeLast('.')) + """ \([0-9]+\)\.m4a""")
        filenames.any { (name, file) ->
            (name == filename || numbered.matches(name)) && Files.isRegularFile(file) && isJioSaavnDownload(file)
        }
    }.mapTo(linkedSetOf(), JioSaavnMatch::id)
}

internal fun isJioSaavnDownload(file: Path): Boolean = runCatching {
    val bytes = Files.newInputStream(file).use { it.readNBytes(12) }
    bytes.size == 12 && bytes.decodeToString(4, 8) == "ftyp"
}.getOrDefault(false)

internal class JioSaavn(
    private val catalog: URI = URI("https://melotune.harshbits.com/api/search/songs"),
    private val mediaHost: String = "aac.saavncdn.com",
    private val artworkHost: String = "c.saavncdn.com",
) : AutoCloseable {
    private val playback = lazy { PlaybackProxy() }

    suspend fun search(query: String, proxy: OnlineServiceProxy? = null): List<JioSaavnMatch> = runInterruptible(Dispatchers.IO) {
        val encoded = URLEncoder.encode(query, Charsets.UTF_8)
        val body = withOnlineConnection(URI("$catalog?query=$encoded&page=0&limit=25"), proxy) { response ->
            if (response.responseCode != 200) throw IOException()
            response.inputStream.use { input ->
                input.readNBytes(1_048_577).also { if (it.size > 1_048_576) throw IOException() }.decodeToString()
            }
        }
        val root = Json.parseToJsonElement(body) as? JsonObject ?: throw IOException()
        val results = ((root["data"] as? JsonObject)?.get("results") as? JsonArray) ?: throw IOException()
        results.asSequence().take(50).filterIsInstance<JsonObject>().mapNotNull(::parse).distinctBy(JioSaavnMatch::id).toList()
    }

    suspend fun download(
        match: JioSaavnMatch, folder: Path, proxy: OnlineServiceProxy? = null, onProgress: (Float?) -> Unit = {},
    ): Path = runInterruptible(Dispatchers.IO) {
        val directory = folder.toRealPath()
        val stream = mediaUrl(match.track.path) ?: throw IOException()
        withOnlineConnection(URI(stream), proxy) { response ->
            if (response.responseCode != 200) throw IOException()
            val length = response.contentLengthLong
            if (length == 0L || length > MAX_AUDIO_BYTES) throw IOException()
            response.inputStream.use { input ->
                val header = input.readNBytes(12)
                if (header.size < 12 || header.decodeToString(4, 8) != "ftyp") throw IOException()
                val partial = Files.createTempFile(directory, ".toneshelf-", ".part")
                try {
                    var received = header.size.toLong()
                    var lastPercent = -1
                    if (length > 0) onProgress(0f)
                    Files.newOutputStream(partial).buffered().use { output ->
                        output.write(header)
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            if (Thread.currentThread().isInterrupted) throw InterruptedException()
                            val read = input.read(buffer)
                            if (read < 0) break
                            received += read
                            if (received > MAX_AUDIO_BYTES) throw IOException()
                            output.write(buffer, 0, read)
                            if (length > 0) {
                                val percent = (received * 100 / length).toInt().coerceIn(0, 100)
                                if (percent != lastPercent) {
                                    onProgress(percent / 100f)
                                    lastPercent = percent
                                }
                            }
                        }
                    }
                    if (length >= 0 && length != received) throw IOException()
                    val cover = try {
                        match.artwork?.let { artwork(it, proxy) }
                    } catch (failure: IOException) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        null
                    }
                    tagJioSaavnDownload(partial, match.track, cover)
                    publishDownloadedTrack(partial, match.filename)
                } finally {
                    Files.deleteIfExists(partial)
                }
            }
        }
    }

    fun playbackUrl(source: String, proxy: OnlineServiceProxy): String {
        val stream = mediaUrl(source) ?: throw IOException()
        return playback.value.url(URI(stream), proxy)
    }

    fun artwork(source: String, proxy: OnlineServiceProxy?): ByteArray? {
        val url = trustedUrl(source, artworkHost, catalog.scheme) ?: return null
        return withOnlineConnection(URI(url), proxy) { response ->
            if (response.responseCode != 200) null
            else response.inputStream.use { it.readNBytes(8_000_001).takeIf { data -> data.size <= 8_000_000 } }
        }
    }

    override fun close() {
        if (playback.isInitialized()) playback.value.close()
    }

    private fun parse(song: JsonObject): JioSaavnMatch? {
        val id = song.value("id").takeIf(String::isNotBlank) ?: return null
        val title = song.value("name").takeIf(String::isNotBlank) ?: return null
        val streams = (song["downloadUrl"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
        val stream = streams.sortedByDescending { it.value("quality").substringBefore("kbps").toIntOrNull() ?: 0 }
            .firstNotNullOfOrNull { mediaUrl(it.value("url").ifBlank { it.value("link") }) } ?: return null
        val artists = song["artists"] as? JsonObject
        val credits = (artists?.get("primary") as? JsonArray).orEmpty().filterIsInstance<JsonObject>()
            .map { it.value("name") }.filter(String::isNotBlank).distinct()
        val album = (song["album"] as? JsonObject)?.value("name").orEmpty()
        val duration = (song["duration"] as? JsonPrimitive)?.longOrNull?.coerceIn(0, 86_400)?.times(1000L) ?: 0L
        val artwork = (song["image"] as? JsonArray).orEmpty().filterIsInstance<JsonObject>().asReversed()
            .firstNotNullOfOrNull { trustedUrl(it.value("url").ifBlank { it.value("link") }, artworkHost, catalog.scheme) }
        return JioSaavnMatch(id, Track(stream, title, credits.joinToString(", "), album, duration, year = song.value("year")), artwork)
    }

    private fun mediaUrl(raw: String): String? =
        trustedUrl(raw, mediaHost, catalog.scheme)?.takeIf { URI(it).path.endsWith(".mp4", ignoreCase = true) }

}

internal fun tagJioSaavnDownload(file: Path, track: Track, cover: ByteArray?) {
    val audio = AudioFileIO.readAs(file.toFile(), "m4a")
    val tag = audio.tagOrCreateAndSetDefault
    tag.setField(FieldKey.TITLE, track.title)
    if (track.artist.isNotBlank()) tag.setField(FieldKey.ARTIST, track.artist)
    if (track.album.isNotBlank()) tag.setField(FieldKey.ALBUM, track.album)
    if (track.year.isNotBlank()) tag.setField(FieldKey.YEAR, track.year)
    if (tag.firstArtwork == null && cover != null) {
        val artwork = try { jioSaavnCover(cover) } catch (_: IOException) { null }
        if (artwork != null) tag.setField(artwork)
    }
    AudioFileIO.write(audio)
}

private fun jioSaavnCover(bytes: ByteArray): StandardArtwork? =
    MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
        val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
        try {
            val type = when (reader.formatName.lowercase(java.util.Locale.ROOT)) {
                "jpeg" -> "image/jpeg"
                "png" -> "image/png"
                else -> return null
            }
            reader.setInput(input, true, true)
            val imageWidth = reader.getWidth(0)
            val imageHeight = reader.getHeight(0)
            if (imageWidth !in 1..2400 || imageHeight !in 1..2400) return null
            StandardArtwork().apply {
                binaryData = bytes
                mimeType = type
                pictureType = 3
                width = imageWidth
                height = imageHeight
            }
        } finally {
            reader.dispose()
        }
    }

internal fun <T> withOnlineConnection(uri: URI, proxy: OnlineServiceProxy?, block: (HttpURLConnection) -> T): T {
    val relay = if (proxy != null && uri.scheme == "https") AuthenticatedMediaTunnel(uri, proxy) else null
    return relay.use {
        val connection = when {
            relay != null -> (uri.toURL().openConnection(relay.address) as HttpURLConnection).apply {
                connectTimeout = 6_000
                readTimeout = 12_000
                instanceFollowRedirects = false
            }
            proxy != null -> proxy.open(uri)
            else -> (uri.toURL().openConnection(Proxy.NO_PROXY) as HttpURLConnection).apply {
                connectTimeout = 5_000
                readTimeout = 12_000
                instanceFollowRedirects = false
            }
        }
        connection.setRequestProperty("User-Agent", "ToneShelf")
        if (relay != null) connection.setRequestProperty("Connection", "close")
        try { block(connection) } finally { connection.disconnect() }
    }
}

// Keep Java's HTTPS hostname and certificate verification while authenticating only to the configured proxy.
private class AuthenticatedMediaTunnel(uri: URI, proxy: OnlineServiceProxy) : AutoCloseable {
    private val listener = ServerSocket().apply {
        bind(InetSocketAddress("127.0.0.1", 0), 1)
        soTimeout = 8_000
    }
    val address = Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", listener.localPort))
    private var accepted: Socket? = null
    private var upstream: Socket? = null
    private var closed = false

    init {
        Thread.ofVirtual().start {
            try {
                listener.accept().use { client ->
                    synchronized(this) {
                        if (closed) return@start
                        accepted = client
                    }
                    client.soTimeout = 12_000
                    val host = uri.host
                    val port = if (uri.port == -1) 443 else uri.port
                    val requested = client.getInputStream().readProxyHeader().substringBefore("\r\n")
                    if (requested != "CONNECT ${proxyAuthority(host, port)} HTTP/1.1") return@start
                    proxy.socket().use { remote ->
                        synchronized(this) {
                            if (closed) return@start
                            upstream = remote
                        }
                        try {
                            proxy.connect(remote, host, port, 5_000)
                        } catch (_: IOException) {
                            client.getOutputStream().write("HTTP/1.1 502 Bad Gateway\r\nConnection: close\r\nContent-Length: 0\r\n\r\n".encodeToByteArray())
                            return@start
                        }
                        client.getOutputStream().write("HTTP/1.1 200 Connection Established\r\n\r\n".encodeToByteArray())
                        client.soTimeout = 0
                        val outbound = Thread.ofVirtual().start { relayBytes(client, remote) }
                        try { relayBytes(remote, client) } finally { outbound.interrupt() }
                    }
                }
            } catch (_: IOException) {}
        }
    }

    @Synchronized override fun close() {
        closed = true
        runCatching { listener.close() }
        runCatching { accepted?.close() }
        runCatching { upstream?.close() }
    }

    private fun relayBytes(from: Socket, to: Socket) {
        try {
            from.getInputStream().transferTo(to.getOutputStream())
        } catch (_: IOException) {
        } finally {
            runCatching { to.shutdownOutput() }
        }
    }
}

private class PlaybackProxy : AutoCloseable {
    private data class Route(val uri: URI, val proxy: OnlineServiceProxy)
    private val routes = linkedMapOf<String, Route>()
    private val workers = Executors.newVirtualThreadPerTaskExecutor()
    private val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        executor = workers
        createContext("/") { exchange -> exchange.use(::serve) }
        start()
    }

    @Synchronized fun url(uri: URI, proxy: OnlineServiceProxy): String {
        val route = Route(uri, proxy)
        val key = routes.entries.firstOrNull { it.value == route }?.key ?: UUID.randomUUID().toString().also {
            if (routes.size >= 24) routes.remove(routes.keys.first())
            routes[it] = route
        }
        return "http://127.0.0.1:${server.address.port}/$key"
    }

    private fun serve(exchange: HttpExchange) {
        val route = synchronized(this) { routes[exchange.requestURI.rawPath.removePrefix("/")] }
        if (route == null || exchange.requestURI.rawQuery != null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val method = exchange.requestMethod
        if (method != "GET" && method != "HEAD") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        val range = exchange.requestHeaders.getFirst("Range")
        if (range != null && !Range.matches(range)) {
            exchange.sendResponseHeaders(416, -1)
            return
        }
        var started = false
        try {
            withOnlineConnection(route.uri, route.proxy) { upstream ->
                upstream.requestMethod = method
                range?.let { upstream.setRequestProperty("Range", it) }
                val status = upstream.responseCode
                for (name in listOf("Content-Type", "Content-Range", "Accept-Ranges")) {
                    upstream.getHeaderField(name)?.let { exchange.responseHeaders.set(name, it) }
                }
                started = true
                if (status !in setOf(200, 206) || method == "HEAD") {
                    if (method == "HEAD") upstream.getHeaderField("Content-Length")?.let {
                        exchange.responseHeaders.set("Content-Length", it)
                    }
                    exchange.sendResponseHeaders(if (status in setOf(200, 206, 404, 416)) status else 502, -1)
                    return@withOnlineConnection
                }
                exchange.sendResponseHeaders(status, upstream.contentLengthLong.coerceAtLeast(0))
                upstream.inputStream.use { input -> exchange.responseBody.use { input.transferTo(it) } }
            }
        } catch (_: IOException) {
            if (!started) exchange.sendResponseHeaders(502, -1)
        }
    }

    override fun close() {
        server.stop(0)
        workers.shutdownNow()
    }

    private companion object {
        val Range = Regex("bytes=[0-9]{0,20}-[0-9]{0,20}")
    }
}

private const val MAX_AUDIO_BYTES = 512L * 1024 * 1024

private fun JsonObject.value(key: String) = (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()
    .replace("&quot;", "\"").replace("&#039;", "'").replace("&apos;", "'")
    .replace("&lt;", "<").replace("&gt;", ">").replace("&amp;", "&")

private fun trustedUrl(raw: String, host: String, scheme: String): String? {
    val uri = runCatching { URI(raw) }.getOrNull() ?: return null
    return uri.takeIf {
        it.scheme.equals(scheme, ignoreCase = true) && it.host.equals(host, ignoreCase = true) &&
            it.userInfo == null && it.fragment == null && (scheme == "http" || it.port in listOf(-1, 443))
    }?.toASCIIString()
}

internal fun isJioSaavnStream(path: String): Boolean = trustedUrl(path, "aac.saavncdn.com", "https") != null
