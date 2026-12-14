package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
            form = viewModel.preferences.read()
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
                OutlinedTextField(
                    value = config.baseUrl,
                    onValueChange = { form = config.copy(baseUrl = it); models = emptyList() },
                    label = { Text(stringResource(R.string.ai_mix_url)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = config.key,
                    onValueChange = { form = config.copy(key = it); models = emptyList() },
                    label = { Text(stringResource(R.string.ai_mix_key)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = config.model,
                    onValueChange = { form = config.copy(model = it) },
                    label = { Text(stringResource(R.string.ai_mix_model)) },
                    enabled = !busy, singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(enabled = !busy, onClick = {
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
                    if (models.isNotEmpty()) TextButton(onClick = { modelMenu = true }) {
                        Text(stringResource(R.string.toneshelf_choose_model))
                    }
                    DropdownMenu(expanded = modelMenu, onDismissRequest = { modelMenu = false }) {
                        models.forEach { model ->
                            DropdownMenuItem(text = { Text(model) }, onClick = {
                                form = config.copy(model = model)
                                modelMenu = false
                            })
                        }
                    }
                }
            }
            ToneShelfSettingsCard(stringResource(R.string.toneshelf_prompt_library)) {
                val templates = listOf(
                    R.string.toneshelf_prompt_balance to R.string.toneshelf_prompt_balance_text,
                    R.string.toneshelf_prompt_discovery to R.string.toneshelf_prompt_discovery_text,
                    R.string.toneshelf_prompt_flow to R.string.toneshelf_prompt_flow_text,
                )
                templates.forEach { (nameResource, textResource) ->
                    val template = stringResource(textResource)
                    TextButton(onClick = { promptName = ""; form = config.copy(instructions = template) }) {
                        Text(stringResource(nameResource))
                    }
                }
                config.savedPrompts.forEach { prompt ->
                    Row(Modifier.fillMaxWidth()) {
                        TextButton(
                            onClick = { promptName = prompt.name; form = config.copy(instructions = prompt.text) },
                            modifier = Modifier.weight(1f),
                        ) { Text(prompt.name) }
                        TextButton(onClick = {
                            form = config.copy(savedPrompts = config.savedPrompts - prompt)
                            if (promptName == prompt.name) promptName = ""
                        }) { Text(stringResource(R.string.toneshelf_remove_prompt)) }
                    }
                }
                OutlinedTextField(
                    value = config.instructions, onValueChange = { form = config.copy(instructions = it.take(4000)) },
                    label = { Text(stringResource(R.string.ai_mix_prompt)) },
                    minLines = 3, modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = promptName, onValueChange = { promptName = it.take(80) },
                    label = { Text(stringResource(R.string.toneshelf_prompt_name)) },
                    singleLine = true, modifier = Modifier.fillMaxWidth(),
                )
                FilledTonalButton(
                    enabled = !busy && promptName.isNotBlank() && config.instructions.isNotBlank() &&
                        (config.savedPrompts.size < 32 || config.savedPrompts.any { it.name == promptName.trim() }),
                    onClick = {
                        val named = AiPrompt(promptName.trim(), config.instructions.trim())
                        val next = config.copy(savedPrompts = config.savedPrompts.filterNot { it.name == named.name } + named)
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

            FilledTonalButton(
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
