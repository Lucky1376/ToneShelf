package org.toneshelf.data.offline

import android.content.Context
import android.net.Uri
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import org.junit.Test
import org.junit.runner.RunWith
import org.toneshelf.data.preferences.M3uSyncPreferences
import java.io.File
import kotlin.io.path.createTempDirectory

@RunWith(AndroidJUnit4::class)
class OnlineDownloadFoldersTest {
    @Test
    fun lostGrantKeepsTheSelectedFolderAndRequestsNewAccess() = runBlocking {
        val app = ApplicationProvider.getApplicationContext<Context>()
        val storage = createTempDirectory(app.cacheDir.toPath(), "online-folders-").toFile()
        val storeJob = SupervisorJob()
        try {
            val store = PreferenceDataStoreFactory.create(scope = CoroutineScope(Dispatchers.IO + storeJob)) {
                File(storage, "online.preferences_pb")
            }
            val uri = Uri.parse("content://fixture.documents/tree/downloads")
            val downloads = OnlineDownloadFolders(app, store)
            val cloud = CloudDownloadExports(app, store, M3uSyncPreferences(store, Json))
            for (source in OnlineDownloadSource.entries) {
                val key = stringPreferencesKey("online_download_${source.name}_uri")
                store.edit { it[key] = uri.toString() }

                assertThat(cloud.isOnlineDownloadFolder(uri)).isTrue()
                val failure = runCatching {
                    downloads.writeIfSelected(source, "track.m4a", "audio/mp4") {
                        error("Bytes must not be written without a folder grant")
                    }
                }.exceptionOrNull()
                assertThat((failure as? OnlineDownloadFolderAccessException)?.folder).isEqualTo(uri)

                downloads.clear(source)
                assertThat(cloud.isOnlineDownloadFolder(uri)).isFalse()
                assertThat(downloads.requireWritableFolder(source)).isNull()
            }
        } finally {
            storeJob.cancelAndJoin()
            storage.deleteRecursively()
        }
        Unit
    }
}
