package pixelplayer.desktop.ui

import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.i18n.currentLocale

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val chartDate get() = DateTimeFormatter.ofPattern("d MMM", currentLocale)

@Composable
internal fun ListeningInsightsPage(
    state: PlayerState,
    model: PlayerModel,
    openLibrary: (LibraryDestination) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val period = state.statsPeriodDays
    val listening = state.listeningDays
    val total = listening.sumOf(ListeningDay::listenedMs)
    val groups = remember(state.tracks) { groupLibrary(state.tracks) }
    val topArtists = remember(state.stats, groups) {
        val times = state.stats.associate { it.track.path to it.listenedMs }
        groups.artists.map { artist -> artist to artist.tracks.sumOf { times[it.path] ?: 0L } }
            .filter { it.second > 0L }.sortedByDescending { it.second }.take(5)
    }
    val topAlbums = remember(state.stats, groups) {
        val times = state.stats.associate { it.track.path to it.listenedMs }
        groups.albums.map { album -> album to album.tracks.sumOf { times[it.path] ?: 0L } }
            .filter { it.second > 0L }.sortedByDescending { it.second }.take(5)
    }
    LazyColumn(
        Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item("stats-title") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                Text(tr("Статистика"), style = MaterialTheme.typography.displaySmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    for ((days, label) in listOf(1 to tr("Сегодня"), 7 to tr("Неделя"), 30 to tr("Месяц"), 90 to tr("90 дней"), 0 to tr("Всё время"))) {
                        Pill(label, period == days, compact = true) { model.reloadStats(days) }
                    }
                }
            }
        }
        item("stats-chart") {
            Column(Modifier.fillMaxWidth().clip(LargeCorner).background(
                Brush.verticalGradient(listOf(colors.primaryContainer, colors.surfaceContainerLow))
            ).padding(20.dp)) {
                Text(tr("Время с музыкой"), style = MaterialTheme.typography.labelLarge)
                Text(listenedTime(total), style = MaterialTheme.typography.displayMedium,
                    fontFamily = PixelMetricFont, fontWeight = PixelMetricWeight)
                Spacer(Modifier.height(6.dp))
                Text(tr("Дней с музыкой: {0}   ·   Прослушиваний: {1}", listening.size, listening.sumOf(ListeningDay::plays)),
                    style = MaterialTheme.typography.bodyMedium, color = colors.onSurfaceVariant)
                Spacer(Modifier.height(16.dp))
                if (listening.isEmpty()) {
                    Text(tr("За этот период ещё нет прослушиваний."), style = MaterialTheme.typography.bodyMedium)
                } else {
                    ListeningChart(period, listening)
                }
            }
        }
        if (state.stats.isNotEmpty()) item("stats-top") {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(tr("Чаще всего"), style = MaterialTheme.typography.headlineSmall)
                var category by remember { mutableIntStateOf(0) }
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    listOf(tr("Треки"), tr("Исполнители"), tr("Альбомы")).forEachIndexed { index, title ->
                        Pill(title, category == index, compact = true) { category = index }
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    when (category) {
                        0 -> state.stats.take(5).forEach { entry ->
                            InsightRow(entry.track.displayTitle(), entry.track.displayArtist(), entry.listenedMs) {
                                model.play(entry.track, state.stats.map(TrackStats::track))
                            }
                        }
                        1 -> topArtists.forEach { (entry, time) ->
                            InsightRow(entry.name, tr("Треков: {0}", entry.tracks.size), time) {
                                openLibrary(LibraryDestination.Artist(entry.key))
                            }
                        }
                        else -> topAlbums.forEach { (entry, time) ->
                            InsightRow(entry.title, entry.artist, time) {
                                openLibrary(LibraryDestination.Album(entry.key))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ListeningChart(period: Int, entries: List<ListeningDay>) {
    val today = LocalDate.now()
    val units = remember(period, entries, today) {
        val byDate = entries.associateBy(ListeningDay::date)
        if (period == 0) {
            entries.groupBy { java.time.YearMonth.from(it.date) }.entries.sortedBy { it.key }.map { (month, days) ->
                listOf(month.atDay(1), month.atEndOfMonth()) to days.sumOf(ListeningDay::listenedMs)
            }.let { months ->
                if (months.size <= 16) months else {
                    val older = months.dropLast(15)
                    listOf(listOf(older.first().first.first(), older.last().first.last()) to older.sumOf { it.second }) +
                        months.takeLast(15)
                }
            }
        } else {
            val step = if (period > 31) 7 else 1
            List(period) { today.minusDays((period - 1 - it).toLong()) }.chunked(step).map { dates ->
                dates to dates.sumOf { byDate[it]?.listenedMs ?: 0L }
            }
        }
    }
    var selected by remember(period) { mutableIntStateOf(-1) }
    val effective = selected.takeIf { it in units.indices } ?: units.indexOfLast { it.second > 0 }.coerceAtLeast(0)
    val maximum = units.maxOf { it.second }.coerceAtLeast(1)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(104.dp), verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(if (period > 12) 3.dp else 8.dp)) {
        units.forEachIndexed { index, (span, time) ->
            val label = span.first().format(chartDate) + if (span.size > 1) " – " + span.last().format(chartDate) else ""
            val fraction by animateFloatAsState((time.toFloat() / maximum).coerceIn(.025f, 1f), label = "Listening bar")
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = label) { selected = index },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(fraction).clip(CircleShape)
                    .background(if (index == effective) colors.primary else colors.primary.copy(alpha = .37f)))
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    val (span, time) = units[effective]
    val label = span.first().format(chartDate) + if (span.size > 1) " – " + span.last().format(chartDate) else ""
    Text("$label  ·  ${listenedTime(time)}", style = MaterialTheme.typography.labelLarge)
}

@Composable
private fun InsightRow(title: String, subtitle: String, time: Long, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = SoftCorner,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(Modifier.padding(horizontal = 17.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(8.dp))
            Text(listenedTime(time), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

private fun listenedTime(milliseconds: Long): String {
    val minutes = milliseconds / 60_000
    return when {
        milliseconds == 0L -> tr("0 мин")
        minutes == 0L -> tr("{0} сек", milliseconds / 1000)
        minutes < 60 -> tr("{0} мин", minutes)
        else -> tr("{0} ч {1} мин", minutes / 60, minutes % 60)
    }
}
