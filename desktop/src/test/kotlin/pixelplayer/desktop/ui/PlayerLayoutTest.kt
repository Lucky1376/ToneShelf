package pixelplayer.desktop.ui

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class PlayerLayoutTest {
    @Test
    fun dockedPlayerFollowsAvailableWidthAndHeight() {
        assertTrue(isDockedPlayer(1224f, 530f))
        assertFalse(isDockedPlayer(479f, 900f))
        assertFalse(isDockedPlayer(1224f, 420f))
    }

    @Test
    fun dockedCardShrinksToContentsAndFitsWhenWindowIsShort() {
        assertEquals(560f, dockedPlayerHeight(850f, 340f, hasTrack = true))
        assertEquals(350f, dockedPlayerHeight(350f, 340f, hasTrack = true))
        assertEquals(326f, dockedPlayerHeight(850f, 340f, hasTrack = false))
    }

    @Test
    fun usesHorizontalControlsWhenShortAndWideButRetainsPortraitSidePane() {
        assertTrue(isLandscapePlayer(704f, 355f))
        assertTrue(isLandscapePlayer(928f, 576f))
        assertFalse(isLandscapePlayer(364f, 595f))
        assertFalse(isLandscapePlayer(545f, 700f))
    }

    @Test
    fun reservesHeightForControlsBeforeSizingArtwork() {
        assertEquals(142f, playerArtworkEdge(300f, 372f, 230f))
        assertEquals(280f, playerArtworkEdge(280f, 650f, 240f))
        assertEquals(430f, playerArtworkEdge(720f, 760f, 240f))
    }
}
