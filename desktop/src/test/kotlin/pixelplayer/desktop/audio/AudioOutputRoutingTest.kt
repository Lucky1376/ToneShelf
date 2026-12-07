package pixelplayer.desktop.audio

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import pixelplayer.desktop.PreferencesStore

class AudioOutputRoutingTest {
    @Test
    fun `old profiles follow the system and an explicit endpoint round trips`() {
        val store = PreferencesStore(Path.of("preferences.json"))
        val upcoming = store.decode("""{"volume":0.6}""")
        assertEquals(null, upcoming.outputDeviceId)
        val selected = upcoming.copy(outputDeviceId = "{0.0.0.00000000}.{device-guid}")
        assertEquals(selected, store.decode(store.encode(selected)))
    }

    @Test
    fun `change to a selected endpoint resumes from the presentation position`() {
        val provider = FakeOutputs()
        val decodes = LinkedBlockingQueue<Long>()
        AudioEngine(decoder(decodes), provider).use { engine ->
            engine.refreshOutputs()
            engine.play("one")
            assertEquals(0L, decodes.poll(4, TimeUnit.SECONDS))
            assertEquals("a", provider.opened.poll(4, TimeUnit.SECONDS))
            await { engine.state.value.positionMs >= 150 }
            val before = engine.state.value.positionMs
            engine.setOutputDevice("b")
            assertEquals("b", provider.opened.poll(4, TimeUnit.SECONDS))
            assertTrue(checkNotNull(decodes.poll(4, TimeUnit.SECONDS)) in before..before + 150)
            assertTrue(engine.state.value.playing)
            assertEquals("one", engine.state.value.source)
        }
    }

    @Test
    fun `an unplugged device falls back to default and reconnects without unpausing`() {
        val provider = FakeOutputs()
        val decodes = LinkedBlockingQueue<Long>()
        AudioEngine(decoder(decodes), provider).use { engine ->
            engine.refreshOutputs()
            engine.setOutputDevice("b")
            engine.play("one", 3_000)
            assertEquals("b", provider.opened.poll(4, TimeUnit.SECONDS))
            engine.pause()
            provider.inventory = AudioOutputInventory(listOf(FakeOutputs.A), "a")
            engine.refreshOutputs()
            assertEquals("a", provider.opened.poll(4, TimeUnit.SECONDS))
            assertEquals("b", engine.audioOutputs.value.preferredId)
            assertFalse(engine.state.value.playing)
            provider.inventory = FakeOutputs.BOTH
            engine.refreshOutputs()
            assertEquals("b", provider.opened.poll(4, TimeUnit.SECONDS))
            assertFalse(engine.state.value.playing)
            assertTrue(engine.state.value.positionMs >= 3_000)
        }
    }

    @Test
    fun `system default follows a Windows default change`() {
        val provider = FakeOutputs()
        AudioEngine(decoder(LinkedBlockingQueue()), provider).use { engine ->
            engine.refreshOutputs()
            engine.play("one")
            assertEquals("a", provider.opened.poll(4, TimeUnit.SECONDS))
            provider.inventory = FakeOutputs.BOTH.copy(defaultId = "b")
            engine.refreshOutputs()
            assertEquals("b", provider.opened.poll(4, TimeUnit.SECONDS))
            assertEquals(null, engine.audioOutputs.value.preferredId)
        }
    }

    private fun decoder(decodes: LinkedBlockingQueue<Long>) = DecoderFactory { _, start, _ ->
        decodes.add(start)
        object : PcmStream {
            override val durationMs = 7_000L
            override fun read(buffer: ByteArray, limit: Int) = limit
            override fun close() = Unit
        }
    }

    private fun await(condition: () -> Boolean) {
        val until = System.nanoTime() + TimeUnit.SECONDS.toNanos(4)
        while (!condition() && System.nanoTime() < until) Thread.sleep(5)
        assertTrue(condition())
    }

    private class FakeOutputs : AudioOutputProvider {
        @Volatile var inventory = BOTH
        val opened = LinkedBlockingQueue<String>()
        override fun inventory() = inventory
        override fun open(id: String?): PcmOutput {
            val target = id ?: inventory.defaultId ?: error("test has no device")
            opened.add(target)
            return object : PcmOutput {
                override val deviceId = target
                override var playedFrames = 0L
                override fun start() = Unit
                override fun pause() = Unit
                override fun write(buffer: ByteArray, count: Int) {
                    Thread.sleep(3)
                    playedFrames += count / PCM_FRAME_BYTES
                }
                override fun close() = Unit
            }
        }

        companion object {
            val A = AudioOutputDevice("a", "First device")
            val B = AudioOutputDevice("b", "Second device")
            val BOTH = AudioOutputInventory(listOf(A, B), "a")
        }
    }
}
