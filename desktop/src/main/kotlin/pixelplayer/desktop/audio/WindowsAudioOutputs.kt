package pixelplayer.desktop.audio

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.PointerByReference
import java.util.UUID
import java.util.concurrent.TimeUnit

/**
 * MMDevice endpoint selection and WASAPI render streams.
 * Linux port: this backend is Windows-specific. The engine submits stereo PCM at 48 kHz, 16 bit.
 */
internal object WindowsAudioOutputs : AudioOutputProvider {
    private const val CLSCTX_INPROC_SERVER = 1
    private const val E_RENDER = 0
    private const val E_MULTIMEDIA = 1
    private const val DEVICE_ACTIVE = 1
    private const val STGM_READ = 0
    private const val VT_LPWSTR = 31
    private const val VT_UI4 = 19
    private const val SHARED_MODE = 0
    private const val EXCLUSIVE_MODE = 1
    private const val CONVERT_PCM = 0x80000000.toInt()
    private const val QUALITY_SAMPLE_RATE_CONVERSION = 0x08000000
    private const val BUFFER_100NS = 2_200_000L

    private val ole32 by lazy { NativeLibrary.getInstance("ole32") }
    private val enumeratorClass by lazy { guid("bcde0395-e52f-467c-8e3d-c4579291692e") }
    private val enumeratorInterface by lazy { guid("a95664d2-9614-4f35-a746-de8db63617e6") }
    private val audioClientInterface by lazy { guid("1cb9ad4c-dbfa-4c32-b178-c2f568a703b2") }
    private val pcmSubtype by lazy { guid("00000001-0000-0010-8000-00aa00389b71") }
    private val renderClientInterface by lazy { guid("f294acfc-3146-4483-a7bf-addca7c260e2") }
    private val friendlyNameKey by lazy { guid("a45c254e-df1c-4efd-8020-67d146a850e0", extra = 4).apply { setInt(16, 14) } }
    private val enumeratorNameKey by lazy { guid("a45c254e-df1c-4efd-8020-67d146a850e0", extra = 4).apply { setInt(16, 24) } }
    private val formFactorKey by lazy { guid("1da5d803-d492-4edd-8c23-e0c0ffee7f0e", extra = 4).apply { setInt(16, 0) } }

    override fun inventory(): AudioOutputInventory? = try {
        initializeCom().use {
            enumerator().use { endpoints ->
                val default = try {
                    endpoints.reference(4, E_RENDER, E_MULTIMEDIA).use(::endpointId)
                } catch (_: AudioOutputException) {
                    null
                }
                val devices = endpoints.reference(3, E_RENDER, DEVICE_ACTIVE).use { collection ->
                    val count = IntByReference()
                    collection.call(3, count)
                    (0 until count.value).mapNotNull { index ->
                        try {
                            collection.reference(4, index).use(::outputDevice)
                        } catch (_: AudioOutputException) {
                            null
                        }
                    }.sortedBy { it.name.lowercase() }
                }
                AudioOutputInventory(devices, default)
            }
        }
    } catch (_: AudioOutputException) {
        null
    } catch (_: LinkageError) {
        null
    }

    override fun open(id: String?): PcmOutput = open(id, false)

    override fun open(id: String?, exclusive: Boolean): PcmOutput {
        try {
            return openStream(id, exclusive)
        } catch (error: AudioOutputException) {
            if (!exclusive) throw error
            return when (error.exclusiveFailure) {
                ExclusiveOutputFailure.Busy -> {
                    Thread.sleep(150)
                    openStream(id, exclusive = true)
                }
                ExclusiveOutputFailure.UnsupportedFormat -> openStream(id, exclusive = true, extensible = true)
                else -> throw error
            }
        }
    }

