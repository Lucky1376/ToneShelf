package pixelplayer.desktop.platform

import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference
import com.sun.jna.win32.StdCallLibrary.StdCallCallback
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

internal enum class MediaAction { PLAY, PAUSE, NEXT, PREVIOUS }

/**
 * Windows WinRT ABI adapter. A single thread owns the COM apartment and all property changes.
 * The agile event delegate receives commands from Windows and dispatches back to the app.
 * Interface definitions: https://learn.microsoft.com/windows/win32/api/systemmediatransportcontrolsinterop/
 */
internal class Smtc private constructor(
    private val controls: Pointer,
    private val handler: ButtonHandler,
    private val token: Long,
) : AutoCloseable {
    private val display = controls.outPointer(8)
    private var playback: Playback? = null

    fun updatePlayback(playing: Boolean, hasTrack: Boolean, hasNext: Boolean) {
        val next = Playback(playing, hasTrack, hasNext)
        if (next == playback) return
        controls.checkCall(13, hasTrack.winBool()) // IsPlayEnabled
        controls.checkCall(17, hasTrack.winBool()) // IsPauseEnabled
        controls.checkCall(25, hasTrack.winBool()) // IsPreviousEnabled
        controls.checkCall(27, hasNext.winBool())  // IsNextEnabled
        controls.checkCall(7, if (!hasTrack) 0 else if (playing) 3 else 4) // PlaybackStatus
        controls.checkCall(11, hasTrack.winBool()) // IsEnabled
        playback = next
    }

    fun updateMetadata(title: String, artist: String, album: String, artwork: ByteArray? = null) {
        display.checkCall(16) // ClearAll
        display.checkCall(7, 1) // Type = Music
        display.outPointer(12).withRelease { music ->
            hstring(title) { music.checkCall(7, it) } // Title
            hstring(artist) { music.checkCall(11, it) } // Artist
            val music2 = music.queryOrNull("00368462-97d3-44b9-b00f-008afcefaf18")
            music2?.withRelease { props ->
                hstring(album) { props.checkCall(7, it) } // AlbumTitle
            }
        }
        if (artwork != null && artwork.isNotEmpty()) {
            runCatching { thumbnail(artwork) { display.checkCall(11, it) } }
        }
        display.checkCall(17) // Update
    }

    override fun close() {
        try {
            controls.call(11, 0.toByte())
            controls.call(33, token) // RemoveButtonPressed
        } finally {
            handler.release()
            display.release()
            controls.release()
            combase.fn("RoUninitialize").invokeVoid(emptyArray())
        }
    }

    companion object {
        fun open(hwnd: Pointer, onAction: (MediaAction) -> Unit): Smtc {
            combase.fn("RoInitialize").invokeInt(arrayOf(1)).checkHr() // RO_INIT_MULTITHREADED
            return try {
                val controls = factory(
                    "Windows.Media.SystemMediaTransportControls",
                    "ddb0472d-c911-4a1f-86d9-dc3d71a95f5a",
                ).withRelease { it.outPointer(6, hwnd, guid("99fa3ff4-1742-42a6-902e-087d41f965ec")) }
                val handler = ButtonHandler(onAction)
                val token = LongByReference()
                try {
                    controls.checkCall(32, handler.pointer, token) // ButtonPressed
                    try {
                        Smtc(controls, handler, token.value)
                    } catch (e: Exception) {
                        controls.call(33, token.value)
                        throw e
                    }
                } catch (e: Exception) {
                    handler.release()
                    controls.release()
                    throw e
                }
            } catch (e: Exception) {
                combase.fn("RoUninitialize").invokeVoid(emptyArray())
                throw e
            }
        }
    }

    private data class Playback(val playing: Boolean, val hasTrack: Boolean, val hasNext: Boolean)
}

private val combase by lazy { NativeLibrary.getInstance("combase") }
private val shlwapi by lazy { NativeLibrary.getInstance("shlwapi") }
private val shcore by lazy { NativeLibrary.getInstance("shcore") }

private fun NativeLibrary.fn(name: String): Function = getFunction(name, Function.ALT_CONVENTION)

private fun <T> hstring(text: String, use: (Pointer?) -> T): T {
    val result = PointerByReference()
    combase.fn("WindowsCreateString").invokeInt(arrayOf(WString(text), text.length, result)).checkHr()
    return try {
        use(result.value)
    } finally {
        combase.fn("WindowsDeleteString").invokeInt(arrayOf(result.value))
    }
}

private fun factory(className: String, iid: String): Pointer = hstring(className) { classId ->
    val result = PointerByReference()
    combase.fn("RoGetActivationFactory").invokeInt(arrayOf(classId, guid(iid), result)).checkHr()
    checkNotNull(result.value)
}

