package pixelplayer.desktop.platform

import java.awt.EventQueue
import java.awt.image.BufferedImage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Struct
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.TypeRef
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.DBusProperty
import org.freedesktop.dbus.annotations.DBusProperty.Access.READ
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.errors.PropertyReadOnly
import org.freedesktop.dbus.errors.UnknownInterface
import org.freedesktop.dbus.errors.UnknownProperty
import org.freedesktop.dbus.interfaces.DBus
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import pixelplayer.desktop.i18n.tr

private const val WATCHER = "org.kde.StatusNotifierWatcher"
private const val WATCHER_PATH = "/StatusNotifierWatcher"
private const val HOST_PREFIX = "org.kde.StatusNotifierHost-"
private const val ITEM = "org.kde.StatusNotifierItem"
private const val ITEM_PATH = "/StatusNotifierItem"
private const val MENU = "com.canonical.dbusmenu"
private const val MENU_PATH = "/MenuBar"

internal class LinuxTray(
    private val image: BufferedImage?,
    private val restore: () -> Unit,
    private val exit: () -> Unit,
) : AutoCloseable {
    private val io = CoroutineScope(Dispatchers.IO)
    private var connection: DBusConnection? = null
    private var monitor: Job? = null
    private var generation = 0

    suspend fun show(): Boolean {
        if (connection != null) return true
        val artwork = image ?: return false
        val request = ++generation
        var pending: DBusConnection? = null
        try {
            val registration = withContext(Dispatchers.IO) {
                runCatching {
                    val bus = DBusConnectionBuilder.forSessionBus().withShared(false).build()
                    pending = bus
                    val daemon = bus.getRemoteObject("org.freedesktop.DBus", "/org/freedesktop/DBus", DBus::class.java)
                    val owner = daemon.GetNameOwner(WATCHER)
                    val properties = bus.getRemoteObject(owner, WATCHER_PATH, Properties::class.java)
                    if (!properties.Get<Boolean>(WATCHER, "IsStatusNotifierHostRegistered")) return@runCatching null
                    // KDE's watcher reports a host even when the Plasma tray applet has gone away.
                    val hasNamedHost = daemon.hasNamedTrayHost()
                    val trackNamedHost = hasNamedHost || System.getenv("XDG_CURRENT_DESKTOP").orEmpty().split(':')
                        .any { it.equals("KDE", ignoreCase = true) || it.equals("Plasma", ignoreCase = true) }
                    if (trackNamedHost && !hasNamedHost) return@runCatching null
                    bus.exportObject(TrayItem(trayPixmap(artwork)) { dispatch(request, restore) })
                    bus.exportObject(TrayMenu({ dispatch(request, restore) }, { dispatch(request, exit) }))
                    val uniqueName = bus.uniqueName
                    val service = "org.freedesktop.StatusNotifierItem-${ProcessHandle.current().pid()}-${uniqueName.substringAfterLast('.')}"
                    bus.requestBusName(service)
                    val watcher = bus.getRemoteObject(owner, WATCHER_PATH, StatusNotifierWatcher::class.java)
                    watcher.RegisterStatusNotifierItem(service)
                    val active = {
                        daemon.GetNameOwner(WATCHER) == owner &&
                            properties.Get<Boolean>(WATCHER, "IsStatusNotifierHostRegistered") &&
                            (!trackNamedHost || daemon.hasNamedTrayHost()) &&
                            properties.Get<List<String>>(WATCHER, "RegisteredStatusNotifierItems").any {
                                it == service || it == service + ITEM_PATH || it == uniqueName + ITEM_PATH
                            }
                    }
                    active.takeIf { it() }
                }.getOrNull()
            } ?: return false
            if (request != generation) return false
            val bus = checkNotNull(pending)
            connection = bus
            pending = null
            monitor = io.launch {
                while (true) {
                    delay(1_000)
                    val active = runCatching(registration).getOrDefault(false)
                    if (!active) {
                        dispatch(request, restore)
                        break
                    }
                }
            }
            return true
        } finally {
            pending?.let(::disconnect)
        }
    }

    override fun close() {
        generation++
        monitor?.cancel()
        monitor = null
        connection?.let(::disconnect)
        connection = null
    }

    private fun dispatch(request: Int, action: () -> Unit) {
        EventQueue.invokeLater { if (request == generation && connection != null) action() }
    }

    private fun disconnect(bus: DBusConnection) {
        io.launch { runCatching { bus.close() } }
    }
}

private fun DBus.hasNamedTrayHost(): Boolean = ListNames().any { it.startsWith(HOST_PREFIX) }

@DBusInterfaceName(WATCHER)
internal interface StatusNotifierWatcher : DBusInterface {
    fun RegisterStatusNotifierItem(service: String)
}

@DBusInterfaceName(ITEM)
@DBusProperty(name = "Category", type = String::class, access = READ)
@DBusProperty(name = "Id", type = String::class, access = READ)
@DBusProperty(name = "Title", type = String::class, access = READ)
@DBusProperty(name = "Status", type = String::class, access = READ)
@DBusProperty(name = "IconName", type = String::class, access = READ)
@DBusProperty(name = "IconPixmap", type = TrayPixmaps::class, access = READ)
@DBusProperty(name = "Menu", type = DBusPath::class, access = READ)
@DBusProperty(name = "ItemIsMenu", type = Boolean::class, access = READ)
internal interface StatusNotifierItem : DBusInterface {
    fun Activate(x: Int, y: Int)
    fun ContextMenu(x: Int, y: Int)
}

