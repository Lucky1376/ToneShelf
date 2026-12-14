package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import com.lostf1sh.pixelplayeross.data.soulseek.Soulseek
import com.lostf1sh.pixelplayeross.data.soulseek.SoulseekAccount
import com.lostf1sh.pixelplayeross.data.soulseek.SoulseekMatch
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class SoulseekViewModel @Inject constructor(val service: Soulseek) : ViewModel()

@Composable
internal fun SoulseekDialog(onDismiss: () -> Unit, viewModel: SoulseekViewModel = hiltViewModel()) {
    var account by remember { mutableStateOf<SoulseekAccount?>(null) }
    var editing by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<SoulseekMatch>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) {
        try {
            val current = viewModel.service.account()
            account = current
            editing = current.username.isBlank()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            status = R.string.soulseek_account_error
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Soulseek") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val current = account
                if (editing && current != null) {
                    OutlinedTextField(
                        value = current.username,
                        onValueChange = { account = SoulseekAccount(it, current.password) },
                        label = { Text(stringResource(R.string.soulseek_user)) },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = current.password,
                        onValueChange = { account = SoulseekAccount(current.username, it) },
                        label = { Text(stringResource(R.string.soulseek_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (current != null) {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        label = { Text(stringResource(R.string.search)) },
                        enabled = !busy,
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    TextButton(onClick = { editing = true }, enabled = !busy) {
                        Text(stringResource(R.string.soulseek_account))
                    }
                }
                if (busy) CircularProgressIndicator()
                status?.let { Text(stringResource(it)) }
                if (!editing) {
                    LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(results, key = { (it.user.length.toString() + ":" + it.user + it.path) }) { track ->
                            Text(track.filename)
                            Text(track.user)
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    status = null
                                    scope.launch {
                                        try {
                                            viewModel.service.download(track) { }
                                            status = R.string.soulseek_download_complete
                                        } catch (cancelled: CancellationException) {
                                            throw cancelled
                                        } catch (_: Exception) {
                                            status = R.string.jio_download_failed
                                        } finally {
                                            busy = false
                                        }
                                    }
                                },
                            ) { Text(stringResource(R.string.jio_download)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            val current = account
            TextButton(
                enabled = !busy && current != null && if (editing) {
                    current.username.isBlank() == current.password.isBlank()
                } else {
                    query.isNotBlank()
                },
                onClick = {
                    val form = account ?: return@TextButton
                    busy = true
                    status = null
                    scope.launch {
                        try {
                            if (editing) {
                                viewModel.service.save(form)
                                results = emptyList()
                                editing = form.username.isBlank()
                            } else {
                                results = viewModel.service.search(query)
                                if (results.isEmpty()) status = R.string.jio_no_tracks
                            }
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            status = if (editing) R.string.soulseek_account_error else R.string.jio_search_error
                        } finally {
                            busy = false
                        }
                    }
                },
            ) { Text(stringResource(if (editing) R.string.action_save else R.string.search)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
