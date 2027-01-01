package pixelplayer.desktop.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.currentLocale
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.*
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter

internal sealed interface JournalRoute {
    data object Calendar : JournalRoute
    data class Day(val date: LocalDate) : JournalRoute
    data object Records : JournalRoute
    data class Details(val key: String, val album: AlbumKey? = null) : JournalRoute
    data object Memories : JournalRoute
    data object Eras : JournalRoute
    data object Map : JournalRoute
    data object Wrapped : JournalRoute
}

internal val LocalOpenJournal = compositionLocalOf<(JournalRoute) -> Unit> { {} }
internal fun LocalDate.journalDate() = format(DateTimeFormatter.ofPattern("d MMM yyyy", currentLocale))
internal fun YearMonth.journalMonth() = format(DateTimeFormatter.ofPattern("LLLL yyyy", currentLocale))
    .replaceFirstChar { it.titlecase(currentLocale) }

@Composable
internal fun JournalLinks(state: PlayerState, model: PlayerModel) {
    val open = LocalOpenJournal.current
    val c = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(c.tertiaryContainer, c.secondaryContainer)), LargeCorner)
            .interactiveCard(LargeCorner, "ToneShelf Wrapped") { open(JournalRoute.Wrapped) }
            .padding(start = 22.dp, end = 16.dp, top = 14.dp, bottom = 14.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f)) {
                Text("ToneShelf Wrapped", style = MaterialTheme.typography.headlineSmall, color = c.onTertiaryContainer)
                Text(tr("Итоги месяца и года"), style = MaterialTheme.typography.bodyMedium, color = c.onTertiaryContainer)
            }
            val covers = state.stats.take(3).map { it.track }.ifEmpty { state.recentTracks.take(3) }
            if (covers.isNotEmpty()) CoverFan(model, covers, Modifier.size(110.dp, 72.dp))
            else PixelIcon(Glyph.SmartMix, null, Modifier.size(38.dp), c.onSecondaryContainer)
            PixelIcon(Glyph.Forward, null, Modifier.size(24.dp), c.onSecondaryContainer)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Pill(tr("Календарь"), false, Glyph.Calendar) { open(JournalRoute.Calendar) }
            Pill(tr("Машина времени"), false, Glyph.History) { open(JournalRoute.Memories) }
            Pill(tr("Музыкальные эпохи"), false, Glyph.Spectrum) { open(JournalRoute.Eras) }
            Pill(tr("Карта вкуса"), false, Glyph.Orbits) { open(JournalRoute.Map) }
            Pill(tr("Рекорды и рейтинги"), false, Glyph.Stats) { open(JournalRoute.Records) }
        }
    }
}

@Composable
internal fun CoverFan(model: PlayerModel, tracks: List<Track>, modifier: Modifier) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val edge = minOf(maxHeight, maxWidth * .66f) * .92f
        val count = minOf(3, tracks.size)
        for (i in count - 1 downTo 0) {
            val shift = i - (count - 1) / 2f
            Cover(rememberArtwork(model, tracks[i], size = ArtworkSize.CARD),
                Modifier.offset(x = edge * .33f * shift).rotate(shift * 14).size(edge)
                    .border(2.dp, MaterialTheme.colorScheme.surfaceContainer, RoundedCornerShape(25)),
                RoundedCornerShape(25), tracks[i])
        }
    }
}

