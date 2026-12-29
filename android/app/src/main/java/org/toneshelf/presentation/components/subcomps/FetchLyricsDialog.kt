package org.toneshelf.presentation.components.subcomps

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import org.toneshelf.R
import org.toneshelf.data.model.Song
import org.toneshelf.data.repository.LyricsSearchResult
import org.toneshelf.presentation.viewmodel.LyricsSearchUiState
import org.toneshelf.utils.shapes.RoundedStarShape

@Composable
fun FetchLyricsDialog(
    uiState: LyricsSearchUiState,
    currentSong: Song?,
    defaultWrite: Boolean,
    onConfirm: (Boolean, Boolean) -> Unit,
    onPickResult: (LyricsSearchResult, Boolean) -> Unit,
    onManualSearch: (String, String?) -> Unit,
    onDismiss: () -> Unit,
    onImport: (Boolean) -> Unit
) {
    if (uiState is LyricsSearchUiState.Success) return

    val context = LocalContext.current
    val preferences = remember(context) { context.getSharedPreferences("lyrics_search", 0) }
    var forcePickResults by rememberSaveable { mutableStateOf(preferences.getBoolean("pick_results", false)) }
    val local = (currentSong?.id?.toLongOrNull() ?: -1L) > 0L
    var writeToFile by rememberSaveable(currentSong?.id, defaultWrite) { mutableStateOf(local && defaultWrite) }

    var editingSearch by rememberSaveable(currentSong?.id) { mutableStateOf(false) }
    var searchTitle by rememberSaveable(currentSong?.id) { mutableStateOf(currentSong?.title.orEmpty()) }
    var searchArtist by rememberSaveable(currentSong?.id) {
        mutableStateOf(currentSong?.displayArtist?.takeUnless { it.equals("<unknown>", ignoreCase = true) }.orEmpty())
    }

    Dialog(
        onDismissRequest = { if (editingSearch) editingSearch = false else onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .padding(24.dp)
                .fillMaxWidth(),
            shape = RoundedCornerShape(32.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (editingSearch) {
                    LyricsSearchForm(
                        title = searchTitle,
                        artist = searchArtist,
                        onTitleChange = { searchTitle = it },
                        onArtistChange = { searchArtist = it },
                        onSearch = {
                            editingSearch = false
                            onManualSearch(searchTitle.trim(), searchArtist.trim().takeIf(String::isNotBlank))
                        },
                        onBack = { editingSearch = false },
                    )
                } else when (uiState) {
                    is LyricsSearchUiState.Success -> Unit
                    LyricsSearchUiState.Idle -> {
                        Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally) {
                            IdleContent(
                                currentSong = currentSong,
                                forcePickResults = forcePickResults,
                                onToggleForcePickResults = {
                                    forcePickResults = it
                                    preferences.edit().putBoolean("pick_results", it).apply()
                                },
                                writeToFile = writeToFile,
                                onToggleWrite = if (local) { checked -> writeToFile = checked } else null,
                                onSearch = { onConfirm(forcePickResults, writeToFile) },
                                onImport = { onImport(writeToFile) },
                                onCancel = onDismiss
                            )
                        }
                    }
                    LyricsSearchUiState.Loading, is LyricsSearchUiState.PickResult -> {
                        PickResultContent(
                            matches = uiState as? LyricsSearchUiState.PickResult,
                            onPickResult = { onPickResult(it, writeToFile) },
                            onEditSearch = { editingSearch = true },
                            onCancel = onDismiss
                        )
                    }
                    is LyricsSearchUiState.NotFound -> {
                        NoLyricsMatches(
                            title = stringResource(
                                if (uiState.syncedOnly) R.string.toneshelf_synced_lyrics_not_found
                                else R.string.lyrics_not_found
                            ),
                            onEditSearch = { editingSearch = true },
                            onCancel = onDismiss,
                        )
                    }
                    is LyricsSearchUiState.Error -> {
                        val httpStatusCode = uiState.httpStatusCode
                        val message = if (httpStatusCode == null) {
                            stringResource(uiState.messageRes)
                        } else {
                            stringResource(uiState.messageRes, httpStatusCode)
                        }
                        ErrorContent(message = message, onDismiss = onDismiss)
                    }
                }
            }
        }
    }
}

