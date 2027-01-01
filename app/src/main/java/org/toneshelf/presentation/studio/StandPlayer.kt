@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package org.toneshelf.presentation.studio

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import org.toneshelf.R
import org.toneshelf.data.model.Song
import android.view.WindowManager
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.StateFlow
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import org.toneshelf.data.model.Lyrics
import org.toneshelf.data.preferences.*
import org.toneshelf.presentation.components.SyncedLyricsList
import org.toneshelf.presentation.components.rememberInterpolatedPlaybackPosition
import org.toneshelf.presentation.components.timedLyricsWithInstrumentalRows
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import kotlin.math.*

@Composable
internal fun StandPlayer(
    studio: PlayerStudio, song: Song, playing: Boolean, lyrics: Lyrics?, offset: Int,
    player: PlayerViewModel, pause: () -> Unit, previous: () -> Unit, next: () -> Unit, close: () -> Unit
) {
    val look = studio.look
    val canSeek = !song.id.startsWith("room:") || org.toneshelf.connect.canControlPlayer(player.links)
    val scheme = MaterialTheme.colorScheme
    val (a, b) = look.accents(scheme)
    val motion = rememberMotion(song.id, playing && (look.background || look.standEffect != 0))
    val playbackSpeed by player.playbackSpeed.collectAsStateWithLifecycle(initialValue = 1f)
    val showLyrics = look.textMode != 0 && (!lyrics?.synced.isNullOrEmpty() || !lyrics?.plain.isNullOrEmpty())
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        DisposableEffect(view, look.keepAwake) {
            val window = (view.parent as? DialogWindowProvider)?.window
            if (window != null) {
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.BLACK))
                if (look.keepAwake) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                WindowCompat.getInsetsController(window, view).apply {
                    systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                    hide(WindowInsetsCompat.Type.systemBars())
                }
            }
            onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
        }
        var interaction by remember { mutableIntStateOf(0) }
        var controls by remember { mutableStateOf(true) }
        LaunchedEffect(interaction, playing) {
            controls = true
            if (playing) { delay(3900); controls = false }
        }
        val ink = lerp(Color.White, a, .12f)
        val base = lerp(Color(0xFF0D0B10), a, .11f)
        BoxWithConstraints(Modifier.fillMaxSize().background(base).pointerInput(Unit) {
            awaitEachGesture {
                awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                interaction++
            }
        }) {
            val wide = maxWidth > maxHeight
            val showFull = showLyrics && look.textMode == 2
            val height = maxHeight
            val docked = wide && maxWidth >= 520.dp
            if (look.background) {
                Spacer(Modifier.matchParentSize().graphicsLayer().drawWithCache {
                    val radius = size.maxDimension * .62f
                    val first = Brush.radialGradient(listOf(a, Color.Transparent), center = Offset.Zero, radius = radius)
                    val second = Brush.radialGradient(listOf(b, Color.Transparent), center = Offset.Zero, radius = radius)
                    onDrawBehind {
                        motion.tick
                        val phase = motion.angle
                        val strength = look.beat
                        val zoom = 1f + strength * motion.bass * .22f
                        translate(size.width * (.3f + .17f * cos(phase)), size.height * (.32f + .14f * sin(phase))) {
                            scale(zoom, pivot = Offset.Zero) {
                                drawCircle(first, radius, Offset.Zero, alpha = .26f + strength * .11f * motion.bass)
                            }
                        }
                        translate(size.width * (.83f + .09f * sin(phase)), size.height * (.74f + .1f * cos(phase))) {
                            scale(zoom, pivot = Offset.Zero) {
                                drawCircle(second, radius, Offset.Zero, alpha = .21f + strength * .11f * motion.voice)
                            }
                        }
                    }
                })
            }
            val hero: @Composable (Modifier) -> Unit = { bounds ->
                BoxWithConstraints(bounds, contentAlignment = Alignment.Center) {
                    val edge = minOf(maxWidth * .87f, (maxHeight - 78.dp).coerceAtLeast(70.dp)) * look.scale
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.fillMaxWidth()) {
                        Box(Modifier.size(edge).pointerInput(Unit) {
                            detectTransformGestures { _, _, zoom, _ ->
                                val now = studio.look
                                studio.look = now.copy(scale = (now.scale * zoom).coerceIn(.45f, 1f))
                            }
                        }.pointerInput(Unit) {
                            detectTapGestures(onLongPress = { studio.page = StudioPage.StandOptions })
                        }) {
                            StudioCover(song, look, motion, true, Modifier.fillMaxSize())
                        }
                        Spacer(Modifier.height(18.dp))
                        Text(song.title, Modifier.padding(horizontal = 12.dp), color = ink, maxLines = 1,
                            style = if (height < 420.dp) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineSmall,
                            overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Bold)
                        Text(song.displayArtist, Modifier.padding(horizontal = 14.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                            style = MaterialTheme.typography.bodyLarge, color = ink.copy(.72f))
                    }
                }
            }
            val words: @Composable (Modifier) -> Unit = { modifier ->
                if (showLyrics) key(song.id) {
                    StandLyrics(lyrics, look, player.displayPosition, offset, playing, ink,
                        playbackSpeed, song.duration, player::seekTo, modifier)
                }
            }
            val bounds = Modifier.fillMaxSize().displayCutoutPadding().padding(horizontal = 18.dp)
            if (wide && showLyrics) {
                Row(bounds.padding(top = 48.dp, bottom = 68.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                    hero(Modifier.weight(if (showFull) .43f else .52f).fillMaxHeight())
                    words(Modifier.weight(if (showFull) .57f else .48f).fillMaxHeight())
                }
            } else {
                Column(bounds.padding(top = 52.dp, bottom = if (wide) 68.dp else 114.dp), horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center) {
                    hero(if (showLyrics) Modifier.fillMaxWidth().weight(if (showFull) .50f else .73f)
                         else Modifier.widthIn(max = 680.dp).fillMaxSize())
                    if (showLyrics) words(Modifier.fillMaxWidth().weight(if (showFull) .50f else .27f))
                }
            }
            CompositionLocalProvider(LocalContentColor provides ink) {
                Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().displayCutoutPadding().padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Row(Modifier.weight(1f).height(48.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Rounded.GraphicEq, null, Modifier.size(19.dp), tint = ink.copy(.76f))
                        Text("ToneShelf", fontWeight = FontWeight.SemiBold, color = ink.copy(.76f))
                    }
                    AnimatedVisibility(controls, enter = fadeIn(), exit = fadeOut()) {
                        Row {
                            IconButton({ studio.page = StudioPage.StandOptions }) { Icon(Icons.Rounded.Tune, stringResource(R.string.studio_settings)) }
                            IconButton(close) { Icon(Icons.Rounded.Close, stringResource(R.string.studio_close)) }
                        }
                    }
                }
                val transport: @Composable () -> Unit = {
                    Surface(color = base.copy(.89f), shape = CircleShape) {
                        Row(Modifier.padding(5.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            IconButton(previous) { Icon(Icons.Rounded.SkipPrevious, stringResource(R.string.studio_previous), tint = ink) }
                            FilledTonalButton(pause, Modifier.height(48.dp).width(83.dp), contentPadding = PaddingValues(0.dp)) {
                                Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, if (playing) stringResource(R.string.studio_pause) else stringResource(R.string.studio_play))
                            }
                            IconButton(next) { Icon(Icons.Rounded.SkipNext, stringResource(R.string.studio_next), tint = ink) }
                        }
                    }
                }
                val dock = Modifier.align(Alignment.BottomCenter).displayCutoutPadding()
                if (docked) {
                    Row(dock.widthIn(max = 760.dp).fillMaxWidth().padding(horizontal = 24.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        AnimatedVisibility(controls) { Box(Modifier.padding(end = 16.dp)) { transport() } }
                        StandTimeline(song, player.displayPosition, playing, playbackSpeed, ink, canSeek,
                            player::seekTo, Modifier.weight(1f))
                    }
                } else {
                    StandTimeline(song, player.displayPosition, playing, playbackSpeed, ink, canSeek, player::seekTo,
                        dock.widthIn(max = 560.dp).fillMaxWidth().padding(horizontal = 28.dp).padding(bottom = 8.dp))
                    AnimatedVisibility(controls, dock.padding(bottom = 56.dp),
                        enter = fadeIn(), exit = fadeOut()) { transport() }
                }
            }
        }
    }
}

