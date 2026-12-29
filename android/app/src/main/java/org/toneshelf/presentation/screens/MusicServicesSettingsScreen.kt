package org.toneshelf.presentation.screens

import android.annotation.SuppressLint
import android.net.Uri
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.text.font.FontWeight
import org.toneshelf.presentation.components.LocalBottomOverlayHeight
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import org.toneshelf.R
import org.toneshelf.data.yandexmusic.YandexAccessToken
import org.toneshelf.data.yandexmusic.YandexAuthorization
import org.toneshelf.data.yandexmusic.YandexFailure
import org.toneshelf.data.yandexmusic.YandexMusic
import org.toneshelf.data.yandexmusic.YandexMusicException
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

@HiltViewModel
class MusicServicesSettingsViewModel @Inject constructor(
    private val yandexMusic: YandexMusic,
    val vk: org.toneshelf.data.vkmusic.VkMusic,
) : ViewModel() {
    internal val refresh = yandexMusic.refresh
    val profile = yandexMusic.profile
    val ready = yandexMusic.ready
    private val mutableBusy = MutableStateFlow(false)
    val busy = mutableBusy.asStateFlow()
    private val mutableError = MutableStateFlow<Int?>(null)
    val error = mutableError.asStateFlow()

    init {
        viewModelScope.launch { yandexMusic.restore() }
    }

    internal fun connect(token: YandexAccessToken) = runAction {
        yandexMusic.connect(token.token, token.expiresIn)
    }

    fun failedSignIn() {
        mutableError.value = R.string.yandex_music_sign_in_failed
    }

    fun disconnect() = runAction { yandexMusic.disconnect() }

    private fun runAction(block: suspend () -> Unit) {
        if (mutableBusy.value) return
        mutableBusy.value = true
        mutableError.value = null
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: YandexMusicException) {
                mutableError.value = e.reason.messageResource()
            } catch (_: Exception) {
                mutableError.value = R.string.yandex_music_request_failed
            } finally {
                mutableBusy.value = false
            }
        }
    }
}

internal fun YandexFailure.messageResource(): Int = when (this) {
    YandexFailure.TOKEN -> R.string.yandex_music_access_required
    YandexFailure.SUBSCRIPTION -> R.string.yandex_music_plus_required
    YandexFailure.NO_STREAM -> R.string.yandex_music_track_unavailable
    YandexFailure.REQUEST -> R.string.yandex_music_request_failed
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun MusicServicesSettingsScreen(viewModel: MusicServicesSettingsViewModel, onBack: () -> Unit) {
    val profile by viewModel.profile.collectAsStateWithLifecycle()
    val ready by viewModel.ready.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val error by viewModel.error.collectAsStateWithLifecycle()
    var signIn by remember { mutableStateOf<YandexAuthorization.Attempt?>(null) }

    Scaffold { insets ->
        Column(
            Modifier.fillMaxSize().padding(insets).verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp).padding(top = 12.dp, bottom = LocalBottomOverlayHeight.current + 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                FilledTonalIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.music_services_back))
                }
                Text(stringResource(R.string.music_services), Modifier.weight(1f),
                    style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold,
                    autoSize = TextAutoSize.StepBased(18.sp, 24.sp), maxLines = 2)
                ServiceHeaderArt()
            }
            val account = profile
            MusicAccountCard(
                name = stringResource(R.string.yandex_music),
                logo = R.drawable.ic_yandex_music,
                account = account?.let { it.name.ifBlank { it.uid.toString() } },
                description = stringResource(R.string.yandex_music_connect_description),
                connectText = stringResource(R.string.yandex_music_connect),
                onConnect = { signIn = YandexAuthorization.begin() },
                onDisconnect = viewModel::disconnect,
                refresh = viewModel.refresh,
                busy = !ready || busy,
                message = error ?: R.string.yandex_music_plus_required.takeIf { account?.hasPlus == false },
            )
            VkMusicSettings(viewModel.vk)
        }
    }
    signIn?.let { attempt ->
        YandexSignInDialog(
            attempt = attempt,
            onClose = { signIn = null },
            onResult = { token ->
                signIn = null
                if (token == null) viewModel.failedSignIn() else viewModel.connect(token)
            },
        )
    }
}

@SuppressLint("SetJavaScriptEnabled")
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun YandexSignInDialog(
    attempt: YandexAuthorization.Attempt,
    onClose: () -> Unit,
    onResult: (YandexAccessToken?) -> Unit,
) {
    val latestResult by rememberUpdatedState(onResult)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(stringResource(R.string.yandex_music)) },
                    navigationIcon = {
                        IconButton(onClick = onClose) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.music_services_back))
                        }
                    },
                )
            },
        ) { padding ->
            AndroidView(
                modifier = Modifier.fillMaxSize().padding(padding),
                factory = { context ->
                    WebView(context).apply {
                        settings.javaScriptEnabled = true
                        settings.domStorageEnabled = true
                        settings.allowFileAccess = false
                        settings.allowContentAccess = false
                        var completed = false
                        webViewClient = object : WebViewClient() {
                            private fun deliver(uri: Uri): Boolean {
                                if (!attempt.isCallback(uri)) return false
                                if (!completed) {
                                    completed = true
                                    latestResult(attempt.token(uri))
                                }
                                return true
                            }

                            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                                if (request.isForMainFrame && deliver(request.url)) return true
                                return !YandexAuthorization.allowsNavigation(request.url)
                            }

                            override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
                                deliver(Uri.parse(url))
                            }
                        }
                        loadUrl(attempt.url)
                    }
                },
                onRelease = { webView ->
                    webView.stopLoading()
                    webView.destroy()
                },
            )
        }
    }
}
