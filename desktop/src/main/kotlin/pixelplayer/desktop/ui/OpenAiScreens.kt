package pixelplayer.desktop.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.AiPlaylist
import pixelplayer.desktop.online.AiConnection
import pixelplayer.desktop.online.AiProvider
import pixelplayer.desktop.online.PlaylistPrompt
import pixelplayer.desktop.online.SavedPlaylistPrompt
import pixelplayer.desktop.online.DEFAULT_OPENAI_URL
import pixelplayer.desktop.online.aiTimeoutRange

@Composable
internal fun AiOptions(state: PlayerState, model: PlayerModel, modifier: Modifier = Modifier) {
    var draft by remember(state.aiSettings) { mutableStateOf(state.aiSettings) }
    val connection = draft.connection
    val provider = draft.provider
    var tokenEdit by remember(provider, connection.url) { mutableStateOf<String?>(null) }
    var storedToken by remember(provider, connection.url) { mutableStateOf("") }
    var tokenRevision by remember { mutableIntStateOf(0) }
    var models by remember(provider, connection.url, tokenEdit, tokenRevision) { mutableStateOf(emptyList<String>()) }
    var modelMenu by remember { mutableStateOf(false) }
    var modelQuery by remember { mutableStateOf("") }
    var newPromptName by remember { mutableStateOf("") }
    var working by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<String?>(null) }
    var failure by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(provider, connection.url, tokenRevision) {
        try {
            storedToken = model.storedAiToken(provider, connection.url).orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            failure = true
            message = e.message ?: tr("Не удалось прочитать сохранённый токен.")
        }
    }

    fun editConnection(updated: AiConnection) {
        draft = draft.copy(connections = draft.connections + (draft.provider to updated))
    }
    fun perform(action: suspend () -> Unit) {
        working = true
        message = null
        failure = false
        scope.launch {
            try {
                action()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                failure = true
                message = e.message ?: tr("Не удалось выполнить запрос к ИИ.")
            } finally {
                working = false
            }
        }
    }

    val savedMessage = tr("Настройки ИИ сохранены.")
    val canSave = !working && (draft != state.aiSettings ||
        tokenEdit?.trim()?.let { it.isNotEmpty() && it != storedToken } == true)
    val saveColors = ButtonDefaults.buttonColors(disabledContainerColor = Color.Transparent)
    LaunchedEffect(message, tokenRevision) {
        if (message == savedMessage) {
            delay(4_000)
            message = null
        }
    }

    val save: () -> Unit = {
        perform {
            model.saveAi(draft, tokenEdit.orEmpty())
            tokenEdit = null
            tokenRevision++
            message = savedMessage
        }
    }
    val scroll = rememberScrollState()
    val motion = LocalPixelMotion.current
    val bottomPadding = 16.dp
    val bottomPaddingPx = with(LocalDensity.current) { bottomPadding.roundToPx() }
    val showFloatingSave by remember(scroll, bottomPaddingPx) {
        derivedStateOf { scroll.viewportSize > 0 && scroll.maxValue - scroll.value > bottomPaddingPx }
    }
    Box(modifier.fillMaxWidth()) {
        Column(
            Modifier.fillMaxWidth().padding(bottom = 56.dp).verticalScroll(scroll).padding(bottom = bottomPadding),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SettingsCard(tr("Подключение")) {
                AiProviderOptions(provider, enabled = !working) {
                    draft = draft.copy(provider = it)
                    message = null
                }
                SettingsField(connection.url, { editConnection(connection.copy(url = it)) },
                    tr("Базовый адрес API"), enabled = !working, hint = "https://api.example.com/v1")
                if (draft.provider == AiProvider.OPENAI) {
                    TextButton(onClick = { editConnection(connection.copy(url = DEFAULT_OPENAI_URL)) }, enabled = !working) {
                        Text(tr("Вставить стандартный"))
                    }
                }
                key(provider, connection.url, tokenRevision) {
                    SettingsField(tokenEdit ?: storedToken, { tokenEdit = it.take(2048) }, tr("Токен API"),
                        enabled = !working, secret = true,
                        explanation = tr("Пустое поле сохраняет токен для текущего адреса."))
                }
                SettingsField(connection.model, { editConnection(connection.copy(model = it)) }, tr("Модель"), enabled = !working)
                Box {
                    FilledTonalButton(enabled = connection.url.isNotBlank() && !working, onClick = {
                        perform {
                            models = model.aiModels(provider, connection.url, tokenEdit.orEmpty(), draft.requestTimeoutSeconds)
                            modelMenu = models.isNotEmpty()
                            modelQuery = ""
                            if (models.isEmpty()) message = tr("Сервер не вернул модели.")
                        }
                    }) { Text(tr("Загрузить модели")) }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false },
                        modifier = Modifier.widthIn(min = 260.dp, max = 420.dp).heightIn(max = 350.dp)) {
                        SettingsField(modelQuery, { modelQuery = it }, tr("Поиск модели"),
                            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp))
                        models.filter { it.contains(modelQuery.trim(), ignoreCase = true) }
                            .sortedByDescending { modelDescription(it) != null }.forEach { id ->
                            DropdownMenuItem(text = {
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Text(id, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text(modelDescription(id) ?: tr("Поддержка веб-поиска зависит от модели и сервера."),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }, onClick = {
                                editConnection(connection.copy(model = id))
                                modelMenu = false
                            })
                        }
                    }
                }
                modelDescription(connection.model)?.let {
                    Text(it, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodySmall)
                }
                AiSlider(tr("Таймаут запроса"), draft.requestTimeoutSeconds.toFloat(),
                    aiTimeoutRange.first.toFloat()..aiTimeoutRange.last.toFloat(), 38,
                    { tr("{0} с", it.roundToInt()) }) { draft = draft.copy(requestTimeoutSeconds = it.roundToInt()) }
            }
            SettingsCard(tr("Данные и расход токенов")) {
                SettingsSwitch(tr("Режим экономии"), tr("Плеер отбирает треки локально и отправляет только кандидатов."), draft.economy) {
                    draft = draft.copy(economy = it)
                }
                if (draft.economy) {
                    AiSlider(tr("Треков для ИИ"), draft.sampleSize.toFloat(), 20f..160f, 13,
                        { it.roundToInt().toString() }) { draft = draft.copy(sampleSize = it.roundToInt()) }
                }
                SettingsSwitch(tr("Расширенные метаданные"), tr("Добавить альбом, год, длительность и другие теги."), draft.extendedMetadata) {
                    draft = draft.copy(extendedMetadata = it)
                }
                if (!draft.economy) {
                    SettingsSwitch(tr("Тексты песен"), tr("Добавлять до 2400 символов из тегов или базы плеера."), draft.includeLyrics) {
                        draft = draft.copy(includeLyrics = it)
                    }
                }
                AiSlider(tr("Лимит токенов ответа"), draft.maxOutputTokens.toFloat(), 128f..8192f, 62,
                    { it.roundToInt().toString() }) { draft = draft.copy(maxOutputTokens = it.roundToInt()) }
                SettingsSwitch(tr("Веб-поиск о треках"), tr("Требуется модель и сервер с поддержкой Responses API и web_search."), draft.webSearch) {
                    draft = draft.copy(webSearch = it)
                }
            }
            SettingsCard(tr("Системный промпт")) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    PlaylistPrompt.entries.forEach { preset ->
                        FilterChip(selected = draft.prompt == preset, enabled = !working,
                            onClick = { draft = draft.copy(prompt = preset) },
                            label = { Text(preset.label) }, shape = CircleShape)
                    }
                }
                if (draft.prompt == PlaylistPrompt.CUSTOM) {
                    val saved = draft.selectedCustomPrompt
                    fun editSaved(updated: SavedPlaylistPrompt) {
                        draft = draft.copy(savedPrompts = draft.savedPrompts.map { if (it.id == updated.id) updated else it })
                    }
                    if (draft.savedPrompts.isNotEmpty()) {
                        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(selected = saved == null, enabled = !working,
                                onClick = { draft = draft.copy(customPromptId = null) },
                                label = { Text(tr("Новый промпт")) }, shape = CircleShape)
                            draft.savedPrompts.forEach { item ->
                                FilterChip(selected = item.id == saved?.id, enabled = !working,
                                    onClick = { draft = draft.copy(customPromptId = item.id) },
                                    label = { Text(item.name.ifBlank { tr("Свой промпт") },
                                        maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                    modifier = Modifier.widthIn(max = 220.dp), shape = CircleShape)
                            }
                        }
                    }
                    SettingsField(saved?.name ?: newPromptName, {
                        if (saved == null) newPromptName = it.take(80) else editSaved(saved.copy(name = it.take(80)))
                    }, tr("Название промпта"), enabled = !working)
                    SettingsField(draft.promptText, {
                        val text = it.take(4000)
                        if (saved == null) draft = draft.copy(systemPrompt = text) else editSaved(saved.copy(text = text))
                    }, tr("Текст промпта"), enabled = !working, multiline = true,
                        hint = tr("Например, чередуй знакомых и новых исполнителей"))
                    if (saved == null) {
                        FilledTonalButton(enabled = !working && newPromptName.isNotBlank() && draft.systemPrompt.isNotBlank(), onClick = {
                            val item = SavedPlaylistPrompt(UUID.randomUUID().toString(), newPromptName.trim(), draft.systemPrompt.trim())
                            draft = draft.copy(savedPrompts = draft.savedPrompts + item, customPromptId = item.id, systemPrompt = "")
                            newPromptName = ""
                        }) { Text(tr("Добавить промпт")) }
                    }
                } else {
                    SettingsField(draft.promptText, {}, tr("Текст промпта"), multiline = true, readOnly = true)
                }
            }
            if (!draft.webSearch) {
                SettingsCard(tr("Параметры генерации")) {
                    SettingsSwitch(tr("Свои параметры модели"), tr("Некоторые модели принимают только значения по умолчанию."), draft.customSampling) {
                        draft = draft.copy(customSampling = it)
                    }
                    if (draft.customSampling) {
                        val format = { value: Float -> String.format(Locale.ROOT, "%.2f", value) }
                        AiSlider(tr("Температура"), draft.temperature, 0f..2f, 19, format) { draft = draft.copy(temperature = it) }
                        AiSlider("Top P", draft.topP, 0f..1f, 19, format) { draft = draft.copy(topP = it) }
                        AiSlider(tr("Штраф за повтор темы"), draft.presencePenalty, -2f..2f, 39, format) { draft = draft.copy(presencePenalty = it) }
                        AiSlider(tr("Штраф за частые повторы"), draft.frequencyPenalty, -2f..2f, 39, format) { draft = draft.copy(frequencyPenalty = it) }
                    }
                }
            }
            if (working) LinearProgressIndicator(Modifier.fillMaxWidth())
            message?.let {
                Text(it, color = if (failure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Button(onClick = save, enabled = canSave, colors = saveColors) { Text(tr("Сохранить")) }
        }
        AnimatedVisibility(showFloatingSave, Modifier.align(Alignment.BottomEnd).padding(end = 16.dp, bottom = bottomPadding),
            enter = routeEnter(motion), exit = routeExit(motion)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                message?.let {
                    Surface(Modifier.weight(1f, fill = false), shape = CircleShape, shadowElevation = 4.dp,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh) {
                        Text(it, Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            color = if (failure) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                Button(onClick = save, enabled = canSave, colors = saveColors,
                    elevation = ButtonDefaults.buttonElevation(defaultElevation = 6.dp)) {
                    Text(tr("Сохранить"))
                }
            }
        }
    }
}

@Composable
private fun AiProviderOptions(
    selected: AiProvider, enabled: Boolean, choices: List<AiProvider> = AiProvider.entries, select: (AiProvider) -> Unit,
) {
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        choices.forEach { provider ->
            FilterChip(selected = selected == provider, enabled = enabled, onClick = { select(provider) },
                label = { Text(provider.label) }, shape = CircleShape)
        }
    }
}

@Composable
internal fun AiDailyMixDialog(state: PlayerState, model: PlayerModel, providers: List<AiProvider>, dismiss: () -> Unit) {
    var provider by remember(providers) {
        mutableStateOf(state.aiSettings.provider.takeIf { it in providers } ?: providers.first())
    }
    var busy by remember { mutableStateOf(false) }
    var requests by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val settings = state.aiSettings.copy(provider = provider)
    val trackCount = if (settings.economy) minOf(settings.sampleSize, state.tracks.size) else state.tracks.size
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Микс дня от ИИ")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProviderOptions(provider, enabled = !busy, choices = providers) { provider = it }
                Text(tr("{0} треков → {1}", trackCount, settings.connection.url), style = MaterialTheme.typography.labelLarge)
                Text(tr("Модель · {0}", settings.connection.model), style = MaterialTheme.typography.bodySmall)
                if (settings.sendsLyrics) Text(tr("При наличии — до 2400 символов текста на трек из тегов или базы плеера."),
                    style = MaterialTheme.typography.bodySmall)
                if (busy) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(tr("Запросов выполнено: {0}", requests), style = MaterialTheme.typography.bodySmall)
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = !busy && trackCount > 0, onClick = {
                busy = true
                requests = 0
                error = null
                scope.launch {
                    try {
                        model.generateAiDailyMix(provider) { requests = it }
                        dismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: tr("Не удалось выполнить запрос к ИИ.")
                    } finally {
                        busy = false
                    }
                }
            }) { Text(tr("Составить микс")) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена")) } },
    )
}
private fun modelDescription(id: String): String? = when (id.trim().lowercase(Locale.ROOT)) {
    "gpt-6.2-sol" -> tr("Рекомендую для большинства подборок · веб-поиск")
    "gpt-6-luna" -> tr("Экономный вариант для простых запросов · веб-поиск")
    "gpt-6.1-terra" -> tr("Быстрая подборка с учётом нескольких условий · веб-поиск")
    "gpt-6.2-astra" -> tr("Дороже, подходит для сложных запросов · веб-поиск")
    else -> null
}

