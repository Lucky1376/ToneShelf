package com.lostf1sh.pixelplayeross.data.repository

import android.content.Context
import android.os.SystemClock
import android.text.Html
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

enum class ArtistImageSource(val label: String) {
    DEEZER("Deezer"),
    WIKIMEDIA("Wikimedia Commons"),
}

@Singleton
class WikimediaArtistImage @Inject constructor(
    @ApplicationContext context: Context,
    baseClient: OkHttpClient,
) {
    private val cache = context.getSharedPreferences("toneshelf_wikimedia_art", Context.MODE_PRIVATE)
    private val client = baseClient.newBuilder().followRedirects(false).followSslRedirects(false)
        .addNetworkInterceptor { chain ->
            chain.proceed(chain.request().newBuilder()
                .header("User-Agent", "ToneShelf/1.0 (https://github.com/Lucky1376/ToneShelf)").build())
        }.build()
    private val musicBrainzLock = Mutex()
    private var lastMusicBrainzRequest = -1_000L

    suspend fun find(name: String): String? = withContext(Dispatchers.IO) {
        val key = name.trim().lowercase(Locale.ROOT)
        cache.getString(key, null)?.let { return@withContext it.takeIf(String::isNotBlank) }
        val image = lookup(name)
        cache.edit().putString(key, image.orEmpty()).apply()
        image
    }

    private suspend fun lookup(name: String): String? {
        val escaped = name.replace("\\", "\\\\").replace("\"", "\\\"")
        val artists = musicBrainz("artist", mapOf(
            "query" to "artist:\"$escaped\" OR alias:\"$escaped\"",
            "limit" to "25",
        )).optJSONArray("artists").objects()
        val key = name.trim().lowercase(Locale.ROOT)
        val mbid = artists.filter { artist ->
            val names = listOf(artist.optString("name")) +
                artist.optJSONArray("aliases").objects().map { it.optString("name") }
            names.any { it.trim().lowercase(Locale.ROOT) == key }
        }.map { it.optString("id") }.distinct().singleOrNull() ?: return null
        if (!Regex("^[a-fA-F0-9-]{36}$").matches(mbid)) return null

        val item = musicBrainz("artist/$mbid", mapOf("inc" to "url-rels"))
            .optJSONArray("relations").objects().filter { it.optString("type") == "wikidata" }
            .mapNotNull { rel ->
                val url = rel.optJSONObject("url")?.optString("resource").orEmpty().toHttpUrlOrNull()
                url?.takeIf { it.host in setOf("www.wikidata.org", "wikidata.org") }
                    ?.pathSegments?.lastOrNull()?.takeIf { Regex("Q[0-9]{1,14}").matches(it) }
            }.distinct().singleOrNull() ?: return null

        val claims = api("https://www.wikidata.org", "/w/api.php", mapOf(
            "action" to "wbgetclaims", "entity" to item, "property" to "P18",
            "format" to "json", "formatversion" to "2",
        ))
        val file = claims.optJSONObject("claims")?.optJSONArray("P18").objects()
            .filter { it.optString("rank") != "deprecated" }
            .sortedByDescending { it.optString("rank") == "preferred" }
            .firstNotNullOfOrNull {
                it.optJSONObject("mainsnak")?.optJSONObject("datavalue")?.optString("value")
                    ?.takeIf { title -> title.isNotBlank() && title.length <= 255 && '|' !in title }
            } ?: return null
        val info = api("https://commons.wikimedia.org", "/w/api.php", mapOf(
            "action" to "query", "titles" to "File:$file", "prop" to "imageinfo",
            "iiprop" to "url|extmetadata", "iiurlwidth" to "960", "format" to "json",
            "formatversion" to "2", "redirects" to "1",
            "iiextmetadatafilter" to "Artist|Attribution|LicenseShortName",
        )).optJSONObject("query")?.optJSONArray("pages").objects().singleOrNull()
            ?.optJSONArray("imageinfo").objects().firstOrNull() ?: return null
        val url = info.optString("thumburl").toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.port == 443 && it.host == "upload.wikimedia.org" &&
                it.username.isEmpty() && it.password.isEmpty() && it.encodedPath.startsWith("/wikipedia/commons/")
        } ?: return null
        val page = info.optString("descriptionurl").toHttpUrlOrNull()?.takeIf {
            it.isHttps && it.port == 443 && it.host == "commons.wikimedia.org" &&
                it.username.isEmpty() && it.password.isEmpty()
        } ?: return null
        val metadata = info.optJSONObject("extmetadata")
        val author = metadata?.optJSONObject("Attribution")?.optString("value").orEmpty()
            .ifBlank { metadata?.optJSONObject("Artist")?.optString("value").orEmpty() }
        val license = metadata?.optJSONObject("LicenseShortName")?.optString("value").orEmpty()
        return url.newBuilder()
            .fragment(listOf(page.toString(), plainText(author), plainText(license)).joinToString("\n"))
            .build().toString()
    }

    private suspend fun musicBrainz(path: String, parameters: Map<String, String>): JSONObject =
        musicBrainzLock.withLock {
            delay((lastMusicBrainzRequest + 1050 - SystemClock.elapsedRealtime()).coerceAtLeast(0))
            lastMusicBrainzRequest = SystemClock.elapsedRealtime()
            api("https://musicbrainz.org", "/ws/2/$path", parameters + ("fmt" to "json"))
        }

    private fun api(base: String, path: String, params: Map<String, String>): JSONObject {
        val url = base.toHttpUrl().newBuilder().encodedPath(path).apply {
            params.forEach { (key, value) -> addQueryParameter(key, value) }
        }.build()
        return client.newCall(Request.Builder().url(url).header("Accept", "application/json").build())
            .execute().use { response ->
                if (!response.isSuccessful) throw IOException("Artist artwork HTTP ${response.code}")
                val source = response.body.source()
                if (source.request(1_048_577L)) throw IOException("Artist artwork response too large")
                JSONObject(source.readUtf8())
            }
    }

    private fun plainText(value: String) = Html.fromHtml(value.take(4000), Html.FROM_HTML_MODE_COMPACT)
        .toString().trim().replace(Regex("\\s+"), " ").take(120)

    private fun JSONArray?.objects(): List<JSONObject> = if (this == null) emptyList()
        else (0 until length()).mapNotNull(::optJSONObject)
}
