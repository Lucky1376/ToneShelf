package pixelplayer.desktop

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.awt.GraphicsEnvironment
import java.awt.Rectangle
import java.awt.Toolkit
import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption

internal const val MIN_WINDOW_WIDTH = 480
internal const val MIN_WINDOW_HEIGHT = 500

@Serializable
internal data class WindowGeometry(
    val x: Int? = null,
    val y: Int? = null,
    val width: Int = 1240,
    val height: Int = 820,
    val placement: String = "Floating",
) {
    fun onScreens(screens: List<Rectangle>): WindowGeometry {
        val savedBounds = if (x != null && y != null && width > 0 && height > 0) Rectangle(x, y, width, height) else null
        val matched = savedBounds?.let { bounds ->
            screens.map { it to it.intersection(bounds) }
                .filter { (_, overlap) -> overlap.width >= 120 && overlap.height >= 80 }
                .maxByOrNull { (_, overlap) -> overlap.width.toLong() * overlap.height }?.first
        }
        val screen = matched ?: screens.firstOrNull() ?: return this
        val w = width.coerceIn(MIN_WINDOW_WIDTH.coerceAtMost(screen.width), screen.width)
        val h = height.coerceIn(MIN_WINDOW_HEIGHT.coerceAtMost(screen.height), screen.height)
        return copy(
            x = matched?.let { x?.coerceIn(it.x, it.x + it.width - w) },
            y = matched?.let { y?.coerceIn(it.y, it.y + it.height - h) },
            width = w,
            height = h,
        )
    }
}

internal class WindowGeometryStore(private val path: Path) {
    fun load(): WindowGeometry = runCatching { Json.decodeFromString<WindowGeometry>(Files.readString(path)) }
        .getOrDefault(WindowGeometry()).onScreens(usableScreens())

    fun save(geometry: WindowGeometry) {
        Files.createDirectories(path.parent)
        val temp = Files.createTempFile(path.parent, "window-", ".tmp")
        try {
            Files.writeString(temp, Json.encodeToString(geometry))
            try {
                Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, path, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
        }
    }
}

internal fun usableScreens(): List<Rectangle> = runCatching {
    val environment = GraphicsEnvironment.getLocalGraphicsEnvironment()
    val primary = environment.defaultScreenDevice
    (listOf(primary) + environment.screenDevices.filterNot { it == primary }).map { device ->
        val config = device.defaultConfiguration
        val bounds = config.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        Rectangle(
            bounds.x + insets.left, bounds.y + insets.top,
            bounds.width - insets.left - insets.right, bounds.height - insets.top - insets.bottom,
        )
    }.filter { it.width > 0 && it.height > 0 }
}.getOrDefault(emptyList())
