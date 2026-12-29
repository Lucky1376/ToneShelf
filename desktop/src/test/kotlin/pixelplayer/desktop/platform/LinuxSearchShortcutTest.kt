package pixelplayer.desktop.platform

import com.sun.jna.Platform
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.withTimeoutOrNull
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.connections.base.AbstractConnectionBase
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.UInt64
import org.freedesktop.dbus.types.Variant
import pixelplayer.desktop.SearchShortcut

class LinuxSearchShortcutTest {
    @Test fun registersOnlyValidKeysAndDetectsExistingBindingsIgnoringCase() {
        assertEquals("CTRL+k", SearchShortcut().linuxChord)
        assertEquals("CTRL+ALT+SHIFT+F11", SearchShortcut(122, alt = true, shift = true).linuxChord)
        assertEquals("ALT+SHIFT+7", SearchShortcut('7'.code, ctrl = false, alt = true, shift = true).linuxChord)
        assertEquals("CTRL+space", SearchShortcut(32).linuxChord)
        assertFailsWith<IllegalArgumentException> { SearchShortcut('"'.code).linuxChord }
        val physical = """[{"modmask":4,"key":"","keycode":45}]"""
        assertTrue(Hyprland.isBound(physical, SearchShortcut(), 45))
        assertFalse(Hyprland.isBound(physical, SearchShortcut(), 44))
        val bindings = """[{"modmask":4,"key":"K","description":"Mine"},{"modmask":9,"key":"F5"}]"""
        assertTrue(Hyprland.isBound(bindings, SearchShortcut(), 45))
        assertTrue(Hyprland.isBound(bindings, SearchShortcut(116, ctrl = false, shift = true, alt = true), 71))
        assertFalse(Hyprland.isBound(bindings, SearchShortcut(shift = true), 45))
        assertFalse(Hyprland.isBound(bindings, SearchShortcut('J'.code), 44))
    }

    @Test fun portalDoesNotTreatAnUnassignedActionAsAGlobalShortcut() {
        fun result(label: String) = listOf(arrayOf("quick-search", mapOf("trigger_description" to Variant(label))))
        assertFailsWith<IllegalStateException> { portalTrigger(result(""), "quick-search") }
        assertFailsWith<IllegalStateException> { portalTrigger(result("Ctrl+K"), "another") }
        assertFailsWith<IllegalStateException> { portalTrigger(emptyList<Any>(), "quick-search") }
        assertEquals("Alt+J", portalTrigger(result("Alt+J"), "quick-search"))
    }

    @Test fun portalRestrictsActivationToTheBoundSessionAndReleasesItOnDisable() {
        if (!Platform.isLinux() || System.getenv("DBUS_SESSION_BUS_ADDRESS") == null) return
        DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
            val dbus = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
            if (dbus.NameHasOwner(PORTAL_NAME)) return
            bus.requestBusName(PORTAL_NAME)
            val registered = CompletableDeferred<DBusPath>()
            val closed = CompletableDeferred<Unit>()
            bus.exportObject(object : PortalShortcuts {
                override fun getObjectPath() = PORTAL_PATH
                private fun sender() = AbstractConnectionBase.getCallInfo().source.removePrefix(":").replace('.', '_')

                override fun CreateSession(options: Map<String, Variant<*>>): DBusPath {
                    val path = "$PORTAL_PATH/session/${sender()}/${options.getValue("session_handle_token").value}"
                    bus.exportObject(object : PortalSession {
                        override fun getObjectPath() = path
                        override fun Close() { closed.complete(Unit) }
                    })
                    return reply(options, "session_handle", Variant(path))
                }

                override fun BindShortcuts(session: DBusPath, shortcuts: List<PortalShortcut>, parent: String,
                                           options: Map<String, Variant<*>>): DBusPath {
                    val search = shortcuts.single()
                    assertEquals("quick-search", search.id)
                    assertEquals("CTRL+k", search.properties["preferred_trigger"]?.value)
                    registered.complete(session)
                    val assigned = PortalShortcut(search.id, mapOf("trigger_description" to Variant("Alt+J")))
                    return reply(options, "shortcuts", Variant(listOf(assigned), "a(sa{sv})"))
                }

                private fun reply(options: Map<String, Variant<*>>, name: String, result: Variant<*>): DBusPath {
                    val path = "$PORTAL_PATH/request/${sender()}/${options.getValue("handle_token").value}"
                    bus.sendMessage(PortalRequest.Response(path, UInt32(0), mapOf(name to result)))
                    return DBusPath(path)
                }
            })
            runBlocking {
                withTimeout(5000) {
                    val calls = Channel<Unit>(Channel.UNLIMITED)
                    val assigned = CompletableDeferred<String>()
                    val worker = launch(Dispatchers.IO) {
                        listenForPortalSearch(SearchShortcut(), { assigned.complete(it) }) { calls.trySend(Unit) }
                    }
                    val session = registered.await()
                    assertEquals("Alt+J", assigned.await())
                    fun send(path: DBusPath, id: String) {
                        bus.sendMessage(PortalShortcuts.Activated(PORTAL_PATH, path, id, UInt64(1), emptyMap()))
                    }
                    // Synchronize on the first received activation, not on delivery of BindShortcuts.
                    while (withTimeoutOrNull(100) { calls.receive() } == null) {
                        send(session, "quick-search")
                    }
                    send(DBusPath("/another"), "quick-search")
                    send(session, "another")
                    assertEquals(null, withTimeoutOrNull(150) { calls.receive() })
                    worker.cancelAndJoin()
                    closed.await()
                }
            }
        }
    }
}
