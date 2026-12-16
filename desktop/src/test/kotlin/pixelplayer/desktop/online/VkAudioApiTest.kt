package pixelplayer.desktop.online

import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VkAudioApiTest {
    @Test
    fun `accepts the VK audio CDN with the existing HTTPS restrictions`() {
        val url = "https://psv4.vkuseraudio.ru/track.mp3"
        assertEquals(URI(url), vkImageUri(url))
        assertNull(vkImageUri("https://vkuseraudio.ru.example.com/track.mp3"))
        assertNull(vkImageUri("http://psv4.vkuseraudio.ru/track.mp3"))
    }
}
