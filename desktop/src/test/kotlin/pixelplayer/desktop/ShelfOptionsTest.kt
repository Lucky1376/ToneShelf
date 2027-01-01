package pixelplayer.desktop

import kotlin.test.*
import org.toneshelf.library.*
import pixelplayer.desktop.library.Track

class ShelfOptionsTest {
    @Test fun layoutSurvivesNewAndRemovedActions() {
        val rule = LayoutOrder(listOf("b", "c", "b", "old"), setOf("c"))
        assertEquals(listOf("b", "a", "new"), rule.visible(listOf("a", "b", "c", "new")))
        assertEquals(listOf("b", "a", "d"), listOf("a", "b", "d").inCustomOrder(listOf("b", "a")) { it })
    }

    @Test fun noBookmarksForSongsOrNearTheEnd() {
        assertNull(resumablePosition(240_000, 30_000))
        assertNull(resumablePosition(3_600_000, 3_599_000))
        assertEquals(2_292_000, resumablePosition(3_600_000, 2_292_000))
    }

    @Test fun autoQueueSkipsCurrentUnrelatedAndManuallyQueuedTracks() {
        val song = Track("a", "Title", "Artist", "Album", genre = "Jazz")
        val related = song.copy(path = "b", artist = "Second", album = "Other")
        val tracks = listOf(song, related, song.copy(path = "c"), related, Track("z", "Unrelated"), song.copy(path = "queued"))
        assertEquals(listOf("c", "b"), similarTracks(song, tracks, setOf("queued"), Track::path, Track::artist, Track::genre, Track::album).map { it.path })
    }

    @Test fun curveHandlesEdgesAndTheFlatLine() {
        assertEquals(0, bandAt(-1f, 280f))
        assertEquals(9, bandAt(280f, 280f))
        assertEquals(0, gainAt(100f, 200f, 16f))
        assertEquals(15, gainAt(-40f, 200f, 16f))
        assertEquals(-15, gainAt(220f, 200f, 16f))
    }


    @Test fun pinsUseLocalMatchesAndTombstonesInsteadOfSendingFiles() {
        val key = homeKey("song", "  Песня  ", "ЁЛКА", 180_029)
        assertEquals(key, homeKey("song", "песня", "елка", 180_333))
        assertNotEquals(key, homeKey("song", "Песня", "Другой", 180_029))
        val first = emptyList<HomePin>().togglePin("song", key, 1000)
        val second = emptyList<HomePin>().mergePins(first)
        assertTrue(second.isPinned(key))
        assertTrue(second.matching("song", emptyList<String>()) { key }.isEmpty())
        assertTrue(second.matching("song", listOf("copy", "other")) { key }.isEmpty())
        assertEquals("mine", second.matching("song", listOf("mine")) { key }[key])
        val removed = second.togglePin("song", key, 2000)
        assertFalse(first.mergePins(removed).mergePins(first).isPinned(key))
        assertEquals(removed, removed.mergePins(listOf(HomePin("system", "invalid", Long.MAX_VALUE, true))))
    }


    @Test fun streamLargeProfilesWithoutChangingBackupFormat(@org.junit.jupiter.api.io.TempDir dir: java.nio.file.Path) {
        val file = dir.resolve("preferences.json")
        val store = PreferencesStore(file)
        val prefs = Preferences(queue = List(8000) { "Музыка/Альбом №$it/🪐.flac" }, manualQueue = setOf(1, 200))
        java.nio.file.Files.writeString(file, store.encode(prefs))
        assertEquals(prefs, store.read())
        store.write(prefs)
        assertEquals(prefs, store.decode(java.nio.file.Files.readString(file)))
    }
}
