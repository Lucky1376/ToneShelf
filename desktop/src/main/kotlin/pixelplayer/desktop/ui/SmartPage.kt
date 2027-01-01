package pixelplayer.desktop.ui

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.SmartRule
import pixelplayer.desktop.library.SmartCollection
import pixelplayer.desktop.library.Track
import kotlin.math.roundToInt

@Composable
internal fun SmartPage(state: PlayerState, model: PlayerModel, edit: (Track) -> Unit) {
    val presets = listOf(
        SmartRule(tr("Давно не звучали"), forgotten = true),
        SmartRule(tr("Почти без пропусков"), seldomSkipped = true),
        SmartRule(tr("После полуночи"), night = true),
        SmartRule(tr("Новые и непрослушанные"), recent = true, unheard = true),
    )
    val options = presets + state.smartRules
    var index by rememberSaveable { mutableIntStateOf(0) }
    val rule = options.getOrElse(index) { presets.first() }
    val custom = index in presets.size until options.size
    var open by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<SmartRule?>(null) }
    var deleting by remember { mutableStateOf(false) }
    var retry by remember { mutableIntStateOf(0) }
    val day by produceState(LocalDate.now()) { while (true) { delay(60_000); value = LocalDate.now() } }
    val data = remember(state.tracks, state.serverTracks, state.standaloneDownloads, state.favorites,
        state.listeningDays, day, retry) {
        mutableStateOf<Result<SmartCollection>?>(null)
    }
    LaunchedEffect(data) {
        data.value = try { Result.success(model.smartCollection(state)) }
        catch (e: CancellationException) { throw e }
        catch (e: Exception) { Result.failure(e) }
    }
    val collection = data.value
    val songs = key(collection, rule) {
        produceState<List<Track>?>(null) {
            collection?.getOrNull()?.let { value = withContext(Dispatchers.Default) { it.tracks(rule) } }
        }.value
    }
    Column(Modifier.fillMaxSize().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Box(Modifier.weight(1f, fill = false)) {
                FilledTonalButton({ open = true }, contentPadding = PaddingValues(horizontal = 15.dp)) {
                    PixelIcon(Glyph.SmartMix, null)
                    Text(rule.name, Modifier.weight(1f, fill = false).padding(horizontal = 8.dp))
                    PixelIcon(Glyph.More, tr("Выбрать плейлист"))
                }
                PlayerMenu(open, { open = false }) {
                    options.forEachIndexed { i, option ->
                        PlayerMenuItem(text = { Text(option.name) },
                            leadingIcon = { PixelIcon(if (option == rule) Glyph.Check else Glyph.Playlist, null) },
                            onClick = { index = i; open = false })
                    }
                }
            }
            if (custom) {
                ToolIcon(Glyph.Edit, tr("Изменить")) { editing = rule }
                ToolIcon(Glyph.Close, tr("Удалить")) { deleting = true }
            }
            Pill(tr("Создать"), false, Glyph.PlaylistAdd, compact = true) { editing = SmartRule("") }
        }
        val tracks = songs
        when {
            collection?.isFailure == true -> Hint(tr("Не удалось загрузить историю"), "", Glyph.History) {
                TextButton(onClick = { retry++ }) { Text(tr("Повторить")) }
            }
            tracks == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            tracks.isEmpty() -> Hint(tr("Пока нет совпадений"), rule.description() + "\n" +
                tr("Подборка обновляется по твоим файлам и личным серверам."), Glyph.SmartMix)
            else -> {
                val c = MaterialTheme.colorScheme
                Surface(shape = RoundedCornerShape(24.dp), color = c.tertiaryContainer) {
                    Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        CoverFan(model, tracks, Modifier.size(100.dp, 66.dp))
                        Column(Modifier.weight(1f)) {
                            Text(tr("Треков · {0}", tracks.size), style = MaterialTheme.typography.titleMedium)
                            Text(rule.description(), style = MaterialTheme.typography.bodyMedium)
                        }
                        FilledIconButton({ model.playCollection(tracks) }) { PixelIcon(Glyph.Play, tr("Играть")) }
                        FilledTonalIconButton({ model.playCollection(tracks, true) }) { PixelIcon(Glyph.Shuffle, tr("Перемешивание")) }
                    }
                }
                key(rule) { TrackList(tracks, state, model, edit, Modifier.weight(1f)) }
            }
        }
    }
    editing?.let { original ->
        SmartDialog(original, options, { editing = null }) { saved ->
            val rules = state.smartRules.toMutableList()
            val old = rules.indexOf(original)
            if (old >= 0) rules[old] = saved else rules.add(saved)
            model.setSmartRules(rules)
            index = presets.size + rules.indexOf(saved)
            editing = null
        }
    }
    if (deleting) AlertDialog(onDismissRequest = { deleting = false },
        title = {
            pixelplayer.desktop.ui.MenuPresence()
             Text(tr("Удалить умный плейлист?")) }, text = { Text(rule.name) },
        confirmButton = { TextButton({
            model.setSmartRules(state.smartRules - rule)
            index = 0
            deleting = false
        }) { Text(tr("Удалить")) } }, dismissButton = { TextButton({ deleting = false }) { Text(tr("Отмена")) } })
}

