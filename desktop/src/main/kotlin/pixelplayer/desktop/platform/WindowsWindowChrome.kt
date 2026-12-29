package pixelplayer.desktop.platform

import com.sun.jna.CallbackReference
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.Pointer
import com.sun.jna.win32.StdCallLibrary.StdCallCallback
import java.awt.AWTEvent
import java.awt.Canvas
import java.awt.Component
import java.awt.Container
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.Window
import java.awt.event.AWTEventListener
import java.awt.event.HierarchyEvent
import java.awt.event.HierarchyListener
import java.awt.event.MouseEvent
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities
import kotlin.math.roundToInt

internal class WindowsWindowChrome(
    private val window: Window,
    private val onInstalled: (Boolean) -> Unit,
    private val onCaptionHover: (Boolean) -> Unit,
    private val onNavigate: (Int) -> Unit,
) : AutoCloseable {
    @Volatile var fullscreen = false
    @Volatile private var closed = false
    private var hook: WindowProcedure? = null
    private var palette: CaptionPalette? = null
    private val canvasHooks = mutableMapOf<Canvas, CanvasHitTest>()
    private var lastDirection = 0
    private var lastFromMouse = false
    private var lastNavigation = 0L

    private val peerListener = HierarchyListener { event ->
        if (event.changeFlags and HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() != 0L && window.isDisplayable) attach()
    }

    private val eventListener = AWTEventListener { event ->
        if (event is HierarchyEvent && event.changeFlags and HierarchyEvent.DISPLAYABILITY_CHANGED.toLong() != 0L) {
            val canvas = event.component as? Canvas
            if (canvas != null) {
                if (!canvas.isDisplayable) canvasHooks.remove(canvas)?.close()
                else attachCanvas(canvas)
            }
        }
        if (event is MouseEvent && event.id == MouseEvent.MOUSE_RELEASED &&
            (event.button == 4 || event.button == 5) && (event.source as? Component)?.let {
                (if (it is Window) it else SwingUtilities.getWindowAncestor(it)) === window
            } == true && window.isActive
        ) {
            event.consume()
            navigate(if (event.button == 4) -1 else 1, fromMouse = true)
        }
    }

    init {
        if (Platform.isWindows()) {
            window.addHierarchyListener(peerListener)
            Toolkit.getDefaultToolkit().addAWTEventListener(
                eventListener, AWTEvent.MOUSE_EVENT_MASK or AWTEvent.HIERARCHY_EVENT_MASK,
            )
            if (window.isDisplayable) attach()
        }
    }

    private fun attach() {
        if (hook?.alive == true || closed) return
        val called = runCatching {
            val hwnd = Native.getComponentPointer(window)
            applyFrameStyle(hwnd, palette)
            WindowProcedure(hwnd, { fullscreen },
                { hovered -> EventQueue.invokeLater { if (!closed) onCaptionHover(hovered) } },
                { direction -> EventQueue.invokeLater { if (!closed && window.isActive) navigate(direction, fromMouse = false) } },
            ).also { hook = it }
        }
        if (called.isSuccess) attachCanvases(window)
        onInstalled(called.isSuccess)
    }

    fun setPalette(dark: Boolean, background: Int, border: Int, text: Int) {
        val updated = CaptionPalette(dark, background, border, text)
        if (palette == updated) return
        palette = updated
        if (Platform.isWindows() && window.isDisplayable) runCatching {
            applyFrameStyle(Native.getComponentPointer(window), updated)
        }
    }

    private fun attachCanvases(container: Container) {
        container.components.forEach { child ->
            when (child) {
                is Canvas -> attachCanvas(child)
                is Container -> attachCanvases(child)
            }
        }
    }

    private fun attachCanvas(canvas: Canvas) {
        val frame = hook ?: return
        if (closed || !canvas.isDisplayable || SwingUtilities.getWindowAncestor(canvas) !== window ||
            canvasHooks[canvas]?.alive == true
        ) return
        runCatching { CanvasHitTest(Native.getComponentPointer(canvas), frame::hitTest) }
            .onSuccess { canvasHooks[canvas] = it }
    }

    private fun navigate(direction: Int, fromMouse: Boolean) {
        val now = System.nanoTime()
        if (lastDirection == direction && lastFromMouse != fromMouse &&
            now - lastNavigation < TimeUnit.MILLISECONDS.toNanos(120)
        ) return
        lastDirection = direction
        lastFromMouse = fromMouse
        lastNavigation = now
        onNavigate(direction)
    }

    override fun close() {
        closed = true
        if (Platform.isWindows()) {
            window.removeHierarchyListener(peerListener)
            Toolkit.getDefaultToolkit().removeAWTEventListener(eventListener)
            canvasHooks.values.forEach(CanvasHitTest::close)
            canvasHooks.clear()
            hook?.close()
            hook = null
        }
    }
}

