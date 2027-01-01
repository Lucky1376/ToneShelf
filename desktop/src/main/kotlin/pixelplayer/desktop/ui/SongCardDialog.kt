package pixelplayer.desktop.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.PlayerState
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track
import javax.swing.filechooser.FileNameExtensionFilter

internal data class SongCardDraft(val song: Track, val lines: List<String>, val initial: Int = -1)

@Composable
internal fun SongCardAction(state: PlayerState, model: PlayerModel, includeLine: Boolean = false, onOpen: (Boolean) -> Unit = {}) {
    var draft by remember { mutableStateOf<SongCardDraft?>(null) }
    val label = tr("Карточка трека")
    DownloadTooltip(label) {
        ToolIcon(Glyph.Share, label, Modifier.size(36.dp), tint = LocalContentColor.current) {
            val track = state.current ?: return@ToolIcon
            val lines = state.lyrics.filter { it.text.isNotBlank() }
            val time = model.state.value.audio.positionMs - state.lyricsOffsetMs
            val index = if (includeLine) lines.indexOfLast { (it.timeMs ?: Long.MAX_VALUE) <= time } else -1
            draft = SongCardDraft(track, lines.map { it.text.trim() }, index)
            onOpen(true)
        }
    }
    draft?.let { snapshot ->
        var saving by remember { mutableStateOf(false) }
        val close = { draft = null; onOpen(false) }
        Dialog(onDismissRequest = { if (!saving) close() }, properties = DialogProperties(usePlatformDefaultWidth = false)) {
            pixelplayer.desktop.ui.MenuPresence()
            Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
                SongCardEditor(snapshot, model, saving, { saving = it }, close)
            }
        }
    }
}

