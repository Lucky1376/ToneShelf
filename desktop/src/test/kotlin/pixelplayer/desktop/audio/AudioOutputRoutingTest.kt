package pixelplayer.desktop.audio

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicLong
import java.nio.file.Path
import java.io.ByteArrayInputStream
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.swing.Swing
import org.junit.jupiter.api.io.TempDir
import pixelplayer.desktop.PlayerModel
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import pixelplayer.desktop.PreferencesStore
import pixelplayer.desktop.ui.DesktopLinkDeck

class AudioOutputRoutingTest {
    @Test
    fun roomKeepsMuteAndFollowsTheSelectedDevice(@TempDir profile: Path) = runBlocking(Dispatchers.Swing) {
        val provider = FakeOutputs()
        val file = roomFixture(profile, durationMs = 10_000)
        PlayerModel(profile, null, provider).use { model ->
            withTimeout(10_000) {
                model.startupReady.first { it }
                model.audioOutputs.first { it.devices.isNotEmpty() }
            }
            model.setAudioOutput("b")
            model.setVolume(0f)
            yield()
            val deck = model.links.platform.deck()
            try {
                deck.volume(model.links.outputVolume())
                deck.open(file.path, 0, true, 10_000)
                suspend fun output(seconds: Long = 4) = withContext(Dispatchers.IO) { provider.opened.poll(seconds, TimeUnit.SECONDS) }
                // The first open also unpacks and launches the bundled probe and decoder on a cold machine.
                assertEquals("b" to 0f, output(10) to model.links.outputVolume())
                model.setAudioOutput("a")
                assertEquals("a", output())
                model.setVolume(.24f)
                yield()
                assertEquals(.24f, model.links.outputVolume())
            } finally {
                deck.close()
            }
        }
    }

    @Test
    fun roomOutputAppliesDriftCorrectionThroughTheEngine(@TempDir profile: Path) = runBlocking {
        val durationMs = 4_000
        val framesAtNormalSpeed = durationMs * PCM_RATE / 1_000L
        val provider = FakeOutputs()
        val file = roomFixture(profile, durationMs)
        val deck = DesktopLinkDeck(this, provider, MutableStateFlow(AudioOutputSelection(exclusiveRequested = true)))
        try {
            deck.rate(1.015f)
            deck.open(file.path, 0, true, durationMs.toLong())
            withTimeout(12_000) {
                while (!deck.sample().ended && !deck.sample().failed) delay(10)
            }
            assertTrue(deck.sample().ended)
            assertEquals(durationMs.toLong(), deck.sample().position)
            assertTrue(provider.writtenFrames.get() in (framesAtNormalSpeed - 4_000)..(framesAtNormalSpeed - 1_000))
        } finally {
            deck.close()
        }
    }

    @Test
    fun `sound follows the actual endpoint without boosting a fallback or unmuting`() {
        val store = PreferencesStore(Path.of("preferences.json"))
        val provider = FakeOutputs()
        val boosted = AudioEffectsSettings(equalizerEnabled = true, bandLevelsDb = List(10) { 4 })
        val saved = AudioEngine(decoder(LinkedBlockingQueue()), provider).use { engine ->
            engine.refreshOutputs()
            engine.configureProfiles(true, initial = DeviceSound(.65f, boosted))
            engine.play("one")
            await { engine.audioOutputs.value.activeId == "a" }
            engine.setOutputDevice("b")
            await { engine.audioOutputs.value.activeId == "b" }
            assertEquals(DeviceSound(.65f), engine.sound.value)
            engine.setVolume(.21f)
            provider.inventory = AudioOutputInventory(listOf(FakeOutputs.A), "a")
            engine.refreshOutputs()
            await { engine.sound.value.effects.equalizerEnabled }
            assertEquals(.21f, engine.sound.value.volume)
            provider.inventory = FakeOutputs.BOTH
            engine.refreshOutputs()
            await { !engine.sound.value.effects.equalizerEnabled }
            assertEquals(.21f, engine.sound.value.volume)
            engine.setOutputDevice(null)
            await { engine.sound.value.volume == .65f }
            engine.profiles
        }
        val prefs = store.decode(store.encode(store.decode("{}").copy(deviceSounds = saved, separateSound = true)))
        AudioEngine(decoder(LinkedBlockingQueue()), provider).use { engine ->
            engine.configureProfiles(prefs.separateSound, prefs.deviceSounds)
            engine.refreshOutputs()
            assertEquals(DeviceSound(.65f, boosted), engine.sound.value)
            provider.inventory = FakeOutputs.BOTH.copy(defaultId = "b")
            engine.refreshOutputs()
            assertEquals(DeviceSound(.21f), engine.sound.value)
            engine.setVolume(0f)
            engine.setOutputDevice("a")
            assertEquals(0f, engine.sound.value.volume)
            engine.configureProfiles(false)
            engine.setVolume(.1f)
            engine.setOutputDevice("b")
            assertEquals(.1f, engine.sound.value.volume)
        }
    }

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