private val user32 by lazy { NativeLibrary.getInstance("user32") }
private val dwmapi by lazy { NativeLibrary.getInstance("dwmapi") }
private fun NativeLibrary.function(name: String): Function = getFunction(name, Function.ALT_CONVENTION)

internal fun allowWindowActivation(processId: Int) {
    if (Platform.isWindows()) runCatching { user32.function("AllowSetForegroundWindow").invokeInt(arrayOf(processId)) }
}

internal fun activateWindow(window: Window) {
    // Calling requestFocus() on the AWT frame steals input from Compose's focused text field.
    window.toFront()
    if (Platform.isWindows() && window.isDisplayable) runCatching {
        user32.function("SetForegroundWindow").invokeInt(arrayOf(Native.getComponentPointer(window)))
    }
}

private data class CaptionPalette(val dark: Boolean, val background: Int, val border: Int, val text: Int)

private fun Int.toColorRef(): Int = (this ushr 16 and 0xFF) or (this and 0xFF00) or ((this and 0xFF) shl 16)

private fun applyFrameStyle(hwnd: Pointer, palette: CaptionPalette?) {
    runCatching {
        val setAttribute = dwmapi.function("DwmSetWindowAttribute")
        Memory(4).use { value ->
            value.setInt(0, DWMWCP_ROUND)
            setAttribute.invokeInt(arrayOf(hwnd, DWMWA_WINDOW_CORNER_PREFERENCE, value, 4))
            if (palette != null) {
                value.setInt(0, if (palette.dark) 1 else 0)
                if (setAttribute.invokeInt(arrayOf(hwnd, 20, value, 4)) < 0) setAttribute.invokeInt(arrayOf(hwnd, 19, value, 4))
                value.setInt(0, palette.border.toColorRef())
                setAttribute.invokeInt(arrayOf(hwnd, 34, value, 4))
                value.setInt(0, palette.background.toColorRef())
                setAttribute.invokeInt(arrayOf(hwnd, 35, value, 4))
                value.setInt(0, palette.text.toColorRef())
                setAttribute.invokeInt(arrayOf(hwnd, 36, value, 4))
            }
        }
    }
}

private const val DWMWA_WINDOW_CORNER_PREFERENCE = 33
private const val DWMWCP_ROUND = 2

/** Skiko's heavyweight canvas covers the frame. Let Windows see the frame in its non-client zones. */
private class CanvasHitTest(
    private val hwnd: Pointer,
    frameHitTest: (Long) -> WindowArea,
) : AutoCloseable {
    private val getProcedure = user32.function("GetWindowLongPtrW")
    private val setProcedure = user32.function("SetWindowLongPtrW")
    private val callProcedure = user32.function("CallWindowProcW")
    private val previous = checkNotNull(getProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC)))
    @Volatile var alive = true
        private set
    private val callback = WindowProcedure.Proc { handle, message, wParam, lParam ->
        if (message == WM_NCDESTROY) alive = false
        if (alive && message == WM_NCHITTEST &&
            runCatching { frameHitTest(lParam) != WindowArea.Client }.getOrDefault(false)
        ) {
            HTTRANSPARENT
        } else {
            callProcedure.invokeLong(arrayOf(previous, handle, message, wParam, lParam))
        }
    }
    private val replacement = CallbackReference.getFunctionPointer(callback)

    init {
        checkNotNull(setProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC, replacement)))
    }

    override fun close() {
        if (!alive) return
        alive = false
        if (getProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC)) == replacement) {
            setProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC, previous))
        }
    }
}

