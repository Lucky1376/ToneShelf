package pixelplayer.desktop.ui

import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.isSecondaryPressed
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.snap
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.animation.*
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import pixelplayer.desktop.i18n.tr
import kotlin.math.sin

internal enum class MusicBrand(val glyph: Glyph, val accent: Color, val ink: Color, val label: String) {
    VK(Glyph.VkMusic, Color(0xFF3475FF), Color.White, "VK Музыка"),
    YANDEX(Glyph.YandexMusic, Color(0xFFFFD34B), Color(0xFF191511), "Яндекс Музыка"),
}

@Composable
internal fun BrandMark(brand: MusicBrand, edge: Dp = 44.dp) {
    Box(Modifier.size(edge).clip(RoundedCornerShape(32)).background(brand.accent), Alignment.Center) {
        PixelIcon(brand.glyph, null, Modifier.size(edge * .69f), brand.ink)
    }
}

@Composable
internal fun MusicSearchField(
    query: String, edit: (String) -> Unit, hint: String, modifier: Modifier, submit: (() -> Unit)? = null,
) {
    val colors = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val radius by animateDpAsState(if (focused) 17.dp else 30.dp, spatialMotion(LocalPixelMotion.current), label = "Search shape")
    val shape = RoundedCornerShape(radius)
    TextField(query, edit, modifier.then(if (focused) Modifier.border(2.dp, colors.primary, shape) else Modifier),
        singleLine = true, shape = shape, interactionSource = source,
        placeholder = { Text(hint, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { PixelIcon(Glyph.Search, null) },
        trailingIcon = if (query.isEmpty()) null else { { ToolIcon(Glyph.Close, tr("Очистить поиск")) { edit("") } } },
        colors = TextFieldDefaults.colors(
            focusedContainerColor = colors.surfaceContainerHighest, unfocusedContainerColor = colors.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent,
        ),
        keyboardOptions = if (submit == null) KeyboardOptions.Default else KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { submit?.invoke() }),
    )
}

@Composable
internal fun ServiceHeader(
    brand: MusicBrand, query: String, edit: (String) -> Unit, submit: () -> Unit, refresh: (() -> Unit)?,
) {
    val search: @Composable (Modifier) -> Unit = { modifier ->
        MusicSearchField(query, edit, tr(if (brand == MusicBrand.VK) "Поиск в VK Музыке" else "Поиск в Яндекс Музыке"),
            modifier, submit)
    }
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val wide = maxWidth >= 646.dp
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BrandMark(brand)
                Text(tr(brand.label), if (wide) Modifier else Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall,
                    fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                if (wide) search(Modifier.weight(1f))
                if (refresh != null) FilledTonalIconButton(refresh, Modifier.size(44.dp)) {
                    PixelIcon(Glyph.Refresh, tr("Обновить медиатеку"))
                }
            }
            if (!wide) search(Modifier.fillMaxWidth())
        }
    }
}

@Composable
internal fun ServiceBack(brand: MusicBrand, title: String, back: () -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(back, Modifier.size(42.dp)) { PixelIcon(Glyph.Back, tr("Назад")) }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
        BrandMark(brand, 34.dp)
    }
}

internal data class Choice(val title: String, val icon: Glyph? = null, val count: Int? = null)

