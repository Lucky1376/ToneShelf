package pixelplayer.desktop.update

import com.sun.jna.Platform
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
import kotlinx.coroutines.runInterruptible

// Desktop.open rejects executables on Windows. Pass the verified file directly, without a shell.
internal fun windowsInstallerProcess(file: Path): ProcessBuilder {
    require(file.isAbsolute)
    val path = file.toString()
    return when {
        path.endsWith(".exe", ignoreCase = true) -> ProcessBuilder(path)
        path.endsWith(".msi", ignoreCase = true) -> {
            val windows = requireNotNull(System.getenv("SystemRoot"))
            ProcessBuilder(Path.of(windows, "System32", "msiexec.exe").toString(), "/i", path)
        }
        else -> throw IllegalArgumentException("Expected a Windows installer")
    }
}

/** Entry points are called on the app's UI dispatcher. */
internal class UpdateController(
    private val scope: CoroutineScope,
    private val source: UpdateSource,
    private val currentVersion: String,
    val linuxFormat: LinuxUpdateFormat? = null,
    val profile: Path? = null,
    windowsPortableZip: Boolean = false,
    private val openPath: (Path) -> Unit = { path ->
        if (Platform.isWindows()) Desktop.getDesktop().open(path.toFile()) else openUpdatePath(path)
    },
    private val launchInstaller: (Path) -> Unit = { windowsInstallerProcess(it).start() },
) {
    val portableArchive = windowsPortableZip || linuxFormat == LinuxUpdateFormat.ZIP
    val usesWindowsInstaller = linuxFormat == null && !windowsPortableZip
    private val status = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state = status.asStateFlow()
    private val startupNotice = MutableStateFlow<UpdateRelease?>(null)
    val notice = startupNotice.asStateFlow()
    private var transfer: Job? = null

    fun check(atStartup: Boolean = false) {
        when (status.value) {
            UpdateState.Checking, is UpdateState.Downloading, is UpdateState.Installing -> return
            else -> Unit
        }
        if (atStartup && status.value != UpdateState.Idle) return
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
        status.value = UpdateState.Downloading(release, 0, asset.size)
        transfer = scope.launch {
            try {
                val file = source.download(release) { received, total ->
                    status.value = UpdateState.Downloading(release, received, total)
                }
                ensureActive()
                status.value = UpdateState.Ready(release, file)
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

    fun install(onStarted: (ProcessBuilder?) -> Unit) {
        if (portableArchive) return
        val (release, file) = verifiedDownload() ?: return
        status.value = UpdateState.Installing(release)
        scope.launch {
            var failure = UpdateError.VERIFY
            val restart = try {
                source.verify(release, file)
                failure = UpdateError.INSTALL
                runInterruptible(Dispatchers.IO) {
                    when (linuxFormat) {
                        null -> {
                            launchInstaller(file)
                            null
                        }
                        LinuxUpdateFormat.APP_IMAGE -> prepareAppImageLaunch(file, requireNotNull(profile))
                        LinuxUpdateFormat.DEB, LinuxUpdateFormat.RPM -> {
                            openPath(file)
                            null
                        }
                        LinuxUpdateFormat.ZIP -> null
                    }
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                status.value = UpdateState.Failed(failure, release, file.takeIf { failure == UpdateError.INSTALL })
                if (failure == UpdateError.INSTALL && linuxFormat in listOf(LinuxUpdateFormat.DEB, LinuxUpdateFormat.RPM)) {
                    openFolder()
                }
                return@launch
            }
            if (linuxFormat == null || restart != null) onStarted(restart)
            else status.value = UpdateState.Ready(release, file)
        }
    }

    fun openFolder() {
        val (release, file) = verifiedDownload() ?: return
        val previous = status.value
        scope.launch {
            try {
                runInterruptible(Dispatchers.IO) { openPath(file.parent) }
                if (status.value == previous && previous is UpdateState.Failed && previous.error == UpdateError.OPEN_FOLDER) {
                    status.value = UpdateState.Ready(release, file)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (status.value == previous && (previous !is UpdateState.Failed || previous.error != UpdateError.INSTALL)) {
                    status.value = UpdateState.Failed(UpdateError.OPEN_FOLDER, release, file)
                }
            }
        }
    }

    private fun verifiedDownload(): Pair<UpdateRelease, Path>? = when (val current = status.value) {
        is UpdateState.Ready -> current.release to current.file
        is UpdateState.Failed -> if (current.release != null && current.file != null) current.release to current.file else null
        else -> null
    }
}