@JvmSuppressWildcards
internal interface TrayPixmaps : TypeRef<List<TrayPixmap>>

internal class TrayPixmap(
    @field:Position(0) val width: Int,
    @field:Position(1) val height: Int,
    @field:Position(2) val argb: ByteArray,
) : Struct()

internal fun trayPixmap(image: BufferedImage): TrayPixmap {
    val size = 32
    val scaled = BufferedImage(size, size, BufferedImage.TYPE_INT_ARGB)
    val graphics = scaled.createGraphics()
    try {
        graphics.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION, java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR)
        graphics.drawImage(image, 0, 0, size, size, null)
    } finally {
        graphics.dispose()
    }
    val argb = java.nio.ByteBuffer.allocate(size * size * Int.SIZE_BYTES)
    for (pixel in scaled.getRGB(0, 0, size, size, null, 0, size)) argb.putInt(pixel)
    return TrayPixmap(size, size, argb.array())
}

internal abstract class TrayProperties(
    private val propertyInterface: String,
    private val values: Map<String, Variant<*>>,
) : Properties {
    @Suppress("UNCHECKED_CAST")
    override fun <A> Get(interfaceName: String, propertyName: String): A =
        (GetAll(interfaceName)[propertyName] ?: throw UnknownProperty(propertyName)) as A

    override fun <A> Set(interfaceName: String, propertyName: String, value: A): Unit =
        throw PropertyReadOnly(propertyName)

    override fun GetAll(interfaceName: String): Map<String, Variant<*>> =
        if (interfaceName == propertyInterface) values else throw UnknownInterface(interfaceName)
}

internal class TrayItem(icon: TrayPixmap, private val restore: () -> Unit) : StatusNotifierItem, TrayProperties(
    ITEM,
    mapOf(
        "Category" to Variant("ApplicationStatus"),
        "Id" to Variant("toneshelf"),
        "Title" to Variant("ToneShelf"),
        "Status" to Variant("Active"),
        "IconName" to Variant(""),
        "IconPixmap" to Variant(listOf(icon), "a(iiay)"),
        "Menu" to Variant(DBusPath(MENU_PATH)),
        "ItemIsMenu" to Variant(false),
    ),
) {
    override fun getObjectPath() = ITEM_PATH
    override fun Activate(x: Int, y: Int) = restore()
    override fun ContextMenu(x: Int, y: Int) = Unit
}

@DBusInterfaceName(MENU)
@DBusProperty(name = "Version", type = UInt32::class, access = READ)
@DBusProperty(name = "Status", type = String::class, access = READ)
@DBusProperty(name = "TextDirection", type = String::class, access = READ)
@JvmSuppressWildcards
internal interface DBusTrayMenu : DBusInterface {
    fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): TrayMenuReply<UInt32, TrayMenuLayout>
    fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<TrayMenuItem>
    fun GetProperty(id: Int, name: String): Variant<*>
    fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32)
    fun AboutToShow(id: Int): Boolean
}

@JvmSuppressWildcards
internal class TrayMenuLayout(
    @field:Position(0) val id: Int,
    @field:Position(1) val properties: Map<String, Variant<*>>,
    @field:Position(2) val children: List<Variant<*>>,
) : Struct()

@JvmSuppressWildcards
internal class TrayMenuItem(
    @field:Position(0) val id: Int,
    @field:Position(1) val properties: Map<String, Variant<*>>,
) : Struct()

internal class TrayMenuReply<A, B>(
    @field:Position(0) val revision: A,
    @field:Position(1) val layout: B,
) : Tuple()

internal class TrayMenu(private val restore: () -> Unit, private val exit: () -> Unit) : DBusTrayMenu, TrayProperties(
    MENU,
    mapOf(
        "Version" to Variant(UInt32(3)),
        "Status" to Variant("normal"),
        "TextDirection" to Variant("ltr"),
    ),
) {
    private val items = mapOf(
        0 to mapOf("children-display" to Variant("submenu")),
        1 to mapOf("label" to Variant(tr("Открыть"))),
        2 to mapOf("label" to Variant(tr("Выход"))),
    )

    override fun getObjectPath() = MENU_PATH

    private fun properties(id: Int, names: List<String>): Map<String, Variant<*>> =
        items[id].orEmpty().filterKeys { names.isEmpty() || it in names }

    override fun GetLayout(parentId: Int, recursionDepth: Int, propertyNames: List<String>): TrayMenuReply<UInt32, TrayMenuLayout> {
        val children = if (parentId == 0 && recursionDepth != 0) {
            (1..2).map { Variant(TrayMenuLayout(it, properties(it, propertyNames), emptyList())) }
        } else {
            emptyList()
        }
        return TrayMenuReply(UInt32(1), TrayMenuLayout(parentId, properties(parentId, propertyNames), children))
    }

    override fun GetGroupProperties(ids: List<Int>, propertyNames: List<String>): List<TrayMenuItem> =
        ids.filter { it in items }.map { TrayMenuItem(it, properties(it, propertyNames)) }

    override fun GetProperty(id: Int, name: String): Variant<*> = items[id]?.get(name) ?: Variant("")

    override fun Event(id: Int, eventId: String, data: Variant<*>, timestamp: UInt32) {
        if (eventId != "clicked") return
        when (id) {
            1 -> restore()
            2 -> exit()
        }
    }

    override fun AboutToShow(id: Int) = false
}
