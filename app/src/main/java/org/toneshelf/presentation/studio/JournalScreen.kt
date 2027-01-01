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
import androidx.compose.animation.AnimatedContent
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import kotlinx.coroutines.*
import org.toneshelf.data.stats.*
import org.toneshelf.presentation.components.OptimizedAlbumArt
import org.toneshelf.presentation.viewmodel.PlayerViewModel
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.sqrt

@Composable
private fun durationText(value: Long): String = when {
    value < 60_000L -> stringResource(R.string.studio_duration_sec, (value / 1000).coerceAtLeast(1L))
    value < 3_600_000L -> stringResource(R.string.studio_duration_min, value / 60_000)
    else -> stringResource(R.string.studio_duration_hr, value / 3_600_000, value / 60_000 % 60)
}

private fun YearMonth.label() = format(DateTimeFormatter.ofPattern("LLLL yyyy")).replaceFirstChar { it.titlecase() }
private fun LocalDate.label() = format(DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM))
private fun Long.local() = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault())

@Composable
internal fun ListeningMemory(songs: List<Song>, model: JournalViewModel = hiltViewModel()) {
    val update by model.refresh.collectAsStateWithLifecycle()
    val result by produceState<Memory?>(null, songs, update) {
        try { value = model.memory(songs) }
        catch (cancelled: CancellationException) { throw cancelled }
        catch (_: Exception) { value = null }
    }
    val memory = result ?: return
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().padding(vertical = 6.dp)
        .background(c.secondaryContainer, RoundedCornerShape(22.dp)).padding(14.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Icon(Icons.Rounded.History, null, tint = c.onSecondaryContainer)
        Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(durationText(memory.duration) + "  ·  " + stringResource(R.string.studio_listens, memory.total),
                color = c.onSecondaryContainer, style = MaterialTheme.typography.titleSmall)
            Text(stringResource(R.string.studio_first_time) + " · " + memory.first.local().toLocalDate().label() +
                " " + memory.first.local().format(DateTimeFormatter.ofPattern("HH:mm")) +
                "\n" + stringResource(R.string.studio_most_time) + " · " + memory.peak.label(),
                color = c.onSecondaryContainer, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun StudioDialog(title: String, close: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.surfaceContainerLow) {
            Box(contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 720.dp).fillMaxHeight().imePadding()
                    .padding(horizontal = 16.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    StudioHeader(title, close)
                    content()
                }
            }
        }
    }
}

@Composable
internal fun <T : Any> StudioLoad(
    load: suspend () -> T, content: @Composable (T) -> Unit
) {
    var retry by remember { mutableIntStateOf(0) }
    var data by remember { mutableStateOf<T?>(null) }
    var failed by remember { mutableStateOf(false) }
    LaunchedEffect(retry) {
        failed = false
        try { data = load() }
        catch (e: CancellationException) { throw e }
        catch (_: Exception) { failed = true }
    }
    val ready = data
    when {
        failed -> StudioOption(Icons.Rounded.Refresh, stringResource(R.string.studio_retry), stringResource(R.string.studio_loading_error)) { retry++ }
        ready != null -> content(ready)
        else -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    }
}

@Composable
internal fun JournalEntry(player: PlayerViewModel, modifier: Modifier = Modifier) {
    var open by rememberSaveable { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    Surface({ open = true }, modifier.fillMaxWidth(), shape = RoundedCornerShape(32.dp), color = c.primaryContainer) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(54.dp).background(c.primary, RoundedCornerShape(22.dp, 10.dp, 22.dp, 10.dp)),
                contentAlignment = Alignment.Center) { Icon(Icons.Rounded.History, null, tint = c.onPrimary) }
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.studio_history_entry), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Text(stringResource(R.string.studio_intro), style = MaterialTheme.typography.bodySmall)
            }
            Icon(Icons.Rounded.ChevronRight, null)
        }
    }
    if (open) JournalWindow(player, { open = false })
}

