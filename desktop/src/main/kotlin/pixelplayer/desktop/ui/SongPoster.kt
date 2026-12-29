package pixelplayer.desktop.ui

import androidx.compose.ui.graphics.Color as PixelColor
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.graphics.lerp
import pixelplayer.desktop.library.Track
import pixelplayer.desktop.library.displayArtist
import pixelplayer.desktop.library.displayTitle
import pixelplayer.desktop.writeExport
import java.awt.Color
import java.awt.Font
import java.awt.GradientPaint
import java.awt.RenderingHints
import java.awt.font.LineBreakMeasurer
import java.awt.font.TextAttribute
import java.awt.font.TextLayout
import java.awt.geom.Path2D
import java.awt.geom.RoundRectangle2D
import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.text.AttributedString
import javax.imageio.ImageIO
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.abs
import kotlin.math.roundToInt

internal enum class CardFormat(val ratio: String, val height: Int, val width: Int = 1080) {
    SQUARE("1:1", 1080), POST("4:5", 1350), PORTRAIT("3:4", 1440),
    TALL("2:3", 1620), STORY("9:16", 1920), WIDE("16:9", 1080, 1920)
}

internal enum class CardLayout { FLOWER, ALBUM, PHOTO }
internal enum class CardPalette { COVER, ACCENT, DUO, MONO }
internal data class PosterLook(
    val layout: CardLayout = CardLayout.FLOWER,
    val palette: CardPalette = CardPalette.COVER,
    val quotes: Boolean = true,
    val scale: Float = .85f,
    val shortSide: Int = 1080,
    val textScale: Float = 1f,
)

internal class CardArt(val image: BufferedImage, val hue: Float?) {
    // Prefer a second family actually present on the cover over an arbitrary complementary hue.
    val accent: Float by lazy {
        val scores = FloatArray(24)
        val hsb = FloatArray(3)
        for (y in 0 until 32) for (x in 0 until 32) {
            val rgb = image.getRGB(x * image.width / 32, y * image.height / 32)
            if (rgb ushr 24 < 128) continue
            Color.RGBtoHSB(rgb shr 16 and 255, rgb shr 8 and 255, rgb and 255, hsb)
            val h = hsb[0] * 360f
            val diff = abs(h - (hue ?: h + 180f))
            if (minOf(diff, 360f - diff) > 28f && hsb[1] > .16f) {
                scores[(h / 15).toInt() % 24] += hsb[1] * hsb[2]
            }
        }
        val best = scores.indices.maxBy { scores[it] }
        if (scores[best] > 0f) best * 15f + 7.5f else ((hue ?: 44f) + 52f) % 360f
    }
}

internal fun cardArt(cover: CoverData): CardArt {
    val bitmap = cover.image
    val pixels = IntArray(bitmap.width * bitmap.height)
    bitmap.readPixels(pixels)
    val image = BufferedImage(bitmap.width, bitmap.height, BufferedImage.TYPE_INT_ARGB)
    image.setRGB(0, 0, image.width, image.height, pixels, 0, image.width)
    return CardArt(image, cover.hue)
}

private val cardTypeface by lazy {
    CardFormat::class.java.getResourceAsStream("/fonts/gflex_variable.ttf")?.use {
        Font.createFont(Font.TRUETYPE_FONT, it)
    } ?: Font(Font.DIALOG, Font.PLAIN, 12)
}

internal fun saveSongPoster(image: BufferedImage, path: Path) = writeExport(path) { temp ->
    Files.newOutputStream(temp).use { check(ImageIO.write(image, "png", it)) }
}

