package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LinearWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.online.LyricsSearchResult
import pixelplayer.desktop.online.LyricsProvider

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LyricsSearchDialog(
    model: PlayerModel, track: Track, synchronizedOnly: Boolean = false, onDismiss: () -> Unit,
) = key(track.path, synchronizedOnly) {
    val scope = rememberCoroutineScope()
    val matchesScroll = rememberLazyListState()
    var title by remember { mutableStateOf(track.title) }
    var artist by remember { mutableStateOf(track.artist) }
    var results by remember { mutableStateOf<List<LyricsSearchResult>?>(null) }
    var selected by remember { mutableStateOf<LyricsSearchResult?>(null) }
    var synced by remember { mutableStateOf(false) }
    var embed by remember { mutableStateOf(false) }
    var canEmbed by remember { mutableStateOf(false) }
    var fileWriteRestriction by remember { mutableStateOf<String?>(null) }
    var searching by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var pending by remember { mutableStateOf(emptySet<LyricsProvider>()) }
    var responses by remember { mutableStateOf(emptyMap<LyricsProvider, String>()) }
    var providerCount by remember { mutableStateOf(0) }
    var searchNumber by remember { mutableStateOf(0) }
    var sourcesExpanded by remember { mutableStateOf(false) }
    val text = if (synced) selected?.synced else selected?.plain

    LaunchedEffect(model, track.path) {
        val restriction = model.lyricsFileWriteRestriction(track)
        canEmbed = restriction == null
        fileWriteRestriction = restriction
    }

    fun select(result: LyricsSearchResult) {
        selected = result
        synced = result.synced != null
    }

    fun search() {
        if (title.isBlank() || searching || saving) return
        pending = model.activeLyricsProviders()
        if (pending.isEmpty()) {
            error = tr("Включи хотя бы один источник текстов в настройках.")
            return
        }
        providerCount = pending.size
        searchNumber++
        sourcesExpanded = false
        responses = emptyMap()
        searching = true
        error = null
        selected = null
        matchesScroll.requestScrollToItem(0)
        results = null
        scope.launch {
            try {
                model.searchLyrics(title, artist) { provider, matches, failure ->
                    val visible = if (synchronizedOnly) matches.filter { it.synced != null } else matches
                    pending = pending - provider
                    responses = responses + (provider to (failure ?: tr("Результатов: {0}", visible.size)))
                    val previous = results.orEmpty()
                    val matchesByQuality = (previous + visible).distinctBy { it.provider to it.id }
                        .sortedByDescending(LyricsSearchResult::hasWordTiming)
                    if (previous.firstOrNull() != matchesByQuality.firstOrNull() &&
                        !matchesScroll.isScrollInProgress && matchesScroll.firstVisibleItemIndex == 0 &&
                        matchesScroll.firstVisibleItemScrollOffset == 0
                    ) {
                        matchesScroll.requestScrollToItem(0)
                    }
                    results = matchesByQuality
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = e.message ?: tr("Не удалось выполнить поиск.")
            } finally {
                searching = false
            }
        }
    }

    LaunchedEffect(synchronizedOnly) { if (synchronizedOnly) search() }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        shape = LargeCorner,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        title = {
            pixelplayer.desktop.ui.MenuPresence()
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                    Box(Modifier.size(42.dp), contentAlignment = Alignment.Center) {
                        PixelIcon(Glyph.Lyrics, null, tint = MaterialTheme.colorScheme.onPrimaryContainer)
                    }
                }
                Text(tr("Поиск текста песни"), style = MaterialTheme.typography.headlineSmall)
            }
        },
        text = {
            Column(
                Modifier.fillMaxWidth().verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    Modifier.fillMaxWidth().onPreviewKeyEvent { event ->
                        if (event.key == Key.Enter && event.type == KeyEventType.KeyDown) {
                            search()
                            true
                        } else false
                    },
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    SettingsField(
                        value = title,
                        edit = { title = it },
                        modifier = Modifier.weight(1f),
                        label = tr("Название"),
                        enabled = !searching && !saving,
                    )
                    SettingsField(
                        value = artist,
                        edit = { artist = it },
                        modifier = Modifier.weight(1f),
                        label = tr("Исполнитель"),
                        enabled = !searching && !saving,
                    )
                }
                Button(onClick = ::search, enabled = title.isNotBlank() && !searching && !saving) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                        PixelIcon(Glyph.Search, null, Modifier.size(18.dp))
                        Text(tr("Найти"))
                    }
                }
                key(searchNumber) {
                    if (providerCount > 0) {
                        val done = providerCount - pending.size
                        val progress by animateFloatAsState(
                            targetValue = done.toFloat() / providerCount,
                            animationSpec = tween(420, easing = FastOutSlowInEasing),
                            label = "lyricsSearchProgress",
                        )
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
                        ) {
                            Surface(
                                onClick = { sourcesExpanded = !sourcesExpanded },
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceContainer,
                            ) {
                                Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 7.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Text(tr("Источники: {0} из {1}", done, providerCount), Modifier.weight(1f),
                                        style = MaterialTheme.typography.labelLarge)
                                    PixelIcon(Glyph.Forward, null, Modifier.size(17.dp).rotate(if (sourcesExpanded) -90f else 90f))
                                }
                            }
                            if (searching || progress < .99f) {
                                LinearWavyProgressIndicator(
                                    progress = { progress }, modifier = Modifier.fillMaxWidth(),
                                    amplitude = { 1f }, wavelength = 24.dp, waveSpeed = if (searching) 20.dp else 0.dp,
                                )
                            }
                            if (sourcesExpanded) {
                                Column(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                                    verticalArrangement = Arrangement.spacedBy(5.dp)) {
                                    for (provider in LyricsProvider.entries) {
                                        val status = responses[provider] ?: if (provider in pending) tr("Поиск…") else continue
                                        Text("${provider.label} · $status", style = MaterialTheme.typography.bodySmall)
                                    }
                                }
                            }
                        }
                    }
                }
                if (saving) LinearProgressIndicator(Modifier.fillMaxWidth())
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                results?.let { matches ->
                    if (matches.isEmpty() && !searching) {
                        Text(tr("Совпадений нет. Попробуй изменить название или исполнителя."))
                    } else if (matches.isNotEmpty()) {
                        Text(tr("Совпадения · {0}", matches.size), style = MaterialTheme.typography.titleMedium)
                        LyricsMatches(matches, selected, !saving, matchesScroll, ::select)
                    }
                }
                selected?.let { result ->
                    Text(tr("Предпросмотр"), style = MaterialTheme.typography.titleMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = synced,
                            enabled = result.synced != null && !saving,
                            onClick = { synced = true },
                            label = { Text(if (result.hasWordTiming) tr("По словам") else tr("Синхронный")) },
                            shape = CircleShape,
                        )
                        FilterChip(
                            selected = !synced && result.plain != null,
                            enabled = result.plain != null && !saving,
                            onClick = { synced = false },
                            label = { Text(tr("Обычный")) },
                            shape = CircleShape,
                        )
                    }
                    key(result.provider, result.id, synced) {
                        val displayText = if (synced && text?.trimStart()?.startsWith('<') == true) result.plain else text
                        val preview = displayText
                            ?: if (result.instrumental) tr("Инструментальная композиция") else tr("Текст недоступен")
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.surfaceContainer,
                        ) {
                            SelectionContainer {
                                Text(
                                    preview,
                                    Modifier.fillMaxWidth().heightIn(max = 132.dp).verticalScroll(rememberScrollState()).padding(12.dp),
                                    style = MaterialTheme.typography.bodyMedium,
                                )
                            }
                        }
                    }
                    if (text != null) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !embed,
                                onClick = { embed = false },
                                enabled = !saving,
                                label = { Text(tr("В плеере")) },
                                shape = CircleShape,
                            )
                            FilterChip(
                                selected = embed,
                                onClick = { embed = true },
                                enabled = !saving && canEmbed,
                                label = { Text(tr("В аудиофайле")) },
                                shape = CircleShape,
                            )
                        }
                        fileWriteRestriction?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = text != null && !saving, onClick = {
                val chosen = text ?: return@Button
                saving = true
                error = null
                scope.launch {
                    try {
                        model.storeSearchedLyrics(track, chosen, embed)
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: tr("Не удалось сохранить текст.")
                    } finally {
                        saving = false
                    }
                }
            }) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(enabled = !saving, onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}

