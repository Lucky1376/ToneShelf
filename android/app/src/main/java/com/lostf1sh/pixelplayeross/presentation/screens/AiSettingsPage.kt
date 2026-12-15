package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.playlist.AiMixClient
import com.lostf1sh.pixelplayeross.data.playlist.AiMixConfig
import com.lostf1sh.pixelplayeross.data.playlist.AiMixPreferences
import com.lostf1sh.pixelplayeross.data.playlist.AiPrompt
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AiMixSettingsViewModel @Inject constructor(
    val preferences: AiMixPreferences,
    val client: AiMixClient,
) : ViewModel()

@Composable
internal fun AiSettingsPage(onBack: () -> Unit, viewModel: AiMixSettingsViewModel = hiltViewModel()) {
    var form by remember { mutableStateOf<AiMixConfig?>(null) }
    var models by remember { mutableStateOf<List<String>>(emptyList()) }
    var modelMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    var promptName by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) {
        try {
            val stored = viewModel.preferences.read()
            val active = stored.savedPrompts.firstOrNull {
                it.text == stored.instructions && (stored.selectedPrompt.isBlank() || stored.selectedPrompt == "custom/" + it.name)
            }
            promptName = active?.name.orEmpty()
            form = if (active == null) stored else stored.copy(selectedPrompt = "custom/" + active.name)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            message = R.string.ai_mix_save_error
        }
    }

    ToneShelfSettingsPage(stringResource(R.string.toneshelf_ai_settings), onBack) {
        val config = form
        if (config == null && message == null) CircularProgressIndicator()
        if (config != null) {
            ToneShelfSettingsCard(stringResource(R.string.toneshelf_ai_connection)) {
                Text(stringResource(R.string.ai_mix_data_notice), style = MaterialTheme.typography.bodyMedium)
                ToneShelfSettingsField(
                    value = config.baseUrl,
                    onValueChange = { form = config.copy(baseUrl = it); models = emptyList() },
                    label = { Text(stringResource(R.string.ai_mix_url)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                ToneShelfSettingsField(
                    value = config.key,
                    onValueChange = { form = config.copy(key = it); models = emptyList() },
                    label = { Text(stringResource(R.string.ai_mix_key)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                ToneShelfSettingsField(
                    value = config.model,
                    onValueChange = { form = config.copy(model = it) },
                    label = { Text(stringResource(R.string.ai_mix_model)) },
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    FilledTonalButton(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                        busy = true
                        message = null
                        scope.launch {
                            try {
                                models = viewModel.client.models(config)
                                modelMenu = models.isNotEmpty()
                                if (models.isEmpty()) message = R.string.toneshelf_models_empty
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                message = R.string.toneshelf_models_error
                            } finally {
                                busy = false
                            }
                        }
                    }) { Text(stringResource(R.string.toneshelf_load_models)) }
                    if (models.isNotEmpty()) OutlinedButton(modifier = Modifier.fillMaxWidth(), onClick = { modelMenu = true }) {
                        Text(stringResource(R.string.toneshelf_choose_model))
                    }
                }
                if (modelMenu) {
                    AiModelPicker(models, onClose = { modelMenu = false }) { model ->
                        form = config.copy(model = model)
                        modelMenu = false
                    }
                }
            }
            ToneShelfSettingsCard(stringResource(R.string.ts_ai_parameters)) {
                SwitchSettingItem(
                    title = stringResource(R.string.ts_web_search),
                    subtitle = stringResource(R.string.ts_web_help),
                    checked = config.webSearch,
                    onCheckedChange = { form = config.copy(webSearch = it) }
                )
                AnimatedVisibility(visible = !config.webSearch) {
                    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                        SwitchSettingItem(
                            title = stringResource(R.string.ts_sampling), subtitle = "",
                            checked = config.sampling,
                            onCheckedChange = { form = config.copy(sampling = it) }
                        )
                        AnimatedVisibility(visible = config.sampling) {
                            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                                AiScale(stringResource(R.string.ts_temperature), config.temperature, 0f..2f, 19) { form = config.copy(temperature = it) }
                                AiScale("Top P", config.topP, 0f..1f, 19) { form = config.copy(topP = it) }
                                AiScale(stringResource(R.string.ts_presence), config.presencePenalty, -2f..2f, 39) { form = config.copy(presencePenalty = it) }
                                AiScale(stringResource(R.string.ts_frequency), config.frequencyPenalty, -2f..2f, 39) { form = config.copy(frequencyPenalty = it) }
                            }
                        }
                    }
                }
                AiScale(stringResource(R.string.ts_max_tokens), config.maxTokens.toFloat(), 128f..8192f, 62) {
                    form = config.copy(maxTokens = kotlin.math.round(it).toInt())
                }
                AiScale(stringResource(R.string.ts_timeout), config.timeoutSeconds.toFloat(), 15f..600f, 38) {
                    form = config.copy(timeoutSeconds = kotlin.math.round(it).toInt())
                }
            }
            ToneShelfSettingsCard(stringResource(R.string.toneshelf_prompt_library)) {
                val templates = listOf(
                    R.string.toneshelf_prompt_balance to R.string.toneshelf_prompt_balance_text,
                    R.string.toneshelf_prompt_discovery to R.string.toneshelf_prompt_discovery_text,
                    R.string.toneshelf_prompt_flow to R.string.toneshelf_prompt_flow_text,
                )
                fun selectPrompt(id: String, name: String, text: String) {
                    try {
                        viewModel.preferences.selectPrompt(id, text)
                        promptName = name
                        form = config.copy(instructions = text, selectedPrompt = id)
                    } catch (_: Exception) {
                        message = R.string.ai_mix_save_error
                    }
                }
                templates.forEachIndexed { index, (nameResource, textResource) ->
                    val template = stringResource(textResource)
                    FilterChip(
                        selected = config.selectedPrompt == "preset/$index" ||
                            (config.selectedPrompt.isBlank() && config.instructions == template),
                        enabled = !busy,
                        onClick = { selectPrompt("preset/$index", "", template) },
                        label = { Text(stringResource(nameResource)) },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                config.savedPrompts.forEach { prompt ->
                    Row(Modifier.fillMaxWidth()) {
                        FilterChip(
                            selected = config.selectedPrompt == "custom/" + prompt.name,
                            enabled = !busy,
                            onClick = { selectPrompt("custom/" + prompt.name, prompt.name, prompt.text) },
                            label = { Text(prompt.name) },
                            modifier = Modifier.weight(1f),
                        )
                        OutlinedButton(onClick = {
                            val deletedActive = config.selectedPrompt == "custom/" + prompt.name
                            form = config.copy(
                                savedPrompts = config.savedPrompts - prompt,
                                selectedPrompt = if (deletedActive) "" else config.selectedPrompt,
                                instructions = if (deletedActive) "" else config.instructions
                            )
                            if (promptName == prompt.name) promptName = ""
                        }) { Text(stringResource(R.string.toneshelf_remove_prompt)) }
                    }
                }
                ToneShelfSettingsField(
                    value = config.instructions, onValueChange = { form = config.copy(instructions = it.take(4000), selectedPrompt = "") },
                    label = { Text(stringResource(R.string.ai_mix_prompt)) },
                    minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                ToneShelfSettingsField(
                    value = promptName, onValueChange = { promptName = it.take(80) },
                    label = { Text(stringResource(R.string.toneshelf_prompt_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(
                    enabled = !busy && promptName.isNotBlank() && config.instructions.isNotBlank() &&
                        (config.savedPrompts.size < 32 || config.savedPrompts.any { it.name == promptName.trim() }),
                    onClick = {
                        val named = AiPrompt(promptName.trim(), config.instructions.trim())
                        val next = config.copy(
                            savedPrompts = config.savedPrompts.filterNot { it.name == named.name } + named,
                            instructions = named.text, selectedPrompt = "custom/" + named.name
                        )
                        busy = true
                        scope.launch {
                            try {
                                viewModel.preferences.save(next)
                                form = next
                                message = R.string.toneshelf_settings_saved
                            } catch (cancelled: CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                message = R.string.ai_mix_save_error
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(stringResource(R.string.toneshelf_save_prompt)) }
            }

            Button(
                modifier = Modifier.fillMaxWidth(),
                enabled = !busy,
                onClick = {
                    busy = true
                    scope.launch {
                        try {
                            viewModel.preferences.save(config.copy(enabled = true))
                            message = R.string.toneshelf_settings_saved
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            message = R.string.ai_mix_save_error
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.action_save)) }
        }
        if (busy) CircularProgressIndicator()
        message?.let { Text(stringResource(it), modifier = Modifier.padding(vertical = 4.dp)) }
    }
}


@Composable
private fun AiModelPicker(models: List<String>, onClose: () -> Unit, onSelect: (String) -> Unit) {
    var query by remember { mutableStateOf("") }
    val matches = remember(models, query) {
        models.filter { it.contains(query.trim(), ignoreCase = true) }.sortedBy { modelNote(it) == null }
    }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(stringResource(R.string.toneshelf_choose_model)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ToneShelfSettingsField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.toneshelf_model_search)) },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                )
                if (matches.isEmpty()) Text(stringResource(R.string.toneshelf_models_empty))
                LazyColumn(Modifier.heightIn(max = 280.dp)) {
                    items(matches, key = { it }) { id ->
                        val note = modelNote(id)
                        ListItem(
                            headlineContent = { Text(id) },
                            supportingContent = note?.let { { Text(stringResource(it)) } },
                            modifier = Modifier.clickable { onSelect(id) },
                            colors = ListItemDefaults.colors(containerColor = androidx.compose.ui.graphics.Color.Transparent),
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text(stringResource(R.string.cancel)) } },
    )
}

private fun modelNote(model: String): Int? = when (model.trim().lowercase()) {
    "gpt-6.2-sol" -> R.string.toneshelf_model_sol
    "gpt-6-luna" -> R.string.toneshelf_model_luna
    "gpt-6.1-terra" -> R.string.toneshelf_model_terra
    "gpt-6.2-astra" -> R.string.toneshelf_model_astra
    else -> null
}

@Composable
private fun AiScale(label: String, value: Float, range: ClosedFloatingPointRange<Float>, steps: Int, onValue: (Float) -> Unit) {
    val formatted = if (range.endInclusive > 10f) value.toInt().toString() else "%.2f".format(value)
    Column {
        Text("$label · $formatted", style = MaterialTheme.typography.titleSmall)
        androidx.compose.material3.Slider(value = value, onValueChange = onValue, valueRange = range, steps = steps)
    }
}