@Composable
internal fun JournalPage(route: JournalRoute, state: PlayerState, model: PlayerModel, back: () -> Unit,
                         source: String?, selectSource: (String?) -> Unit) {
    val open = LocalOpenJournal.current
    var retry by remember { mutableIntStateOf(0) }
    val result by produceState<Result<ListeningJournal>?>(null, state.listeningDays, retry) {
        value = try { Result.success(model.listeningJournal()) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { Result.failure(e) }
    }
    val full = result?.getOrNull()
    val filtered by produceState(full, full, source) {
        val id = source
        value = if (full == null || id == null) full
            else withContext(Dispatchers.Default) { full.fromDevice(id) }
    }
    val journal = filtered
    val current = state.current?.path?.let(model::playlistEntry)
    val title = when (route) {
        JournalRoute.Calendar -> tr("Календарь")
        is JournalRoute.Day -> route.date.journalDate()
        is JournalRoute.Details -> if (route.album == null) tr("Исполнитель") else tr("Альбом")
        JournalRoute.Records -> tr("Рекорды и рейтинги")
        JournalRoute.Map -> tr("Карта вкуса")
        JournalRoute.Memories -> tr("Машина времени")
        JournalRoute.Eras -> tr("Музыкальные эпохи")
        JournalRoute.Wrapped -> "ToneShelf Wrapped"
    }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            FilledTonalIconButton(onClick = back) { PixelIcon(Glyph.Back, tr("Назад")) }
            Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            if (route != JournalRoute.Calendar) ToolIcon(Glyph.Calendar, tr("Календарь")) { open(JournalRoute.Calendar) }
        }
        if (full != null) org.toneshelf.connect.DeviceFilter(model.links, full.devices, source, selectSource)
        when {
            result == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            journal == null -> Hint(tr("Не удалось загрузить историю"), "", Glyph.History) {
                TextButton(onClick = { retry++ }) { Text(tr("Повторить")) }
            }
            journal.all.events.isEmpty() -> Hint(tr("Здесь будет твоя история"), tr("Послушай музыку из файлов или с личного медиасервера."), Glyph.History)
            else -> when (route) {
                JournalRoute.Calendar -> ListeningCalendar(journal, model)
                is JournalRoute.Day -> DayHistory(journal.all.days[route.date].orEmpty(), model, current)
                JournalRoute.Records -> PersonalRecords(journal, model, current)
                is JournalRoute.Details -> {
                    val group = if (route.album != null) journal.all.albums.find { it.album == route.album }
                        else journal.all.artists.find { it.key == route.key }
                    if (group == null) Hint(tr("Здесь будет твоя история"), tr("Пока нет прослушиваний."), Glyph.History)
                    else ListeningDetails(group, model, current)
                }
                JournalRoute.Memories -> TimeMachine(journal, model)
                JournalRoute.Eras -> MusicEras(journal, model, current)
                JournalRoute.Map -> TasteMap(journal, model)
                JournalRoute.Wrapped -> WrappedPage(journal, model)
            }
        }
    }
}