private fun SmartRule.description() = listOfNotNull(
    artist.takeIf(String::isNotBlank), genre.takeIf(String::isNotBlank),
    tr("Избранное").takeIf { favorites }, "00:00–06:00".takeIf { night },
    tr("Слушал от двух раз, последний раз не меньше 30 дней назад").takeIf { forgotten },
    tr("От трёх прослушиваний, до 10% пропусков").takeIf { seldomSkipped },
    tr("Добавлены за 30 дней").takeIf { recent }, tr("Без прослушиваний").takeIf { unheard },
    tr("Прослушиваний от {0}", minimumPlays).takeIf { minimumPlays > 0 },
).joinToString(" · ").ifBlank { tr("Вся личная коллекция") }

@Composable
private fun SmartDialog(original: SmartRule, rules: List<SmartRule>, close: () -> Unit, save: (SmartRule) -> Unit) {
    var r by remember { mutableStateOf(original) }
    val named = r.copy(name = r.name.trim(), artist = r.artist.trim(), genre = r.genre.trim())
    val duplicate = rules.any { it != original && it.name.equals(named.name, true) }
    AlertDialog(onDismissRequest = close, title = {
        pixelplayer.desktop.ui.MenuPresence()
         Text(tr("Умный плейлист")) }, text = {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            OutlinedTextField(r.name, { r = r.copy(name = it.take(80)) }, Modifier.fillMaxWidth(),
                label = { Text(tr("Название")) }, singleLine = true, isError = duplicate)
            if (duplicate) Text(tr("Это название уже занято."), color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(r.artist, { r = r.copy(artist = it.take(100)) }, Modifier.weight(1f),
                    label = { Text(tr("Исполнитель")) }, singleLine = true)
                OutlinedTextField(r.genre, { r = r.copy(genre = it.take(100)) }, Modifier.weight(1f),
                    label = { Text(tr("Жанр")) }, singleLine = true)
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Pill(tr("Избранное"), r.favorites, Glyph.Favorite, true) { r = r.copy(favorites = !r.favorites) }
                Pill(tr("После полуночи"), r.night, compact = true) { r = r.copy(night = !r.night, unheard = false) }
                Pill(tr("Давно не звучали"), r.forgotten, compact = true) { r = r.copy(forgotten = !r.forgotten, unheard = false) }
                Pill(tr("Почти без пропусков"), r.seldomSkipped, compact = true) { r = r.copy(seldomSkipped = !r.seldomSkipped, unheard = false) }
                Pill(tr("Добавлены за 30 дней"), r.recent, compact = true) { r = r.copy(recent = !r.recent) }
                Pill(tr("Без прослушиваний"), r.unheard, compact = true) {
                    r = r.copy(unheard = !r.unheard, night = false, forgotten = false, seldomSkipped = false, minimumPlays = 0)
                }
            }
            if (!r.unheard) GeometrySlider(tr("Минимум прослушиваний"), r.minimumPlays.toFloat(), 0f..50f, "", 49) {
                r = r.copy(minimumPlays = it.roundToInt())
            }
            Text(named.description(), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.primary)
        }
    }, confirmButton = { Button({ save(named) }, enabled = named.valid() && !duplicate) { Text(tr("Сохранить")) } },
        dismissButton = { TextButton(close) { Text(tr("Отмена")) } })
}