@Composable
internal fun ConnectedChoices(options: List<Choice>, selected: Int, knownWidth: Dp? = null, choose: (Int) -> Unit) {
    val motion = LocalPixelMotion.current
    val c = MaterialTheme.colorScheme
    val rows: @Composable (Dp) -> Unit = { maxWidth ->
        val dense = options.all { it.icon == null && it.count == null }
        val measurer = rememberTextMeasurer()
        val style = MaterialTheme.typography.labelLarge
        val density = LocalDensity.current
        val widths = remember(options, style, measurer, density) {
            options.map { option ->
                val word = option.title.split(' ').maxOf { measurer.measure(it, style).size.width }
                with(density) { word.toDp().value } + 18f
            }
        }
        val perLine = (1..options.size).firstNotNullOfOrNull { rows ->
            val count = (options.size + rows - 1) / rows
            if (rows == 1 && !dense && count > 3 && maxWidth < 128.dp * count) return@firstNotNullOfOrNull null
            count.takeIf {
                options.indices.chunked(count).all { row ->
                    row.sumOf { widths[it].toDouble() } + (row.size - 1) * 4 <= maxWidth.value
                }
            }
        } ?: 1
        val compact = maxWidth < 160.dp * perLine
        val stackCount = maxWidth < 370.dp
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            options.indices.chunked(perLine).forEach { row ->
                val available = maxWidth.value - 4 * (row.size - 1)
                val equal = available / row.size >= row.maxOf { widths[it] }
                val extra = (available - row.sumOf { widths[it].toDouble() }.toFloat()).coerceAtLeast(0f) / row.size
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.height(IntrinsicSize.Min)) {
                    row.forEach { index ->
                        val option = options[index]
                        val active = selected == index
                        val source = remember { MutableInteractionSource() }
                        val hover by source.collectIsHoveredAsState()
                        val focus by source.collectIsFocusedAsState()
                        val pressed by source.collectIsPressedAsState()
                        val radius by animateDpAsState(if (active) 34.dp else 7.dp,
                            if (motion) tween(180) else snap(), label = "Corner")
                        val start = if (index == row.first()) 28.dp else radius
                        val end = if (index == row.last()) 28.dp else radius
                        val shape = RoundedCornerShape(start, end, end, start)
                        val focused = focus && LocalKeyboardFocus.current
                        val bg by animateColorAsState(when {
                            active && (focused || pressed) -> lerp(c.primary, c.onPrimary, .12f)
                            active -> c.primary
                            focused || pressed -> c.surfaceContainerHighest
                            hover -> c.secondaryContainer
                            else -> c.surfaceContainerHigh
                        }, if (motion) tween(150) else snap(), label = "Selection")
                        val fg by animateColorAsState(if (active) c.onPrimary else c.onSurfaceVariant,
                            if (motion) tween(150) else snap(), label = "Label")
                        val size by animateDpAsState(if (active) 22.dp else 19.dp, spatialMotion(motion), label = "Symbol")
                        Box(Modifier.weight(if (equal) 1f else widths[index] + extra).fillMaxHeight().heightIn(min = if (dense) 40.dp else 48.dp)
                            .background(bg, shape)
                            .selectable(active, interactionSource = source, indication = null, role = Role.Tab) {
                                if (!active) choose(index)
                            }.padding(horizontal = 6.dp, vertical = 7.dp), Alignment.Center) {
                            val label: @Composable (Modifier) -> Unit = { bounds ->
                                Text(option.title, bounds, style = MaterialTheme.typography.labelLarge, color = fg,
                                    textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                            }
                            if (compact && (option.icon != null || option.count != null && stackCount)) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    option.icon?.let { PixelIcon(it, null, Modifier.size(size), fg) }
                                    option.count?.let { Text("$it", color = fg, style = MaterialTheme.typography.labelLarge) }
                                    label(Modifier)
                                }
                            } else {
                                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    option.icon?.let { PixelIcon(it, null, Modifier.size(size), fg) }
                                    label(Modifier.weight(1f, fill = false))
                                    option.count?.let {
                                        Text("$it", Modifier.clip(CircleShape).background(fg.copy(alpha = .14f))
                                            .padding(horizontal = 7.dp, vertical = 3.dp), color = fg, style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    val group = Modifier.fillMaxWidth().selectableGroup()
    // DropdownMenu asks for intrinsic height, which BoxWithConstraints cannot supply.
    if (knownWidth == null) BoxWithConstraints(group) { rows(maxWidth) }
    else Box(group) { rows(knownWidth) }
}

@Composable
internal fun PlayActions(enabled: Boolean, start: (shuffle: Boolean) -> Unit) {
    Row(Modifier.widthIn(max = 470.dp).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        listOf(false, true).forEach { shuffle ->
            val source = remember { MutableInteractionSource() }
            val outer = 24.dp
            val inner = 7.dp
            Button(onClick = { start(shuffle) }, enabled = enabled, interactionSource = source,
                modifier = Modifier.weight(if (shuffle) 1.15f else 1f).heightIn(min = 44.dp).pressMotion(source, .96f),
                shape = if (shuffle) RoundedCornerShape(inner, outer, outer, inner) else RoundedCornerShape(outer, inner, inner, outer),
                colors = if (shuffle) ButtonDefaults.filledTonalButtonColors() else ButtonDefaults.buttonColors(),
                contentPadding = PaddingValues(horizontal = 6.dp, vertical = 9.dp)) {
                PixelIcon(if (shuffle) Glyph.Shuffle else Glyph.Play, null, Modifier.size(19.dp))
                Spacer(Modifier.width(6.dp))
                Text(tr(if (shuffle) "Перемешать" else "Слушать"), maxLines = 1)
            }
        }
    }
}

@Composable
internal fun ServicePanel(tint: Color, wave: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    val colors = MaterialTheme.colorScheme
    val surface = colors.surfaceContainer
    val motion = LocalPixelMotion.current
    var entered by remember { mutableStateOf(false) }
    if (wave) LaunchedEffect(Unit) { entered = true }
    val waveHeight = if (wave) animateFloatAsState(if (motion && !entered) .08f else 1f, spatialMotion(motion), label = "Wave") else null
    Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(30.dp))
        .background(Brush.linearGradient(listOf(lerp(surface, tint, .19f), surface, lerp(surface, tint, .07f))))) {
        Canvas(Modifier.matchParentSize()) {
            val center = Offset(size.width - size.height * .19f, size.height * .07f)
            if (wave) {
                val gap = size.width / 74
                repeat(36) { i ->
                    val x = size.width - i * gap
                    val amplitude = (.15f + .11f * sin(i * .49f) + .09f * sin(i * .25f)).coerceAtLeast(.02f)
                    val half = amplitude * (waveHeight?.value ?: 1f)
                    val color = lerp(colors.primary, tint, i / 36f)
                    drawLine(color.copy(alpha = .82f * (1f - i / 36f)), Offset(x, size.height * (.5f - half)),
                        Offset(x, size.height * (.5f + half)), gap * .57f, androidx.compose.ui.graphics.StrokeCap.Round)
                }
            } else repeat(8) { i ->
                drawCircle(tint.copy(alpha = .095f), (40 + 14 * i).dp.toPx(), center, style = Stroke(2.dp.toPx()))
            }
        }
        Column(Modifier.fillMaxWidth().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp), content = content)
    }
}

@Composable
internal fun ServiceHero(
    brand: MusicBrand, title: String, details: String, cover: CoverData?, artist: Boolean = false,
    credit: String? = null, onCredit: (() -> Unit)? = null, actions: @Composable () -> Unit,
) {
    val tint by animateColorAsState(cover?.hue?.let { Color.hsl(it, .67f, .52f) } ?: brand.accent,
        spatialMotion(LocalPixelMotion.current), label = "Artwork hue")
    ServicePanel(tint) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val compact = maxWidth < 478.dp
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(18.dp)) {
                    Cover(cover, Modifier.size(if (compact) 90.dp else 142.dp),
                        shape = if (artist) CircleShape else RoundedCornerShape(22.dp), largePlaceholder = true)
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(title, style = if (compact) MaterialTheme.typography.titleLarge else MaterialTheme.typography.headlineMedium,
                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (!credit.isNullOrBlank()) {
                            Text(credit, if (onCredit == null) Modifier else Modifier.clip(CircleShape).clickable(onClick = onCredit)
                                .padding(vertical = 4.dp), color = MaterialTheme.colorScheme.primary,
                                style = MaterialTheme.typography.titleMedium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        }
                        if (details.isNotBlank()) Text(details, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (!compact) actions()
                    }
                }
                if (compact) actions()
            }
        }
    }
}

@Composable
internal fun ServiceHeading(label: String, action: @Composable () -> Unit = {}) {
    BoxWithConstraints(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
        val heading: @Composable () -> Unit = { Text(label, style = MaterialTheme.typography.titleLarge) }
        if (maxWidth < 562.dp) Column(verticalArrangement = Arrangement.spacedBy(8.dp)) { heading(); action() }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.weight(1f)) { heading() }
            Box(Modifier.widthIn(max = 354.dp)) { action() }
        }
    }
}

