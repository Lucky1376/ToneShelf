package pixelplayer.desktop.platform

import pixelplayer.desktop.i18n.tr

import java.awt.EventQueue
import java.awt.Image
import java.awt.MenuItem
import java.awt.PopupMenu
import java.awt.SystemTray
import java.awt.TrayIcon
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.beans.PropertyChangeListener

internal class WindowsTray(
    private val image: Image?,
    private val title: String,
    private val restore: () -> Unit,
    private val exit: () -> Unit,
) : AutoCloseable {
    private var tray: SystemTray? = null
    private var icon: TrayIcon? = null
    private val iconsChanged = PropertyChangeListener {
        EventQueue.invokeLater {
            val current = icon ?: return@invokeLater
            if (tray?.trayIcons?.none { it === current } != false) restore()
        }
    }

    fun show(): Boolean {
        if (icon != null) return true
        val artwork = image ?: return false
        if (!SystemTray.isSupported()) return false
        return runCatching {
            val systemTray = SystemTray.getSystemTray()
            val menu = PopupMenu().apply {
                add(MenuItem(tr("Открыть")).apply { addActionListener { restore() } })
                add(MenuItem(tr("Выход")).apply { addActionListener { exit() } })
            }
            val item = TrayIcon(artwork, title, menu).apply {
                isImageAutoSize = true
                addMouseListener(object : MouseAdapter() {
                    override fun mouseReleased(event: MouseEvent) {
                        if (event.button == MouseEvent.BUTTON1) restore()
                    }
                })
                addActionListener { restore() }
            }
            systemTray.add(item)
            tray = systemTray
            icon = item
            systemTray.addPropertyChangeListener("trayIcons", iconsChanged)
            true
        }.getOrElse {
            close()
            false
        }
    }

    override fun close() {
        val item = icon
        icon = null
        tray?.let { systemTray ->
            systemTray.removePropertyChangeListener("trayIcons", iconsChanged)
            if (item != null) systemTray.remove(item)
        }
        tray = null
    }
}