@Composable
private fun JournalWindow(player: PlayerViewModel, close: () -> Unit, model: JournalViewModel = hiltViewModel()) {
    val scope = rememberCoroutineScope()
    var waiting by remember { mutableStateOf(false) }
    var unavailable by remember { mutableIntStateOf(0) }
    var queue by remember { mutableStateOf(emptyList<Song>()) }
    var name by remember { mutableStateOf("") }
    fun play(songs: List<Song>) {
        player.playSongs(songs, songs.first(), name, chronological = true)
        close()
    }
    StudioDialog(stringResource(R.string.studio_history_entry), close) {
        if (waiting) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (unavailable > 0) AlertDialog(
            onDismissRequest = { unavailable = 0 },
            title = { Text(stringResource(R.string.studio_miss_count, unavailable)) },
            text = { Text(if (queue.isEmpty()) stringResource(R.string.studio_song_missing) else stringResource(R.string.studio_missing_note)) },
            confirmButton = { if (queue.isNotEmpty()) Button({ play(queue) }) { Text(stringResource(R.string.studio_play_more)) } },
            dismissButton = { TextButton({ unavailable = 0 }) { Text(stringResource(R.string.studio_cancel)) } }
        )
        StudioLoad(model::journal) { data ->
            JournalBody(data, player.links) { title, entries ->
                if (!waiting && entries.isNotEmpty()) {
                    waiting = true
                    name = title
                    scope.launch {
                        try {
                            val list = model.playable(entries.mapNotNull { data.songs[it.id] })
                            if (list.size == entries.size) play(list) else {
                                queue = list
                                unavailable = entries.size - list.size
                            }
                        } finally { waiting = false }
                    }
                }
            }
        }
    }
}

@Composable
private fun JournalBody(data: ListeningJournal, hub: org.toneshelf.connect.LinkHub, play: (String, List<JournalPlay>) -> Unit) {
    var source by remember { mutableStateOf<String?>(null) }
    org.toneshelf.connect.DeviceFilter(hub, data.devices, source) { source = it }
    val now = remember { YearMonth.now() }
    var month by remember { mutableStateOf(data.months.lastOrNull()?.coerceAtMost(now) ?: now) }
    var yearly by remember { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val fullYear = tab == 0 && yearly
    val minimum = data.months.firstOrNull() ?: now
    fun adjust(n: Long) { month = (if (fullYear) month.plusYears(n) else month.plusMonths(n)).coerceIn(minOf(minimum,now), now) }
    val title = if (fullYear) month.year.toString() else month.label()
    StudioSegments(listOf(stringResource(R.string.studio_recap), stringResource(R.string.studio_calendar), stringResource(R.string.studio_map)), tab) { tab = it }
    if (tab == 0) StudioSegments(listOf(stringResource(R.string.studio_month), stringResource(R.string.studio_year)), if (yearly) 1 else 0) { yearly = it == 1 }
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton({ adjust(-1) }, enabled = if (fullYear) month.year > minimum.year else month > minimum) {
            Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.studio_period_prev))
        }
        Text(title, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold)
        FilledTonalIconButton({ adjust(1) }, enabled = if (fullYear) month.year < now.year else month < now) {
            Icon(Icons.Rounded.ChevronRight, stringResource(R.string.studio_period_next))
        }
    }
    key(month, fullYear, source) {
        StudioLoad({ withContext(Dispatchers.Default) { (source?.let(data::fromDevice) ?: data).period(month, fullYear) } }) { period ->
            when {
                tab == 1 -> JournalCalendar(month, period, data.songs, play)
                period.plays.isEmpty() && period.skips.isEmpty() -> Column(
                    Modifier.verticalScroll(rememberScrollState()).padding(vertical = 18.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    Icon(Icons.Rounded.Headphones, null, Modifier.size(58.dp), tint = MaterialTheme.colorScheme.primary)
                    Text(stringResource(R.string.studio_story_none), style = MaterialTheme.typography.headlineSmall)
                    Text(stringResource(R.string.studio_story_help))
                    Text(stringResource(R.string.studio_personal), style = MaterialTheme.typography.bodySmall)
                }
                tab == 0 -> StorySlides(title, period, data.songs, yearly, hub, play)
                else -> TasteMap(period, data.songs, play)
            }
        }
    }
}