private fun thumbnail(artwork: ByteArray, publish: (Pointer) -> Unit) {
    val stream = shlwapi.fn("SHCreateMemStream").invokePointer(arrayOf(artwork, artwork.size))
    checkNotNull(stream).withRelease {
        val accessStream = PointerByReference()
        val randomStreamId = guid("905a0fe1-bc53-11df-8c49-001e4fc686da")
        shcore.fn("CreateRandomAccessStreamOverStream")
            .invokeInt(arrayOf(stream, 0, randomStreamId, accessStream)).checkHr()
        checkNotNull(accessStream.value).withRelease { access ->
            factory(
                "Windows.Storage.Streams.RandomAccessStreamReference",
                "857309dc-3fbf-4e7d-986f-ef3b1a07a964",
            ).withRelease { reference ->
                reference.outPointer(8, access).withRelease(publish)
            }
        }
    }
}

private fun Pointer.call(index: Int, vararg args: Any?): Int {
    val address = getPointer(0).getPointer(index.toLong() * Native.POINTER_SIZE)
    return Function.getFunction(address, Function.ALT_CONVENTION).invokeInt(arrayOf(this, *args))
}

private fun Pointer.checkCall(index: Int, vararg args: Any?) = call(index, *args).checkHr()
private fun Pointer.release() { call(2) }

private fun Pointer.outPointer(index: Int, vararg args: Any?): Pointer {
    val result = PointerByReference()
    checkCall(index, *args, result)
    return checkNotNull(result.value)
}

private fun Pointer.queryOrNull(iid: String): Pointer? {
    val result = PointerByReference()
    return if (call(0, guid(iid), result) >= 0) result.value else null
}

private inline fun <T> Pointer.withRelease(action: (Pointer) -> T): T = try {
    action(this)
} finally {
    release()
}

private fun Int.checkHr() {
    check(this >= 0) { "Windows media controls HRESULT 0x" + toUInt().toString(16) }
}

private fun Boolean.winBool(): Byte = if (this) 1 else 0

private fun guid(text: String): Memory {
    val uuid = UUID.fromString(text)
    val high = uuid.mostSignificantBits
    val low = uuid.leastSignificantBits
    return Memory(16).apply {
        setInt(0, (high ushr 32).toInt())
        setShort(4, (high ushr 16).toShort())
        setShort(6, high.toShort())
        for (i in 0..7) setByte(8L + i, (low ushr ((7 - i) * 8)).toByte())
    }
}

private class ButtonHandler(private val onAction: (MediaAction) -> Unit) {
    fun interface Query : StdCallCallback {
        fun invoke(self: Pointer, iid: Pointer, result: Pointer): Int
    }
    fun interface Ref : StdCallCallback {
        fun invoke(self: Pointer): Int
    }
    fun interface Invoke : StdCallCallback {
        fun invoke(self: Pointer, sender: Pointer, args: Pointer): Int
    }

    private val references = AtomicInteger(1)
    private val query = Query { self, iid, result ->
        if (interfaceIds.any { it.contentEquals(iid.getByteArray(0, 16)) }) {
            result.setPointer(0, self)
            references.incrementAndGet()
            0
        } else {
            result.setPointer(0, null)
            0x80004002.toInt() // E_NOINTERFACE
        }
    }
    private val addRef = Ref { references.incrementAndGet() }
    private val release = Ref { release() }
    private val invoke = Invoke { _, _, args ->
        try {
            val button = IntByReference()
            args.checkCall(6, button)
            when (button.value) {
                0 -> onAction(MediaAction.PLAY)
                1 -> onAction(MediaAction.PAUSE)
                6 -> onAction(MediaAction.NEXT)
                7 -> onAction(MediaAction.PREVIOUS)
            }
            0
        } catch (_: Exception) {
            0x80004005.toInt() // E_FAIL
        }
    }
    private val vtable = Memory(Native.POINTER_SIZE * 4L).apply {
        setPointer(0, CallbackReference.getFunctionPointer(query))
        setPointer(Native.POINTER_SIZE.toLong(), CallbackReference.getFunctionPointer(addRef))
        setPointer(Native.POINTER_SIZE * 2L, CallbackReference.getFunctionPointer(release))
        setPointer(Native.POINTER_SIZE * 3L, CallbackReference.getFunctionPointer(invoke))
    }
    val pointer: Pointer = Memory(Native.POINTER_SIZE.toLong()).apply { setPointer(0, vtable) }

    init {
        active[Pointer.nativeValue(pointer)] = this
    }

    fun release(): Int {
        val pending = references.decrementAndGet()
        if (pending == 0) active.remove(Pointer.nativeValue(pointer))
        return pending
    }

    companion object {
        // Keep JNA callback pointers reachable until the native reference count reaches zero.
        private val active = ConcurrentHashMap<Long, ButtonHandler>()
        private val interfaceIds = listOf(
            "00000000-0000-0000-c000-000000000046", // IUnknown
            "94ea2b94-e9cc-49e0-c0ff-ee64ca8f5b90", // IAgileObject
            "0557e996-7b23-5bae-aa81-ea0d671143a4", // TypedEventHandler<SMTC, ButtonPressedEventArgs>
        ).map { guid(it).getByteArray(0, 16) }
    }
}
