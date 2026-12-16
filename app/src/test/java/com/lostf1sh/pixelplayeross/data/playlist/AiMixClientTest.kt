package com.lostf1sh.pixelplayeross.data.playlist

import com.lostf1sh.pixelplayeross.data.model.Song
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import java.io.IOException

class AiMixClientTest {
    private val catalog = (1..110).map { Song.emptySong().copy(id = "$it", title = "Track $it") }
    private val config = AiMixConfig(model = "test", baseUrl = "https://example.invalid/v1", instructions = "Test prompt")
    private lateinit var path: String
    private lateinit var body: JSONObject

    private fun client(answer: JSONObject) = AiMixClient(
        OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            path = request.url.encodedPath
            body = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
            Response.Builder().request(request).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(answer.toString().toResponseBody()).build()
        }.build()
    )

    @Test
    fun hundredDistinctTracksWithSamplingAndSavedPrompt() = runBlocking {
        val content = JSONObject().put("title", "  Тихий\nгород  ").put("ids", JSONArray(listOf(0, 999, 100) + (100 downTo 1).toList()))
        val answer = JSONObject().put("choices", JSONArray().put(
            JSONObject().put("message", JSONObject().put("content", content.toString()))
        ))
        val result = client(answer).generate(config.copy(sampling = true, temperature = .25f), "Подбери 100 треков", null, catalog)
        assertEquals("Тихий город", result.title)
        assertEquals("/v1/chat/completions", path)
        assertEquals(.25, body.getDouble("temperature"), .001)
        val instructions = body.getJSONArray("messages").getJSONObject(0).getString("content")
        assertTrue(instructions.contains("Choose the playlist length"))
        assertFalse(instructions.contains("100"))
        assertTrue(body.getJSONArray("messages").getJSONObject(1).getString("content").contains("Подбери 100 треков"))
        assertTrue(instructions.contains(config.instructions))
        assertEquals((100 downTo 1).map { it.toString() }, result.songs.map { it.id })
    }

    @Test
    fun autoAcceptsShortAnswersAndOnlyAnExplicitLimitTrimsThem() = runBlocking {
        val content = JSONObject().put("ids", JSONArray(listOf(5, 4, 3)))
        val answer = JSONObject().put("choices", JSONArray().put(
            JSONObject().put("message", JSONObject().put("content", content.toString()))
        ))
        val result = client(answer).generate(config, "100 треков", null, catalog)
        assertEquals(listOf("5", "4", "3"), result.songs.map { it.id })
        assertEquals(2, client(answer).generate(config, "", 2, catalog).songs.size)
    }

    @Test
    fun webRequiresEvidenceOfCompletedSearch() = runBlocking {
        val web = config.copy(webSearch = true, sampling = true)
        val message = JSONObject().put("content", JSONArray().put(
            JSONObject().put("type", "output_text").put("text", """{"title":"Test mix","ids":[2,1]}""")
        ))
        val output = JSONArray().put(message)
        val answer = JSONObject().put("output", output)
        val failure = runCatching { client(answer).generate(web, "test", 2, catalog) }.exceptionOrNull()
        assertTrue(failure is IOException)
        output.put(JSONObject().put("type", "web_search_call").put("status", "completed"))
        val result = client(answer).generate(web, "test", 2, catalog)
        assertEquals("Test mix", result.title)
        assertEquals("/v1/responses", path)
        assertEquals("required", body.getString("tool_choice"))
        assertEquals("web_search", body.getJSONArray("tools").getJSONObject(0).getString("type"))
        assertFalse(body.has("temperature"))
        assertEquals(listOf("2", "1"), result.songs.map { it.id })
    }

    @Test
    fun largeCatalogIsFullyEvaluatedAndContextErrorsSplitRequests() = runBlocking {
        val tracks = (1..725).map { Song.emptySong().copy(id = "$it", title = "Track $it") }
        val seen = linkedSetOf<String>()
        val client = AiMixClient(OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val payload = JSONObject(Buffer().also { request.body!!.writeTo(it) }.readUtf8())
            val messages = payload.getJSONArray("messages")
            val candidates = JSONObject(messages.getJSONObject(1).getString("content"))
                .getJSONArray("tracks")
            val response = Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
            if (candidates.length() > 350) {
                response.code(400).message("Bad Request")
                    .body("""{"error":{"code":"context_length_exceeded"}}""".toResponseBody()).build()
            } else {
                val last = candidates.getJSONObject(candidates.length() - 1).getInt("id")
                repeat(candidates.length()) { seen += candidates.getJSONObject(it).getString("title") }
                val content = JSONObject().put("title", "Test").put("ids", JSONArray(listOf(last)))
                val answer = JSONObject().put("choices", JSONArray().put(
                    JSONObject().put("message", JSONObject().put("content", content.toString()))
                ))
                response.code(200).message("OK").body(answer.toString().toResponseBody()).build()
            }
        }.build())

        val result = client.generate(config, "test", 1, tracks)
        assertEquals(tracks.map(Song::title).toSet(), seen)
        assertEquals(listOf("725"), result.songs.map(Song::id))
    }
}