@Composable
private fun JournalCalendar(
    month: YearMonth, period: JournalPeriod, songs: Map<String, Song>, play: (String, List<JournalPlay>) -> Unit
) {
    val c = MaterialTheme.colorScheme
    val times = remember(period) { period.days.mapValues { listenedTime(it.value) } }
    val peak = times.values.maxOrNull()?.coerceAtLeast(1L) ?: 1L
    var date by remember(month) { mutableStateOf(period.days.keys.maxOrNull() ?: LocalDate.now().let {
        if (YearMonth.from(it) == month) it else month.atDay(1)
    }) }
    val selected = period.days[date].orEmpty()
    val start = month.atDay(1).dayOfWeek.value - 1
    LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            Column(Modifier.fillMaxWidth().background(c.surfaceContainerHigh, RoundedCornerShape(28.dp)).padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Row {
                    for (day in DayOfWeek.entries) Text(day.getDisplayName(TextStyle.SHORT, Locale.getDefault()),
                        Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall,
                        color = c.onSurfaceVariant)
                }
                repeat((start + month.lengthOfMonth() + 6) / 7) { week ->
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        repeat(7) { dow ->
                            val d = week * 7 + dow - start + 1
                            if (d !in 1..month.lengthOfMonth()) Spacer(Modifier.weight(1f))
                            else {
                                val day = month.atDay(d)
                                val level = sqrt((times[day] ?: 0L).toFloat() / peak)
                                val chosen = day == date
                                val mask = if (chosen) CircleShape else RoundedCornerShape(12.dp)
                                val description = day.label() + ", " + (times[day]?.let { durationText(it) } ?: stringResource(R.string.studio_no_history_day))
                                Box(Modifier.weight(1f).heightIn(max = 60.dp).aspectRatio(1f).clip(mask)
                                    .background(when { chosen -> c.primary; level == 0f -> c.surfaceContainerLow
                                        else -> c.primary.copy(.12f + .38f * level) })
                                    .semantics { contentDescription = description }.clickable { date = day },
                                    contentAlignment = Alignment.Center) {
                                    Text(d.toString(), color = if (chosen) c.onPrimary else c.onSurface,
                                        fontWeight = if (level > 0f) FontWeight.Bold else FontWeight.Normal)
                                }
                            }
                        }
                    }
                }
            }
        }
        item {
            Text(date.label() + (times[date]?.let { "  ·  " + durationText(it) } ?: ""),
                Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.titleMedium)
            if (selected.isNotEmpty()) {
                Button({ play(date.label(), selected) }, Modifier.fillMaxWidth().heightIn(min = 50.dp)) {
                    Icon(Icons.Rounded.PlayArrow, null)
                    Text(stringResource(R.string.studio_day_play))
                }
                Text(stringResource(R.string.studio_repeats), Modifier.padding(vertical = 6.dp), style = MaterialTheme.typography.bodySmall)
            } else Text(stringResource(R.string.studio_no_history_day), color = c.onSurfaceVariant)
        }
        itemsIndexed(selected) { i, item ->
            val song = songs[item.id]
            JournalRow(song, song?.title ?: stringResource(R.string.studio_unavailable), song?.displayArtist.orEmpty(),
                item.start.local().format(DateTimeFormatter.ofPattern("HH:mm"))) {
                play(date.label(), selected.drop(i))
            }
        }
    }
}

