package pixelplayer.desktop.audio

import com.sun.jna.Platform
import java.io.IOException
import java.util.Locale

enum class AudioOutputKind { Bluetooth, Headphones, Speakers, Display, Virtual, Other }

data class AudioOutputDevice(val id: String, val name: String, val kind: AudioOutputKind = AudioOutputKind.Other)

internal fun audioOutputKind(name: String, formFactor: Int?, enumerator: String?): AudioOutputKind {
    val label = name.lowercase(Locale.ROOT)
    return when {
        enumerator?.startsWith("BTH", ignoreCase = true) == true ||
            listOf("bluetooth", "freebuds", "airpods", "a2dp").any(label::contains) -> AudioOutputKind.Bluetooth
        listOf("virtual", "vb-audio", "voicemeeter").any(label::contains) -> AudioOutputKind.Virtual
        formFactor == 3 || formFactor == 5 -> AudioOutputKind.Headphones
        formFactor == 9 -> AudioOutputKind.Display
        formFactor == 1 -> AudioOutputKind.Speakers
        else -> AudioOutputKind.Other
    }
}

data class AudioOutputSelection(
    val devices: List<AudioOutputDevice> = emptyList(),
    val defaultId: String? = null,
    val preferredId: String? = null,
    val activeId: String? = null,
) {
    val targetId: String? get() = preferredId?.takeIf { id -> devices.any { it.id == id } } ?: defaultId
}

internal data class AudioOutputInventory(val devices: List<AudioOutputDevice>, val defaultId: String?)

@kotlinx.serialization.Serializable
internal data class DeviceSound(val volume: Float, val effects: AudioEffectsSettings = AudioEffectsSettings()) {
    fun normalized() = DeviceSound(if (volume.isFinite()) volume.coerceIn(0f, 1f) else 0f, effects.normalized())
}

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
