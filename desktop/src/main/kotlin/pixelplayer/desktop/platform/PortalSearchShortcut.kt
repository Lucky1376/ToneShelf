package pixelplayer.desktop.platform

import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.selects.select
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.messages.DBusSignal
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.UInt64
import org.freedesktop.dbus.types.Variant
import pixelplayer.desktop.SearchShortcut
import pixelplayer.desktop.i18n.tr

@DBusInterfaceName("org.freedesktop.portal.GlobalShortcuts")
@JvmSuppressWildcards
internal interface PortalShortcuts : DBusInterface {
    fun CreateSession(options: Map<String, Variant<*>>): DBusPath
    fun BindShortcuts(session: DBusPath, shortcuts: List<PortalShortcut>, parent: String,
                      options: Map<String, Variant<*>>): DBusPath

    class Activated(path: String, val session: DBusPath, val id: String, timestamp: UInt64,
                    options: Map<String, Variant<*>>) : DBusSignal(path, session, id, timestamp, options)
}

internal class PortalShortcut(
    @field:Position(0) val id: String,
    @field:Position(1) val properties: Map<String, Variant<*>>,
) : Struct()

@DBusInterfaceName("org.freedesktop.portal.Session")
@JvmSuppressWildcards
internal interface PortalSession : DBusInterface {
    fun Close()
    class Closed(path: String, details: Map<String, Variant<*>>) : DBusSignal(path, details)
}

internal fun portalTrigger(value: Any?, id: String): String? {
    val assigned = checkNotNull((value as? List<*>)?.singleOrNull() as? Array<*>)
    check(assigned.size == 2 && assigned[0] == id)
    val properties = checkNotNull(assigned[1] as? Map<*, *>)
    val description = properties["trigger_description"] ?: return null
    // Some portals return an action with an explicitly empty trigger when no key was assigned.
    return checkNotNull(((description as? Variant<*>)?.value as? String)?.trim()?.takeIf { it.isNotEmpty() })
}

internal suspend fun listenForPortalSearch(shortcut: SearchShortcut, onAssigned: (String) -> Unit, trigger: () -> Unit) {
    DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
        val dbus = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
        if (!dbus.NameHasOwner(PORTAL_NAME)) dbus.StartServiceByName(PORTAL_NAME, UInt32(0))
        val owner = dbus.GetNameOwner(PORTAL_NAME)
        val portal = bus.getRemoteObject(owner, PORTAL_PATH, PortalShortcuts::class.java)
        val sender = bus.uniqueName.removePrefix(":").replace('.', '_')
        val token = "toneshelf_${UUID.randomUUID().toString().replace("-", "")}"
        val session = DBusPath("$PORTAL_PATH/session/$sender/$token")
        val closed = CompletableDeferred<Unit>()
        bus.addSigHandler(DBus.NameOwnerChanged::class.java) {
            if (it.name == PORTAL_NAME && it.newOwner != owner) closed.complete(Unit)
        }
        bus.addSigHandler(PortalSession.Closed::class.java, owner) {
            if (it.path == session.path) closed.complete(Unit)
        }
        suspend fun request(action: String, send: (Variant<String>) -> DBusPath): Map<String, Variant<*>> {
            val handle = "${token}_$action"
            val path = "$PORTAL_PATH/request/$sender/$handle"
            val response = CompletableDeferred<PortalRequest.Response>()
            // Some portals send Response before the method itself returns.
            bus.addSigHandler(PortalRequest.Response::class.java, owner) {
                if (it.path == path) response.complete(it)
            }.use {
                check(send(Variant(handle)).path == path)
                return select {
                    closed.onAwait { error("Shortcut portal closed") }
                    response.onAwait { check(it.code.toInt() == 0); it.results }
                }
            }
        }
        val created = request("create") {
            portal.CreateSession(mapOf("handle_token" to it, "session_handle_token" to Variant(token)))
        }
        check(created["session_handle"]?.value == session.path)
        try {
            val search = PortalShortcut("quick-search", mapOf(
                "description" to Variant("ToneShelf · " + tr("Быстрый поиск")),
                "preferred_trigger" to Variant(shortcut.linuxChord)))
            val result = request("bind") {
                portal.BindShortcuts(session, listOf(search), "", mapOf("handle_token" to it))
            }
            portalTrigger(result["shortcuts"]?.value, search.id)?.let(onAssigned)
            bus.addSigHandler(PortalShortcuts.Activated::class.java, owner) {
                if (it.path == PORTAL_PATH && it.session.path == session.path && it.id == search.id) trigger()
            }
            closed.await()
            error("Shortcut portal closed")
        } finally {
            runCatching { bus.getRemoteObject(owner, session.path, PortalSession::class.java).Close() }
        }
    }
}
