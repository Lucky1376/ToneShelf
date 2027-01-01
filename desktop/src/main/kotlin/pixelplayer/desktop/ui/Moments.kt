package pixelplayer.desktop.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.SongMoment
import pixelplayer.desktop.audio.RepeatSection
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track

@Composable
internal fun MomentsPage(state: PlayerState, model: PlayerModel) {
    if (state.moments.isEmpty()) {
        Hint(tr("Любимые моменты"), tr("Нажми закладку в плеере, чтобы сохранить время или повторять фрагмент."), Glyph.Bookmark)
        return
    }
    var editing by remember { mutableStateOf<Pair<SongMoment, Track>?>(null) }
    var removing by remember { mutableStateOf<SongMoment?>(null) }
    val colors = MaterialTheme.colorScheme
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(5.dp)) {
        items(state.moments, key = { "${it.atMs}:${it.path}" }) { moment ->
            val known = model.momentTrack(moment.path)
            val external by produceState<Track?>(null, known, moment.path, state.artworkRevision) {
                if (known == null) value = model.externalMomentTrack(moment.path)
            }
            val track = known ?: external
            val looping = track != null && state.current?.path == track.path &&
                state.section != null && state.section == moment.section()
            val time = formatClock(moment.atMs) + (moment.endMs?.let { " – " + formatClock(it) } ?: "")
            fun play() {
                if (looping) model.clearSection()
                else if (track != null) model.playMoment(track, moment.atMs, moment.section())
            }
            Surface(shape = RoundedCornerShape(if (looping) 42.dp else 22.dp),
                color = if (looping) colors.primaryContainer else colors.surfaceContainer) {
                Row(Modifier.fillMaxWidth().clickable(enabled = track != null, onClick = ::play).padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Cover(track?.let { rememberArtwork(model, it) }, Modifier.size(58.dp), RoundedCornerShape(17.dp), track)
                    Column(Modifier.weight(1f)) {
                        Text(moment.name, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(listOf(track?.title ?: moment.title, track?.artist ?: moment.artist).filter(String::isNotBlank).joinToString(" · "),
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(if (track == null) tr("Трек недоступен") else time, color = colors.primary,
                            style = MaterialTheme.typography.labelLarge)
                    }
                    FilledTonalIconButton(::play, enabled = track != null) {
                        PixelIcon(if (looping) Glyph.Repeat else Glyph.Play, if (looping) tr("Выключить повтор A–B") else tr("Играть"))
                    }
                    ToolIcon(Glyph.Edit, tr("Изменить"), enabled = track != null) { track?.let { editing = moment to it } }
                    ToolIcon(Glyph.Close, tr("Удалить")) { removing = moment }
                }
            }
        }
    }
    editing?.let { (moment, track) ->
        MomentDialog(track, model, state, moment.atMs, moment) { editing = null }
    }
    removing?.let { moment ->
        AlertDialog(onDismissRequest = { removing = null }, title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить момент?")) },
            text = { Text(moment.name) },
            confirmButton = { TextButton({ model.deleteMoment(moment); removing = null }) { Text(tr("Удалить")) } },
            dismissButton = { TextButton({ removing = null }) { Text(tr("Отмена")) } })
    }
}

@Composable
internal fun MomentDialog(track: Track, model: PlayerModel, state: PlayerState, position: Long,
                          existing: SongMoment? = null, close: () -> Unit) {
    val key = model.playlistEntry(track.path)
    val total = state.audio.durationMs.takeIf { state.current?.path == track.path && it > 0 } ?: track.durationMs
    val current = state.section.takeIf { state.current?.path == track.path && existing == null }
    var name by remember { mutableStateOf(existing?.name.orEmpty()) }
    var loop by remember { mutableStateOf(existing?.endMs != null || current != null) }
    var start by remember { mutableLongStateOf((current?.startMs ?: position).coerceIn(0, (total - 1).coerceAtLeast(0))) }
    var end by remember { mutableLongStateOf((existing?.endMs ?: current?.endMs ?: (start + 15_000)).coerceAtMost(total)) }
    val moment = SongMoment(key, start, name.trim().ifEmpty { formatClock(start) }, track.title, track.artist, end.takeIf { loop })
    val labelA = if (loop) tr("Начало A") else tr("Позиция")
    val labelB = tr("Конец B")
    val valid = total > start && (!loop || end - start >= 500)
    val occupied = state.moments.any { it != existing && it.path == key && it.atMs == start }
    fun changeStart(value: Long) {
        start = value.coerceIn(0L, (total - if (loop) 500 else 1).coerceAtLeast(0))
        if (loop && end < start + 500) end = start + 500
    }
    fun precise(ms: Long) = formatClock(ms) + "." + (ms % 1000 / 100)
    AlertDialog(onDismissRequest = close, icon = { PixelIcon(Glyph.Bookmark, null) },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Любимый момент")) }, text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(track.title, style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    Pill(tr("Закладка"), !loop, Glyph.Bookmark, compact = true) { loop = false }
                    Pill(tr("Повтор A–B"), loop, Glyph.Repeat, compact = true) {
                        if (total >= 500) {
                            loop = true
                            start = start.coerceAtMost(total - 500)
                            if (end < start + 500) end = (start + 15_000).coerceAtMost(total)
                        }
                    }
                }
                if (moment.valid()) OutlinedTextField(name, { name = it.take(100) }, Modifier.fillMaxWidth(),
                    label = { Text(tr("Название момента")) }, placeholder = { Text(formatClock(start)) }, singleLine = true,
                    shape = RoundedCornerShape(18.dp))
                else Text(tr("Для потока доступен временный повтор без сохранения."))
                if (total > 0) {
                    MomentTime(labelA, precise(start), start, ::changeStart)
                    ExpressiveSlider(start.toFloat(), { changeStart(it.toLong()) },
                        Modifier.semantics { contentDescription = labelA }, 0f..total.toFloat())
                    if (loop) {
                        fun changeEnd(value: Long) { end = value.coerceAtLeast(start + 500).coerceAtMost(total) }
                        MomentTime(labelB, precise(end), end, ::changeEnd)
                        ExpressiveSlider(end.toFloat(), { changeEnd(it.toLong()) },
                            Modifier.semantics { contentDescription = labelB }, 0f..total.toFloat())
                    }
                }
                if (occupied) Text(tr("Здесь уже есть закладка."), color = MaterialTheme.colorScheme.error)
                FilledTonalButton({
                    model.playMoment(track, start, if (loop) RepeatSection(start, end) else null)
                    close()
                }, enabled = valid) {
                    PixelIcon(if (loop) Glyph.Repeat else Glyph.Play, null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (loop) tr("Включить повтор A–B") else tr("Послушать отсюда"))
                }
                if (current != null) TextButton({ model.clearSection(); close() }) { Text(tr("Выключить повтор A–B")) }
                if (existing == null) {
                    state.moments.filter { it.path == key }.sortedBy { it.atMs }.forEach { saved ->
                        TextButton({ model.playMoment(track, saved.atMs, saved.section()); close() }) {
                            Text(formatClock(saved.atMs) + " · " + saved.name)
                        }
                    }
                }
            }
        }, confirmButton = {
            if (moment.valid()) Button({
                model.saveMoment(moment, existing)
                if (loop) model.playMoment(track, start, moment.section())
                close()
            }, enabled = valid && !occupied) { Text(if (loop) tr("Сохранить и повторять") else tr("Сохранить")) }
        }, dismissButton = { TextButton(close) { Text(tr("Отмена")) } })
}

@Composable
private fun MomentTime(label: String, time: String, ms: Long, change: (Long) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text("$label · $time", Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
        TextButton({ change(ms - 100L) }) { Text("−0.1") }
        TextButton({ change(ms + 100L) }) { Text("+0.1") }
    }
}
