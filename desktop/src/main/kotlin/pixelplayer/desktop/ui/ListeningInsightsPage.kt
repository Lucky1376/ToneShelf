package pixelplayer.desktop.ui

import androidx.compose.animation.animateColorAsState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.i18n.currentLocale

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.library.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter

private val chartDate get() = DateTimeFormatter.ofPattern("d MMM", currentLocale)
private const val TRACKS_PER_PAGE = 10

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
    val groups = model.libraryGroups
    val times = remember(state.stats) { state.stats.associate { it.path to it.listenedMs } }
    val topArtists = remember(times, groups) {
        groups.artists.map { artist -> artist to artist.tracks.sumOf { times[it.path] ?: 0L } }
            .filter { it.second > 0L }.sortedByDescending { it.second }.take(10)
    }
    val topAlbums = remember(times, groups) {
        groups.albums.map { album -> album to album.tracks.sumOf { times[it.path] ?: 0L } }
            .filter { it.second > 0L }.sortedByDescending { it.second }.take(10)
    }
    var category by remember { mutableIntStateOf(0) }
    var visibleTracks by remember(period) { mutableIntStateOf(TRACKS_PER_PAGE) }
    LazyColumn(
        Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(14.dp),
        contentPadding = PaddingValues(bottom = 20.dp),
    ) {
        item("stats-title") {
            Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                ScreenTitle(tr("Статистика"), Glyph.Stats)
                Text(tr("Только локальная музыка и личные медиасерверы"), style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val periods = listOf(1 to tr("Сегодня"), 7 to tr("Неделя"), 30 to tr("Месяц"), 90 to tr("90 дней"), 0 to tr("Всё время"))
                ConnectedChoices(periods.map { Choice(it.second) }, periods.indexOfFirst { it.first == period }) {
                    model.reloadStats(periods[it].first)
                }
            }
        }
        item("journal") { JournalLinks(state, model) }
        item("stats-chart") { ListeningOverview(state, model, total) }

        val peak = listening.maxByOrNull(ListeningDay::listenedMs)
        if (peak != null) item("stats-insight") {
            Surface(shape = SoftCorner, color = colors.secondaryContainer, contentColor = colors.onSecondaryContainer) {
                Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(tr("За выбранный период"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        tr("Больше всего музыки было {0} — {1}.", peak.date.format(chartDate), listenedTime(peak.listenedMs)),
                        style = MaterialTheme.typography.bodyLarge,
                    )
                    topArtists.firstOrNull()?.let { (artist, time) ->
                        Text(tr("Больше всего времени — с {0} ({1}).", artist.name, listenedTime(time)),
                            style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
        if (state.stats.isNotEmpty()) {
            item("stats-top") {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(tr("Чаще всего"), style = MaterialTheme.typography.headlineSmall)
                    ConnectedChoices(listOf(Choice(tr("Треки"), Glyph.Music), Choice(tr("Исполнители"), Glyph.Headphones),
                        Choice(tr("Альбомы"), Glyph.Library)), category) { category = it }
                }
            }
            when (category) {
                0 -> {
                    itemsIndexed(state.stats.take(visibleTracks), key = { _, entry -> entry.path }) { index, entry ->
                        val track = entry.track
                        InsightRow(index, track.displayTitle(), track.displayArtist(), entry.listenedMs,
                            rememberArtwork(model, track), track, current = track.path == state.current?.path) {
                            model.replayHistory(state.stats.map(TrackStats::track), index)
                        }
                    }
                    if (visibleTracks < state.stats.size) item("stats-more-tracks") {
                        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                            TextButton(onClick = { visibleTracks += TRACKS_PER_PAGE }) {
                                Text(tr("Показать больше"))
                            }
                        }
                    }
                }
                1 -> itemsIndexed(topArtists, key = { _, entry -> "artist:${entry.first.key}" }) { index, (entry, time) ->
                    InsightRow(index, entry.name, "", time, rememberArtistPortrait(entry, state, model, ArtworkSize.THUMBNAIL),
                        entry.tracks.firstOrNull(), portrait = true) { openLibrary(LibraryDestination.Artist(entry.key)) }
                }
                else -> itemsIndexed(topAlbums, key = { _, entry -> "album:${entry.first.key}" }) { index, (entry, time) ->
                    val track = entry.tracks.firstOrNull()
                    InsightRow(index, entry.title, entry.artist, time, rememberArtwork(model, track), track) {
                        openLibrary(LibraryDestination.Album(entry.key))
                    }
                }
            }
        }
    }
}

@Composable
private fun ListeningOverview(state: PlayerState, model: PlayerModel, total: Long) {
    val colors = MaterialTheme.colorScheme
    val listening = state.listeningDays
    val favorite = state.stats.firstOrNull()?.track
    val artwork = rememberArtwork(model, favorite, size = ArtworkSize.CARD)
    Column(
        Modifier.fillMaxWidth().clip(LargeCorner).background(
            Brush.horizontalGradient(listOf(
                lerp(colors.surfaceContainerHigh, colors.primaryContainer, .76f),
                colors.surfaceContainer,
            ))
        ).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val wide = maxWidth >= 500.dp
            Row(
                Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(tr("Время с музыкой"), style = MaterialTheme.typography.titleMedium, color = colors.onSurfaceVariant)
                    Text(listenedTime(total),
                        style = if (wide) MaterialTheme.typography.displayLarge else MaterialTheme.typography.headlineLarge,
                        fontFamily = PixelMetricFont, fontWeight = PixelMetricWeight)
                    if (favorite != null) {
                        Text(favorite.displayTitle(), style = MaterialTheme.typography.titleMedium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(favorite.displayArtist(), style = MaterialTheme.typography.bodyMedium,
                            color = colors.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                if (favorite != null) Cover(artwork, Modifier.size(if (wide) 102.dp else 63.dp), track = favorite)
            }
        }
        if (listening.isEmpty()) {
            Text(tr("За этот период ещё нет прослушиваний."), style = MaterialTheme.typography.bodyLarge)
        } else {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                ListeningMetric(tr("Дней с музыкой"), listening.size.toString())
                ListeningMetric(tr("Прослушивания"), listening.sumOf(ListeningDay::plays).toString())
                ListeningMetric(tr("Разных треков"), state.stats.size.toString())
                ListeningMetric(tr("В среднем за активный день"), listenedTime(total / listening.size))
            }
            ListeningChart(state.statsPeriodDays, listening)
        }
    }
}

@Composable
internal fun ListeningMetric(label: String, value: String) {
    Surface(shape = SoftCorner, color = MaterialTheme.colorScheme.surfaceContainerHigh) {
        Column(Modifier.widthIn(min = 106.dp).padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(value, style = MaterialTheme.typography.titleLarge)
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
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
    if (units.isEmpty()) return
    val motion = LocalPixelMotion.current
    var selected by remember(period) { mutableIntStateOf(-1) }
    val effective = selected.takeIf { it in units.indices } ?: (units.indices.maxByOrNull { units[it].second } ?: 0)
    val maximum = units.maxOf { it.second }.coerceAtLeast(1)
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(124.dp), verticalAlignment = Alignment.Bottom,
        horizontalArrangement = Arrangement.spacedBy(if (period > 12) 3.dp else 8.dp)) {
        units.forEachIndexed { index, (span, time) ->
            val label = span.first().format(chartDate) + if (span.size > 1) " – " + span.last().format(chartDate) else ""
            val fraction by animateFloatAsState((time.toFloat() / maximum).coerceIn(0f, 1f), spatialMotion(motion), label = "Listening bar")
            val fill by animateColorAsState(if (index == effective) colors.primary else colors.primary.copy(alpha = .61f),
                spatialMotion(motion), label = "Selected period")
            Box(
                Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                    .clickable(role = Role.Button, onClickLabel = label) { selected = index },
                contentAlignment = Alignment.BottomCenter,
            ) {
                Box(Modifier.fillMaxWidth().fillMaxHeight(fraction.coerceIn(0f, 1f)).clip(CircleShape).background(fill))
            }
        }
    }
    Spacer(Modifier.height(9.dp))
    val (span, time) = units[effective]
    val label = span.first().format(chartDate) + if (span.size > 1) " – " + span.last().format(chartDate) else ""
    Text("$label  ·  ${listenedTime(time)}", style = MaterialTheme.typography.labelLarge)
}

@Composable
internal fun InsightRow(
    index: Int, title: String, subtitle: String, time: Long, artwork: CoverData?, track: Track?,
    portrait: Boolean = false, current: Boolean? = null, suffix: String = listenedTime(time), onClick: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth().trackSurface(current, if (index == 0) colors.primaryContainer else colors.surfaceContainerLow)
            .interactiveCard(SoftCorner, title, onClick), shape = SoftCorner,
        color = androidx.compose.ui.graphics.Color.Transparent,
        contentColor = if (index == 0) colors.onPrimaryContainer else colors.onSurface,
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Text((index + 1).toString(), Modifier.width(25.dp), style = MaterialTheme.typography.labelLarge)
            Cover(artwork, Modifier.size(49.dp), shape = if (portrait) CircleShape else SoftCorner, track = track)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (subtitle.isNotBlank()) {
                    Text(subtitle, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Text(suffix, style = MaterialTheme.typography.labelLarge)
        }
    }
}

internal fun listenedTime(milliseconds: Long): String {
    val minutes = milliseconds / 60_000
    return when {
        milliseconds == 0L -> tr("0 мин")
        minutes == 0L -> tr("{0} сек", milliseconds / 1000)
        minutes < 60 -> tr("{0} мин", minutes)
        else -> tr("{0} ч {1} мин", minutes / 60, minutes % 60)
    }
}