@Composable
internal fun JournalRow(song: Song?, title: String, note: String, badge: String, select: () -> Unit) {
    Surface(select, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.surfaceContainerHigh,
        shape = RoundedCornerShape(20.dp)) {
        Row(Modifier.padding(10.dp), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            if (song != null) OptimizedAlbumArt(song.albumArtUriString, song.title, Modifier.size(48.dp).clip(RoundedCornerShape(14.dp)), coil.size.Size(160, 160))
            else Icon(Icons.Rounded.MusicOff, null, Modifier.size(42.dp))
            Column(Modifier.weight(1f)) {
                Text(title, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
                if (note.isNotBlank()) Text(note, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
            }
            if (badge.isNotBlank()) Text(badge, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private data class Slide(
    val title: String, val value: String, val note: String,
    val entries: List<JournalPlay>, val icon: ImageVector
)

@Composable
private fun StorySlides(
    title: String, period: JournalPeriod, songs: Map<String, Song>, yearly: Boolean, hub: org.toneshelf.connect.LinkHub,
    play: (String, List<JournalPlay>) -> Unit
) {
    val slides = mutableListOf<Slide>()
    if (period.plays.isNotEmpty()) {
        val comparison = if (period.previous > 0) {
            (if (yearly) stringResource(R.string.studio_year_prev) else stringResource(R.string.studio_month_prev)) + " · " + durationText(period.previous)
        } else stringResource(R.string.studio_active_days, period.days.size)
        slides += Slide(stringResource(R.string.studio_story_time), durationText(period.duration), comparison, period.plays, Icons.Rounded.Schedule)
    }
    if (period.plays.any { it.source.isNotBlank() }) {
        val groups = period.plays.groupBy { it.source }.values.sortedByDescending { org.toneshelf.data.stats.listenedTime(it) }
        fun device(rows: List<JournalPlay>) = rows.last().device.ifBlank { hub.t("Этот телефон", "This phone") }
        val leaders = groups.take(4).map { device(it) + " · " + durationText(org.toneshelf.data.stats.listenedTime(it)) }
        slides += Slide(hub.t("Где чаще звучала музыка", "Where you listened most"), device(groups.first()),
            leaders.joinToString("\n"), groups.first(), Icons.Rounded.Headphones)
    }
    period.tracks.firstOrNull()?.let { track ->
        slides += Slide(stringResource(R.string.studio_story_song), track.label, stringResource(R.string.studio_listens, track.count),
            track.plays, Icons.Rounded.Repeat)
    }
    period.artists.firstOrNull()?.let { artist ->
        slides += Slide(stringResource(R.string.studio_story_artist), artist.label, durationText(artist.duration), artist.plays, Icons.Rounded.Mic)
    }
    period.albums.firstOrNull()?.let { album ->
        slides += Slide(stringResource(R.string.studio_story_album), album.label, durationText(album.duration), album.plays, Icons.Rounded.Album)
    }
    period.discovery?.let { first ->
        slides += Slide(stringResource(R.string.studio_story_first), first.label, first.plays.first().date.label(), first.plays, Icons.Rounded.AutoAwesome)
    }
    if (period.streak.size > 1) slides += Slide(stringResource(R.string.studio_story_streak), stringResource(R.string.studio_story_days, period.streak.size),
        period.streak.first().label() + " – " + period.streak.last().label(), period.plays.filter {
            it.date >= period.streak.first() && it.date <= period.streak.last()
        },
        Icons.Rounded.LocalFireDepartment)
    period.days.maxByOrNull { listenedTime(it.value) }?.let { (date, items) ->
        slides += Slide(stringResource(R.string.studio_story_peak), date.label(), durationText(listenedTime(items)), items, Icons.Rounded.CalendarMonth)
    }
    period.skips.firstOrNull()?.let { track ->
        slides += Slide(stringResource(R.string.studio_story_skips), track.label, stringResource(R.string.studio_skip_count, track.count),
            track.plays, Icons.Rounded.SkipNext)
    }
    if (slides.isEmpty()) { Text(stringResource(R.string.studio_story_none)); return }
    val pager = rememberPagerState(pageCount = { slides.size })
    val scope = rememberCoroutineScope()
    var poster by remember { mutableStateOf<Pair<Song, String>?>(null) }
    val c = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        HorizontalPager(pager, pageSpacing = 12.dp, verticalAlignment = Alignment.Top) { index ->
            val slide = slides[index]
            val artwork = remember(period, index) {
                val choices = slide.entries.mapNotNull { songs[it.id] }.distinctBy { it.id }
                choices.firstOrNull { it.albumArtUriString != null } ?: choices.firstOrNull()
            }
            val (surface, ink) = when (index % 3) {
                1 -> c.tertiaryContainer to c.onTertiaryContainer
                2 -> c.secondaryContainer to c.onSecondaryContainer
                else -> c.primaryContainer to c.onPrimaryContainer
            }
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(34.dp))
                .background(Brush.linearGradient(listOf(surface, androidx.compose.ui.graphics.lerp(surface, ink, .08f))))
                .padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(slide.icon, null, tint = ink)
                    Text("ToneShelf Wrapped", Modifier.weight(1f), color = ink, style = MaterialTheme.typography.labelLarge)
                    Text("${index + 1} / ${slides.size}", color = ink, style = MaterialTheme.typography.labelLarge)
                }
                Box(Modifier.fillMaxWidth().height(166.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(164.dp)) {
                        val radius = size.minDimension / 2f
                        for (petal in 0 until 10) {
                            val angle = (petal + index * .42) * kotlin.math.PI / 5
                            drawCircle(ink.copy(alpha = .14f), radius * .37f, center + androidx.compose.ui.geometry.Offset(
                                kotlin.math.cos(angle).toFloat() * radius * .62f, kotlin.math.sin(angle).toFloat() * radius * .62f))
                        }
                    }
                    if (artwork != null) OptimizedAlbumArt(artwork.albumArtUriString, artwork.title, Modifier.size(132.dp)
                        .clip(if (index % 2 == 0) RoundedCornerShape(44.dp) else CircleShape), coil.size.Size(448, 448))
                    else Icon(slide.icon, null, Modifier.size(72.dp), tint = ink)
                }
                Column {
                    Text(slide.title, color = ink.copy(.8f), style = MaterialTheme.typography.titleSmall)
                    Text(slide.value, color = ink, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.ExtraBold)
                    Text(slide.note, color = ink, style = MaterialTheme.typography.bodyMedium)
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ play(slide.title + " · " + title, slide.entries.distinctBy { it.id }) }, Modifier.weight(1f),
                        colors = ButtonDefaults.buttonColors(containerColor = ink, contentColor = surface)) {
                        Icon(Icons.Rounded.PlayArrow, null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.studio_play_all))
                    }
                    FilledTonalIconButton({
                        val song = artwork ?: Song.emptySong().copy(title = "ToneShelf Wrapped", artist = title)
                        poster = song to ("Wrapped · " + title + "\n" + slide.title + "\n" + slide.value + "\n" + slide.note)
                    }) { Icon(Icons.Rounded.Share, stringResource(R.string.studio_share_card)) }
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage - 1) } }, enabled = pager.currentPage > 0) {
                Icon(Icons.Rounded.ChevronLeft, stringResource(R.string.studio_previous))
            }
            slides.indices.forEach { index ->
                val selected = index == pager.currentPage
                Box(Modifier.padding(3.dp).size(if (selected) 24.dp else 8.dp, 8.dp)
                    .background(if (selected) c.primary else c.outlineVariant, CircleShape))
            }
            IconButton({ scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } }, enabled = pager.currentPage < slides.lastIndex) {
                Icon(Icons.Rounded.ChevronRight, stringResource(R.string.studio_next))
            }
        }
        Text(stringResource(R.string.studio_personal), color = c.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
    }
    poster?.let { (song, note) -> TrackPoster(song, null, { poster = null }, initial = note, wrapped = true) }
}

