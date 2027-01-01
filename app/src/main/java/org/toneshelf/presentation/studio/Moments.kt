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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.toneshelf.R
import org.toneshelf.data.model.Song
import android.widget.Toast
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.progressSemantics
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import org.toneshelf.data.service.player.Waveform
import org.toneshelf.data.service.player.MomentLoop
import org.toneshelf.presentation.viewmodel.AudioBookmarksViewModel
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import kotlin.math.*

@Composable
internal fun rememberPeaks(song: Song, load: Boolean = true): FloatArray? {
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    val context = LocalContext.current.applicationContext
    return key(song.id, song.dateModified, song.duration, song.contentUriString, song.path) {
        var peaks by remember { mutableStateOf(Waveform.cached(song)) }
        val canLoad = load && lifecycle.isAtLeast(Lifecycle.State.STARTED)
        LaunchedEffect(canLoad) {
            if (canLoad) {
                peaks = Waveform.load(context, song) { peaks = it }
            }
        }
        peaks
    }
}

private fun DrawScope.bars(
    bins: FloatArray, start: Float, end: Float, active: Color, rest: Color,
    focus: Float? = null
) {
    val n = (size.width / 3.6.dp.toPx()).toInt().coerceIn(2, bins.size)
    val width = size.width / n
    for (i in 0 until n) {
        val x = (i + .5f) * width
        val t = (i + .5f) / n
        val from = i * bins.size / n
        val to = (i + 1) * bins.size / n
        var energy = 0f
        for (j in from until to) energy += bins[j]
        energy /= to - from
        val lift = if (focus == null) 0f else (1f - abs(t-focus)*9f).coerceIn(0f,1f)
        val amplitude = (.065f + .72f*energy) * center.y * (1f + .28f * lift)
        drawLine(if (t in start..end) active else rest, Offset(x,center.y-amplitude),
            Offset(x,center.y+amplitude), width*.62f, StrokeCap.Round)
    }
}

