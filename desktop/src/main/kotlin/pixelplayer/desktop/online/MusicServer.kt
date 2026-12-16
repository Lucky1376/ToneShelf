package pixelplayer.desktop.online

import pixelplayer.desktop.i18n.tr

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.ByteBuffer
import java.nio.channels.SeekableByteChannel
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.DirectoryIteratorException
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.time.Duration
import java.util.HexFormat
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import org.jaudiotagger.audio.mp3.MP3File
import pixelplayer.desktop.BuildInfo
import pixelplayer.desktop.DownloadQuality
import pixelplayer.desktop.library.audioExtensions

enum class ServerKind { SUBSONIC, JELLYFIN }

class RemoteTrack internal constructor(
    val id: String,
    internal val downloadKey: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val disc: Int,
    val number: Int,
    val format: String,
    val streamUrl: String,
    val artworkUrl: String?,
    internal val originalSize: Long?,
) {
    internal val localKey get() = "pixelplayer:server-track:$downloadKey"
}

/** A user-initiated session. Online URLs and credentials are only valid for this session. */
class MusicServer private constructor(
    private val backend: ServerBackend,
    internal val downloadNamespace: String,
) : AutoCloseable {
    internal val kind get() = if (backend is SubsonicBackend) ServerKind.SUBSONIC else ServerKind.JELLYFIN
    private data class MediaRoute(val endpoint: () -> Endpoint, val artwork: Boolean, val cacheKey: String?, val contentType: String)

    @Volatile internal var playbackCache: PlaybackCache? = null

    private val closed = AtomicBoolean()
    private val routes = ConcurrentHashMap<String, MediaRoute>()
    private val routeKeys = ConcurrentHashMap<Pair<String, Boolean>, String>()
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val proxy = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        this.executor = this@MusicServer.executor
        createContext("/") { exchange -> exchange.use { proxyMedia(it) } }
        start()
    }

    fun tracks(): List<RemoteTrack> = tracks(catalogTracks())

    private fun catalogTracks(): List<ServerTrackMetadata> {
        checkOpen()
        backend.authenticate()
        return backend.catalog()
    }

    internal fun catalog(): ServerCatalog = ServerCatalog(downloadNamespace, catalogTracks(), playlists())

    internal fun tracks(catalog: ServerCatalog): List<RemoteTrack> {
        require(catalog.namespace == downloadNamespace)
        return tracks(catalog.tracks)
    }

    private fun tracks(entries: List<ServerTrackMetadata>): List<RemoteTrack> {
        checkOpen()
        return entries.map { entry ->
            val downloadKey = sha256("$downloadNamespace\n${entry.id}")
            val cacheKey = sha256("$downloadKey\n${entry.size}\n${entry.modifiedAt}\n${entry.durationMs}\n${entry.format}")
            RemoteTrack(
                id = entry.id,
                downloadKey = downloadKey,
                title = entry.title,
                artist = entry.artist,
                album = entry.album,
                genre = entry.genre,
                durationMs = entry.durationMs,
                disc = entry.disc,
                number = entry.number,
                format = entry.format,
                streamUrl = mediaUrl(entry.id, { backend.stream(entry.id) }, artwork = false, cacheKey = cacheKey, format = entry.format),
                artworkUrl = entry.coverId?.let { mediaUrl(it, { backend.artwork(it) }, artwork = true) },
                originalSize = entry.size,
            )
        }
    }

    internal fun playlists(): List<RemotePlaylist> {
        checkOpen()
        backend.authenticate()
        return backend.playlists()
    }

    /** Reuses completed files across sessions and never exposes a partially downloaded track. */
    fun download(track: RemoteTrack, directory: Path, progress: (Long, Long) -> Unit = { _, _ -> }): Path =
        download(track, directory, DownloadQuality.ORIGINAL, progress)

    @Synchronized
    fun download(
        track: RemoteTrack,
        directory: Path,
        quality: DownloadQuality,
        progress: (Long, Long) -> Unit = { _, _ -> },
    ): Path {
        checkOpen()
        val ownRoute = routeKeys[track.id to false]
        require(ownRoute != null && track.streamUrl == loopbackUrl(ownRoute)) {
            tr("Эта композиция относится к другому подключению")
        }
        Files.createDirectories(directory)
        downloadedFile(track, directory)?.let { return it }
        val sourceExtension = audioExtension(track.format.substringBefore(','))
        val subsonic = backend as? SubsonicBackend
        val bitrate = quality.bitrateKbps.takeIf { subsonic != null }
        val partial = Files.createTempFile(directory, ".downloading-", ".part")
        try {
            val response = send(backend.download(track.id, bitrate))
            val responseExtension = AUDIO_CONTENT_TYPES[contentType(response)]
            val fileExtension = TimedServerBody(response.body(), onlineRequestTimeout).use { body ->
                if (response.statusCode() in setOf(408, 429, 500, 502, 503, 504)) {
                    throw MusicServerUnavailable(tr("Сервер ответил с ошибкой HTTP {0}", response.statusCode()))
                }
                if (response.statusCode() != 200 || !isMediaType(response, artwork = false)) {
                    throw IOException(tr("Не удалось скачать композицию (HTTP {0})", response.statusCode()))
                }
                if (bitrate != null && responseExtension != null && responseExtension != "mp3") {
                    throw IOException(tr("Сервер не предоставил MP3 выбранного качества"))
                }
                val extension = if (bitrate != null) "mp3" else sourceExtension
                    ?: responseExtension
                    ?: response.headers().firstValue("Content-Disposition").orElse("").let { disposition ->
                        ENDING_FILE_EXTENSION.find(disposition)?.groupValues?.get(1)?.let(::audioExtension)
                    }
                    ?: throw IOException(tr("Сервер не указал формат аудиофайла"))
                if (extension !in audioExtensions) {
                    throw IOException(tr("Этот формат аудио не поддерживается: {0}", extension))
                }
                val declaredLength = response.headers().firstValueAsLong("Content-Length").orElse(-1)
                val expectedLength = if (isCloseDelimited(response, declaredLength)) {
                    if (bitrate == null) track.originalSize ?: subsonic?.originalSize(track.id) else null
                } else declaredLength
                if (expectedLength == null || response.headers().firstValue("Content-Range").isPresent) {
                    throw IOException(tr("Сервер прислал неполный файл"))
                }
                val count = Files.newOutputStream(partial).use { output ->
                    val buffer = ByteArray(64 * 1024)
                    var received = 0L
                    while (true) {
                        if (Thread.currentThread().isInterrupted) throw InterruptedException()
                        val read = body.read(buffer)
                        if (read < 0) break
                        output.write(buffer, 0, read)
                        received += read
                        progress(received, declaredLength)
                    }
                    received
                }
                if (count == 0L || expectedLength >= 0 && count != expectedLength) {
                    throw IOException(tr("Сервер прислал неполный файл"))
                }
                extension
            }
            if (bitrate != null) {
                val header = runCatching { MP3File(partial.toFile(), 0, true).getMP3AudioHeader() }.getOrNull()
                if (header?.mpegLayer != "Layer 3" || header.bitRateAsNumber !in 1L..bitrate.toLong()) {
                    throw IOException(tr("Сервер не предоставил MP3 выбранного качества"))
                }
                // Cached transcodes can support byte ranges, just like original files.
                val canBeOriginal = sourceExtension == null || sourceExtension == "mp3"
                if (canBeOriginal &&
                    !response.headers().firstValue("Accept-Ranges").orElse("").equals("none", ignoreCase = true) &&
                    subsonic?.originalSize(track.id)?.let { it != Files.size(partial) } != true
                ) {
                    throw IOException(tr("Сервер не предоставил MP3 выбранного качества"))
                }
            }
            val destination = directory.resolve("${track.downloadKey}.$fileExtension")
            replaceFile(partial, destination)
            return destination
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    private fun mediaUrl(id: String, endpoint: () -> Endpoint, artwork: Boolean, cacheKey: String? = null, format: String = ""): String {
        val key = routeKeys.computeIfAbsent(id to artwork) { UUID.randomUUID().toString() }
        val extension = audioExtension(format.substringBefore(','))
        val type = AUDIO_CONTENT_TYPES.entries.firstOrNull { it.value == extension }?.key ?: "application/octet-stream"
        routes[key] = MediaRoute(endpoint, artwork, cacheKey, type)
        return loopbackUrl(key)
    }

    private fun loopbackUrl(key: String) = "http://127.0.0.1:${proxy.address.port}/$key"

    private fun proxyMedia(exchange: HttpExchange) {
        val method = exchange.requestMethod
        if (method != "GET" && method != "HEAD") {
            exchange.sendResponseHeaders(405, -1)
            return
        }
        val route = routes[exchange.requestURI.rawPath.removePrefix("/")]
        if (route == null || exchange.requestURI.rawQuery != null) {
            exchange.sendResponseHeaders(404, -1)
            return
        }
        val range = exchange.requestHeaders.getFirst("Range")
        if (range != null && !RANGE.matches(range)) {
            exchange.sendResponseHeaders(416, -1)
            return
        }
        val cache = playbackCache
        val cacheKey = route.cacheKey
        if (cache != null && cacheKey != null) {
            try {
                cache.open(cacheKey)?.use { channel ->
                    if (serveCached(exchange, channel, range, route.contentType)) return
                }
            } catch (_: IOException) {
                // The decoder may close this request while switching tracks.
                return
            }
        }
        val response = try {
            send(route.endpoint(), method, range)
        } catch (_: IOException) {
            exchange.sendResponseHeaders(502, -1)
            return
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        TimedServerBody(response.body(), onlineRequestTimeout).use { body ->
            val status = response.statusCode()
            if (status !in setOf(200, 206) || !isMediaType(response, route.artwork)) {
                if (status == 416) copyResponseHeader(response, exchange, "Content-Range")
                exchange.sendResponseHeaders(if (status in setOf(404, 416)) status else 502, -1)
                return
            }
            exchange.responseHeaders.set("X-Content-Type-Options", "nosniff")
            exchange.responseHeaders.set("Cache-Control", "no-store")
            for (name in MEDIA_HEADERS) copyResponseHeader(response, exchange, name)
            val length = response.headers().firstValueAsLong("Content-Length").orElse(-1)
            if (method == "HEAD") {
                copyResponseHeader(response, exchange, "Content-Length")
                exchange.sendResponseHeaders(status, -1)
            } else {
                exchange.sendResponseHeaders(status, length.coerceAtLeast(0))
                val completeLength = if (cache != null && cacheKey != null) fullResponseLength(response, length) else null
                try {
                    val pending = if (completeLength != null && cacheKey != null) cache?.begin(cacheKey, completeLength) else null
                    pending.use {
                        exchange.responseBody.use { output ->
                            if (pending == null) {
                                body.transferTo(output)
                            } else {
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
    }

    private fun fullResponseLength(response: HttpResponse<InputStream>, length: Long): Long? {
        val headers = response.headers()
        val encoding = headers.firstValue("Content-Encoding").orElse("identity")
        if (!encoding.equals("identity", ignoreCase = true)) return null
        val contentRange = headers.firstValue("Content-Range").orElse(null)
        if (response.statusCode() == 200) {
            if (contentRange != null) return null
            // A close-delimited HTTP/1.x response cannot distinguish EOF from a dropped connection.
            if (isCloseDelimited(response, length)) return null
            return length
        }
        val match = COMPLETE_RANGE.matchEntire(contentRange ?: return null) ?: return null
        val end = match.groupValues[1].toLongOrNull() ?: return null
        val total = match.groupValues[2].toLongOrNull() ?: return null
        return total.takeIf { end == it - 1 && (length < 0 || length == it) }
    }

    private fun serveCached(exchange: HttpExchange, input: SeekableByteChannel, range: String?, contentType: String): Boolean {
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
        exchange.responseHeaders.set("Content-Type", contentType)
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

    private fun checkOpen() = check(!closed.get()) { tr("Подключение закрыто") }

    override fun close() {
        if (!closed.compareAndSet(false, true)) return
        proxy.stop(0)
        executor.shutdownNow()
        routes.clear()
        routeKeys.clear()
    }

    companion object {
        internal fun managedDownloadKey(path: Path, requireComplete: Boolean = true): String? {
            val name = path.fileName.toString()
            return name.substringBeforeLast('.').takeIf {
                DOWNLOAD_KEY.matches(it) && audioExtension(name.substringAfterLast('.')) != null &&
                    if (requireComplete) isCompleteFile(path) else Files.isRegularFile(path, NOFOLLOW_LINKS)
            }
        }

        private val DOWNLOAD_KEY = Regex("[0-9a-f]{64}")
        internal fun downloadedFile(track: RemoteTrack, directory: Path): Path? {
            val key = track.downloadKey
            val extension = audioExtension(track.format.substringBefore(','))
            if (extension != null && extension in audioExtensions) {
                val path = directory.resolve("$key.$extension")
                if (isCompleteFile(path)) return path
            }
            if (!Files.isDirectory(directory)) return null
            return try {
                Files.newDirectoryStream(directory, "$key.*").use { files ->
                    files.firstOrNull {
                        audioExtension(it.fileName.toString().substringAfterLast('.')) in audioExtensions && isCompleteFile(it)
                    }
                }
            } catch (_: IOException) {
                null
            } catch (_: DirectoryIteratorException) {
                null
            }
        }

        fun connect(kind: ServerKind, baseUrl: String, username: String, password: String): MusicServer {
            require(username.isNotBlank()) { tr("Укажи имя пользователя") }
            val origin = serverBase(baseUrl)
            val backend = when (kind) {
                ServerKind.SUBSONIC -> SubsonicBackend(origin, username, password).apply { authenticate() }
                ServerKind.JELLYFIN -> JellyfinBackend.connect(origin, username, password)
            }
            return MusicServer(backend, sha256("$kind\n$origin\n$username"))
        }

        internal fun prepareSubsonic(baseUrl: String, username: String, password: String): MusicServer {
            require(username.isNotBlank()) { tr("Укажи имя пользователя") }
            val origin = serverBase(baseUrl)
            return MusicServer(SubsonicBackend(origin, username, password), sha256("${ServerKind.SUBSONIC}\n$origin\n$username"))
        }

        private val RANGE = Regex("bytes=[0-9]{0,20}-[0-9]{0,20}")
        private val COMPLETE_RANGE = Regex("bytes 0-([0-9]+)/([0-9]+)", RegexOption.IGNORE_CASE)
        private val MEDIA_HEADERS = listOf("Content-Type", "Content-Range", "Accept-Ranges")
        private val AUDIO_SUFFIXES = setOf("mp3", "m4a", "aac", "wav", "flac", "alac", "aiff", "aif", "ogg", "oga", "opus", "webm", "wma", "ape", "m4b", "dsf", "dff")
        private val AUDIO_CONTENT_TYPES = mapOf(
            "audio/mpeg" to "mp3", "audio/mp3" to "mp3", "audio/mp4" to "m4a", "audio/aac" to "aac",
            "audio/flac" to "flac", "audio/x-flac" to "flac", "audio/wav" to "wav", "audio/x-wav" to "wav",
            "audio/ogg" to "ogg", "application/ogg" to "ogg", "audio/opus" to "opus", "audio/webm" to "webm",
            "audio/aiff" to "aiff", "audio/x-aiff" to "aiff", "audio/x-ms-wma" to "wma",
        )
        private val ENDING_FILE_EXTENSION = Regex("""\.([a-zA-Z0-9]{2,5})(?=[";]|$)""")

        private fun audioExtension(value: String) = value.trim().lowercase(Locale.ROOT).takeIf { it in AUDIO_SUFFIXES }
        private fun isCompleteFile(path: Path): Boolean = try {
            Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.isReadable(path) && Files.size(path) > 0
        } catch (_: IOException) {
            false
        }
        private fun contentType(response: HttpResponse<InputStream>) =
            response.headers().firstValue("Content-Type").orElse("application/octet-stream")
                .substringBefore(';').trim().lowercase(Locale.ROOT)

        private fun isMediaType(response: HttpResponse<InputStream>, artwork: Boolean): Boolean {
            val type = contentType(response)
            return if (artwork) type in setOf("image/jpeg", "image/png", "image/webp", "image/gif", "image/avif", "image/bmp")
            else type.startsWith("audio/") || type in setOf("application/octet-stream", "application/ogg", "video/webm", "video/mp4")
        }

        private fun copyResponseHeader(response: HttpResponse<InputStream>, exchange: HttpExchange, name: String) {
            response.headers().firstValue(name).ifPresent { exchange.responseHeaders.set(name, it) }
        }
    }
}

private interface ServerBackend {
    fun authenticate() = Unit
    fun catalog(): List<ServerTrackMetadata>
    fun playlists(): List<RemotePlaylist> = emptyList()
    fun stream(id: String): Endpoint
    fun artwork(id: String): Endpoint
    fun download(id: String, bitrate: Int?): Endpoint
}

private class SubsonicBackend(
    private val origin: URI,
    private val username: String,
    password: String,
) : ServerBackend {
    private var pendingPassword: String? = password
    private val salt = UUID.randomUUID().toString().replace("-", "")
    @Volatile private var auth = mapOf("u" to username, "t" to digest("MD5", password + salt), "s" to salt)
    @Volatile private var navidrome = false

    private fun endpoint(name: String, params: Map<String, String> = emptyMap()) =
        Endpoint(appendUrl(origin, "/rest/$name.view", auth + mapOf("v" to "1.16.1", "c" to CLIENT) + params))

    private fun api(name: String, params: Map<String, String> = emptyMap()): JsonObject {
        val response = json(endpoint(name, params + ("f" to "json")), timedBody = true).objectAt("subsonic-response")
            ?: throw IOException(tr("Не удалось прочитать ответ Subsonic"))
        if (response.stringAt("status") != "ok") {
            throw SubsonicFailure(response.objectAt("error")?.longAt("code"))
        }
        return response
    }

    @Synchronized
    override fun authenticate() {
        val password = pendingPassword ?: return
        val hello = try {
            api("ping")
        } catch (failure: SubsonicFailure) {
            if (failure.code !in setOf(40L, 41L)) throw failure
            auth = mapOf("u" to username, "p" to "enc:" + HEX.formatHex(password.encodeToByteArray()))
            api("ping")
        }
        navidrome = hello.stringAt("type").equals("navidrome", ignoreCase = true)
        pendingPassword = null
    }

    override fun catalog(): List<ServerTrackMetadata> {
        if (navidrome) {
            try {
                return searchCatalog()
            } catch (failure: SubsonicFailure) {
                if (failure.code !in setOf(0L, 10L, 20L, 50L)) throw failure
            }
        }
        val entries = linkedMapOf<String, ServerTrackMetadata>()
        val albumIds = hashSetOf<String>()
        var offset = 0
        while (true) {
            val albums = api("getAlbumList2", mapOf("type" to "alphabeticalByName", "offset" to offset.toString(), "size" to "200"))
                .requiredObject("albumList2").catalogEntries("album")
            if (albums.isEmpty()) break
            val fresh = albums.map { album ->
                val id = album.catalogId()
                if (!albumIds.add(id)) throw invalidCatalog()
                id to album.stringAt("coverArt")
            }
            val details = readSubsonicDetails(fresh) { (id, cover) ->
                api("getAlbum", mapOf("id" to id)).requiredObject("album") to cover
            }
            for ((detail, cover) in details) {
                for (song in detail.catalogEntries("song", countField = "songCount")) {
                    val track = song.trackMetadata(detail, cover)
                    entries.putIfAbsent(track.id, track)
                }
            }
            offset += albums.size
        }
        return entries.values.toList()
    }

    private fun searchCatalog(): List<ServerTrackMetadata> {
        val entries = linkedMapOf<String, ServerTrackMetadata>()
        var offset = 0
        while (true) {
            val result = api("search3", mapOf(
                "query" to "", "artistCount" to "0", "albumCount" to "0",
                "songCount" to "1000", "songOffset" to offset.toString(),
            )).requiredObject("searchResult3")
            val page = result.catalogEntries("song")
            if (page.isEmpty()) return entries.values.toList()
            for (song in page) {
                val track = song.trackMetadata()
                if (entries.putIfAbsent(track.id, track) != null) throw invalidCatalog()
            }
            offset += page.size
        }
    }

    private fun JsonObject.trackMetadata(album: JsonObject? = null, cover: String? = null): ServerTrackMetadata {
        val id = catalogId()
        return ServerTrackMetadata(
            id = id,
            title = stringAt("title") ?: id,
            artist = stringAt("artist") ?: album?.stringAt("artist").orEmpty(),
            album = stringAt("album") ?: album?.stringAt("name").orEmpty(),
            genre = stringAt("genre").orEmpty(),
            durationMs = (longAt("duration") ?: 0).coerceIn(0, Long.MAX_VALUE / 1000) * 1000,
            disc = indexAt("discNumber"),
            number = indexAt("track"),
            format = stringAt("suffix").orEmpty(),
            coverId = stringAt("coverArt") ?: album?.stringAt("coverArt") ?: cover,
            size = longAt("size")?.takeIf { it > 0 },
            modifiedAt = stringAt("changed") ?: stringAt("created"),
        )
    }

    override fun playlists(): List<RemotePlaylist> {
        val lists = try {
            api("getPlaylists").requiredObject("playlists").catalogEntries("playlist")
        } catch (e: SubsonicFailure) {
            if (e.code == 20L || e.code == 50L) return emptyList()
            throw e
        }
        val summaries = lists.map { it.catalogId() to it.stringAt("name") }
        if (summaries.distinctBy { it.first }.size != summaries.size) throw invalidCatalog()
        return readSubsonicDetails(summaries) { (id, name) ->
            val detail = try {
                api("getPlaylist", mapOf("id" to id)).requiredObject("playlist")
            } catch (e: SubsonicFailure) {
                if (e.code == 50L || e.code == 70L) return@readSubsonicDetails null
                throw e
            }
            val tracks = detail.catalogEntries("entry", countField = "songCount").map { it.catalogId() }
            RemotePlaylist(id, detail.stringAt("name") ?: name ?: id, tracks)
        }.filterNotNull()
    }

    private fun JsonObject.requiredObject(name: String): JsonObject = objectAt(name) ?: throw invalidCatalog()

    private fun JsonObject.catalogId(): String = stringAt("id") ?: throw invalidCatalog()

    private fun JsonObject.catalogEntries(name: String, countField: String? = null): List<JsonObject> {
        val values = when (val field = this[name]) {
            null -> emptyList()
            is JsonArray -> field
            else -> throw invalidCatalog()
        }
        if (countField != null && longAt(countField)?.let { it > values.size } == true) throw invalidCatalog()
        return values.map { it as? JsonObject ?: throw invalidCatalog() }
    }

    private fun invalidCatalog() = IOException(tr("Не удалось прочитать ответ Subsonic"))

    override fun stream(id: String) = endpoint("stream", mapOf("id" to id, "format" to "raw"))
    override fun artwork(id: String) = endpoint("getCoverArt", mapOf("id" to id, "size" to "720"))
    override fun download(id: String, bitrate: Int?) = endpoint(
        "download",
        if (bitrate == null) mapOf("id" to id, "format" to "raw")
        else mapOf("id" to id, "format" to "mp3", "bitrate" to bitrate.toString()),
    )

    fun originalSize(id: String): Long? =
        api("getSong", mapOf("id" to id)).objectAt("song")?.longAt("size")?.takeIf { it > 0 }

}

private val subsonicRequests = Dispatchers.IO.limitedParallelism(6)

private fun <T, R> readSubsonicDetails(items: List<T>, read: (T) -> R): List<R> = runBlocking {
    items.map { item -> async(subsonicRequests) { runInterruptible { read(item) } } }.awaitAll()
}

private class SubsonicFailure(val code: Long?) : IOException(tr("Ошибка Subsonic (код {0})", code ?: tr("не указан")))

private class JellyfinBackend(
    private val origin: URI,
    private val userId: String,
    private val authorization: String,
) : ServerBackend {
    private fun endpoint(path: String, params: Map<String, String> = emptyMap()) =
        Endpoint(appendUrl(origin, path, params), authorization)

    override fun catalog(): List<ServerTrackMetadata> {
        val entries = linkedMapOf<String, ServerTrackMetadata>()
        var offset = 0
        var knownTotal: Long? = null
        while (true) {
            val request = endpoint("/Items", mapOf(
                "UserId" to userId,
                "IncludeItemTypes" to "Audio",
                "Recursive" to "true",
                "Fields" to "MediaSources,Genres",
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "StartIndex" to offset.toString(),
                "Limit" to "200",
            ))
            val items = try {
                json(request, timedBody = true)
            } catch (e: ServerHttpError) {
                if (e.status == 401) throw MusicServerAuthenticationExpired()
                throw e
            }
            val page = items["Items"] as? JsonArray ?: throw invalidCatalog()
            val total = items.longAt("TotalRecordCount")
            if ("TotalRecordCount" in items && (total == null || total < 0)) throw invalidCatalog()
            if (knownTotal != null && total != null && total != knownTotal) throw invalidCatalog()
            knownTotal = total ?: knownTotal
            if (knownTotal != null && offset.toLong() + page.size > knownTotal) throw invalidCatalog()
            if (page.isEmpty() && knownTotal?.let { offset < it } == true) throw invalidCatalog()
            if (page.isEmpty()) break
            for (raw in page) {
                val item = raw as? JsonObject ?: throw invalidCatalog()
                val id = item.stringAt("Id") ?: throw invalidCatalog()
                if (id in entries) throw invalidCatalog()
                val media = item.arrayAt("MediaSources").firstOrNull() as? JsonObject
                entries[id] = ServerTrackMetadata(
                    id = id,
                    title = item.stringAt("Name") ?: id,
                    artist = item.names("Artists").ifBlank { item.stringAt("AlbumArtist").orEmpty() },
                    album = item.stringAt("Album").orEmpty(),
                    genre = item.names("Genres"),
                    durationMs = (item.longAt("RunTimeTicks") ?: 0).coerceAtLeast(0) / 10_000,
                    disc = item.indexAt("ParentIndexNumber"),
                    number = item.indexAt("IndexNumber"),
                    format = media?.stringAt("Container") ?: item.stringAt("Container").orEmpty(),
                    coverId = id.takeIf { item.objectAt("ImageTags")?.stringAt("Primary") != null } ?: item.stringAt("AlbumId"),
                    size = media?.longAt("Size")?.takeIf { it > 0 },
                    modifiedAt = item.stringAt("DateLastSaved") ?: item.stringAt("DateModified"),
                )
            }
            offset += page.size
            if (knownTotal != null && offset.toLong() == knownTotal) break
        }
        return entries.values.toList()
    }

    private fun invalidCatalog() = IOException(tr("Не удалось прочитать ответ сервера"))

    override fun stream(id: String) = endpoint("/Audio/${segment(id)}/stream", mapOf("static" to "true"))
    override fun artwork(id: String) = endpoint("/Items/${segment(id)}/Images/Primary", mapOf("maxWidth" to "720"))
    override fun download(id: String, bitrate: Int?) = endpoint("/Items/${segment(id)}/Download")

    companion object {
        fun connect(origin: URI, username: String, password: String): JellyfinBackend {
            val device = "PixelPlayerOSS-Desktop-" + sha256("$origin\n$username").take(24)
            val auth = "MediaBrowser Client=\"$CLIENT\", Device=\"Windows\", DeviceId=\"$device\", Version=\"${BuildInfo.version}\""
            val body = JsonObject(mapOf("Username" to JsonPrimitive(username), "Pw" to JsonPrimitive(password)))
            val response = json(Endpoint(appendUrl(origin, "/Users/AuthenticateByName"), auth), body.toString(), timedBody = true)
            val token = response.stringAt("AccessToken")?.takeIf { TOKEN.matches(it) }
            val userId = response.objectAt("User")?.stringAt("Id")
            if (token == null || userId == null) throw IOException(tr("Не удалось прочитать данные входа Jellyfin"))
            return JellyfinBackend(origin, userId, "$auth, Token=\"$token\"")
        }

        private val TOKEN = Regex("[A-Za-z0-9_~+/=-]{1,512}")
    }
}

internal class Endpoint(val uri: URI, val authorization: String? = null)

internal class MusicServerUnavailable(message: String) : IOException(message)
internal class MusicServerAuthenticationExpired : IOException(tr("Сессия Jellyfin истекла. Войди снова."))
private class ServerHttpError(val status: Int) : IOException(tr("Сервер ответил с ошибкой HTTP {0}", status))

internal const val CLIENT = BuildInfo.NAME
private val onlineClient: HttpClient = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(12))
    .followRedirects(HttpClient.Redirect.NEVER)
    .build()

internal fun json(
    endpoint: Endpoint, post: String? = null, notFoundIsEmpty: Boolean = false,
    timeout: Duration = onlineRequestTimeout,
    timedBody: Boolean = false,
): JsonObject {
    val response = send(endpoint, if (post == null) "GET" else "POST", post = post, accept = "application/json", timeout = timeout)
    val responseBody = if (timedBody) TimedServerBody(response.body(), timeout) else response.body()
    responseBody.use { body ->
        if (notFoundIsEmpty && response.statusCode() == 404) return JsonObject(emptyMap())
        if (response.statusCode() != 200) throw ServerHttpError(response.statusCode())
        val bytes = body.readNBytes(MAX_JSON_BYTES + 1)
        if (bytes.size > MAX_JSON_BYTES) throw IOException(tr("Слишком большой ответ сервера"))
        return try {
            Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject ?: throw IOException(tr("Не удалось прочитать ответ сервера"))
        } catch (_: IllegalArgumentException) {
            throw IOException(tr("Не удалось прочитать ответ сервера"))
        }
    }
}

private const val MAX_JSON_BYTES = 16 * 1024 * 1024
private val onlineRequestTimeout = Duration.ofSeconds(35)

private fun isCloseDelimited(response: HttpResponse<*>, length: Long): Boolean =
    length < 0 && response.version() == HttpClient.Version.HTTP_1_1 &&
        response.headers().allValues("Transfer-Encoding").none { value ->
            value.split(',').any { it.trim().equals("chunked", ignoreCase = true) }
        }

private val bodyTimeouts = ScheduledThreadPoolExecutor(1) { command ->
    Thread(command, "music-server-body-timeout").apply { isDaemon = true }
}.apply { removeOnCancelPolicy = true }

internal class TimedServerBody(
    private val source: InputStream,
    private val timeout: Duration,
) : FilterInputStream(source) {
    override fun read(): Int = readWithTimeout { source.read() }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int =
        readWithTimeout { source.read(buffer, offset, length) }

    private inline fun readWithTimeout(read: () -> Int): Int {
        val finished = AtomicBoolean()
        val alarm = bodyTimeouts.schedule({
            if (finished.compareAndSet(false, true)) runCatching { source.close() }
        }, timeout.toMillis(), TimeUnit.MILLISECONDS)
        try {
            val count = read()
            if (finished.compareAndSet(false, true)) return count
            throw MusicServerUnavailable(tr("Сервер не ответил вовремя"))
        } catch (e: IOException) {
            if (Thread.currentThread().isInterrupted) throw InterruptedException()
            if (!finished.compareAndSet(false, true)) throw MusicServerUnavailable(tr("Сервер не ответил вовремя"))
            throw MusicServerUnavailable(tr("Не удалось связаться с сервером"))
        } finally {
            alarm.cancel(false)
        }
    }
}

internal fun send(
    endpoint: Endpoint,
    method: String = "GET",
    range: String? = null,
    post: String? = null,
    accept: String? = null,
    timeout: Duration = onlineRequestTimeout,
    referer: String? = null,
): HttpResponse<InputStream> {
    val request = HttpRequest.newBuilder(endpoint.uri)
        .timeout(timeout)
        .header("User-Agent", "${BuildInfo.NAME}/${BuildInfo.version} (+${BuildInfo.REPOSITORY})")
        .method(method, if (post == null) HttpRequest.BodyPublishers.noBody() else HttpRequest.BodyPublishers.ofString(post))
    endpoint.authorization?.let { request.header("Authorization", it) }
    range?.let { request.header("Range", it) }
    accept?.let { request.header("Accept", it) }
    referer?.let { request.header("Referer", it) }
    if (post != null) request.header("Content-Type", "application/json")
    return try {
        onlineClient.send(request.build(), HttpResponse.BodyHandlers.ofInputStream())
    } catch (e: IOException) {
        // The network exception can refer to the full URI, including Subsonic authentication.
        throw MusicServerUnavailable(if (e is java.net.http.HttpTimeoutException) tr("Сервер не ответил вовремя") else tr("Не удалось связаться с сервером"))
    }
}

private fun serverBase(input: String): URI {
    val value = try {
        URI.create(input.trim().trimEnd('/')).normalize()
    } catch (_: IllegalArgumentException) {
        throw IllegalArgumentException(tr("Укажи адрес сервера с http:// или https://"))
    }
    require(value.scheme in setOf("http", "https") && value.host != null && value.userInfo == null &&
        value.rawQuery == null && value.rawFragment == null) {
        tr("Укажи адрес сервера с http:// или https://, без логина и параметров")
    }
    return value
}

internal fun replaceFile(partial: Path, destination: Path) {
    try {
        Files.move(partial, destination, ATOMIC_MOVE, REPLACE_EXISTING)
    } catch (_: AtomicMoveNotSupportedException) {
        Files.move(partial, destination, REPLACE_EXISTING)
    }
}

private val HEX = HexFormat.of()
private fun digest(algorithm: String, input: String): String =
    HEX.formatHex(MessageDigest.getInstance(algorithm).digest(input.encodeToByteArray()))
internal fun sha256(input: String) = digest("SHA-256", input)
private fun encode(s: String) = URLEncoder.encode(s, Charsets.UTF_8)
private fun segment(s: String) = encode(s).replace("+", "%20").replace(".", "%2E")

internal fun appendUrl(base: URI, path: String, params: Map<String, String> = emptyMap()): URI {
    val query = params.entries.joinToString("&") { (key, value) -> "${encode(key)}=${encode(value)}" }
    return URI.create(base.toASCIIString().trimEnd('/') + path + if (query.isEmpty()) "" else "?$query")
}

internal fun JsonObject.stringAt(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull?.trim()?.takeIf(String::isNotEmpty)
internal fun JsonObject.longAt(key: String) = (this[key] as? JsonPrimitive)?.longOrNull
private fun JsonObject.indexAt(key: String) = (longAt(key) ?: 0).coerceIn(0, Int.MAX_VALUE.toLong()).toInt()
internal fun JsonObject.objectAt(key: String) = this[key] as? JsonObject
internal fun JsonObject.arrayAt(key: String) = (this[key] as? JsonArray).orEmpty()
private fun JsonObject.names(key: String) = arrayAt(key).mapNotNull { (it as? JsonPrimitive)?.contentOrNull }.joinToString(", ")
