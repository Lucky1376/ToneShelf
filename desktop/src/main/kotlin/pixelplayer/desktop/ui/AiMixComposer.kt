package pixelplayer.desktop.ui

import androidx.compose.ui.semantics.Role
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.LayoutDirection
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.artistCredits
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.online.AiPlaylist
import pixelplayer.desktop.online.AiProvider
import pixelplayer.desktop.online.AiSettings

private enum class ComposerPage { Request, Refine, Preview }

private enum class MixEnergy(val label: String, val prompt: String) {
    Automatic("Авто", ""),
    Calm("Спокойная", "Подбери спокойные треки, ориентир около 85 BPM."),
    Steady("Умеренная", "Подбери треки с умеренной энергией, ориентир около 120 BPM."),
    Energetic("Энергичная", "Подбери энергичные треки, ориентир около 165 BPM."),
}

@Composable
internal fun AiDailyMixDialog(state: PlayerState, model: PlayerModel, providers: List<AiProvider>, dismiss: () -> Unit) =
    AiMixComposer(state, model, daily = true, providers = providers, dismiss = dismiss)

@Composable
internal fun AiPlaylistDialog(state: PlayerState, model: PlayerModel, dismiss: () -> Unit) =
    AiMixComposer(state, model, daily = false, providers = AiProvider.entries, dismiss = dismiss)

