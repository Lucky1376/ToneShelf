package pixelplayer.desktop.platform

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import java.awt.EventQueue
import kotlin.concurrent.thread
import pixelplayer.desktop.SearchShortcut

// RegisterHotKey and its message queue must share a thread, even while the frame is hidden.
internal class WindowsSearchShortcut(
    shortcut: SearchShortcut, onTrigger: () -> Unit, onFailure: () -> Unit,
) : AutoCloseable {
    @Volatile private var closed = false
    @Volatile private var threadId = 0

    private val worker = thread(name = "ToneShelf quick search", isDaemon = true) {
        runCatching {
            require(shortcut.valid)
            val modifiers = 0x4000 or (if (shortcut.alt) 1 else 0) or
                (if (shortcut.ctrl) 2 else 0) or (if (shortcut.shift) 4 else 0)
            Memory(48).use { msg ->
                api("PeekMessageW").invokeInt(arrayOf(msg, null, 0, 0, 0))
                threadId = NativeLibrary.getInstance("kernel32").getFunction("GetCurrentThreadId").invokeInt(emptyArray())
                if (closed) return@thread
                check(api("RegisterHotKey").invokeInt(arrayOf(null, 1, modifiers, shortcut.code)) != 0)
                try {
                    val receive = api("GetMessageW")
                    while (!closed && receive.invokeInt(arrayOf(msg, null, WM_HOTKEY, WM_HOTKEY)) > 0) {
                        EventQueue.invokeLater { if (!closed) onTrigger() }
                    }
                    check(closed)
                } finally {
                    api("UnregisterHotKey").invokeInt(arrayOf(null, 1))
                }
            }
        }.onFailure { EventQueue.invokeLater { if (!closed) onFailure() } }
        threadId = 0
    }

    override fun close() {
        closed = true
        val owner = threadId
        if (owner != 0 && worker.isAlive) {
            // Wake the filtered GetMessage even when no further key is pressed.
            api("PostThreadMessageW").invokeInt(arrayOf<Any>(owner, WM_HOTKEY, 0L, 0L))
            worker.join(150)
        }
    }

    private companion object {
        const val WM_HOTKEY = 0x0312
        fun api(name: String): Function = NativeLibrary.getInstance("user32").getFunction(name, Function.ALT_CONVENTION)
    }
}
