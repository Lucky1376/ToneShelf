package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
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
import com.lostf1sh.pixelplayeross.data.playlist.AiMixConfig
import com.lostf1sh.pixelplayeross.data.playlist.AiMixPreferences
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class AiMixSettingsViewModel @Inject constructor(val preferences: AiMixPreferences) : ViewModel()

@Composable
internal fun AiMixSettingsDialog(onDismiss: () -> Unit, viewModel: AiMixSettingsViewModel = hiltViewModel()) {
    var form by remember { mutableStateOf<AiMixConfig?>(null) }
    var busy by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) {
        try {
            form = viewModel.preferences.read()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failed = true
        }
    }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.ai_mix_settings)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                val config = form
                if (config == null && !failed) CircularProgressIndicator()
                if (config != null) {
                    ListItem(
                        headlineContent = { Text(stringResource(R.string.ai_mix_enabled)) },
                        trailingContent = {
                            Switch(
                                checked = config.enabled,
                                onCheckedChange = { form = config.copy(enabled = it) },
                                enabled = !busy,
                            )
                        },
                    )
                    Text(stringResource(R.string.ai_mix_data_notice))
                    OutlinedTextField(
                        value = config.baseUrl,
                        onValueChange = { form = config.copy(baseUrl = it) },
                        label = { Text(stringResource(R.string.ai_mix_url)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.model,
                        onValueChange = { form = config.copy(model = it) },
                        label = { Text(stringResource(R.string.ai_mix_model)) },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.key,
                        onValueChange = { form = config.copy(key = it) },
                        label = { Text(stringResource(R.string.ai_mix_key)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = config.instructions,
                        onValueChange = { form = config.copy(instructions = it) },
                        label = { Text(stringResource(R.string.ai_mix_prompt)) },
                        enabled = !busy,
                        minLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (failed) Text(stringResource(R.string.ai_mix_save_error))
            }
        },
        confirmButton = {
            TextButton(
                enabled = form != null && !busy,
                onClick = {
                    val config = form ?: return@TextButton
                    busy = true
                    failed = false
                    scope.launch {
                        try {
                            viewModel.preferences.save(config)
                            onDismiss()
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !busy) { Text(stringResource(R.string.cancel)) }
        },
    )
}