@Composable
private fun AiMixComposer(
    state: PlayerState, model: PlayerModel, daily: Boolean, providers: List<AiProvider>, dismiss: () -> Unit,
) {
    var provider by remember(providers) {
        mutableStateOf(state.aiSettings.provider.takeIf { it in providers && state.aiSettings.connection.configured }
            ?: providers.firstOrNull { state.aiSettings.connections[it]?.configured == true } ?: providers.first())
    }
    var page by remember { mutableStateOf(ComposerPage.Request) }
    var request by remember { mutableStateOf("") }
    var limit by remember { mutableStateOf<Int?>(null) }
    var energy by remember { mutableStateOf(MixEnergy.Automatic) }
    var preview by remember { mutableStateOf<AiPlaylist?>(null) }
    var generatedFor by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var savedName by remember { mutableStateOf<String?>(null) }
    var working by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var completedRequests by remember { mutableIntStateOf(0) }
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    val settings = state.aiSettings.copy(provider = provider)
    val catalogSize = remember(daily, state.tracks, state.serverTracks, state.serverKind) {
        if (daily) state.dailyMixCatalog.tracks.size else state.aiCatalog.size
    }
    val allowed = settings.connection.configured && catalogSize > 0
    val title = tr(if (daily) "Микс дня от ИИ" else "Плейлист от ИИ")
    val motion = LocalPixelMotion.current
    val colors = MaterialTheme.colorScheme
    val palette = neuralMixPalette()
    val stage = remember { NeuralMixStage() }
    val suggestions = remember(state.tracks, state.recentTracks) { playlistSuggestions(state) }
    val cancel = { if (!saving) dismiss() }
    fun returnToRequest() {
        focus.clearFocus()
        error = null
        page = ComposerPage.Request
    }
    val generate = {
        if (allowed && !working) {
            focus.clearFocus()
            val displayRequest = if (daily) title else request.trim().ifEmpty { tr("Подбери плейлист из медиатеки") }
            val wish = listOf(displayRequest, energy.prompt.takeIf(String::isNotBlank)?.let { tr(it) })
                .filterNotNull().joinToString("\n")
            working = true
            completedRequests = 0
            savedName = null
            error = null
            scope.launch {
                try {
                    val result = if (daily) {
                        AiPlaylist(title, model.previewAiDailyMix(provider) { completedRequests = it })
                    } else model.generateAiPlaylist(provider, wish, limit) { completedRequests = it }
                    check(result.tracks.isNotEmpty()) { tr("ИИ не нашёл подходящих треков.") }
                    preview = result
                    generatedFor = displayRequest
                    name = result.name
                    page = ComposerPage.Preview
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    error = e.message ?: tr("Не удалось выполнить запрос к ИИ.")
                } finally {
                    working = false
                }
            }
        }
        Unit
    }

    Dialog(onDismissRequest = {
        if (page == ComposerPage.Request) cancel() else if (!saving) returnToRequest()
    }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        pixelplayer.desktop.ui.MenuPresence()
        BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Box(Modifier.matchParentSize().clickable(interactionSource = null, indication = null, onClick = cancel))
            val expanded = working || page == ComposerPage.Preview
            val availableWidth = (maxWidth - 32.dp).coerceAtLeast(1.dp)
            val availableHeight = (maxHeight - 48.dp).coerceAtLeast(1.dp)
            val width by animateDpAsState(availableWidth.coerceAtMost(if (expanded) 748.dp else 616.dp),
                spatialMotion(motion), label = "Mix card width")
            val height by animateDpAsState(availableHeight.coerceAtMost(when {
                page == ComposerPage.Preview -> 824.dp
                page == ComposerPage.Refine -> 530.dp
                daily -> 500.dp
                else -> 832.dp
            }), spatialMotion(motion), label = "Mix card height")
            Surface(
                Modifier.width(width.coerceIn(1.dp, availableWidth)).height(height.coerceIn(1.dp, availableHeight)),
                shape = RoundedCornerShape(32.dp), color = colors.surface, shadowElevation = 12.dp,
            ) {
                Box {
                    NeuralMixAtmosphere(Modifier.matchParentSize(), animated = motion, strength = .75f)
                    if (page == ComposerPage.Request) NeuralMixThinking(stage, Modifier.matchParentSize(), active = working)
                    Column(Modifier.fillMaxSize()) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (page == ComposerPage.Request) NeuralMixEmblem()
                            else ToolIcon(Glyph.Back, tr("Назад"), Modifier.size(40.dp).background(palette.panel, CircleShape),
                                enabled = !saving, onClick = ::returnToRequest)
                            Text(if (page == ComposerPage.Refine) tr("Уточните микс") else title,
                                Modifier.weight(1f).semantics { heading() }, style = MaterialTheme.typography.titleMedium,
                                fontFamily = PixelInterfaceFont)
                            ToolIcon(Glyph.Close, tr("Закрыть микс"), Modifier.size(40.dp).background(palette.panel, CircleShape),
                                enabled = !saving, onClick = cancel)
                        }
                        AnimatedContent(page, Modifier.weight(1f), transitionSpec = { routeEnter(motion) togetherWith routeExit(motion) },
                            label = "Mix composer page") { current ->
                            when (current) {
                                ComposerPage.Request -> MixRequestPage(
                                    daily, request, working, completedRequests, stage, settings, providers, catalogSize,
                                    limit, energy, suggestions, allowed, error, generate,
                                    onProvider = { provider = it; error = null },
                                    onRequest = { request = it.take(2_000); error = null },
                                    onRefine = { focus.clearFocus(); page = ComposerPage.Refine },
                                )
                                ComposerPage.Refine -> MixRefinePage(request, limit, energy,
                                    { limit = it }, { energy = it }, ::returnToRequest)
                                ComposerPage.Preview -> preview?.let { result ->
                                    MixPreviewPage(result, generatedFor, daily, limit, name, savedName, saving, error, model,
                                        onName = { name = it.take(200); error = null }, onEdit = ::returnToRequest,
                                        onSave = {
                                            focus.clearFocus()
                                            saving = true
                                            error = null
                                            scope.launch {
                                                try {
                                                    val playlistName = name.trim()
                                                    model.saveAiPlaylist(playlistName, result.tracks)
                                                    savedName = playlistName
                                                } catch (e: CancellationException) {
                                                    throw e
                                                } catch (e: Exception) {
                                                    error = e.message ?: tr("Не удалось сохранить плейлист.")
                                                } finally {
                                                    saving = false
                                                }
                                            }
                                        },
                                        onPrimary = {
                                            if (daily) {
                                                try { model.useAiDailyMix(result.tracks); dismiss() }
                                                catch (e: IllegalStateException) { error = e.message }
                                            } else {
                                                model.playCollection(result.tracks)
                                                dismiss()
                                            }
                                        })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun MixRequestPage(
    daily: Boolean, request: String, working: Boolean, completedRequests: Int, stage: NeuralMixStage,
    settings: AiSettings, providers: List<AiProvider>, catalogSize: Int, limit: Int?, energy: MixEnergy,
    suggestions: List<List<MixSuggestion>>, allowed: Boolean, error: String?, onSend: () -> Unit,
    onProvider: (AiProvider) -> Unit, onRequest: (String) -> Unit, onRefine: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val title = tr(if (daily) "Микс дня от ИИ" else "Что хотите послушать?")
    val status = when {
        working -> tr("Подбираем…")
        daily -> tr("Оцените изменения, прежде чем применить их сегодня")
        else -> tr("Создайте микс из своей медиатеки")
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Spacer(Modifier.fillMaxWidth().height(128.dp).neuralMixStage(stage))
        Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text(title, Modifier.semantics { heading() }, style = MaterialTheme.typography.headlineMedium,
                fontFamily = PixelInterfaceFont, textAlign = TextAlign.Center)
            Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant, textAlign = TextAlign.Center)
            if (working && completedRequests > 0) Text(tr("Запросов выполнено: {0}", completedRequests),
                style = MaterialTheme.typography.labelSmall, color = colors.onSurfaceVariant)
        }
        MixParameters(settings, providers, catalogSize, limit, daily, !working, onProvider)
        if (!settings.connection.configured) {
            Text(tr("Укажи адрес, токен и модель в настройках ИИ."), color = colors.onSurfaceVariant)
        }
        if (daily) {
            if (!working) NeuralMixButton(onSend, Modifier.fillMaxWidth(), enabled = allowed) {
                Text(tr("Составить микс"), fontFamily = PixelInterfaceFont)
            }
        } else {
            val interaction = remember { MutableInteractionSource() }
            val pressed by interaction.collectIsPressedAsState()
            val inner by animateDpAsState(if (pressed || working) 34.dp else 8.dp, spatialMotion(motion), label = "Mix send inner")
            val outer by animateDpAsState(if (pressed || working) 34.dp else 26.dp, spatialMotion(motion), label = "Mix send outer")
            val fontSize = when (request.length) { in 0..28 -> 27.sp; in 29..85 -> 23.sp; else -> 18.sp }
            val style = MaterialTheme.typography.titleMedium.copy(fontFamily = PixelInterfaceFont,
                fontSize = fontSize, lineHeight = fontSize * 1.2f)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextField(request, onRequest, Modifier.weight(1f).heightIn(min = 112.dp),
                    placeholder = { Text(tr("Исполнитель, жанр, настроение или занятие"), style = style) },
                    textStyle = style, maxLines = 5, enabled = !working,
                    shape = RoundedCornerShape(topStart = 26.dp, bottomStart = 26.dp, topEnd = 8.dp, bottomEnd = 8.dp),
                    colors = mixFieldColors())
                NeuralMixButton(onSend, Modifier.width(68.dp).fillMaxHeight(), enabled = allowed && !working,
                    busy = working, interactionSource = interaction,
                    shape = RoundedCornerShape(topStart = inner.coerceAtLeast(0.dp), bottomStart = inner.coerceAtLeast(0.dp),
                        topEnd = outer.coerceAtLeast(0.dp), bottomEnd = outer.coerceAtLeast(0.dp)),
                    contentPadding = PaddingValues(0.dp)) {
                    val label = tr(if (working) "Подбираем…" else "Предпросмотр микса")
                    val tint = androidx.compose.material3.LocalContentColor.current
                    if (working) MixWaveform(Modifier.size(28.dp), tint)
                    else PixelIcon(if (LocalLayoutDirection.current == LayoutDirection.Rtl) Glyph.Back else Glyph.Forward, label,
                        Modifier.size(28.dp))
                }
            }
            suggestions.forEach { row ->
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { item ->
                        val selected = request == item.label
                        Surface(onClick = { onRequest(item.label) }, enabled = !working, shape = CircleShape,
                            color = if (selected) colors.secondaryContainer else colors.surfaceContainer) {
                            Row(Modifier.height(48.dp).padding(start = 6.dp, end = 16.dp),
                                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                val polygon = when (item.glyph) {
                                    Glyph.Music -> MaterialShapes.PuffyDiamond
                                    Glyph.Timer -> MaterialShapes.Circle
                                    else -> MaterialShapes.Cookie4Sided
                                }
                                Box(Modifier.size(36.dp).clip(remember(polygon) { MixPolygonShape(polygon) })
                                    .background(if (selected) colors.secondary else colors.surfaceContainerHighest),
                                    contentAlignment = Alignment.Center) {
                                    PixelIcon(item.glyph, null, Modifier.size(20.dp),
                                        if (selected) colors.onSecondary else colors.onSurfaceVariant)
                                }
                                Text(item.label, style = MaterialTheme.typography.labelLarge, maxLines = 1)
                            }
                        }
                    }
                }
            }
            val refine = remember { MutableInteractionSource() }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(26.dp)).background(colors.surfaceContainerHigh)
                .tonalStateLayer(refine)
                .clickable(enabled = !working, interactionSource = refine, indication = null, role = Role.Button, onClick = onRefine)
                .padding(horizontal = 14.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(44.dp).clip(remember { MixPolygonShape(MaterialShapes.Cookie4Sided) })
                    .background(colors.tertiaryContainer), contentAlignment = Alignment.Center) {
                    PixelIcon(Glyph.Settings, null, Modifier.size(22.dp), colors.onTertiaryContainer)
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("Уточните микс"), style = MaterialTheme.typography.titleMedium, fontFamily = PixelInterfaceFont)
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        MixValue(Glyph.Playlist, mixLength(limit))
                        MixValue(Glyph.Stats, tr(energy.label))
                    }
                }
                PixelIcon(Glyph.Forward, null, Modifier.size(22.dp))
            }
        }
        error?.let { Text(it, color = colors.error) }
    }
}

