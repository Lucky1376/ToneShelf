package pixelplayer.desktop.audio

import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class AudioEngineTest {
    @Test
    fun `section loops on the exact PCM boundary and clearing it resumes the same track`() = runBlocking {
        val openings = LinkedBlockingQueue<Long>()
        val reached = java.util.concurrent.CountDownLatch(1)
        val resume = java.util.concurrent.CountDownLatch(1)
        val segment = RepeatSection(435L, 1146L)
        val length = (segment.endMs - segment.startMs) * PCM_RATE / 1000
        val tracks = DecoderFactory { _, offset, _ ->
            openings.add(offset)
            object : PcmStream {
                override val durationMs = 2_000L
                private var frames = (durationMs - offset) * PCM_RATE / 1000
                override fun read(buffer: ByteArray, limit: Int): Int {
                    val count = minOf(frames, (limit / PCM_FRAME_BYTES).toLong())
                    frames -= count
                    return count.toInt() * PCM_FRAME_BYTES
                }
                override fun close() = Unit
            }
        }
        val output = object : PcmOutput {
            override var playedFrames = 0L
            override fun start() = Unit
            override fun pause() = Unit
            override fun write(buffer: ByteArray, count: Int) {
                playedFrames += count / PCM_FRAME_BYTES
                if (playedFrames >= length * 3 && reached.count > 0) {
                    reached.countDown()
                    check(resume.await(5, TimeUnit.SECONDS))
                }
            }
            override fun close() = Unit
        }
        AudioEngine(tracks) { output }.use { engine ->
            engine.setCrossfade(500)
            engine.play("one", segment.startMs, segment)
            try {
                assertTrue(reached.await(5, TimeUnit.SECONDS))
                assertEquals(length * 3, output.playedFrames)
                assertEquals(segment.startMs, openings.poll())
                repeat(2) {
                    assertEquals(segment.startMs, openings.poll())
                    assertEquals(AudioEvent.SectionRepeated("one", segment), withTimeout(2000) { engine.events.first() })
                }
                engine.setNext(null)
            } finally { resume.countDown() }
            assertTrue(withTimeout(5000) { engine.events.first() } is AudioEvent.Ended)
            assertEquals(length * 2 + (2000 - segment.startMs) * PCM_RATE / 1000, output.playedFrames)
        }
    }

    @Test
    fun `network audio stays buffering until the output receives samples`() = runBlocking {
        val release = java.util.concurrent.CountDownLatch(1)
        val tracks = DecoderFactory { _, _, _ ->
            check(release.await(5, TimeUnit.SECONDS))
            object : PcmStream {
                override val durationMs = 10_000L
                override fun read(buffer: ByteArray, limit: Int): Int = limit
                override fun close() = Unit
            }
        }
        AudioEngine(tracks) { MemoryOutput() }.use { engine ->
            try {
                engine.play("https://example.test/stream.m4a")
                assertTrue(engine.state.value.buffering)
            } finally {
                release.countDown()
            }
            val audible = withTimeout(5_000) { engine.state.first { !it.buffering } }
            assertTrue(audible.playing)
        }
    }

    @Test
    fun `output keeps receiving samples while the decoder is stalled`() {
        val stalled = java.util.concurrent.CountDownLatch(1)
        val releaseDecoder = java.util.concurrent.CountDownLatch(1)
        val written = java.util.concurrent.atomic.AtomicLong()
        val output = object : PcmOutput {
            override val playedFrames: Long get() = written.get()
            override fun start() = Unit
            override fun pause() = Unit
            override fun write(buffer: ByteArray, count: Int) {
                Thread.sleep(2)
                written.addAndGet((count / PCM_FRAME_BYTES).toLong())
            }
            override fun close() = Unit
        }
        val tracks = DecoderFactory { _, _, _ ->
            object : PcmStream {
                override val durationMs = 3_000L
                private var decoded = 0
                private var waited = false

                override fun read(buffer: ByteArray, limit: Int): Int {
                    if (!waited && decoded >= PCM_RATE) {
                        waited = true
                        stalled.countDown()
                        check(releaseDecoder.await(5, TimeUnit.SECONDS))
                    }
                    val frames = minOf(limit / PCM_FRAME_BYTES, PCM_RATE * 3 - decoded)
                    decoded += frames
                    return frames * PCM_FRAME_BYTES
                }

                override fun close() = Unit
            }
        }
        AudioEngine(tracks) { output }.use { engine ->
            try {
                engine.play("track")
                assertTrue(stalled.await(5, TimeUnit.SECONDS), "decoder never reached the stall")
                val target = written.get() + PCM_RATE * 160 / 1000
                val deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(600)
                while (written.get() < target && System.nanoTime() < deadline) Thread.sleep(5)
                assertTrue(written.get() >= target, "output exhausted its PCM while the decoder was stalled")
            } finally {
                releaseDecoder.countDown()
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (engine.state.value.playing && System.nanoTime() < deadline) Thread.sleep(5)
            assertEquals(PCM_RATE * 3L, written.get())
        }
    }

    @Test
    fun `crossfade overlaps buffered samples even when the next decoder stalls`() {
        val stalled = java.util.concurrent.CountDownLatch(1)
        val releaseDecoder = java.util.concurrent.CountDownLatch(1)
        val written = java.util.concurrent.atomic.AtomicLong()
        val sawMixedPcm = java.util.concurrent.atomic.AtomicBoolean()
        val output = object : PcmOutput {
            override val playedFrames: Long get() = written.get()
            override fun start() = Unit
            override fun pause() = Unit
            override fun write(buffer: ByteArray, count: Int) {
                if (readSample(buffer, 0) in -9_999..9_999) sawMixedPcm.set(true)
                Thread.sleep(2)
                written.addAndGet((count / PCM_FRAME_BYTES).toLong())
            }
            override fun close() = Unit
        }
        val tracks = DecoderFactory { source, _, _ ->
            object : PcmStream {
                override val durationMs = if (source == "one") 1_200L else 1_500L
                private var decoded = 0
                private var waited = false

                override fun read(buffer: ByteArray, limit: Int): Int {
                    if (source == "two" && !waited && decoded >= PCM_RATE / 5) {
                        waited = true
                        stalled.countDown()
                        check(releaseDecoder.await(5, TimeUnit.SECONDS))
                    }
                    val total = (durationMs * PCM_RATE / 1000).toInt()
                    val frames = minOf(limit / PCM_FRAME_BYTES, total - decoded)
                    val count = frames * PCM_FRAME_BYTES
                    for (i in 0 until count step 2) putSample(buffer, i, if (source == "one") 10_000 else -10_000)
                    decoded += frames
                    return count
                }

                override fun close() = Unit
            }
        }
        AudioEngine(tracks) { output }.use { engine ->
            try {
                engine.setCrossfade(160)
                engine.play("one")
                engine.setNext("two")
                assertTrue(stalled.await(5, TimeUnit.SECONDS))
                val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3)
                while (engine.state.value.source != "two" && System.nanoTime() < deadline) Thread.sleep(5)
                assertEquals("two", engine.state.value.source, "the buffered overlap should finish before the decoder resumes")
                assertTrue(sawMixedPcm.get(), "the transition should mix both tracks")
            } finally {
                releaseDecoder.countDown()
            }
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5)
            while (engine.state.value.playing && System.nanoTime() < deadline) Thread.sleep(5)
            assertEquals(2_540L * PCM_RATE / 1000, written.get())
        }
    }

    @Test
    fun `a preloaded track follows without reopening the audio output`() = runBlocking {
        val openings = LinkedBlockingQueue<Pair<String, Long>>()
        val beforeEnd = java.util.concurrent.CountDownLatch(1)
        val output = MemoryOutput()
        val tracks = DecoderFactory { source, start, _ ->
            openings.add(source to start)
            object : PcmStream {
                override val durationMs = 16L
                private var sent = false

                override fun read(buffer: ByteArray, limit: Int): Int {
                    if (sent) return 0
                    if (source == "one") check(beforeEnd.await(5, TimeUnit.SECONDS))
                    sent = true
                    buffer.fill(if (source == "one") 1 else 2, 0, limit)
                    return limit
                }

                override fun close() = Unit
            }
        }
        AudioEngine(tracks) { output }.use { engine ->
            val events = mutableListOf<AudioEvent>()
            val collector = launch(start = CoroutineStart.UNDISPATCHED) {
                engine.events.collect { event -> events.add(event) }
            }
            engine.play("one")
            assertEquals("one" to 0L, openings.poll(5, TimeUnit.SECONDS))
            engine.setNext("two")
            beforeEnd.countDown()
            withTimeout(5_000) {
                while (events.none { it is AudioEvent.Ended }) kotlinx.coroutines.delay(10)
            }
            assertEquals(listOf(AudioEvent.Transitioned("one", "two"), AudioEvent.Ended("two")), events)
            assertEquals(1, output.started)
            assertTrue(output.writes.indexOf(1) < output.writes.indexOf(2))
            assertEquals("two", engine.state.value.source)
            assertFalse(engine.state.value.playing)
            collector.cancel()
        }
    }

    @Test
    fun `a seek while paused changes the decoder offset without resuming output`() {
        val openings = LinkedBlockingQueue<Pair<String, Long>>()
        val output = MemoryOutput()
        val tracks = DecoderFactory { source, start, _ ->
            openings.add(source to start)
            object : PcmStream {
                override val durationMs = 10_000L
                override fun read(buffer: ByteArray, limit: Int): Int {
                    Thread.sleep(5)
                    return limit
                }
                override fun close() = Unit
            }
        }
        AudioEngine(tracks) { output }.use { engine ->
            engine.play("track")
            assertEquals("track" to 0L, openings.poll(5, TimeUnit.SECONDS))
            engine.pause()
            engine.seek(3_250)
            assertEquals("track" to 3_250L, openings.poll(5, TimeUnit.SECONDS))
            assertEquals(3_250L, engine.state.value.positionMs)
            assertFalse(engine.state.value.playing)
        }
    }

    private class MemoryOutput : PcmOutput {
        override var playedFrames = 0L
        var started = 0
        val writes = mutableListOf<Int>()

        override fun start() { started++ }
        override fun pause() = Unit
        override fun write(buffer: ByteArray, count: Int) {
            writes.add(buffer[0].toInt())
            playedFrames += count / PCM_FRAME_BYTES
        }
        override fun close() = Unit
    }
}
