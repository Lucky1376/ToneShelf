package pixelplayer.desktop.audio

import com.sun.jna.Platform
import java.io.IOException

data class AudioOutputDevice(val id: String, val name: String)

data class AudioOutputSelection(
    val devices: List<AudioOutputDevice> = emptyList(),
    val defaultId: String? = null,
    val preferredId: String? = null,
    val activeId: String? = null,
) {
    val targetId: String? get() = preferredId?.takeIf { id -> devices.any { it.id == id } } ?: defaultId
}

internal data class AudioOutputInventory(val devices: List<AudioOutputDevice>, val defaultId: String?)

internal interface AudioOutputProvider {
    fun inventory(): AudioOutputInventory?
    fun open(id: String?): PcmOutput
}

internal class AudioOutputException(message: String) : IOException(message)

internal object SystemAudioOutputs : AudioOutputProvider {
    override fun inventory(): AudioOutputInventory? = if (Platform.isWindows()) WindowsAudioOutputs.inventory() else null

    override fun open(id: String?): PcmOutput {
        if (Platform.isWindows()) {
            try {
                return WindowsAudioOutputs.open(id)
            } catch (error: AudioOutputException) {
                if (id != null) throw error
            } catch (error: LinkageError) {
                if (id != null) throw AudioOutputException("Windows could not open the selected audio output")
            }
        }
        return JavaSoundOutput()
    }
}
