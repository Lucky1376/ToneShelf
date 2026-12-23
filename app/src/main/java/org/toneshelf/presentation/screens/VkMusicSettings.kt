package org.toneshelf.presentation.screens

import android.annotation.SuppressLint
import android.view.ViewGroup.LayoutParams
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.io.IOException
import org.toneshelf.R
import org.toneshelf.data.vkmusic.VK_PROFILE
import org.toneshelf.data.vkmusic.VkMusic
import org.toneshelf.data.vkmusic.allowsVkLogin

private const val VK_LOGIN = "https://vk.ru/login"

internal suspend fun confirmVkSignIn(connect: suspend () -> Unit): Boolean {
    // VK can finish navigating before the account is available to the music service.
    repeat(2) { attempt ->
        try {
            connect()
            return true
        } catch (e: CancellationException) {
            throw e
        } catch (_: IOException) {
            if (attempt == 0) delay(1_000)
        } catch (_: Exception) {
            return false
        }
    }
    return false
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun VkMusicSettings(vk: VkMusic) {
    val uid by vk.uid.collectAsStateWithLifecycle()
    var signingIn by remember { mutableStateOf(false) }
    val supportsProfile = remember { WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE) }
    MusicAccountCard(
        name = stringResource(R.string.vk_music),
        logo = R.drawable.ic_vk_music,
        account = uid?.let { "id$it" },
        description = stringResource(if (supportsProfile) R.string.vk_connect_info else R.string.vk_webview_required),
        connectText = stringResource(R.string.vk_login),
        onConnect = { signingIn = true },
        onDisconnect = vk::disconnect,
        refresh = vk.refresh,
        canConnect = supportsProfile,
    )
    if (!signingIn) return
    Dialog(onDismissRequest = { signingIn = false }, properties = DialogProperties(
        usePlatformDefaultWidth = false, decorFitsSystemWindows = false,
    )) {
        var manual by remember { mutableStateOf(false) }
        var failed by remember { mutableStateOf(false) }
        var browser by remember { mutableStateOf<WebView?>(null) }
        var desktop by remember { mutableStateOf(false) }
        var requestId by remember(desktop) { mutableIntStateOf(0) }

        LaunchedEffect(desktop) {
            // Serialize checks and keep the latest navigation or button tap during a slow request.
            snapshotFlow { requestId }.collect { id ->
                if (id == 0 || !signingIn) return@collect
                if (!manual) delay(450)
                if (id != requestId) return@collect
                if (confirmVkSignIn(vk::connect)) {
                    signingIn = false
                } else if (manual && id == requestId) {
                    manual = false
                    failed = true
                }
            }
        }
        Scaffold(contentWindowInsets = WindowInsets.safeDrawing, topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.vk_music)) },
                navigationIcon = {
                    IconButton(onClick = { signingIn = false }) {
                        Icon(Icons.Rounded.Close, stringResource(R.string.music_services_back))
                    }
                },
                actions = {
                    TextButton(onClick = {
                        failed = false
                        browser?.loadUrl(VK_LOGIN)
                    }) { Text(stringResource(R.string.vk_login)) }
                    IconButton(onClick = { browser?.reload() }) {
                        Icon(Icons.Rounded.Refresh, stringResource(R.string.vk_refresh))
                    }
                },
            )
        }) { padding ->
            Column(Modifier.fillMaxSize().padding(padding).consumeWindowInsets(padding)) {
                key(desktop) {
                    AndroidView(
                        modifier = Modifier.fillMaxWidth().weight(1f),
                        factory = { context ->
                            WebView(context).apply {
                                // A wrap-content WebView gives VK ID a zero-height CSS viewport in Compose.
                                layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                                WebViewCompat.setProfile(this, VK_PROFILE)
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.useWideViewPort = true
                                settings.loadWithOverviewMode = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                if (desktop) {
                                    settings.userAgentString = settings.userAgentString
                                        .replaceFirst(Regex("[(]Linux; Android[^)]*[)]"), "(X11; Linux x86_64)")
                                        .replace(" Mobile Safari/", " Safari/")
                                }
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                webViewClient = object : WebViewClient() {
                                    private fun checkAccount(view: WebView, url: String) {
                                        if (view !== browser) return
                                        val uri = android.net.Uri.parse(url)
                                        if (allowsVkLogin(uri) && url != VK_LOGIN) requestId++
                                    }

                                    override fun onPageFinished(view: WebView, url: String) = checkAccount(view, url)

                                    override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) =
                                        checkAccount(view, url)

                                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest) =
                                        request.isForMainFrame && !allowsVkLogin(request.url)
                                }
                                browser = this
                                loadUrl(VK_LOGIN)
                            }
                        },
                        onRelease = { it.stopLoading(); it.destroy() },
                    )
                }
                if (failed) Text(stringResource(R.string.vk_access), Modifier.padding(horizontal = 16.dp),
                    color = MaterialTheme.colorScheme.error)
                if (manual) LinearProgressIndicator(Modifier.fillMaxWidth())
                Row(
                    Modifier.fillMaxWidth().padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                ) {
                    TextButton(
                        onClick = {
                            failed = false
                            desktop = !desktop
                        },
                        enabled = !manual,
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(stringResource(if (desktop) R.string.vk_mobile_site else R.string.vk_desktop_site))
                    }
                    Button(
                        modifier = Modifier.weight(1f),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                        enabled = !manual,
                        onClick = {
                            failed = false
                            manual = true
                            requestId++
                        },
                    ) { Text(stringResource(R.string.vk_confirm)) }
                }
            }
        }
    }
}
