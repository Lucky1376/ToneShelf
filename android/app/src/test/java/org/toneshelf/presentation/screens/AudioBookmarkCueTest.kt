package org.toneshelf.presentation.screens

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.toneshelf.data.database.AudioBookmarkEntity

class AudioBookmarkCueTest {
    @Test fun oldPointsAndPreciseIntervalsUseTheSameLabelsInTheMenuAndClipboard() {
        val point = AudioBookmarkEntity(songId = "1", songTitle = "", artistName = "",
            albumArtUri = null, title = "Cue", timestampMs = 31_325L)
        assertThat(point.cueLabel()).isEqualTo("00:31")
        assertThat(point.copy(endMs = 31_632L).cueLabel()).isEqualTo("00:31.3 – 00:31.6")
        assertThat(point.copy(endMs = 3_626_901L).cueLabel()).isEqualTo("00:31.3 – 1:00:26.9")
    }
}
