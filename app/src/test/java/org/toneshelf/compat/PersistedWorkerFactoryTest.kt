package org.toneshelf.compat

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class PersistedWorkerFactoryTest {
    @Test
    fun mapsNamesStoredBeforeTheNamespaceChange() {
        for (worker in listOf("CloudTrackDownloadWorker", "JellyfinSyncWorker", "NavidromeSyncWorker", "ScrobbleFlushWorker", "SyncWorker")) {
            assertEquals(
                "org.toneshelf.data.worker.$worker",
                currentWorkerClassName("com.lostf1sh.pixelplayeross.data.worker.$worker"),
            )
        }
    }

    @Test
    fun leavesCurrentAndExternalWorkNamesIntact() {
        for (worker in listOf("org.toneshelf.data.worker.SyncWorker", "androidx.work.impl.workers.ConstraintTrackingWorker")) {
            assertEquals(worker, currentWorkerClassName(worker))
        }
    }
}
