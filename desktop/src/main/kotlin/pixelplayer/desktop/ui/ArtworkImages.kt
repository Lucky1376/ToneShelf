package pixelplayer.desktop.ui

import androidx.compose.ui.graphics.asComposeImageBitmap
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.EncodedImageFormat
import org.toneshelf.connect.MAX_COVER_SIDE
import org.toneshelf.connect.encodeLinkCover
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import java.awt.Rectangle
import java.awt.RenderingHints
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.util.IdentityHashMap
import javax.imageio.ImageIO
import javax.imageio.stream.MemoryCacheImageInputStream
import kotlin.math.min
import pixelplayer.desktop.ArtworkQuality

internal enum class ArtworkSize(private val economy: Int, val pixels: Int, private val original: Int) {
    THUMBNAIL(32, 88, 176), CARD(80, 224, 448), HERO(192, 512, 2048);

    fun pixelsFor(quality: ArtworkQuality): Int = when (quality) {
        ArtworkQuality.ECONOMY -> economy
        ArtworkQuality.BALANCED -> pixels
        ArtworkQuality.ORIGINAL -> original
    }
}

internal fun decodeCover(
    bytes: ByteArray, size: ArtworkSize, quality: ArtworkQuality = ArtworkQuality.BALANCED,
): CoverData? {
    return decodeCover(bytes, size.pixelsFor(quality))
}

private fun decodeCover(bytes: ByteArray, side: Int): CoverData? {
    return runCatching { readStandardCover(bytes, side) }.getOrNull()
        ?: decodeSkiaCover(bytes, side)
}

private fun readStandardCover(bytes: ByteArray, maximumSide: Int): CoverData? {
    fun resize(image: BufferedImage, side: Int): BufferedImage {
        val target = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB_PRE)
        val graphics = target.createGraphics()
        try {
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC)
            graphics.drawImage(image, 0, 0, side, side, null)
        } finally {
            graphics.dispose()
        }
        return target
    }

    return MemoryCacheImageInputStream(ByteArrayInputStream(bytes)).use { input ->
        val readers = ImageIO.getImageReaders(input)
        if (!readers.hasNext()) return null
        val reader = readers.next()
        try {
            reader.setInput(input, true, true)
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            if (width <= 0 || height <= 0 || width.toLong() * height > 64_000_000L) return null
            val square = min(width, height)
            val side = min(square, maximumSide)
            // A full-size square can go straight into Skia without a second large JVM raster.
            if (width == side && height == side && side >= 512) {
                decodeSkiaCover(bytes, side)?.let { return it }
            }
            // Ask the decoder for the needed region and a reduced raster before scaling.
            val sample = (square / (side * 2)).coerceAtLeast(1)
            val params = reader.defaultReadParam.apply {
                sourceRegion = Rectangle((width - square) / 2, (height - square) / 2, square, square)
                setSourceSubsampling(sample, sample, 0, 0)
            }
            val decoded = reader.read(0, params)
            try {
                val image = if (decoded.width == side && decoded.height == side) decoded else resize(decoded, side)
                try {
                    val bitmap = image.toComposeImageBitmap()
                    // Skia can reuse the pixels across frames instead of copying a mutable cover.
                    bitmap.asSkiaBitmap().setImmutable()
                    CoverData(bitmap, artworkHue(image))
                } finally {
                    if (image !== decoded) image.flush()
                }
            } finally {
                decoded.flush()
            }
        } finally {
            reader.dispose()
        }
    }
}

internal fun linkCover(bytes: ByteArray): String {
    val bitmap = decodeCover(bytes, MAX_COVER_SIDE)?.image?.asSkiaBitmap() ?: return ""
    return bitmap.use {
        Image.makeFromBitmap(bitmap).use { image ->
            val source = Rect.makeWH(image.width.toFloat(), image.height.toFloat())
            encodeLinkCover(image.width) { side, quality ->
                fun Image.jpeg() = encodeToData(EncodedImageFormat.JPEG, quality)?.use { it.bytes }
                if (side == image.width) image.jpeg() else Surface.makeRasterN32Premul(side, side).use { raster ->
                    val dest = Rect.makeWH(side.toFloat(), side.toFloat())
                    raster.canvas.drawImageRect(image, source, dest, CoverSampling, null, true)
                    raster.makeImageSnapshot().use { it.jpeg() }
                }
            }
        }
    }
}

