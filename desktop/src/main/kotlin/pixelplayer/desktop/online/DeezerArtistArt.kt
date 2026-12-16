package pixelplayer.desktop.online

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.util.Locale
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject

object DeezerArtistArt {
    internal fun lookup(artist: String, cacheDir: Path, proxy: OnlineServiceProxy? = null): Path? =
        lookup(artist, cacheDir, URI.create("https://api.deezer.com"), proxy) { readArtistImage(it, proxy = proxy) }

    internal fun lookup(
        artist: String, cacheDir: Path, api: URI, proxy: OnlineServiceProxy? = null, fetchImage: (URI) -> ByteArray?,
    ): Path? {
        val name = normalizedArtistName(artist)
        if (name.isBlank()) return null
        val target = cachePath(name, cacheDir)
        if (isCached(target)) return target

        val url = appendUrl(api, "/search/artist", mapOf("q" to artist.trim(), "limit" to "10"))
        val result = artistJson(url, proxy, notFoundIsEmpty = true)
        if (result.objectAt("error") != null) throw IOException(tr("Deezer не смог выполнить поиск исполнителя"))
        val art = result.arrayAt("data").asSequence().filterIsInstance<JsonObject>()
            .filter { normalizedArtistName(it.stringAt("name").orEmpty()) == name }
            .flatMap { item -> listOf("picture_xl", "picture_big", "picture_medium").mapNotNull(item::stringAt) }
            .mapNotNull(::deezerImageUri)
            .firstOrNull()
            ?: return null
        val bytes = fetchImage(art) ?: return null
        if (bytes.size > MAX_IMAGE_BYTES) return null
        val image = MemoryCacheImageInputStream(bytes.inputStream()).use { input ->
            val reader = ImageIO.getImageReaders(input).asSequence().firstOrNull() ?: return null
            try {
                reader.setInput(input, true, true)
                val width = reader.getWidth(0)
                val height = reader.getHeight(0)
                if (width !in 1..1600 || height !in 1..1600) return null
                reader.read(0)
            } finally {
                reader.dispose()
            }
        } ?: return null
        Files.createDirectories(cacheDir)
        val partial = Files.createTempFile(cacheDir, ".artwork-", ".part")
        try {
            if (!Files.newOutputStream(partial).use { ImageIO.write(image, "png", it) }) return null
            replaceFile(partial, target)
            return target
        } finally {
            Files.deleteIfExists(partial)
        }
    }

    internal fun cachedPhoto(artist: String, cacheDir: Path): Path? =
        cachePath(normalizedArtistName(artist), cacheDir).takeIf(::isCached)

    private fun cachePath(name: String, cacheDir: Path) = cacheDir.resolve("${sha256(name)}.png")

    private fun isCached(path: Path) = Files.isRegularFile(path, NOFOLLOW_LINKS) && Files.size(path) > 0

    private fun deezerImageUri(raw: String): URI? {
        val url = runCatching { URI.create(raw) }.getOrNull() ?: return null
        val host = url.host?.lowercase(Locale.ROOT) ?: return null
        return url.takeIf {
            it.scheme == "https" && (host == "dzcdn.net" || host.endsWith(".dzcdn.net")) &&
                it.userInfo == null && it.port in listOf(-1, 443) && it.path.startsWith("/images/artist/")
        }
    }

}

internal const val MAX_IMAGE_BYTES = 6 * 1024 * 1024

internal fun artistJson(
    uri: URI, proxy: OnlineServiceProxy?, timeout: java.time.Duration = java.time.Duration.ofSeconds(35),
    notFoundIsEmpty: Boolean = false,
): JsonObject {
    if (proxy == null) return json(Endpoint(uri), notFoundIsEmpty = notFoundIsEmpty, timeout = timeout)
    return withOnlineConnection(uri, proxy) { response ->
        response.readTimeout = timeout.toMillis().toInt()
        response.setRequestProperty("Accept", "application/json")
        val status = response.responseCode
        if (notFoundIsEmpty && status == 404) return@withOnlineConnection JsonObject(emptyMap())
        if (status != 200) throw IOException("Artist service returned HTTP $status")
        val maxBytes = 16 * 1024 * 1024
        val bytes = response.inputStream.use { it.readNBytes(maxBytes + 1) }
        if (bytes.size > maxBytes) throw IOException(tr("Слишком большой ответ сервера"))
        Json.parseToJsonElement(bytes.decodeToString()) as? JsonObject
            ?: throw IOException(tr("Не удалось прочитать ответ сервера"))
    }
}

internal fun readArtistImage(
    uri: URI, timeout: java.time.Duration = java.time.Duration.ofSeconds(35), proxy: OnlineServiceProxy? = null,
): ByteArray? = withOnlineConnection(uri, proxy) { response ->
    response.readTimeout = timeout.toMillis().toInt()
    response.setRequestProperty("Accept", "image/jpeg, image/png")
    if (response.responseCode != 200) return@withOnlineConnection null
    val contentType = response.contentType.orEmpty().substringBefore(';').trim()
    if (contentType !in setOf("image/jpeg", "image/png")) return@withOnlineConnection null
    response.inputStream.use { it.readNBytes(MAX_IMAGE_BYTES + 1) }
        .takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
}
