package pixelplayer.desktop.platform

import java.awt.BasicStroke
import java.awt.Color
import java.awt.Cursor
import java.awt.Dialog
import java.awt.Dimension
import java.awt.EventQueue
import java.awt.Font
import java.awt.Graphics
import java.awt.Graphics2D
import java.awt.GraphicsEnvironment
import java.awt.Image
import java.awt.MouseInfo
import java.awt.Point
import java.awt.RenderingHints
import java.awt.SystemTray
import java.awt.Toolkit
import java.awt.TrayIcon
import java.awt.Window
import java.awt.event.ActionEvent
import java.awt.event.KeyEvent
import java.awt.event.MouseAdapter
import java.awt.event.MouseEvent
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.beans.PropertyChangeListener
import javax.swing.AbstractAction
import javax.swing.BoxLayout
import javax.swing.JButton
import javax.swing.JComponent
import javax.swing.JDialog
import javax.swing.JPanel
import javax.swing.KeyStroke
import javax.swing.SwingConstants
import javax.swing.border.EmptyBorder
import pixelplayer.desktop.i18n.tr

internal data class TrayColors(
    val surface: Color,
    val border: Color,
    val text: Color,
    val hover: Color,
    val primary: Color,
    val error: Color,
)

internal class WindowsTray(
    private val image: Image?,
    private val title: String,
    var colors: TrayColors,
    private val restore: () -> Unit,
    private val exit: () -> Unit,
) : AutoCloseable {
    private var tray: SystemTray? = null
    private var icon: TrayIcon? = null
    private var popup: JDialog? = null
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
            val item = TrayIcon(artwork, title).apply {
                isImageAutoSize = true
                addMouseListener(object : MouseAdapter() {
                    override fun mouseReleased(event: MouseEvent) {
                        when (event.button) {
                            MouseEvent.BUTTON1 -> restore()
                            MouseEvent.BUTTON3 -> openMenu(MouseInfo.getPointerInfo()?.location ?: event.locationOnScreen)
                        }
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

    private fun openMenu(pointer: Point) {
        dismissMenu()
        if (icon == null) return
        val screens = GraphicsEnvironment.getLocalGraphicsEnvironment()
        val screen = screens.screenDevices.firstOrNull { it.defaultConfiguration.bounds.contains(pointer) }
            ?: screens.defaultScreenDevice
        val config = screen.defaultConfiguration
        val bounds = config.bounds
        val insets = Toolkit.getDefaultToolkit().getScreenInsets(config)
        val palette = colors
        val menu = JDialog(null as Window?, "", Dialog.ModalityType.MODELESS, config).apply {
            isUndecorated = true
            type = Window.Type.POPUP
            isAlwaysOnTop = true
            background = Color(0, 0, 0, 0)
            defaultCloseOperation = JDialog.DISPOSE_ON_CLOSE
        }
        val panel = object : JPanel() {
            override fun paintComponent(graphics: Graphics) = graphics.drawAntialiased {
                color = palette.surface
                fillRoundRect(0, 0, width, height, 24, 24)
                color = palette.border
                drawRoundRect(0, 0, width - 1, height - 1, 24, 24)
            }
        }.apply {
            isOpaque = false
            layout = BoxLayout(this, BoxLayout.Y_AXIS)
            border = EmptyBorder(6, 6, 6, 6)
        }
        val open = TrayButton(tr("Открыть"), palette, closing = false) { dismissMenu(); restore() }
        val quit = TrayButton(tr("Выход"), palette, closing = true) { dismissMenu(); exit() }
        panel.add(open)
        panel.add(quit)
        menu.contentPane = panel
        menu.rootPane.apply {
            fun bind(key: Int, action: () -> Unit) {
                getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, 0), key)
                actionMap.put(key, object : AbstractAction() {
                    override fun actionPerformed(event: ActionEvent?) = action()
                })
            }
            bind(KeyEvent.VK_ESCAPE, ::dismissMenu)
            bind(KeyEvent.VK_UP) { if (quit.isFocusOwner) open.requestFocusInWindow() else quit.requestFocusInWindow() }
            bind(KeyEvent.VK_DOWN) { if (open.isFocusOwner) quit.requestFocusInWindow() else open.requestFocusInWindow() }
        }
        menu.addWindowFocusListener(object : WindowAdapter() {
            override fun windowLostFocus(event: WindowEvent?) {
                if (popup === menu) dismissMenu()
            }
        })
        menu.pack()
        val left = bounds.x + insets.left + 4
        val top = bounds.y + insets.top + 4
        val right = bounds.x + bounds.width - insets.right - 4
        val bottom = bounds.y + bounds.height - insets.bottom - 4
        val x = (pointer.x - menu.width + 12).coerceIn(left, (right - menu.width).coerceAtLeast(left))
        val y = (pointer.y - menu.height - 8).let { above -> if (above >= top) above else pointer.y + 8 }
            .coerceIn(top, (bottom - menu.height).coerceAtLeast(top))
        menu.setLocation(x, y)
        popup = menu
        menu.isVisible = true
        menu.toFront()
        menu.requestFocus()
    }

    private fun dismissMenu() {
        val menu = popup
        popup = null
        menu?.dispose()
    }

    override fun close() {
        dismissMenu()
        val item = icon
        icon = null
        tray?.let { systemTray ->
            systemTray.removePropertyChangeListener("trayIcons", iconsChanged)
            if (item != null) systemTray.remove(item)
        }
        tray = null
    }
}

private class TrayButton(
    label: String,
    private val palette: TrayColors,
    private val closing: Boolean,
    action: () -> Unit,
) : JButton(label) {
    init {
        preferredSize = Dimension(154, 38)
        maximumSize = Dimension(Int.MAX_VALUE, preferredSize.height)
        foreground = palette.text
        font = Font("Segoe UI", Font.PLAIN, 14)
        isOpaque = false
        isContentAreaFilled = false
        isFocusPainted = false
        isRolloverEnabled = true
        horizontalAlignment = SwingConstants.LEFT
        border = EmptyBorder(0, 39, 0, 12)
        cursor = Cursor.getPredefinedCursor(Cursor.HAND_CURSOR)
        addActionListener { action() }
    }

    override fun paintComponent(graphics: Graphics) {
        graphics.drawAntialiased {
            if (model.isRollover || isFocusOwner || model.isPressed) {
                color = palette.hover
                fillRoundRect(0, 0, width, height, 16, 16)
            }
            val y = height / 2
            color = if (closing) palette.error else palette.primary
            stroke = BasicStroke(1.6f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND)
            if (closing) {
                drawLine(14, y - 6, 20, y - 6)
                drawLine(14, y - 6, 14, y + 6)
                drawLine(14, y + 6, 20, y + 6)
                drawLine(19, y, 27, y)
                drawLine(24, y - 3, 27, y)
                drawLine(24, y + 3, 27, y)
            } else {
                drawRoundRect(13, y - 5, 14, 11, 3, 3)
                drawLine(13, y - 2, 27, y - 2)
            }
        }
        val text = graphics.create() as Graphics2D
        try {
            text.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
            super.paintComponent(text)
        } finally {
            text.dispose()
        }
    }
}

private inline fun Graphics.drawAntialiased(draw: Graphics2D.() -> Unit) {
    val canvas = create() as Graphics2D
    try {
        canvas.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        canvas.draw()
    } finally {
        canvas.dispose()
    }
}
