package pixelplayer.desktop

import java.nio.file.Files
import java.nio.file.Path
import java.sql.DriverManager
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ProfileLocationTest {
    @Test
    fun linuxProfileUsesOnlyAbsoluteXdgPaths() = withDataHome { home ->
        val custom = home.resolve("xdg")
        val standard = home.resolve(".local/share/toneshelf")
        assertEquals(custom.resolve("toneshelf"), linuxProfile(custom.toString(), home))
        assertEquals(standard, linuxProfile(null, home))
        assertEquals(standard, linuxProfile("", home))
        assertEquals(standard, linuxProfile("relative/path", home))
    }

    @Test
    fun importsSettingsAndCommittedWalWithoutMovingOriginalFiles() = withDataHome { home ->
        val old = Files.createDirectories(home.resolve("PixelPlayerOSS").resolve("Desktop"))
        val art = Files.createDirectories(old.resolve("artist-art"))
        Files.writeString(art.resolve("cover.png"), "saved cover")
        Files.writeString(old.resolve("preferences.json"), """{"volume":0.2}""")
        val downloads = Files.createDirectories(old.resolve("downloads"))
        Files.writeString(downloads.resolve("song.mp3"), "existing music")
        val database = old.resolve("library.sqlite")
        DriverManager.getConnection("jdbc:sqlite:$database").use { live ->
            live.createStatement().use { sql ->
                sql.execute("PRAGMA journal_mode = WAL")
                sql.execute("CREATE TABLE library (name TEXT NOT NULL)")
                sql.execute("INSERT INTO library VALUES ('track from WAL')")
            }
            assertTrue(Files.exists(old.resolve("library.sqlite-wal")))
            val new = defaultProfile(home)
            assertEquals(home.resolve("ToneShelf"), new)
            assertEquals("""{"volume":0.2}""", Files.readString(new.resolve("preferences.json")))
            assertEquals("saved cover", Files.readString(new.resolve("artist-art").resolve("cover.png")))
            DriverManager.getConnection("jdbc:sqlite:" + new.resolve("library.sqlite")).use { migrated ->
                migrated.createStatement().use { statement ->
                    statement.executeQuery("SELECT name FROM library").use { rows ->
                        assertTrue(rows.next())
                        assertEquals("track from WAL", rows.getString(1))
                    }
                }
            }
            assertFalse(Files.exists(new.resolve("downloads")))
            assertTrue(Files.exists(downloads.resolve("song.mp3")))
            assertTrue(Files.exists(database))
        }
    }

    @Test
    fun laterStartsNeverOverwriteTheToneShelfProfile() = withDataHome { home ->
        val target = Files.createDirectory(home.resolve("ToneShelf"))
        val old = Files.createDirectories(home.resolve("PixelPlayerOSS").resolve("Desktop"))
        Files.writeString(old.resolve("window.json"), "old")
        Files.writeString(target.resolve("window.json"), "new")
        assertEquals(target, defaultProfile(home))
        assertEquals("new", Files.readString(target.resolve("window.json")))
    }

    private fun withDataHome(test: (Path) -> Unit) {
        val home = Files.createTempDirectory("toneshelf-test-")
        try {
            test(home)
        } finally {
            Files.walk(home).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
            }
        }
    }
}
