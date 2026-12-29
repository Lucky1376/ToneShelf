package org.toneshelf.presentation.viewmodel

import org.toneshelf.data.playlist.nlp.SmartMixRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class AiPlaylistLengthTest {
    @Test
    fun automaticLengthKeepsTheOriginalRequest() {
        val request = "Подбери музыку на 100 минут, например 25 или 30 треков"
        assertEquals(request, SmartMixRequest.prompt(request))
    }
}
