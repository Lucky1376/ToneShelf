package pixelplayer.desktop.ui

import org.toneshelf.library.titles

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialExpressiveTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlin.math.roundToInt
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.ArtworkQuality
import pixelplayer.desktop.ArtistPhotoSource
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.online.ArtistImage
import pixelplayer.desktop.online.ArtworkCredit

internal val Blossom = RoundedStarShape(10, .145, -9f)
internal val SoftCorner = RoundedCornerShape(24.dp)
internal val LargeCorner = RoundedCornerShape(32.dp)

internal val LocalArtworkRevision = staticCompositionLocalOf { 0L }
internal val LocalArtworkQuality = staticCompositionLocalOf { ArtworkQuality.BALANCED }
internal val artworkLoader = ArtworkLoader()

internal data class CoverData(val image: ImageBitmap, val hue: Float?, val credit: ArtworkCredit? = null)

@Composable
internal fun rememberArtwork(
    model: PlayerModel,
    track: Track?,
    artistFallback: String? = null,
    revision: Long = LocalArtworkRevision.current,
    size: ArtworkSize = ArtworkSize.THUMBNAIL,
    quality: ArtworkQuality = LocalArtworkQuality.current,
    onLoaded: (() -> Unit)? = null,
): CoverData? {
    val key = track?.let { ArtworkKey(it.path, revision, artistFallback, size, quality) }
    var cover by remember(model, key) { mutableStateOf(key?.let(artworkLoader::preview)) }
    val onArtworkLoaded by rememberUpdatedState(onLoaded)
    LaunchedEffect(model, key) {
        if (key != null) cover = loadArtwork(model, track, key)
        onArtworkLoaded?.invoke()
    }
    return cover
}

@Composable
internal fun rememberArtistArtwork(
    model: PlayerModel,
    artistKey: String,
    artistName: String,
    fallbackTrack: Track? = null,
    size: ArtworkSize = ArtworkSize.THUMBNAIL,
): CoverData? {
    val revision = LocalArtworkRevision.current
    val state = model.state.value
    val enabled = state.artistArtworkOnline
    val wikimedia = enabled && state.artistPhotoSource == ArtistPhotoSource.WIKIMEDIA
    val key = artistArtworkKey(artistKey, revision, enabled, fallbackTrack, size, LocalArtworkQuality.current)
    var cover by remember(model, key) { mutableStateOf(artworkLoader.preview(key)) }
    LaunchedEffect(model, key) {
        if (wikimedia && cover == null && artworkLoader.cached(key) == null) {
            cover = artworkLoader.load(key.copy(path = "local-artist:$artistKey")) {
                model.manualArtistArtwork(artistKey) ?: model.cachedDeezerArtistArtwork(artistName)
            }
        }
        cover = loadArtistArtwork(model, artistKey, artistName, fallbackTrack, enabled, key)
    }
    return cover
}

internal suspend fun loadArtwork(model: PlayerModel, track: Track, key: ArtworkKey, prefetch: Boolean = false): CoverData? =
    artworkLoader.loadWithCredit(key, prefetch, online = key.artistFallback != null || pixelplayer.desktop.online.isJioSaavnStream(track.path)) {
        model.artwork(track)?.let { ArtistImage(it) } ?: key.artistFallback?.let { model.artistArtwork(it) }
    }

internal fun artistArtworkKey(artistKey: String, revision: Long, enabled: Boolean, track: Track?, size: ArtworkSize, quality: ArtworkQuality) =
    ArtworkKey("artist:$artistKey", revision, "$enabled:${track?.path.orEmpty()}", size, quality)

internal suspend fun loadArtistArtwork(
    model: PlayerModel, artistKey: String, artistName: String, fallback: Track?, enabled: Boolean,
    key: ArtworkKey, prefetch: Boolean = false,
): CoverData? = artworkLoader.loadWithCredit(key, prefetch, online = enabled) {
    model.manualArtistArtwork(artistKey)?.let { ArtistImage(it) }
        ?: artistName.takeIf { enabled }?.let { model.artistArtwork(it) }
        ?: fallback?.let { model.artwork(it) }?.let { ArtistImage(it) }
}

