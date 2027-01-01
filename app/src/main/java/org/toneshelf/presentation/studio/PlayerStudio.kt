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
import android.content.Context
import org.toneshelf.presentation.components.ConnectedChoiceRow
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.foundation.text.KeyboardOptions
import androidx.core.content.edit
import kotlinx.coroutines.delay
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.math.roundToInt

@Serializable
internal data class PlayerLook(
    val effect: Int = 1,
    val amount: Float = .56f,
    val gleam: Boolean = true,
    val shape: Int = 0,
    val corner: Float = 24f,
    val wave: Int = 1,
    val palette: Int = 0,
    val standEffect: Int = 1,
    val standAmount: Float = .65f,
    val background: Boolean = true,
    val beat: Float = .34f,
    val scale: Float = .84f,
    val textMode: Int = 2,
    val followLyrics: Boolean = true,
    val textSize: Float = 23f,
    val opacity: Float = .95f,
    val blur: Float = 2f,
    val alignment: Int = 1,
    val keepAwake: Boolean = true,
)

internal enum class StudioPage { Home, Effects, Styles, Equalizer, Stand, StandOptions, Poster, Moments }

@Stable
internal class PlayerStudio(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("player_studio", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private fun load(key: String) = runCatching {
        prefs.getString(key, null)?.let { json.decodeFromString<PlayerLook>(it) }
    }.getOrNull()
    var look by mutableStateOf(load("look") ?: PlayerLook())
    var page by mutableStateOf<StudioPage?>(null)
    private fun savedStyles() = prefs.all.keys.filter { it.startsWith("style:") }.sorted().associate {
        it.removePrefix("style:") to (load(it) ?: PlayerLook())
    }
    var styles by mutableStateOf(savedStyles())
        private set
    private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "look") look = load("look") ?: PlayerLook()
        if (key?.startsWith("style:") == true) styles = savedStyles()
    }
    fun listen() = prefs.registerOnSharedPreferenceChangeListener(listener)
    fun dispose() { prefs.unregisterOnSharedPreferenceChangeListener(listener); persist() }
    fun persist() {
        val value = json.encodeToString(look)
        if (prefs.getString("look", null) != value) prefs.edit { putString("look", value) }
    }
    fun save(label: String) {
        val name = label.trim().take(40)
        if (name.isBlank()) return
        prefs.edit { putString("style:$name", json.encodeToString(look)) }
        styles = styles + (name to look)
    }
    fun remove(name: String) {
        prefs.edit { remove("style:$name") }
        styles = styles - name
    }
}

@Composable
internal fun rememberPlayerStudio(): PlayerStudio {
    val context = LocalContext.current
    val studio = remember { PlayerStudio(context) }
    LaunchedEffect(studio.look) { delay(300); studio.persist() }
    DisposableEffect(studio) { studio.listen(); onDispose { studio.dispose() } }
    return studio
}

internal val LocalLook = staticCompositionLocalOf { PlayerLook(effect = 0, gleam = false) }

@Composable
internal fun StudioHeader(title: String, onClose: () -> Unit, back: Boolean = false) {
    Row(Modifier.fillMaxWidth().padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        if (back) IconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, stringResource(R.string.studio_back)) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.SemiBold)
        if (!back) FilledTonalIconButton(onClick = onClose) { Icon(Icons.Rounded.Close, stringResource(R.string.studio_close)) }
    }
}

@Composable
internal fun StudioSegments(labels: List<String>, index: Int, select: (Int) -> Unit) {
    val columns = when {
        labels.size == 4 -> if (labels.all { it.length <= 6 }) 4 else 2
        labels.size > 5 && (labels.size % 3 == 1 || labels.any { it.length > 9 }) -> 2
        else -> 3
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        labels.indices.chunked(columns).forEach { group ->
            ConnectedChoiceRow(group, index, select) { i ->
                Text(labels[i], style = MaterialTheme.typography.labelLarge,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
        }
    }
}

@Composable
internal fun StudioSetting(label: String, value: Float, range: ClosedFloatingPointRange<Float> = 0f..1f,
                          unit: String = "%", update: (Float) -> Unit) {
    val display = if (unit == "%") (value * 100).roundToInt() else value.roundToInt()
    Column {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(label, Modifier.weight(1f), style = MaterialTheme.typography.labelLarge)
            Text("$display$unit", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
        Slider(value, update, valueRange = range, modifier = Modifier.semantics { contentDescription = label })
    }
}

@Composable
internal fun StudioToggle(label: String, checked: Boolean, change: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp))
        .clickable(role = Role.Switch) { change(!checked) }.padding(start = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.titleSmall)
        Switch(checked, onCheckedChange = change)
    }
}

