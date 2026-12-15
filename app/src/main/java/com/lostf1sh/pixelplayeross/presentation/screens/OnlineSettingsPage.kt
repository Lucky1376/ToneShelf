package com.lostf1sh.pixelplayeross.presentation.screens

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.Button
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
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
import com.lostf1sh.pixelplayeross.data.jiosaavn.JioRoute
import com.lostf1sh.pixelplayeross.data.jiosaavn.JioSaavn
import com.lostf1sh.pixelplayeross.data.soulseek.Soulseek
import com.lostf1sh.pixelplayeross.data.soulseek.SoulseekAccount
import com.lostf1sh.pixelplayeross.presentation.components.MiniPlayerHeight
import com.lostf1sh.pixelplayeross.presentation.components.getNavigationBarHeight
import com.lostf1sh.pixelplayeross.presentation.components.resolveNavBarOccupiedHeight
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
class OnlineServicesViewModel @Inject constructor(val jioSaavn: JioSaavn, val soulseek: Soulseek) : ViewModel()

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToneShelfSettingsPage(title: String, onBack: () -> Unit, content: @Composable () -> Unit) {
    val bottomSpace = MiniPlayerHeight + resolveNavBarOccupiedHeight(getNavigationBarHeight(), compactMode = false) + 32.dp
    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.auth_cd_back))
            }
        })
    }) { insets ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(insets).consumeWindowInsets(insets).imePadding(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = bottomSpace),
        ) {
            item {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) { content() }
            }
        }
    }
}

@Composable
internal fun ToneShelfSettingsCard(title: String, content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            Modifier.animateContentSize(tween(300)).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(title, style = MaterialTheme.typography.titleLarge)
            content()
        }
    }
}

@Composable
internal fun ToneShelfSettingsField(
    value: String,
    onValueChange: (String) -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    placeholder: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    singleLine: Boolean = false,
    minLines: Int = 1,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
) {
    TextField(
        value = value,
        onValueChange = onValueChange,
        label = label,
        placeholder = placeholder,
        enabled = enabled,
        singleLine = singleLine,
        minLines = minLines,
        keyboardOptions = keyboardOptions,
        visualTransformation = visualTransformation,
        modifier = modifier,
        shape = MaterialTheme.shapes.large,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
            disabledIndicatorColor = Color.Transparent,
        ),
    )
}

@Composable
internal fun OnlineSettingsPage(onBack: () -> Unit, viewModel: OnlineServicesViewModel = hiltViewModel()) {
    var route by remember { mutableStateOf<JioRoute?>(null) }
    var protocol by remember { mutableStateOf("socks5") }
    var account by remember { mutableStateOf<SoulseekAccount?>(null) }
    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf<Int?>(null) }
    val scope = rememberCoroutineScope()
    LaunchedEffect(viewModel) {
        message = onlineSettingsAction(R.string.jio_route_invalid) {
            val stored = viewModel.jioSaavn.route()
            protocol = stored.endpoint.substringBefore("://", "socks5")
            route = stored.copy(endpoint = stored.endpoint.substringAfter("://"))
        }
        val accountError = onlineSettingsAction(R.string.soulseek_account_error) {
            account = viewModel.soulseek.account()
        }
        message = message ?: accountError
    }
    ToneShelfSettingsPage(stringResource(R.string.toneshelf_online_services), onBack) {
        route?.let { current ->
            ToneShelfSettingsCard(stringResource(R.string.toneshelf_alternate_connection)) {
                Text(stringResource(R.string.toneshelf_alternate_connection_description), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.toneshelf_proxy_protocol), style = MaterialTheme.typography.labelLarge)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("socks5" to "SOCKS5", "http" to "HTTP").forEach { (value, label) ->
                        FilterChip(
                            selected = protocol == value,
                            onClick = { protocol = value },
                            label = { Text(label) },
                            enabled = !busy,
                        )
                    }
                }
                ToneShelfSettingsField(
                    value = current.endpoint, onValueChange = { input ->
                        val pastedProtocol = input.substringBefore("://", "").lowercase()
                        if (pastedProtocol == "socks5" || pastedProtocol == "http") {
                            protocol = pastedProtocol
                            route = current.copy(endpoint = input.substringAfter("://"))
                        } else {
                            route = current.copy(endpoint = input)
                        }
                    },
                    label = { Text(stringResource(R.string.toneshelf_proxy_address)) },
                    placeholder = { Text("host:port") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
                ToneShelfSettingsField(
                    value = current.username, onValueChange = { route = current.copy(username = it) },
                    label = { Text(stringResource(R.string.jio_route_user)) },
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
                ToneShelfSettingsField(
                    value = current.password, onValueChange = { route = current.copy(password = it) },
                    label = { Text(stringResource(R.string.jio_route_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
                SwitchSettingItem(
                    title = stringResource(R.string.jio_route_vpn),
                    subtitle = "",
                    checked = current.bypassWithVpn,
                    enabled = !busy,
                    onCheckedChange = { route = current.copy(bypassWithVpn = it) },
                )
                Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            val address = current.endpoint.trim()
                            val endpoint = if (address.isEmpty()) "" else "$protocol://$address"
                            message = onlineSettingsAction(R.string.jio_route_invalid) {
                                viewModel.jioSaavn.saveRoute(current.copy(endpoint = endpoint))
                            }
                                ?: R.string.toneshelf_settings_saved
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.action_save)) }
            }
        }
        account?.let { current ->
            ToneShelfSettingsCard(stringResource(R.string.soulseek_account)) {
                ToneShelfSettingsField(
                    value = current.username, onValueChange = { account = SoulseekAccount(it, current.password) },
                    label = { Text(stringResource(R.string.soulseek_user)) },
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
                ToneShelfSettingsField(
                    value = current.password, onValueChange = { account = SoulseekAccount(current.username, it) },
                    label = { Text(stringResource(R.string.soulseek_password)) },
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    singleLine = true, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                )
                Button(modifier = Modifier.fillMaxWidth(), enabled = !busy, onClick = {
                    busy = true
                    scope.launch {
                        try {
                            message = onlineSettingsAction(R.string.soulseek_account_error) { viewModel.soulseek.save(current) }
                                ?: R.string.toneshelf_settings_saved
                        } finally {
                            busy = false
                        }
                    }
                }) { Text(stringResource(R.string.action_save)) }
            }
        }
        if (busy || (route == null && account == null && message == null)) CircularProgressIndicator()
        message?.let { Text(stringResource(it), style = MaterialTheme.typography.bodyMedium) }
    }
}

private suspend fun onlineSettingsAction(@StringRes failure: Int, action: suspend () -> Unit): Int? =
    try {
        action()
        null
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        failure
    }
