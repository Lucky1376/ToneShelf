package pixelplayer.desktop.online

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import pixelplayer.desktop.library.Track

class PlaybackLyricsTest {
    private val track = Track("https://example.test/track", "Плачь", "rizza, Sqwore", durationMs = 116_000)
    private val timed = LyricsSearchResult(
        1, "плачь", "Sqwore", "", 117_000, null, "[00:02.00]Test line", false,
    )

    @Test
    fun prefersSynchronizedLyricsForTheSameRecording() {
        val missingTiming = timed.copy(id = 2, artist = "rizza, Sqwore", synced = null, plain = "Text")
        val missingDuration = timed.copy(id = 3, durationMs = null)
        assertEquals(timed, selectPlaybackLyrics(track, listOf(missingTiming, missingDuration, timed)))
    }

    @Test
    fun rejectsOtherArtistsAndIncompatibleDurationsOrVersions() {
        val wrongArtist = timed.copy(artist = "Different artist")
        val wrongDuration = timed.copy(durationMs = 127_000)
        val liveVersion = timed.copy(title = "Плачь (Live)")
        assertNull(selectPlaybackLyrics(track, listOf(wrongArtist, wrongDuration, liveVersion)))
    }
}
