package com.lostf1sh.pixelplayeross.data.offline

import android.content.Context
import android.content.SharedPreferences
import com.google.common.truth.Truth.assertThat
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Test

class NavidromeDownloadQueueTest {
    @Test
    fun twentyTracksCanRunAndTheNextWaitsForAFreeSlot() = runTest {
        val preferences = mockk<SharedPreferences>()
        every { preferences.getInt("parallelism", 1) } returns 20
        every { preferences.getInt("bitrate_kbps", 0) } returns 0
        val context = mockk<Context>()
        every { context.getSharedPreferences("navidrome_download_queue", Context.MODE_PRIVATE) } returns preferences
        val queue = NavidromeDownloadQueue(context)
        val releases = List(21) { CompletableDeferred<Unit>() }
        var started = 0

        releases.forEach { release ->
            launch {
                queue.run {
                    started++
                    release.await()
                }
            }
        }

        testScheduler.runCurrent()
        assertThat(started).isEqualTo(20)
        releases.first().complete(Unit)
        testScheduler.runCurrent()
        assertThat(started).isEqualTo(21)
        releases.forEach { it.complete(Unit) }
    }
}
