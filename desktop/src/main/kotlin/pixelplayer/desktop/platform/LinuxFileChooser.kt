package pixelplayer.desktop.platform

import com.sun.jna.Native
import java.awt.EventQueue
import java.awt.Toolkit
import java.awt.Window
import java.net.URI
import java.nio.file.Path
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import javax.swing.filechooser.FileNameExtensionFilter
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import pixelplayer.desktop.i18n.tr

private const val DESKTOP = "org.freedesktop.portal.Desktop"
private const val DESKTOP_PATH = "/org/freedesktop/portal/desktop"

private var choosingFile = false

internal fun chooseLinuxPath(
    parent: Window?, title: String, directory: Boolean, save: Boolean,
    defaultName: String?, filter: FileNameExtensionFilter?,
): Result<Path?> {
    if (choosingFile) return Result.success(null)
    choosingFile = true
    try {
        val toolkit = Toolkit.getDefaultToolkit()
        val wayland = !System.getenv("WAYLAND_DISPLAY").isNullOrBlank() ||
            System.getenv("XDG_SESSION_TYPE").equals("wayland", ignoreCase = true)
        // Giving the GTK portal an X11 parent on Wayland breaks file chooser popovers.
        val parentId = if (!wayland && parent?.isDisplayable == true && toolkit.javaClass.name == "sun.awt.X11.XToolkit") {
            runCatching { "x11:${Native.getWindowID(parent).toString(16)}" }.getOrDefault("")
        } else ""
        val options = mutableMapOf<String, Variant<*>>("modal" to Variant(true))
        if (directory) {
            options["directory"] = Variant(true)
            options["current_folder"] = Variant(Native.toByteArray(System.getProperty("user.home"), Native.DEFAULT_CHARSET), "ay")
        }
        if (save && defaultName != null) options["current_name"] = Variant(defaultName)
        if (!directory && filter != null) {
            val extensions = filter.extensions.map { ext ->
                val pattern = ext.map { if (it.isLetter()) "[${it.lowercaseChar()}${it.uppercaseChar()}]" else it.toString() }
                PortalGlob(UInt32(0), "*.${pattern.joinToString("")}")
            }
            val filters = listOf(PortalFilter(filter.description, extensions), PortalFilter(tr("Все файлы"), listOf(PortalGlob(UInt32(0), "*"))))
            options["filters"] = Variant(filters, "a(sa(us))")
        }
        val events = toolkit.systemEventQueue.createSecondaryLoop()
        val task = FutureTask { runCatching { requestPath(parent, parentId, title, save, options) } }
        // Keep AWT dispatching while the portal owns the modal dialog.
        Thread.startVirtualThread {
            task.run()
            EventQueue.invokeLater { events.exit() }
        }
        if (!events.enter()) {
            task.cancel(true)
            return Result.success(null)
        }
        return task.get()
    } finally {
        choosingFile = false
    }
}

private fun requestPath(
    parent: Window?, parentId: String, title: String, save: Boolean,
    options: MutableMap<String, Variant<*>>,
): Path? {
    DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
        val dbus = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        val owner = dbus.GetNameOwner(DESKTOP)
        val portal = bus.getRemoteObject(owner, DESKTOP_PATH, PortalFileChooser::class.java)
        val sender = bus.uniqueName.removePrefix(":").replace('.', '_')
        val token = "toneshelf_${UUID.randomUUID().toString().replace("-", "")}"
        val expectedHandle = "$DESKTOP_PATH/request/$sender/$token"
        options["handle_token"] = Variant(token)
        val response = CompletableFuture<PortalFileRequest.Response?>()
        bus.addSigHandler(PortalFileRequest.Response::class.java, owner) {
            if (it.path == expectedHandle) response.complete(it)
        }.use {
            bus.addSigHandler(DBus.NameOwnerChanged::class.java) {
                if (it.name == DESKTOP && it.newOwner != owner) response.complete(null)
            }.use {
                val handle = if (save) portal.SaveFile(parentId, title, options) else portal.OpenFile(parentId, title, options)
                check(handle.path == expectedHandle)
                while (true) {
                    try {
                        return response.get(500, TimeUnit.MILLISECONDS)?.selectedPath()
                    } catch (_: TimeoutException) {
                        if (parent?.isDisplayable == false) {
                            runCatching { bus.getRemoteObject(owner, handle.path, PortalFileRequest::class.java).Close() }
                            return null
                        }
                        if (!bus.isConnected) return null
                    }
                }
            }
        }
    }
}

@DBusInterfaceName("org.freedesktop.portal.FileChooser")
@JvmSuppressWildcards
internal interface PortalFileChooser : DBusInterface {
    fun OpenFile(parent: String, title: String, options: Map<String, Variant<*>>): DBusPath
    fun SaveFile(parent: String, title: String, options: Map<String, Variant<*>>): DBusPath
}

@DBusInterfaceName("org.freedesktop.portal.Request")
@JvmSuppressWildcards
internal interface PortalFileRequest : DBusInterface {
    fun Close()

    class Response(path: String, val code: UInt32, val results: Map<String, Variant<*>>) : DBusSignal(path, code, results) {
        fun selectedPath(): Path? {
            if (code.toInt() != 0) return null
            val uri = (results["uris"]?.value as? List<*>)?.singleOrNull() as? String ?: return null
            return runCatching { Path.of(URI(uri)) }.getOrNull()
        }
    }
}

internal class PortalGlob(
    @field:Position(0) val type: UInt32,
    @field:Position(1) val pattern: String,
) : Struct()

internal class PortalFilter(
    @field:Position(0) val name: String,
    @field:Position(1) val patterns: List<PortalGlob>,
) : Struct()