    @Test
    fun exclusiveOutputRestartsAtCurrentPositionAndReleasesOnPause() {
        val provider = FakeOutputs()
        AudioEngine(decoder(LinkedBlockingQueue()), provider).use { engine ->
            engine.refreshOutputs()
            engine.play("one", 2_500)
            await { engine.audioOutputs.value.exclusiveActive == false }
            val before = engine.state.value.positionMs
            engine.setExclusiveOutput(true)
            await { engine.audioOutputs.value.exclusiveActive == true }
            assertTrue(engine.state.value.positionMs >= before)
            engine.pause()
            await { engine.audioOutputs.value.exclusiveActive == null && provider.activeExclusive == 0 }
            val pausedAt = engine.state.value.positionMs
            assertFalse(engine.state.value.playing)
            engine.resume()
            await { engine.audioOutputs.value.exclusiveActive == true }
            assertTrue(engine.state.value.positionMs >= pausedAt)
            engine.stop()
            await { provider.activeExclusive == 0 }
        }
    }

    @Test
    fun sharedFallbackKeepsExclusivePreferenceAndCanRetry() {
        val provider = FakeOutputs().apply { supportsExclusive = false }
        AudioEngine(decoder(LinkedBlockingQueue()), provider).use { engine ->
            engine.setExclusiveOutput(true)
            engine.play("one", 3_000)
            await { engine.audioOutputs.value.exclusiveActive == false }
            assertEquals(true, engine.audioOutputs.value.exclusiveRequested)
            assertTrue(engine.state.value.playing)
            assertTrue(engine.state.value.positionMs >= 3_000)
            assertEquals(ExclusiveOutputFailure.Busy, engine.audioOutputs.value.exclusiveFailure)

            provider.supportsExclusive = true
            val before = engine.state.value.positionMs
            engine.setExclusiveOutput(true)
            await { engine.audioOutputs.value.exclusiveActive == true }
            assertEquals(null, engine.audioOutputs.value.exclusiveFailure)
            assertTrue(engine.state.value.positionMs >= before)
        }
    }

    @Test
    fun exclusiveStreamThatStopsConsumingFallsBackWithItsReason() {
        val provider = FakeOutputs().apply { stallExclusive = true }
        AudioEngine(decoder(LinkedBlockingQueue()), provider).use { engine ->
            engine.refreshOutputs()
            engine.setExclusiveOutput(true)
            engine.play("one", 3_000)
            await { engine.audioOutputs.value.exclusiveActive == false }
            assertEquals(ExclusiveOutputFailure.Stalled, engine.audioOutputs.value.exclusiveFailure)
            assertTrue(engine.audioOutputs.value.exclusiveRequested)
            await { engine.state.value.positionMs > 3_000 }

            provider.stallExclusive = false
            engine.setExclusiveOutput(true)
            await { engine.audioOutputs.value.exclusiveActive == true }
            assertEquals(null, engine.audioOutputs.value.exclusiveFailure)
        }
    }

    private fun roomFixture(profile: Path, durationMs: Int): java.io.File {
        val file = profile.resolve("room.wav").toFile()
        val frames = durationMs * 16
        AudioInputStream(ByteArrayInputStream(ByteArray(frames * 2)), AudioFormat(16_000f, 16, 1, true, false), frames.toLong()).use {
            AudioSystem.write(it, AudioFileFormat.Type.WAVE, file)
        }
        return file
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
        val writtenFrames = AtomicLong()
        override fun inventory() = inventory
        @Volatile var supportsExclusive = true
        @Volatile var stallExclusive = false
        @Volatile var activeExclusive = 0
        override fun open(id: String?): PcmOutput = open(id, false)

        override fun open(id: String?, exclusive: Boolean): PcmOutput {
            val direct = exclusive && supportsExclusive
            val failure = ExclusiveOutputFailure.Busy.takeIf { exclusive && !direct }
            if (direct) activeExclusive++
            val target = id ?: inventory.defaultId ?: error("test has no device")
            opened.add(target)
            return object : PcmOutput {
                override val deviceId = target
                override val exclusive = direct
                override val exclusiveFailure = failure
                override var playedFrames = 0L
                override fun start() = Unit
                override fun pause() = Unit
                override fun write(buffer: ByteArray, count: Int) {
                    if (direct && stallExclusive) throw AudioOutputException(
                        "Test output stalled", exclusiveFailureOverride = ExclusiveOutputFailure.Stalled,
                    )
                    Thread.sleep(3)
                    val frames = count / PCM_FRAME_BYTES
                    playedFrames += frames
                    writtenFrames.addAndGet(frames.toLong())
                }
                override fun close() { if (direct) activeExclusive-- }
            }
        }

        companion object {
            val A = AudioOutputDevice("a", "First device")
            val B = AudioOutputDevice("b", "Second device")
            val BOTH = AudioOutputInventory(listOf(A, B), "a")
        }
    }
}
