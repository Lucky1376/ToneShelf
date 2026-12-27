package pixelplayer.desktop.audio

import pixelplayer.desktop.i18n.tr

import java.io.IOException
import java.nio.file.AccessDeniedException
import java.nio.file.FileSystemException
import java.nio.file.Path
import java.util.concurrent.Executors
import java.util.concurrent.Future
import java.util.concurrent.ThreadFactory
import java.util.concurrent.TimeUnit
import javax.sound.sampled.LineUnavailableException
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow

data class RepeatSection(val startMs: Long, val endMs: Long) {
    init { require(startMs >= 0 && endMs > startMs && endMs - startMs >= 500) }
}

data class AudioState(
    val source: String? = null,
    val positionMs: Long = 0,
    val durationMs: Long = 0,
    val playing: Boolean = false,
    val buffering: Boolean = false,
)

sealed interface AudioEvent {
    val source: String

    data class Ended(override val source: String) : AudioEvent
    data class SectionRepeated(override val source: String, val section: RepeatSection) : AudioEvent
    data class Transitioned(override val source: String, val nextSource: String) : AudioEvent
    data class Failed(override val source: String, val message: String) : AudioEvent
}

internal fun String.isNetworkAudio() = startsWith("https://", ignoreCase = true) || startsWith("http://", ignoreCase = true)

