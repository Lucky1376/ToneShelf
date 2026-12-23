package org.toneshelf.presentation.screens

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.background
import androidx.annotation.OptIn
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.CircularWavyProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonColors
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.media3.common.util.UnstableApi
import org.toneshelf.R
import org.toneshelf.data.jiosaavn.JioSaavn
import org.toneshelf.data.jiosaavn.JioDownloadState
import org.toneshelf.data.jiosaavn.stateFor
import org.toneshelf.data.jiosaavn.JioTrack
import org.toneshelf.data.model.Song
import org.toneshelf.data.offline.OnlineDownloadFolderAccessException
import org.toneshelf.data.offline.OnlineDownloadFolders
import org.toneshelf.data.offline.OnlineDownloadSource
import org.toneshelf.data.soulseek.Soulseek
import org.toneshelf.data.soulseek.SoulseekMatch
import org.toneshelf.presentation.components.LocalBottomOverlayHeight
import org.toneshelf.presentation.components.SmartImage
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import javax.inject.Inject

@HiltViewModel
class OnlineSearchViewModel @Inject constructor(
    val jioSaavn: JioSaavn,
    val soulseek: Soulseek,
    val downloadFolders: OnlineDownloadFolders,
) : ViewModel() {
    private var queueJob: kotlinx.coroutines.Job? = null

    internal suspend fun cover(track: JioTrack): String? = try {
        jioSaavn.artworkUri(track)
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    internal fun play(tracks: List<JioTrack>, selected: JioTrack, playQueue: (List<Song>, Song) -> Unit) {
        queueJob?.cancel()
        queueJob = viewModelScope.launch {
            val artwork = cover(selected)
            val playable = tracks.map { track ->
                track.asSong(if (track.id == selected.id) artwork else jioSaavn.artworkReference(track))
            }
            playQueue(playable, playable.first { it.id == selected.asSong().id })
            val permits = Semaphore(4)
            coroutineScope {
                tracks.filter { it.id != selected.id }.map { track ->
                    async { permits.withPermit { cover(track) } }
                }.awaitAll()
            }
        }
    }

    internal fun download(action: suspend () -> Unit, feedback: (Int) -> Unit) {
        viewModelScope.launch {
            try {
                action()
                feedback(R.string.toneshelf_download_ready)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                feedback(R.string.jio_download_failed)
            }
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
internal fun OnlineSearchResults(
    source: OnlineDownloadSource,
    query: String,
    player: PlayerViewModel,
    viewModel: OnlineSearchViewModel = hiltViewModel(),
) {
    var loading by remember(source, query) { mutableStateOf(true) }
    var failure by remember(source, query) { mutableStateOf<Int?>(null) }
    var jioTracks by remember(source, query) { mutableStateOf<List<JioTrack>>(emptyList()) }
    var soulTracks by remember(source, query) { mutableStateOf<List<SoulseekMatch>>(emptyList()) }
    val context = LocalContext.current
    val downloads by viewModel.jioSaavn.downloads.collectAsStateWithLifecycle()
    val bottomPadding = maxOf(LocalBottomOverlayHeight.current, WindowInsets.ime.asPaddingValues().calculateBottomPadding())
    LaunchedEffect(source, query) {
        val term = query.trim()
        if (term.length < 2) {
            loading = false
            return@LaunchedEffect
        }
        delay(400)
        try {
            when (source) {
                OnlineDownloadSource.VK -> return@LaunchedEffect // VK has its own search in Services.
                OnlineDownloadSource.JIOSAAVN -> jioTracks = viewModel.jioSaavn.search(term)
                OnlineDownloadSource.SOULSEEK -> {
                    if (viewModel.soulseek.account().username.isBlank()) failure = R.string.toneshelf_soulseek_configure
                    else soulTracks = viewModel.soulseek.search(term)
                }
            }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            failure = R.string.jio_search_error
        } finally {
            loading = false
        }
    }
    when {
        loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            CircularProgressIndicator()
        }
        jioTracks.isEmpty() && soulTracks.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(stringResource(failure ?: if (query.trim().length < 2) R.string.toneshelf_search_more else R.string.jio_no_tracks))
        }
        else -> LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(top = 4.dp, bottom = bottomPadding + 16.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            items(jioTracks, key = { it.id }) { track ->
                val art by produceState<String?>(null, track.artwork) { value = viewModel.cover(track) }
                OnlineTrackRow(
                    title = track.title, subtitle = listOf(track.artist, track.album).filter(String::isNotBlank).joinToString(" · "),
                    artwork = art,
                    onPlay = {
                        viewModel.play(jioTracks, track) { queue, selected ->
                            player.showAndPlaySong(selected, queue, source.label)
                        }
                    },
                    downloadState = downloads.stateFor(track.id, track.title, track.artist),
                    onDownload = rememberOnlineDownloadAction(viewModel.downloadFolders, source) {
                        viewModel.jioSaavn.download(track)
                    },
                )
            }
            items(soulTracks, key = { it.user.length.toString() + ":" + it.user + it.path }) { track ->
                val download = rememberOnlineDownloadAction(viewModel.downloadFolders, source) {
                    viewModel.download({ viewModel.soulseek.download(track) {} }) { player.sendToast(context.getString(it)) }
                }
                OnlineTrackRow(track.filename, track.user, artwork = null, onPlay = null, onDownload = download)
            }
        }
    }
}

@Composable
private fun OnlineTrackRow(
    title: String,
    subtitle: String,
    artwork: String?,
    onPlay: (() -> Unit)?,
    downloadState: JioDownloadState? = null,
    onDownload: () -> Unit,
) {
    val shape = MaterialTheme.shapes.large
    val scheme = MaterialTheme.colorScheme
    val content: @Composable () -> Unit = {
        Row(
            Modifier.fillMaxWidth().padding(start = 10.dp, top = 8.dp, bottom = 8.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Surface(shape = MaterialTheme.shapes.medium, color = scheme.secondaryContainer) {
                Box(Modifier.size(52.dp), contentAlignment = Alignment.Center) {
                    if (artwork != null) SmartImage(artwork, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                    else Icon(Icons.Rounded.MusicNote, null, tint = scheme.onSecondaryContainer)
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            JioDownloadButton(downloadState, onDownload = onDownload)
        }
    }
    if (onPlay != null) Surface(onClick = onPlay, shape = shape, color = scheme.surfaceContainer, content = content)
    else Surface(shape = shape, color = scheme.surfaceContainer, content = content)
}


@Composable
internal fun rememberOnlineDownloadAction(
    folders: OnlineDownloadFolders,
    source: OnlineDownloadSource,
    onDownload: () -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val download by rememberUpdatedState(onDownload)
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            try {
                folders.select(source, uri)
                download()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, R.string.toneshelf_folder_error, Toast.LENGTH_SHORT).show()
            }
        }
    }
    return {
        scope.launch {
            try {
                folders.requireWritableFolder(source)
                download()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: OnlineDownloadFolderAccessException) {
                choose.launch(error.folder)
            } catch (_: Exception) {
                Toast.makeText(context, R.string.jio_download_failed, Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@kotlin.OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun JioDownloadButton(
    state: JioDownloadState?,
    colors: IconButtonColors = IconButtonDefaults.iconButtonColors(),
    onDownload: () -> Unit,
) {
    AnimatedContent(
        targetState = state,
        contentKey = { it?.let { download -> download::class } },
        label = "downloadStatus",
    ) { status ->
        val progress = status as? JioDownloadState.Downloading
        if (progress != null) {
            Box(
                Modifier.size(48.dp).clip(CircleShape).background(colors.containerColor),
                contentAlignment = Alignment.Center,
            ) {
                val fraction = progress.fraction
                if (fraction == null) CircularWavyProgressIndicator(Modifier.size(27.dp), color = colors.contentColor)
                else CircularWavyProgressIndicator(progress = { fraction }, modifier = Modifier.size(27.dp), color = colors.contentColor)
            }
        } else {
            IconButton(onClick = onDownload, enabled = status !is JioDownloadState.Saved, colors = colors) {
                when (status) {
                    is JioDownloadState.Saved -> Icon(Icons.Rounded.Check, stringResource(R.string.toneshelf_download_ready))
                    JioDownloadState.Failed -> Icon(Icons.Rounded.Refresh, stringResource(R.string.jio_download_failed))
                    else -> Icon(Icons.Rounded.Download, stringResource(R.string.jio_download))
                }
            }
        }
    }
}
