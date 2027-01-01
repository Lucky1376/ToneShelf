package pixelplayer.desktop.ui

import pixelplayer.desktop.audio.isNetworkAudio
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.animation.core.snap
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.selected
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.online.downloadId
import pixelplayer.desktop.i18n.currentLocale

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.*
import pixelplayer.desktop.chaptersAt
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.isCtrlPressed
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sin
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextAlign
import java.nio.file.Files
import java.util.Locale
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.RepeatMode
import pixelplayer.desktop.LyricsAnchor
import pixelplayer.desktop.LyricsTextAlignment
import pixelplayer.desktop.LyricsView
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.LyricsLocation
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.online.isJioSaavnStream

internal data class ArtistOption(
    val name: String,
    val key: String,
    val avatar: (@Composable () -> Unit)? = null,
)

@OptIn(ExperimentalSharedTransitionApi::class)
@Composable
internal fun PlayerStage(
    state: PlayerState,
    model: PlayerModel,
    cover: CoverData?,
    stage: Stage,
    onStage: (Stage) -> Unit,
    editTrack: (Track) -> Unit,
    modifier: Modifier = Modifier,
    openAlbum: (() -> Unit)? = null,
    artists: List<ArtistOption> = emptyList(),
    openArtist: (String) -> Unit = {},
) {
    val colors = MaterialTheme.colorScheme
    val current = state.current
    val animated = LocalPixelMotion.current
    val liveStage = if (stage == Stage.Lyrics && current == null) Stage.Now else stage
    val appearance = state.appearance
    val changingShape = rememberArtworkOutline(appearance.artworkShape, appearance.artworkCornerRadiusDp.dp,
        appearance.artworkPetalCount, compact = liveStage != Stage.Now)
    Column(modifier.fillMaxSize().clipToBounds()) {
        val timeline = rememberLyricTimeline(state, model)
        PlaybackCapsule(state, model, liveStage, timeline, onStage, editTrack)
        Surface(
            modifier = Modifier.fillMaxWidth().weight(1f), shape = LargeCorner,
            color = if (current != null) colors.primaryContainer else colors.surfaceContainerLow,
            contentColor = if (current != null) colors.onPrimaryContainer else colors.onSurface,
        ) {
            Column(Modifier.fillMaxSize().padding(16.dp)) {
                Row(
                    Modifier.fillMaxWidth().padding(bottom = 9.dp).height(36.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                ) {
                    AnimatedVisibility(
                        liveStage != Stage.Now,
                        enter = if (animated) expandHorizontally(spatialMotion(true)) + fadeIn() else EnterTransition.None,
                        exit = if (animated) shrinkHorizontally(spatialMotion(true)) + fadeOut() else ExitTransition.None,
                    ) {
                        ToolIcon(Glyph.Back, tr("Сейчас играет"), Modifier.size(36.dp), tint = LocalContentColor.current) { onStage(Stage.Now) }
                    }
                    AnimatedContent(
                        liveStage, Modifier.weight(1f).padding(start = 4.dp),
                        transitionSpec = { routeEnter(animated) togetherWith routeExit(animated) }, label = "Player stage title",
                    ) { target ->
                        Text(
                            when (target) { Stage.Now -> tr("Сейчас играет"); Stage.Lyrics -> tr("Текст"); Stage.Queue -> tr("Очередь") },
                            style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    val iconTint = LocalContentColor.current
                    org.toneshelf.connect.sendableSong(model.links)?.takeIf { it.id == current?.path }?.let { song ->
                        DownloadTooltip(model.links.t("Отправить на устройство", "Send to device")) {
                            org.toneshelf.connect.SendTrackButton(model.links, song, Modifier.size(36.dp),
                                IconButtonDefaults.filledTonalIconButtonColors(containerColor = Color.Transparent, contentColor = iconTint))
                        }
                    }
                    DownloadTooltip(model.links.t("Слушать вместе", "Listen together")) {
                        MaterialTheme(colorScheme = colors.copy(surfaceContainerHigh = Color.Transparent, onSurface = iconTint)) {
                            org.toneshelf.connect.LinkButton(model.links, Modifier.size(36.dp))
                        }
                    }
                    if (current != null && !current.live) SongCardAction(state, model, includeLine = liveStage == Stage.Lyrics)
                }
                SharedTransitionLayout(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    AnimatedContent(
                        liveStage,
                        modifier = Modifier.fillMaxSize(),
                        transitionSpec = { routeEnter(animated) togetherWith routeExit(animated) },
                        label = "Player and lyrics",
                    ) { route ->
                        val artworkModifier = if (current != null && animated) Modifier.sharedElement(
                            sharedContentState = rememberSharedContentState("player-artwork"),
                            animatedVisibilityScope = this@AnimatedContent,
                            boundsTransform = BoundsTransform { _, _ -> spatialMotion(true) },
                        ) else Modifier
                        when (route) {
                            Stage.Now -> NowPlayingBody(state, model, cover, artworkModifier, changingShape, openAlbum, artists, openArtist)
                            Stage.Lyrics -> LyricsPane(state, model, timeline) { scale ->
                                NowChip(state, cover, artworkModifier.coverSwipe(model, current?.path.orEmpty()), changingShape,
                                    openAlbum, artists, openArtist, scale = scale, spinArtwork = state.playback.lyricsSpinArtwork)
                            }
                            Stage.Queue -> QueuePane(state, model, cover, artworkModifier, changingShape, openAlbum, artists, openArtist)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun NowPlayingBody(
    state: PlayerState,
    model: PlayerModel,
    cover: CoverData?,
    artworkModifier: Modifier,
    artworkShape: State<Shape>,
    openAlbum: (() -> Unit)?,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val current = state.current
    if (current == null) {
        Column(
            Modifier.fillMaxSize().padding(horizontal = 10.dp), horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Cover(null, Modifier.size(124.dp), Blossom, largePlaceholder = true)
            Spacer(Modifier.height(20.dp))
            val room by model.links.state.collectAsState()
            if (room.host != null) {
                Text(room.roomTitle, style = MaterialTheme.typography.titleLarge)
                Text(if (room.allowed) model.links.t("Выберите трек из медиатеки", "Choose a track from your library")
                    else model.links.t("Ожидаем трек ведущего…", "Waiting for the host…"), color = colors.onSurfaceVariant)
            } else {
                Text(tr("Пока тишина"), style = MaterialTheme.typography.titleLarge)
                Text(tr("Выбери трек из медиатеки"), style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(17.dp))
                FilledTonalButton(onClick = { selectAudio()?.let(model::openFile) }) { Text(tr("Открыть файл")) }
            }
        }
        return
    }
    val frame = PlayerTrackFrame(current, cover)
    val trackTransition = androidx.compose.animation.core.updateTransition(frame, label = "Playing track")
    val animated = LocalPixelMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = isLandscapePlayer(maxWidth.value, maxHeight.value)
        val short = maxHeight < 510.dp
        val placeArt: @Composable (Modifier) -> Unit = { bounds ->
            Box(artworkModifier.then(bounds).coverSwipe(model, current.path)
                .clipArtwork(artworkShape).playerLink(tr("Открыть альбом"), openAlbum, showHover = false)) {
                trackTransition.AnimatedContent(
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = { trackEnter(animated) togetherWith trackExit(animated) },
                    contentKey = { it.track.path },
                ) { displayed ->
                    Cover(displayed.cover, Modifier.fillMaxSize().clipArtwork(artworkShape), null, displayed.track, true)
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { bounds ->
            Column(bounds) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    trackTransition.AnimatedContent(
                        modifier = Modifier.weight(1f).clipToBounds(),
                        transitionSpec = { trackEnter(animated) togetherWith trackExit(animated) },
                        contentKey = { it.track.path },
                    ) { displayed ->
                        TrackLabel(displayed.track, Modifier.fillMaxWidth(), large = true,
                            artists = artists.takeIf { displayed.track.path == current.path }.orEmpty(), openArtist = openArtist)
                    }
                    PlayerDownloadAction(state, model)
                }
                Spacer(Modifier.height(if (landscape) 10.dp else 4.dp))
                SeekBar(state, model, showFile = state.appearance.fileInfo)
                Transport(state, model, if (short) 57.dp else 72.dp)
                Spacer(Modifier.height(if (short) 4.dp else 8.dp))
                SecondaryControls(state, model)
                VolumeControl(state, model, short)
            }
        }
        val width = maxWidth
        val height = maxHeight
        if (landscape) {
            val artworkSize = minOf(height, width * .50f, 478.dp)
            Row(
                Modifier.fillMaxSize().padding(horizontal = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(24.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                placeArt(Modifier.size(artworkSize))
                controls(Modifier.widthIn(max = 410.dp).weight(1f, fill = false))
            }
        } else {
            Layout(content = {
                placeArt(Modifier.fillMaxSize())
                controls(Modifier.fillMaxWidth())
            }, modifier = Modifier.fillMaxSize()) { parts, bounds ->
                val panelWidth = bounds.maxWidth
                val panelHeight = bounds.maxHeight
                val controlWidth = panelWidth.coerceAtMost(442.dp.roundToPx())
                val control = parts[1].measure(Constraints.fixedWidth(controlWidth).copy(maxHeight = panelHeight))
                val gap = 11.dp.roundToPx().coerceAtMost((panelHeight - control.height).coerceAtLeast(0))
                val edge = playerArtworkEdge(panelWidth.toDp().value, panelHeight.toDp().value, (control.height + gap).toDp().value)
                    .dp.roundToPx().coerceIn(0, minOf(panelWidth, panelHeight - control.height - gap))
                val artwork = parts[0].measure(Constraints.fixed(edge, edge))
                layout(panelWidth, panelHeight) {
                    val top = (panelHeight - artwork.height - gap - control.height) / 2
                    artwork.placeRelative((panelWidth - artwork.width) / 2, top)
                    control.placeRelative((panelWidth - control.width) / 2, top + artwork.height + gap)
                }
            }
        }
    }
}

internal data class PlayerTrackFrame(val track: Track, val cover: CoverData?)

@Composable
internal fun TrackLabel(
    track: Track,
    modifier: Modifier = Modifier,
    large: Boolean = false,
    artists: List<ArtistOption> = emptyList(),
    openArtist: (String) -> Unit = {},
) {
    Column(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(track.displayTitle(), Modifier.weight(1f, fill = false),
                style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            TrackDownloadBadge(track)
        }
        PlayerArtistLabel(
            track, artists, openArtist,
            if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelSmall,
        )
    }
}

@Composable
internal fun PlayerArtistLabel(
    track: Track,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
    style: TextStyle,
    color: Color = LocalContentColor.current.copy(alpha = .80f),
) {
    var chooser by remember(track.path) { mutableStateOf(false) }
    val click: (() -> Unit)? = when (artists.size) {
        0 -> null
        1 -> { { openArtist(artists.single().key) } }
        else -> { { chooser = true } }
    }
    Box {
        Text(track.displayArtist(), Modifier.clip(RoundedCornerShape(8.dp))
            .playerLink(if (artists.size > 1) tr("Выбрать исполнителя") else tr("Открыть исполнителя"), click)
            .padding(horizontal = 4.dp, vertical = 2.dp),
            style = style, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
        PlayerMenu(chooser, { chooser = false }) {
            artists.forEach { artist ->
                PlayerMenuItem(text = { Text(artist.name) }, leadingIcon = artist.avatar, onClick = {
                    chooser = false
                    openArtist(artist.key)
                })
            }
        }
    }
}

@Composable
internal fun Modifier.playerLink(label: String, action: (() -> Unit)?, showHover: Boolean = true): Modifier {
    if (action == null) return this
    val link = pointerHoverIcon(PointerIcon.Hand)
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val tint = LocalContentColor.current
    val highlight = (focused && LocalKeyboardFocus.current) || (hovered && showHover)
    val hover by animateColorAsState(tint.copy(alpha = if (highlight) .15f else 0f),
        spatialMotion(LocalPixelMotion.current), label = "Player link")
    return link.pressMotion(interaction, .975f).drawWithContent { drawContent(); drawRect(hover) }
        .clickable(interactionSource = interaction, indication = if (showHover) LocalIndication.current else null,
            onClickLabel = label, onClick = action)
}

@Composable
internal fun PlayerDownloadAction(state: PlayerState, model: PlayerModel) {
    val track = state.current ?: return
    if (track.live) {
        org.toneshelf.connect.RoomDownloadButton(model.links, Modifier.size(42.dp))
        return
    }
    val key = model.serverDownloadKey(track.path)
    if (key == null) {
        val vkTrack = model.vkTrack(track.path)
        if (vkTrack == null) JioSaavnDownloadAction(state, model, track)
        else {
            val transfer by model.vkDownload.collectAsState()
            val active = transfer
            val status = when {
                vkTrack.downloadId in state.vkDownloaded -> null
                active?.id == vkTrack.downloadId -> PlayerDownloadStatus.Progress(active.progress)
                else -> PlayerDownloadStatus.Button(enabled = active == null, label = tr("Скачать"))
            }
            key(track.path) {
                PlayerDownloadControl(status) { model.downloadVk(vkTrack) }
            }
        }
        return
    }

    val transfer = remember(state.offlineTransfers, key) {
        state.offlineTransfers.firstOrNull { it.key == key }
    }
    val status = when {
        track.path in state.downloadedPaths -> null
        transfer?.active == true -> {
            val progress = if (transfer.total > 0) {
                (transfer.received.toDouble() / transfer.total).toFloat().coerceIn(0f, 1f)
            } else null
            PlayerDownloadStatus.Progress(progress)
        }
        transfer != null && transfer.failure == null -> {
            val label = if (transfer.waiting) tr("Ожидает подключения") else tr("В очереди")
            PlayerDownloadStatus.Button(enabled = false, label = label)
        }
        else -> PlayerDownloadStatus.Button(enabled = true, label = tr("Скачать"))
    }
    key(track.path) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerDownloadControl(status) { model.download(track) }
            if (track.path in state.queuedStandaloneDownloadPaths && transfer?.failure == null && status != null) {
                val label = tr("Отменить загрузку")
                DownloadTooltip(label) {
                    ToolIcon(Glyph.Close, label, Modifier.size(36.dp), onClick = { model.cancelStandaloneDownload(key) })
                }
            }
        }
    }
}

@Composable
private fun JioSaavnDownloadAction(state: PlayerState, model: PlayerModel, track: Track) {
    val match = model.jioSaavnMatch(track.path) ?: return
    val transfer by model.jioSaavnDownload.collectAsState()
    val failure by model.failedJioSaavnDownload.collectAsState()
    val active = transfer
    val status = when {
        match.id in state.jioSaavnDownloaded -> null
        active?.match?.id == match.id -> PlayerDownloadStatus.Progress(active.progress)
        failure == match.id -> PlayerDownloadStatus.Button(active == null, tr("Повторить"), Glyph.Refresh)
        else -> PlayerDownloadStatus.Button(enabled = active == null, label = tr("Скачать"))
    }
    key(track.path) {
        PlayerDownloadControl(status) { model.downloadJioSaavn(match) }
    }
}

private sealed interface PlayerDownloadStatus {
    data class Button(val enabled: Boolean, val label: String, val glyph: Glyph = Glyph.Download) : PlayerDownloadStatus
    data class Progress(val fraction: Float?) : PlayerDownloadStatus
}

@Composable
private fun PlayerDownloadControl(status: PlayerDownloadStatus?, onClick: () -> Unit) {
    val motion = LocalPixelMotion.current
    var wasDownloading by remember { mutableStateOf(false) }
    SideEffect {
        if (status != null) wasDownloading = status is PlayerDownloadStatus.Progress
    }
    LaunchedEffect(status == null, motion) {
        if (status == null && wasDownloading) {
            if (motion) delay(380)
            wasDownloading = false
        }
    }
    val finishing = status == null && wasDownloading && motion
    val displayedStatus = if (finishing) PlayerDownloadStatus.Progress(1f) else status
    AnimatedVisibility(
        visible = displayedStatus != null,
        enter = if (motion) fadeIn(tween(160)) + expandHorizontally(tween(180), clip = false) else EnterTransition.None,
        exit = if (motion) fadeOut(tween(140)) + shrinkHorizontally(tween(180), clip = false) else ExitTransition.None,
    ) {
        AnimatedContent(
            targetState = displayedStatus,
            modifier = Modifier.size(46.dp),
            contentKey = {
                when (it) {
                    null, is PlayerDownloadStatus.Button -> "button"
                    is PlayerDownloadStatus.Progress -> if (it.fraction == null) "waiting" else "progress"
                }
            },
            transitionSpec = {
                if (motion) fadeIn(tween(160)) togetherWith fadeOut(tween(120))
                else EnterTransition.None togetherWith ExitTransition.None
            },
            label = "Player download",
        ) { displayed ->
            when (displayed) {
                is PlayerDownloadStatus.Button -> FilledTonalIconButton(
                    onClick = onClick,
                    enabled = displayed.enabled && (status as? PlayerDownloadStatus.Button)?.enabled == true,
                    modifier = Modifier.fillMaxSize(),
                    colors = IconButtonDefaults.filledTonalIconButtonColors(
                        containerColor = MaterialTheme.colorScheme.secondaryContainer,
                        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    ),
                ) { PixelIcon(displayed.glyph, displayed.label) }
                is PlayerDownloadStatus.Progress -> PlayerDownloadProgress(displayed.fraction)
                null -> Unit
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PlayerDownloadProgress(progress: Float?) {
    val motion = LocalPixelMotion.current
    val label = tr("Скачивается")
    val colors = MaterialTheme.colorScheme
    val tint = colors.onSecondaryContainer
    Box(
        Modifier.fillMaxSize().clip(CircleShape).background(colors.secondaryContainer)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        val indicator = Modifier.fillMaxSize().padding(3.dp)
        when {
            progress != null && motion -> {
                var target by remember { mutableFloatStateOf(0f) }
                SideEffect { target = progress }
                val arc = animateFloatAsState(
                    targetValue = target,
                    animationSpec = spring(dampingRatio = 1f, stiffness = 500f, visibilityThreshold = .001f),
                    label = "Download progress",
                )
                val percent by remember { derivedStateOf { (arc.value.coerceIn(0f, 1f) * 100).roundToInt() } }
                CircularWavyProgressIndicator(progress = { arc.value.coerceIn(0f, 1f) }, modifier = indicator, color = tint)
                Text("$percent%", color = tint, style = MaterialTheme.typography.labelSmall)
            }
            progress != null -> {
                CircularWavyProgressIndicator(
                    progress = { progress },
                    modifier = indicator,
                    amplitude = { 0f },
                    waveSpeed = 0.dp,
                    color = tint,
                )
                Text("${(progress * 100).roundToInt()}%", color = tint, style = MaterialTheme.typography.labelSmall)
            }
            motion -> CircularWavyProgressIndicator(modifier = indicator, color = tint)
            else -> PixelIcon(Glyph.Download, null, tint = tint)
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SeekBar(state: PlayerState, model: PlayerModel, showFile: Boolean = false, tight: Boolean = false,
                     showTimes: Boolean = true, showSlider: Boolean = true) {
    val colors = MaterialTheme.colorScheme
    if (state.audio.playing && state.audio.buffering) {
        Box(Modifier.fillMaxWidth().height(29.dp), contentAlignment = Alignment.Center) {
            LinearWavyProgressIndicator(Modifier.fillMaxWidth(), color = colors.onPrimaryContainer)
        }
        Text(tr("Загрузка аудио…"), Modifier.padding(bottom = if (tight) 0.dp else 8.dp),
            style = MaterialTheme.typography.labelSmall)
        return
    }
    val duration = state.audio.durationMs.takeIf { it > 0 } ?: (state.current?.durationMs ?: 0L)
    val color = colors.onPrimaryContainer
    val canSeek = org.toneshelf.connect.canControlPlayer(model.links)
    var drag by remember(state.current?.path, canSeek) { mutableStateOf<Float?>(null) }
    val position = model.collectPlaybackPosition(state.current?.path)
    val elapsedSeconds by remember(position, duration, canSeek, state.current?.path) {
        derivedStateOf(structuralEqualityPolicy()) {
            ((drag?.let { (it * duration).toLong() } ?: position.value).coerceAtLeast(0L)) / 1000
        }
    }
    val waveform = if (state.appearance.realWaveform) model.waveform.collectAsState().value
        ?.takeIf { it.first == state.current?.path }?.second else null
    val markers = remember(state.moments, state.current?.path) {
        val key = state.current?.path?.let(model::playlistEntry)
        state.moments.filter { it.path == key }
    }
    val thumb = (state.appearance.seekThicknessDp * .68f).coerceAtLeast(6f).dp
    if (showSlider) WavySliderExpressive(
        modifier = Modifier.drawWithContent {
            drawContent()
            if (duration > 0) {
                fun x(ms: Long) = thumb.toPx() + (size.width - 2 * thumb.toPx()) * (ms.toFloat() / duration).coerceIn(0f, 1f)
                val y = 3.dp.toPx()
                markers.forEach { drawCircle(color, y, Offset(x(it.atMs), y)) }
                state.section?.let {
                    val a = Offset(x(it.startMs), y)
                    val b = Offset(x(it.endMs), y)
                    drawLine(colors.tertiary, a, b, 2.dp.toPx())
                    drawCircle(colors.tertiary, y, a)
                    drawCircle(colors.tertiary, y, b)
                }
            }
        },
        waveform = waveform,
        value = { drag ?: if (duration > 0) (position.value.toFloat() / duration).coerceIn(0f, 1f) else 0f },
        onValueChange = { drag = it },
        onValueCommit = {
            model.seek((it.toDouble() * duration).toLong())
            drag = null
        },
        enabled = duration > 0 && canSeek,
        isPlaying = state.audio.playing && state.appearance.wavySeek && !state.appearance.realWaveform && !state.desktop.game,
        motionEnabled = LocalPixelMotion.current,
        activeTrackColor = color,
        inactiveTrackColor = color.copy(alpha = .28f),
        thumbColor = color,
        strokeWidth = state.appearance.seekThicknessDp.dp,
        thumbRadius = thumb,
        semanticsLabel = tr("Позиция воспроизведения"),
    )
    if (!showTimes) return
    Row(Modifier.fillMaxWidth().padding(bottom = if (tight) 0.dp else 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(formatClock(elapsedSeconds * 1000), style = MaterialTheme.typography.labelSmall)
        val track = state.current
        if (canSeek && !state.fileInfo?.chapters.isNullOrEmpty()) {
            val chapters by remember(state.fileInfo, state.shelf.chapters, track?.path, position) {
                derivedStateOf { state.chaptersAt(position.value) }
            }
            chapters?.let { list ->
                var open by remember(list.mediaId) { mutableStateOf(false) }
                fun name(index: Int): String = list.chapters.getOrNull(index)?.title?.ifEmpty { tr("Глава {0}", index + 1) }
                    ?: tr("Главы")
                Text(name(list.currentIndex), Modifier.weight(1.4f, fill = false).padding(horizontal = 4.dp)
                    .clip(CircleShape).background(colors.secondaryContainer)
                    .clickable(onClickLabel = tr("Показать главы")) { open = true }
                    .padding(horizontal = 10.dp, vertical = 5.dp), color = colors.onSecondaryContainer,
                    style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (open) AlertDialog(
                    onDismissRequest = { open = false },
                    title = {
                        pixelplayer.desktop.ui.MenuPresence()
                         Text(tr("Главы")) },
                    text = {
                        LazyColumn(
                            Modifier.width(380.dp).heightIn(max = 360.dp),
                            state = rememberLazyListState((list.currentIndex - 2).coerceAtLeast(0)),
                            verticalArrangement = Arrangement.spacedBy(3.dp)
                        ) {
                            itemsIndexed(list.chapters) { i, chapter ->
                                Surface(
                                    selected = i == list.currentIndex,
                                    onClick = { open = false; model.seek(chapter.startMs) },
                                    shape = RoundedCornerShape(14.dp),
                                    color = if (i == list.currentIndex) colors.secondaryContainer else colors.surfaceContainerHigh
                                ) {
                                    Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                        Text(name(i), Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                                        Text(formatClock(chapter.startMs), style = MaterialTheme.typography.labelLarge)
                                    }
                                }
                            }
                        }
                    },
                    confirmButton = { TextButton(onClick = { open = false }) { Text(tr("Закрыть")) } }
                )
            }
        }
        if (showFile && track?.live == true) {
            val link by model.links.state.collectAsState()
            Text(
                link.roomTitle.ifBlank { link.now.by },
                Modifier.weight(1f, fill = false).padding(horizontal = 6.dp)
                    .clip(CircleShape).background(colors.onPrimaryContainer.copy(alpha = .13f))
                    .playerLink(model.links.t("Открыть подключение", "Open connection"), { model.links.open() })
                    .padding(horizontal = 10.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        } else if (showFile && track != null) {
            val info = state.fileInfo
            var open by remember(track.path) { mutableStateOf(false) }
            val codec = info?.codec?.uppercase(Locale.ROOT)
            val location = model.trackLocation(track)
            val rate = info?.sampleRateHz?.takeIf { it > 0 }?.let {
                if (it % 1000 == 0) tr("{0} кГц", it / 1000) else String.format(currentLocale, tr("%.1f кГц"), it / 1000f)
            }
            val depth = info?.bitDepth?.takeIf { it > 0 }?.let { tr("{0} бит", it) }
            val bitrate = info?.bitrateKbps?.takeIf { it > 0 }?.let { tr("{0} кбит/с", it) }
                Box(Modifier.weight(1f, fill = false).padding(horizontal = 6.dp)) {
                    Text(
                        listOfNotNull(codec, rate, depth, bitrate).joinToString(" · ")
                            .ifEmpty { tr("Расположение трека") },
                        Modifier.clip(CircleShape).background(colors.onPrimaryContainer.copy(alpha = .13f))
                            .clickable(onClickLabel = tr("Информация о файле")) { open = true }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                        PlayerMenu(open, { open = false }) {
                            Column(Modifier.padding(horizontal = 13.dp, vertical = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Box(Modifier.size(30.dp).background(colors.secondaryContainer, CircleShape),
                                        contentAlignment = Alignment.Center) {
                                        PixelIcon(Glyph.Music, null, Modifier.size(16.dp), colors.onSecondaryContainer)
                                    }
                                    Text(codec?.let { tr("Формат {0}", it) } ?: tr("Информация о файле"),
                                        style = MaterialTheme.typography.titleSmall)
                                }
                                if (info != null) {
                                    Column(Modifier.clip(RoundedCornerShape(14.dp)).background(colors.surfaceContainer)
                                        .padding(horizontal = 11.dp, vertical = 7.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                        listOfNotNull(rate, depth, bitrate,
                                            info.channels.takeIf { it > 0 }?.let { tr("Каналы · {0}", it) },
                                            info.sizeBytes.takeIf { it > 0 }?.let {
                                                String.format(currentLocale, tr("%.2f МБ"), it / 1_000_000.0)
                                            },
                                        ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant) }
                                    }
                                }
                                SelectionContainer {
                                    Column(Modifier.widthIn(max = 300.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(tr("Расположение трека"), style = MaterialTheme.typography.labelLarge)
                                        Text(location, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                                    }
                                }
                            }
                        }
                    }
        }
        val shown = if (state.shelf.remaining && duration > 0) "−" + formatClock((duration - elapsedSeconds * 1000).coerceAtLeast(0))
            else formatClock(duration)
        Text(shown, Modifier.clip(CircleShape).clickable(
            enabled = duration > 0, onClickLabel = if (state.shelf.remaining) tr("Длительность") else tr("Оставшееся время")
        ) { model.updateShelf { it.copy(remaining = !it.remaining) } }.padding(horizontal = 6.dp, vertical = 7.dp),
            style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun Transport(
    state: PlayerState, model: PlayerModel, height: Dp,
    modifier: Modifier = Modifier, compact: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val waiting = compact && state.audio.playing && state.audio.buffering
    val canSkip = org.toneshelf.connect.canControlPlayer(model.links)
    val corner by animateDpAsState(if (state.audio.playing) height * 0.30f else height / 2,
        tween(if (motion) 220 else 0, easing = FastOutSlowInEasing), label = "Play shape")
    val weight by animateFloatAsState(if (state.audio.playing) 1.42f else 1f,
        tween(if (motion) 225 else 0, easing = FastOutSlowInEasing),
        label = "Play width")
    val iconSize = (height * 0.53f).coerceIn(23.dp, 40.dp)
    val stretch = transportStretch(height)
    Box(modifier.fillMaxWidth().padding(horizontal = stretch), contentAlignment = Alignment.Center) {
        Row(Modifier.widthIn(max = height * 4.1f).fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (canSkip) TransportKey(tr("Предыдущий трек"), Modifier.weight(1f), colors.primary, height / 2, model::previous,
                horizontalStretch = -stretch) {
                PixelIcon(Glyph.Previous, null, Modifier.size(iconSize), colors.onPrimary)
            }
            TransportKey(
                if (state.audio.playing) tr("Пауза") else tr("Воспроизвести"),
                Modifier.weight(weight), colors.tertiary, corner, model::togglePlayback,
            ) {
                if (waiting) {
                    val loading = tr("Загрузка аудио…")
                    if (motion) CircularProgressIndicator(
                        Modifier.size(iconSize).semantics { contentDescription = loading },
                        color = colors.onTertiary,
                        trackColor = colors.onTertiary.copy(alpha = .24f),
                        strokeWidth = 2.dp,
                    ) else PixelIcon(Glyph.Pause, loading, Modifier.size(iconSize), colors.onTertiary)
                } else MorphingTransportGlyph(state.audio.playing, colors.onTertiary, iconSize + 2.dp)
            }
            if (canSkip) TransportKey(tr("Следующий трек"), Modifier.weight(1f), colors.primary, height / 2, model::next,
                horizontalStretch = stretch) {
                PixelIcon(Glyph.Next, null, Modifier.size(iconSize), colors.onPrimary)
            }
        }
    }
}

private fun transportStretch(height: Dp) = (height * .26f).coerceIn(12.dp, 20.dp)

@Composable
private fun TransportKey(
    label: String, modifier: Modifier, container: Color,
    corner: Dp, action: () -> Unit, horizontalStretch: Dp = 0.dp, content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val shape = RoundedCornerShape(corner)
    val hover by interaction.collectIsHoveredAsState()
    val focus by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val motion = LocalPixelMotion.current
    val shade = when { pressed -> .22f; focus && LocalKeyboardFocus.current -> .18f; hover -> .10f; else -> 0f }
    val tint by animateColorAsState(lerp(container, MaterialTheme.colorScheme.surface, shade),
        if (motion) tween(140) else snap(), label = "Transport hover")
    val animatedStretch = horizontalStretch != 0.dp && LocalPixelMotion.current
    val stretch = remember { Animatable(0f) }
    var click by remember { mutableIntStateOf(0) }
    LaunchedEffect(click, animatedStretch) {
        if (!animatedStretch) stretch.snapTo(0f)
        else if (click != 0) {
            stretch.animateTo(1f, tween(105, easing = FastOutSlowInEasing))
            stretch.animateTo(0f, tween(170, easing = FastOutSlowInEasing))
        }
    }
    val appearance = if (horizontalStretch == 0.dp) {
        Modifier.transportPress(interaction).clip(shape).background(tint)
    } else {
        // Stretch the outer edge while keeping the click target and the inner edge fixed.
        Modifier.drawBehind {
            val extension = horizontalStretch.toPx() * stretch.value
            drawRoundRect(
                color = tint,
                topLeft = Offset(extension.coerceAtMost(0f), 0f),
                size = Size(size.width + abs(extension), size.height),
                cornerRadius = CornerRadius(minOf(corner.toPx(), size.height / 2f, size.width / 2f)),
            )
        }.clip(shape)
    }
    Box(
        modifier.fillMaxHeight()
            .clickable(interactionSource = interaction, indication = null, onClickLabel = label,
                role = Role.Button, onClick = {
                    if (animatedStretch) click++
                    action()
                }),
        contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().then(appearance), contentAlignment = Alignment.Center) {
            Box(Modifier.graphicsLayer { translationX = horizontalStretch.toPx() * stretch.value / 2f },
                contentAlignment = Alignment.Center) { content() }
        }
    }
}

internal val LocalPlayerAction = compositionLocalOf<(String) -> Unit> { {} }

private fun playerButtons() = linkedMapOf(
    "shuffle" to tr("Перемешивание"), "repeat" to tr("Повтор"), "liked" to tr("Избранное"),
    "bookmark" to tr("Любимый момент"), "timer" to tr("Таймер сна"), "queue" to tr("Очередь"),
    "lyrics" to tr("Текст"), "eq" to tr("Эквалайзер"), "playlist" to tr("Добавить в плейлист"),
    "speed" to tr("Скорость трека")
)

@Composable
internal fun PlayerButtonsEditor(state: PlayerState, model: PlayerModel, dismiss: () -> Unit) {
    org.toneshelf.library.OrderEditor(tr("Кнопки под обложкой"), playerButtons(), state.shelf.buttons,
        pixelplayer.desktop.i18n.currentLocale.language == "ru", dismiss,
        note = tr("На панель поместятся до пяти команд. Остальные будут в меню «Ещё».")) { order ->
        model.updateShelf { it.copy(buttons = order) }
    }
}

@Composable
internal fun SecondaryControls(
    state: PlayerState, model: PlayerModel, openLyrics: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val track = state.current
    if (track?.live == true) {
        val link by model.links.state.collectAsState()
        val by = link.now.by
        Row(Modifier.fillMaxWidth().heightIn(min = 40.dp), horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically) {
            if (by.isNotBlank()) Text(model.links.t("Выбор · ", "Picked by ") + by,
                Modifier.weight(1f, fill = false), style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (link.room) {
                Spacer(Modifier.width(10.dp))
                org.toneshelf.connect.LinkHub.reactions.take(3).forEach { symbol ->
                    TextButton(onClick = { model.links.react(symbol) }, modifier = Modifier.size(38.dp),
                        contentPadding = PaddingValues(0.dp)) { Text(symbol) }
                }
            }
        }
        return
    }
    val showFavorite = track == null || (!model.isVkTrack(track.path) && !isJioSaavnStream(track.path))
    val yandexTrack = track?.path?.let { pixelplayer.desktop.online.isYandexTrack(it) } == true
    val yandexLiked by model.yandexMusic.likedIds.collectAsState()
    val yandexBusy by model.yandexLikeBusy.collectAsState()
    LaunchedEffect(yandexTrack) {
        if (yandexTrack && yandexLiked == null) {
            try {
                model.yandexMusic.refreshLikedIds()
            } catch (_: pixelplayer.desktop.online.YandexMusicException) {
                // A Like click can retry after a transient error.
            }
        }
    }
    val favorite = if (yandexTrack) model.isYandexLiked(track.path, yandexLiked) else track?.path in state.favorites
    val favoriteLabel = if (!yandexTrack) tr("Избранное") else if (favorite) tr("Убрать из «Мне нравится»")
        else tr("Добавить в «Мне нравится»")
    val repeatLabel = when (state.repeat) {
        RepeatMode.OFF -> tr("Повтор выключен")
        RepeatMode.ALL -> tr("Повтор очереди")
        RepeatMode.ONE -> tr("Повтор трека")
    }
    val navigate = LocalPlayerAction.current
    val linked = org.toneshelf.connect.linkActive(model.links)
    var menu by remember(track?.path) { mutableStateOf("") }
    var marking by remember(track?.path) { mutableStateOf<Long?>(null) }
    if (track != null) marking?.let { MomentDialog(track, model, state, it) { marking = null } }
    if (menu == "edit") PlayerButtonsEditor(state, model) { menu = "" }
    val labels = remember(state.language) { playerButtons() }
    val layout = state.shelf.buttons
    val available = remember(layout, showFavorite, track?.path, linked) {
        layout.arranged(labels.keys).filter {
            when (it) {
                "liked" -> showFavorite
                "speed" -> !linked && track != null && !track.path.isNetworkAudio()
                "playlist" -> track != null && showFavorite && !yandexTrack
                else -> true
            }
        }
    }
    fun label(key: String) = when (key) {
        "repeat" -> repeatLabel
        "liked" -> favoriteLabel
        "speed" -> labels.getValue(key) + " · " + state.speed.toString().removeSuffix(".0") + "×"
        "more" -> tr("Ещё")
        else -> labels.getValue(key)
    }
    fun icon(key: String) = when (key) {
        "shuffle" -> Glyph.Shuffle
        "repeat" -> if (state.repeat == RepeatMode.ONE) Glyph.RepeatOne else Glyph.Repeat
        "liked" -> if (favorite) Glyph.Favorite else Glyph.FavoriteBorder
        "bookmark" -> Glyph.Bookmark
        "timer" -> Glyph.Timer
        "queue" -> Glyph.Queue
        "lyrics" -> Glyph.Lyrics
        "eq" -> Glyph.Spectrum
        "playlist" -> Glyph.PlaylistAdd
        "speed" -> Glyph.Speed
        else -> Glyph.More
    }
    fun selected(key: String) = when (key) {
        "shuffle" -> state.shuffle
        "repeat" -> state.repeat != RepeatMode.OFF
        "liked" -> favorite
        "bookmark" -> state.section != null
        "timer" -> state.sleepAt != null
        "speed" -> state.speed != 1f
        else -> menu == key
    }
    fun enabled(key: String) = when (key) {
        "liked" -> track != null && (!yandexTrack || !yandexBusy)
        "bookmark" -> track != null && (track.durationMs > 0 || state.audio.durationMs > 0)
        "lyrics" -> track != null
        else -> true
    }
    fun perform(key: String) {
        menu = ""
        when (key) {
            "shuffle" -> model.toggleShuffle()
            "repeat" -> model.cycleRepeat()
            "liked" -> track?.let(model::toggleFavorite)
            "bookmark" -> marking = model.state.value.audio.positionMs
            "lyrics" -> if (openLyrics != null) openLyrics() else navigate(key)
            "eq", "queue" -> navigate(key)
            else -> menu = key
        }
    }
    BoxWithConstraints(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        val limit = ((maxWidth.value / 40).toInt() - 1).coerceIn(1, 5)
        val primary = remember(available, layout, limit) { available.filterNot { it in layout.hidden }.take(limit) + "more" }
        Row(Modifier.widthIn(max = (primary.size * 46 + 6).dp).fillMaxWidth()
            .clip(CircleShape).background(colors.surfaceContainerLowest).padding(3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            primary.forEachIndexed { index, command ->
                key(command) {
                    StageToggle(icon(command), label(command), selected(command), Modifier.weight(1f),
                        start = index == 0, end = index == primary.lastIndex, enabled = enabled(command)) { perform(command) }
                }
            }
        }
        PlayerMenu(menu.isNotEmpty() && menu != "edit", { menu = "" }) {
            when (menu) {
                "more" -> {
                    available.filterNot { it in primary }.forEach { command ->
                        PlayerMenuItem(text = { Text(label(command)) }, leadingIcon = { PixelIcon(icon(command), null) },
                            enabled = enabled(command), chosen = selected(command), onClick = { perform(command) })
                    }
                    HorizontalDivider()
                    TrackAction(tr("Кнопки под обложкой"), Glyph.Settings) { menu = "edit" }
                }
                "timer" -> {
                    listOf(15, 30, 45, 60, 90).forEach { minutes ->
                        TrackAction(tr("{0} мин", minutes), Glyph.Timer) { menu = ""; model.setSleep(minutes) }
                    }
                    if (state.sleepAt != null) TrackAction(tr("Отключить таймер"), Glyph.Close) { menu = ""; model.setSleep(null) }
                }
                "speed" -> listOf(.5f, .75f, 1f, 1.15f, 1.25f, 1.4f, 1.5f, 1.75f, 2f).forEach { speed ->
                    PlayerMenuItem(text = { Text(speed.toString().removeSuffix(".0") + "×") }, chosen = state.speed == speed,
                        onClick = { menu = ""; model.setTrackSpeed(speed) })
                }
                "playlist" -> if (track != null) {
                    if (state.playlists.isEmpty()) TrackAction(tr("Создать плейлист"), Glyph.PlaylistAdd) {
                        menu = ""
                        navigate("playlists")
                    }
                    state.playlists.forEach { list ->
                        TrackAction(list.name, Glyph.PlaylistAdd) { menu = ""; model.addToPlaylist(list.id, track) }
                    }
                }
            }
        }
    }
}

@Composable
private fun StageToggle(glyph: Glyph, label: String, selected: Boolean, modifier: Modifier,
                        start: Boolean = false, end: Boolean = false, enabled: Boolean = true,
                        action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val focused by interaction.collectIsFocusedAsState()
    val pressed by interaction.collectIsPressedAsState()
    val active = pressed || (focused && LocalKeyboardFocus.current)
    val inner by animateDpAsState(if (selected) 17.dp else 7.dp,
        if (motion) tween(180) else snap(), label = "Toggle shape")
    val fill by animateColorAsState(when {
        selected && active -> lerp(colors.primary, colors.onPrimary, .12f)
        selected -> colors.primary
        enabled && active -> colors.surfaceContainerHighest
        enabled && hovered -> lerp(colors.surfaceContainerHigh, colors.onSurface, .09f)
        else -> colors.surfaceContainerHigh
    }, if (motion) tween(150) else snap(), label = "Toggle fill")
    val tint by animateColorAsState(if (selected) colors.onPrimary else colors.onSurface,
        spatialMotion(motion), label = "Toggle icon")
    val left = if (start) 17.dp else inner
    val right = if (end) 17.dp else inner
    val shape = RoundedCornerShape(left, right, right, left)
    Box(
        modifier.height(34.dp).semantics { this.selected = selected }
            .clickable(interactionSource = interaction, indication = null, enabled = enabled,
                onClickLabel = label, role = Role.Button, onClick = action), contentAlignment = Alignment.Center,
    ) {
        Box(Modifier.matchParentSize().background(fill, shape), contentAlignment = Alignment.Center) {
            PixelIcon(glyph, label, Modifier.size(20.dp).pressMotion(interaction, .92f),
                if (enabled) tint else tint.copy(alpha = .38f))
        }
    }
}

@Composable
internal fun VolumeControl(state: PlayerState, model: PlayerModel, compact: Boolean) {
    Row(Modifier.fillMaxWidth().padding(top = if (compact) 5.dp else 9.dp)
        .height(if (compact) 33.dp else 39.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = LocalContentColor.current
        Box(Modifier.size(28.dp), contentAlignment = Alignment.Center) {
            PixelIcon(Glyph.Volume, null, Modifier.size(17.dp), color)
        }
        Slider(
            state.volume, model::setVolume,
            Modifier.weight(1f).semantics { contentDescription = tr("Громкость") }.padding(horizontal = 7.dp),
            colors = SliderDefaults.colors(
                thumbColor = color, activeTrackColor = color, inactiveTrackColor = color.copy(alpha = .25f),
            ),
        )
        Surface(Modifier.width(49.dp), shape = CircleShape, color = color.copy(alpha = .1f), contentColor = color) {
            Text((state.volume * 100).roundToInt().toString() + "%", Modifier.padding(vertical = 4.dp),
                textAlign = androidx.compose.ui.text.style.TextAlign.Center, style = MaterialTheme.typography.labelMedium)
        }
    }
}

@Composable
private fun QueuePane(
    state: PlayerState,
    model: PlayerModel,
    cover: CoverData?,
    artworkModifier: Modifier,
    artworkShape: State<Shape>,
    openAlbum: (() -> Unit)?,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
) {
    Column(Modifier.fillMaxSize()) {
        val link by model.links.state.collectAsState()
        val shared = link.hasSharedQueue
        val upcoming = if (shared) link.nextUp else emptyList()
        NowChip(state, cover, artworkModifier, artworkShape, openAlbum, artists, openArtist, toggle = model::togglePlayback)
        Row(Modifier.padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PixelIcon(Glyph.Queue, null, Modifier.size(20.dp))
            Text(tr("Далее · {0}", if (shared) upcoming.size else state.queue.size), style = MaterialTheme.typography.titleMedium)
        }
        if (!shared && state.queue.any { it.source == pixelplayer.desktop.QueueSource.AUTOMATIC }) {
            TextButton(onClick = model::clearSuggestions) { Text(tr("Убрать подборку")) }
        }
        if (shared && upcoming.isNotEmpty()) {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(upcoming, key = { index, entry -> if (entry.key.isEmpty()) "local-$index" else "request-" + entry.key }) { _, entry ->
                    org.toneshelf.connect.RoomQueueRow(model.links, entry,
                        entry.key.isNotEmpty() && (link.hosting || entry.key in link.ownQueue), Modifier.animateItem())
                }
            }
        } else if (shared || state.queue.isEmpty()) {
            val hint = if (link.host != null && !link.allowed) model.links.t("Следующий трек выбирает ведущий.", "The host chooses what plays next.")
                else tr("Добавь треки из медиатеки.")
            Hint(tr("Очередь пуста"), hint, Glyph.Queue, Modifier.fillMaxWidth().weight(1f))
        } else {
            QueueRows(state.queue, model, Modifier.weight(1f))
        }
    }
}

@Composable
internal fun LyricsPane(
    state: PlayerState,
    model: PlayerModel,
    timeline: LyricTimeline,
    immersive: Boolean = false,
    showTools: Boolean = true,
    header: @Composable (Float) -> Unit,
) {
    val track = state.current ?: return
    val color = LocalContentColor.current
    val settings = state.playback
    var edit by remember(track.path) { mutableStateOf(false) }
    var delete by remember(track.path) { mutableStateOf(false) }
    var search by remember(track.path) { mutableStateOf<Boolean?>(null) }
    var adjustTiming by remember(track.path) { mutableStateOf(false) }
    var controlsOpen by remember(track.path) { mutableStateOf(false) }
    val lyrics = state.lyrics
    val timed = timeline.rows.isNotEmpty()
    val synced = settings.lyricsView == LyricsView.SYNCED && timed
    val rows = if (synced) timeline.rows else lyrics
    val motion = LocalPixelMotion.current && settings.lyricsMotion
    val position = timeline.position
    val offset = state.lyricsOffsetMs
    val initialRow = remember(track.path) {
        if (synced && settings.lyricsAutoScroll) timeline.active.value ?: 0 else 0
    }
    val scroll = key(track.path) { rememberLazyListState(initialRow) }
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val proportion = ((maxWidth.value - 470f) / 650f).coerceIn(0f, 1f)
        val fontScale = if (immersive) 1.12f + 1.04f * proportion else 1f + .38f * proportion
        val font = (settings.lyricsFontSizeSp * fontScale).sp
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(if (proportion > .3f) 12.dp else 8.dp)) {
            header(1f + .46f * proportion)
            if (lyrics.isEmpty()) {
                Hint(tr("Текста пока нет"), "", Glyph.Lyrics, Modifier.fillMaxWidth().weight(1f)) {
                    if (!track.live) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Button(onClick = { search = false }) { Text(tr("Найти текст")) }
                        TextButton(onClick = { edit = true }) { Text(tr("Добавить текст")) }
                    }
                }
            } else {
                if (!timed && !immersive) {
                    FilledTonalButton(onClick = { search = true }, modifier = Modifier.align(Alignment.CenterHorizontally)) {
                        Text(tr("Найти синхронизированный текст"), textAlign = TextAlign.Center)
                    }
                }
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                    val viewport = maxHeight
                    val nominalRow = with(LocalDensity.current) { (font * 1.24f).toDp() } + 14.dp
                    val anchorSpace = (viewport - nominalRow).coerceAtLeast(0.dp)
                    val aligned = settings.lyricsAutoScroll && synced
                    val leading = if (aligned) when (settings.lyricsAnchor) {
                        LyricsAnchor.TOP -> 0.dp
                        LyricsAnchor.CENTER -> anchorSpace / 2f
                        LyricsAnchor.BOTTOM -> anchorSpace
                    } else 0.dp
                    val trailing = if (aligned) anchorSpace - leading else 0.dp
                    val activeLine = if (synced) timeline.active.value else null
                    val singleLinePx = with(LocalDensity.current) { nominalRow.roundToPx() }
                    LaunchedEffect(activeLine, aligned, leading, motion, singleLinePx) {
                        if (aligned && activeLine != null) {
                            fun currentRow() = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == activeLine }
                            val jump = currentRow() == null
                            if (jump) scroll.scrollToItem(activeLine)
                            val visible = currentRow() ?: return@LaunchedEffect
                            val extra = (visible.size - singleLinePx).coerceAtLeast(0)
                            val adjustment = when (settings.lyricsAnchor) {
                                LyricsAnchor.TOP -> 0
                                LyricsAnchor.CENTER -> extra / 2
                                LyricsAnchor.BOTTOM -> extra
                            }
                            val distance = visible.offset + adjustment
                            if (distance == 0) return@LaunchedEffect
                            if (motion && !jump) scroll.animateScrollBy(distance.toFloat(), spatialMotion(true))
                            else scroll.scrollToItem(activeLine, adjustment)
                        }
                    }
                    val alignment = when (settings.lyricsTextAlignment) {
                        LyricsTextAlignment.LEFT -> TextAlign.Left
                        LyricsTextAlignment.CENTER -> TextAlign.Center
                        LyricsTextAlignment.RIGHT -> TextAlign.Right
                    }
                    val lineStyle = MaterialTheme.typography.titleLarge.copy(
                        fontSize = font, lineHeight = font * 1.24f, textAlign = alignment,
                        fontWeight = if (immersive) FontWeight.Bold else MaterialTheme.typography.titleLarge.fontWeight,
                    )
                    val origin = TransformOrigin(when (alignment) {
                        TextAlign.Left -> 0f
                        TextAlign.Right -> 1f
                        else -> .5f
                    }, .5f)
                    val emphasis = if (immersive) MaterialTheme.colorScheme.onPrimaryContainer else color
                    val canSeek = org.toneshelf.connect.canControlPlayer(model.links)
                    val seekLabel = tr("Перейти к строке")
                    LazyColumn(
                        Modifier.fillMaxSize().lyricEdges(aligned, immersive && settings.lyricsAnchor == LyricsAnchor.CENTER).pointerInput(model) {
                            awaitPointerEventScope {
                                while (true) {
                                    val event = awaitPointerEvent(PointerEventPass.Initial)
                                    if (event.type != PointerEventType.Scroll || !event.keyboardModifiers.isCtrlPressed) continue
                                    val change = event.changes.firstOrNull() ?: continue
                                    val delta = change.scrollDelta.y
                                    if (delta != 0f) {
                                        model.resizeLyrics(if (delta < 0f) 1f else -1f)
                                        event.changes.forEach { it.consume() }
                                    }
                                }
                            }
                        }, state = scroll,
                        contentPadding = PaddingValues(top = leading, bottom = trailing),
                        verticalArrangement = Arrangement.spacedBy(if (immersive) (10 + 16 * proportion).dp else 6.dp),
                    ) {
                        itemsIndexed(rows) { index, line ->
                            val highlight = index == activeLine
                            val reading = state.shelf.reading.line(highlight)
                            if (synced && line.text.isBlank()) {
                                Box(Modifier.fillMaxWidth().height(nominalRow), contentAlignment = Alignment.Center) {
                                    if (highlight) {
                                        InstrumentalNotes(state.audio.playing && motion, (nominalRow * .48f).coerceIn(18.dp, 29.dp))
                                    }
                                }
                                return@itemsIndexed
                            }
                            val opacity by animateFloatAsState(
                                if (!synced || highlight) 1f else settings.lyricsInactiveOpacity,
                                animationSpec = spatialMotion(motion), label = "Active lyric line",
                            )
                            val blurRadius by animateDpAsState(
                                if (synced && activeLine != null && !highlight && settings.lyricsBlur) {
                                    val distance = if (settings.lyricsDistanceBlur) {
                                        1f + (abs(index - activeLine) - settings.lyricsBlurNearLines).coerceIn(0, 5) * .22f
                                    } else 1f
                                    (settings.lyricsBlurStrength * 2f * distance * fontScale).dp
                                } else 0.dp,
                                spatialMotion(motion), label = "Inactive lyric blur",
                            )
                            val seek = line.timeMs?.let { (it + state.lyricsOffsetMs).coerceAtLeast(0) }
                            val scale = if (immersive && synced) animateFloatAsState(
                                if (highlight) 1f else .91f, spatialMotion(motion), label = "Lyric emphasis",
                            ) else null
                            val action = when {
                                seek == null || !synced || !canSeek -> Modifier
                                immersive -> Modifier.playerLink(seekLabel, { model.seek(seek) }, showHover = false)
                                else -> Modifier.interactiveCard(RoundedCornerShape(12.dp), seekLabel) { model.seek(seek) }
                            }
                            TimedLyricText(
                                line, position.takeIf { highlight }, offset, if (highlight) emphasis else color, motion,
                                modifier = Modifier.fillMaxWidth().then(action)
                                    .padding(horizontal = (7 + 34 * proportion).dp, vertical = 7.dp)
                                    .graphicsLayer {
                                        alpha = opacity.coerceIn(0f, 1f)
                                        transformOrigin = origin
                                        scaleX = scale?.value ?: 1f
                                        scaleY = scaleX
                                        val radius = blurRadius.toPx()
                                        renderEffect = if (radius > 0f) BlurEffect(radius, radius, TileMode.Decal) else null
                                    },
                                style = reading.style(lineStyle),
                                outline = reading.outline,
                            )
                        }
                    }
                }
            }
            if (!immersive) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                LyricTransportKey(state.audio.playing, model::togglePlayback)
                Column(Modifier.weight(1f)) { SeekBar(state, model, tight = true) }
            }
            Box(if (immersive) Modifier.height(48.dp) else Modifier) {
                androidx.compose.animation.AnimatedVisibility(!track.live && (showTools || controlsOpen), enter = routeEnter(motion), exit = routeExit(motion)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                        if (timed) {
                            Pill(tr("Синхронно"), synced, compact = true) { model.setPlayback(settings.copy(lyricsView = LyricsView.SYNCED)) }
                            Pill(tr("Обычный"), !synced, compact = true) { model.setPlayback(settings.copy(lyricsView = LyricsView.PLAIN)) }
                        } else if (immersive && lyrics.isNotEmpty()) {
                            TextButton(onClick = { search = true }, modifier = Modifier.weight(1f, fill = false)) {
                                Text(tr("Найти синхронизированный текст"))
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Box {
                            ToolIcon(Glyph.More, tr("Действия с текстом"), Modifier.size(36.dp), tint = color) { controlsOpen = true }
                            PlayerMenu(controlsOpen, { controlsOpen = false }) {
                                PlayerMenuItem(
                                    text = { Text(tr("Вращать диск в тексте")) },
                                    chosen = settings.lyricsSpinArtwork,
                                    leadingIcon = { PixelIcon(if (settings.lyricsSpinArtwork) Glyph.Check else Glyph.Repeat, null) },
                                    onClick = {
                                        model.setPlayback(settings.copy(lyricsSpinArtwork = !settings.lyricsSpinArtwork))
                                        controlsOpen = false
                                    },
                                )
                                HorizontalDivider(Modifier.padding(horizontal = 12.dp))
                                PlayerMenuItem(text = { Text(tr("Редактировать текст")) }, leadingIcon = { PixelIcon(Glyph.Edit, null) }, onClick = { controlsOpen = false; edit = true })
                                if (state.lyricsText.isNotBlank()) {
                                    PlayerMenuItem(text = { Text(tr("Удалить текст")) }, leadingIcon = { PixelIcon(Glyph.Close, null) }, onClick = { controlsOpen = false; delete = true })
                                }
                                if (state.lyricsOnline) {
                                    PlayerMenuItem(text = { Text(tr("Найти текст")) }, leadingIcon = { PixelIcon(Glyph.Search, null) }, onClick = { controlsOpen = false; search = false })
                                }
                                PlayerMenuItem(
                                    text = { Text(tr("Настроить синхронизацию")) }, leadingIcon = { PixelIcon(Glyph.Timer, null) }, enabled = timed,
                                    onClick = { controlsOpen = false; adjustTiming = true },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    search?.let { LyricsSearchDialog(model, track, synchronizedOnly = it) { search = null } }
    if (adjustTiming) LyricsTimingDialog(model, track) { adjustTiming = false }
    if (delete) DeleteLyricsDialog(model, track) { delete = false }
    if (edit) {
        var text by remember { mutableStateOf(state.lyricsText) }
        val scope = rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { edit = false }, title = {
                pixelplayer.desktop.ui.MenuPresence()
                 Text(tr("Текст песни")) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(190.dp), placeholder = { Text(tr("Текст песни или LRC с временными метками")) })
                    TextButton(onClick = {
                        choosePath(tr("Открыть текст"), filter = FileNameExtensionFilter(tr("Тексты"), "lrc", "txt"))?.let { path ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { if (Files.size(path) <= 512_000) Files.readString(path) else null }.getOrNull()
                                }?.let { text = it }
                            }
                        }
                    }) { Text(tr("Импорт файла")) }
                }
            },
            confirmButton = { Button(onClick = { model.saveLyrics(track, text.takeIf(String::isNotBlank)); edit = false }) { Text(tr("Сохранить")) } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text(tr("Отмена")) } },
        )
    }
}

@Composable
private fun DeleteLyricsDialog(model: PlayerModel, track: Track, onDismiss: () -> Unit) {
    val scope = rememberCoroutineScope()
    var locations by remember { mutableStateOf<Set<LyricsLocation>?>(null) }
    var selected by remember { mutableStateOf(emptySet<LyricsLocation>()) }
    var deleting by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(model, track.path) {
        try {
            val available = model.removableLyrics(track)
            locations = available
            if (available.size == 1) selected = available
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            error = e.message ?: tr("Не удалось выполнить операцию с библиотекой.")
        }
    }

    AlertDialog(
        onDismissRequest = { if (!deleting) onDismiss() },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить текст")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                for (location in locations.orEmpty()) {
                    val checked = location in selected
                    Row(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .toggleable(checked, enabled = !deleting, role = Role.Checkbox) {
                                selected = if (it) selected + location else selected - location
                            }.heightIn(min = 48.dp).padding(horizontal = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Checkbox(checked, onCheckedChange = null, enabled = !deleting)
                        Text(when (location) {
                            LyricsLocation.PLAYER -> tr("Из плеера")
                            LyricsLocation.AUDIO_FILE -> tr("Из тегов аудиофайла")
                        })
                    }
                }
                if (locations?.isEmpty() == true) {
                    Text(tr("Нет сохранённого текста, который можно удалить."))
                }
                if (deleting || (locations == null && error == null)) {
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            }
        },
        confirmButton = {
            Button(enabled = selected.isNotEmpty() && !deleting, onClick = {
                val chosen = selected
                deleting = true
                error = null
                scope.launch {
                    try {
                        model.removeLyrics(track, chosen)
                        onDismiss()
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        error = e.message ?: tr("Не удалось удалить текст.")
                    } finally {
                        deleting = false
                    }
                }
            }) { Text(tr("Удалить")) }
        },
        dismissButton = { TextButton(enabled = !deleting, onClick = onDismiss) { Text(tr("Отмена")) } },
    )
}

@Composable
internal fun InstrumentalNotes(animated: Boolean, size: Dp) {
    val phase = if (animated) {
        val transition = rememberInfiniteTransition(label = "Instrumental notes")
        transition.animateFloat(
            initialValue = 0f, targetValue = 1f,
            animationSpec = infiniteRepeatable(tween(1900, easing = LinearEasing)),
            label = "Note wave",
        )
    } else null
    val label = tr("Инструментальный фрагмент")
    Row(Modifier.semantics { contentDescription = label }, horizontalArrangement = Arrangement.spacedBy(3.dp)) {
        repeat(3) { note ->
            PixelIcon(Glyph.Music, null, Modifier.size(size).graphicsLayer {
                val cycle = phase?.value
                val wave = if (cycle == null) 0f else sin((cycle + note * .21f) * 2 * Math.PI).toFloat()
                translationY = -wave * (size * .22f).toPx()
                scaleX = 1f + wave * .12f
                scaleY = scaleX
                rotationZ = (note - 1) * 12f + wave * 8f
                alpha = .78f + wave * .20f
            })
        }
    }
}

@Composable
private fun NowChip(
    state: PlayerState,
    cover: CoverData?,
    artworkModifier: Modifier,
    artworkShape: State<Shape>,
    openAlbum: (() -> Unit)?,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
    toggle: (() -> Unit)? = null,
    scale: Float = 1f,
    spinArtwork: Boolean = false,
) {
    val track = state.current ?: return
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.surfaceContainerLowest) {
        Row(
            Modifier.fillMaxWidth().height(if (toggle != null) 60.dp else 51.dp * scale)
                .padding(horizontal = if (toggle != null) 10.dp else 6.dp * scale), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(artworkModifier.size(39.dp * scale).clipArtwork(artworkShape).playerLink(tr("Открыть альбом"), openAlbum, showHover = false)) {
                Cover(cover, Modifier.fillMaxSize().lyricRotation(track.path, spinArtwork && !state.desktop.game, state.audio.playing), null, track)
            }
            TrackLabel(track, Modifier.weight(1f), large = scale > 1.2f, artists = artists, openArtist = openArtist)
            if (toggle != null) {
                LyricTransportKey(state.audio.playing, toggle)
            } else if (state.audio.playing) {
                PixelIcon(Glyph.Stats, tr("Воспроизводится"), Modifier.padding(end = 9.dp).size(18.dp))
            }
        }
    }
}

@Composable
internal fun Modifier.lyricRotation(path: String, enabled: Boolean, playing: Boolean): Modifier {
    if (!enabled) return this
    val rotation = remember(path) { Animatable(0f) }
    val running = playing && LocalPixelMotion.current
    LaunchedEffect(rotation, running) {
        while (running) {
            rotation.animateTo(360f, tween(((360f - rotation.value) * 32).toInt().coerceAtLeast(1), easing = LinearEasing))
            rotation.snapTo(0f)
        }
    }
    return graphicsLayer { rotationZ = rotation.value }
}

// Read the morph in the layer so moving the cover doesn't recompose the entire player.
private fun Modifier.clipArtwork(outline: State<Shape>) = graphicsLayer {
    shape = outline.value
    clip = true
}

// Load the text field and GPU effects during startup, behind the opaque home surface.
@Composable
internal fun PreparePlayerEffects(state: PlayerState, model: PlayerModel, cover: CoverData?) {
    Box(Modifier.size(400.dp, 540.dp).graphicsLayer { alpha = .8f }.clearAndSetSemantics { }) {
        OutlinedTextField("", {}, enabled = false, singleLine = true)
        if (state.current != null && state.lyrics.isNotEmpty()) {
            val timeline = rememberLyricTimeline(state, model)
            val outline = remember { mutableStateOf<Shape>(CircleShape) }
            LyricsPane(state, model, timeline) { scale ->
                NowChip(state, cover, Modifier, outline, null, emptyList(), {}, scale = scale, spinArtwork = state.playback.lyricsSpinArtwork)
            }
        }
    }
}

private fun Modifier.lyricEdges(enabled: Boolean, immersive: Boolean): Modifier {
    if (!enabled) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithCache {
        val feather = if (immersive) .36f else (20.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.18f)
        val mask = Brush.verticalGradient(
            0f to Color.Transparent, feather to Color.Black, 1f - feather to Color.Black, 1f to Color.Transparent,
        )
        onDrawWithContent {
            drawContent()
            drawRect(mask, blendMode = BlendMode.DstIn)
        }
    }
}

@Composable
internal fun Modifier.coverSwipe(model: PlayerModel, trackPath: String): Modifier {
    if (!org.toneshelf.connect.canControlPlayer(model.links)) return this
    var displacement by remember(trackPath) { mutableFloatStateOf(0f) }
    var dragging by remember(trackPath) { mutableStateOf(false) }
    val animated = LocalPixelMotion.current
    val settled by animateFloatAsState(if (dragging) displacement else 0f, spatialMotion(animated && !dragging),
        label = "Cover swipe")
    return pointerInput(model, trackPath) {
        detectHorizontalDragGestures(
            onDragStart = { displacement = 0f; dragging = true },
            onDragCancel = { dragging = false; displacement = 0f },
            onDragEnd = {
                val threshold = (size.width * .19f).coerceIn(12.dp.toPx(), 90.dp.toPx())
                if (displacement < -threshold) model.next()
                if (displacement > threshold) model.previousTrack()
                dragging = false
                displacement = 0f
            },
        ) { change, amount ->
            change.consume()
            val limit = size.width * .42f
            displacement = (displacement + amount * .8f).coerceIn(-limit, limit)
        }
    }.graphicsLayer {
        translationX = if (dragging) displacement else settled
        rotationZ = translationX / size.width.coerceAtLeast(1f) * 12f
    }
}

@Composable
internal fun LyricTransportKey(playing: Boolean, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val corner by animateDpAsState(
        if (playing) 14.dp else 25.dp, spatialMotion(LocalPixelMotion.current), label = "Lyrics play shape",
    )
    Box(Modifier.size(44.dp)) {
        TransportKey(if (playing) tr("Пауза") else tr("Воспроизвести"), Modifier.fillMaxSize(), colors.primary, corner, action) {
            MorphingTransportGlyph(playing, colors.onPrimary, 27.dp)
        }
    }
}

@Composable
internal fun MiniPlayer(
    state: PlayerState,
    model: PlayerModel,
    cover: CoverData?,
    open: () -> Unit,
    openAlbum: (() -> Unit)? = null,
    artists: List<ArtistOption> = emptyList(),
    openArtist: (String) -> Unit = {},
) {
    val track = state.current ?: return
    val height = state.appearance.dockHeightDp.dp
    val motion = LocalPixelMotion.current
    val trackTransition = androidx.compose.animation.core.updateTransition(PlayerTrackFrame(track, cover), label = "Mini player track")
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = SoftCorner,
        color = MaterialTheme.colorScheme.primaryContainer, contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val controlsHeight = (height - 10.dp).coerceIn(42.dp, 52.dp)
            val controlsWidth = (maxWidth * .42f).coerceIn(124.dp, 202.dp) + transportStretch(controlsHeight) * 2f
            Row(
                Modifier.fillMaxWidth().height(height).padding(horizontal = 7.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(Modifier.weight(1f).padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    trackTransition.AnimatedContent(
                        modifier = Modifier.size((height - 16.dp).coerceIn(42.dp, 74.dp)).clip(CircleShape)
                            .playerLink(if (openAlbum != null) tr("Открыть альбом") else tr("Открыть плеер"),
                                openAlbum ?: open, showHover = false),
                        contentKey = { it.track.path },
                        transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) },
                    ) { displayed -> Cover(displayed.cover, Modifier.fillMaxSize(), CircleShape, displayed.track) }
                    trackTransition.AnimatedContent(
                        modifier = Modifier.weight(1f).fillMaxHeight()
                            .interactiveCard(SoftCorner, tr("Открыть плеер"), open)
                            .padding(start = 10.dp).wrapContentHeight(),
                        contentKey = { it.track.path },
                        transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) },
                    ) { displayed ->
                        TrackLabel(displayed.track, artists = artists.takeIf { displayed.track.path == track.path }.orEmpty(),
                            openArtist = openArtist)
                    }
                }
                Transport(state, model, controlsHeight, Modifier.width(controlsWidth), compact = true)
            }
        }
    }
}
