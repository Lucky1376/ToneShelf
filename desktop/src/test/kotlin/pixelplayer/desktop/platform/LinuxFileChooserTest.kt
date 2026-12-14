package pixelplayer.desktop.platform

import com.sun.jna.Native
import com.sun.jna.Platform
import java.awt.EventQueue
import java.nio.file.Path
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.base.AbstractConnectionBase
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant

class LinuxFileChooserTest {
    @Test
    fun portalOpenSaveAndCancel() {
        if (!Platform.isLinux() || System.getenv("DBUS_SESSION_BUS_ADDRESS") == null) return
        DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
            val name = "org.freedesktop.portal.Desktop"
            val dbus = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            if (dbus.NameHasOwner(name)) return
            bus.requestBusName(name)
            val selected = Path.of("/tmp/Музыка + covers")
            bus.exportObject(object : PortalFileChooser {
                override fun getObjectPath() = "/org/freedesktop/portal/desktop"

                override fun OpenFile(parent: String, title: String, options: Map<String, Variant<*>>): DBusPath {
                    if (title == "Folder") {
                        assertEquals(true, options["directory"]?.value)
                        assertContentEquals(
                            Native.toByteArray(System.getProperty("user.home"), Native.DEFAULT_CHARSET),
                            (options["current_folder"]?.value as List<*>).map { it as Byte }.toByteArray(),
                        )
                    }
                    return respond(options, if (title == "Cancel") 1 else 0)
                }

                override fun SaveFile(parent: String, title: String, options: Map<String, Variant<*>>): DBusPath {
                    assertEquals("playlist.m3u8", options["current_name"]?.value)
                    assertEquals("a(sa(us))", options["filters"]?.sig)
                    return respond(options, 0)
                }

                private fun respond(options: Map<String, Variant<*>>, code: Long): DBusPath {
                    val sender = AbstractConnectionBase.getCallInfo().source.removePrefix(":").replace('.', '_')
                    val handle = "$objectPath/request/$sender/${options.getValue("handle_token").value}"
                    val results = if (code == 0L) mapOf("uris" to Variant(listOf(selected.toUri().toASCIIString()), "as")) else emptyMap()
                    bus.sendMessage(PortalFileRequest.Response(handle, UInt32(code), results))
                    return DBusPath(handle)
                }
            })
            EventQueue.invokeAndWait {
                assertEquals(selected, chooseLinuxPath(null, "Folder", true, false, null, null).getOrThrow())
                val filter = FileNameExtensionFilter("Playlist", "m3u8")
                assertEquals(selected, chooseLinuxPath(null, "Save", false, true, "playlist.m3u8", filter).getOrThrow())
                assertNull(chooseLinuxPath(null, "Cancel", false, false, null, null).getOrThrow())
            }
        }
    }
}
