package pixelplayer.desktop.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.input.key.*

import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.Playlist
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.groupLibrary
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class QuickSearchTest {
    @Test fun ctrlMRemainsAvailableForTheLinuxTray() {
        val shortcut = pixelplayer.desktop.SearchShortcut('M'.code)
        assertEquals(!com.sun.jna.Platform.isLinux(), shortcut.valid)
        assertTrue(shortcut.copy(shift = true).valid)
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun customShortcutMatchesExactlyAndCanBeSaved() {
        val open = mutableStateOf(false)
        val chord = pixelplayer.desktop.SearchShortcut('J'.code, ctrl = false, alt = true, shift = true)
        val settings = pixelplayer.desktop.DesktopSettings(searchShortcut = chord, globalSearch = true)
        val json = kotlinx.serialization.json.Json
        val stored = json.decodeFromString<pixelplayer.desktop.DesktopSettings>(json.encodeToString(settings))
        assertEquals(settings, stored.normalized())
        assertTrue(!handleQuickSearchKey(KeyEvent(Key.K, KeyEventType.KeyDown, isCtrlPressed = true), open, chord))
        assertTrue(!handleQuickSearchKey(KeyEvent(Key.J, KeyEventType.KeyDown, isAltPressed = true), open, chord))
        assertTrue(handleQuickSearchKey(KeyEvent(Key.J, KeyEventType.KeyDown, isAltPressed = true, isShiftPressed = true), open, chord))
        val invalid = settings.copy(searchShortcut = chord.copy(alt = false)).normalized()
        assertTrue(!invalid.globalSearch)
        assertEquals("Ctrl+K", invalid.searchShortcut.label)
        assertEquals(java.awt.Rectangle(-1265, 280, 610, 520), searchWindowBounds(java.awt.Rectangle(-1920, 0, 1920, 1080)))
    }

    @OptIn(androidx.compose.ui.InternalComposeUiApi::class)
    @Test fun windowShortcutDoesNotNeedFocusInAChildAndConsumesEscapeOnlyWhenOpen() {
        val open = mutableStateOf(false)
        val escape = KeyEvent(Key.Escape, KeyEventType.KeyDown)
        assertTrue(!handleQuickSearchKey(escape, open))
        assertTrue(!handleQuickSearchKey(KeyEvent(Key.K, KeyEventType.KeyDown), open))
        assertTrue(handleQuickSearchKey(KeyEvent(Key.K, KeyEventType.KeyDown, isCtrlPressed = true), open))
        assertTrue(open.value)
        assertTrue(handleQuickSearchKey(escape, open))
        assertTrue(!open.value)
    }

    @Test fun queriesOpenTheMatchedItemOrCommand() {
        val track = Track("local", "Ёж", "Примета", "Атлас")
        val remote = Track("server", "Nightfall")
        val state = PlayerState(tracks = listOf(track), serverTracks = listOf(remote),
            playlists = listOf(Playlist(7, "Пешком", 1)))
        val groups = groupLibrary(state.tracks)
        var opened: LibraryDestination? = null
        var played: Track? = null
        var run = false
        val commands = listOf(QuickHit("Queue", "", Glyph.Queue) { run = true })
        fun find(query: String) = quickResults(query, state, groups, commands, { opened = it }, {}, { played = it })
        assertEquals(commands, find(""))
        assertTrue(find("zzzzzz").isEmpty())
        find("Еж").first().action()
        assertEquals(track, played)
        find("NIGHT").first().action()
        assertEquals(remote, played)
        find("Пешком").first().action()
        assertEquals(LibraryDestination.Playlist(7), opened)
        find("Атлас").first().action()
        assertTrue(opened is LibraryDestination.Album)
        find("Примета").first().action()
        assertTrue(opened is LibraryDestination.Artist)
        find("que").first().action()
        assertTrue(run)
    }
}
