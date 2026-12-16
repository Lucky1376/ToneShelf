package pixelplayer.desktop.online

import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.StringReader
import java.net.URI
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.time.Duration
import javax.swing.text.html.HTMLEditorKit
import javax.swing.text.html.parser.ParserDelegator
import kotlinx.serialization.json.JsonObject

internal data class ArtworkCredit(val page: String, val author: String, val license: String)
internal data class ArtistImage(val bytes: ByteArray, val credit: ArtworkCredit? = null)

internal object WikimediaArtistArt {
    private val wikidata = URI.create("https://www.wikidata.org")
    private val commons = URI.create("https://commons.wikimedia.org")
    private val timeout = Duration.ofSeconds(8)

    fun lookup(name: String, mbid: String?, cacheDir: Path, proxy: OnlineServiceProxy? = null): ArtistImage? =
        lookup(name, mbid, cacheDir, { artist, id -> MusicBrainz.artistWikidataId(artist, id, proxy) },
            wikidata, commons, proxy) { readArtistImage(it, timeout, proxy) }

    internal fun lookup(
        name: String, mbid: String?, cacheDir: Path, wikidataId: (String, String?) -> String?,
        wikidata: URI, commons: URI, proxy: OnlineServiceProxy? = null, fetchImage: (URI) -> ByteArray?,
    ): ArtistImage? {
        val key = sha256(if (mbid == null) "name:${normalizedArtistName(name)}" else "mbid:$mbid")
        val target = cacheDir.resolve("$key.photo")
        try {
            readCache(target)?.let { return it }
        } catch (_: IOException) {
            // A damaged cache entry can be replaced by a fresh copy.
        }
        val id = wikidataId(name, mbid) ?: return null
        val claims = query(wikidata, proxy, mapOf("action" to "wbgetclaims", "entity" to id, "property" to "P18"))
            .objectAt("claims") ?: return null
        val file = claims.arrayAt("P18").filterIsInstance<JsonObject>()
            .filter { it.stringAt("rank") != "deprecated" }
            .sortedByDescending { it.stringAt("rank") == "preferred" }
            .firstNotNullOfOrNull { it.objectAt("mainsnak")?.objectAt("datavalue")?.stringAt("value") }
            ?.takeIf { it.length <= 255 && '|' !in it } ?: return null

        val info = query(commons, proxy, mapOf(
            "action" to "query", "titles" to "File:$file", "prop" to "imageinfo", "redirects" to "1",
            "iiprop" to "url|extmetadata", "iiurlwidth" to "960", "iiurlheight" to "960",
            "iiextmetadatafilter" to "Artist|Attribution|LicenseShortName",
        )).objectAt("query")?.arrayAt("pages")?.singleOrNull() as? JsonObject ?: return null
        val image = info.arrayAt("imageinfo").singleOrNull() as? JsonObject ?: return null
        val thumbnail = safeUri(image.stringAt("thumburl") ?: image.stringAt("url"), "upload.wikimedia.org")
            ?.takeIf { it.path.startsWith("/wikipedia/commons/") } ?: return null
        val page = safeUri(image.stringAt("descriptionurl"), "commons.wikimedia.org") ?: return null
        val metadata = image.objectAt("extmetadata")
        val author = plainText(metadata?.objectAt("Attribution")?.stringAt("value")
            ?: metadata?.objectAt("Artist")?.stringAt("value"))
        val license = plainText(metadata?.objectAt("LicenseShortName")?.stringAt("value"))
        val bytes = fetchImage(thumbnail)?.takeIf { it.size in 1..MAX_IMAGE_BYTES } ?: return null
        val credit = ArtworkCredit(page.toASCIIString(), author, license)
        try {
            writeCache(target, bytes, credit)
        } catch (_: IOException) {
            // The downloaded image is still usable if the cache cannot be written.
        }
        return ArtistImage(bytes, credit)
    }

    private fun query(base: URI, proxy: OnlineServiceProxy?, params: Map<String, String>): JsonObject =
        artistJson(appendUrl(base, "/w/api.php", params + mapOf("format" to "json", "formatversion" to "2")),
            proxy, timeout)

    private fun safeUri(value: String?, host: String): URI? =
        value?.let { runCatching { URI.create(it) }.getOrNull() }?.takeIf {
            it.scheme == "https" && it.host == host && it.userInfo == null && it.port in listOf(-1, 443)
        }

    private fun plainText(html: String?): String {
        if (html.isNullOrBlank()) return ""
        val text = StringBuilder()
        ParserDelegator().parse(StringReader(html.take(4_000)), object : HTMLEditorKit.ParserCallback() {
            override fun handleText(data: CharArray, pos: Int) { text.append(data).append(' ') }
        }, true)
        return text.toString().trim().take(240)
    }

    private fun readCache(path: Path): ArtistImage? {
        if (!Files.isRegularFile(path, NOFOLLOW_LINKS) || Files.size(path) > MAX_IMAGE_BYTES + 16_384L) return null
        return DataInputStream(Files.newInputStream(path).buffered()).use { input ->
            val page = safeUri(input.readUTF(), "commons.wikimedia.org") ?: return null
            val credit = ArtworkCredit(page.toASCIIString(), input.readUTF(), input.readUTF())
            val bytes = input.readNBytes(MAX_IMAGE_BYTES + 1)
            if (bytes.size in 1..MAX_IMAGE_BYTES) ArtistImage(bytes, credit) else null
        }
    }

    private fun writeCache(path: Path, bytes: ByteArray, credit: ArtworkCredit) {
        Files.createDirectories(path.parent)
        val partial = Files.createTempFile(path.parent, ".photo-", ".part")
        try {
            DataOutputStream(Files.newOutputStream(partial).buffered()).use { out ->
                out.writeUTF(credit.page)
                out.writeUTF(credit.author)
                out.writeUTF(credit.license)
                out.write(bytes)
            }
            replaceFile(partial, path)
        } finally {
            Files.deleteIfExists(partial)
        }
    }
}
