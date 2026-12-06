package pixelplayer.desktop.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.animateScrollBy
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.BlurredEdgeTreatment
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.PointerIcon
import androidx.compose.ui.input.pointer.pointerHoverIcon
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.style.TextAlign
import java.nio.file.Files
import java.util.Locale
import javax.swing.filechooser.FileNameExtensionFilter
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.RepeatMode
import pixelplayer.desktop.LyricsAnchor
import pixelplayer.desktop.LyricsTextAlignment
import pixelplayer.desktop.LyricsView
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle

internal data class ArtistOption(val name: String, val key: String)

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
    val changingShape = rememberPlayerArtworkShape(appearance.artworkShape, appearance.artworkCornerRadiusDp.dp,
        appearance.artworkPetalCount, compact = liveStage != Stage.Now)
    Surface(
        modifier = modifier.fillMaxSize().clipToBounds(), shape = LargeCorner,
        color = if (current != null) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (current != null) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 9.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
                AnimatedVisibility(
                    liveStage != Stage.Now,
                    enter = if (animated) expandHorizontally(spatialMotion(true)) + fadeIn() else EnterTransition.None,
                    exit = if (animated) shrinkHorizontally(spatialMotion(true)) + fadeOut() else ExitTransition.None,
                ) {
                    ToolIcon(Glyph.Back, "Сейчас играет", Modifier.size(36.dp), tint = LocalContentColor.current) { onStage(Stage.Now) }
                }
                AnimatedContent(
                    liveStage, Modifier.weight(1f).padding(start = 4.dp),
                    transitionSpec = { routeEnter(animated) togetherWith routeExit(animated) }, label = "Player stage title",
                ) { target ->
                    Text(
                        when (target) { Stage.Now -> "Сейчас играет"; Stage.Lyrics -> "Текст"; Stage.Queue -> "Очередь" },
                        style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                }
                if (liveStage == Stage.Now && current != null && state.serverTracks.none { it.path == current.path }) {
                    ToolIcon(Glyph.Edit, "Изменить теги", Modifier.size(37.dp), tint = LocalContentColor.current) { editTrack(current) }
                }
                ToolIcon(Glyph.Lyrics, "Текст песни", Modifier.size(37.dp), tint = LocalContentColor.current, enabled = current != null) {
                    onStage(if (stage == Stage.Lyrics) Stage.Now else Stage.Lyrics)
                }
                ToolIcon(Glyph.Queue, "Очередь", Modifier.size(37.dp), tint = LocalContentColor.current) {
                    onStage(if (stage == Stage.Queue) Stage.Now else Stage.Queue)
                }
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
                        clipInOverlayDuringTransition = OverlayClip(LargeCorner),
                    ) else Modifier
                    when (route) {
                        Stage.Now -> NowPlayingBody(state, model, cover, artworkModifier, changingShape, openAlbum, artists, openArtist)
                        Stage.Lyrics -> LyricsPane(state, model, cover, artworkModifier, changingShape, openAlbum, artists, openArtist)
                        Stage.Queue -> QueuePane(state, model, cover, artworkModifier, changingShape, openAlbum, artists, openArtist)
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
    artworkShape: Shape,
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
            Text("Пока тишина", style = MaterialTheme.typography.titleLarge)
            Text("Выбери трек из медиатеки", style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
            Spacer(Modifier.height(17.dp))
            FilledTonalButton(onClick = { selectAudio()?.let(model::openFile) }) { Text("Открыть файл") }
        }
        return
    }
    val frame = PlayerTrackFrame(current, cover)
    val trackTransition = androidx.compose.animation.core.updateTransition(frame, label = "Playing track")
    val animated = LocalPixelMotion.current
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val landscape = isLandscapePlayer(maxWidth.value, maxHeight.value)
        val short = maxHeight < 460.dp
        val placeArt: @Composable (Modifier) -> Unit = { bounds ->
            Box(artworkModifier.then(bounds).clip(artworkShape).playerLink("Открыть альбом", openAlbum, onArt = true)) {
                trackTransition.AnimatedContent(
                    modifier = Modifier.fillMaxSize(),
                    transitionSpec = { trackEnter(animated) togetherWith trackExit(animated) },
                    contentKey = { it.track.path },
                ) { displayed ->
                    Cover(displayed.cover, Modifier.fillMaxSize(), artworkShape, displayed.track, true)
                }
            }
        }
        val controls: @Composable (Modifier) -> Unit = { bounds ->
            Column(bounds) {
                trackTransition.AnimatedContent(
                    modifier = Modifier.fillMaxWidth().clipToBounds(),
                    transitionSpec = { trackEnter(animated) togetherWith trackExit(animated) },
                    contentKey = { it.track.path },
                ) { displayed ->
                    TrackLabel(displayed.track, Modifier.fillMaxWidth(), large = true,
                        artists = artists.takeIf { displayed.track.path == current.path }.orEmpty(), openArtist = openArtist)
                }
                Spacer(Modifier.height(if (landscape) 10.dp else 4.dp))
                SeekBar(state, model, showFile = state.appearance.fileInfo)
                Transport(state, model, if (short) 49.dp else 63.dp)
                Spacer(Modifier.height(8.dp))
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
    var chooser by remember(track.path) { mutableStateOf(false) }
    val click: (() -> Unit)? = when (artists.size) {
        0 -> null
        1 -> { { openArtist(artists.single().key) } }
        else -> { { chooser = true } }
    }
    Column(modifier) {
        Text(track.displayTitle(), style = if (large) MaterialTheme.typography.titleLarge else MaterialTheme.typography.titleSmall,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Box {
            Text(track.displayArtist(), Modifier.clip(RoundedCornerShape(8.dp))
                .playerLink(if (artists.size > 1) "Выбрать исполнителя" else "Открыть исполнителя", click)
                .padding(horizontal = 4.dp, vertical = 2.dp),
                style = if (large) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.labelSmall,
                color = LocalContentColor.current.copy(alpha = .80f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            DropdownMenu(chooser, { chooser = false }) {
                artists.forEach { artist ->
                    DropdownMenuItem(text = { Text(artist.name) }, onClick = {
                        chooser = false
                        openArtist(artist.key)
                    })
                }
            }
        }
    }
}

@Composable
internal fun Modifier.playerLink(label: String, action: (() -> Unit)?, onArt: Boolean = false): Modifier {
    if (action == null) return this
    val link = pointerHoverIcon(PointerIcon.Hand)
    if (onArt) return link.clickable(
        interactionSource = null, indication = null, onClickLabel = label, onClick = action,
    )
    val interaction = remember { MutableInteractionSource() }
    val hovered by interaction.collectIsHoveredAsState()
    val hover = if (hovered) LocalContentColor.current.copy(alpha = .15f) else Color.Transparent
    return link.background(hover)
        .clickable(interactionSource = interaction, indication = LocalIndication.current, onClickLabel = label, onClick = action)
}

@Composable
internal fun SeekBar(state: PlayerState, model: PlayerModel, showFile: Boolean = false, tight: Boolean = false) {
    val colors = MaterialTheme.colorScheme
    val duration = state.audio.durationMs.takeIf { it > 0 } ?: (state.current?.durationMs ?: 0L)
    val color = colors.onPrimaryContainer
    var drag by remember(state.current?.path) { mutableStateOf<Float?>(null) }
    val progress = if (duration > 0) (state.audio.positionMs.toFloat() / duration).coerceIn(0f, 1f) else 0f
    WavySliderExpressive(
        value = { drag ?: progress },
        onValueChange = { drag = it },
        onValueCommit = {
            model.seek((it.toDouble() * duration).toLong())
            drag = null
        },
        enabled = duration > 0,
        isPlaying = state.audio.playing && state.appearance.wavySeek,
        motionEnabled = LocalPixelMotion.current,
        activeTrackColor = color,
        inactiveTrackColor = color.copy(alpha = .28f),
        thumbColor = color,
        strokeWidth = state.appearance.seekThicknessDp.dp,
        thumbRadius = (state.appearance.seekThicknessDp * .68f).coerceAtLeast(6f).dp,
        semanticsLabel = "Позиция воспроизведения",
    )
    Row(Modifier.fillMaxWidth().padding(bottom = if (tight) 0.dp else 8.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(formatClock(drag?.let { (it * duration).toLong() } ?: state.audio.positionMs), style = MaterialTheme.typography.labelSmall)
        if (showFile) {
            val info = state.fileInfo
            if (info != null) {
                var open by remember(state.current?.path) { mutableStateOf(false) }
                val codec = info.codec.uppercase(Locale.ROOT)
                val rate = info.sampleRateHz.takeIf { it > 0 }?.let {
                    if (it % 1000 == 0) "${it / 1000} кГц" else String.format(Locale.forLanguageTag("ru-RU"), "%.1f кГц", it / 1000f)
                }
                val depth = info.bitDepth.takeIf { it > 0 }?.let { "$it бит" }
                val bitrate = info.bitrateKbps.takeIf { it > 0 }?.let { "$it кбит/с" }
                Box(Modifier.weight(1f, fill = false).padding(horizontal = 6.dp)) {
                    Text(
                        listOfNotNull(codec, rate, depth, bitrate).joinToString(" · "),
                        Modifier.clip(CircleShape).background(colors.onPrimaryContainer.copy(alpha = .13f))
                            .clickable(onClickLabel = "Информация о файле") { open = true }
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                        style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    DropdownMenu(open, { open = false }) {
                        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Формат $codec", style = MaterialTheme.typography.titleSmall)
                            listOfNotNull(rate, depth, bitrate,
                                info.channels.takeIf { it > 0 }?.let { "Каналы · $it" },
                                info.sizeBytes.takeIf { it > 0 }?.let {
                                    String.format(Locale.forLanguageTag("ru-RU"), "%.2f МБ", it / 1_000_000.0)
                                },
                            ).forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
                        }
                    }
                }
            }
        }
        Text(formatClock(duration), style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
internal fun Transport(state: PlayerState, model: PlayerModel, height: Dp) {
    val colors = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    val corner by animateDpAsState(if (state.audio.playing) 18.dp else 36.dp, spatialMotion(motion), label = "Play shape")
    Row(Modifier.fillMaxWidth().height(height), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        TransportKey("Предыдущий трек", Modifier.weight(1f), colors.primary, 36.dp, model::previous) {
            PixelIcon(Glyph.Previous, null, Modifier.size(30.dp), colors.onPrimary)
        }
        TransportKey(
            if (state.audio.playing) "Пауза" else "Воспроизвести",
            Modifier.weight(1.16f), colors.tertiary, corner, model::togglePlayback,
        ) { MorphingTransportGlyph(state.audio.playing, colors.onTertiary, 33.dp) }
        TransportKey("Следующий трек", Modifier.weight(1f), colors.primary, 36.dp, model::next) {
            PixelIcon(Glyph.Next, null, Modifier.size(30.dp), colors.onPrimary)
        }
    }
}

@Composable
private fun TransportKey(
    label: String, modifier: Modifier, container: Color,
    corner: androidx.compose.ui.unit.Dp, action: () -> Unit, content: @Composable () -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    Box(
        modifier.fillMaxHeight().pressMotion(interaction).clip(RoundedCornerShape(corner)).background(container)
            .clickable(interactionSource = interaction, indication = LocalIndication.current, onClickLabel = label, onClick = action),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@Composable
internal fun SecondaryControls(state: PlayerState, model: PlayerModel) {
    val colors = MaterialTheme.colorScheme
    val track = state.current
    val favorite = track?.path in state.favorites
    val repeatLabel = when (state.repeat) {
        RepeatMode.OFF -> "Повтор выключен"
        RepeatMode.ALL -> "Повтор очереди"
        RepeatMode.ONE -> "Повтор трека"
    }
    var sleepMenu by remember { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().clip(CircleShape).background(colors.surfaceContainerLowest.copy(alpha = .72f)).padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(3.dp),
    ) {
        StageToggle(Glyph.Shuffle, "Перемешивание", state.shuffle, Modifier.weight(1f), model::toggleShuffle)
        StageToggle(if (state.repeat == RepeatMode.ONE) Glyph.RepeatOne else Glyph.Repeat, repeatLabel, state.repeat != RepeatMode.OFF,
            Modifier.weight(1f), model::cycleRepeat)
        StageToggle(if (favorite) Glyph.Favorite else Glyph.FavoriteBorder, "Избранное", favorite, Modifier.weight(1f)) { track?.let(model::toggleFavorite) }
        Box(Modifier.weight(1f)) {
            StageToggle(Glyph.Timer, "Таймер сна", state.sleepAt != null, Modifier.fillMaxWidth()) { sleepMenu = true }
            DropdownMenu(sleepMenu, { sleepMenu = false }) {
                listOf(15, 30, 45, 60, 90).forEach { minutes ->
                    DropdownMenuItem(text = { Text("$minutes мин") }, onClick = { sleepMenu = false; model.setSleep(minutes) })
                }
                if (state.sleepAt != null) DropdownMenuItem(text = { Text("Отключить таймер") }, onClick = {
                    sleepMenu = false
                    model.setSleep(null)
                })
            }
        }
    }
}

@Composable
private fun StageToggle(glyph: Glyph, label: String, selected: Boolean, modifier: Modifier, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier.height(34.dp).clip(CircleShape).background(if (selected) colors.primary else colors.surfaceContainerHigh)
            .clickable(onClickLabel = label, onClick = action), contentAlignment = Alignment.Center,
    ) { PixelIcon(glyph, label, Modifier.size(20.dp), if (selected) colors.onPrimary else colors.onSurface) }
}

@Composable
internal fun VolumeControl(state: PlayerState, model: PlayerModel, compact: Boolean) {
    Row(Modifier.fillMaxWidth().height(if (compact) 33.dp else 39.dp), verticalAlignment = Alignment.CenterVertically) {
        val color = LocalContentColor.current
        PixelIcon(Glyph.Volume, null, Modifier.size(19.dp), color)
        Slider(
            state.volume, model::setVolume,
            Modifier.weight(1f).semantics { contentDescription = "Громкость" }.padding(horizontal = 7.dp),
            colors = SliderDefaults.colors(thumbColor = color, activeTrackColor = color, inactiveTrackColor = color.copy(alpha = .25f)),
        )
        Text("" + (state.volume * 100).toInt() + "%", style = MaterialTheme.typography.labelSmall)
    }
}

@Composable
private fun QueuePane(
    state: PlayerState,
    model: PlayerModel,
    cover: CoverData?,
    artworkModifier: Modifier,
    artworkShape: Shape,
    openAlbum: (() -> Unit)?,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val rowStep = with(LocalDensity.current) { 61.dp.toPx() }
    val queued = state.queue
    Column(Modifier.fillMaxSize()) {
        NowChip(state, cover, artworkModifier, artworkShape, openAlbum, artists, openArtist, toggle = model::togglePlayback)
        Text("Далее · " + state.queue.size, Modifier.padding(top = 16.dp, bottom = 8.dp), style = MaterialTheme.typography.titleMedium)
        if (state.queue.isEmpty()) {
            Hint("Очередь пуста", "Добавь треки из медиатеки.", Glyph.Queue, Modifier.fillMaxWidth().weight(1f))
        } else {
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(queued) { index, track ->
                    Surface(shape = RoundedCornerShape(15.dp), color = colors.surfaceContainerLow) {
                        Row(
                            Modifier.fillMaxWidth().height(57.dp).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(7.dp),
                        ) {
                            Cover(rememberArtwork(model, track), Modifier.size(37.dp), track = track)
                            Column(Modifier.weight(1f)) {
                                Text(track.displayTitle(), style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(track.displayArtist(), style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            var dragging by remember { mutableStateOf(false) }
                            Box(
                                Modifier.size(28.dp, 40.dp).clip(CircleShape)
                                    .background(if (dragging) colors.secondaryContainer else Color.Transparent)
                                    .pointerInput(queued, index, rowStep) {
                                        var distance = 0f
                                        detectVerticalDragGestures(
                                            onDragStart = { distance = 0f; dragging = true },
                                            onDragCancel = { dragging = false },
                                            onDragEnd = {
                                                dragging = false
                                                val target = (index + (distance / rowStep).roundToInt()).coerceIn(0, queued.lastIndex)
                                                if (target != index) model.moveInQueue(index, target)
                                            },
                                            onVerticalDrag = { change, amount -> change.consume(); distance += amount },
                                        )
                                    },
                                contentAlignment = Alignment.Center,
                            ) { PixelIcon(Glyph.Reorder, "Перетащить в очереди", Modifier.size(19.dp), tint = colors.onSurfaceVariant) }
                            var menu by remember { mutableStateOf(false) }
                            Box {
                                ToolIcon(Glyph.More, "Действия с очередью", Modifier.size(35.dp)) { menu = true }
                                DropdownMenu(menu, { menu = false }) {
                                    DropdownMenuItem(text = { Text("Вверх") }, enabled = index > 0, onClick = { menu = false; model.moveInQueue(index, index - 1) })
                                    DropdownMenuItem(text = { Text("Вниз") }, enabled = index < state.queue.lastIndex, onClick = { menu = false; model.moveInQueue(index, index + 1) })
                                    DropdownMenuItem(text = { Text("Убрать") }, onClick = { menu = false; model.removeFromQueue(index) })
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LyricsPane(
    state: PlayerState,
    model: PlayerModel,
    cover: CoverData?,
    artworkModifier: Modifier,
    artworkShape: Shape,
    openAlbum: (() -> Unit)?,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
) {
    val track = state.current ?: return
    val color = LocalContentColor.current
    val settings = state.playback
    val synced = settings.lyricsView == LyricsView.SYNCED
    var edit by remember(track.path) { mutableStateOf(false) }
    var search by remember(track.path) { mutableStateOf(false) }
    var adjustTiming by remember(track.path) { mutableStateOf(false) }
    var controlsOpen by remember(track.path) { mutableStateOf(false) }
    val lyrics = state.lyrics
    val indexes = remember(lyrics) { lyrics.indices.filter { lyrics[it].timeMs != null } }
    val timestamps = remember(lyrics) { indexes.mapNotNull { lyrics[it].timeMs } }
    val lyricPosition = state.audio.positionMs - state.lyricsOffsetMs
    val active = if (synced) indexes.getOrNull(lyricIndex(timestamps, lyricPosition)) else null
    val scroll = key(track.path) { rememberLazyListState() }
    val motion = LocalPixelMotion.current && settings.lyricsMotion
    val font = settings.lyricsFontSizeSp.sp
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        NowChip(state, cover, artworkModifier, artworkShape, openAlbum, artists, openArtist)
        if (lyrics.isEmpty()) {
            Hint("Текста пока нет", "Добавь LRC, введи текст вручную или найди его в LRCLIB.", Glyph.Lyrics, Modifier.fillMaxWidth().weight(1f)) {
                FilledTonalButton(onClick = { edit = true }) { Text("Добавить текст") }
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth().clipToBounds()) {
                val viewport = maxHeight
                val nominalRow = (settings.lyricsFontSizeSp * 1.24f).dp + 14.dp
                val anchorSpace = (viewport - nominalRow).coerceAtLeast(0.dp)
                val aligned = settings.lyricsAutoScroll && synced
                val leading = if (aligned) when (settings.lyricsAnchor) {
                    LyricsAnchor.TOP -> 0.dp
                    LyricsAnchor.CENTER -> anchorSpace / 2f
                    LyricsAnchor.BOTTOM -> anchorSpace
                } else 0.dp
                val trailing = if (aligned) anchorSpace - leading else 0.dp
                LaunchedEffect(active, aligned, leading, motion) {
                    if (aligned && active != null) {
                        val visible = scroll.layoutInfo.visibleItemsInfo.firstOrNull { it.index == active }
                        if (visible != null && motion) {
                            scroll.animateScrollBy(visible.offset.toFloat(), spatialMotion(true))
                        } else {
                            scroll.scrollToItem(active)
                        }
                    }
                }
                val alignment = when (settings.lyricsTextAlignment) {
                    LyricsTextAlignment.LEFT -> TextAlign.Left
                    LyricsTextAlignment.CENTER -> TextAlign.Center
                    LyricsTextAlignment.RIGHT -> TextAlign.Right
                }
                LazyColumn(
                    Modifier.fillMaxSize().lyricEdges(aligned), state = scroll,
                    contentPadding = PaddingValues(top = leading, bottom = trailing),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    itemsIndexed(lyrics) { index, line ->
                        val highlight = index == active
                        val opacity by animateFloatAsState(
                            if (!synced || highlight || indexes.isEmpty()) 1f else .60f,
                            animationSpec = spatialMotion(motion), label = "Active lyric line",
                        )
                        val blurRadius by animateDpAsState(
                            if (synced && active != null && !highlight && settings.lyricsBlur) (settings.lyricsBlurStrength * 2f).dp else 0.dp,
                            spatialMotion(motion), label = "Inactive lyric blur",
                        )
                        val focusText = if (highlight && line.words.isNotEmpty()) buildAnnotatedString {
                            line.words.forEach { word ->
                                withStyle(SpanStyle(color = if (word.timeMs <= lyricPosition) color else color.copy(alpha = .60f))) {
                                    append(word.text)
                                }
                            }
                        } else buildAnnotatedString { append(line.text) }
                        val seek = line.timeMs?.let { (it + state.lyricsOffsetMs).coerceAtLeast(0) }
                        Text(
                            focusText,
                            Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp))
                                .then(if (seek != null && synced) Modifier.clickable(onClickLabel = "Перейти к строке") { model.seek(seek) } else Modifier)
                                .padding(7.dp).blur(blurRadius.coerceAtLeast(0.dp), BlurredEdgeTreatment.Unbounded),
                            color = color.copy(alpha = opacity.coerceIn(0f, 1f)),
                            textAlign = alignment,
                            style = MaterialTheme.typography.titleLarge.copy(fontSize = font, lineHeight = font * 1.24f),
                        )
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            LyricTransportKey(state.audio.playing, model::togglePlayback)
            Column(Modifier.weight(1f)) { SeekBar(state, model, tight = true) }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            Pill("Синхронно", synced, compact = true) { model.setPlayback(settings.copy(lyricsView = LyricsView.SYNCED)) }
            Pill("Обычный", !synced, compact = true) { model.setPlayback(settings.copy(lyricsView = LyricsView.PLAIN)) }
            Spacer(Modifier.weight(1f))
            Box {
                ToolIcon(Glyph.More, "Действия с текстом", Modifier.size(36.dp), tint = color) { controlsOpen = true }
                DropdownMenu(controlsOpen, { controlsOpen = false }) {
                    DropdownMenuItem(text = { Text("Редактировать текст") }, onClick = { controlsOpen = false; edit = true })
                    if (state.lyricsOnline) {
                        DropdownMenuItem(text = { Text("Найти текст в LRCLIB") }, onClick = { controlsOpen = false; search = true })
                    }
                    DropdownMenuItem(
                        text = { Text("Настроить синхронизацию") }, enabled = indexes.isNotEmpty(),
                        onClick = { controlsOpen = false; adjustTiming = true },
                    )
                }
            }
        }
    }
    if (search) LyricsSearchDialog(model, track) { search = false }
    if (adjustTiming) LyricsTimingDialog(model, track) { adjustTiming = false }
    if (edit) {
        var text by remember { mutableStateOf(state.lyricsText) }
        val scope = rememberCoroutineScope()
        AlertDialog(
            onDismissRequest = { edit = false }, title = { Text("Текст песни") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(190.dp), placeholder = { Text("Текст песни или LRC с временными метками") })
                    TextButton(onClick = {
                        choosePath("Открыть текст", filter = FileNameExtensionFilter("Тексты", "lrc", "txt"))?.let { path ->
                            scope.launch {
                                withContext(Dispatchers.IO) {
                                    runCatching { if (Files.size(path) <= 512_000) Files.readString(path) else null }.getOrNull()
                                }?.let { text = it }
                            }
                        }
                    }) { Text("Импорт файла") }
                }
            },
            confirmButton = { Button(onClick = { model.saveLyrics(track, text.takeIf(String::isNotBlank)); edit = false }) { Text("Сохранить") } },
            dismissButton = { TextButton(onClick = { edit = false }) { Text("Отмена") } },
        )
    }
}

@Composable
private fun NowChip(
    state: PlayerState,
    cover: CoverData?,
    artworkModifier: Modifier,
    artworkShape: Shape,
    openAlbum: (() -> Unit)?,
    artists: List<ArtistOption>,
    openArtist: (String) -> Unit,
    toggle: (() -> Unit)? = null,
) {
    val track = state.current ?: return
    val colors = MaterialTheme.colorScheme
    Surface(shape = CircleShape, color = colors.surfaceContainerLowest) {
        Row(
            Modifier.fillMaxWidth().height(51.dp).padding(horizontal = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            Box(artworkModifier.size(39.dp).clip(artworkShape).playerLink("Открыть альбом", openAlbum, onArt = true)) {
                Cover(cover, Modifier.fillMaxSize(), artworkShape, track)
            }
            TrackLabel(track, Modifier.weight(1f), artists = artists, openArtist = openArtist)
            if (toggle != null) {
                IconButton(onClick = toggle, modifier = Modifier.size(39.dp)) {
                    MorphingTransportGlyph(state.audio.playing, LocalContentColor.current, 23.dp)
                }
            } else if (state.audio.playing) {
                PixelIcon(Glyph.Stats, "Воспроизводится", Modifier.padding(end = 9.dp).size(18.dp))
            }
        }
    }
}

private fun Modifier.lyricEdges(enabled: Boolean): Modifier {
    if (!enabled) return this
    return graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }.drawWithContent {
        drawContent()
        val feather = (20.dp.toPx() / size.height.coerceAtLeast(1f)).coerceAtMost(.18f)
        drawRect(
            brush = Brush.verticalGradient(
                0f to Color.Transparent, feather to Color.Black, 1f - feather to Color.Black, 1f to Color.Transparent,
            ),
            blendMode = BlendMode.DstIn,
        )
    }
}

@Composable
private fun LyricTransportKey(playing: Boolean, action: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    val corner by animateDpAsState(
        if (playing) 14.dp else 25.dp, spatialMotion(LocalPixelMotion.current), label = "Lyrics play shape",
    )
    Box(Modifier.size(44.dp)) {
        TransportKey(if (playing) "Пауза" else "Воспроизвести", Modifier.fillMaxSize(), colors.primary, corner, action) {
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
    val colors = MaterialTheme.colorScheme
    val height = state.appearance.dockHeightDp.dp
    val motion = LocalPixelMotion.current
    val trackTransition = androidx.compose.animation.core.updateTransition(PlayerTrackFrame(track, cover), label = "Mini player track")
    Surface(
        Modifier.fillMaxWidth().padding(bottom = 10.dp), shape = SoftCorner,
        color = colors.primaryContainer, contentColor = colors.onPrimaryContainer,
    ) {
        Row(
            Modifier.fillMaxWidth().height(height).padding(horizontal = 7.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                Modifier.weight(1f).clip(SoftCorner).clickable(onClickLabel = "Открыть плеер", onClick = open).padding(4.dp),
                verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                trackTransition.AnimatedContent(
                    modifier = Modifier.size((height - 16.dp).coerceIn(42.dp, 74.dp)).clip(CircleShape)
                        .playerLink("Открыть альбом", openAlbum, onArt = true),
                    contentKey = { it.track.path },
                    transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) },
                ) { displayed -> Cover(displayed.cover, Modifier.fillMaxSize(), CircleShape, displayed.track) }
                trackTransition.AnimatedContent(
                    modifier = Modifier.weight(1f).clipToBounds(),
                    contentKey = { it.track.path },
                    transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) },
                ) { displayed ->
                    TrackLabel(displayed.track, artists = artists.takeIf { displayed.track.path == track.path }.orEmpty(),
                        openArtist = openArtist)
                }
            }
            ToolIcon(Glyph.Previous, "Предыдущий трек", tint = colors.onPrimaryContainer, onClick = model::previous)
            FilledIconButton(onClick = model::togglePlayback) {
                MorphingTransportGlyph(state.audio.playing, LocalContentColor.current, 24.dp)
            }
            ToolIcon(Glyph.Next, "Следующий трек", tint = colors.onPrimaryContainer, onClick = model::next)
        }
    }
}
