package com.lostf1sh.pixelplayeross.presentation.viewmodel

import com.lostf1sh.pixelplayeross.data.playlist.nlp.SmartMixRequest
import org.junit.Assert.assertEquals
import org.junit.Test

class AiPlaylistLengthTest {
    @Test
    fun automaticLengthKeepsTheOriginalRequest() {
        val request = "Подбери музыку на 100 минут, например 25 или 30 треков"
        assertEquals(request, SmartMixRequest.prompt(request))
    }
}
