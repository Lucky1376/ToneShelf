package org.toneshelf.presentation.viewmodel

import androidx.annotation.StringRes
import org.toneshelf.data.model.Lyrics
import org.toneshelf.data.repository.LyricsSearchResult
import kotlinx.collections.immutable.ImmutableList

sealed interface LyricsSearchUiState {
    object Idle : LyricsSearchUiState
    object Loading : LyricsSearchUiState
    data class PickResult(val query: String, val results: ImmutableList<LyricsSearchResult>, val isSearching: Boolean = false) : LyricsSearchUiState
    data class Success(val lyrics: Lyrics) : LyricsSearchUiState
    data class NotFound(val syncedOnly: Boolean = false) : LyricsSearchUiState
    data class Error(
        @StringRes val messageRes: Int,
        val httpStatusCode: Int? = null,
    ) : LyricsSearchUiState
}