@Composable
private fun IdleContent(
    currentSong: Song?,
    forcePickResults: Boolean,
    onToggleForcePickResults: (Boolean) -> Unit,
    writeToFile: Boolean,
    onToggleWrite: ((Boolean) -> Unit)?,
    onSearch: () -> Unit,
    onImport: () -> Unit,
    onCancel: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(46.dp)
            .clip(RoundedStarShape(
                sides = 8,
                curve = 0.1,
                rotation = 0f,
            ))
            .background(MaterialTheme.colorScheme.secondaryContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.MusicNote,
            contentDescription = null,
            modifier = Modifier.size(26.dp),
            tint = MaterialTheme.colorScheme.onSecondaryContainer
        )
    }

    Spacer(modifier = Modifier.height(10.dp))

    if (currentSong != null) {
        Text(
            text = currentSong.title,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = currentSong.displayArtist,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center
        )
    } else {
        Text(
            text = stringResource(R.string.lyrics_not_found),
            style = MaterialTheme.typography.headlineSmall,
            textAlign = TextAlign.Center
        )
    }

    Spacer(modifier = Modifier.height(12.dp))

    Text(
        text = stringResource(R.string.search_lyrics_online_prompt),
        style = MaterialTheme.typography.bodyMedium,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Spacer(modifier = Modifier.height(14.dp))

    org.toneshelf.presentation.screens.SwitchSettingItem(
        title = stringResource(R.string.fetch_lyrics_show_options_title),
        subtitle = stringResource(R.string.ts_choose_match),
        checked = forcePickResults,
        onCheckedChange = onToggleForcePickResults,
        modifier = Modifier.clickable { onToggleForcePickResults(!forcePickResults) }
    )
    Spacer(Modifier.height(6.dp))
    if (onToggleWrite != null) {
        org.toneshelf.presentation.screens.SwitchSettingItem(
            title = stringResource(R.string.ts_write_file),
            subtitle = stringResource(R.string.ts_keep_app).takeUnless { writeToFile }.orEmpty(),
            checked = writeToFile,
            onCheckedChange = onToggleWrite,
            modifier = Modifier.clickable { onToggleWrite(!writeToFile) }
        )
    } else {
        Text(stringResource(R.string.ts_keep_app), style = MaterialTheme.typography.bodyMedium)
    }
    Spacer(modifier = Modifier.height(16.dp))

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Button(
            onClick = onSearch,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = CircleShape
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.search), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }

        Button(
            onClick = onImport,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(12.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = MaterialTheme.colorScheme.secondary,
                contentColor = MaterialTheme.colorScheme.onSecondary
            )
        ) {
            Icon(Icons.Rounded.CloudUpload, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(modifier = Modifier.width(8.dp))
            Text(stringResource(R.string.import_file))
        }

        TextButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth().height(52.dp),
            shape = RoundedCornerShape(18.dp)
        ) {
            Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun PickResultContent(
    matches: LyricsSearchUiState.PickResult?,
    onPickResult: (LyricsSearchResult) -> Unit,
    onEditSearch: () -> Unit,
    onCancel: () -> Unit
) {
    val results = matches?.results.orEmpty()
    Column(Modifier.fillMaxWidth().height(430.dp)) {
        Text(
            text = if (matches == null) stringResource(R.string.searching_lyrics)
                else stringResource(R.string.found_n_matches_format).format(results.size),
            style = MaterialTheme.typography.headlineSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        Box(Modifier.fillMaxWidth().height(20.dp), contentAlignment = Alignment.Center) {
            if (matches?.isSearching != false) LinearProgressIndicator(Modifier.fillMaxWidth())
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(bottom = 8.dp)
        ) {
            items(results, key = { "${it.provider.name}:${it.record.id}:${it.rawLyrics.hashCode()}" }) { result ->
                ResultItemCard(result = result, onClick = { onPickResult(result) })
            }

        }

        if (matches != null) {
            EditLyricsSearchButton(onEditSearch)
        }

        TextButton(
            onClick = onCancel,
            modifier = Modifier.fillMaxWidth(),
            colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.onSurfaceVariant)
        ) {
            Text(stringResource(R.string.cancel), maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun ResultItemCard(
    result: LyricsSearchResult,
    onClick: () -> Unit
) {
    val hasSyncedLyrics = result.hasSyncedLyrics
    val hasWordTiming = result.lyrics.synced?.any { !it.words.isNullOrEmpty() } == true
    
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(
                        if (hasSyncedLyrics) MaterialTheme.colorScheme.primaryContainer
                        else MaterialTheme.colorScheme.surfaceVariant
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.MusicNote,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp),
                    tint = if (hasSyncedLyrics) MaterialTheme.colorScheme.onPrimaryContainer
                           else MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = result.provider.label,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        text = result.record.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.weight(1f, fill = false),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (hasSyncedLyrics || hasWordTiming) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ) {
                            Text(
                                text = stringResource(if (hasWordTiming) R.string.toneshelf_lyrics_word_timing else R.string.lyrics_synced_badge),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                Text(
                    text = stringResource(
                        R.string.presentation_batch_g_list_song_artist_album,
                        result.record.artistName,
                        result.record.albumName
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun NoLyricsMatches(title: String, onEditSearch: () -> Unit, onCancel: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Icon(
                imageVector = Icons.Rounded.SearchOff,
                contentDescription = null,
                modifier = Modifier.padding(12.dp).size(28.dp),
                tint = MaterialTheme.colorScheme.onSecondaryContainer,
            )
        }
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        EditLyricsSearchButton(onEditSearch)
        TextButton(onClick = onCancel) { Text(stringResource(R.string.cancel)) }
    }
}

@Composable
private fun EditLyricsSearchButton(onClick: () -> Unit) {
    FilledTonalButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
    ) {
        Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(stringResource(R.string.toneshelf_edit_lyrics_search), textAlign = TextAlign.Center)
    }
}

@Composable
private fun LyricsSearchForm(
    title: String,
    artist: String,
    onTitleChange: (String) -> Unit,
    onArtistChange: (String) -> Unit,
    onSearch: () -> Unit,
    onBack: () -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(4.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            text = stringResource(R.string.toneshelf_lyrics_search_parameters),
            style = MaterialTheme.typography.headlineSmall,
        )
        OutlinedTextField(
            value = title,
            onValueChange = onTitleChange,
            label = { Text(stringResource(R.string.song_field_title)) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            singleLine = true,
        )
        OutlinedTextField(
            value = artist,
            onValueChange = onArtistChange,
            label = { Text(stringResource(R.string.song_field_artist_optional)) },
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(16.dp),
            singleLine = true,
        )
        Button(
            onClick = onSearch,
            enabled = title.isNotBlank(),
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Icon(Icons.Rounded.Search, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.search))
        }
        TextButton(onClick = onBack, modifier = Modifier.align(Alignment.CenterHorizontally)) {
            Text(stringResource(R.string.auth_cd_back))
        }
    }
}

@Composable
private fun ErrorContent(
    message: String,
    onDismiss: () -> Unit
) {
    Box(
        modifier = Modifier
            .size(72.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(MaterialTheme.colorScheme.errorContainer),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.ErrorOutline,
            contentDescription = null,
            modifier = Modifier.size(36.dp),
            tint = MaterialTheme.colorScheme.onErrorContainer
        )
    }

    Spacer(modifier = Modifier.height(24.dp))

    Text(
        text = stringResource(R.string.error),
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.error
    )

    Spacer(modifier = Modifier.height(8.dp))

    Text(
        text = message,
        style = MaterialTheme.typography.bodyLarge,
        textAlign = TextAlign.Center,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )

    Spacer(modifier = Modifier.height(32.dp))

    Button(
        onClick = onDismiss,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = MaterialTheme.colorScheme.error,
            contentColor = MaterialTheme.colorScheme.onError
        ),
        shape = RoundedCornerShape(18.dp)
    ) {
        Text(stringResource(R.string.ok), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