@Composable
internal fun Cover(
    data: CoverData?,
    modifier: Modifier,
    shape: Shape? = RoundedCornerShape(12.dp),
    track: Track? = null,
    largePlaceholder: Boolean = false,
) {
    val fallbackHue = remember(track?.album, track?.artist) {
        if (track == null) 45f else ((track.album.ifBlank { track.artist }.hashCode() % 360 + 360) % 360).toFloat()
    }
    Box(if (shape != null) modifier.clip(shape) else modifier, contentAlignment = Alignment.Center) {
        if (data != null) {
            Image(
                painter = remember(data.image) { CoverPainter(data.image) },
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    Brush.linearGradient(
                        listOf(Color.hsl(fallbackHue, .35f, .4f), Color.hsl((fallbackHue + 34f) % 360, .31f, .23f))
                    )
                ),
                contentAlignment = Alignment.Center,
            ) {
                PixelIcon(Glyph.Music, null, Modifier.size(if (largePlaceholder) 64.dp else 22.dp), Color.White.copy(alpha = .8f))
            }
        }
    }
}

private class CoverPainter(private val image: ImageBitmap) : Painter() {
    override val intrinsicSize = Size(image.width.toFloat(), image.height.toFloat())

    override fun DrawScope.onDraw() {
        val target = IntSize(size.width.roundToInt(), size.height.roundToInt())
        // Use mipmaps for reductions and keep cubic sampling for enlarged covers.
        drawImage(image, dstSize = target, filterQuality = coverFilterQuality(image.width, target.width))
    }
}

internal fun coverFilterQuality(source: Int, target: Int) =
    if (target > source) FilterQuality.High else FilterQuality.Medium

