package pixelplayer.desktop.ui

import pixelplayer.desktop.library.Track
import java.awt.image.BufferedImage
import java.nio.file.Path
import javax.imageio.ImageIO
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class SongPosterTest {
    @Test fun posterOptionsChangeTheRenderedCardAndKeepTheSelectedText() {
        val song = Track("local", "Song", "Artist")
        val photo = BufferedImage(32, 32, BufferedImage.TYPE_INT_RGB).apply {
            for (x in 0..31) for (y in 0..31) setRGB(x, y, if (x < 20) 0x31B6FF else 0xff7b30)
        }
        val art = CardArt(photo, 200f)
        assertTrue(art.accent in 0f..50f)
        val small = PosterLook(shortSide = 720)
        fun render(look: PosterLook, text: List<String> = listOf("Огни города")) =
            assertNotNull(songPoster(song, art, text, CardFormat.STORY, false, look))
        val original = render(small)
        assertEquals(720, original.width)
        assertEquals(1280, original.height)
        val without = render(small.copy(quotes = false))
        val blank = render(small.copy(quotes = false), emptyList())
        fun pixels(image: BufferedImage) = image.getRGB(40, 740, 640, 380, null, 0, 640)
        assertFalse(pixels(original).contentEquals(pixels(without)))
        assertFalse(pixels(blank).contentEquals(pixels(without)))
        val large = render(small.copy(layout = CardLayout.ALBUM, scale = 1f, palette = CardPalette.DUO))
        assertNotEquals(original.getRGB(90, 280), large.getRGB(90, 280))
        assertNotEquals(original.getRGB(690, 1250), large.getRGB(690, 1250))
        assertFalse(pixels(original).contentEquals(pixels(render(small.copy(textScale = .65f)))))
        val square = assertNotNull(songPoster(song, art, emptyList(), CardFormat.SQUARE, false, small.copy(scale = 1f)))
        fun brightness(x: Int, y: Int) = java.awt.Color(square.getRGB(x, y)).let { it.red + it.green + it.blue }
        assertTrue(brightness(360, 10) > 570, "flower must not be cropped at the top")
        assertTrue((25..100).any { brightness(360, it) < 510 }, "petals must stand out on a light card")
    }

    @Test fun allRatiosExportThePreviewWithoutPrivateFileMetadata(@TempDir dir: Path) {
        val track = Track("private-file-path", "Полярное сияние ".repeat(9), "Осень, Весна, Зима".repeat(4))
        val cover = BufferedImage(10, 10, BufferedImage.TYPE_INT_RGB).apply {
            for (x in 0..9) for (y in 0..9) setRGB(x, y, 0x31B6FF)
        }
        for (format in CardFormat.entries) {
            val result = assertNotNull(songPoster(track, CardArt(cover, 210f), listOf("Огни города", "Снег и туман"), format, true))
            val path = dir.resolve("тест.png")
            saveSongPoster(result, path)
            val read = ImageIO.read(path.toFile())
            assertEquals(format.width, read.width)
            assertEquals(format.height, read.height)
            val x = if (format == CardFormat.STORY || format == CardFormat.WIDE) 540 else 178
            val y = if (format == CardFormat.STORY || format == CardFormat.WIDE) 320 else 178
            assertEquals(0x31B6FF, read.getRGB(x, y) and 0xffffff)
            assertEquals(result.getRGB(70, 600), read.getRGB(70, 600))
        }
        assertNotNull(songPoster(track, null, emptyList(), CardFormat.SQUARE, false))
        assertNull(songPoster(track, null, listOf("Очень длинная строка ".repeat(30)), CardFormat.POST, false))
    }
}
