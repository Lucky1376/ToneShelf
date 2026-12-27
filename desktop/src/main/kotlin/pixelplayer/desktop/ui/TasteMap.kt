package pixelplayer.desktop.ui

import androidx.compose.animation.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.*
import kotlin.math.*

@Composable
internal fun TasteMap(journal: ListeningJournal, model: PlayerModel) {
    val artists = journal.all.artists
    val maxPlays = remember(journal) { artists.maxOfOrNull { it.plays }?.coerceAtLeast(1) ?: 1 }
    if (artists.isEmpty()) return Hint(tr("Здесь будет твоя история"), tr("В прослушанных треках пока нет имён исполнителей."), Glyph.Orbits)
    val open = LocalOpenJournal.current
    val c = MaterialTheme.colorScheme
    val motion = LocalPixelMotion.current
    var focus by rememberSaveable { mutableStateOf(artists.first().key) }
    val center = artists.firstOrNull { it.key == focus } ?: artists.first()
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(query, { query = it }, Modifier.fillMaxWidth(), singleLine = true,
            shape = CircleShape, placeholder = { Text(tr("Найти исполнителя на карте")) }, leadingIcon = { PixelIcon(Glyph.Search, null) })
        if (query.isNotBlank()) {
            val matches = remember(artists, query) { artists.asSequence().filter { it.name.contains(query.trim(), true) }.take(12).toList() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (matches.isEmpty()) Text(tr("Совпадений нет"))
                matches.forEach { artist ->
                    Pill(artist.name, artist == center) { focus = artist.key; query = "" }
                }
            }
        }
        BoxWithConstraints(Modifier.fillMaxWidth().clip(LargeCorner)
            .background(Brush.radialGradient(listOf(c.primaryContainer, c.surfaceContainerLow)))) {
            val compact = maxWidth < 590.dp
            val h = if (compact) 400.dp else 460.dp
            val w = maxWidth.coerceAtMost(900.dp)
            AnimatedContent(center, modifier = Modifier.width(w).height(h).align(Alignment.Center),
                transitionSpec = { trackEnter(motion) togetherWith trackExit(motion) }, label = "Artist connections") { artist ->
                val neighbours = remember(journal, artist, compact) { journal.neighbours(artist, if (compact) 6 else 8) }
                val nodes = listOf(artist) + neighbours
                val points = remember(neighbours) {
                    listOf(Offset(.5f, .485f)) + neighbours.indices.map { index ->
                        val angle = 2 * PI * index / neighbours.size - PI / 2
                        Offset(.5f + .345f * cos(angle).toFloat(), .485f + .335f * sin(angle).toFloat())
                    }
                }
                val links = remember(nodes) {
                    buildList {
                        for (i in nodes.indices) for (j in i + 1 until nodes.size) {
                            val count = nodes[i].songs.count { nodes[j].key in it.credits }
                            if (count > 0) add(Triple(i, j, count))
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    Canvas(Modifier.matchParentSize()) {
                        fun point(i: Int) = Offset(size.width * points[i].x, size.height * points[i].y)
                        for (radius in listOf(.19f, .34f, .49f)) {
                            drawCircle(c.primary.copy(alpha = .09f), radius * size.height, center = point(0),
                                style = androidx.compose.ui.graphics.drawscope.Stroke(1.dp.toPx()))
                        }
                        for ((a, b, count) in links) {
                            drawLine(c.primary.copy(alpha = if (a == 0) .72f else .24f), point(a), point(b),
                                (1.5f + sqrt(count.toFloat()).coerceAtMost(5f)).dp.toPx())
                        }
                    }
                    val unit = minOf(w, h)
                    nodes.forEachIndexed { index, node ->
                        key(node.key) {
                            val selected = index == 0
                            val p = points[index]
                            val weight = sqrt(node.plays.toFloat() / maxPlays)
                            val edge = unit * when {
                                nodes.size == 1 -> .42f
                                selected -> .22f + .045f * weight
                                else -> .10f + .09f * weight
                            }
                            val labelWidth = if (nodes.size == 1) w * .8f else if (selected) w * .34f else w * .28f
                            val face = rememberArtistArtwork(model, node.key, node.name, node.cover, ArtworkSize.CARD)
                            Column(Modifier.offset(x = w * p.x - labelWidth / 2, y = h * p.y - edge / 2)
                                .width(labelWidth), horizontalAlignment = Alignment.CenterHorizontally) {
                                val shape = if (selected) Blossom else CircleShape
                                Cover(face, Modifier.size(edge).border(if (selected) 3.dp else 1.dp, c.primary, shape)
                                    .interactiveCard(shape, node.name) {
                                        if (selected) open(JournalRoute.Details(node.key)) else focus = node.key
                                    }, shape, node.cover)
                                Text(node.name, Modifier.background(if (selected) c.primary else c.surfaceContainerHigh, CircleShape)
                                    .padding(horizontal = 9.dp, vertical = 3.dp), maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    style = MaterialTheme.typography.labelLarge, color = if (selected) c.onPrimary else c.onSurface)
                            }
                        }
                    }
                }
            }
        }
        Row(Modifier.fillMaxWidth().background(c.secondaryContainer, SoftCorner)
            .interactiveCard(SoftCorner, center.name) { open(JournalRoute.Details(center.key)) }.padding(16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(center.name, style = MaterialTheme.typography.titleLarge, color = c.onSecondaryContainer)
                Text(listenedTime(center.time) + " · " + tr("С {0}", center.first.journalDate()), color = c.onSecondaryContainer)
            }
            PixelIcon(Glyph.Forward, null, tint = c.onSecondaryContainer)
        }
        Text(tr("Чем больше прослушиваний, тем крупнее портрет. Линии соединяют участников одного трека."),
            style = MaterialTheme.typography.bodyMedium, color = c.onSurfaceVariant)
        val duets = remember(center) { center.songs.filter { it.credits.size > 1 }.map { it.track } }
        if (duets.isNotEmpty()) Button(onClick = { model.replayHistory(duets) }) {
            PixelIcon(Glyph.Play, null, Modifier.size(18.dp))
            Text(tr("Совместные треки") + " · " + duets.size)
        }
    }
}
