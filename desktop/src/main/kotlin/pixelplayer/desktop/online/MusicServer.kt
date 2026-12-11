package pixelplayer.desktop.online

import pixelplayer.desktop.i18n.tr

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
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
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.longOrNull
import pixelplayer.desktop.BuildInfo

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
) {
    internal val localKey get() = "pixelplayer:server-track:$downloadKey"
}

internal data class RemotePlaylist(val id: String, val name: String, val trackIds: List<String>)

/** A user-initiated session. Online URLs and credentials are only valid for this session. */
class MusicServer private constructor(
    private val backend: ServerBackend,
    internal val downloadNamespace: String,
) : AutoCloseable {
    private data class MediaRoute(val endpoint: Endpoint, val artwork: Boolean)

    private val closed = AtomicBoolean()
    private val routes = ConcurrentHashMap<String, MediaRoute>()
    private val routeKeys = ConcurrentHashMap<Pair<String, Boolean>, String>()
    private val executor = Executors.newVirtualThreadPerTaskExecutor()
    private val proxy = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0).apply {
        this.executor = this@MusicServer.executor
        createContext("/") { exchange -> exchange.use { proxyMedia(it) } }
        start()
    }

    fun tracks(): List<RemoteTrack> {
        checkOpen()
        return backend.catalog().map { entry ->
            RemoteTrack(
                id = entry.id,
                downloadKey = sha256("$downloadNamespace\n${entry.id}"),
                title = entry.title,
                artist = entry.artist,
                album = entry.album,
                genre = entry.genre,
                durationMs = entry.durationMs,
                disc = entry.disc,
                number = entry.number,
                format = entry.format,
                streamUrl = mediaUrl(entry.id, backend.stream(entry.id), artwork = false),
                artworkUrl = entry.coverId?.let { mediaUrl(it, backend.artwork(it), artwork = true) },
            )
        }
    }

    internal fun playlists(): List<RemotePlaylist> {
        checkOpen()
        return backend.playlists()
    }

    /** Reuses completed files across sessions and never exposes a partially downloaded track. */
    @Synchronized
    fun download(track: RemoteTrack, directory: Path, progress: (Long, Long) -> Unit = { _, _ -> }): Path {
        checkOpen()
        val ownRoute = routeKeys[track.id to false]
        require(ownRoute != null && track.streamUrl == loopbackUrl(ownRoute)) {
            tr("Эта композиция относится к другому подключению")
        }
        Files.createDirectories(directory)
        downloadedFile(track, directory)?.let { return it }
        val extension = audioExtension(track.format.substringBefore(','))
        val partial = Files.createTempFile(directory, ".downloading-", ".part")
        try {
            val response = send(backend.download(track.id))
            val fileExtension = extension
                ?: AUDIO_CONTENT_TYPES[contentType(response)]
                ?: response.headers().firstValue("Content-Disposition").orElse("").let { disposition ->
                    ENDING_FILE_EXTENSION.find(disposition)?.groupValues?.get(1)?.let(::audioExtension)
                }
            response.body().use { body ->
                if (response.statusCode() != 200 || !isMediaType(response, artwork = false)) {
                    throw IOException(tr("Не удалось скачать композицию (HTTP {0})", response.statusCode()))
                }
                if (fileExtension == null) throw IOException(tr("Сервер не указал формат аудиофайла"))
                val declaredLength = response.headers().firstValueAsLong("Content-Length").orElse(-1)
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
                if (count == 0L || declaredLength >= 0 && count != declaredLength) {
                    throw IOException(tr("Сервер прислал неполный файл"))
                }
            }
            val destination = directory.resolve("${track.downloadKey}.$fileExtension")
            replaceFile(partial, destination)
            return destination
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    private fun mediaUrl(id: String, endpoint: Endpoint, artwork: Boolean): String {
        val key = routeKeys.computeIfAbsent(id to artwork) { UUID.randomUUID().toString() }
        routes[key] = MediaRoute(endpoint, artwork)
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
        val response = try {
            send(route.endpoint, method, range)
        } catch (_: IOException) {
            exchange.sendResponseHeaders(502, -1)
            return
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
            return
        }
        response.body().use { body ->
            val status = response.statusCode()
            if (status !in setOf(200, 206) || !isMediaType(response, route.artwork)) {
                if (status == 416) copyResponseHeader(response, exchange, "Content-Range")
                exchange.sendResponseHeaders(if (status in setOf(404, 416)) status else 502, -1)
                return
            }
            exchange.responseHeaders.set("X-Content-Type-Options", "nosniff")
            exchange.responseHeaders.set("Cache-Control", "no-store")
            for (name in MEDIA_HEADERS) copyResponseHeader(response, exchange, name)
            val length = response.headers().firstValueAsLong("Content-Length").orElse(0)
            if (method == "HEAD") {
                copyResponseHeader(response, exchange, "Content-Length")
                exchange.sendResponseHeaders(status, -1)
            } else {
                exchange.sendResponseHeaders(status, length)
                try {
                    exchange.responseBody.use { body.transferTo(it) }
                } catch (_: IOException) {
                    // Seeking and advancing a track can close the decoder's current request.
                }
            }
        }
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
        internal fun managedDownloadKey(path: Path): String? {
            val name = path.fileName.toString()
            return name.substringBeforeLast('.').takeIf {
                DOWNLOAD_KEY.matches(it) && audioExtension(name.substringAfterLast('.')) != null && isCompleteFile(path)
            }
        }

        private val DOWNLOAD_KEY = Regex("[0-9a-f]{64}")
        internal fun downloadedFile(track: RemoteTrack, directory: Path): Path? {
            val key = track.downloadKey
            val extension = audioExtension(track.format.substringBefore(','))
            if (extension != null) {
                val path = directory.resolve("$key.$extension")
                if (isCompleteFile(path)) return path
            }
            if (!Files.isDirectory(directory)) return null
            return try {
                Files.newDirectoryStream(directory, "$key.*").use { files ->
                    files.firstOrNull {
                        audioExtension(it.fileName.toString().substringAfterLast('.')) != null && isCompleteFile(it)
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
                ServerKind.SUBSONIC -> SubsonicBackend.connect(origin, username, password)
                ServerKind.JELLYFIN -> JellyfinBackend.connect(origin, username, password)
            }
            return MusicServer(backend, sha256("$kind\n$origin\n$username"))
        }

        private val RANGE = Regex("bytes=[0-9]{0,20}-[0-9]{0,20}")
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

private data class Entry(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val genre: String,
    val durationMs: Long,
    val disc: Int,
    val number: Int,
    val format: String,
    val coverId: String?,
)

private interface ServerBackend {
    fun catalog(): List<Entry>
    fun playlists(): List<RemotePlaylist> = emptyList()
    fun stream(id: String): Endpoint
    fun artwork(id: String): Endpoint
    fun download(id: String): Endpoint
}

private class SubsonicBackend(
    private val origin: URI,
    private val auth: Map<String, String>,
) : ServerBackend {
    private fun endpoint(name: String, params: Map<String, String> = emptyMap()) =
        Endpoint(appendUrl(origin, "/rest/$name.view", auth + mapOf("v" to "1.16.1", "c" to CLIENT) + params))

    private fun api(name: String, params: Map<String, String> = emptyMap()): JsonObject {
        val response = json(endpoint(name, params + ("f" to "json"))).objectAt("subsonic-response")
            ?: throw IOException(tr("Не удалось прочитать ответ Subsonic"))
        if (response.stringAt("status") != "ok") {
            throw SubsonicFailure(response.objectAt("error")?.longAt("code"))
        }
        return response
    }

    override fun catalog(): List<Entry> {
        val entries = linkedMapOf<String, Entry>()
        val albumIds = hashSetOf<String>()
        var offset = 0
        while (true) {
            val albums = api("getAlbumList2", mapOf("type" to "alphabeticalByName", "offset" to offset.toString(), "size" to "200"))
                .objectAt("albumList2")?.arrayAt("album").orEmpty()
            if (albums.isEmpty()) break
            var fresh = false
            for (value in albums) {
                val album = value as? JsonObject ?: continue
                val albumId = album.stringAt("id") ?: continue
                if (!albumIds.add(albumId)) continue
                fresh = true
                val detail = api("getAlbum", mapOf("id" to albumId)).objectAt("album") ?: continue
                for (song in detail.arrayAt("song")) {
                    val item = song as? JsonObject ?: continue
                    val id = item.stringAt("id") ?: continue
                    entries.putIfAbsent(id, Entry(
                        id = id,
                        title = item.stringAt("title") ?: id,
                        artist = item.stringAt("artist") ?: detail.stringAt("artist").orEmpty(),
                        album = item.stringAt("album") ?: detail.stringAt("name").orEmpty(),
                        genre = item.stringAt("genre").orEmpty(),
                        durationMs = (item.longAt("duration") ?: 0).coerceIn(0, Long.MAX_VALUE / 1000) * 1000,
                        disc = item.indexAt("discNumber"),
                        number = item.indexAt("track"),
                        format = item.stringAt("suffix").orEmpty(),
                        coverId = item.stringAt("coverArt") ?: detail.stringAt("coverArt") ?: album.stringAt("coverArt"),
                    ))
                }
            }
            if (!fresh) break
            offset += albums.size
        }
        return entries.values.toList()
    }

    override fun playlists(): List<RemotePlaylist> {
        val lists = try {
            api("getPlaylists").objectAt("playlists")?.arrayAt("playlist").orEmpty()
        } catch (e: SubsonicFailure) {
            if (e.code == 20L || e.code == 50L) return emptyList()
            throw e
        }
        return lists.mapNotNull { value ->
            val list = value as? JsonObject ?: return@mapNotNull null
            val id = list.stringAt("id") ?: return@mapNotNull null
            val detail = try {
                api("getPlaylist", mapOf("id" to id)).objectAt("playlist")
            } catch (e: SubsonicFailure) {
                if (e.code == 50L || e.code == 70L) return@mapNotNull null
                throw e
            } ?: return@mapNotNull null
            val tracks = detail.arrayAt("entry").mapNotNull { (it as? JsonObject)?.stringAt("id") }
            RemotePlaylist(id, detail.stringAt("name") ?: list.stringAt("name") ?: id, tracks)
        }.distinctBy(RemotePlaylist::id)
    }

    override fun stream(id: String) = endpoint("stream", mapOf("id" to id, "format" to "raw"))
    override fun artwork(id: String) = endpoint("getCoverArt", mapOf("id" to id, "size" to "720"))
    override fun download(id: String) = endpoint("download", mapOf("id" to id))

    companion object {
        fun connect(origin: URI, username: String, password: String): SubsonicBackend {
            val salt = UUID.randomUUID().toString().replace("-", "")
            val token = digest("MD5", password + salt)
            val session = SubsonicBackend(origin, mapOf("u" to username, "t" to token, "s" to salt))
            try {
                session.api("ping")
                return session
            } catch (failure: SubsonicFailure) {
                if (failure.code !in setOf(40L, 41L)) throw failure
                val legacy = SubsonicBackend(origin, mapOf("u" to username, "p" to "enc:" + HEX.formatHex(password.encodeToByteArray())))
                legacy.api("ping")
                return legacy
            }
        }
    }
}

private class SubsonicFailure(val code: Long?) : IOException(tr("Ошибка Subsonic (код {0})", code ?: tr("не указан")))

private class JellyfinBackend(
    private val origin: URI,
    private val userId: String,
    private val authorization: String,
) : ServerBackend {
    private fun endpoint(path: String, params: Map<String, String> = emptyMap()) =
        Endpoint(appendUrl(origin, path, params), authorization)

    override fun catalog(): List<Entry> {
        val entries = linkedMapOf<String, Entry>()
        var offset = 0
        while (true) {
            val items = json(endpoint("/Items", mapOf(
                "UserId" to userId,
                "IncludeItemTypes" to "Audio",
                "Recursive" to "true",
                "Fields" to "MediaSources,Genres",
                "SortBy" to "SortName",
                "SortOrder" to "Ascending",
                "StartIndex" to offset.toString(),
                "Limit" to "200",
            )))
            val page = items.arrayAt("Items")
            if (page.isEmpty()) break
            var fresh = false
            for (raw in page) {
                val item = raw as? JsonObject ?: continue
                val id = item.stringAt("Id") ?: continue
                if (id in entries) continue
                fresh = true
                entries[id] = Entry(
                    id = id,
                    title = item.stringAt("Name") ?: id,
                    artist = item.names("Artists").ifBlank { item.stringAt("AlbumArtist").orEmpty() },
                    album = item.stringAt("Album").orEmpty(),
                    genre = item.names("Genres"),
                    durationMs = (item.longAt("RunTimeTicks") ?: 0).coerceAtLeast(0) / 10_000,
                    disc = item.indexAt("ParentIndexNumber"),
                    number = item.indexAt("IndexNumber"),
                    format = (item.arrayAt("MediaSources").firstOrNull() as? JsonObject)?.stringAt("Container")
                        ?: item.stringAt("Container").orEmpty(),
                    coverId = id.takeIf { item.objectAt("ImageTags")?.stringAt("Primary") != null } ?: item.stringAt("AlbumId"),
                )
            }
            offset += page.size
            val total = items.longAt("TotalRecordCount")
            if (!fresh || total != null && offset >= total) break
        }
        return entries.values.toList()
    }

    override fun stream(id: String) = endpoint("/Audio/${segment(id)}/stream", mapOf("static" to "true"))
    override fun artwork(id: String) = endpoint("/Items/${segment(id)}/Images/Primary", mapOf("maxWidth" to "720"))
    override fun download(id: String) = endpoint("/Items/${segment(id)}/Download")

    companion object {
        fun connect(origin: URI, username: String, password: String): JellyfinBackend {
            val device = "PixelPlayerOSS-Desktop-" + sha256("$origin\n$username").take(24)
            val auth = "MediaBrowser Client=\"$CLIENT\", Device=\"Windows\", DeviceId=\"$device\", Version=\"${BuildInfo.version}\""
            val body = JsonObject(mapOf("Username" to JsonPrimitive(username), "Pw" to JsonPrimitive(password)))
            val response = json(Endpoint(appendUrl(origin, "/Users/AuthenticateByName"), auth), body.toString())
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

internal const val CLIENT = BuildInfo.NAME
private val onlineClient: HttpClient = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(12))
    .followRedirects(HttpClient.Redirect.NEVER)
    .build()

internal fun json(
    endpoint: Endpoint, post: String? = null, notFoundIsEmpty: Boolean = false,
    timeout: Duration = onlineRequestTimeout,
): JsonObject {
    val response = send(endpoint, if (post == null) "GET" else "POST", post = post, accept = "application/json", timeout = timeout)
    response.body().use { body ->
        if (notFoundIsEmpty && response.statusCode() == 404) return JsonObject(emptyMap())
        if (response.statusCode() != 200) throw IOException(tr("Сервер ответил с ошибкой HTTP {0}", response.statusCode()))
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
