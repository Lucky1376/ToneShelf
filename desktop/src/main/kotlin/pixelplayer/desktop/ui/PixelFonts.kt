package pixelplayer.desktop.ui

import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.platform.Font

@OptIn(ExperimentalTextApi::class)
internal val PixelInterfaceFont = FontFamily(
    listOf(FontWeight.Light, FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold, FontWeight.Bold).map { weight ->
        Font(
            "fonts/gflex_variable.ttf",
            weight = weight,
            variationSettings = FontVariation.Settings(
                FontVariation.weight(weight.weight),
                FontVariation.Setting("ROND", 100f),
            ),
        )
    },
)

internal val PixelMetricWeight = FontWeight(650)

@OptIn(ExperimentalTextApi::class)
internal val PixelMetricFont = FontFamily(
    Font(
        "fonts/genre_variable.ttf",
        weight = PixelMetricWeight,
        variationSettings = FontVariation.Settings(
            FontVariation.weight(PixelMetricWeight.weight),
            FontVariation.width(95f),
            FontVariation.grade(30),
        ),
    ),
)
