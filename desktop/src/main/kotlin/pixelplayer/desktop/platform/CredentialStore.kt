package pixelplayer.desktop.platform

import com.sun.jna.Platform
import java.nio.file.Path

internal interface CredentialStore {
    fun read(address: String): String?
    fun write(address: String, token: String)
    fun clear()
}

internal fun credentialStore(path: Path): CredentialStore =
    if (Platform.isLinux()) LinuxSecret(path) else WindowsSecret(path)
