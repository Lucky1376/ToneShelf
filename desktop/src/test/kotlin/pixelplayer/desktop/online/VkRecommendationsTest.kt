package pixelplayer.desktop.online

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class VkRecommendationsTest {
    @Test
    fun picksTheGeneratedForYouPlaylist() {
        val entries = Json.parseToJsonElement("""
            [
                {"id":20,"ownerId":10,"title":"Для вас","is_generated_playlist":false},
                {"id":21,"ownerId":10,"title":"Новые релизы","is_generated_playlist":true},
                {"id":22,"ownerId":10,"title":"Для вас","is_generated_playlist":true,"accessHash":"fixture"}
            ]
        """).jsonArray

        assertEquals("10_22", parseVkForYouPlaylist(entries)?.key)
        assertEquals("fixture", parseVkForYouPlaylist(entries)?.accessHash)
        assertNull(parseVkForYouPlaylist(entries.take(2)))
    }
}
