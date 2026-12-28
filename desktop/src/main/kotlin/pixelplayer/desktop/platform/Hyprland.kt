package pixelplayer.desktop.platform

import com.sun.jna.Platform
import java.awt.GraphicsEnvironment
import java.awt.Point
import java.awt.Rectangle
import java.io.IOException
import java.net.UnixDomainSocketAddress
import java.nio.channels.Channels
import java.nio.channels.SocketChannel
import java.nio.file.Path
import kotlin.math.ceil
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import pixelplayer.desktop.SearchShortcut

internal val linuxWayland = Platform.isLinux() && (!System.getenv("WAYLAND_DISPLAY").isNullOrBlank() ||
    System.getenv("XDG_SESSION_TYPE").equals("wayland", ignoreCase = true))

internal object Hyprland {
    private val socket = if (!linuxWayland) null else System.getenv("HYPRLAND_INSTANCE_SIGNATURE")
        ?.takeIf { it.matches(Regex("[a-zA-Z0-9_-]+")) }
        ?.let { instance -> System.getenv("XDG_RUNTIME_DIR")?.let { Path.of(it, "hypr", instance, ".socket.sock") } }
    val available get() = socket != null
    private val pid = ProcessHandle.current().pid()
    private val json = Json { ignoreUnknownKeys = true }

    private suspend fun request(command: String): String? {
        val path = socket ?: return null
        return withTimeoutOrNull(700) {
            runInterruptible(Dispatchers.IO) {
                try {
                    SocketChannel.open(UnixDomainSocketAddress.of(path)).use { channel ->
                        Channels.newOutputStream(channel).write(command.encodeToByteArray())
                        Channels.newInputStream(channel).readNBytes(1024 * 1024).decodeToString().trim()
                    }
                } catch (_: IOException) { null }
            }
        }
    }

    suspend fun present(title: String, screen: Rectangle): Boolean {
        if (!available) return false
        val output = outputs()[screen.location] ?: return false
        // Moving an XWayland window by coordinates alone leaves it on the original workspace.
        return request("""/eval local m=assert(hl.get_monitor(${Json.encodeToString(output)}))
            for _,w in ipairs(hl.get_windows()) do
                if w.pid == $pid and w.title == ${Json.encodeToString(title)} and w.mapped and not w.hidden then
                    hl.dispatch(hl.dsp.window.move({window=w, monitor=m, follow=false}))
                    hl.dispatch(hl.dsp.window.fullscreen({window=w, action="set", mode="fullscreen"}))
                    return
                end
            end
            error("missing presentation window")""") == "ok"
    }

    suspend fun outputs(): Map<Point, String> = runInterruptible(Dispatchers.IO) {
        runCatching {
            val outputs = X11Display().use { it.outputs() }
            GraphicsEnvironment.getLocalGraphicsEnvironment().screenDevices.mapNotNull { device ->
                val screen = device.defaultConfiguration
                val origin = screen.bounds.location
                outputAt(outputs, origin, screen.defaultTransform.scaleX)?.let { origin to it }
            }.toMap()
        }.getOrDefault(emptyMap())
    }

    // XRandR reports pixels. Match the JDK's X11 scaleDown rounding, including half-pixel origins.
    internal fun outputAt(outputs: Map<Point, String>, origin: Point, scale: Double): String? =
        outputs.entries.singleOrNull { (at, _) ->
            ceil(at.x / scale - .5).toInt() == origin.x && ceil(at.y / scale - .5).toInt() == origin.y
        }?.value

    @Serializable private data class Cursor(val x: Int, val y: Int)
    @Serializable private data class Client(val pid: Long, val title: String, val at: List<Int>, val size: List<Int>)

    // On empty desktop space XWayland may keep both focus and the last in-window cursor position.
    suspend fun activeBounds(title: String): Rectangle? {
        val active = request("j/activewindow") ?: return null
        val client = runCatching { json.decodeFromString<Client>(active) }.getOrNull() ?: return null
        if (client.pid != pid || client.title != title || client.at.size != 2 || client.size.size != 2) return null
        return Rectangle(client.at[0], client.at[1], client.size[0], client.size[1])
    }

    suspend fun cursorPosition(): Point? {
        val position = request("j/cursorpos") ?: return null
        val cursor = runCatching { json.decodeFromString<Cursor>(position) }.getOrNull() ?: return null
        return Point(cursor.x, cursor.y)
    }

    @Serializable private data class Binding(val key: String, val modmask: Int, val keycode: Int = 0)

    internal fun isBound(bindings: String, shortcut: SearchShortcut, code: Int) =
        json.decodeFromString<List<Binding>>(bindings).any {
            it.modmask == shortcut.linuxModifiers &&
                (it.key.equals(shortcut.linuxKey, ignoreCase = true) || code != 0 && it.keycode == code)
        }

    // The Hyprland portal registers an action but leaves the actual keyboard binding to the user.
    suspend fun listenForSearch(shortcut: SearchShortcut, trigger: () -> Unit) {
        val events = checkNotNull(socket).resolveSibling(".socket2.sock")
        val handle = "toneshelf_search_$pid"
        val unbind = "/eval if $handle then $handle:unbind(); $handle=nil end"
        suspend fun bind() {
            val code = X11Display().use { it.keycode(shortcut.linuxKey) }
            check(!isBound(checkNotNull(request("j/binds")), shortcut, code))
            val keys = shortcut.linuxChord.replace("+", " + ")
            check(request("""/eval $handle=hl.bind("$keys", hl.dsp.event("$handle"), {description="ToneShelf"})""") == "ok")
        }
        SocketChannel.open(UnixDomainSocketAddress.of(events)).use { channel ->
            val stream = Channels.newInputStream(channel).bufferedReader()
            val shutdown = Thread { runBlocking { request(unbind) } }
            Runtime.getRuntime().addShutdownHook(shutdown)
            try {
                bind()
                while (true) {
                    when (runInterruptible { stream.readLine() }) {
                        null -> error("Hyprland disconnected")
                        "custom>>$handle" -> trigger()
                        "configreloaded>>" -> bind()
                    }
                }
            } finally {
                // Remove only this instance's handle, never another app's binding for the same key.
                withContext(NonCancellable) { request(unbind) }
                runCatching { Runtime.getRuntime().removeShutdownHook(shutdown) }
            }
        }
    }
}
