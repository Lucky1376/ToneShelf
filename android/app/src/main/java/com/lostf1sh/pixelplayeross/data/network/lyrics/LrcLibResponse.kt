package com.lostf1sh.pixelplayeross.data.network.lyrics

import com.google.gson.annotations.SerializedName
import com.lostf1sh.pixelplayeross.utils.LyricsUtils

/**
 * Represents the response from the LRCLIB API.
 * Contains the song's lyrics in both plain and synced formats.
 */
data class LrcLibResponse(
    @SerializedName("id") val id: Int,
    @SerializedName("name") val name: String,
    @SerializedName("artistName") val artistName: String,
    @SerializedName("albumName") val albumName: String,
    @SerializedName("duration") val duration: Double,
    @SerializedName("plainLyrics") val plainLyrics: String?,
    @SerializedName("syncedLyrics") val syncedLyrics: String?,
    @SerializedName("lyricsfile") val lyricsfile: String? = null,
) {
    private fun timedContent(): String? =
        sequenceOf(LyricsfileParser.toEnhancedLrc(lyricsfile), syncedLyrics, plainLyrics)
            .filterNotNull()
            .firstOrNull { !LyricsUtils.parseLyrics(it).synced.isNullOrEmpty() }
    val hasSyncedContent: Boolean
        get() = timedContent() != null

    internal fun preferredLyricsContent(): String? =
        timedContent()
            ?: plainLyrics?.takeIf { it.isNotBlank() }
            ?: syncedLyrics?.takeIf { it.isNotBlank() }
}
