package pixelplayer.desktop.online

import kotlinx.coroutines.runBlocking
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class VkCatalogCacheTest {
    @Test
    fun `reloads expired pages and respects changes to the refresh interval`() = runBlocking {
        var seconds = 0L
        var loads = 0
        val cache = VkCatalogCache<Int, Int> { TimeUnit.SECONDS.toNanos(seconds) }
        assertEquals(1, cache.load(0, 15) { ++loads })
        assertEquals(2, cache.load(100, 15) { ++loads })
        seconds = 14
        assertEquals(1, cache.load(0, 15) { ++loads })
        seconds = 15
        assertEquals(3, cache.load(0, 15) { ++loads })
        assertEquals(4, cache.load(0, 0) { ++loads })
    }

    @Test
    fun `keeps the previous result visible when refreshing fails and allows retry`() = runBlocking {
        val cache = VkCatalogCache<String, List<Int>>()
        val original = cache.load("first", 0) { listOf(1, 2) }
        assertFailsWith<IOException> { cache.load("first", 0) { throw IOException() } }
        assertEquals(original, cache.peek("first"))
        assertEquals(listOf(3), cache.load("first", 0) { listOf(3) })
    }
}
