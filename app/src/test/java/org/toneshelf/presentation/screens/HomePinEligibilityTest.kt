package org.toneshelf.presentation.screens

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.toneshelf.connect.isLinkSource
import org.toneshelf.data.model.Song

class HomePinEligibilityTest {
    @Test fun cueEntryCanBePinnedWithoutBecomingShareableAudio() {
        val cue = Song.emptySong().copy(id = "1152921504606847000", contentUriString = "toneshelf-cue://track/12/0/10000")
        assertTrue(cue.canPinOnHome())
        assertFalse(cue.isLinkSource())
        assertFalse(cue.copy(id = "jellyfin:example", contentUriString = "jellyfin:example").canPinOnHome())
    }
}
