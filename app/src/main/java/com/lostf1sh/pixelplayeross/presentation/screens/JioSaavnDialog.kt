package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import com.lostf1sh.pixelplayeross.R
import com.lostf1sh.pixelplayeross.data.jiosaavn.JioRoute
import com.lostf1sh.pixelplayeross.data.jiosaavn.JioSaavn
import com.lostf1sh.pixelplayeross.data.jiosaavn.JioTrack
import com.lostf1sh.pixelplayeross.data.model.Song
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class JioSaavnViewModel @Inject constructor(val service: JioSaavn) : ViewModel()

@Composable
internal fun JioSaavnDialog(
    onDismiss: () -> Unit,
    onPlay: (Song) -> Unit,
    viewModel: JioSaavnViewModel = hiltViewModel(),
) {
    var query by remember { mutableStateOf("") }
    var results by remember { mutableStateOf<List<JioTrack>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    var showRoute by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("JioSaavn") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    label = { Text(stringResource(R.string.search)) },
                    enabled = !busy,
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                TextButton(onClick = { showRoute = true }, enabled = !busy) {
                    Text(stringResource(R.string.jio_route_title))
                }
                if (busy) CircularProgressIndicator()
                status?.let { Text(stringResource(it)) }
                LazyColumn(Modifier.heightIn(max = 420.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(results, key = { it.id }) { track ->
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            var cover by remember(track.artwork) { mutableStateOf<ByteArray?>(null) }
                            LaunchedEffect(track.artwork) {
                                try {
                                    cover = viewModel.service.artwork(track)
                                } catch (cancelled: CancellationException) {
                                    throw cancelled
                                } catch (_: Exception) {
                                    cover = null
                                }
                            }
                            if (track.artwork != null) {
                                AsyncImage(
                                    model = cover,
                                    contentDescription = null,
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(44.dp),
                                )
                            }
                            Column {
                                Text(track.title)
                                Text(track.artist)
                            }
                        }
                        Row {
                            TextButton(onClick = { onPlay(track.asSong()) }, enabled = !busy) {
                                Text(stringResource(R.string.jio_play))
                            }
                            TextButton(
                                enabled = !busy,
                                onClick = {
                                    busy = true
                                    status = null
                                    scope.launch {
                                        status = runJioAction(R.string.jio_download_failed) {
                                            viewModel.service.download(track)
                                            R.string.jio_download_complete
                                        }
                                        busy = false
                                    }
                                },
                            ) { Text(stringResource(R.string.jio_download)) }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = query.isNotBlank() && !busy,
                onClick = {
                    busy = true
                    status = null
                    results = emptyList()
                    scope.launch {
                        status = runJioAction(R.string.jio_search_error) {
                            results = viewModel.service.search(query)
                            R.string.jio_no_tracks.takeIf { results.isEmpty() }
                        }
                        busy = false
                    }
                },
            ) { Text(stringResource(R.string.search)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
    if (showRoute) JioRouteDialog(viewModel.service, onDismiss = { showRoute = false })
}

@Composable
private fun JioRouteDialog(service: JioSaavn, onDismiss: () -> Unit) {
    var config by remember { mutableStateOf<JioRoute?>(null) }
    var status by remember { mutableStateOf<Int?>(null) }
    var saving by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(service) {
        status = runJioAction(R.string.jio_route_invalid) {
            config = service.route()
            null
        }
    }
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { Text(stringResource(R.string.jio_route_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val route = config
                if (route != null) {
                    OutlinedTextField(
                        value = route.endpoint,
                        onValueChange = { config = route.copy(endpoint = it) },
                        label = { Text(stringResource(R.string.jio_route_endpoint)) },
                        placeholder = { Text("socks5://host:port") },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                        enabled = !saving,
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = route.username,
                        onValueChange = { config = route.copy(username = it) },
                        label = { Text(stringResource(R.string.jio_route_user)) },
                        enabled = !saving,
                        singleLine = true,
                    )
                    OutlinedTextField(
                        value = route.password,
                        onValueChange = { config = route.copy(password = it) },
                        label = { Text(stringResource(R.string.jio_route_password)) },
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                        enabled = !saving,
                        singleLine = true,
                    )
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(stringResource(R.string.jio_route_vpn), modifier = Modifier.weight(1f))
                        Switch(
                            checked = route.useWithVpn,
                            onCheckedChange = { config = route.copy(useWithVpn = it) },
                            enabled = !saving,
                        )
                    }
                }
                status?.let { Text(stringResource(it)) }
            }
        },
        confirmButton = {
            TextButton(
                enabled = config != null && !saving,
                onClick = {
                    val route = config ?: return@TextButton
                    saving = true
                    scope.launch {
                        status = runJioAction(R.string.jio_route_invalid) {
                            service.saveRoute(route)
                            onDismiss()
                            null
                        }
                        saving = false
                    }
                },
            ) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = { TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.cancel)) } },
    )
}

private suspend fun runJioAction(@StringRes errorMessage: Int, action: suspend () -> Int?): Int? =
    try {
        action()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        errorMessage
    }
