package pixelplayer.desktop.platform

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import java.awt.Window

internal fun setLyricClickThrough(window: Window, enabled: Boolean): Boolean {
    if (!Platform.isWindows()) return false
    return runCatching {
        val user = NativeLibrary.getInstance("user32")
        val hwnd = Native.getWindowPointer(window)
        val getStyle = user.getFunction("GetWindowLongW", Function.ALT_CONVENTION)
        val style = getStyle.invokeInt(arrayOf(hwnd, -20))
        // The transparent Compose window is already layered. Only toggle WS_EX_TRANSPARENT.
        val next = if (enabled) style or 0x20 else style and 0x20.inv()
        user.getFunction("SetWindowLongW", Function.ALT_CONVENTION).invokeInt(arrayOf(hwnd, -20, next))
        getStyle.invokeInt(arrayOf(hwnd, -20)) == next
    }.getOrDefault(false)
}