@Composable
internal fun StudioOption(icon: ImageVector, label: String, note: String? = null, action: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(c.surfaceContainerHigh)
        .clickable(onClick = action).padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(44.dp).background(c.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
            Icon(icon, null, tint = c.onSecondaryContainer)
        }
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant)
        }
        Icon(Icons.Rounded.ChevronRight, null, tint = c.onSurfaceVariant)
    }
}

@Composable
internal fun StudioPanel(studio: PlayerStudio, song: Song, playing: Boolean, close: () -> Unit) {
    val look = studio.look
    val waveforms = listOf(stringResource(R.string.studio_flat), stringResource(R.string.studio_wavy), stringResource(R.string.studio_peaks))
    val colors = MaterialTheme.colorScheme
    when (studio.page) {
        StudioPage.Home -> {
            StudioHeader(stringResource(R.string.studio_studio), close)
            Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(7.dp)) {
                listOf(StudioPage.Effects to stringResource(R.string.studio_visual), StudioPage.Stand to stringResource(R.string.studio_display)).forEachIndexed { i, (page, label) ->
                    val bg = if (i == 0) colors.primaryContainer else colors.tertiaryContainer
                    Surface({ studio.page = page }, Modifier.weight(1f).fillMaxHeight(), color = bg,
                        shape = RoundedCornerShape(if (i == 0) 32.dp else 16.dp, if (i == 0) 16.dp else 32.dp, 24.dp, 24.dp)) {
                        Column(Modifier.padding(15.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                            Icon(if (i == 0) Icons.Rounded.GraphicEq else Icons.Rounded.Fullscreen, null, Modifier.size(32.dp))
                            Text(label, style = MaterialTheme.typography.titleSmall)
                        }
                    }
                }
            }
            StudioOption(Icons.Rounded.Style, stringResource(R.string.studio_card), song.title) { studio.page = StudioPage.Poster }
            StudioOption(Icons.Rounded.Bookmarks, stringResource(R.string.studio_moments), "A–B  ·  " + waveforms[look.wave]) { studio.page = StudioPage.Moments }
            StudioOption(Icons.Rounded.Palette, stringResource(R.string.studio_style), stringResource(look.coverEffect().label)) { studio.page = StudioPage.Styles }
            StudioOption(Icons.Rounded.Headphones, stringResource(R.string.studio_eq)) { studio.page = StudioPage.Equalizer }
        }
        StudioPage.Effects, StudioPage.StandOptions -> {
            val stand = studio.page == StudioPage.StandOptions
            StudioHeader(if (stand) stringResource(R.string.studio_display) else stringResource(R.string.studio_visual), { studio.page = if (stand) StudioPage.Stand else StudioPage.Home }, true)
            StudioCoverPreview(song, look, playing, stand)
            if (stand) {
                StudioSegments(standCoverEffects.map { stringResource(it.label) }, look.standEffect) {
                    studio.look = look.copy(standEffect = it)
                }
                StudioSetting(stringResource(R.string.studio_light), look.standAmount) { studio.look = look.copy(standAmount = it) }
                StudioToggle(stringResource(R.string.studio_backdrop), look.background) { studio.look = look.copy(background = it) }
                if (look.background) StudioSetting(stringResource(R.string.studio_beat), look.beat) { studio.look = look.copy(beat = it) }
                StudioSetting(stringResource(R.string.studio_cover_size), look.scale, .45f..1f) { studio.look = look.copy(scale = it) }
                Text(stringResource(R.string.studio_lyrics), style = MaterialTheme.typography.titleMedium)
                StudioSegments(listOf(stringResource(R.string.studio_off), stringResource(R.string.studio_one_line), stringResource(R.string.studio_full)), look.textMode) { studio.look = look.copy(textMode = it) }
                if (look.textMode > 0) {
                    StudioToggle(stringResource(R.string.studio_follow_lyrics), look.followLyrics) { studio.look = look.copy(followLyrics = it) }
                    if (!look.followLyrics) {
                        StudioSegments(listOf(stringResource(R.string.studio_left), stringResource(R.string.studio_center), stringResource(R.string.studio_right)), look.alignment) { studio.look = look.copy(alignment = it) }
                        StudioSetting(stringResource(R.string.studio_size), look.textSize, 15f..40f, " sp") { studio.look = look.copy(textSize = it) }
                        StudioSetting(stringResource(R.string.studio_blur), look.blur, 0f..7f, " dp") { studio.look = look.copy(blur = it) }
                    }
                    StudioSetting(stringResource(R.string.studio_opacity), look.opacity, .3f..1f) { studio.look = look.copy(opacity = it) }
                }
                StudioToggle(stringResource(R.string.studio_keep_screen), look.keepAwake) { studio.look = look.copy(keepAwake = it) }
            } else {
                val sample = remember { Motion().apply { bass = .94f; voice = .68f; high = .5f; angle = .76f } }
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    playerCoverEffects.indices.chunked(2).forEach { group ->
                        ConnectedChoiceRow(group, look.effect, { studio.look = look.copy(effect = it) }) { index ->
                            StudioCover(song, look.copy(effect = index, amount = 1f, shape = 3), sample, false, Modifier.size(32.dp), coil.size.Size(112, 112))
                            Spacer(Modifier.width(10.dp))
                            Text(stringResource(playerCoverEffects[index].label), style = MaterialTheme.typography.labelLarge)
                        }
                    }
                }
                if (look.effect != 0) {
                    StudioSetting(stringResource(R.string.studio_light), look.amount) { studio.look = look.copy(amount = it) }
                    StudioToggle(stringResource(R.string.studio_glint), look.gleam) { studio.look = look.copy(gleam = it) }
                }
                Text(stringResource(R.string.studio_wave), style = MaterialTheme.typography.titleMedium)
                StudioSegments(waveforms, look.wave) { studio.look = look.copy(wave = it) }
                if (look.wave == 2) Text(stringResource(R.string.studio_peaks_hint), style = MaterialTheme.typography.bodySmall)
            }
            Text(stringResource(R.string.studio_shape), style = MaterialTheme.typography.titleMedium)
            StudioSegments(listOf(stringResource(R.string.studio_round), stringResource(R.string.studio_disc), stringResource(R.string.studio_flower), stringResource(R.string.studio_squircle), stringResource(R.string.studio_square)), look.shape) { studio.look = look.copy(shape = it) }
            if (look.shape == 0) StudioSetting(stringResource(R.string.studio_radius), look.corner, 0f..90f, " dp") { studio.look = look.copy(corner = it) }
            Text(stringResource(R.string.studio_theme), style = MaterialTheme.typography.titleMedium)
            StudioSegments(listOf(stringResource(R.string.studio_album_color), stringResource(R.string.studio_lilac), stringResource(R.string.studio_mint), stringResource(R.string.studio_peach)), look.palette) { studio.look = look.copy(palette = it) }
            Text(stringResource(R.string.studio_shape_hint), style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
            Button({ if (stand) studio.page = StudioPage.Stand else close() }, Modifier.fillMaxWidth()) { Text(stringResource(R.string.studio_done)) }
        }
        StudioPage.Styles -> {
            StudioHeader(stringResource(R.string.studio_style), { studio.page = StudioPage.Home }, true)
            var name by rememberSaveable { mutableStateOf("") }
            var undo by remember { mutableStateOf<PlayerLook?>(null) }
            StudioCoverPreview(song, look, playing, false)
            OutlinedTextField(name, { name = it.take(40) }, Modifier.fillMaxWidth(), label = { Text(stringResource(R.string.studio_name)) },
                shape = RoundedCornerShape(20.dp), singleLine = true,
                keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences))
            val default = stringResource(R.string.studio_default)
            Button({ studio.save(name); name = "" }, Modifier.fillMaxWidth(),
                enabled = name.isNotBlank() && name.trim() != default && name.trim() !in studio.styles) { Text(stringResource(R.string.studio_preset_new)) }
            if (undo != null) TextButton({ undo?.let { studio.look = it }; undo = null }) { Text(stringResource(R.string.studio_undo)) }
            for ((label, style) in listOf(default to PlayerLook()) + studio.styles.toList()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.weight(1f)) {
                        StudioOption(if (look == style) Icons.Rounded.Check else Icons.Rounded.Palette, label,
                            stringResource(style.coverEffect().label) + " · " + waveforms[style.wave]) {
                            undo = look
                            studio.look = style
                        }
                    }
                    if (label in studio.styles) {
                        var confirm by remember(label) { mutableStateOf(false) }
                        IconButton({ confirm = true }) { Icon(Icons.Rounded.DeleteOutline, stringResource(R.string.studio_remove)) }
                        if (confirm) AlertDialog(onDismissRequest = { confirm = false }, title = { Text(label) },
                            confirmButton = { TextButton({ studio.remove(label); confirm = false }) { Text(stringResource(R.string.studio_remove)) } },
                            dismissButton = { TextButton({ confirm = false }) { Text(stringResource(R.string.studio_cancel)) } })
                    }
                }
            }
        }
        else -> Unit
    }
}

