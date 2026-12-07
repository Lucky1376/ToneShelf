package pixelplayer.desktop.update

internal sealed interface UpdateState {
    data object Idle : UpdateState
    data object Checking : UpdateState
    data object Current : UpdateState
    data class Available(val release: UpdateRelease) : UpdateState
    data class Downloading(val release: UpdateRelease, val received: Long, val total: Long) : UpdateState
    data class Ready(val release: UpdateRelease) : UpdateState
    data class Installing(val release: UpdateRelease) : UpdateState
    data class Failed(val error: UpdateError, val release: UpdateRelease? = null) : UpdateState
}

internal enum class UpdateError { CHECK, DOWNLOAD, VERIFY, INSTALL }
