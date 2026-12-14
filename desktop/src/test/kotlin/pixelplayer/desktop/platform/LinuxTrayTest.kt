package pixelplayer.desktop.platform

import java.awt.image.BufferedImage
import org.freedesktop.dbus.types.UInt32
import org.freedesktop.dbus.types.Variant
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class LinuxTrayTest {
    @Test
    fun `tray pixels are sent in network ARGB byte order`() {
        val image = BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB)
        image.setRGB(0, 0, 0xff123456.toInt())

        val pixmap = trayPixmap(image)

        assertEquals(32, pixmap.width)
        assertEquals(32, pixmap.height)
        assertContentEquals(byteArrayOf(-1, 0x12, 0x34, 0x56), pixmap.argb.copyOf(4))
        val item = TrayItem(pixmap) {}
        val property = item.Get<Variant<*>>("org.kde.StatusNotifierItem", "IconPixmap")
        assertEquals("a(iiay)", property.sig)
    }

    @Test
    fun `menu dispatches only clicks on the two advertised items`() {
        val actions = mutableListOf<String>()
        val menu = TrayMenu({ actions += "restore" }, { actions += "exit" })
        val children = menu.GetLayout(0, 1, listOf("label")).layout.children
        assertEquals(listOf(1, 2), children.map { (it.value as TrayMenuLayout).id })

        menu.Event(1, "hovered", Variant(0), UInt32(0))
        menu.Event(99, "clicked", Variant(0), UInt32(0))
        menu.Event(1, "clicked", Variant(0), UInt32(0))
        menu.Event(2, "clicked", Variant(0), UInt32(0))

        assertEquals(listOf("restore", "exit"), actions)
    }
}
