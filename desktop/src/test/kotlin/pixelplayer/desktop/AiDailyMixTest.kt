package pixelplayer.desktop

import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.JsonPrimitive
import pixelplayer.desktop.library.MusicLibrary
import pixelplayer.desktop.online.AiConnection
import pixelplayer.desktop.online.AiProvider
import pixelplayer.desktop.online.AiSettings
import pixelplayer.desktop.online.PlaylistPrompt
import java.net.InetSocketAddress
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AiDailyMixTest {
    @Test
    fun `daily AI mix requires a configured provider and expires on the next day`() = runBlocking {
        if (!System.getProperty("os.name").startsWith("Windows")) return@runBlocking
        val directory = Files.createTempDirectory("toneshelf-ai-daily")
        val profile = directory.resolve("profile")
        val music = Files.createDirectory(directory.resolve("music"))
        val calls = AtomicInteger()
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        try {
            val pcmSize = 8000 * 2
            val wav = ByteBuffer.allocate(44 + pcmSize).order(ByteOrder.LITTLE_ENDIAN)
                .put("RIFF".encodeToByteArray()).putInt(36 + pcmSize).put("WAVEfmt ".encodeToByteArray())
                .putInt(16).putShort(1).putShort(1).putInt(8000).putInt(16000).putShort(2).putShort(16)
                .put("data".encodeToByteArray()).putInt(pcmSize).array()
            Files.write(music.resolve("First.wav"), wav)
            Files.write(music.resolve("Second.wav"), wav)
            MusicLibrary(profile).use { it.scan(music) }
            server.createContext("/v1/chat/completions") { exchange ->
                exchange.use {
                    calls.incrementAndGet()
                    val body = it.requestBody.bufferedReader().readText()
                    if ("mix-private-system-prompt" in body || !body.contains("30") ||
                        it.requestHeaders.getFirst("Authorization") != "Bearer test-daily-token") {
                        it.sendResponseHeaders(400, -1)
                    } else {
                        val selection = JsonPrimitive("""{"name":"Today's mix","ids":[1]}""")
                        val reply = """{"choices":[{"message":{"content":$selection}}]}""".encodeToByteArray()
                        it.sendResponseHeaders(200, reply.size.toLong())
                        it.responseBody.write(reply)
                    }
                }
            }
            server.start()
            val provider = AiProvider.COMPATIBLE
            val settings = AiSettings(provider = provider, includeLyrics = false,
                connections = mapOf(provider to AiConnection("http://127.0.0.1:${server.address.port}/v1", "fixture")),
                prompt = PlaylistPrompt.CUSTOM, systemPrompt = "mix-private-system-prompt")
            withContext(Dispatchers.Swing) {
                PlayerModel(profile).use { model ->
                    withTimeout(12_000) { model.startupReady.first { it } }
                    assertEquals(emptyList(), model.availableAiProviders(settings))
                    model.saveAi(settings, "test-daily-token")
                    assertEquals(listOf(provider), model.availableAiProviders(settings))
                    assertFalse(model.state.value.dailyMixFromAi)
                    assertEquals(0, calls.get())
                    model.generateAiDailyMix(provider) {}
                    assertEquals(1, calls.get())
                    assertTrue(model.state.value.dailyMixFromAi)
                    assertEquals(listOf("Second"), model.state.value.dailyMix.map { it.title })
                }
                PlayerModel(profile).use { model ->
                    withTimeout(12_000) { model.startupReady.first { it } }
                    assertTrue(model.state.value.dailyMixFromAi)
                    assertEquals(listOf("Second"), model.state.value.dailyMix.map { it.title })
                }
                val store = PreferencesStore(profile.resolve("preferences.json"))
                store.write(store.read().copy(dailyMixDay = LocalDate.now().minusDays(1).toString()))
                PlayerModel(profile).use { model ->
                    withTimeout(12_000) { model.startupReady.first { it } }
                    assertFalse(model.state.value.dailyMixFromAi)
                    assertEquals(2, model.state.value.dailyMix.size)
                    assertEquals(1, calls.get())
                }
            }
        } finally {
            server.stop(0)
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }
}