@Composable
internal fun ServiceMore(enabled: Boolean = true, onClick: () -> Unit) {
    Box(Modifier.fillMaxWidth().padding(vertical = 8.dp), Alignment.Center) {
        FilledTonalButton(onClick, enabled = enabled, modifier = Modifier.heightIn(min = 44.dp)) {
            Text(tr("Показать ещё"))
            Spacer(Modifier.width(8.dp))
            PixelIcon(Glyph.Forward, null, Modifier.size(18.dp).rotate(90f))
        }
    }
}

@Composable
internal fun ServiceNotice(message: String, loading: Boolean = false, retry: (() -> Unit)? = null) {
    val c = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(20.dp)).background(if (retry == null) c.surfaceContainer else c.errorContainer)
        .padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
        if (loading) CircularProgressIndicator(Modifier.size(22.dp), strokeWidth = 2.dp)
        else PixelIcon(if (retry != null) Glyph.Info else Glyph.Music, null, Modifier.size(24.dp),
            if (retry == null) c.primary else c.onErrorContainer)
        Text(message, Modifier.weight(1f), color = if (retry == null) c.onSurfaceVariant else c.onErrorContainer)
        if (retry != null) FilledTonalButton(retry) { Text(tr("Повторить")) }
    }
}

@Composable
internal fun playbackHighlight(current: Boolean): Float {
    val target = if (current) 1f else 0f
    if (!LocalPixelMotion.current) return target
    var progress by remember { mutableFloatStateOf(target) }
    if (progress != target) LaunchedEffect(current) {
        animate(progress, target, animationSpec = tween(400)) { value, _ -> progress = value }
    }
    return progress
}

