package pixelplayer.desktop.platform

import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pixelplayer.desktop.SearchShortcut

internal suspend fun listenForLinuxSearch(
    shortcut: SearchShortcut, onAssigned: (String) -> Unit, onTrigger: () -> Unit,
) = coroutineScope {
    require(shortcut.valid)
    val trigger: () -> Unit = { launch { onTrigger() } }
    withContext(Dispatchers.IO) {
        when {
            Hyprland.available -> Hyprland.listenForSearch(shortcut, trigger)
            linuxWayland -> listenForPortalSearch(shortcut, onAssigned, trigger)
            else -> listenForX11Search(shortcut, trigger)
        }
    }
}

internal val SearchShortcut.linuxKey: String get() {
    require(valid)
    return when (code) {
        32 -> "space"
        in 112..122 -> "F${code - 111}"
        else -> code.toChar().lowercaseChar().toString()
    }
}

internal val SearchShortcut.linuxChord get() = buildList {
    if (ctrl) add("CTRL")
    if (alt) add("ALT")
    if (shift) add("SHIFT")
    add(linuxKey)
}.joinToString("+")

internal val SearchShortcut.linuxModifiers get() =
    (if (ctrl) 4 else 0) or (if (alt) 8 else 0) or (if (shift) 1 else 0)

// Use checked XCB requests on a private display. XSetErrorHandler would also affect AWT.
private suspend fun listenForX11Search(shortcut: SearchShortcut, trigger: () -> Unit) {
    val bridge = NativeLibrary.getInstance("X11-xcb")
    val xcb = NativeLibrary.getInstance("xcb")
    X11Display().use { x11 ->
        val display = x11.display
        val root = x11.root.toInt()
        val code = x11.keycode(shortcut.linuxKey)
        check(code != 0)
        x11.enableDetectableRepeat()
        val connection = checkNotNull(bridge.getFunction("XGetXCBConnection").invokePointer(arrayOf(display)))
        bridge.getFunction("XSetEventQueueOwner").invokeVoid(arrayOf(display, 1))
        for (lock in intArrayOf(0, 2, 16, 18)) { // Caps Lock, Num Lock or both
            val cookie = xcb.getFunction("xcb_grab_key_checked").invokeInt(
                arrayOf(connection, 0, root, shortcut.linuxModifiers or lock, code, 1, 1))
            val error = xcb.getFunction("xcb_request_check").invokePointer(arrayOf(connection, cookie))
            if (error != null) {
                Native.free(Pointer.nativeValue(error))
                error("Shortcut unavailable")
            }
        }
        val poll = xcb.getFunction("xcb_poll_for_event")
        val failed = xcb.getFunction("xcb_connection_has_error")
        val args = arrayOf<Any>(connection)
        var pressed = false
        while (true) {
            val event = poll.invokePointer(args)
            if (event == null) {
                check(failed.invokeInt(args) == 0)
                delay(40)
                continue
            }
            try {
                if (event.getByte(1).toInt() and 255 != code) continue
                when (event.getByte(0).toInt()) {
                    2 -> if (!pressed) { pressed = true; trigger() }
                    3 -> pressed = false
                }
            } finally { Native.free(Pointer.nativeValue(event)) }
        }
    }
}