    private fun openStream(id: String?, exclusive: Boolean, extensible: Boolean = false): PcmOutput {
        val apartment = initializeCom()
        var client: ComObject? = null
        var render: ComObject? = null
        try {
            val activeId = enumerator().use { endpoints ->
                val device = if (id == null) endpoints.reference(4, E_RENDER, E_MULTIMEDIA)
                    else endpoints.reference(5, WString(id))
                device.use { endpoint ->
                    client = endpoint.reference(3, audioClientInterface, CLSCTX_INPROC_SERVER, null)
                    endpointId(endpoint)
                }
            }
            val audioClient = checkNotNull(client)
            Memory(if (extensible) 40 else 18).use { format ->
                format.clear()
                format.setShort(0, if (extensible) 0xfffe.toShort() else 1)
                format.setShort(2, PCM_CHANNELS.toShort())
                format.setInt(4, PCM_RATE)
                format.setInt(8, PCM_RATE * PCM_FRAME_BYTES)
                format.setShort(12, PCM_FRAME_BYTES.toShort())
                format.setShort(14, 16)
                if (extensible) {
                    format.setShort(16, 22)
                    format.setShort(18, 16)
                    format.setInt(20, 3) // Front left and front right
                    format.write(24, pcmSubtype.getByteArray(0, 16), 0, 16)
                }
                val mode = if (exclusive) EXCLUSIVE_MODE else SHARED_MODE
                val flags = if (exclusive) 0 else CONVERT_PCM or QUALITY_SAMPLE_RATE_CONVERSION
                audioClient.call(3, mode, flags, BUFFER_100NS, 0L, format, null)
            }
            val capacity = IntByReference().also { audioClient.call(4, it) }.value
            render = audioClient.reference(14, renderClientInterface)
            return WasapiOutput(activeId, audioClient, render, capacity, apartment, exclusive)
        } catch (error: Throwable) {
            render?.close()
            client?.close()
            apartment.close()
            throw error
        }
    }

    private fun endpointId(endpoint: ComObject): String {
        val result = PointerByReference()
        endpoint.call(5, result)
        return try {
            result.value?.getWideString(0) ?: throw AudioOutputException("Missing Windows audio device ID")
        } finally {
            ole32.fn("CoTaskMemFree").invokeVoid(arrayOf(result.value))
        }
    }

    private fun outputDevice(endpoint: ComObject): AudioOutputDevice = endpoint.reference(4, STGM_READ).use { props ->
        val name = readProperty(props, friendlyNameKey, VT_LPWSTR) { it.getPointer(8)?.getWideString(0) }
            ?.takeIf(String::isNotBlank) ?: throw AudioOutputException("Windows audio device has no name")
        val form = readProperty(props, formFactorKey, VT_UI4) { it.getInt(8) }
        val enumerator = readProperty(props, enumeratorNameKey, VT_LPWSTR) { it.getPointer(8)?.getWideString(0) }
        AudioOutputDevice(endpointId(endpoint), name, audioOutputKind(name, form, enumerator))
    }

    private fun <T> readProperty(props: ComObject, key: Pointer, type: Int, read: (Memory) -> T): T? {
        // PROPVARIANT uses an eight-byte header and a pointer-aligned union on Windows x64.
        return Memory(24).use { value ->
            value.clear()
            try {
                props.call(5, key, value)
                if (value.getShort(0).toInt() == type) read(value) else null
            } catch (_: AudioOutputException) {
                null
            } finally {
                ole32.fn("PropVariantClear").invokeInt(arrayOf(value))
            }
        }
    }

    private fun initializeCom(): AutoCloseable {
        val result = ole32.fn("CoInitializeEx").invokeInt(arrayOf(null, 0))
        // An existing apartment is usable. COM must only be uninitialized for our own successful initialization.
        if (result == 0x80010106.toInt()) return AutoCloseable { }
        checkResult(result)
        return AutoCloseable { ole32.fn("CoUninitialize").invokeVoid(emptyArray()) }
    }

    private fun enumerator(): ComObject {
        val result = PointerByReference()
        checkResult(ole32.fn("CoCreateInstance").invokeInt(arrayOf(
            enumeratorClass, null, CLSCTX_INPROC_SERVER, enumeratorInterface, result,
        )))
        return ComObject(result.value)
    }