@Composable
internal fun Modifier.trackSurface(
    current: Boolean?, color: Color, corner: Dp = 24.dp, progress: Float = playbackHighlight(current == true),
): Modifier {
    val shape = RoundedCornerShape(corner + (50.dp - corner) * progress)
    val fill = lerp(color, MaterialTheme.colorScheme.primaryContainer, .78f * progress)
    return clip(shape).background(fill).then(if (current != null) Modifier.semantics { selected = current } else Modifier)
}

@Composable
internal fun Modifier.tonalStateLayer(source: MutableInteractionSource, tint: Color = MaterialTheme.colorScheme.onSurface): Modifier {
    val hovered by source.collectIsHoveredAsState()
    val focused by source.collectIsFocusedAsState()
    val pressed by source.collectIsPressedAsState()
    val opacity by animateFloatAsState(
        when { pressed -> .13f; focused && LocalKeyboardFocus.current -> .11f; hovered -> .065f; else -> 0f },
        if (LocalPixelMotion.current) tween(150) else snap(), label = "Control highlight",
    )
    return drawWithContent {
        drawContent()
        if (opacity > 0f) drawRect(tint.copy(alpha = opacity))
    }
}

@Composable
internal fun Modifier.interactiveCard(shape: Shape, label: String, onClick: () -> Unit): Modifier {
    val source = remember { MutableInteractionSource() }
    return clip(shape).tonalStateLayer(source)
        .clickable(interactionSource = source, indication = null, role = Role.Button, onClickLabel = label, onClick = onClick)
}

