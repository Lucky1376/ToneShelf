package pixelplayer.desktop.platform

import com.sun.jna.NativeLibrary
import com.sun.jna.NativeLong
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference
import java.awt.Point

internal class X11Display : AutoCloseable {
    private val lib = NativeLibrary.getInstance("X11")
    val display: Pointer = checkNotNull(lib.getFunction("XOpenDisplay").invokePointer(arrayOf(null)))
    val root get() = lib.getFunction("XDefaultRootWindow").invokeLong(arrayOf(display))

    fun keycode(key: String): Int {
        val symbol = lib.getFunction("XStringToKeysym").invokeLong(arrayOf(key))
        return lib.getFunction("XKeysymToKeycode").invokeInt(arrayOf(display, symbol)) and 255
    }

    fun enableDetectableRepeat() {
        lib.getFunction("XkbSetDetectableAutoRepeat").invokeInt(arrayOf(display, 1, null))
    }

    // XWayland and the compositor can have different origins and monitor order. Join by connector name.
    fun outputs(): Map<Point, String> {
        val randr = NativeLibrary.getInstance("Xrandr")
        val count = IntByReference()
        val monitors = randr.getFunction("XRRGetMonitors").invokePointer(arrayOf(display, root, 1, count))
            ?: return emptyMap()
        try {
            return buildMap {
                val stride = XRRMonitorInfo(monitors).size().toLong()
                for (i in 0 until count.value) {
                    val info = XRRMonitorInfo(monitors.share(i * stride))
                    info.read()
                    val atom = lib.getFunction("XGetAtomName").invokePointer(arrayOf(display, info.name)) ?: continue
                    try {
                        val name = atom.getString(0)
                        if (name.matches(Regex("[a-zA-Z0-9._-]+"))) put(Point(info.x, info.y), name)
                    } finally { lib.getFunction("XFree").invokeInt(arrayOf(atom)) }
                }
            }
        } finally { randr.getFunction("XRRFreeMonitors").invokeVoid(arrayOf(monitors)) }
    }

    override fun close() {
        lib.getFunction("XCloseDisplay").invokeInt(arrayOf(display))
    }
}

@Structure.FieldOrder("name", "primary", "automatic", "noutput", "x", "y", "width", "height", "mwidth", "mheight", "outputs")
internal class XRRMonitorInfo(pointer: Pointer) : Structure(pointer) {
    @JvmField var name = NativeLong()
    @JvmField var primary = 0
    @JvmField var automatic = 0
    @JvmField var noutput = 0
    @JvmField var x = 0
    @JvmField var y = 0
    @JvmField var width = 0
    @JvmField var height = 0
    @JvmField var mwidth = 0
    @JvmField var mheight = 0
    @JvmField var outputs: Pointer? = null
}
