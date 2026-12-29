package pixelplayer.desktop.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.input.key.*
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.sun.jna.Platform
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.SettingsSection
import pixelplayer.desktop.SearchShortcut
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.*

internal val LocalQuickSearch = compositionLocalOf<() -> Unit> { {} }

@Composable
internal fun SearchShortcutOptions(state: PlayerState, model: PlayerModel) {
    val settings = state.desktop
    val shortcut = settings.searchShortcut
    var editing by remember { mutableStateOf(false) }
    SettingsCard(tr("Быстрый поиск")) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(tr("Сочетание клавиш"), Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
            FilledTonalButton({ editing = true }) {
                PixelIcon(Glyph.Edit, tr("Изменить"), Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(shortcut.label)
            }
        }
        if (Platform.isWindows() || Platform.isLinux()) {
            SettingsSwitch(tr("Вызывать из других приложений"),
                if (Platform.isLinux()) tr("Работает и в трее. Пока ToneShelf запущен, это сочетание открывает поиск вместо действия в другом приложении.")
                else tr("Работает и в трее. Пока ToneShelf запущен, Windows передаёт ему это сочетание клавиш."),
                settings.globalSearch) { model.setDesktop(settings.copy(globalSearch = it)) }
            if (settings.globalSearch && state.portalSearchTrigger != null)
                Text(tr("Сочетание в других приложениях — {0}", state.portalSearchTrigger),
                    color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            if (settings.globalSearch && state.searchShortcutUnavailable)
                Text(if (Platform.isLinux()) tr("Сочетание занято или недоступно в этой среде. Попробуй другое. Внутри ToneShelf поиск работает.")
                    else tr("Сочетание недоступно в Windows. Выбери другое. Внутри ToneShelf поиск по-прежнему работает."),
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }
    }
    if (editing) {
        var choice by remember { mutableStateOf(shortcut) }
        var invalid by remember { mutableStateOf(false) }
        val focus = remember { FocusRequester() }
        AlertDialog(onDismissRequest = { editing = false }, title = { Text(tr("Сочетание клавиш")) }, text = {
            LaunchedEffect(Unit) { focus.requestFocus() }
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Text(tr("Нажми Ctrl или Alt вместе с буквой, цифрой или F1–F11. Можно добавить Shift."))
                Surface(Modifier.fillMaxWidth().focusRequester(focus).onPreviewKeyEvent { e ->
                    if (e.type != KeyEventType.KeyDown || e.key == Key.Escape || e.key == Key.Tab || e.key == Key.Enter)
                        return@onPreviewKeyEvent false
                    if (e.key.nativeKeyCode in 16..18) return@onPreviewKeyEvent true
                    val next = e.searchChord()
                    invalid = e.isMetaPressed || !next.valid
                    if (!invalid) choice = next
                    true
                }.focusable(), shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                    Box(Modifier.padding(16.dp), contentAlignment = Alignment.Center) {
                        Text(choice.label, style = MaterialTheme.typography.titleLarge)
                    }
                }
                if (invalid) Text(tr("Попробуй другое сочетание клавиш."), color = MaterialTheme.colorScheme.error)
                TextButton({ choice = SearchShortcut(); invalid = false; focus.requestFocus() }) { Text(tr("Сбросить")) }
            }
        }, confirmButton = {
            Button({
                model.setDesktop(model.state.value.desktop.copy(searchShortcut = choice))
                editing = false
            }, enabled = !invalid) { Text(tr("Сохранить")) }
        }, dismissButton = { TextButton({ editing = false }) { Text(tr("Отмена")) } })
    }
}

internal fun KeyEvent.searchChord() = SearchShortcut(key.nativeKeyCode, isCtrlPressed, isAltPressed, isShiftPressed)

internal fun handleQuickSearchKey(event: KeyEvent, open: MutableState<Boolean>, shortcut: SearchShortcut = SearchShortcut()): Boolean {
    if (event.type != KeyEventType.KeyDown) return false
    when {
        !event.isMetaPressed && event.searchChord() == shortcut -> open.value = true
        open.value && event.key == Key.Escape -> open.value = false
        else -> return false
    }
    return true
}

internal class QuickHit(val title: String, val hint: String, val icon: Glyph,
                        val artwork: Track? = null, val action: () -> Unit)

internal fun quickResults(
    query: String, state: PlayerState, library: LibraryGroups, commands: List<QuickHit>,
    open: (LibraryDestination) -> Unit, settings: (SettingsSection) -> Unit, play: (Track) -> Unit,
    check: () -> Unit = {},
): List<QuickHit> {
    val term = LibraryQuery(query)
    if (!term.active) return commands
    val matches = searchLibrary(query, state.tracks, library, check)
    fun rank(name: String) = when {
        name.equals(query, true) -> 0
        name.startsWith(query, true) -> 1
        else -> 2
    }
    return buildList {
        addAll(commands.filter { term.matches(it.title) })
        for (t in matches.tracks.sortedBy { rank(it.title) }.take(8))
            add(QuickHit(t.displayTitle(), t.displayArtist(), Glyph.Music, t) { play(t) })
        for (a in matches.artists.take(5)) add(QuickHit(a.name, tr("Исполнитель"), Glyph.Music, a.tracks.firstOrNull()) {
            open(LibraryDestination.Artist(a.key))
        })
        for (a in matches.albums.take(5)) add(QuickHit(a.title, tr("Альбом") + " · " + a.artist, Glyph.Library, a.tracks.firstOrNull()) {
            open(LibraryDestination.Album(a.key))
        })
        for (p in state.playlists.filter { term.matches(it.name) }.take(5))
            add(QuickHit(p.name, tr("Плейлист"), Glyph.Playlist) { open(LibraryDestination.Playlist(p.id)) })
        for (p in state.serverPlaylists.filter { term.matches(it.name) }.take(5))
            add(QuickHit(p.name, state.serverLabel.orEmpty(), Glyph.Playlist) { open(LibraryDestination.ServerPlaylist(p.id)) })
        for (p in state.offlinePlaylists.filter { term.matches(it.name) }.take(5))
            add(QuickHit(p.name, tr("Скачанное и офлайн"), Glyph.Download) { open(LibraryDestination.OfflinePlaylist(p.id)) })
        for (t in state.serverTracks.asSequence().onEach { check() }.filter { term.matches(it) }.take(8))
            add(QuickHit(t.displayTitle(), t.displayArtist() + " · " + state.serverLabel.orEmpty(), Glyph.Music, t) { play(t) })
        for (s in SettingsSection.entries.filter { it.matches(query) })
            add(QuickHit(s.title, tr("Настройки"), Glyph.Settings) { settings(s) })
    }.sortedBy { rank(it.title) }
}

@Composable
internal fun QuickSearch(
    state: PlayerState, model: PlayerModel, commands: List<QuickHit>, open: (LibraryDestination) -> Unit,
    settings: (SettingsSection) -> Unit, close: () -> Unit,
) {
    var query by remember { mutableStateOf("") }
    var cursor by remember { mutableIntStateOf(0) }
    val focus = remember { FocusRequester() }
    val scroll = rememberLazyListState()
    val colors = MaterialTheme.colorScheme
    val groups = model.libraryGroups
    var visibleRows by remember { mutableStateOf(commands) }
    val result = remember(query, state.tracks, state.serverTracks, state.playlists,
        state.serverPlaylists, state.offlinePlaylists, commands.map { it.title to it.hint }) {
        mutableStateOf<List<QuickHit>?>(if (query.isBlank()) commands else null)
    }
    var pending by remember(query) { mutableStateOf(false) }
    LaunchedEffect(result) {
        val next = if (query.isBlank()) commands else withContext(Dispatchers.Default) {
            quickResults(query.trim(), state, groups, commands, open, settings, { model.play(it, listOf(it)) }) {
                ensureActive()
            }
        }
        visibleRows = next
        result.value = next
    }
    val rows = result.value ?: visibleRows
    val current = cursor.coerceIn(0, rows.lastIndex.coerceAtLeast(0))
    fun choose(hit: QuickHit) { close(); hit.action() }
    val activeWindow = LocalWindowInfo.current.isWindowFocused
    var inputFocused by remember { mutableStateOf(false) }
    LaunchedEffect(activeWindow) {
        focus.requestFocus()
        if (activeWindow && !inputFocused) {
            withFrameNanos { }
            if (!inputFocused) focus.requestFocus()
        }
    }
    LaunchedEffect(current, rows, result.value != null) {
        if (pending && result.value != null) {
            pending = false
            rows.getOrNull(current)?.let(::choose)
            return@LaunchedEffect
        }
        if (rows.isNotEmpty() && scroll.layoutInfo.visibleItemsInfo.none { it.index == current &&
                it.offset >= 0 && it.offset + it.size <= scroll.layoutInfo.viewportEndOffset }) scroll.scrollToItem(current)
    }
    Surface(Modifier.widthIn(max = 610.dp).fillMaxWidth().height(520.dp)
        .overlayFallback(colors.surfaceContainerHigh)
        .onPreviewKeyEvent {
            if (it.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            when (it.key) {
                Key.Escape -> close()
                Key.DirectionDown -> cursor = (current + 1).coerceAtMost(rows.lastIndex.coerceAtLeast(0))
                Key.DirectionUp -> cursor = (current - 1).coerceAtLeast(0)
                Key.Enter, Key.NumPadEnter -> if (result.value == null) pending = true else rows.getOrNull(current)?.let(::choose)
                else -> return@onPreviewKeyEvent false
            }
            true
        }, shape = RoundedCornerShape(32.dp), color = colors.surfaceContainerHigh) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(query, { query = it.take(160); cursor = 0 },
                Modifier.fillMaxWidth().focusRequester(focus).onFocusChanged { inputFocused = it.hasFocus }, singleLine = true,
                leadingIcon = { PixelIcon(Glyph.Search, null) }, trailingIcon = { ToolIcon(Glyph.Close, tr("Закрыть"), onClick = close) },
                shape = CircleShape, placeholder = { Text(tr("Музыка и действия"), maxLines = 1) })
            when {
                rows.isEmpty() -> Hint(tr("Ничего не найдено"), tr("Попробуй другое название или действие."),
                    Glyph.Search, Modifier.fillMaxWidth().weight(1f))
                else -> LazyColumn(Modifier.weight(1f), state = scroll, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    itemsIndexed(rows) { i, hit ->
                        val active = current == i
                        val ink = if (active) colors.onPrimaryContainer else colors.onSurface
                        Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(if (active) 30.dp else 15.dp))
                            .background(if (active) colors.primaryContainer else colors.surfaceContainer)
                            .semantics { selected = active }.clickable { if (result.value != null) choose(hit) }.padding(9.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (hit.artwork != null) Cover(rememberArtwork(model, hit.artwork), Modifier.size(40.dp), track = hit.artwork)
                            else Box(Modifier.size(40.dp).background(ink.copy(alpha = .09f), CircleShape), contentAlignment = Alignment.Center) {
                                PixelIcon(hit.icon, null, tint = ink)
                            }
                            Column(Modifier.weight(1f)) {
                                Text(hit.title, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ink)
                                Text(hit.hint, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis, color = ink)
                            }
                            if (active) PixelIcon(Glyph.Forward, null, tint = ink)
                        }
                    }
                }
            }
            Text("↑ ↓     ·     Enter     ·     Esc", Modifier.align(Alignment.CenterHorizontally),
                style = MaterialTheme.typography.labelMedium, color = colors.onSurfaceVariant)
        }
    }
}