@Composable
internal fun StudioSheets(
    studio: PlayerStudio, song: Song, playing: Boolean, lyrics: org.toneshelf.data.model.Lyrics?, offset: Int,
    player: org.toneshelf.presentation.viewmodel.PlayerViewModel, pause: () -> Unit, previous: () -> Unit, next: () -> Unit
) {
    val page = studio.page ?: return
    val close = { studio.page = null }
    if (page == StudioPage.Stand || page == StudioPage.StandOptions) {
        val activity = androidx.activity.compose.LocalActivity.current
        DisposableEffect(activity) {
            activity?.requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_FULL_USER
            onDispose { activity?.let { org.toneshelf.utils.PhoneOrientationPolicy.apply(it) } }
        }
    }
    MaterialTheme(colorScheme = org.toneshelf.presentation.components.LocalMaterialTheme.current) {
        if (page == StudioPage.Poster) {
            val editing = remember { song }
            var words by remember { mutableStateOf(lyrics) }
            LaunchedEffect(lyrics, song.id) {
                if (song.id == editing.id && words == null) words = lyrics
            }
            TrackPoster(editing, words, close)
        } else if (page == StudioPage.Stand) {
            StandPlayer(studio, song, playing, lyrics, offset, player, pause, previous, next, close)
        } else {
            val dismiss = { studio.page = if (studio.page == StudioPage.StandOptions) StudioPage.Stand else null }
            ModalBottomSheet(onDismissRequest = dismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                key(page) {
                    Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding()
                        .padding(start = 18.dp, end = 18.dp, bottom = 24.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        when (page) {
                            StudioPage.Moments -> MomentEditor(song, player, playing, pause, { studio.page = StudioPage.Home })
                            StudioPage.Equalizer -> DeviceSoundPanel { studio.page = StudioPage.Home }
                            else -> StudioPanel(studio, song, playing, close)
                        }
                    }
                }
            }
        }
    }
}

@Composable
internal fun StyleSheet(player: org.toneshelf.presentation.viewmodel.PlayerViewModel, close: () -> Unit) {
    val studio = rememberPlayerStudio()
    val state by player.stablePlayerState.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { studio.page = StudioPage.Styles }
    LaunchedEffect(studio.page) { if (studio.page == StudioPage.Home) close() }
    ModalBottomSheet(onDismissRequest = close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).imePadding().padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)) {
            StudioPanel(studio, state.currentSong ?: Song.emptySong(), state.isPlaying, close)
        }
    }
}
