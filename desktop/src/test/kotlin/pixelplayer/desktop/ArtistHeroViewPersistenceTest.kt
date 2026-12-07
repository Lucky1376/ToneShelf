package pixelplayer.desktop

import java.nio.file.Files
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class ArtistHeroViewPersistenceTest {
    @Test
    fun artistViewsStayIndependentAndSurviveRestartFromAnOldProfile() = runBlocking {
        val directory = Files.createTempDirectory("toneshelf-artist-view-")
        try {
            Files.writeString(directory.resolve("preferences.json"), """{"volume":0.41}""")
            val first = ArtistHeroView(ArtworkShape.BLOSSOM, banner = true)
            val second = ArtistHeroView(ArtworkShape.CAPSULE)
            withContext(Dispatchers.Swing) {
                PlayerModel(directory).use { model ->
                    withTimeout(10_000) { model.startupReady.first { it } }
                    assertEquals(emptyMap(), model.state.value.artistHeroViews)
                    model.setArtistHeroView("first", first)
                    model.setArtistHeroView("second", second)
                    assertEquals(mapOf("first" to first, "second" to second), model.state.value.artistHeroViews)
                }
                PlayerModel(directory).use { reopened ->
                    withTimeout(10_000) { reopened.startupReady.first { it } }
                    assertEquals(0.41f, reopened.state.value.volume)
                    assertEquals(first, reopened.state.value.artistHeroViews["first"])
                    assertEquals(second, reopened.state.value.artistHeroViews["second"])
                    reopened.setArtistHeroView("first", ArtistHeroView())
                    assertNull(reopened.state.value.artistHeroViews["first"])
                    assertEquals(second, reopened.state.value.artistHeroViews["second"])
                }
            }
        } finally {
            directory.toFile().deleteRecursively()
        }
    }
}