@Composable
private fun StandTimeline(
    song: Song, position: StateFlow<Long>, playing: Boolean, playbackSpeed: Float,
    ink: Color, enabled: Boolean, seek: (Long) -> Unit, modifier: Modifier,
) {
    val duration = song.duration
    if (duration <= 0L) return
    key(song.id, enabled) {
        val sampled = position.collectAsStateWithLifecycle()
        var drag by remember { mutableStateOf<Float?>(null) }
        val now by rememberInterpolatedPlaybackPosition(
            sampledPosition = sampled,
            isPlaying = playing && drag == null,
            playbackSpeed = playbackSpeed,
            positionOverrideMs = null,
        )
        Slider(drag ?: (now.toFloat() / duration).coerceIn(0f, 1f), { drag = it }, modifier, enabled = enabled,
            onValueChangeFinished = {
                drag?.let { seek((duration * it).roundToLong()) }
                drag = null
            },
            colors = SliderDefaults.colors(thumbColor = ink, activeTrackColor = ink, inactiveTrackColor = ink.copy(.22f)))
    }
}

@Composable
private fun StandLyrics(
    lyrics: Lyrics, look: PlayerLook, clock: StateFlow<Long>, offset: Int, playing: Boolean, ink: Color,
    speed: Float, duration: Long, seek: (Long) -> Unit, modifier: Modifier
) {
    val context = LocalContext.current
    val prefs by context.dataStore.data.collectAsStateWithLifecycle(initialValue = null)
    val timed = remember(lyrics.synced, offset, duration) {
        timedLyricsWithInstrumentalRows(lyrics.synced.orEmpty(), offset.toLong(), duration).toImmutableList()
    }
    val alignments = listOf("left", "center", "right")
    val align = if (look.followLyrics) prefs?.get(stringPreferencesKey("lyrics_alignment")) ?: "left"
        else alignments[look.alignment]
    val font = if (look.followLyrics) sanitizeLyricsFontSize(prefs?.get(LYRICS_FONT_SIZE_SP_KEY) ?: DEFAULT_LYRICS_FONT_SIZE_SP)
        else look.textSize
    val blur = when {
        !look.followLyrics -> look.blur
        prefs?.get(booleanPreferencesKey("animated_lyrics_blur_enabled")) == false -> 0f
        else -> prefs?.get(floatPreferencesKey("animated_lyrics_blur_strength")) ?: 2.5f
    }
    val style = MaterialTheme.typography.titleLarge.copy(fontSize = font.sp, lineHeight = (font * 1.28f).sp,
        fontWeight = FontWeight.Bold, textAlign = when (align) {
            "right" -> TextAlign.End
            "center" -> TextAlign.Center
            else -> TextAlign.Start
        })
    BoxWithConstraints(modifier.clipToBounds().graphicsLayer {
        alpha = look.opacity
        compositingStrategy = CompositingStrategy.ModulateAlpha
    }, contentAlignment = Alignment.Center) {
        if (look.textMode == 1) {
            val position = clock.collectAsStateWithLifecycle()
            val active by remember(timed, offset) {
                derivedStateOf { timed.binarySearchBy(position.value + offset) { it.time.toLong() }.let { if (it < 0) -it-2 else it } }
            }
            val line = if (timed.isEmpty()) lyrics.plain?.firstOrNull { it.isNotBlank() } else timed.getOrNull(active)?.line
            AnimatedContent(line, label = "stand lyrics") { text ->
                Text(text.orEmpty(), Modifier.fillMaxWidth(), style = style, color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        } else if (timed.isNotEmpty()) {
            SyncedLyricsList(
                lines = timed, listState = rememberLazyListState(), playbackPositionFlow = clock, isPlaying = playing,
                playbackSpeed = speed, lyricsSyncOffset = offset, accentColor = ink, textStyle = style,
                onLineClick = { seek((it.time.toLong() - offset).coerceAtLeast(0L)) },
                highlightZoneFraction = .45f, highlightOffsetDp = 0.dp, autoscrollAnimationSpec = spring(.94f, 260f),
                useLineDurationForScroll = false, useAnimatedLyrics = true,
                animatedLyricsBlurEnabled = blur > 0f, animatedLyricsBlurStrength = blur,
                showTranslation = prefs?.get(booleanPreferencesKey("show_lyrics_translation")) ?: true,
                showRomanization = prefs?.get(booleanPreferencesKey("show_lyrics_romanization")) ?: false,
                lyricsAlignment = align, immersiveMode = true,
                wordHighlightStyle = LyricsWordHighlightStyle.fromStorage(prefs?.get(LYRICS_WORD_HIGHLIGHT_STYLE_KEY)),
                duetLayoutEnabled = prefs?.get(LYRICS_DUET_LAYOUT_KEY) ?: true,
                showBackgroundVocals = prefs?.get(SHOW_LYRICS_BACKGROUND_VOCALS_KEY) ?: true,
                contentPadding = PaddingValues(vertical = maxHeight * .42f), modifier = Modifier.fillMaxSize()
            )
        } else {
            LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp),
                contentPadding = PaddingValues(vertical = 32.dp)) {
                items(lyrics.plain.orEmpty()) { line -> Text(line, Modifier.fillMaxWidth(), style = style, color = ink) }
            }
        }
    }
}