/** FFmpeg decoding and device writes stay off the UI thread. One output serves each automatic queue run. */
class AudioEngine internal constructor(
    private val decoder: DecoderFactory,
    private val outputProvider: AudioOutputProvider = SystemAudioOutputs,
) : AutoCloseable {
    constructor() : this(FfmpegDecoder(), SystemAudioOutputs)

    internal constructor(decoder: DecoderFactory, openOutput: () -> PcmOutput) : this(decoder, object : AudioOutputProvider {
        override fun inventory(): AudioOutputInventory? = null
        override fun open(id: String?): PcmOutput = openOutput()
    })

    private val monitor = Object()
    private val outputWorker = Executors.newSingleThreadExecutor(daemonThread("pixelplayer-output"))
    private val decoders = Executors.newFixedThreadPool(2, daemonThread("pixelplayer-decode"))
    private val mutableState = MutableStateFlow(AudioState())
    private val mutableOutputs = MutableStateFlow(AudioOutputSelection())
    private val eventChannel = Channel<AudioEvent>(Channel.UNLIMITED)
    private var active: Session? = null
    private var targetId: String? = null
    private var closed = false
    private val currentSound = MutableStateFlow(DeviceSound(1f))
    internal val sound = currentSound.asStateFlow()
    private var profilesEnabled = false
    private var soundDevice: String? = null
    @Volatile internal var profiles = emptyMap<String, DeviceSound>()
        private set
    @Volatile private var crossfadeMs = 0L
    @Volatile internal var meter: SoundMeter? = null
    @Volatile internal var peaks: TrackPeaks? = null

    val state: StateFlow<AudioState> = mutableState.asStateFlow()
    val audioOutputs: StateFlow<AudioOutputSelection> = mutableOutputs.asStateFlow()
    val events: Flow<AudioEvent> = eventChannel.receiveAsFlow()

    fun play(source: String, startMs: Long = 0, section: RepeatSection? = null) = synchronized(monitor) {
        launch(source, startMs.coerceAtLeast(0), playing = true, next = section?.let { Next(source, it) })
    }

    fun pause() = synchronized(monitor) {
        if (active != null) {
            mutableState.value = mutableState.value.copy(playing = false)
            monitor.notifyAll()
        }
    }

    fun resume() = synchronized(monitor) {
        if (active == null) {
            val saved = mutableState.value
            val position = saved.positionMs.takeIf { saved.durationMs == 0L || it < saved.durationMs } ?: 0L
            saved.source?.let { launch(it, position, playing = true, duration = saved.durationMs) }
        } else {
            mutableState.value = mutableState.value.copy(playing = true)
            monitor.notifyAll()
        }
    }

    fun seek(positionMs: Long) = synchronized(monitor) {
        val current = mutableState.value
        val source = current.source ?: return@synchronized
        val offset = positionMs.coerceIn(0, current.durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE)
        launch(source, offset, current.playing, active?.next, current.durationMs)
    }

    fun stop() = synchronized(monitor) {
        active?.close()
        active = null
        mutableState.value = AudioState()
        mutableOutputs.value = mutableOutputs.value.copy(activeId = null)
        monitor.notifyAll()
    }

    internal fun replaceAudioFile(file: Path, replace: () -> Unit) {
        try {
            replace()
        } catch (failure: FileSystemException) {
            synchronized(monitor) {
                val session = active ?: throw failure
                val audio = mutableState.value
                val source = audio.source ?: throw failure
                val next = session.next
                if (!file.matchesSource(source) && !file.matchesSource(next?.source) && !session.uses(file)) throw failure
                val decoders = session.terminate()
                active = null
                mutableOutputs.value = mutableOutputs.value.copy(activeId = null)
                monitor.notifyAll()
                try {
                    if (decoders.any { !it.waitFor(1, TimeUnit.SECONDS) }) throw failure
                    // Windows can briefly retain file handles after the decoder exits.
                    repeat(4) {
                        try {
                            replace()
                            return
                        } catch (_: AccessDeniedException) {
                            Thread.sleep(75)
                        }
                    }
                    replace()
                } finally {
                    if (audio.playing) launch(source, audio.positionMs, true, next, audio.durationMs)
                }
            }
        }
    }

    /** Endpoint enumeration runs on the caller's background thread. */
    fun refreshOutputs() {
        val inventory = outputProvider.inventory() ?: return
        synchronized(monitor) {
            if (!closed) setOutputs(mutableOutputs.value.copy(devices = inventory.devices, defaultId = inventory.defaultId))
        }
    }

    fun setOutputDevice(preferredId: String?) = synchronized(monitor) {
        if (!closed) setOutputs(mutableOutputs.value.copy(preferredId = preferredId))
    }

    private fun setOutputs(selection: AudioOutputSelection) {
        mutableOutputs.value = selection
        val nextTarget = selection.targetId
        if (targetId != nextTarget) {
            targetId = nextTarget
            if (active == null) bindSound(nextTarget)
            monitor.notifyAll()
        }
    }

    /** The caller owns queue order. Call after play and after each automatic transition. */
    fun setNext(source: String?, section: RepeatSection? = null) = synchronized(monitor) {
        val playing = active ?: return@synchronized
        if (playing.next?.source != source || playing.next?.section != section) {
            playing.next = source?.let { Next(it, section) }
            monitor.notifyAll()
        }
    }

    fun setCrossfade(durationMs: Long) { crossfadeMs = durationMs.coerceIn(0, 12_000) }
    fun setVolume(volume: Float) = synchronized(monitor) {
        if (volume.isFinite()) updateSound(sound.value.copy(volume = volume.coerceIn(0f, 1f)))
    }

    fun setEffects(settings: AudioEffectsSettings) = synchronized(monitor) {
        updateSound(sound.value.copy(effects = settings.normalized()))
    }

    internal fun configureProfiles(enabled: Boolean, saved: Map<String, DeviceSound>? = null,
                                   initial: DeviceSound? = null) = synchronized(monitor) {
        if (saved != null) profiles = saved.filterKeys { it.isNotBlank() }.mapValues { it.value.normalized() }
        if (initial != null) currentSound.value = initial.normalized()
        profilesEnabled = enabled
        soundDevice = null
        bindSound(mutableOutputs.value.activeId ?: targetId)
    }

    private fun updateSound(value: DeviceSound) {
        currentSound.value = value
        val id = soundDevice ?: return
        if (profilesEnabled && profiles[id] != value) profiles = profiles + (id to value)
    }

    // Called under monitor, before the first block reaches the actual endpoint, including fallback.
    private fun bindSound(id: String?) {
        if (id == soundDevice) return
        soundDevice = id
        if (!profilesEnabled || id == null) return
        val preset = profiles[id] ?: if (profiles.isEmpty()) sound.value else DeviceSound(sound.value.volume)
        if (profiles[id] == null) profiles = profiles + (id to preset)
        val fallback = mutableOutputs.value.preferredId?.let { it != id } == true
        currentSound.value = if (sound.value.volume == 0f || fallback)
            preset.copy(volume = minOf(preset.volume, sound.value.volume)) else preset
    }

    override fun close() = synchronized(monitor) {
        if (closed) return@synchronized
        closed = true
        stop()
        decoders.shutdownNow()
        outputWorker.shutdownNow()
        eventChannel.close()
        Unit
    }

    private fun launch(source: String, offset: Long, playing: Boolean, next: Next? = null, duration: Long = 0,
        recovering: Boolean = false, useDefault: Boolean = false,
    ) {
        if (closed) return
        active?.close()
        val session = Session(next, targetId, recovering, useDefault)
        active = session
        mutableState.value = AudioState(source, offset, duration, playing, buffering = source.isNetworkAudio())
        monitor.notifyAll()
        outputWorker.execute { if (!session.cancelled) stream(session, source, offset) }
    }

    private fun routeMatches(session: Session): Boolean = synchronized(monitor) { session.targetId == targetId }

    private fun restartOnOutputChange(session: Session, recovering: Boolean = false) = synchronized(monitor) {
        if (active !== session) return@synchronized
        val audio = mutableState.value
        val source = audio.source ?: return@synchronized
        launch(source, audio.positionMs, audio.playing, session.next, audio.durationMs,
            recovering = recovering, useDefault = recovering && session.targetId == targetId)
    }

    private fun openOutput(session: Session): PcmOutput {
        val id = session.targetId.takeUnless { session.useDefault }
        val output = try {
            outputProvider.open(id)
        } catch (error: AudioOutputException) {
            if (id == null) throw error
            outputProvider.open(null)
        }
        synchronized(monitor) {
            if (active === session) {
                mutableOutputs.value = mutableOutputs.value.copy(activeId = output.deviceId)
                bindSound(output.deviceId ?: mutableOutputs.value.defaultId)
            }
        }
        return output
    }

    private fun stream(session: Session, source: String, offset: Long) {
        var current: Track? = null
        var pending: Track? = null
        var pendingNext: Next? = null
        var eventSource = source
        try {
            var track = Track(session, source, offset).also { current = it }
            if (!track.awaitReady { !session.cancelled && routeMatches(session) }) return
            showPosition(session, track.durationMs, track.offsetMs)
            openOutput(session).use { output ->
                val pcm = ByteArray(PCM_CHUNK_BYTES)
                val incoming = ByteArray(PCM_CHUNK_BYTES)
                val processor = PcmProcessor().apply { prepare(sound.value.volume) }
                var fade: Fade? = null
                var writtenFrames = 0L
                var originFrame = 0L
                var outputStarted = false
                var lastPositionUpdate = 0L

                fun updatePosition() {
                    val played = (output.playedFrames - originFrame).coerceAtLeast(0)
                    showPosition(session, track.durationMs, track.offsetMs + played * 1000 / PCM_RATE)
                }

                val updateOutput: (Boolean) -> Unit = { playing ->
                    if (outputStarted != playing) {
                        if (playing) output.start() else output.pause()
                        outputStarted = playing
                    }
                }

                fun refreshPrefetch(remaining: Long, force: Boolean = false) {
                    if (fade == null) {
                        val next = session.next
                        if (pendingNext !== next) {
                            pending?.close()
                            pending = null
                            pendingNext = null
                        }
                        val preloadMs = maxOf(10_000, crossfadeMs + 3_000)
                        if (next != null && pendingNext !== next &&
                            (force || track.durationMs == 0L || remaining <= preloadMs * PCM_RATE / 1000)) {
                            pending = Track(session, next.source, next.section?.startMs ?: 0L)
                            pendingNext = next
                        }
                    }
                }

                try {
                    while (awaitPlaying(session, updateOutput)) {
                        val requested = session.next
                        val section = requested?.section
                        val endMs = section?.endMs ?: track.durationMs
                        val remaining = ((endMs - track.offsetMs) * PCM_RATE / 1000 - track.frames)
                            .coerceAtLeast(0)
                        refreshPrefetch(remaining)

                        var limit = PCM_CHUNK_FRAMES.toLong()
                        if (section != null) limit = minOf(limit, remaining)
                        else if (fade == null && crossfadeMs > 0 && track.durationMs > 0) {
                            val next = pending?.takeIf { it.ready }
                            if (next != null) {
                                val fadeMs = minOf(crossfadeMs, track.durationMs / 2,
                                    (next.durationMs / 2).takeIf { it > 0 } ?: crossfadeMs)
                                val frames = fadeMs * PCM_RATE / 1000
                                if (frames > 0 && remaining in 1..frames) fade = Fade(next, remaining)
                                else if (frames > 0 && remaining > frames) limit = minOf(limit, remaining - frames)
                            }
                        }

                        val count = if (limit == 0L) 0 else track.read(pcm, limit.toInt() * PCM_FRAME_BYTES)
                        if (count == PcmBuffer.WAITING) {
                            if (track.source.isNetworkAudio()) showBuffering(session, true)
                            track.waitForData(limit.toInt() * PCM_FRAME_BYTES)
                            continue
                        }
                        if (count == 0) {
                            if (limit == 0L && requested !== session.next) continue
                            refreshPrefetch(remaining, force = true)
                            val next = pendingNext
                            if (limit == 0L && requested !== next) continue
                            val prefetched = pending?.takeIf {
                                it.awaitReady { (fade != null || session.next === next) && awaitPlaying(session, updateOutput) }
                            }
                            if (next == null || prefetched == null ||
                                !transition(session, next, track.source, prefetched, fade != null)) {
                                if (limit == 0L && requested !== session.next) continue
                                while (output.playedFrames < writtenFrames && awaitPlaying(session, updateOutput)) {
                                    Thread.sleep(5)
                                }
                                if (!routeMatches(session)) return
                                complete(session, AudioEvent.Ended(track.source), track.offsetMs + track.frames * 1000 / PCM_RATE)
                                return
                            }
                            pending = null
                            pendingNext = null
                            fade = null
                            track.close()
                            track = prefetched
                            current = track
                            eventSource = track.source
                            originFrame = writtenFrames - track.frames
                            continue
                        }

                        fade?.let { overlap ->
                            val otherCount = try {
                                overlap.track.read(incoming, count)
                            } catch (_: IOException) {
                                0
                            }
                            if (otherCount > 0) {
                                mixPcm(pcm, incoming, otherCount, overlap.framesMixed, overlap.totalFrames)
                                overlap.framesMixed += otherCount / PCM_FRAME_BYTES
                            }
                            if (otherCount in 0 until count) {
                                pending?.close()
                                pending = null
                                fade = null
                            }
                        }

                        if (!awaitPlaying(session, updateOutput)) return
                        val startFrame = track.offsetMs * (PCM_RATE / 1000) + track.frames - count / PCM_FRAME_BYTES
                        meter?.takeIf { it.source == track.source }?.accept(pcm, count, startFrame / (PCM_RATE / 1000))
                        peaks?.takeIf { it.source == track.source }?.accept(pcm, count, startFrame)
                        val profile = sound.value
                        processor.apply(pcm, count, profile.volume, profile.effects)
                        output.write(pcm, count)
                        if (track.source.isNetworkAudio()) showBuffering(session, false)
                        writtenFrames += count / PCM_FRAME_BYTES
                        val positionUpdate = System.nanoTime()
                        if (positionUpdate - lastPositionUpdate >= 50_000_000) {
                            updatePosition()
                            lastPositionUpdate = positionUpdate
                        }
                    }
                } finally {
                    if (!routeMatches(session)) runCatching { updatePosition() }
                }
            }
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (error: Exception) {
            if (error is AudioOutputException && !session.recovering && !session.cancelled) {
                refreshOutputs()
                restartOnOutputChange(session, recovering = true)
                return
            }
            val message = when (error) {
                is LineUnavailableException -> "Audio output is unavailable"
                is IOException -> error.message ?: tr("Не удалось прочитать аудио.")
                else -> "Audio could not be played"
            }
            complete(session, AudioEvent.Failed(eventSource, message))
        } catch (_: LinkageError) {
            complete(session, AudioEvent.Failed(eventSource, "The bundled FFmpeg decoder could not be loaded"))
        } finally {
            if (!routeMatches(session)) restartOnOutputChange(session)
            pending?.close()
            current?.close()
            session.close()
        }
    }

    private fun awaitPlaying(session: Session, updateOutput: (Boolean) -> Unit): Boolean = synchronized(monitor) {
        while (active === session && session.targetId == targetId) {
            val playing = mutableState.value.playing
            updateOutput(playing)
            if (playing) return@synchronized true
            monitor.wait()
        }
        false
    }

    private fun showPosition(session: Session, durationMs: Long, positionMs: Long) = synchronized(monitor) {
        if (active === session) {
            mutableState.value = mutableState.value.copy(
                positionMs = positionMs.coerceAtMost(durationMs.takeIf { it > 0 } ?: Long.MAX_VALUE),
                durationMs = durationMs,
            )
        }
    }

    private fun showBuffering(session: Session, buffering: Boolean) = synchronized(monitor) {
        if (active === session && mutableState.value.buffering != buffering) {
            mutableState.value = mutableState.value.copy(buffering = buffering)
        }
    }

    private fun transition(session: Session, next: Next, from: String, track: Track, hasOverlap: Boolean): Boolean =
        synchronized(monitor) {
            if (active !== session || (!hasOverlap && session.next !== next)) return@synchronized false
            if (session.next === next && next.section == null) session.next = null
            // Buffered audio may still be playing the previous track for at most one device buffer.
            mutableState.value = mutableState.value.copy(source = track.source, positionMs = track.offsetMs,
                durationMs = track.durationMs, buffering = false)
            eventChannel.trySend(if (next.section == null) AudioEvent.Transitioned(from, track.source)
                else AudioEvent.SectionRepeated(from, next.section))
            true
        }

    private fun complete(session: Session, event: AudioEvent, endPosition: Long? = null) = synchronized(monitor) {
        if (active === session) {
            active = null
            mutableOutputs.value = mutableOutputs.value.copy(activeId = null)
            val last = mutableState.value
            val duration = last.durationMs.takeIf { it > 0 } ?: endPosition ?: 0
            mutableState.value = last.copy(
                playing = false,
                buffering = false,
                durationMs = duration,
                positionMs = endPosition?.coerceAtMost(duration) ?: last.positionMs,
            )
            eventChannel.trySend(event)
        }
    }

    private class Next(val source: String, val section: RepeatSection? = null)

    private class Session(@Volatile var next: Next?, val targetId: String?, val recovering: Boolean,
        val useDefault: Boolean,
    ) : AutoCloseable {
        @Volatile var cancelled = false
            private set
        private val decodes = mutableMapOf<DecodeResources, String>()

        @Synchronized
        fun resources(source: String): DecodeResources {
            if (cancelled) throw InterruptedException()
            return DecodeResources().also { decodes[it] = source }
        }

        @Synchronized
        fun uses(file: Path): Boolean = decodes.values.any { file.matchesSource(it) }

        @Synchronized
        fun release(resources: DecodeResources) {
            resources.close()
            decodes.remove(resources)
        }

        @Synchronized
        override fun close() {
            terminate()
        }

        @Synchronized
        fun terminate(): List<Process> {
            cancelled = true
            val processes = decodes.keys.flatMap(DecodeResources::terminate)
            decodes.clear()
            return processes
        }
    }

    private inner class Track(private val session: Session, val source: String, val offsetMs: Long) : AutoCloseable {
        private val resources = session.resources(source)
        private val pcm = PcmBuffer()
        @Volatile var durationMs = 0L
            private set
        var frames = 0L
            private set
        val ready: Boolean get() = pcm.ready
        private val task: Future<*> = decoders.submit { decode() }

        private fun decode() {
            try {
                decoder.open(source, offsetMs, resources).use { stream ->
                    durationMs = stream.durationMs
                    val block = ByteArray(PCM_CHUNK_BYTES * 4)
                    var decoded = false
                    while (true) {
                        val count = stream.read(block, block.size)
                        if (count == 0) break
                        decoded = true
                        pcm.write(block, count)
                    }
                    if (!decoded && (durationMs <= 0 || offsetMs < durationMs - 20)) {
                        throw IOException(tr("В файле нет звука для воспроизведения."))
                    }
                    pcm.finish()
                }
            } catch (error: Throwable) {
                pcm.finish(error)
            } finally {
                session.release(resources)
            }
        }

        fun awaitReady(keepWaiting: () -> Boolean): Boolean {
            while (!ready && keepWaiting()) pcm.waitForData(PcmBuffer.STARTUP_BYTES)
            return ready && keepWaiting()
        }

        fun waitForData(required: Int) = pcm.waitForData(required)

        fun read(buffer: ByteArray, limit: Int): Int {
            val count = pcm.read(buffer, limit)
            if (count > 0) frames += count / PCM_FRAME_BYTES
            return count
        }

        override fun close() {
            pcm.finish()
            session.release(resources)
            task.cancel(true)
        }
    }

    private data class Fade(val track: Track, val totalFrames: Long, var framesMixed: Long = 0)

    private companion object {
        fun daemonThread(name: String) = ThreadFactory { work -> Thread(work, name).apply { isDaemon = true } }
    }
}

private fun Path.matchesSource(source: String?): Boolean =
    source != null && runCatching { this == Path.of(source).toAbsolutePath().normalize() }.getOrDefault(false)
