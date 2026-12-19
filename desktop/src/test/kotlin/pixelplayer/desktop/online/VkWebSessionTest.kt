package pixelplayer.desktop.online

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotSame
import kotlin.test.assertNull

class VkWebSessionTest {
    @Test
    fun `reads only the identity and cookies of the VK Music origin`() {
        assertEquals(2000L, vkBrowserUserId("""{"result":{"type":"number","value":2000}}"""))
        assertNull(vkBrowserUserId("""{"result":{"type":"object","subtype":"null","value":null}}"""))
        val session = "b".repeat(48)
        val cookies = """
            {"cookies":[
                {"name":"remixsid","value":"${"a".repeat(48)}","domain":".vk.com"},
                {"name":"remixsid","value":"$session","domain":".vk.ru"}
            ]}
        """.trimIndent()

        assertNull(vkBrowserMusicCookies("""{"cookies":[{"name":"remixsid","value":"$session","domain":"examplevk.ru"}]}"""))
        assertEquals(listOf(VkWebCookie("remixsid", session, ".vk.ru")), vkBrowserMusicCookies(cookies))
    }

    @Test
    fun `keeps the VK RU cookie when VK COM has the same cookie name`() {
        val jar = VkCookieJar()
        jar.importWeb(listOf(
            VkWebCookie("remixuid", "2000", ".vk.ru"),
            VkWebCookie("remixuid", "1000", ".vk.com"),
        ))
        assertEquals("2000", jar.value("remixuid"))
    }

    @Test
    fun `switching account publishes a new profile and an empty catalog client`() {
        val directory = Files.createTempDirectory("toneshelf-vk-session-test")
        try {
            val account = VkMusicAccount(directory)
            account.finishWebLogin(1000)
            val previousCatalog = account.catalogClient.value

            account.finishWebLogin(2000)

            assertEquals("id2000", account.profile.value?.handle)
            assertEquals(2000L, account.cachedUserId)
            assertNotSame(previousCatalog, account.catalogClient.value)
            assertNull(account.catalogClient.value.cachedLibrary())
            assertEquals("id2000", VkMusicAccount(directory).profile.value?.handle)
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