@Composable
internal fun SongCardEditor(
    draft: SongCardDraft, model: PlayerModel, saving: Boolean, setSaving: (Boolean) -> Unit, close: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val scope = rememberCoroutineScope()
    var format by remember { mutableStateOf(CardFormat.STORY) }
    var dark by remember { mutableStateOf(c.surface.luminance() < .5f) }
    var look by remember { mutableStateOf(PosterLook()) }
    var lyricsTab by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(if (draft.initial in draft.lines.indices) setOf(draft.initial) else emptySet()) }
    var failed by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    val cover = rememberArtwork(model, draft.song, size = ArtworkSize.HERO, quality = ArtworkQuality.ORIGINAL) { loaded = true }
    val art by produceState<CardArt?>(null, cover, loaded) {
        if (loaded && cover != null) value = withContext(Dispatchers.Default) { cardArt(cover) }
    }
    val ready = loaded && (cover == null || art != null)
    val result = key(format, dark, selected, art, ready, look) {
        produceState<Result<java.awt.image.BufferedImage?>?>(null) {
            if (ready) {
                kotlinx.coroutines.delay(70)
                val lyrics = selected.sorted().map(draft.lines::get)
                value = withContext(Dispatchers.Default) { runCatching { songPoster(draft.song, art, lyrics, format, dark, look) } }
            }
        }.value
    }
    val image = result?.getOrNull()
    var lastPreview by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    LaunchedEffect(image) {
        if (image != null) lastPreview = withContext(Dispatchers.Default) { image.toComposeImageBitmap() }
    }
    val list = rememberLazyListState((draft.initial - 1).coerceAtLeast(0))
    val preview: @Composable (Modifier) -> Unit = { bounds ->
        Box(bounds.clip(SoftCorner).background(c.surfaceContainerLowest).padding(10.dp), contentAlignment = Alignment.Center) {
            when {
                result?.isFailure == true -> Text(tr("Не удалось создать карточку"))
                result != null && image == null -> Text(tr("Текст не помещается. Выбери меньше строк."))
                lastPreview == null -> CircularProgressIndicator()
                else -> Image(lastPreview!!, tr("Предпросмотр"), Modifier.fillMaxSize())
            }
        }
    }
    Surface(Modifier.widthIn(max = 860.dp).heightIn(max = 670.dp).fillMaxSize(), LargeCorner, color = c.surfaceContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(tr("Карточка трека"), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall)
                ToolIcon(Glyph.Close, tr("Закрыть"), Modifier.size(38.dp), enabled = !saving, onClick = close)
            }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val compact = maxWidth < 602.dp
                val options: @Composable (Modifier) -> Unit = { bounds ->
                    Column(bounds, verticalArrangement = Arrangement.spacedBy(7.dp)) {
                        if (draft.lines.isNotEmpty()) {
                            OptionRow(listOf(false to tr("Оформление"), true to tr("Строки · {0}/4", selected.size)), lyricsTab) {
                                lyricsTab = it
                            }
                        }
                        if (!lyricsTab) {
                            Column(Modifier.weight(1f).verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(9.dp)) {
                                Text(tr("Макет"), style = MaterialTheme.typography.titleSmall)
                                OptionRow(listOf(CardLayout.FLOWER to tr("Цветок"), CardLayout.ALBUM to tr("Альбом"),
                                    CardLayout.PHOTO to tr("Фотофон")), look.layout) { look = look.copy(layout = it) }
                                GeometrySlider(tr("Размер обложки"), look.scale * 100f, 45f..100f, "%", 10) {
                                    look = look.copy(scale = it / 100f)
                                }
                                Text(tr("Палитра"), style = MaterialTheme.typography.titleSmall)
                                OptionRow(listOf(CardPalette.COVER to tr("Из обложки"), CardPalette.ACCENT to tr("Акцент"),
                                    CardPalette.DUO to tr("Дуэт"), CardPalette.MONO to tr("Моно")), look.palette) {
                                    look = look.copy(palette = it)
                                }
                                SettingsSwitch(tr("Тёмная карточка"), "", dark) { dark = it }
                                if (draft.lines.isNotEmpty()) SettingsSwitch(tr("Кавычки"), "", look.quotes) {
                                    look = look.copy(quotes = it)
                                }
                                Text(tr("Формат"), style = MaterialTheme.typography.titleSmall)
                                ConnectedChoices(CardFormat.entries.map { Choice(it.ratio) }, format.ordinal) {
                                    format = CardFormat.entries[it]
                                }
                                OptionRow(listOf(720, 1080, 1440).map { it to "$it px" }, look.shortSide) {
                                    look = look.copy(shortSide = it)
                                }
                                if (draft.lines.isEmpty()) Text(tr("Текста пока нет"), style = MaterialTheme.typography.bodyMedium,
                                    color = c.onSurfaceVariant)
                            }
                        } else {
                            GeometrySlider(tr("Размер текста"), look.textScale * 100f, 65f..140f, "%", 14) {
                                look = look.copy(textScale = it / 100f)
                            }
                            Row(Modifier.height(40.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(if (compact) "${selected.size} / 4" else tr("Строки песни · {0} из 4", selected.size), Modifier.weight(1f),
                                    style = MaterialTheme.typography.titleSmall)
                                if (selected.isNotEmpty()) TextButton({ selected = emptySet() }) { Text(tr("Без текста")) }
                            }
                            LazyColumn(Modifier.weight(1f), state = list, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                itemsIndexed(draft.lines) { i, line ->
                                    val chosen = i in selected
                                    val enabled = chosen || selected.size < 4
                                    val shape = RoundedCornerShape(if (chosen) 22.dp else 12.dp)
                                    Row(Modifier.fillMaxWidth().clip(shape)
                                        .background(if (chosen) c.primaryContainer else c.surfaceContainerHigh)
                                        .toggleable(chosen, enabled = enabled, role = Role.Checkbox) {
                                            selected = if (it) selected + i else selected - i
                                        }.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        Text(line, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                                            color = if (chosen) c.onPrimaryContainer else c.onSurface.copy(alpha = if (enabled) 1f else .45f))
                                        if (chosen) PixelIcon(Glyph.Check, null, Modifier.size(20.dp), c.primary)
                                    }
                                }
                            }
                        }
                    }
                }
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(if (compact) 9.dp else 16.dp)) {
                    preview(Modifier.weight(if (compact) .68f else 1f).fillMaxHeight())
                    options(Modifier.weight(1.05f).fillMaxHeight())
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (failed) Text(tr("Не удалось сохранить PNG"), Modifier.weight(1f), color = c.error)
                else Text("${format.width * look.shortSide / 1080} × ${format.height * look.shortSide / 1080}",
                    Modifier.weight(1f), color = c.onSurfaceVariant)
                Button(enabled = image != null && !saving, onClick = {
                    if (image == null) return@Button
                    val path = choosePath(tr("Сохранить PNG"), save = true, defaultName = "ToneShelf-${image.width}x${image.height}.png",
                        filter = FileNameExtensionFilter("PNG", "png"), extension = "png") ?: return@Button
                    setSaving(true)
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { saveSongPoster(image, path) }
                            close()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            failed = true
                        } finally {
                            setSaving(false)
                        }
                    }
                }) { Text(tr("Сохранить PNG")) }
            }
        }
    }
}