@Composable
internal fun WaveformSeek(
    song: Song, bins: FloatArray, fraction: State<Float>, inset: Dp, tint: Color,
    change: (Float) -> Unit, commit: (Float) -> Unit,
) {
    val onChange by rememberUpdatedState(change)
    val onCommit by rememberUpdatedState(commit)
    var finger by remember(song.id) { mutableStateOf<Float?>(null) }
    val label = stringResource(R.string.studio_moment_seek)
    val coarse by remember(fraction) { derivedStateOf { (fraction.value * 100).roundToInt()/100f } }
    val haptic = LocalHapticFeedback.current
    Canvas(Modifier.fillMaxWidth().height(64.dp).padding(horizontal = inset)
        .semantics {
            contentDescription = label
            setProgress { onCommit(it.coerceIn(0f,1f)); true }
        }.progressSemantics(coarse).pointerInput(song.id) {
            awaitEachGesture {
                val down = awaitFirstDown()
                down.consume()
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                finger = (down.position.x / size.width).coerceIn(0f,1f)
                onChange(finger!!)
                do {
                    val point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    finger = (point.position.x / size.width).coerceIn(0f,1f)
                    onChange(finger!!)
                    point.consume()
                } while (point.pressed)
                onCommit(finger!!)
                finger = null
            }
        }.padding(vertical=9.dp)) {
        val value = finger ?: fraction.value.coerceIn(0f,1f)
        bars(bins,0f,value,tint,tint.copy(alpha=.28f),finger)
        drawLine(tint,Offset(value*size.width,0f),Offset(value*size.width,size.height),4.dp.toPx(),StrokeCap.Round)
    }
    finger?.let { at ->
        val span = min(74, bins.size)
        val first = (at * bins.size - span / 2f).roundToInt().coerceIn(0, bins.size - span)
        val detail = remember(bins, first) { bins.copyOfRange(first, first + span) }
        val marker = ((at * bins.size - first) / span).coerceIn(0f, 1f)
        val scheme = MaterialTheme.colorScheme
        Box(Modifier.fillMaxWidth().height(64.dp).offset(y = (-58).dp), contentAlignment = Alignment.Center) {
            Surface(shape = RoundedCornerShape(22.dp), color = scheme.inverseSurface) {
                Column(Modifier.width(176.dp).padding(horizontal = 12.dp, vertical = 6.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(momentTime((at * song.duration).roundToLong()), color = scheme.inverseOnSurface, style = MaterialTheme.typography.labelLarge)
                    Canvas(Modifier.fillMaxWidth().height(26.dp)) {
                        bars(detail, 0f, marker, scheme.inversePrimary, scheme.inverseOnSurface.copy(.45f))
                        drawLine(scheme.inverseOnSurface, Offset(size.width * marker, 0f),
                            Offset(size.width * marker, size.height), 2.dp.toPx())
                    }
                }
            }
        }
    }
}

internal fun momentTime(ms: Long): String {
    val sec = ms.coerceAtLeast(0L) / 1000
    return "${sec/60}:${(sec%60).toString().padStart(2,'0')}.${(ms/100)%10}"
}

@Composable
internal fun MomentEditor(song: Song, player: PlayerViewModel, playing: Boolean, pause: () -> Unit,
                          back: () -> Unit, model: AudioBookmarksViewModel = hiltViewModel()) {
    val context = LocalContext.current
    val color = MaterialTheme.colorScheme
    val current = player.currentPlaybackPosition
    val bookmarks by model.allBookmarks.collectAsStateWithLifecycle()
    val saved = remember(song.id,bookmarks) { bookmarks.filter { it.songId == song.id } }
    val duration = song.duration.coerceAtLeast(0L)
    val loop by MomentLoop.active.collectAsStateWithLifecycle()
    val peaks = rememberPeaks(song)
    val gap = 300L
    var id by remember(song.id) { mutableStateOf<Long?>(null) }
    var name by remember(song.id) { mutableStateOf("") }
    var start by remember(song.id) { mutableLongStateOf(current.value.coerceIn(0L,duration)) }
    var end by remember(song.id) { mutableStateOf<Long?>(null) }
    val finish = end
    fun begin(value: Long) { start = value.coerceIn(0L, (end?.minus(gap) ?: duration).coerceAtLeast(0L)) }
    fun finishAt(value: Long) {
        if (duration < gap) return
        start = min(start, duration - gap)
        end = value.coerceIn(start + gap,duration)
    }
    fun play(a: Long, b: Long?) {
        MomentLoop.active.value = null
        player.seekTo(a)
        if (!playing) pause()
        if (b != null && b - a >= gap && b <= duration) MomentLoop.active.value = MomentLoop(song.id,a,b)
    }
    StudioHeader(stringResource(R.string.studio_moments), back, true)
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        org.toneshelf.presentation.components.OptimizedAlbumArt(song.albumArtUriString,song.title,
            Modifier.size(60.dp).clip(RoundedCornerShape(18.dp)), coil.size.Size(192, 192))
        Column(Modifier.weight(1f)) {
            Text(song.title, maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleMedium)
            Text(song.displayArtist,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.bodyMedium)
        }
        FilledTonalIconButton(pause) { Icon(if (playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,if(playing)stringResource(R.string.studio_pause) else stringResource(R.string.studio_play)) }
    }
    loop?.let { active ->
        FilledTonalButton({ MomentLoop.active.value = null }, Modifier.fillMaxWidth()) {
            Icon(Icons.Rounded.RepeatOne,null)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.studio_loop_stop))
                Text(momentTime(active.start) + " – " + momentTime(active.end), style = MaterialTheme.typography.labelSmall)
            }
            Icon(Icons.Rounded.Stop, null)
        }
    }
    if (duration < gap) {
        Text(stringResource(R.string.studio_no_range))
        return
    }
    StudioSegments(listOf(stringResource(R.string.studio_point),stringResource(R.string.studio_section)), if (finish == null) 0 else 1) {
        if (it == 0) end = null else finishAt(start+12000)
    }
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp)).background(color.secondaryContainer)
        .padding(14.dp)) {
        val progress = current.collectAsStateWithLifecycle()
        if (peaks != null) Canvas(Modifier.fillMaxWidth().height(72.dp)
            .pointerInput(song.id, finish != null, duration) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val ms = down.position.x / size.width * duration
                    val moveEnd = end?.let { abs(ms - it) < abs(ms - start) } ?: false
                    var point = down
                    do {
                        val at = (point.position.x / size.width * duration).roundToLong()
                        if (moveEnd) finishAt(at) else begin(at)
                        point.consume()
                        point = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    } while (point.pressed)
                }
            }) {
            bars(peaks, start.toFloat()/duration, (finish ?: start).toFloat()/duration, color.onSecondaryContainer,
                color.onSecondaryContainer.copy(.3f))
            for (ms in listOfNotNull(start, finish)) {
                val handle = ms.toFloat() / duration * size.width
                drawLine(color.onSecondaryContainer, Offset(handle,0f),Offset(handle,size.height),3.dp.toPx(),StrokeCap.Round)
            }
            val x = progress.value.toFloat() / duration * size.width
            drawLine(color.tertiary,Offset(x,0f),Offset(x,size.height),3.dp.toPx())
        }
        if (finish != null) {
            RangeSlider(value = start.toFloat()..finish.toFloat(), valueRange = 0f..duration.toFloat(),
                onValueChange = { range ->
                    if (range.endInclusive - range.start >= gap) {
                        start = range.start.roundToLong().coerceIn(0,duration-gap)
                        finishAt(range.endInclusive.roundToLong())
                    }
                })
        } else Slider(start.toFloat(), { begin(it.roundToLong()) }, valueRange = 0f..duration.toFloat())
        @Composable fun Adjust(label: String, ms: Long, set: (Long) -> Unit) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(label, Modifier.weight(1f), color=color.onSecondaryContainer,style=MaterialTheme.typography.labelLarge)
                TextButton({set(ms-100)}) { Text("−0.1") }
                Text(momentTime(ms),color=color.onSecondaryContainer,style=MaterialTheme.typography.titleMedium)
                TextButton({set(ms+100)}) { Text("+0.1") }
            }
        }
        Adjust("A", start, ::begin)
        if(finish != null) Adjust("B", finish, ::finishAt)
    }
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        FilledTonalButton({ begin(current.value) },Modifier.weight(1f)) { Text(stringResource(R.string.studio_set_a)) }
        FilledTonalButton({ finishAt(current.value) },Modifier.weight(1f)) { Text(stringResource(R.string.studio_set_b)) }
    }
    OutlinedTextField(name, {name=it.take(100)}, Modifier.fillMaxWidth(), label = {Text(stringResource(R.string.studio_name))},
        placeholder = { Text(momentTime(start)) },singleLine = true,shape=RoundedCornerShape(20.dp))
    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
        FilledTonalIconButton({play(start,null)}) { Icon(Icons.Rounded.PlayArrow,stringResource(R.string.studio_seek_start)) }
        if (finish != null) FilledTonalIconButton({play(start,finish)}) { Icon(Icons.Rounded.RepeatOne,stringResource(R.string.studio_loop)) }
        Button({
            model.addBookmark(song,name.trim().ifBlank { momentTime(start) },start,finish,id)
            id = null; name = ""
            Toast.makeText(context,R.string.studio_moment_saved,Toast.LENGTH_SHORT).show()
        },Modifier.weight(1f)) { Text(stringResource(R.string.studio_save)) }
        if (id!=null) TextButton({ id=null;name="";end=null;begin(current.value) }) { Text(stringResource(R.string.studio_new)) }
    }
    Text(stringResource(R.string.studio_moment_note),color=color.onSurfaceVariant,style=MaterialTheme.typography.bodySmall)
    if (saved.isNotEmpty()) Text(stringResource(R.string.studio_bookmarks), style=MaterialTheme.typography.titleMedium)
    saved.forEach { entry ->
        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp))
            .background(if (id==entry.id) color.primaryContainer else color.surfaceContainerHigh)
            .padding(6.dp),verticalAlignment=Alignment.CenterVertically) {
            FilledTonalIconButton({ play(entry.timestampMs,null) }) { Icon(Icons.Rounded.PlayArrow,stringResource(R.string.studio_seek_start)) }
            Column(Modifier.weight(1f).padding(horizontal=6.dp)) {
                Text(entry.title,maxLines=1,overflow=TextOverflow.Ellipsis,style=MaterialTheme.typography.titleSmall)
                Text(momentTime(entry.timestampMs)+(entry.endMs?.let { " – "+momentTime(it) } ?: ""),
                    style=MaterialTheme.typography.labelMedium)
            }
            if (entry.endMs != null) IconButton({play(entry.timestampMs, entry.endMs)}) {Icon(Icons.Rounded.RepeatOne,stringResource(R.string.studio_loop))}
            IconButton({
                id = entry.id
                name = entry.title
                end = null
                begin(entry.timestampMs)
                entry.endMs?.let(::finishAt)
            }) { Icon(Icons.Rounded.Edit, stringResource(R.string.studio_change)) }
        }
    }
}
