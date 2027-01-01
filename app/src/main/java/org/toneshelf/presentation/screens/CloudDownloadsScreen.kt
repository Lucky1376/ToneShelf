package org.toneshelf.presentation.screens

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsDraggedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import org.toneshelf.presentation.components.ConnectedChoiceRow
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.ui.graphics.graphicsLayer
import android.text.format.Formatter
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.HourglassTop
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.SaveAlt
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearWavyProgressIndicator
import org.toneshelf.presentation.components.LocalBottomOverlayHeight
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.toneshelf.data.offline.OnlineDownloadSource
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.data.offline.OfflineDownload
import org.toneshelf.data.offline.NavidromeDownloadQuality
import org.toneshelf.data.offline.NavidromeDownloadQueue
import org.toneshelf.data.offline.OfflineDownloadStatus
import org.toneshelf.presentation.components.rememberSyncedSliderState
import org.toneshelf.presentation.viewmodel.CloudDownloadsViewModel
import kotlin.math.roundToInt

@Composable
fun CloudDownloadsScreen(
    onBack: () -> Unit,
    playSaved: (android.net.Uri) -> Unit,
    viewModel: CloudDownloadsViewModel = hiltViewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val navidromeParallelism by viewModel.navidromeParallelism.collectAsStateWithLifecycle()
    val navidromeQuality by viewModel.navidromeDownloadQuality.collectAsStateWithLifecycle()
    var jioExpanded by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var jioToDelete by remember { mutableStateOf<org.toneshelf.data.jiosaavn.JioDownloadState.Saved?>(null) }
    val deleteScope = rememberCoroutineScope()
    val jioDownloads by viewModel.jioSaavn.downloads.collectAsStateWithLifecycle()
    val savedJio = remember(jioDownloads) {
        jioDownloads.values.filterIsInstance<org.toneshelf.data.jiosaavn.JioDownloadState.Saved>().distinctBy { it.uri }
    }
    val exportFolder by viewModel.exportFolder.collectAsStateWithLifecycle(initialValue = null)
    val deleteContext = LocalContext.current
    jioToDelete?.let { track ->
        AlertDialog(
            onDismissRequest = { jioToDelete = null },
            title = { Text(stringResource(R.string.delete_action)) },
            text = { Text(track.title) },
            confirmButton = {
                TextButton(onClick = {
                    jioToDelete = null
                    deleteScope.launch {
                        try {
                            viewModel.jioSaavn.deleteDownload(track)
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            Toast.makeText(deleteContext, R.string.toneshelf_folder_error, Toast.LENGTH_SHORT).show()
                        }
                    }
                }) { Text(stringResource(R.string.delete_action)) }
            },
            dismissButton = { TextButton(onClick = { jioToDelete = null }) { Text(stringResource(R.string.cancel)) } },
        )
    }
    val queueingAll by viewModel.queueingAll.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var confirmDownloadAll by rememberSaveable { mutableStateOf(false) }
    val folderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        uri?.let(viewModel::selectExportFolder)
    }
    LaunchedEffect(viewModel, context) {
        viewModel.feedback.collect { feedback ->
            val text = feedback.count?.let { context.getString(feedback.message, it) }
                ?: context.getString(feedback.message)
            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
        }
    }

    if (confirmDownloadAll) {
        AlertDialog(
            onDismissRequest = { confirmDownloadAll = false },
            title = { Text(stringResource(R.string.cloud_download_all_title)) },
            text = { Text(stringResource(R.string.cloud_download_all_description)) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDownloadAll = false
                    viewModel.downloadAll()
                }) { Text(stringResource(R.string.cloud_download_all_action)) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDownloadAll = false }) {
                    Text(stringResource(android.R.string.cancel))
                }
            }
        )
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.cloud_downloads_title),
                        fontWeight = FontWeight.Bold
                    )
                },
                navigationIcon = {
                    FilledTonalIconButton(
                        onClick = onBack,
                        colors = IconButtonDefaults.filledTonalIconButtonColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerHighest
                        )
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.ArrowBack,
                            contentDescription = stringResource(R.string.auth_cd_back)
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                )
            )
        }
    ) { scaffoldPadding ->
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = scaffoldPadding.calculateTopPadding() + 12.dp,
                end = 16.dp,
                bottom = maxOf(LocalBottomOverlayHeight.current, scaffoldPadding.calculateBottomPadding()) + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                StorageSummaryCard(
                    usedBytes = state.usedBytes + savedJio.sumOf { it.bytes },
                    completedCount = state.completed.size + savedJio.size,
                    totalCount = state.totalCount + savedJio.size
                )
            }

            item {
                Button(
                    onClick = { confirmDownloadAll = true },
                    enabled = !queueingAll,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Icon(Icons.Rounded.CloudDownload, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        stringResource(
                            if (queueingAll) R.string.cloud_download_queueing
                            else R.string.cloud_download_all_action
                        )
                    )
                }
            }

            item {
                NavidromeDownloadSettings(
                    parallelism = navidromeParallelism,
                    quality = navidromeQuality,
                    onParallelismChange = viewModel::setNavidromeParallelism,
                    onQualityChange = viewModel::setNavidromeDownloadQuality,
                )
            }

            item {
                ExportFolderCard(
                    folderName = exportFolder?.name,
                    onChoose = { folderPicker.launch(exportFolder?.uri) },
                    onClear = viewModel::clearExportFolder
                )
            }

            item {
                ToneShelfSettingsCard(stringResource(R.string.toneshelf_online_downloads)) {
                    OnlineDownloadSource.entries.forEachIndexed { index, source ->
                        if (index > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        OnlineDownloadFolderRow(source, viewModel)
                    }
                }
            }

            if (savedJio.isNotEmpty()) {
                item(key = "jiosaavn_downloads") {
                    OutlinedButton(onClick = { jioExpanded = !jioExpanded }, modifier = Modifier.fillMaxWidth()) {
                        Text(stringResource(R.string.cloud_downloads_section_count, "JioSaavn", savedJio.size))
                        val rotation by animateFloatAsState(
                            if (jioExpanded) 180f else 0f, tween(280), label = "downloadDisclosure"
                        )
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Rounded.ExpandMore, null, Modifier.graphicsLayer { rotationZ = rotation })
                    }
                }
            }

            if (jioExpanded) {
                items(savedJio, key = { "jio_${it.uri}" }) { track ->
                    Surface(
                        modifier = Modifier.animateItem(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Row(
                            Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(track.title, style = MaterialTheme.typography.titleMedium)
                                if (track.artist.isNotBlank()) Text(track.artist, style = MaterialTheme.typography.bodyMedium)
                                if (track.bytes > 0L) Text(android.text.format.Formatter.formatFileSize(LocalContext.current, track.bytes),
                                    style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(onClick = { playSaved(track.uri) }) {
                                Icon(Icons.Rounded.PlayArrow, stringResource(R.string.presentation_batch_d_cd_play_title, track.title))
                            }
                            IconButton(onClick = { jioToDelete = track }) {
                                Icon(Icons.Rounded.Delete, stringResource(R.string.delete_action))
                            }
                        }
                    }
                }
            }

            if (state.totalCount == 0 && savedJio.isEmpty()) {
                item { DownloadsEmptyState() }
            }

            if (state.active.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_active_section),
                        count = state.active.size
                    )
                }
                items(state.active, key = OfflineDownload::downloadId) { download ->
                    DownloadItemCard(download = download, onRemove = { viewModel.remove(download) })
                }
            }

            if (state.failed.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_failed_section),
                        count = state.failed.size
                    )
                }
                items(state.failed, key = OfflineDownload::downloadId) { download ->
                    DownloadItemCard(
                        download = download,
                        onRemove = { viewModel.remove(download) },
                        onRetry = { viewModel.retry(download) }
                    )
                }
            }

            if (state.completed.isNotEmpty()) {
                item {
                    SectionHeader(
                        title = stringResource(R.string.cloud_downloads_completed_section),
                        count = state.completed.size
                )
                }
                items(state.completed, key = OfflineDownload::downloadId) { download ->
                    DownloadItemCard(
                        download = download,
                        onRemove = { viewModel.remove(download) },
                        onExport = if (exportFolder != null && download.localPath != null) {
                            { viewModel.export(download) }
                        } else null
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportFolderCard(
    folderName: String?,
    onChoose: () -> Unit,
    onClear: () -> Unit
) {
    ElevatedCard(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
        Column(
            modifier = Modifier.padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                stringResource(R.string.cloud_download_export_folder_title),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.cloud_download_export_folder_description),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (folderName != null) {
                Text(
                    stringResource(R.string.cloud_download_export_folder_selected, folderName),
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            OutlinedButton(onClick = onChoose) {
                Text(
                    stringResource(
                        if (folderName == null) R.string.cloud_download_export_choose_folder
                        else R.string.cloud_download_export_change_folder
                    )
                )
            }
            if (folderName != null) {
                TextButton(onClick = onClear) {
                    Text(stringResource(R.string.cloud_download_export_disable))
                }
            }
        }
    }
}

@Composable
private fun NavidromeDownloadSettings(
    parallelism: Int,
    quality: NavidromeDownloadQuality,
    onParallelismChange: (Int) -> Unit,
    onQualityChange: (NavidromeDownloadQuality) -> Unit,
) {
    val maxParallel = NavidromeDownloadQueue.MAX_PARALLEL
    var draft by remember { mutableStateOf<Int?>(null) }
    val shown = draft ?: parallelism
    val queueLabel = stringResource(R.string.toneshelf_navidrome_download_limit)
    val mode = if (shown == 1) stringResource(R.string.toneshelf_navidrome_download_sequential)
        else stringResource(R.string.toneshelf_navidrome_download_parallel, shown)
    val colors = MaterialTheme.colorScheme

    val haptics = LocalHapticFeedback.current
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val dragged by interactions.collectIsDraggedAsState()
    val position by animateFloatAsState(
        shown.toFloat(),
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "Queue position",
    )
    val slider = rememberSyncedSliderState(
        value = position.coerceIn(1f, maxParallel.toFloat()),
        steps = maxParallel - 2,
        valueRange = 1f..maxParallel.toFloat(),
    )
    // Keep tick marks and discrete accessibility actions while allowing spring frames between steps.
    androidx.compose.runtime.SideEffect { slider.shouldAutoSnap = false }
    val thumbScale by animateFloatAsState(
        if (pressed || dragged) 1.24f else 1f,
        spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "Queue thumb",
    )

    ToneShelfSettingsCard(queueLabel) {
        Column {
            AnimatedContent(mode, label = "Queue size") { label ->
                Text(label, color = colors.primary, style = MaterialTheme.typography.titleSmall)
            }
            Slider(
                state = slider,
                interactionSource = interactions,
                onValueChange = { position ->
                    val next = position.roundToInt()
                    if (next != (draft ?: parallelism)) {
                        draft = next
                        haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                    }
                },
                onValueChangeFinished = {
                    draft?.takeIf { it != parallelism }?.let(onParallelismChange)
                    draft = null
                },
                modifier = Modifier.fillMaxWidth().semantics {
                    contentDescription = queueLabel
                    stateDescription = mode
                },
                thumb = {
                    SliderDefaults.Thumb(
                        interactionSource = interactions,
                        modifier = Modifier.graphicsLayer { scaleY = thumbScale },
                    )
                },
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 4.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                for (value in listOf(1, maxParallel)) {
                    Text("$value", style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
                }
            }
        }

        Text(
            text = stringResource(R.string.toneshelf_navidrome_download_quality),
            style = MaterialTheme.typography.titleSmall,
        )
        ConnectedChoiceRow(NavidromeDownloadQuality.entries, quality, onQualityChange) { option ->
            Text(
                text = if (option == NavidromeDownloadQuality.ORIGINAL) {
                    stringResource(R.string.toneshelf_navidrome_download_original)
                } else {
                    stringResource(R.string.toneshelf_navidrome_download_mp3, option.bitrateKbps)
                },
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.labelMedium,
            )
        }
        Text(
            text = stringResource(R.string.toneshelf_navidrome_download_quality_hint),
            style = MaterialTheme.typography.bodySmall,
            color = colors.onSurfaceVariant,
        )
    }
}

@Composable
private fun StorageSummaryCard(usedBytes: Long, completedCount: Int, totalCount: Int) {
    val context = LocalContext.current
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(28.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.primaryContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(R.string.cloud_downloads_storage_used),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = Formatter.formatShortFileSize(context, usedBytes),
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = stringResource(
                        R.string.cloud_downloads_storage_summary,
                        completedCount,
                        totalCount
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.72f)
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Text(
        text = stringResource(R.string.cloud_downloads_section_count, title, count),
        style = MaterialTheme.typography.titleMedium,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onSurface,
        modifier = Modifier.padding(start = 8.dp, top = 8.dp)
    )
}

@Composable
private fun DownloadItemCard(
    download: OfflineDownload,
    onRemove: () -> Unit,
    onRetry: (() -> Unit)? = null,
    onExport: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val visual = download.status.visual()
    ElevatedCard(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.elevatedCardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainer
        )
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 16.dp, end = 8.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(46.dp)
                    .background(visual.containerColor(), CircleShape),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = visual.icon,
                    contentDescription = null,
                    tint = visual.contentColor()
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = download.title.ifBlank {
                        stringResource(R.string.cloud_downloads_unknown_track)
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = download.provider.replaceFirstChar { it.uppercase() },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = statusText(download, context),
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (download.status == OfflineDownloadStatus.FAILED) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (download.status == OfflineDownloadStatus.DOWNLOADING) {
                    Spacer(Modifier.height(8.dp))
                    val progress = download.progress
                    if (progress != null) {
                        LinearWavyProgressIndicator(
                            progress = { progress },
                            modifier = Modifier.fillMaxWidth()
                        )
                    } else {
                        LinearWavyProgressIndicator(modifier = Modifier.fillMaxWidth())
                    }
                }
            }
            onRetry?.let {
                IconButton(onClick = it) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = stringResource(R.string.cloud_download_retry),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
            onExport?.let {
                IconButton(onClick = it) {
                    Icon(
                        Icons.Rounded.SaveAlt,
                        contentDescription = stringResource(R.string.cloud_download_export_copy)
                    )
                }
            }
            IconButton(onClick = onRemove) {
                Icon(
                    Icons.Rounded.Delete,
                    contentDescription = stringResource(R.string.cloud_remove_download),
                    tint = MaterialTheme.colorScheme.error
                )
            }
        }
    }
}

@Composable
private fun DownloadsEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 56.dp, horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            Icons.Rounded.CloudDownload,
            contentDescription = null,
            modifier = Modifier.size(64.dp),
            tint = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(16.dp))
        Text(
            stringResource(R.string.cloud_downloads_empty_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold
        )
        Spacer(Modifier.height(6.dp))
        Text(
            stringResource(R.string.cloud_downloads_empty_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private data class DownloadVisual(
    val icon: ImageVector,
    val containerColor: @Composable () -> Color,
    val contentColor: @Composable () -> Color
)

@Composable
private fun OfflineDownloadStatus.visual(): DownloadVisual = when (this) {
    OfflineDownloadStatus.COMPLETE -> DownloadVisual(
        Icons.Rounded.CheckCircle,
        { MaterialTheme.colorScheme.secondaryContainer },
        { MaterialTheme.colorScheme.onSecondaryContainer }
    )
    OfflineDownloadStatus.QUEUED -> DownloadVisual(
        Icons.Rounded.HourglassTop,
        { MaterialTheme.colorScheme.tertiaryContainer },
        { MaterialTheme.colorScheme.onTertiaryContainer }
    )
    OfflineDownloadStatus.DOWNLOADING -> DownloadVisual(
        Icons.Rounded.CloudDownload,
        { MaterialTheme.colorScheme.primaryContainer },
        { MaterialTheme.colorScheme.onPrimaryContainer }
    )
    OfflineDownloadStatus.FAILED -> DownloadVisual(
        Icons.Rounded.Error,
        { MaterialTheme.colorScheme.errorContainer },
        { MaterialTheme.colorScheme.onErrorContainer }
    )
}

@Composable
private fun statusText(download: OfflineDownload, context: android.content.Context): String =
    when (download.status) {
        OfflineDownloadStatus.COMPLETE -> context.getString(
            R.string.cloud_downloads_downloaded_size,
            Formatter.formatShortFileSize(context, download.bytesDownloaded)
        )
        OfflineDownloadStatus.QUEUED -> context.getString(R.string.cloud_download_queued)
        OfflineDownloadStatus.DOWNLOADING -> download.progress?.let {
            context.getString(R.string.cloud_download_progress, (it * 100).toInt())
        } ?: context.getString(R.string.cloud_downloading)
        OfflineDownloadStatus.FAILED -> download.errorMessage
            ?.takeIf(String::isNotBlank)
            ?: context.getString(R.string.cloud_downloads_failed_fallback)
    }

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun OnlineDownloadFolderRow(source: OnlineDownloadSource, viewModel: CloudDownloadsViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val folder by viewModel.onlineFolders.folder(source).collectAsStateWithLifecycle(initialValue = null)
    val choose = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) scope.launch {
            try {
                viewModel.onlineFolders.select(source, uri)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                Toast.makeText(context, R.string.toneshelf_folder_error, Toast.LENGTH_SHORT).show()
            }
        }
    }
    val haptics = LocalHapticFeedback.current
    Text(source.label, style = MaterialTheme.typography.titleMedium)
    val path = folder?.let {
        if (it.uri.authority == "com.android.externalstorage.documents") {
            val document = android.provider.DocumentsContract.getTreeDocumentId(it.uri)
            val volume = document.substringBefore(':')
            val relative = document.substringAfter(':', "")
            listOf(if (volume == "primary") "/storage/emulated/0" else "/storage/$volume", relative)
                .filter(String::isNotEmpty).joinToString("/")
        } else it.uri.toString()
    } ?: source.defaultPath
    AnimatedContent(path, label = "downloadFolder") { destination ->
        Text(destination, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        FilledTonalButton(
            shapes = ButtonDefaults.shapes(),
            onClick = {
                haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
                choose.launch(folder?.uri)
            },
        ) {
            Icon(Icons.Rounded.Folder, null, Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text(stringResource(R.string.toneshelf_choose_folder))
        }
        if (folder != null) TextButton(onClick = {
            haptics.performHapticFeedback(HapticFeedbackType.ContextClick)
            scope.launch { viewModel.onlineFolders.clear(source) }
        }) {
            Text(stringResource(R.string.toneshelf_default_folder))
        }
    }
}