    private class WasapiOutput(
        override val deviceId: String,
        private val client: ComObject,
        private val render: ComObject,
        private val capacity: Int,
        private val apartment: AutoCloseable,
        override val exclusive: Boolean,
    ) : PcmOutput {
        private val scheduler = WindowsAudioScheduling.register()
        private val paddingFrames = IntByReference()
        private val renderMemory = PointerByReference()
        private var submitted = 0L
        private var lastPresented = 0L
        private var lastProgress = 0L
        private var wantsPlayback = false
        private var playing = false

        override val playedFrames: Long get() {
            val presented = submitted - padding()
            if (presented > lastPresented) {
                lastPresented = presented
                lastProgress = System.nanoTime()
            } else if (playing && lastPresented < submitted &&
                System.nanoTime() - lastProgress >= TimeUnit.SECONDS.toNanos(1)) {
                throw stalled()
            }
            return lastPresented
        }

        private fun padding(): Int {
            client.call(6, paddingFrames) // IAudioClient::GetCurrentPadding
            return paddingFrames.value
        }

        override fun start() {
            wantsPlayback = true
            if (submitted > 0) startClient()
        }

        private fun startClient() {
            if (wantsPlayback && !playing) {
                client.call(10)
                playing = true
                lastProgress = System.nanoTime()
            }
        }

        override fun pause() {
            wantsPlayback = false
            if (playing) {
                client.call(11)
                playing = false
            }
        }

        override fun write(buffer: ByteArray, count: Int) {
            var offset = 0
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(1)
            while (offset < count) {
                val frames = minOf((count - offset) / PCM_FRAME_BYTES, capacity - padding())
                if (frames <= 0) {
                    if (System.nanoTime() >= deadline) throw stalled()
                    Thread.sleep(5)
                    continue
                }
                render.call(3, frames, renderMemory) // IAudioRenderClient::GetBuffer
                val bytes = frames * PCM_FRAME_BYTES
                renderMemory.value.write(0, buffer, offset, bytes)
                render.call(4, frames, 0) // IAudioRenderClient::ReleaseBuffer
                offset += bytes
                if (submitted == lastPresented) lastProgress = System.nanoTime()
                submitted += frames
                startClient()
            }
        }

        private fun stalled() = AudioOutputException(
            "Windows audio device stopped consuming samples", exclusiveFailureOverride = ExclusiveOutputFailure.Stalled,
        )

        override fun close() {
            try {
                runCatching { pause() }
                render.close()
                client.close()
            } finally {
                scheduler?.close()
                apartment.close()
            }
        }
    }

    private class ComObject(private val pointer: Pointer) : AutoCloseable {
        private val functions = arrayOfNulls<Function>(15)

        private fun function(index: Int): Function = functions[index] ?: Function.getFunction(
            pointer.getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE), Function.ALT_CONVENTION,
        ).also { functions[index] = it }

        fun call(index: Int, vararg args: Any?) = checkResult(function(index).invokeInt(arrayOf(pointer, *args)))

        fun reference(index: Int, vararg args: Any?): ComObject {
            val result = PointerByReference()
            call(index, *args, result)
            return ComObject(result.value)
        }

        override fun close() {
            function(2).invokeInt(arrayOf(pointer))
        }
    }

    private fun checkResult(result: Int) {
        if (result < 0) throw AudioOutputException("Windows audio output error 0x${result.toUInt().toString(16)}", result)
    }

    private fun NativeLibrary.fn(name: String) = getFunction(name, Function.ALT_CONVENTION)

    private fun guid(value: String, extra: Long = 0): Memory = Memory(16 + extra).apply {
        val uuid = UUID.fromString(value)
        val high = uuid.mostSignificantBits
        val low = uuid.leastSignificantBits
        setInt(0, (high ushr 32).toInt())
        setShort(4, (high ushr 16).toShort())
        setShort(6, high.toShort())
        for (index in 0..7) setByte(8L + index, (low ushr ((7 - index) * 8)).toByte())
    }
}
