package pixelplayer.desktop.ui

import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.FilterQuality
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import javax.imageio.ImageIO
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.async
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.FilterMipmap
import org.jetbrains.skia.FilterMode
import org.jetbrains.skia.Image
import org.jetbrains.skia.MipmapMode
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface
import pixelplayer.desktop.ArtworkQuality

class ArtworkImagesTest {
    @Test
    fun parallelRequestsForOneAlbumDecodeOnlyOneRaster() = runBlocking {
        val bytes = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(40, 40, BufferedImage.TYPE_INT_RGB), "png", it)
        }.toByteArray()
        val calls = java.util.concurrent.atomic.AtomicInteger()
        val loader = ArtworkLoader { data, key ->
            calls.incrementAndGet()
            Thread.sleep(60)
            decodeCover(data, key.size, key.quality)
        }
        val a = async { loader.load(ArtworkKey("a", 0, null, ArtworkSize.HERO)) { bytes } }
        val b = async { loader.load(ArtworkKey("b", 0, null, ArtworkSize.HERO)) { bytes } }
        kotlin.test.assertSame(assertNotNull(a.await()), assertNotNull(b.await()))
        assertEquals(1, calls.get())
    }

    @Test
    fun replacementCoverAndMissingImageCannotReuseAnOlderRoomPalette() {
        val track = org.toneshelf.connect.Media("session", "title", cover = "first")
        assertNotEquals(track.liveId, track.copy(cover = "updated").liveId)
        assertNotEquals(track.liveId, track.copy(cover = "").liveId)
        assertEquals(track.liveId, track.copy(title = "renamed").liveId)
    }

    @Test
    fun `VK artwork can recover from a failed response without restarting`() = runBlocking {
        val loader = ArtworkLoader()
        val key = ArtworkKey("https://example.test/cover", 0, null, ArtworkSize.CARD)
        val encoded = ByteArrayOutputStream().also {
            ImageIO.write(BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB), "png", it)
        }.toByteArray()
        assertNull(loader.load(key, online = true) { null })
        assertNotNull(loader.load(key, online = true) { encoded })
        assertNotNull(loader.load(key, online = true) { error("Expected cache hit") })
        Unit
    }

    @Test
    fun `only enlarged covers need cubic sampling`() {
        assertEquals(FilterQuality.Medium, coverFilterQuality(1400, 39))
        assertEquals(FilterQuality.Medium, coverFilterQuality(300, 300))
        assertEquals(FilterQuality.High, coverFilterQuality(300, 430))
    }

    @Test
    fun repeatedAlbumTracksShareOneRasterInTheBudget() {
        val source = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB)
        val encoded = ByteArrayOutputStream().also { ImageIO.write(source, "png", it) }.toByteArray()
        val cover = assertNotNull(decodeCover(encoded, ArtworkSize.THUMBNAIL))
        val secondCover = assertNotNull(decodeCover(encoded, ArtworkSize.THUMBNAIL))
        val cache = CoverCache(32L * 32 * 4, maximumEntries = 4)
        val firstTrack = ArtworkKey("first", 0, null, ArtworkSize.THUMBNAIL)
        val secondTrack = firstTrack.copy(path = "second")
        cache.put(firstTrack, cover)
        cache.put(secondTrack, cover)
        assertEquals(cover, cache.find(firstTrack)?.value)
        assertEquals(cover, cache.find(secondTrack)?.value)
        cache.put(firstTrack.copy(path = "other album"), secondCover)
        assertNull(cache.find(firstTrack))
        assertNull(cache.find(secondTrack))
    }

    @Test
    fun fullSizeCoverPreservesFinePixelsAndPlayerColors() {
        val src = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_RGB)
        val pixels = IntArray(1024) { x -> if (x % 2 == 0) 0x732fda else 0x137f4b }
        for (y in pixels.indices) src.setRGB(0, y, 1024, 1, pixels, 0, 1024)
        val bytes = ByteArrayOutputStream().also { ImageIO.write(src, "png", it) }.toByteArray()
        val cover = assertNotNull(decodeCover(bytes, ArtworkSize.HERO, ArtworkQuality.ORIGINAL))
        assertEquals(artworkHue(src), cover.hue)
        cover.image.asSkiaBitmap().use { image ->
            assertTrue(image.isImmutable)
            assertEquals(1024, image.width)
            for (x in pixels.indices) assertEquals(src.getRGB(x, 512), image.getColor(x, 512))
        }
    }

    @Test
    fun keepsSeparateBoundedRastersForListAndFullPlayer() {
        val source = BufferedImage(1200, 1000, BufferedImage.TYPE_INT_RGB)
        val graphics = source.createGraphics()
        try {
            graphics.color = Color(120, 45, 205)
            graphics.fillRect(0, 0, source.width, source.height)
        } finally {
            graphics.dispose()
        }
        val encoded = ByteArrayOutputStream().also { ImageIO.write(source, "png", it) }.toByteArray()
        val thumbnail = assertNotNull(decodeCover(encoded, ArtworkSize.THUMBNAIL))
        val hero = assertNotNull(decodeCover(encoded, ArtworkSize.HERO))
        assertTrue(hero.image.asSkiaBitmap().isImmutable)
        assertEquals(88, thumbnail.image.width)
        assertEquals(88, thumbnail.image.height)
        assertEquals(512, hero.image.width)
        assertEquals(32, decodeCover(encoded, ArtworkSize.THUMBNAIL, ArtworkQuality.ECONOMY)?.image?.width)
        assertEquals(176, decodeCover(encoded, ArtworkSize.THUMBNAIL, ArtworkQuality.ORIGINAL)?.image?.width)
        assertEquals(1000, decodeCover(encoded, ArtworkSize.HERO, ArtworkQuality.ORIGINAL)?.image?.width)
        assertNotNull(thumbnail.hue)

        val cache = CoverCache(88L * 88 * 4)
        val first = ArtworkKey("one", 0, null, ArtworkSize.THUMBNAIL)
        val second = first.copy(path = "two")
        val nextCover = assertNotNull(decodeCover(encoded, ArtworkSize.THUMBNAIL))
        cache.put(first, thumbnail)
        cache.put(second, nextCover)
        assertNull(cache.find(first))
        assertEquals(nextCover, cache.find(second)?.value)
    }

    @Test
    fun `quality choices render different detail at the actual cover sizes`() {
        for ((size, shownPixels) in listOf(ArtworkSize.THUMBNAIL to 44, ArtworkSize.CARD to 128, ArtworkSize.HERO to 322)) {
            val source = BufferedImage(1024, 1024, BufferedImage.TYPE_INT_RGB)
            val bars = (shownPixels * .86).toInt()
            val rgb = IntArray(source.width) { x -> if ((x * bars / source.width) % 2 == 0) 0x121212 else 0xeeeeee }
            for (y in 0 until source.height) source.setRGB(0, y, source.width, 1, rgb, 0, rgb.size)
            val encoded = ByteArrayOutputStream().also { ImageIO.write(source, "png", it) }.toByteArray()
            val rendered = ArtworkQuality.entries.map { quality ->
                val raster = assertNotNull(decodeCover(encoded, size, quality))
                Image.makeFromBitmap(raster.image.asSkiaBitmap()).use { image ->
                    Surface.makeRasterN32Premul(shownPixels, shownPixels).use { surface ->
                        surface.canvas.drawImageRect(image, Rect.makeWH(image.width.toFloat(), image.height.toFloat()),
                            Rect.makeWH(shownPixels.toFloat(), shownPixels.toFloat()),
                            FilterMipmap(FilterMode.LINEAR, MipmapMode.LINEAR), null, true)
                        Bitmap().use { pixels ->
                            check(pixels.allocN32Pixels(shownPixels, shownPixels))
                            surface.makeImageSnapshot().use { check(it.readPixels(pixels)) }
                            List(shownPixels) { x -> pixels.getColor(x, shownPixels / 2) and 255 }
                        }
                    }
                }
            }
            assertNotEquals(rendered[0], rendered[1], "Minimum and Balanced at $shownPixels px")
            assertNotEquals(rendered[1], rendered[2], "Balanced and Original at $shownPixels px")
            val minimumToOriginal = rendered[0].zip(rendered[2]).sumOf { (min, original) -> kotlin.math.abs(min - original) }
            assertTrue(minimumToOriginal / shownPixels >= 10, "$size should differ visibly on fine detail ($minimumToOriginal)")
        }
    }

    @Test
    fun `lookahead stays near the current rows and prefers the scroll direction`() {
        assertEquals(listOf(13, 14, 15, 16, 9, 8, 7), nearbyArtworkIndices(10..12, 100, true))
        assertEquals(listOf(9, 8, 7, 6, 13, 14, 15), nearbyArtworkIndices(10..12, 100, false))
        assertEquals(listOf(3, 4), nearbyArtworkIndices(0..2, 5, true))
        assertEquals(emptyList(), nearbyArtworkIndices(0..1, 2, false))
    }

    @Test
    fun `605 track visits reuse the 62 album rasters on a second pass`() = runBlocking {
        val inputs = List(62) { index ->
            val source = BufferedImage(384, 384, BufferedImage.TYPE_INT_RGB)
            val paint = source.createGraphics()
            try {
                paint.color = Color(index * 16_387)
                paint.fillRect(0, 0, source.width, source.height)
                paint.color = Color.WHITE
                paint.drawLine(0, 0, source.width, source.height)
            } finally {
                paint.dispose()
            }
            ByteArrayOutputStream().also { ImageIO.write(source, "png", it) }.toByteArray()
        }
        val tracks = List(605) { ArtworkKey("track-$it", 0, null, ArtworkSize.THUMBNAIL) }
        var decodes = 0
        var tagReads = 0
        val loader = ArtworkLoader { src, key ->
            decodes++
            decodeCover(src, key.size, key.quality)
        }
        val started = System.nanoTime()
        repeat(2) {
            tracks.forEachIndexed { index, key ->
                assertNotNull(loader.load(key) {
                    tagReads++
                    inputs[index % inputs.size]
                })
            }
        }
        assertEquals(62, decodes)
        assertEquals(605, tagReads)
        println("Artwork pipeline: 605 track keys / 62 albums / 2 passes. $decodes decodes, $tagReads source reads, " +
            "${(System.nanoTime() - started) / 1_000_000} ms.")
    }
}