@Composable
private fun LyricsMatches(
    results: List<LyricsSearchResult>,
    selected: LyricsSearchResult?,
    enabled: Boolean,
    scroll: LazyListState,
    select: (LyricsSearchResult) -> Unit,
) {
    Surface(shape = RoundedCornerShape(18.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        LazyColumn(Modifier.fillMaxWidth().heightIn(max = 182.dp).padding(4.dp),
            state = scroll, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            items(results, key = { "${it.provider.name}:${it.id}" }) { result ->
                val details = listOfNotNull(
                    result.provider.label,
                    result.artist.takeIf(String::isNotBlank),
                    result.album.takeIf(String::isNotBlank),
                    result.durationMs?.let {
                        val seconds = it / 1000
                        "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
                    },
                    when {
                        result.synced != null -> null
                        result.plain != null -> tr("Обычный")
                        result.instrumental -> tr("Инструментал")
                        else -> null
                    },
                ).joinToString(" · ")
                Row(
                    Modifier.fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected == result) MaterialTheme.colorScheme.secondaryContainer
                            else MaterialTheme.colorScheme.surfaceContainer)
                        .selectable(selected == result, enabled = enabled, role = Role.RadioButton) { select(result) }
                        .padding(horizontal = 10.dp, vertical = 7.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = selected == result, enabled = enabled, onClick = null)
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                            Text(result.title, Modifier.weight(1f, fill = false),
                                style = MaterialTheme.typography.titleSmall, color = if (selected == result)
                                    MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            if (result.synced != null) {
                                val wordTiming = result.hasWordTiming
                                val colors = MaterialTheme.colorScheme
                                Surface(shape = RoundedCornerShape(50),
                                    color = if (wordTiming) colors.tertiaryContainer else colors.primaryContainer,
                                    contentColor = if (wordTiming) colors.onTertiaryContainer else colors.onPrimaryContainer) {
                                    Text(tr(if (wordTiming) "По словам" else "Синхронный"),
                                        Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                        style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (details.isNotBlank()) {
                            Text(
                                details,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
            }
        }
    }
}
