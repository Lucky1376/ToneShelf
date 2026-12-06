package pixelplayer.desktop

import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class LibraryBrowsingSettingsTest {
    @Test
    fun oldProfilesAndBackupsLoadWithDefaultBrowsingSettings() {
        val store = PreferencesStore(Path.of("preferences.json"))
        val restored = store.decode("""{"theme":true,"volume":0.41,"futureField":42}""")
        assertEquals(LibrarySectionSettings(), restored.libraryBrowsing.section("Albums"))
        assertTrue(restored.libraryBrowsing.albumGrid)
        assertEquals(true, restored.theme)
        assertEquals(0.41f, restored.volume)
    }

    @Test
    fun changingAnIndependentSectionAndLayoutSurvivesAStoreReopen() {
        val directory = Files.createTempDirectory("pixelplayer-browse-")
        val file = directory.resolve("preferences.json")
        try {
            val albums = LibrarySectionSettings(query = "Север", sort = "Count", descending = true)
            val artists = LibrarySectionSettings(query = "Море", sort = "Title", descending = false)
            val selection = LibraryBrowsingSettings()
                .updateSection("Albums") { albums }
                .updateSection("Artists") { artists }
                .copy(albumGrid = false)
            PreferencesStore(file).write(Preferences(volume = 0.53f, libraryBrowsing = selection))
            val reopened = PreferencesStore(file).read()
            assertEquals(0.53f, reopened.volume)
            assertFalse(reopened.libraryBrowsing.albumGrid)
            assertEquals(albums, reopened.libraryBrowsing.section("Albums"))
            assertEquals(artists, reopened.libraryBrowsing.section("Artists"))
            assertEquals(LibrarySectionSettings(), reopened.libraryBrowsing.section("Folders"))
            assertEquals(reopened, PreferencesStore(file).decode(PreferencesStore(file).encode(reopened)))
        } finally {
            Files.deleteIfExists(file)
            Files.delete(directory)
        }
    }
}
