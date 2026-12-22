package org.toneshelf.data.yandexmusic

import com.google.common.truth.Truth.assertThat
import java.net.URLDecoder
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.assertThrows

class YandexPlaylistTest {
    private val playlist = Json.parseToJsonElement("""
        {"kind":17,"revision":43,"trackCount":2,"tracks":[{"id":"4"},{"track":{"id":"8:72"}}]}
    """)

    @Test
    fun insertsAtEndWithCurrentRevision() {
        val form = playlistInsertForm(playlist, 17, 15, 72)!!
        assertThat(URLDecoder.decode(form, "UTF-8")).isEqualTo(
            """kind=17&revision=43&diff=[{"op":"insert","at":2,"tracks":[{"id":15,"album_id":72}]}]""")
    }

    @Test
    fun duplicateTracksDoNotIssueAnEdit() {
        assertThat(playlistInsertForm(playlist, 17, 4, 72)).isNull()
        assertThat(playlistInsertForm(playlist, 17, 8, 72)).isNull()
    }

    @Test
    fun missingRevisionOrWrongDestinationFailsBeforePosting() {
        assertThrows<YandexMusicException> { playlistInsertForm(playlist, 20, 15, 72) }
        val invalid = Json.parseToJsonElement("""{"kind":17}""")
        assertThrows<YandexMusicException> { playlistInsertForm(invalid, 17, 15, 72) }
    }
}
