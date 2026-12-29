package org.toneshelf.compat

import android.content.Context
import androidx.work.ListenableWorker
import androidx.work.WorkerFactory
import androidx.work.WorkerParameters

private const val LegacyWorkerPrefix = "com.lostf1sh.pixelplayeross.data.worker."
private const val WorkerPrefix = "org.toneshelf.data.worker."

internal fun currentWorkerClassName(className: String): String =
    if (className.startsWith(LegacyWorkerPrefix)) WorkerPrefix + className.removePrefix(LegacyWorkerPrefix)
    else className

/** WorkManager calls the app's factory with the class names stored by previous releases. */
internal class PersistedWorkerFactory(private val delegate: WorkerFactory) : WorkerFactory() {
    override fun createWorker(
        appContext: Context,
        workerClassName: String,
        workerParameters: WorkerParameters,
    ): ListenableWorker? =
        delegate.createWorker(appContext, currentWorkerClassName(workerClassName), workerParameters)
}