private data class MixSuggestion(val label: String, val glyph: Glyph)

private fun playlistSuggestions(state: PlayerState): List<List<MixSuggestion>> {
    val artists = (state.recentTracks + state.tracks).asSequence().flatMap { it.artistCredits().asSequence() }
        .filter(String::isNotBlank).distinct().take(3).map { MixSuggestion(it, Glyph.Music) }.toList()
    val genres = state.tracks.asSequence().map(Track::genre).filter(String::isNotBlank).distinct().take(3)
        .map { MixSuggestion(it, Glyph.Music) }.toList()
    val moods = listOf("Бодрое утро", "Музыка для учёбы", "Музыка для тренировки",
        "Хорошее настроение", "Спокойный вечер", "Вечеринка").map { MixSuggestion(tr(it), Glyph.Headphones) }
    return (artists + genres + moods).distinctBy(MixSuggestion::label).take(9).chunked(3)
}

@Composable
private fun MixParameters(
    settings: AiSettings, providers: List<AiProvider>, catalogSize: Int, limit: Int?, daily: Boolean, enabled: Boolean,
    onProvider: (AiProvider) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val requested = if (settings.economy) minOf(settings.sampleSize, catalogSize) else catalogSize
    Surface(color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer, shape = RoundedCornerShape(20.dp)) {
        Column(Modifier.fillMaxWidth().padding(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(17.dp)).clickable { expanded = !expanded }.padding(12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(tr("Параметры запроса"), style = MaterialTheme.typography.titleSmall)
                    Text(listOf(settings.connection.model.ifBlank { settings.provider.label },
                        tr(if (settings.webSearch) "Веб-поиск" else "Медиатека"), mixLength(if (daily) 30 else limit)).joinToString(" · "),
                        style = MaterialTheme.typography.bodyMedium)
                }
                PixelIcon(if (expanded) Glyph.Back else Glyph.Forward, null, Modifier.size(18.dp))
            }
            AnimatedVisibility(expanded, enter = routeEnter(motion), exit = routeExit(motion)) {
                Column(Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                    AiProviderOptions(settings.provider, enabled = enabled, choices = providers, select = onProvider)
                    if (settings.connection.configured) {
                        Text(tr("{0} треков → {1}", requested, settings.connection.url), style = MaterialTheme.typography.bodySmall)
                        Text(tr("Твой запрос и системный промпт. Для трека — временный ID, название, исполнитель и жанр."),
                            style = MaterialTheme.typography.bodySmall)
                        if (settings.extendedMetadata) Text(tr("Дополнительно — альбом, исполнитель альбома, год, композитор, длительность и номера диска и трека."),
                            style = MaterialTheme.typography.bodySmall)
                        if (settings.sendsLyrics) Text(tr("При наличии — до 2400 символов текста на трек из тегов или базы плеера."),
                            style = MaterialTheme.typography.bodySmall)
                        if (settings.webSearch) Text(tr("Модель может использовать названия и имена исполнителей при веб-поиске."),
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

private fun mixLength(limit: Int?) = limit?.let { tr("До {0}", it) } ?: tr("Авто")

@Composable
private fun MixValue(glyph: Glyph, name: String) {
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.secondaryContainer) {
        Row(Modifier.padding(horizontal = 9.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp),
            verticalAlignment = Alignment.CenterVertically) {
            PixelIcon(glyph, null, Modifier.size(14.dp))
            Text(name, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun MixRefinePage(
    request: String, limit: Int?, energy: MixEnergy, onLimit: (Int?) -> Unit,
    onEnergy: (MixEnergy) -> Unit, done: () -> Unit,
) {
    Column(Modifier.fillMaxSize().padding(horizontal = 20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(16.dp)) {
            Text(request.ifBlank { tr("Что хотите послушать?") }, style = MaterialTheme.typography.headlineSmall,
                fontFamily = PixelInterfaceFont)
            SettingsCard(tr("Длина плейлиста")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(null, 15, 25, 50, 100).forEach { count ->
                        NeuralMixChoice(mixLength(count), limit == count, true) { onLimit(count) }
                    }
                }
            }
            SettingsCard(tr("Энергия")) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    MixEnergy.entries.forEach { choice ->
                        NeuralMixChoice(tr(choice.label), energy == choice, true) { onEnergy(choice) }
                    }
                }
            }
            Text(tr("«Авто» следует вашему запросу. Выбор энергии добавляет условие — подходящих треков может оказаться меньше."),
                style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        NeuralMixButton(done, Modifier.fillMaxWidth().padding(bottom = 14.dp)) { Text(tr("Готово")) }
    }
}

@Composable
private fun MixPreviewPage(
    preview: AiPlaylist, request: String, daily: Boolean, limit: Int?, name: String, saved: String?, saving: Boolean,
    error: String?, model: PlayerModel, onName: (String) -> Unit, onEdit: () -> Unit, onSave: () -> Unit, onPrimary: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val links = LocalUriHandler.current
    Box(Modifier.fillMaxSize()) {
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 104.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)) {
            item("summary") {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(request, style = MaterialTheme.typography.headlineMedium, fontFamily = PixelInterfaceFont)
                    Surface(color = colors.tertiaryContainer, shape = RoundedCornerShape(16.dp)) {
                        Text(tr("Треков · {0} · {1} мин", preview.tracks.size, preview.tracks.sumOf(Track::durationMs) / 60_000),
                            Modifier.padding(horizontal = 16.dp, vertical = 10.dp), style = MaterialTheme.typography.labelLarge)
                    }
                    if (limit != null && preview.tracks.size < limit) {
                        Text(tr("Подходящих треков меньше, чем запрошено."), style = MaterialTheme.typography.bodySmall)
                    }
                    if (!daily && saved == null) {
                        TextField(name, onName, Modifier.fillMaxWidth(), enabled = !saving, singleLine = true,
                            shape = RoundedCornerShape(28.dp), colors = mixFieldColors(),
                            label = { Text(tr("Название плейлиста")) })
                    }
                    saved?.let { Text(tr("Сохранено как «{0}»", it), color = colors.primary) }
                    error?.let { Text(it, color = colors.error) }
                }
            }
            itemsIndexed(preview.tracks, key = { index, track -> track.path + "#" + index }) { index, track ->
                val top = if (index == 0) 24.dp else 8.dp
                val bottom = if (index == preview.tracks.lastIndex) 24.dp else 8.dp
                Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(top, top, bottom, bottom))
                    .background(colors.surfaceContainer).padding(10.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Cover(rememberArtwork(model, track, size = ArtworkSize.THUMBNAIL), Modifier.size(52.dp),
                        RoundedCornerShape(14.dp), track)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(track.displayTitle(), style = MaterialTheme.typography.bodyLarge, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(track.artist, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (preview.sources.isNotEmpty()) item("sources") {
                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                    Text(tr("Источники веб-поиска"), style = MaterialTheme.typography.titleSmall)
                    preview.sources.forEach { source ->
                        TextButton(onClick = { runCatching { links.openUri(source) } }) {
                            Text(source, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        Row(Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Surface(Modifier.weight(1f).height(64.dp), shape = CircleShape, color = colors.secondaryContainer, shadowElevation = 6.dp) {
                Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ToolIcon(Glyph.Edit, tr("Изменить запрос"), Modifier.size(48.dp)
                        .background(colors.onSecondaryContainer.copy(alpha = .10f), CircleShape),
                        enabled = !saving, onClick = onEdit)
                    if (!daily) Button(onSave, Modifier.weight(1f).fillMaxHeight(), enabled = name.isNotBlank() && saved == null && !saving) {
                        PixelIcon(if (saved == null) Glyph.PlaylistAdd else Glyph.Check, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(tr(when { saved != null -> "Сохранено"; saving -> "Сохранение…"; else -> "Сохранить плейлист" }))
                    } else Text(tr("Изменить запрос"), Modifier.weight(1f).clickable(onClick = onEdit))
                }
            }
            NeuralMixButton(onPrimary, Modifier.size(80.dp), enabled = !saving, shape = RoundedCornerShape(20.dp),
                contentPadding = PaddingValues(0.dp)) {
                PixelIcon(if (daily) Glyph.Check else Glyph.Play, tr(if (daily) "Использовать сегодня" else "Воспроизвести"), Modifier.size(32.dp))
            }
        }
    }
}

@Composable
private fun mixFieldColors() = TextFieldDefaults.colors(
    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    disabledContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
    disabledIndicatorColor = Color.Transparent,
)
