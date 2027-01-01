package org.toneshelf.connect

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.DocumentsContract
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import org.toneshelf.presentation.components.LocalBottomOverlayHeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.*

@Composable internal fun linkKeyboardFocus() = androidx.compose.ui.platform.LocalInputModeManager.current.inputMode ==
    androidx.compose.ui.input.InputMode.Keyboard
@Composable internal fun linkMotion() = true
@Composable internal fun LinkSwitch(on: Boolean) {
    Switch(on, onCheckedChange = null,
        thumbContent = if (on) ({ Symbol("check", Modifier.size(16.dp)) }) else null)
}

@Composable internal fun OpenLinks(hub: LinkHub, settings: Boolean = false, modifier: Modifier = Modifier.size(42.dp)) {
    val context = LocalContext.current
    val permission = "android.permission.ACCESS_LOCAL_NETWORK"
    val open = { if (settings) hub.open(1) else hub.open() }
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) open()
        else hub.platform.feedback(hub.t("Для подключения разрешите доступ к локальной сети.", "Allow local network access to connect."))
    }
    val enter = {
        if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED)
            request.launch(permission)
        else open()
    }
    if (settings) LinkSettingsRow(hub, open = enter) else LinkButton(hub, modifier = modifier, open = enter)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable internal fun AndroidLinkSheet(
    hub: LinkHub, pending: String?, consumed: () -> Unit, room: () -> Unit, devices: () -> Unit, library: () -> Unit
) {
    LinkAlerts(hub)
    val context = LocalContext.current
    val permission = "android.permission.ACCESS_LOCAL_NETWORK"
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        if (allowed) pending?.let(::invitation)?.let(hub::openInvitation)
        else hub.platform.feedback(hub.t("Разрешите доступ к локальной сети.", "Allow local network access."))
        consumed()
    }
    LaunchedEffect(pending) {
        val raw = pending ?: return@LaunchedEffect
        val invite = invitation(raw)
        if (invite == null) {
            hub.platform.feedback(hub.t("Некорректное приглашение ToneShelf.", "Invalid ToneShelf invitation."))
            consumed()
        } else if (Build.VERSION.SDK_INT >= 37 && context.checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            request.launch(permission)
        } else {
            hub.openInvitation(invite)
            consumed()
        }
    }
    val page by remember(hub) { hub.state.map { if(it.panel) it.tab else -1 }.distinctUntilChanged() }.collectAsState(-1)
    val focus = LocalFocusManager.current
    LaunchedEffect(page) {
        if (page >= 0) focus.clearFocus(force = true)
        when (page) {
            0 -> room()
            1 -> devices()
        }
    }
    if (page != 0) return
    ModalBottomSheet(onDismissRequest = hub::hide, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        AndroidLinkContent(hub, Modifier.fillMaxWidth().fillMaxHeight(.95f).imePadding().padding(bottom = 8.dp),
            back = hub::hide, library = { hub.hide(); library() })
    }
}

@Composable internal fun DeviceSettings(hub: LinkHub, back: () -> Unit) {
    DisposableEffect(hub) {
        if (!hub.state.value.panel) hub.open(1)
        onDispose { if (hub.state.value.tab == 1) hub.hide() }
    }
    AndroidLinkContent(hub, Modifier.fillMaxSize().statusBarsPadding()
        .padding(top = 12.dp, bottom = LocalBottomOverlayHeight.current + 8.dp)
        .consumeWindowInsets(PaddingValues(bottom = LocalBottomOverlayHeight.current)).imePadding(), back, back)
}

@Composable private fun AndroidLinkContent(hub: LinkHub, modifier: Modifier, back: () -> Unit, library: () -> Unit) {
    var scanning by remember { mutableStateOf(false) }
    if (scanning) InvitationScanner(hub, close = { scanning = false }) { invite ->
        scanning = false
        hub.openInvitation(invite)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val folder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { tree ->
        if (tree != null) scope.launch {
            val label = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(tree, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    require(hub.platform.checkFolder(tree.toString(), 0))
                    DocumentsContract.getTreeDocumentId(tree).substringAfter(':').ifBlank { "ToneShelf" }
                }.getOrNull()
            }
            if (label != null) hub.folder(tree.toString(), label)
            else hub.message(hub.t("Выберите доступную для записи папку на телефоне или SD-карте.", "Choose a writable folder on your phone or SD card."))
        }
    }
    LinkPane(hub, modifier, folder = { folder.launch(null) },
        copy = { context.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("ToneShelf", it)) },
        scan = { scanning = true }, back = back, library = library)
}
