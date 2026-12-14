package pixelplayer.desktop.update

import java.nio.file.Path

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val release: UpdateRelease) : UpdateState
    data class Downloading(val release: UpdateRelease, val received: Long, val total: Long) : UpdateState
    data class Ready(val release: UpdateRelease, val file: Path) : UpdateState
    data class Installing(val release: UpdateRelease) : UpdateState
    data class Failed(val error: UpdateError, val release: UpdateRelease? = null, val file: Path? = null) : UpdateState
}

internal enum class UpdateError { CHECK, DOWNLOAD, VERIFY, INSTALL, OPEN_FOLDER }
