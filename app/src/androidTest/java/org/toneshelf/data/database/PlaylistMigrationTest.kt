package org.toneshelf.data.database

import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.google.common.truth.Truth.assertThat
import java.io.IOException
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PlaylistMigrationTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(
        instrumentation = InstrumentationRegistry.getInstrumentation(),
        databaseClass = PixelPlayerDatabase::class.java,
    )

    @Test
    @Throws(IOException::class)
    fun migrationFromFiveToSixPreservesRowsAndAllowsRepeatedSongs() {
        migrationHelper.createDatabase(DATABASE_NAME, 5).apply {
            execSQL(
                "INSERT INTO playlist_songs (playlist_id, song_id, sort_order) VALUES " +
                    "('playlist-1', 'intro', 0), " +
                    "('playlist-1', 'chorus', 1), " +
                    "('playlist-1', 'outro', 2)"
            )
            close()
        }

        migrationHelper.runMigrationsAndValidate(
            name = DATABASE_NAME,
            version = 6,
            validateDroppedTables = true,
            MIGRATION_5_6,
        ).use { database ->
            database.execSQL(
                "INSERT INTO playlist_songs (playlist_id, song_id, sort_order) " +
                    "VALUES ('playlist-1', 'chorus', 3)"
            )

            assertThat(database.playlistSongIds("playlist-1"))
                .containsExactly("intro", "chorus", "outro", "chorus")
                .inOrder()
        }
    }

    @Test
    fun sixToSevenPreservesExistingBookmarksAndAddsOptionalEnd() {
        migrationHelper.createDatabase(DATABASE_NAME, 6).use { db ->
            db.execSQL("""INSERT INTO audio_bookmarks
                (id, song_id, song_title, artist_name, title, timestamp_ms, created_time)
                VALUES (5, '7', 'Sample', 'Artist', 'Intro', 3200, 100000)""")
        }
        migrationHelper.runMigrationsAndValidate(DATABASE_NAME, 7, true, MIGRATION_6_7).use { db ->
            db.query("SELECT title, timestamp_ms, end_ms FROM audio_bookmarks WHERE id=5").use { row ->
                assertThat(row.moveToFirst()).isTrue()
                assertThat(row.getString(0)).isEqualTo("Intro")
                assertThat(row.getLong(1)).isEqualTo(3200L)
                assertThat(row.isNull(2)).isTrue()
            }
            db.execSQL("UPDATE audio_bookmarks SET end_ms=4300 WHERE id=5")
        }
    }

    @Test
    fun sevenToEightPreservesFavoriteDatesAndExistingLists() {
        migrationHelper.createDatabase(DATABASE_NAME, 7).apply {
            execSQL("INSERT INTO favorites(songId, isFavorite, timestamp) VALUES (41,1,6789)")
            execSQL("INSERT INTO playlist_songs(playlist_id, song_id, sort_order) VALUES ('old','41',0)")
            close()
        }
        migrationHelper.runMigrationsAndValidate(DATABASE_NAME, 8, true, MIGRATION_7_8).use { db ->
            db.query("SELECT timestamp, manualRank FROM favorites WHERE songId = 41").use {
                assertThat(it.moveToFirst()).isTrue()
                assertThat(it.getLong(0)).isEqualTo(6789L)
                assertThat(it.isNull(1)).isTrue()
            }
            assertThat(db.playlistSongIds("old")).containsExactly("41")
            db.query("SELECT id FROM visible_songs").use { assertThat(it.count).isEqualTo(0) }
        }
    }

    @Test
    fun sevenToNineKeepsFavoritesAcrossBothMigrations() {
        migrationHelper.createDatabase(DATABASE_NAME, 7).use { db ->
            db.execSQL("INSERT INTO favorites(songId, isFavorite, timestamp) VALUES (41,1,6789)")
        }
        migrationHelper.runMigrationsAndValidate(DATABASE_NAME, 9, true, MIGRATION_7_8, MIGRATION_8_9).use { db ->
            db.query("SELECT timestamp FROM favorites WHERE songId = 41").use {
                assertThat(it.moveToFirst()).isTrue()
                assertThat(it.getLong(0)).isEqualTo(6789L)
            }
            db.query("SELECT id FROM visible_songs").use { assertThat(it.count).isEqualTo(0) }
        }
    }

    private fun SupportSQLiteDatabase.playlistSongIds(playlistId: String): List<String> {
        return query(
            "SELECT song_id FROM playlist_songs WHERE playlist_id = ? ORDER BY sort_order",
            arrayOf(playlistId),
        ).use { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.getString(0))
            }
        }
    }

    private companion object {
        const val DATABASE_NAME = "playlist-migration-test"
    }
}
