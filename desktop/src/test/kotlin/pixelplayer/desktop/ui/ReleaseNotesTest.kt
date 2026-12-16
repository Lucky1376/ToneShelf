package pixelplayer.desktop.ui

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import java.net.URI
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ReleaseNotesTest {
    @Test
    fun rendersGitHubFormattingAndKeepsWebLinks() {
        val page = URI("https://github.com/Lucky1376/ToneShelf/releases/tag/ToneShelf-v0.5.0")
        val notes = formatReleaseNotes(
            """
            ### Новое
            - **Плеер** и [описание](#player)
            - ~~старое~~ и [локальный файл](file:///Windows)

            | Пакет | Ссылка |
            | --- | --- |
            | EXE | [Установщик](https://github.com/Lucky1376/ToneShelf/releases) |
            """.trimIndent(),
            page,
        )
        assertTrue(notes.text.contains("•  Плеер и описание"))
        assertTrue(notes.text.contains("EXE  ·  Установщик"))
        assertFalse(notes.text.contains("**") || notes.text.contains("###") || notes.text.contains("~~"))
        assertTrue(notes.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        val links = notes.getLinkAnnotations(0, notes.length).map { (it.item as LinkAnnotation.Url).url }
        assertEquals(listOf("$page#player", "https://github.com/Lucky1376/ToneShelf/releases"), links)
    }
}