@Composable
private fun TasteMap(
    period: JournalPeriod, songs: Map<String, Song>, play: (String, List<JournalPlay>) -> Unit
) {
    var dimension by rememberSaveable { mutableIntStateOf(0) }
    val colors = MaterialTheme.colorScheme
    val groups = when(dimension) {
        0 -> period.artists
        1 -> period.genres
        2 -> period.albums
        3 -> period.tracks
        else -> period.skips
    }
    val maximum = groups.maxOfOrNull { if (dimension > 2) it.count.toFloat() else it.duration.toFloat() } ?: 1f
    LazyColumn(verticalArrangement = Arrangement.spacedBy(7.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
        item {
            StudioSegments(listOf(stringResource(R.string.studio_artists), stringResource(R.string.studio_genres), stringResource(R.string.studio_albums), stringResource(R.string.studio_song_pl), stringResource(R.string.studio_story_skips)), dimension) { dimension = it }
            Text(if (dimension == 4) stringResource(R.string.studio_skips_help) else stringResource(R.string.studio_taste_hint), Modifier.padding(vertical = 10.dp),
                color = colors.onSurfaceVariant, style = MaterialTheme.typography.bodySmall)
        }
        if (groups.isEmpty()) item { Text(stringResource(R.string.studio_story_none)) }
        if (groups.isNotEmpty()) item {
            Row(Modifier.fillMaxWidth().height(106.dp), horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                groups.take(7).forEachIndexed { index, group ->
                    val level = (if (dimension > 2) group.count.toFloat() else group.duration.toFloat()) / maximum.coerceAtLeast(1f)
                    val hue = when (index % 3) { 0 -> colors.primary; 1 -> colors.tertiary; else -> colors.secondary }
                    Box(Modifier.weight(.8f + level).fillMaxHeight(.46f + .54f * sqrt(level))
                        .clip(RoundedCornerShape(40.dp)).background(hue).clickable {
                            play(group.label, group.plays.distinctBy { it.id })
                        }.padding(3.dp), contentAlignment = Alignment.Center) {
                        val track = songs[group.plays.first().id]
                        if (track != null) OptimizedAlbumArt(track.albumArtUriString, group.label,
                            Modifier.fillMaxWidth().aspectRatio(1f).clip(CircleShape), coil.size.Size(224, 224))
                    }
                }
            }
        }
        itemsIndexed(groups) { _, group ->
            val song = songs[group.plays.first().id]
            val note = if (dimension == 4) stringResource(R.string.studio_skip_count, group.count)
                else if (dimension == 3) song?.displayArtist.orEmpty() else stringResource(R.string.studio_listens, group.count)
            JournalRow(song, group.label, note, if (dimension == 4) "" else durationText(group.duration)) {
                play(group.label, group.plays.distinctBy { it.id })
            }
        }
    }
}