// The preview and exported file share the same final raster, including line breaks.
internal fun songPoster(
    track: Track, art: CardArt?, lyrics: List<String>, format: CardFormat, dark: Boolean,
    look: PosterLook = PosterLook(),
): BufferedImage? {
    if (lyrics.size > 4 || lyrics.any { it.length > 500 }) return null
    val height = format.height
    val width = format.width
    val scale = look.shortSide.coerceIn(720, 1440) / 1080.0
    val output = BufferedImage((width * scale).roundToInt(), (height * scale).roundToInt(), BufferedImage.TYPE_INT_RGB)
    val g = output.createGraphics()
    g.scale(scale, scale)
    val accent = art?.accent ?: 268f
    val hue = if (look.palette == CardPalette.ACCENT) accent else art?.hue
    val mono = look.palette == CardPalette.MONO || (art != null && hue == null)
    val scheme = pixelColorScheme(dark, hue, if (mono) 0x808080 else null)
    val duo = look.palette == CardPalette.DUO
    val other = if (duo) pixelColorScheme(dark, accent, null) else scheme
    fun PixelColor.ink() = Color(toArgb(), true)
    val primary = scheme.primary.ink()
    val ink = scheme.onSurface.ink()

    fun petal(cx: Int, cy: Int, radius: Int, tint: Color) {
        val path = Path2D.Float()
        for (i in 0..360) {
            val a = i * PI / 180
            val r = radius * (1 + .077 * sin(10 * a))
            val x = cx + r * cos(a)
            val y = cy + r * sin(a)
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.closePath()
        g.color = tint
        g.fill(path)
    }

    fun cover(x: Int, y: Int, edge: Int) {
        val before = g.clip
        val e = edge.toFloat()
        g.clip(RoundRectangle2D.Float(x.toFloat(), y.toFloat(), e, e, e * .25f, e * .25f))
        g.color = scheme.tertiaryContainer.ink()
        g.fillRect(x, y, edge, edge)
        if (art != null) {
            val side = minOf(art.image.width, art.image.height)
            val left = (art.image.width - side) / 2
            val top = (art.image.height - side) / 2
            g.drawImage(art.image, x, y, x + edge, y + edge, left, top, left + side, top + side, null)
        }
        else {
            petal(x + edge / 2, y + edge / 2, edge / 3, scheme.tertiary.ink())
            g.color = scheme.onTertiary.ink()
            val bar = edge / 24
            listOf(2, 5, 9, 6, 3).forEachIndexed { index, h ->
                g.fillRoundRect(x + edge / 2 + (index - 2) * bar * 2 - bar / 2, y + (edge - h * bar) / 2, bar, bar * h, bar, bar)
            }
        }
        g.clip = before
    }

    fun font(text: String, size: Int, bold: Boolean): Font {
        val face = if (cardTypeface.canDisplayUpTo(text) == -1) cardTypeface else Font(Font.DIALOG, Font.PLAIN, 12)
        return face.deriveFont(if (bold) Font.BOLD else Font.PLAIN, size.toFloat())
    }

    fun label(value: String, x: Int, y: Int, width: Int, size: Int, color: Color, centered: Boolean) {
        var text = value.take(500).trim()
        g.font = font(text, size, color == ink)
        g.color = color
        if (g.fontMetrics.stringWidth(text) > width) {
            var end = text.length
            while (end > 0 && g.fontMetrics.stringWidth(text.substring(0, end) + "…") > width) {
                end = text.offsetByCodePoints(end, -1)
            }
            text = text.take(end).trimEnd() + "…"
        }
        g.drawString(text, if (centered) x + (width - g.fontMetrics.stringWidth(text)) / 2 else x, y)
    }

    try {
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON)
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
        g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON)
        val end = if (duo) other.primaryContainer else scheme.surface
        g.paint = GradientPaint(0f, 0f, scheme.primaryContainer.ink(), width.toFloat(), height.toFloat(), end.ink())
        g.fillRect(0, 0, width, height)
        if (look.layout == CardLayout.PHOTO && art != null) {
            val src = art.image
            val factor = maxOf(width.toDouble() / src.width, height.toDouble() / src.height)
            val w = (src.width * factor).roundToInt()
            val h = (src.height * factor).roundToInt()
            g.drawImage(src, (width - w) / 2, (height - h) / 2, w, h, null)
            g.paint = GradientPaint(0f, 0f, scheme.primaryContainer.copy(alpha = .68f).ink(),
                width * .32f, height.toFloat(), other.surface.copy(alpha = .97f).ink())
            g.fillRect(0, 0, width, height)
        }
        val wide = format == CardFormat.WIDE
        val large = look.layout == CardLayout.ALBUM
        val flower = look.layout == CardLayout.FLOWER
        val footer = height - if (format == CardFormat.STORY) 134 else 78
        val title = track.displayTitle()
        val artist = track.displayArtist()
        val quoted = lyrics.any(String::isNotBlank)
        val mark = if (look.quotes && quoted) 80 else 0
        val stretch = look.scale.coerceIn(.45f, 1f)
        val textScale = look.textScale.coerceIn(.65f, 1.4f)
        val outer = lerp(scheme.secondaryContainer, scheme.primary, if (dark) .22f else .50f).ink()
        val inner = lerp(other.tertiaryContainer, other.tertiary, if (dark) .30f else .52f).ink()
        fun bloom(x: Int, y: Int, edge: Int) {
            if (!flower) return
            petal(x, y, (edge * .606).toInt(), outer)
            petal(x, y, (edge * .555).toInt(), inner)
        }
        val left = if (wide) 958 else 80
        val textWidth = width - left - 80
        val top: Int
        if (wide) {
            val edge = ((if (flower) 662 else 858) * stretch).roundToInt()
            bloom(484, 495, edge)
            cover(484 - edge / 2, 495 - edge / 2, edge)
            val y = if (quoted) 177 else 484
            label(title, left, y, textWidth, 74, ink, false)
            label(artist, left, y + 72, textWidth, 44, primary, false)
            top = y + 134
        } else if (!quoted || format == CardFormat.STORY || large) {
            val dense = height < 1350 && quoted
            val captionHeight = if (dense) 144 else 187
            val reserve = if (quoted) 90 + mark + lyrics.size * 54 else 56
            // Both the title and the slider use the whole silhouette, including petal tips.
            val maximum = (footer - 54 - captionHeight - reserve).coerceIn(200, 980)
            val block = (maximum * stretch).roundToInt()
            val edge = if (flower) (block / 1.31).toInt() else block
            val y = if (quoted) 54 else (footer - block - captionHeight) / 2
            bloom(540, y + block / 2, edge)
            cover((1080 - edge) / 2, y + (block - edge) / 2, edge)
            label(title, 60, y + block + if (dense) 68 else 88, 960, if (dense) 53 else 64, ink, true)
            label(artist, 72, y + block + if (dense) 121 else 150, 936, if (dense) 37 else 44, primary, true)
            top = y + block + captionHeight
        } else {
            val block = ((if (flower) 390 else 336) * stretch).roundToInt()
            val edge = if (flower) (block / 1.31).toInt() else block
            val center = 64 + block / 2
            bloom(center, center, edge)
            cover(center - edge / 2, center - edge / 2, edge)
            val x = 102 + block
            val captionWidth = 1000 - x
            val heading = AttributedString(title.ifBlank { "♪" })
            heading.addAttribute(TextAttribute.FONT, font(title, 56, true))
            val layout = LineBreakMeasurer(heading.iterator, g.fontRenderContext)
            val first = layout.nextLayout(captionWidth.toFloat())
            val rest = title.drop(layout.position).trim()
            val y = center + if (rest.isEmpty()) -8 else -39
            g.color = ink
            first.draw(g, x.toFloat(), y.toFloat())
            if (rest.isNotEmpty()) label(rest, x, y + 62, captionWidth, 56, ink, false)
            label(artist, x, center + if (rest.isEmpty()) 54 else 85, captionWidth, 39, primary, false)
            top = 112 + block
        }
        if (quoted) {
            val space = footer - 60 - top
            val base = if (large && height < 1350 && !wide) 62 else 76
            val sizes = (base * textScale).roundToInt() downTo 38 step 3
            for (size in sizes) {
                val rows = mutableListOf<TextLayout>()
                for (line in lyrics.filter(String::isNotBlank)) {
                    val text = AttributedString(line)
                    text.addAttribute(TextAttribute.FONT, font(line, size, true))
                    val measure = LineBreakMeasurer(text.iterator, g.fontRenderContext)
                    while (measure.position < line.length) rows.add(measure.nextLayout(textWidth.toFloat()))
                }
                val step = size * 1.21f
                if (rows.size * step + mark > space) {
                    if (size == sizes.last) return null
                    continue
                }
                var y = top + (space - rows.size * step - mark) / 2f
                val center = large && !wide
                if (look.quotes) {
                    g.color = other.tertiary.ink()
                    g.font = Font(Font.SERIF, Font.BOLD, 155)
                    g.drawString("“", if (center) 496f else left - 10f, y + 114f)
                }
                g.color = ink
                y += mark + size
                for (row in rows) {
                    row.draw(g, if (center) (width - row.advance) / 2 else left.toFloat(), y)
                    y += step
                }
                break
            }
        }
        petal(110, footer - 12, 31, primary)
        g.color = scheme.onPrimary.ink()
        g.fillOval(100, footer - 22, 20, 20)
        label("ToneShelf", 159, footer, 500, 35, ink, false)
        val tones = listOf(scheme.primary, other.secondary, other.tertiary)
        for ((i, tone) in tones.withIndex()) {
            g.color = tone.ink()
            g.fillRoundRect(width - 239 + i * 55, footer - 34, 49, 45, 45, 45)
        }
        return output
    } finally {
        g.dispose()
    }
}