@Composable
internal fun MusicTrackRow(
    title: String, subtitle: String, duration: String, position: Int?, current: Boolean, playing: Boolean, enabled: Boolean,
    play: () -> Unit, artwork: @Composable (Modifier) -> Unit, quick: @Composable () -> Unit,
    togglesCurrent: Boolean = true,
    allowActions: Boolean = true,
    actions: @Composable ColumnScope.(dismiss: () -> Unit) -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val c = MaterialTheme.colorScheme
    val source = remember { MutableInteractionSource() }
    val hovered by source.collectIsHoveredAsState()
    val motion = LocalPixelMotion.current
    val focused by source.collectIsFocusedAsState()
    val focusVisible = focused && LocalKeyboardFocus.current
    val highlight = playbackHighlight(current)
    val bg by animateColorAsState(when {
        hovered || menu || focusVisible -> c.surfaceContainerHighest
        else -> c.surfaceContainerLow
    }, if (motion) tween(150) else snap(), label = "Track")
    val pause = current && playing && togglesCurrent
    val description: @Composable (Modifier) -> Unit = {
        Column(it, verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, if (hovered && motion && !menu) Modifier.basicMarquee() else Modifier,
                style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = c.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
    Row(Modifier.fillMaxWidth().pressMotion(source, .989f)
        .trackSurface(current, bg, 19.dp, highlight)
        .pointerInput(allowActions) {
            if (!allowActions) return@pointerInput
            awaitPointerEventScope {
                while (true) {
                    val event = awaitPointerEvent()
                    if (event.type == PointerEventType.Press && event.buttons.isSecondaryPressed) {
                        event.changes.forEach { it.consume() }
                        menu = true
                    }
                }
            }
        }
        .clickable(interactionSource = source, indication = LocalIndication.current, enabled = enabled,
            onClickLabel = if (pause) tr("Пауза") else tr("Играть {0}", title), onClick = play)
        .padding(horizontal = 10.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (position != null) Box(Modifier.width(28.dp), Alignment.Center) {
            when {
                enabled && (hovered || focusVisible) -> PixelIcon(if (pause) Glyph.Pause else Glyph.Play, null, Modifier.size(20.dp), c.primary)
                current && playing -> PixelIcon(Glyph.Stats, tr("Играет"), Modifier.size(20.dp), c.primary)
                current -> PixelIcon(Glyph.Play, null, Modifier.size(20.dp), c.primary)
                else -> Text(position.toString(), style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
            }
        }
        artwork(Modifier.size(46.dp).then(if (highlight > 0f) Modifier.clip(RoundedCornerShape(12.dp + 11.dp * highlight)) else Modifier))
        description(Modifier.weight(1f))
        if (duration.isNotBlank()) Text(duration, style = MaterialTheme.typography.labelMedium, color = c.onSurfaceVariant)
        quick()
        if (allowActions) Box {
            ToolIcon(Glyph.More, tr("Действия с треком"), Modifier.size(40.dp).clip(CircleShape)
                .background(c.onSurface.copy(alpha = .065f))) { menu = true }
            PlayerMenu(menu, { menu = false }, Modifier.width(304.dp)) {
                Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    artwork(Modifier.size(48.dp))
                    description(Modifier.weight(1f))
                }
                HorizontalDivider(Modifier.padding(horizontal = 14.dp), color = c.outlineVariant)
                actions { menu = false }
            }
        }
    }
}

@Composable
internal fun TrackAction(label: String, icon: Glyph, enabled: Boolean = true,
    image: (@Composable () -> Unit)? = null, action: () -> Unit,
) {
    PlayerMenuItem(text = { Text(label, maxLines = 2, overflow = TextOverflow.Ellipsis) }, enabled = enabled,
        leadingIcon = { if (image != null) image() else PixelIcon(icon, null, Modifier.size(21.dp)) }, onClick = action)
}
