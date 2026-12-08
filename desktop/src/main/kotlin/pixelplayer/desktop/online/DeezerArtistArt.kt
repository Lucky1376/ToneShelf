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
import kotlinx.serialization.json.JsonObject

object DeezerArtistArt {
    fun lookup(artist: String, cacheDir: Path): Path? =
        lookup(artist, cacheDir, URI.create("https://api.deezer.com")) { readArtistImage(it) }

    internal fun lookup(artist: String, cacheDir: Path, api: URI, fetchImage: (URI) -> ByteArray?): Path? {
        val name = normalizedArtistName(artist)
        if (name.isBlank()) return null
        val target = cachePath(name, cacheDir)
        if (isCached(target)) return target

        val url = appendUrl(api, "/search/artist", mapOf("q" to artist.trim(), "limit" to "10"))
        val result = json(Endpoint(url), notFoundIsEmpty = true)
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

internal fun readArtistImage(uri: URI, timeout: java.time.Duration = java.time.Duration.ofSeconds(35)): ByteArray? {
    val response = send(Endpoint(uri), accept = "image/jpeg, image/png", timeout = timeout)
    return response.body().use { body ->
        if (response.statusCode() != 200) return null
        val contentType = response.headers().firstValue("Content-Type").orElse("").substringBefore(';').trim()
        if (contentType !in setOf("image/jpeg", "image/png")) return null
        body.readNBytes(MAX_IMAGE_BYTES + 1).takeIf { it.isNotEmpty() && it.size <= MAX_IMAGE_BYTES }
    }
}
