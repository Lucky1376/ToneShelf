package org.toneshelf.library

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.platform.Font

@OptIn(ExperimentalTextApi::class)
private fun flex(width: Float) = FontFamily((300..900 step 100).map { weight ->
    Font("fonts/gflex_variable.ttf", weight = FontWeight(weight), variationSettings = FontVariation.Settings(
        FontVariation.weight(weight), FontVariation.width(width), FontVariation.Setting("ROND", 100f)))
})

private val narrow by lazy { flex(76f) }
private val wide by lazy { flex(122f) }

fun readingFace(key: String) = when (key) {
    "round" -> pixelplayer.desktop.ui.PixelInterfaceFont
    "narrow" -> narrow
    "wide" -> wide
    "serif" -> FontFamily.Serif
    "system" -> FontFamily.Default
    else -> null
}