internal fun validatedArtwork(bytes: ByteArray): ByteArray? {
    val bitmap = decodeCover(bytes, ArtworkSize.THUMBNAIL)?.image?.asSkiaBitmap() ?: return null
    bitmap.close()
    return bytes
}

private fun decodeSkiaCover(bytes: ByteArray, maximumSide: Int): CoverData? = runCatching {
    Image.makeFromEncoded(bytes).use { original ->
        // Make a single bounded raster for the view. Skia can discard the encoded image immediately.
        val sourceSide = min(original.width, original.height)
        if (sourceSide < 1 || original.width.toLong() * original.height > 32_000_000L) return null
        val side = min(maximumSide, sourceSide)
        val left = (original.width - sourceSide) / 2f
        val top = (original.height - sourceSide) / 2f
        val source = Rect.makeXYWH(left, top, sourceSide.toFloat(), sourceSide.toFloat())
        val destination = Rect.makeWH(side.toFloat(), side.toFloat())
        val scaled = Bitmap()
        try {
            check(scaled.allocN32Pixels(side, side))
            if (original.width == side && original.height == side) {
                check(original.readPixels(scaled))
            } else Surface.makeRasterN32Premul(side, side).use { raster ->
                // Linear mipmaps integrate pixels when a large cover becomes a tiny list thumbnail.
                raster.canvas.drawImageRect(original, source, destination, CoverSampling, null, true)
                raster.makeImageSnapshot().use { check(it.readPixels(scaled)) }
            }
            val samples = min(36, side)
            val swatch = BufferedImage(samples, samples, BufferedImage.TYPE_INT_ARGB)
            for (y in 0 until samples) for (x in 0 until samples) {
                swatch.setRGB(x, y, scaled.getColor(x * side / samples, y * side / samples))
            }
            scaled.setImmutable()
            CoverData(scaled.asComposeImageBitmap(), artworkHue(swatch))
        } catch (error: Exception) {
            scaled.close()
            throw error
        }
    }
}.getOrNull()

private val CoverSampling = org.jetbrains.skia.FilterMipmap(
    org.jetbrains.skia.FilterMode.LINEAR,
    org.jetbrains.skia.MipmapMode.LINEAR,
)

/** Counts decoded pixel storage, not compressed file sizes or track count. */
internal class CoverCache(private val maximumBytes: Long, private val maximumEntries: Int = 256) {
    private val entries = LinkedHashMap<ArtworkKey, CoverData?>(32, .75f, true)
    private val references = IdentityHashMap<CoverData, Int>()
    private var bytes = 0L

    @Synchronized fun find(key: ArtworkKey): Map.Entry<ArtworkKey, CoverData?>? {
        val value = entries[key]
        return if (value != null || entries.containsKey(key)) java.util.AbstractMap.SimpleImmutableEntry(key, value) else null
    }

    @Synchronized fun put(key: ArtworkKey, cover: CoverData?) {
        val previous = entries.put(key, cover)
        if (previous !== cover) {
            removeReference(previous)
            if (cover != null) {
                val count = references[cover] ?: 0
                if (count == 0) bytes += cover.storageBytes()
                references[cover] = count + 1
            }
        }
        val oldest = entries.iterator()
        while (bytes > maximumBytes || entries.size > maximumEntries) {
            removeReference(oldest.next().value)
            oldest.remove()
        }
    }

    private fun removeReference(cover: CoverData?) {
        if (cover == null) return
        val count = references.getValue(cover)
        if (count == 1) {
            references.remove(cover)
            bytes -= cover.storageBytes()
        } else references[cover] = count - 1
    }
}

internal data class ArtworkKey(
    val path: String,
    val revision: Long,
    val artistFallback: String?,
    val size: ArtworkSize,
    val quality: ArtworkQuality = ArtworkQuality.BALANCED,
)

private fun CoverData.storageBytes(): Long = 4L * image.width * image.height