@Composable
internal fun SettingsField(
    value: String, edit: (String) -> Unit, label: String, modifier: Modifier = Modifier.fillMaxWidth(),
    enabled: Boolean = true, hint: String? = null, explanation: String? = null,
    multiline: Boolean = false, secret: Boolean = false, readOnly: Boolean = false,
) {
    var showSecret by remember { mutableStateOf(false) }
    TextField(
        value, edit, modifier = modifier, enabled = enabled, readOnly = readOnly,
        label = { Text(label) }, placeholder = hint?.let { { Text(it) } },
        supportingText = explanation?.let { { Text(it) } },
        singleLine = !multiline, minLines = if (multiline) 3 else 1, maxLines = if (multiline) 7 else 1,
        shape = RoundedCornerShape(18.dp),
        trailingIcon = if (secret) {
            { TextButton(enabled = enabled && value.isNotEmpty(), onClick = { showSecret = !showSecret }) {
                Text(if (showSecret) tr("Скрыть") else tr("Показать"))
            } }
        } else null,
        visualTransformation = if (secret && !showSecret) PasswordVisualTransformation() else VisualTransformation.None,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainer,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
private fun AiSlider(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int,
                     format: (Float) -> String, onChange: (Float) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Text(format(value), style = MaterialTheme.typography.labelLarge)
    }
    Slider(value, onChange, valueRange = range, steps = steps,
        modifier = Modifier.semantics { contentDescription = label })
}



@Composable
internal fun AiPlaylistDialog(state: PlayerState, model: PlayerModel, dismiss: () -> Unit) {
    var wish by remember { mutableStateOf("") }
    var selection by remember { mutableStateOf<AiPlaylist?>(null) }
    var name by remember { mutableStateOf("") }
    var requests by remember { mutableStateOf(0) }
    var working by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val preferences = state.aiSettings
    var provider by remember {
        val initial = preferences.provider.takeIf { preferences.connection.configured }
            ?: AiProvider.entries.firstOrNull { preferences.connections[it]?.configured == true }
            ?: preferences.provider
        mutableStateOf(initial)
    }
    val settings = preferences.copy(provider = provider)
    val connection = settings.connection
    val configured = connection.configured
    val catalogSize = remember(state.tracks, state.serverTracks) { state.aiCatalog.size }
    val trackCount = if (settings.economy) minOf(settings.sampleSize, catalogSize) else catalogSize
    val links = LocalUriHandler.current
    AlertDialog(
        onDismissRequest = dismiss,
        title = { Text(tr("Плейлист от ИИ")) },
        text = {
            Column(Modifier.fillMaxWidth().heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AiProviderOptions(provider, enabled = !working) {
                    provider = it
                    selection = null
                    error = null
                }
                if (!configured) {
                    Text(tr("Укажи адрес, токен и модель в настройках ИИ."))
                } else {
                    SettingsCard(tr("Что отправится")) {
                        Text(tr("{0} треков → {1}", trackCount, connection.url), style = MaterialTheme.typography.labelLarge)
                        Text(tr("Модель · {0}", connection.model), style = MaterialTheme.typography.bodySmall)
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
                SettingsField(wish, {
                    wish = it.take(2_000)
                    selection = null
                }, tr("Какой плейлист собрать?"), enabled = !working, multiline = true)
                OutlinedButton(enabled = configured && !working && wish.isNotBlank(), onClick = {
                    working = true
                    error = null
                    requests = 0
                    selection = null
                    scope.launch {
                        try {
                            val result = model.generateAiPlaylist(provider, wish.trim()) { requests = it }
                            selection = result
                            name = result.name
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            error = e.message ?: tr("Не удалось выполнить запрос к ИИ.")
                        } finally {
                            working = false
                        }
                    }
                }) { Text(tr("Подобрать треки")) }
                if (working) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                    Text(tr("Запросов выполнено: {0}", requests))
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                selection?.let { draft ->
                    SettingsField(name, { name = it.take(200) }, tr("Название"))
                    Text(tr("Треков · {0}", draft.tracks.size))
                    draft.tracks.forEach { Text(listOf(it.title, it.artist).filter(String::isNotBlank).joinToString(" · ")) }
                    if (draft.sources.isNotEmpty()) {
                        Text(tr("Источники веб-поиска"), style = MaterialTheme.typography.titleSmall)
                        draft.sources.forEach { source ->
                            TextButton(onClick = { runCatching { links.openUri(source) } }) {
                                Text(source, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(enabled = selection != null && name.isNotBlank() && !working, onClick = {
                val draft = selection ?: return@Button
                model.createPlaylist(name.trim(), draft.tracks.map { it.path })
                dismiss()
            }) { Text(tr("Сохранить")) }
        },
        dismissButton = { TextButton(onClick = dismiss) { Text(tr("Отмена")) } },
    )
}