private class WindowProcedure(
    private val hwnd: Pointer,
    private val isFullscreen: () -> Boolean,
    private val onCaptionHover: (Boolean) -> Unit,
    private val onNavigate: (Int) -> Unit,
) : AutoCloseable {
    fun interface Proc : StdCallCallback {
        fun invoke(hwnd: Pointer, message: Int, wParam: Long, lParam: Long): Long
    }

    private val getProcedure = user32.function("GetWindowLongPtrW")
    private val setProcedure = user32.function("SetWindowLongPtrW")
    private val callProcedure = user32.function("CallWindowProcW")
    private val setWindowPos = user32.function("SetWindowPos")
    private val getClientRect = user32.function("GetClientRect")
    private val clientToScreen = user32.function("ClientToScreen")
    private val isZoomed = user32.function("IsZoomed")
    private val getDpi = user32.function("GetDpiForWindow")
    private val getMetric = user32.function("GetSystemMetricsForDpi")
    private val getMonitor = user32.function("MonitorFromWindow")
    private val getMonitorInfo = user32.function("GetMonitorInfoW")
    private val trackMouseEvent = user32.function("TrackMouseEvent")
    private val setCapture = user32.function("SetCapture")
    private val releaseCapture = user32.function("ReleaseCapture")
    private val getCursor = user32.function("GetCursorPos")
    private val postMessage = user32.function("PostMessageW")
    private val previous = checkNotNull(getProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC)))
    private var hoveringMax = false
    private var maximizePressed = false
    @Volatile private var active = true
    val alive: Boolean get() = active
    private val callback = Proc { handle, message, wParam, lParam ->
        try {
            if (active) {
                process(message, wParam, lParam) ?: callProcedure.invokeLong(arrayOf(previous, handle, message, wParam, lParam))
            } else callProcedure.invokeLong(arrayOf(previous, handle, message, wParam, lParam))
        } catch (_: Exception) {
            callProcedure.invokeLong(arrayOf(previous, handle, message, wParam, lParam))
        }
    }
    private val replacement = CallbackReference.getFunctionPointer(callback)

    init {
        checkNotNull(setProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC, replacement)))
        refresh()
    }

    private fun process(message: Int, wParam: Long, lParam: Long): Long? {
        when (message) {
            WM_NCCALCSIZE -> {
                if (lParam != 0L && !isFullscreen() && maximized()) insetMaximized(Pointer(lParam))
                return 0
            }
            WM_NCHITTEST -> return hitTest(lParam).native.toLong()
            WM_NCMOUSEMOVE -> {
                val nextHover = wParam.toInt() == WindowArea.Maximize.native
                if (nextHover && !hoveringMax) trackNonClientMouse()
                setHover(nextHover)
            }
            WM_NCMOUSELEAVE, WM_MOUSEMOVE, WM_NCACTIVATE -> setHover(false)
            WM_NCLBUTTONDOWN -> {
                if (wParam.toInt() == WindowArea.Maximize.native) {
                    maximizePressed = true
                    setCapture.invokePointer(arrayOf(hwnd))
                    return 0
                }
            }
            WM_LBUTTONUP, WM_NCLBUTTONUP -> {
                if (maximizePressed) {
                    maximizePressed = false
                    releaseCapture.invokeInt(emptyArray())
                    val cursor = Memory(8)
                    if (getCursor.invokeInt(arrayOf(cursor)) != 0) {
                        val point = (cursor.getInt(0).toLong() and 0xffffL) or
                            ((cursor.getInt(4).toLong() and 0xffffL) shl 16)
                        if (hitTest(point) == WindowArea.Maximize) {
                            val action = if (maximized()) SC_RESTORE else SC_MAXIMIZE
                            postMessage.invokeInt(arrayOf(hwnd, WM_SYSCOMMAND, action.toLong(), 0L))
                        }
                    }
                    return 0
                }
            }
            WM_CAPTURECHANGED -> maximizePressed = false
            WM_APPCOMMAND -> {
                val command = ((lParam ushr 16) and 0x0fff).toInt()
                if (command == 1 || command == 2) {
                    onNavigate(if (command == 1) -1 else 1)
                    return 1
                }
            }
            WM_NCDESTROY -> active = false
        }
        return null
    }

    private fun setHover(hovered: Boolean) {
        if (hoveringMax == hovered) return
        hoveringMax = hovered
        onCaptionHover(hovered)
    }

    private fun trackNonClientMouse() {
        val track = Memory(24)
        track.clear()
        track.setInt(0, 24)
        track.setInt(4, 0x12) // TME_LEAVE | TME_NONCLIENT
        track.setPointer(8, hwnd)
        trackMouseEvent.invokeInt(arrayOf(track))
    }

    private fun maximized() = isZoomed.invokeInt(arrayOf(hwnd)) != 0

    fun hitTest(lParam: Long): WindowArea {
        val rect = Memory(16)
        val origin = Memory(8)
        origin.clear()
        if (getClientRect.invokeInt(arrayOf(hwnd, rect)) == 0 || clientToScreen.invokeInt(arrayOf(hwnd, origin)) == 0) {
            return WindowArea.Client
        }
        val dpi = getDpi.invokeInt(arrayOf(hwnd)).takeIf { it > 0 } ?: 96
        val border = getMetric.invokeInt(arrayOf(32, dpi)) + getMetric.invokeInt(arrayOf(92, dpi))
        return windowArea(
            x = lParam.toShort().toInt() - origin.getInt(0),
            y = (lParam ushr 16).toShort().toInt() - origin.getInt(4),
            width = rect.getInt(8),
            height = rect.getInt(12),
            edge = border,
            captionHeight = (TITLE_BAR_HEIGHT * dpi / 96f).roundToInt(),
            buttonWidth = (TITLE_BUTTON_WIDTH * dpi / 96f).roundToInt(),
            canResize = !maximized(),
            fullscreen = isFullscreen(),
        )
    }

    private fun insetMaximized(rect: Pointer) {
        val monitor = getMonitor.invokePointer(arrayOf(hwnd, 2)) ?: return
        val info = Memory(40)
        info.setInt(0, 40)
        if (getMonitorInfo.invokeInt(arrayOf(monitor, info)) == 0) return
        rect.setInt(0, maxOf(rect.getInt(0), info.getInt(20)))
        rect.setInt(4, maxOf(rect.getInt(4), info.getInt(24)))
        rect.setInt(8, minOf(rect.getInt(8), info.getInt(28)))
        rect.setInt(12, minOf(rect.getInt(12), info.getInt(32)))
    }

    private fun refresh() {
        setWindowPos.invokeInt(arrayOf(hwnd, null, 0, 0, 0, 0, 0x37))
    }

    override fun close() {
        if (!active) return
        active = false
        if (getProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC)) == replacement) {
            setProcedure.invokePointer(arrayOf(hwnd, GWLP_WNDPROC, previous))
            refresh()
        }
    }
}

private const val GWLP_WNDPROC = -4
private const val HTTRANSPARENT = -1L
private const val WM_NCACTIVATE = 0x0086
private const val WM_NCCALCSIZE = 0x0083
private const val WM_NCHITTEST = 0x0084
private const val WM_NCDESTROY = 0x0082
private const val WM_NCMOUSEMOVE = 0x00a0
private const val WM_NCLBUTTONDOWN = 0x00a1
private const val WM_NCLBUTTONUP = 0x00a2
private const val WM_NCMOUSELEAVE = 0x02a2
private const val WM_MOUSEMOVE = 0x0200
private const val WM_LBUTTONUP = 0x0202
private const val WM_CAPTURECHANGED = 0x0215
private const val WM_SYSCOMMAND = 0x0112
private const val SC_MAXIMIZE = 0xf030
private const val SC_RESTORE = 0xf120
private const val WM_APPCOMMAND = 0x0319
