package pixelplayer.desktop.ui

import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.*
import java.time.YearMonth

private data class Recap(
    val title: String, val value: String, val caption: String, val tracks: List<Track>,
    val artist: ListeningGroup? = null,
    val detail: JournalRoute? = null,
    val hours: List<Float> = emptyList(),
    val discoveries: List<ListeningGroup> = emptyList(),
)

private fun highlights(journal: ListeningJournal, report: ListeningReport) = buildList {
    val songs = report.songs
    val sequence = songs.map { it.track }
    val most = songs.maxBy { it.plays }.takeIf { it.plays > 1 } ?: songs.first()
    val hours = LongArray(24)
    for (event in report.events) hours[event.local.hour] += event.listenedMs
    val hour = hours.indices.maxBy { hours[it] }
    add(Recap(tr("Время с музыкой"), listenedTime(report.time),
        tr("Дней с музыкой: {0}   ·   Прослушиваний: {1}", report.days.size, report.plays) +
            "\n" + tr("Пик прослушиваний в {0}", hour.toString().padStart(2, '0') + ":00"),
        sequence, hours = hours.map { it.toFloat() / hours[hour].coerceAtLeast(1L) }))
    if (journal.devices.keys.any { it.isNotEmpty() }) {
        val ru = pixelplayer.desktop.i18n.currentLocale.language == "ru"
        val devices = report.events.groupBy { it.source }.values.sortedByDescending { rows -> rows.sumOf { it.listenedMs } }
        fun device(rows: List<Listen>) = rows.last().device.ifBlank { if (ru) "Этот компьютер" else "This computer" }
        add(Recap(if (ru) "Где чаще звучала музыка" else "Where you listened most", device(devices.first()),
            devices.take(5).joinToString("\n") { device(it) + "  ·  " + listenedTime(it.sumOf { row -> row.listenedMs }) },
            devices.first().map { it.track }.distinctBy { it.path }))
    }
    add(Recap(if (most.plays > 1) tr("Трек на повторе") else tr("Больше всего времени"), most.track.displayTitle(),
        most.track.displayArtist() + "  ·  " + listenedTime(most.time) +
            if (most.plays > 1) "  ·  " + tr("Прослушиваний · {0}", most.plays) else "", listOf(most.track)))
    report.artists.firstOrNull()?.let { artist ->
        add(Recap(tr("Главный исполнитель"), artist.name, listenedTime(artist.time) + "  ·  " +
            tr("С {0}", journal.debuts.getValue(artist.key).journalDate()), artist.songs.map { it.track }, artist,
            JournalRoute.Details(artist.key)))
    }
    report.albums.firstOrNull()?.let { album ->
        add(Recap(tr("Любимый альбом"), album.name, album.cover.displayArtist() + "  ·  " + listenedTime(album.time),
            album.songs.map { it.track }, detail = JournalRoute.Details(album.key, album.album)))
    }
    val discoveries = report.artists.filter { it.first == journal.debuts[it.key] }
    if (discoveries.isNotEmpty()) add(Recap(tr("Открытия"), discoveries.size.toString(),
        discoveries.take(3).joinToString("  •  ") { it.name }, discoveries.map { it.cover }.distinctBy { it.path },
        discoveries = discoveries.take(4)))
    report.peak?.let {
        add(Recap(tr("Самый музыкальный день"), it.journalDate(), listenedTime(report.totals.getValue(it)) +
            "  ·  " + tr("Лучшая серия") + " " + report.longestRun, report.days.getValue(it).map { play -> play.track },
            detail = JournalRoute.Day(it)))
    }
    add(Recap(tr("Твой саундтрек"), tr("Треков · {0}", sequence.size.coerceAtMost(30)),
        sequence.take(3).joinToString("  •  ") { it.displayTitle() }, sequence.take(30)))
}

