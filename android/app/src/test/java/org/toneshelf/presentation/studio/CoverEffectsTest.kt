package org.toneshelf.presentation.studio

import androidx.compose.ui.graphics.Color
import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class CoverEffectsTest {
    @Test fun previouslySavedEffectsKeepTheirIndicesAndRingsStayInStand() {
        assertThat(playerCoverEffects.take(4)).containsExactly(
            CoverEffect.Off, CoverEffect.Trail, CoverEffect.Shimmer, CoverEffect.Reflection,
        ).inOrder()
        assertThat(standCoverEffects).containsExactly(
            CoverEffect.Off, CoverEffect.LivingCover, CoverEffect.Flower, CoverEffect.Strings, CoverEffect.Rings,
        ).inOrder()
        assertThat(PlayerLook(effect = 4, standEffect = 4).coverEffect()).isEqualTo(CoverEffect.Flower)
        assertThat(PlayerLook(effect = 4, standEffect = 4).coverEffect(stand = true)).isEqualTo(CoverEffect.Rings)
        assertThat(PlayerLook(effect = 99).coverEffect()).isEqualTo(CoverEffect.Off)
    }

    @Test fun flowersChooseTwoDistinctColorsFromTheCoverAndIgnoreTinySwatches() {
        val reddish = Color(0xFFA93653)
        val similar = Color(0xFFB33855)
        val turquoise = Color(0xFF38A5A6)
        val swatches = listOf(reddish to 600, similar to 190, turquoise to 150, Color.Green to 3)
        assertThat(flowerTones(swatches)).isEqualTo(reddish to turquoise)
        assertThat(flowerTones(swatches.take(2))).isNull()
        assertThat(flowerTones(emptyList())).isNull()
    }
}
