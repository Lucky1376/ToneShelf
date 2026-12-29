package org.toneshelf.presentation.viewmodel

internal const val ARTIST_PREVIEW_SIZE = 10

// Missing counts stay in the broader releases section until the service supplies a size.
internal fun isFullAlbum(trackCount: Long?): Boolean = (trackCount ?: 0L) > 2L

internal enum class DiscographyTab { Albums, Releases, Appearances }

internal fun <T> discographyGroups(
    albums: List<T>, releases: List<T>, appearances: List<T>? = null,
) = buildMap {
    put(DiscographyTab.Albums, albums)
    put(DiscographyTab.Releases, releases)
    if (appearances != null) put(DiscographyTab.Appearances, appearances)
}

internal fun <T> Map<DiscographyTab, List<T>>.availableTab(preferred: DiscographyTab): DiscographyTab? =
    preferred.takeIf { !get(it).isNullOrEmpty() } ?: entries.firstOrNull { it.value.isNotEmpty() }?.key

internal fun nextArtistLimit(visible: Int, total: Int): Int =
    if (visible >= total) ARTIST_PREVIEW_SIZE else (visible + ARTIST_PREVIEW_SIZE).coerceAtMost(total)