@Composable
internal fun WrappedPage(journal: ListeningJournal, model: PlayerModel) {
    var annual by rememberSaveable { mutableStateOf(false) }
    var selected by rememberSaveable { mutableStateOf(journal.months.first().toString()) }
    var page by rememberSaveable { mutableIntStateOf(0) }
    val month = YearMonth.parse(selected).takeIf { it in journal.months } ?: journal.months.first()
    val dates = if (annual) journal.months.distinctBy { it.year } else journal.months
    val index = dates.indexOfFirst { it.year == month.year && (annual || it == month) }
    val title = if (annual) month.year.toString() else month.journalMonth()
    val focus = remember { FocusRequester() }
    val motion = LocalPixelMotion.current
    val slides by key(journal, annual, month) {
        produceState<List<Recap>>(emptyList()) {
            value = withContext(Dispatchers.Default) { highlights(journal, journal.report(month.year, month.monthValue.takeUnless { annual })) }
        }
    }
    val current = page.coerceIn(0, slides.lastIndex.coerceAtLeast(0))
    fun move(delta: Int) { if (current + delta in slides.indices) page = current + delta }
    LaunchedEffect(Unit) { focus.requestFocus() }
    Column(Modifier.fillMaxSize().focusRequester(focus).onPreviewKeyEvent {
        if (it.type != KeyEventType.KeyDown) false
        else when (it.key) {
            Key.DirectionLeft -> { move(-1); true }
            Key.DirectionRight -> { move(1); true }
            else -> false
        }
    }.focusable(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        FlowRow(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)) {
            Row(Modifier.width(202.dp)) {
                ConnectedChoices(listOf(Choice(tr("Месяц")), Choice(tr("Год"))), if (annual) 1 else 0) {
                    annual = it == 1
                    page = 0
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                ToolIcon(Glyph.Back, tr("Раньше"), enabled = index < dates.lastIndex) { selected = dates[index + 1].toString(); page = 0 }
                Text(title, style = MaterialTheme.typography.titleMedium)
                ToolIcon(Glyph.Forward, tr("Позже"), enabled = index > 0) { selected = dates[index - 1].toString(); page = 0 }
            }
        }
        if (slides.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            return@Column
        }
        AnimatedContent(current, Modifier.fillMaxWidth().weight(1f).clip(LargeCorner), transitionSpec = {
            if (motion) {
                val direction = if (targetState > initialState) 1 else -1
                (fadeIn(tween(260)) + slideInHorizontally(tween(380)) { direction * it / 6 }) togetherWith
                    (fadeOut(tween(160)) + slideOutHorizontally(tween(260)) { -direction * it / 6 })
            } else EnterTransition.None togetherWith ExitTransition.None
        }, label = "Wrapped story") { number ->
            val story = slides.getOrNull(number) ?: return@AnimatedContent
            WrappedScene(story, number, model)
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            FilledTonalIconButton({ move(-1) }, enabled = current > 0) { PixelIcon(Glyph.Back, tr("Назад")) }
            slides.forEachIndexed { i, slide ->
                Box(Modifier.weight(1f).height(36.dp).clickable(onClickLabel = slide.title) { page = i },
                    contentAlignment = Alignment.Center) {
                    Spacer(Modifier.fillMaxWidth().height(if (i == current) 10.dp else 5.dp)
                        .background(if (i <= current) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHighest, CircleShape))
                }
            }
            val end = current == slides.lastIndex
            FilledIconButton({ page = if (end) 0 else current + 1 }) {
                PixelIcon(if (end) Glyph.Repeat else Glyph.Forward, if (end) tr("Повторить") else tr("Далее"))
            }
        }
    }
}

@Composable
private fun WrappedScene(story: Recap, number: Int, model: PlayerModel) {
    val song = story.tracks.first()
    val cover = story.artist?.let { rememberArtistArtwork(model, it.key, it.name, song, ArtworkSize.HERO) }
        ?: rememberArtwork(model, song, size = ArtworkSize.HERO)
    val hue = cover?.hue ?: 244f
    val palette = remember(hue, number) { pixelColorScheme(true, (hue + number * 17) % 360, null) }
    val ink = palette.onPrimaryContainer
    val motion = LocalPixelMotion.current
    val turn = remember { Animatable(if (motion) -14f else 0f) }
    LaunchedEffect(motion) { if (motion) turn.animateTo(0f, tween(800, easing = FastOutSlowInEasing)) else turn.snapTo(0f) }
    BoxWithConstraints(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(palette.primaryContainer,
        palette.surfaceContainerLow, palette.tertiaryContainer)))) {
        val compact = maxHeight < 405.dp || maxWidth < 575.dp
        val wide = maxWidth >= 620.dp || (maxHeight < 455.dp && maxWidth >= 352.dp)
        val edge = if (wide) minOf(maxWidth * .38f, maxHeight * .74f, 450.dp,
            (maxWidth * .84f - 227.dp).coerceAtLeast(72.dp))
            else minOf(maxWidth * .59f, maxHeight * .44f, 256.dp)
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width * if (wide) .74f else .5f, size.height * if (wide) .5f else .29f)
            for (i in 0..7) {
                drawCircle(palette.primary.copy(alpha = .14f - .012f * i), edge.toPx() * (.53f + .066f * i),
                    center, style = Stroke(if (i == 0) 10.dp.toPx() else 2.dp.toPx()))
            }
        }
        val open = LocalOpenJournal.current
        val picture: @Composable () -> Unit = {
            Box(Modifier.size(edge).graphicsLayer { rotationZ = turn.value }, contentAlignment = Alignment.Center) {
                when {
                    story.hours.isNotEmpty() -> {
                        Canvas(Modifier.matchParentSize()) {
                            val radius = size.minDimension / 2f
                            story.hours.forEachIndexed { index, level ->
                                rotate(index * 15f) {
                                    drawLine(if (level > 0) palette.tertiary else palette.primary.copy(alpha = .38f),
                                        Offset(center.x, center.y - radius * .78f),
                                        Offset(center.x, center.y - radius * (.82f + level * .16f)),
                                        radius * .062f, StrokeCap.Round)
                                }
                            }
                        }
                        Cover(cover, Modifier.fillMaxSize(.73f), Blossom, song, true)
                    }
                    story.discoveries.isNotEmpty() -> {
                        val single = story.discoveries.size == 1
                        story.discoveries.forEachIndexed { i, artist ->
                            val face = rememberArtistArtwork(model, artist.key, artist.name, artist.cover, ArtworkSize.CARD)
                            val shape = if (i % 3 == 0) Blossom else CircleShape
                            val align = listOf(Alignment.TopStart, Alignment.TopEnd, Alignment.BottomStart, Alignment.BottomEnd)
                            Cover(face, Modifier.align(if (single) Alignment.Center else align[i])
                                .fillMaxSize(if (single) .9f else .49f)
                                .interactiveCard(shape, artist.name) { open(JournalRoute.Details(artist.key)) },
                                shape, artist.cover, true)
                        }
                    }
                    story.artist != null -> {
                        Spacer(Modifier.fillMaxSize().background(palette.primary.copy(alpha = .8f), Blossom))
                        Cover(cover, Modifier.fillMaxSize(.76f), CircleShape, song, true)
                    }
                    story.detail is JournalRoute.Details -> {
                        Canvas(Modifier.align(Alignment.CenterEnd).fillMaxSize(.74f)) {
                            val r = size.minDimension / 2f
                            drawCircle(palette.surfaceContainerLowest, r)
                            for (i in 0..15) drawCircle(palette.primary.copy(alpha = .18f), r * (.45f + i * .035f), style = Stroke(1.dp.toPx()))
                            drawCircle(palette.tertiary, r * .38f)
                            drawCircle(palette.surfaceContainerLowest, r * .06f)
                        }
                        Cover(cover, Modifier.align(Alignment.CenterStart).fillMaxSize(.72f), RoundedCornerShape(8), song, true)
                    }
                    story.detail is JournalRoute.Day -> {
                        Cover(cover, Modifier.fillMaxSize(.87f), RoundedCornerShape(25), song, true)
                        Box(Modifier.align(Alignment.BottomEnd).fillMaxSize(.43f).background(palette.tertiary, Blossom),
                            contentAlignment = Alignment.Center) {
                            Text(story.detail.date.dayOfMonth.toString(), fontFamily = PixelMetricFont,
                                fontSize = (edge.value * .16f).sp, color = palette.onTertiary)
                        }
                    }
                    story.tracks.size > 1 -> CoverFan(model, story.tracks, Modifier.fillMaxSize())
                    else -> Cover(cover, Modifier.fillMaxSize(.84f).graphicsLayer { rotationZ = 7f },
                        RoundedCornerShape(24), song, true)
                }
            }
        }
        val details: @Composable (Modifier) -> Unit = { bounds ->
            Column(bounds, verticalArrangement = Arrangement.spacedBy(if (compact) 5.dp else 10.dp), horizontalAlignment = if (wide) Alignment.Start else Alignment.CenterHorizontally) {
                val alignment = if (wide) androidx.compose.ui.text.style.TextAlign.Left else androidx.compose.ui.text.style.TextAlign.Center
                Text(story.title, color = palette.primary, style = MaterialTheme.typography.titleMedium, textAlign = alignment)
                val size = when {
                    compact && wide -> 27
                    !wide -> 32
                    story.value.length > 18 -> 39
                    this@BoxWithConstraints.maxWidth < 850.dp -> 44
                    else -> 64
                }
                Text(story.value, color = ink, fontFamily = PixelMetricFont, fontWeight = PixelMetricWeight,
                    fontSize = size.sp, lineHeight = (size * 1.08f).sp, letterSpacing = (-1).sp, textAlign = alignment)
                Text(story.caption, color = ink, style = if (compact) MaterialTheme.typography.bodyMedium else MaterialTheme.typography.titleMedium, textAlign = alignment,
                    maxLines = 4, overflow = TextOverflow.Ellipsis)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Button({ model.replayHistory(story.tracks) }, elevation = null,
                        contentPadding = PaddingValues(horizontal = if (compact) 14.dp else 22.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = palette.primary, contentColor = palette.onPrimary)) {
                        PixelIcon(Glyph.Play, null, Modifier.size(20.dp))
                        Spacer(Modifier.width(7.dp))
                        Text(tr("Слушать"))
                    }
                    if (story.detail != null) {
                        TextButton({ open(story.detail) }) { Text(tr("Подробнее"), color = ink) }
                    }
                }
            }
        }
        if (wide) Row(Modifier.fillMaxSize().padding(horizontal = maxWidth * .06f),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(maxWidth * .04f)) {
            details(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(vertical = if (compact) 9.dp else 24.dp))
            picture()
        } else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp, Alignment.CenterVertically), horizontalAlignment = Alignment.CenterHorizontally) {
            picture()
            details(Modifier.fillMaxWidth())
        }
    }
}
