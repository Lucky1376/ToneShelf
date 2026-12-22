package org.toneshelf.presentation.viewmodel

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test

class ArtistPreviewTest {
    @Test
    fun onlyThreeTracksOrMoreMakeAnAlbum() {
        val (albums, releases) = listOf(null, 0L, 1L, 2L, 3L, 25L).partition(::isFullAlbum)
        assertThat(albums).containsExactly(3L, 25L).inOrder()
        assertThat(releases).containsExactly(null, 0L, 1L, 2L).inOrder()
    }

    @Test
    fun tabSelectionNeverHidesTheOnlyAvailableGroup() {
        val vk = discographyGroups(listOf(1), listOf(2))
        assertThat(vk.keys).containsExactly(DiscographyTab.Albums, DiscographyTab.Releases).inOrder()
        assertThat(vk.availableTab(DiscographyTab.Releases)).isEqualTo(DiscographyTab.Releases)
        val yandex = discographyGroups(emptyList(), emptyList(), listOf(3))
        assertThat(yandex.availableTab(DiscographyTab.Albums)).isEqualTo(DiscographyTab.Appearances)
        assertThat(yandex[DiscographyTab.Appearances]).containsExactly(3)
        val singles = discographyGroups(emptyList(), listOf(1))
        assertThat(singles.availableTab(DiscographyTab.Albums)).isEqualTo(DiscographyTab.Releases)
    }

    @Test
    fun previewAddsTenAndCollapsesAfterLastPartialBatch() {
        assertThat(ARTIST_PREVIEW_SIZE).isEqualTo(10)
        assertThat(nextArtistLimit(10, 23)).isEqualTo(20)
        assertThat(nextArtistLimit(20, 23)).isEqualTo(23)
        assertThat(nextArtistLimit(23, 23)).isEqualTo(10)
    }
}
