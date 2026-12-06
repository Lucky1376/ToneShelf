package pixelplayer.desktop.library

import java.nio.file.Files
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals

class LibraryProfileUpgradeTest {
    @Test
    fun upgradesVersionTwoAndIncludesCustomPortraitInBackup() {
        val directory = Files.createTempDirectory("pixelplayer-artists-")
        try {
            val older = directory.resolve("old")
            MusicLibrary(older).use { it.recordListening("known-song", 1_000, true) }
            DriverManager.getConnection("jdbc:sqlite:" + older.resolve("library.sqlite")).use { database ->
                database.createStatement().use { sql ->
                    sql.execute("DROP TABLE artist_artwork")
                    sql.execute("PRAGMA user_version=2")
                }
            }
            val backup = directory.resolve("copy.sqlite")
            val bytes = byteArrayOf(1, 2, 3)
            MusicLibrary(older).use {
                assertEquals(1_000L, it.listeningStats().single().listenedMs)
                it.setArtistArtwork("artist", bytes)
                it.backup(backup)
            }
            MusicLibrary(directory.resolve("restored")).use {
                it.restore(backup)
                assertContentEquals(bytes, it.manualArtistArtwork("artist"))
            }
        } finally {
            Files.walk(directory).use { paths -> paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists) }
        }
    }
}