@Composable
private fun ListeningCalendar(journal: ListeningJournal, model: PlayerModel) {
    val open = LocalOpenJournal.current
    val today = journal.today
    val first = journal.months.last()
    val last = maxOf(YearMonth.from(today), journal.months.first())
    var selected by rememberSaveable { mutableStateOf(journal.months.first().toString()) }
    val month = YearMonth.parse(selected).coerceIn(first, last)
    val days = journal.all.days
    val totals = journal.all.totals
    val peak = remember(totals) { totals.values.maxOrNull() ?: 1L }
    val c = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.fillMaxWidth().background(c.surfaceContainer, LargeCorner).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToolIcon(Glyph.Back, tr("Предыдущий месяц"), enabled = month > first) { selected = month.minusMonths(1).toString() }
                Text(month.journalMonth(), Modifier.weight(1f), style = MaterialTheme.typography.titleLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                ToolIcon(Glyph.Forward, tr("Следующий месяц"), enabled = month < last) { selected = month.plusMonths(1).toString() }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                for (year in journal.years) {
                    Pill(year.toString(), month.year == year, compact = true) {
                        selected = journal.months.filter { it.year == year }.minBy { kotlin.math.abs(it.monthValue - month.monthValue) }.toString()
                    }
                }
            }
            AnimatedContent(month, transitionSpec = { routeEnter(motion) togetherWith routeExit(motion) },
                label = "Journal month") { current ->
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row {
                        java.time.DayOfWeek.entries.forEach {
                            Text(it.getDisplayName(java.time.format.TextStyle.SHORT, currentLocale), Modifier.weight(1f),
                                style = MaterialTheme.typography.labelLarge, color = c.onSurfaceVariant,
                                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                    val start = current.atDay(1).dayOfWeek.value - 1
                    for (week in 0 until (start + current.lengthOfMonth() + 6) / 7) {
                        Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                            repeat(7) { i ->
                                val day = week * 7 + i - start + 1
                                if (day !in 1..current.lengthOfMonth()) Spacer(Modifier.weight(1f))
                                else {
                                    val date = current.atDay(day)
                                    val ms = totals[date] ?: 0L
                                    val strength = kotlin.math.sqrt(ms.toFloat() / peak)
                                    val shape = RoundedCornerShape(if (ms > 0) 20.dp else 12.dp)
                                    val label = date.journalDate() + " · " + listenedTime(ms)
                                    val fill = when {
                                        ms == 0L -> c.surfaceContainerHigh
                                        ms == peak -> c.tertiary
                                        strength < .6f -> lerp(c.surfaceContainerHighest, c.primaryContainer, strength * 1.65f)
                                        else -> lerp(c.primaryContainer, c.primary, .68f + (strength - .6f) * .8f)
                                    }
                                    val ink = when {
                                        ms == 0L -> c.onSurfaceVariant
                                        ms == peak -> c.onTertiary
                                        strength >= .6f -> c.onPrimary
                                        else -> c.onPrimaryContainer
                                    }
                                    BoxWithConstraints(Modifier.weight(1f).height(55.dp).background(fill, shape)
                                        .then(if (date == today) Modifier.border(2.dp, c.tertiary, shape) else Modifier)
                                        .then(if (ms > 0L) Modifier.interactiveCard(shape, label) { open(JournalRoute.Day(date)) } else Modifier)
                                        .semantics { contentDescription = label }, contentAlignment = Alignment.Center) {
                                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                            Text(day.toString(), style = MaterialTheme.typography.titleMedium, color = ink)
                                            if (ms > 0L && this@BoxWithConstraints.maxWidth >= 82.dp) Text(listenedTime(ms), style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1, color = ink)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            val total = (1..month.lengthOfMonth()).sumOf { totals[month.atDay(it)] ?: 0L }
            Text(if (total == 0L) tr("За этот период ещё нет прослушиваний.") else tr("За месяц · {0}", listenedTime(total)),
                style = MaterialTheme.typography.titleMedium)
        }
        val busiest = (1..month.lengthOfMonth()).map { month.atDay(it) }.filter { it in days }.maxByOrNull { totals.getValue(it) }
        if (busiest != null) {
            val tracks = days.getValue(busiest).map { it.track }
            JournalMixCard(tr("Самый музыкальный день"), busiest.journalDate(), tracks, model, 1) {
                open(JournalRoute.Day(busiest))
            }
        }
    }
}

@Composable
private fun DayHistory(rows: List<Listen>, model: PlayerModel, current: String?) {
    if (rows.isEmpty()) return Hint(tr("За этот период ещё нет прослушиваний."), "")
    val tracks = remember(rows) { rows.map { it.track } }
    val format = DateTimeFormatter.ofPattern("HH:mm", currentLocale)
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            JournalMixCard(tr("Весь день по порядку"), listenedTime(rows.sumOf { it.listenedMs }), tracks, model, 0)
        }
        itemsIndexed(rows) { i, play ->
            val t = play.track
            val note = if (play.skipped) tr("Пропуск") else listenedTime(play.listenedMs)
            InsightRow(i, t.displayTitle(), t.displayArtist() + " · " + note, play.listenedMs, rememberArtwork(model, t),
                t, current = current == t.path, suffix = format.format(play.local)) {
                model.replayHistory(tracks, i)
            }
        }
    }
}

@Composable
private fun PersonalRecords(journal: ListeningJournal, model: PlayerModel, current: String?) {
    val all = journal.all
    val open = LocalOpenJournal.current
    var section by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    val groups = remember(section, query, all) {
        (if (section == 0) all.artists else all.albums).filter {
            it.name.contains(query.trim(), true) || it.album != null && it.cover.artist.contains(query.trim(), true)
        }
    }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        item {
            FlowRow(Modifier.padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ListeningMetric(tr("Серия сейчас"), tr("Дней · {0}", all.currentRun(journal.today)))
                ListeningMetric(tr("Лучшая серия"), tr("Дней · {0}", all.longestRun))
                all.peak?.let { day ->
                    Box(Modifier.interactiveCard(SoftCorner, day.journalDate()) { open(JournalRoute.Day(day)) }) {
                        ListeningMetric(tr("Рекорд за день"), listenedTime(all.totals.getValue(day)))
                    }
                }
                ListeningMetric(tr("Первый день"), all.events.first().date.journalDate())
            }
            ConnectedChoices(listOf(Choice(tr("Исполнители")), Choice(tr("Альбомы")), Choice(tr("Пропуски"))), section) {
                section = it
                query = ""
            }
        }
        if (section == 2) {
            item {
                Text(tr("Учитываются ручные переключения до половины песни или первых 30 секунд, что наступит раньше."),
                    Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (all.mostSkipped.isEmpty()) Text(tr("Пока нет пропусков."), Modifier.padding(12.dp))
            }
            itemsIndexed(all.mostSkipped) { i, song ->
                InsightRow(i, song.track.displayTitle(), song.track.displayArtist(), song.time, rememberArtwork(model, song.track),
                    song.track, current = song.track.path == current, suffix = "×" + song.skips) { model.replayHistory(listOf(song.track)) }
            }
        } else {
            item {
                OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth().padding(vertical = 5.dp), singleLine = true,
                    shape = CircleShape, placeholder = { Text(tr("Поиск")) }, leadingIcon = { PixelIcon(Glyph.Search, null) })
                if (groups.isEmpty()) Text(tr("Совпадений нет"), Modifier.padding(12.dp))
            }
            itemsIndexed(groups) { i, group ->
                val art = if (group.album == null) rememberArtistArtwork(model, group.key, group.name, group.cover)
                    else rememberArtwork(model, group.cover)
                val label = if (group.album != null) group.cover.displayArtist() else tr("С {0}", group.first.journalDate())
                InsightRow(i, group.name, label, group.time, art, group.cover, portrait = group.album == null) {
                    open(JournalRoute.Details(group.key, group.album))
                }
            }
        }
    }
}

@Composable
private fun ListeningDetails(group: ListeningGroup, model: PlayerModel, current: String?) {
    val open = LocalOpenJournal.current
    val tracks = remember(group) { group.songs.map { it.track } }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        item {
            JournalMixCard(group.name, if (group.album == null) tr("Первое знакомство · {0}",
                group.first.journalDate() + " · " + group.firstAt.format(DateTimeFormatter.ofPattern("HH:mm", currentLocale)))
                else group.cover.displayArtist(), tracks, model, 0)
        }
        item {
            FlowRow(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ListeningMetric(tr("Время с музыкой"), listenedTime(group.time))
                ListeningMetric(tr("Прослушивания"), group.plays.toString())
                ListeningMetric(tr("Пропуски"), group.skips.toString())
                for ((date, label) in listOf(group.first to tr("Первый день"), group.last to tr("Последний раз"))) {
                    Box(Modifier.interactiveCard(SoftCorner, label) { open(JournalRoute.Day(date)) }) {
                        ListeningMetric(label, date.journalDate())
                    }
                }
            }
        }
        itemsIndexed(group.songs) { i, song ->
            InsightRow(i, song.track.displayTitle(), tr("Прослушиваний · {0}", song.plays) + " · " + song.last.journalDate(),
                song.time, rememberArtwork(model, song.track), song.track, current = song.track.path == current) { model.replayHistory(tracks, i) }
        }
    }
}

private fun MusicMemory.label() = when (kind) {
    MemoryKind.ANNIVERSARY -> tr("Ровно год назад")
    MemoryKind.YEAR_AGO -> tr("Этот месяц год назад")
    MemoryKind.FORGOTTEN -> tr("Не слышались 100 дней")
    MemoryKind.SUMMER -> tr("Саундтрек лета {0}", date?.year)
    MemoryKind.NIGHT -> tr("После полуночи")
    MemoryKind.RETURN -> tr("Знакомые голоса")
    MemoryKind.FIRST -> tr("С чего всё началось")
    MemoryKind.PEAK -> tr("Самый музыкальный день")
}

@Composable
internal fun HomeMemory(model: PlayerModel) {
    val open = LocalOpenJournal.current
    val memory by produceState<MusicMemory?>(null, model, LocalDate.now()) {
        try {
            val journal = model.listeningJournal()
            if (journal.all.days.size > 1) value = journal.memories.firstOrNull {
                it.kind != MemoryKind.PEAK && it.kind != MemoryKind.FIRST
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // The journal page has the full retry UI.
            value = null
        }
    }
    memory?.let {
        JournalMixCard(it.label(), tr("Машина времени") + " · " + playlistArtists(it.tracks), it.tracks, model, 1) {
            open(JournalRoute.Memories)
        }
    }
}

@Composable
private fun MusicEras(journal: ListeningJournal, model: PlayerModel, current: String?) {
    val eras by produceState<List<MusicEra>?>(null, journal) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { journal.eras() }
    }
    val list = eras ?: return Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
    var expanded by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        list.forEachIndexed { index, era ->
            val id = era.start.toString()
            val title = if (era.start == era.end) era.start.journalMonth() else
                era.start.journalMonth() + " – " + era.end.journalMonth()
            item(id) {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    JournalMixCard(title, listOf(listenedTime(era.time), era.artists.joinToString(", "))
                        .filter { it.isNotBlank() }.joinToString(" · "), era.tracks, model, index) {
                        expanded = if (expanded == id) null else id
                    }
                    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (era.discoveries.isEmpty()) tr("Знакомые исполнители")
                            else tr("Открытия · {0}", era.discoveries.take(3).joinToString(", ")), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        TextButton({ expanded = if (expanded == id) null else id }) {
                            Text(if (expanded == id) tr("Свернуть") else tr("Все треки"))
                        }
                    }
                }
            }
            if (expanded == id) itemsIndexed(era.tracks) { i, t ->
                InsightRow(i, t.displayTitle(), t.displayArtist(), 0, rememberArtwork(model, t),
                    t, current = current == t.path, suffix = formatClock(t.durationMs)) { model.replayHistory(era.tracks, i) }
            }
        }
    }
}