internal fun pixelColorScheme(dark: Boolean, coverHue: Float?, customAccentRgb: Int?): ColorScheme {
    val custom = customAccentRgb?.let { Color(it or 0xFF000000.toInt()) }
    val hue = customAccentRgb?.let {
        java.awt.Color.RGBtoHSB(it shr 16 and 255, it shr 8 and 255, it and 255, null)[0] * 360f
    } ?: coverHue ?: 44f
    val saturationScale = if (custom == null) 1f else {
        val highest = maxOf(custom.red, custom.green, custom.blue)
        val lowest = minOf(custom.red, custom.green, custom.blue)
        if (highest == lowest) 0f else (highest - lowest) / (1f - abs(highest + lowest - 1f))
    }
    fun hsl(saturation: Float, lightness: Float, offset: Float = 0f) =
        Color.hsl((hue + offset + 360f) % 360f, (saturation * saturationScale).coerceIn(0f, 1f), lightness)
    val lightPrimary = hsl(.66f, .29f)
    val primary = if (dark) hsl(.74f, .74f)
        else if (lightPrimary.luminance() > .175f) hsl(.66f, .26f)
        else lightPrimary
    val player = hsl(.43f, if (dark) .22f else .85f)
    return if (dark) {
        darkColorScheme(
            primary = primary, onPrimary = hsl(.78f, .13f),
            primaryContainer = player, onPrimaryContainer = hsl(.72f, .90f),
            secondary = hsl(.30f, .73f, 39f), onSecondary = hsl(.37f, .13f, 39f),
            secondaryContainer = hsl(.19f, .23f, 25f), onSecondaryContainer = hsl(.34f, .86f, 25f),
            tertiary = hsl(.40f, .73f, 137f), onTertiary = hsl(.47f, .13f, 137f),
            tertiaryContainer = hsl(.25f, .24f, 137f), onTertiaryContainer = hsl(.36f, .86f, 137f),
            background = hsl(.10f, .070f), onBackground = hsl(.23f, .91f),
            surface = hsl(.10f, .083f), onSurface = hsl(.23f, .91f),
            surfaceContainerLowest = hsl(.09f, .058f), surfaceContainerLow = hsl(.11f, .103f),
            surfaceContainer = hsl(.12f, .125f), surfaceContainerHigh = hsl(.13f, .158f),
            surfaceContainerHighest = hsl(.13f, .205f),
            surfaceVariant = hsl(.15f, .24f), onSurfaceVariant = hsl(.13f, .73f),
            outline = hsl(.12f, .51f), outlineVariant = hsl(.13f, .28f),
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = Color.White, primaryContainer = player,
            onPrimaryContainer = hsl(.68f, .15f), secondary = hsl(.29f, .32f, 39f),
            secondaryContainer = hsl(.24f, .87f, 25f), onSecondaryContainer = hsl(.38f, .19f, 25f),
            tertiary = hsl(.51f, .32f, 137f), tertiaryContainer = hsl(.36f, .83f, 137f),
            onTertiaryContainer = hsl(.36f, .16f, 137f),
            background = hsl(.41f, .964f), onBackground = hsl(.32f, .112f),
            surface = hsl(.49f, .971f), onSurface = hsl(.32f, .112f),
            surfaceContainerLowest = Color.White, surfaceContainerLow = hsl(.35f, .949f),
            surfaceContainer = hsl(.30f, .918f), surfaceContainerHigh = hsl(.28f, .89f),
            surfaceContainerHighest = hsl(.25f, .865f),
            surfaceVariant = hsl(.24f, .84f), onSurfaceVariant = hsl(.14f, .32f),
            outline = hsl(.12f, .50f), outlineVariant = hsl(.13f, .73f),
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun PixelTheme(darkOverride: Boolean?, hue: Float?, customAccentRgb: Int? = null, content: @Composable () -> Unit) {
    val dark = darkOverride ?: isSystemInDarkTheme()
    val target = remember(dark, hue, customAccentRgb) { pixelColorScheme(dark, hue, customAccentRgb) }
    val scheme = if (!LocalPixelMotion.current) target else key(dark) {
        val primary by animateColorAsState(target.primary, tween(350), label = "Accent color")
        val player by animateColorAsState(target.primaryContainer, tween(350), label = "Player surface")
        if (primary == target.primary && player == target.primaryContainer) target
        else remember(target, primary, player) { target.copy(primary = primary, primaryContainer = player) }
    }
    val typography = remember {
        val standard = Typography()
        standard.copy(
            displayLarge = standard.displayLarge.copy(fontFamily = PixelInterfaceFont, fontSize = 62.sp,
                lineHeight = 59.sp, fontWeight = FontWeight.Bold, letterSpacing = (-2.4).sp),
            displayMedium = standard.displayMedium.copy(fontFamily = PixelInterfaceFont),
            displaySmall = standard.displaySmall.copy(fontFamily = PixelInterfaceFont),
            headlineLarge = standard.headlineLarge.copy(fontFamily = PixelInterfaceFont, fontSize = 38.sp,
                lineHeight = 43.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-1.0).sp),
            headlineMedium = standard.headlineMedium.copy(fontFamily = PixelInterfaceFont,
                fontWeight = FontWeight.SemiBold, letterSpacing = (-.3).sp),
            headlineSmall = standard.headlineSmall.copy(fontFamily = PixelInterfaceFont),
            titleLarge = standard.titleLarge.copy(fontFamily = PixelInterfaceFont, fontWeight = FontWeight.SemiBold),
            titleMedium = standard.titleMedium.copy(fontFamily = PixelInterfaceFont, fontWeight = FontWeight.SemiBold),
            titleSmall = standard.titleSmall.copy(fontFamily = PixelInterfaceFont),
            bodyLarge = standard.bodyLarge.copy(fontFamily = PixelInterfaceFont),
            bodyMedium = standard.bodyMedium.copy(fontFamily = PixelInterfaceFont),
            bodySmall = standard.bodySmall.copy(fontFamily = PixelInterfaceFont),
            labelLarge = standard.labelLarge.copy(fontFamily = PixelInterfaceFont),
            labelMedium = standard.labelMedium.copy(fontFamily = PixelInterfaceFont),
            labelSmall = standard.labelSmall.copy(fontFamily = PixelInterfaceFont),
        )
    }
    val title = org.toneshelf.library.LocalReadingStyle.current.title
    MaterialExpressiveTheme(colorScheme = scheme, typography = remember(title) { typography.titles(title) }, content = content)
}
