package pixelplayer.desktop.audio

import com.sun.jna.Native
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import com.sun.jna.win32.StdCallLibrary

/** Registers the Java Sound writer with the Windows Multimedia Class Scheduler Service. */
internal class WindowsAudioScheduling private constructor(private val avrt: Avrt, private val task: Pointer) : AutoCloseable {
    override fun close() {
        avrt.AvRevertMmThreadCharacteristics(task)
    }

    internal interface Avrt : StdCallLibrary {
        fun AvSetMmThreadCharacteristicsW(taskName: WString, taskIndex: IntByReference): Pointer?
        fun AvRevertMmThreadCharacteristics(handle: Pointer): Int
    }

    companion object {
        private val avrt by lazy { Native.load("avrt", Avrt::class.java) }

        /** The returned registration must be closed on the same thread. */
        fun register(): WindowsAudioScheduling? {
            if (!Platform.isWindows()) return null
            return try {
                val api = avrt
                api.AvSetMmThreadCharacteristicsW(WString("Audio"), IntByReference())?.let { WindowsAudioScheduling(api, it) }
            } catch (_: LinkageError) {
                null
            } catch (_: SecurityException) {
                null
            }
        }
    }
}
