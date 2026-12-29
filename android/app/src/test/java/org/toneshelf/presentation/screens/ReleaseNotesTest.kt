package org.toneshelf.presentation.screens

import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.font.FontWeight
import com.google.common.truth.Truth.assertThat
import java.net.URI
import org.junit.jupiter.api.Test

class ReleaseNotesTest {
    @Test
    fun rendersGitHubFormattingAndOnlyWebLinks() {
        val page = URI("https://github.com/Lucky1376/ToneShelf/releases/tag/v1.1.0")
        val text = formatReleaseNotes(
            """
            ## Изменения

            - **Плеер** и *поиск*
            - ~~Старое~~ и `код`

            [Список](/Lucky1376/ToneShelf/releases) [Блок](javascript:bad)
            """.trimIndent(),
            page,
        )
        assertThat(text.text).isEqualTo("Изменения\n\n•  Плеер и поиск\n•  Старое и код\n\nСписок Блок")
        assertThat(text.spanStyles.count { it.item.fontWeight == FontWeight.Bold }).isEqualTo(2)
        val link = text.getLinkAnnotations(0, text.length).single().item as LinkAnnotation.Url
        assertThat(link.url).isEqualTo("https://github.com/Lucky1376/ToneShelf/releases")
        assertThat(formatReleaseNotes("", page).text).isEmpty()
    }
}