@Composable
private fun TimeMachine(journal: ListeningJournal, model: PlayerModel) {
    val open = LocalOpenJournal.current
    LazyColumn(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        itemsIndexed(journal.memories) { i, memory ->
            val name = memory.label()
            val date = memory.date
            val day = date?.takeIf { memory.kind == MemoryKind.PEAK || memory.kind == MemoryKind.ANNIVERSARY }
            val subtitle = when {
                day != null -> day.journalDate()
                memory.kind == MemoryKind.YEAR_AGO -> YearMonth.from(date).journalMonth()
                else -> playlistArtists(memory.tracks)
            }
            JournalMixCard(name, subtitle, memory.tracks, model, i,
                if (day != null) ({ open(JournalRoute.Day(day)) }) else null)
        }
    }
}

@Composable
private fun JournalMixCard(title: String, subtitle: String, tracks: List<Track>, model: PlayerModel, index: Int, detail: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    val (fill, ink) = when (index % 3) {
        1 -> c.tertiaryContainer to c.onTertiaryContainer
        2 -> c.secondaryContainer to c.onSecondaryContainer
        else -> c.primaryContainer to c.onPrimaryContainer
    }
    BoxWithConstraints(Modifier.fillMaxWidth().background(fill, LargeCorner)
        .interactiveCard(LargeCorner, title) { detail?.invoke() ?: model.replayHistory(tracks) }.padding(18.dp)) {
        val wide = maxWidth > 465.dp
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(title, style = if (wide) MaterialTheme.typography.headlineMedium else MaterialTheme.typography.titleLarge,
                    color = ink, maxLines = 3, overflow = TextOverflow.Ellipsis)
                Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = ink, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Button({ model.replayHistory(tracks) }, elevation = null, contentPadding = PaddingValues(horizontal = 16.dp)) {
                    PixelIcon(Glyph.Play, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr("Играть") + " · " + tracks.size)
                }
            }
            CoverFan(model, tracks, if (wide) Modifier.size(198.dp, 136.dp) else Modifier.size(98.dp, 85.dp))
        }
    }
}
