package pixelplayer.desktop.update

import java.awt.Desktop
import java.nio.file.Path
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Entry points are called on the app's UI dispatcher. */
internal class UpdateController(
    private val scope: CoroutineScope,
    private val source: UpdateSource,
    private val currentVersion: String,
    private val launchInstaller: (Path) -> Unit = { Desktop.getDesktop().open(it.toFile()) },
) {
    private val status = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = status.asStateFlow()
    private val startupNotice = MutableStateFlow<UpdateRelease?>(null)
    val notice = startupNotice.asStateFlow()
    private var transfer: Job? = null
    private var downloaded: Path? = null

    fun check(atStartup: Boolean = false) {
        when (status.value) {
            UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> return
            else -> Unit
        }
        if (atStartup && status.value != UpdateState.Idle) return
        downloaded = null
        status.value = UpdateState.Checking
        scope.launch {
            try {
                val release = source.latest(currentVersion)
                status.value = release?.let { UpdateState.Available(it) } ?: UpdateState.Current
                if (atStartup) startupNotice.value = release
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status.value = if (atStartup) UpdateState.Idle else UpdateState.Failed(UpdateError.CHECK)
            }
        }
    }

    fun dismissNotice() {
        startupNotice.value = null
    }

    fun download() {
        val release = when (val current = status.value) {
            is UpdateState.Available -> current.release
            is UpdateState.Failed -> current.release
            else -> null
        } ?: return
        val asset = release.asset ?: return
        downloaded = null
        status.value = UpdateState.Downloading(release, 0, asset.size)
        transfer = scope.launch {
            try {
                val file = source.download(release) { received, total ->
                    status.value = UpdateState.Downloading(release, received, total)
                }
                ensureActive()
                downloaded = file
                status.value = UpdateState.Ready(release)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                val error = if (failure is UpdateSourceException && failure.reason == UpdateFailure.Integrity) {
                    UpdateError.VERIFY
                } else UpdateError.DOWNLOAD
                status.value = UpdateState.Failed(error, release)
            }
        }
    }

    fun cancelDownload() {
        val current = status.value as? UpdateState.Downloading ?: return
        val job = transfer ?: return
        job.cancel()
        scope.launch {
            job.join()
            if (status.value is UpdateState.Downloading) status.value = UpdateState.Available(current.release)
        }
    }

    fun install(onStarted: () -> Unit) {
        val release = when (val current = status.value) {
            is UpdateState.Ready -> current.release
            is UpdateState.Failed -> current.release.takeIf { current.error == UpdateError.INSTALL }
            else -> null
        } ?: return
        val file = downloaded ?: return
        status.value = UpdateState.Installing(release)
        scope.launch {
            var failure = UpdateError.VERIFY
            try {
                source.verify(release, file)
                failure = UpdateError.INSTALL
                withContext(Dispatchers.IO) { launchInstaller(file) }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status.value = UpdateState.Failed(failure, release)
                return@launch
            }
            onStarted()
        }
    }
}
