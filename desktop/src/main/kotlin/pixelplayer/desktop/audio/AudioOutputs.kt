package pixelplayer.desktop.audio

import com.sun.jna.Platform
import java.io.IOException
import java.util.Locale

enum class AudioOutputKind { Bluetooth, Headphones, Speakers, Display, Virtual, Other }

enum class ExclusiveOutputFailure { Busy, Disabled, UnsupportedFormat, Disconnected, Stalled, Other }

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
    val exclusiveRequested: Boolean = false,
    val exclusiveActive: Boolean? = null,
    val exclusiveFailure: ExclusiveOutputFailure? = null,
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
    fun open(id: String?, exclusive: Boolean): PcmOutput = open(id)
}

internal class AudioOutputException(
    message: String,
    val hresult: Int? = null,
    private val exclusiveFailureOverride: ExclusiveOutputFailure? = null,
) : IOException(message) {
    val exclusiveFailure: ExclusiveOutputFailure get() = exclusiveFailureOverride ?: when (hresult?.toUInt()) {
        0x8889000Au -> ExclusiveOutputFailure.Busy
        0x8889000Eu -> ExclusiveOutputFailure.Disabled
        0x88890008u -> ExclusiveOutputFailure.UnsupportedFormat
        0x88890004u -> ExclusiveOutputFailure.Disconnected
        else -> ExclusiveOutputFailure.Other
    }
}

// Linux port: named endpoints and exclusive mode are backed by WASAPI on Windows.
// Other systems currently use the Java Sound default. Expose modes the Linux backend can actually confirm.
internal object SystemAudioOutputs : AudioOutputProvider {
    override fun inventory(): AudioOutputInventory? = if (Platform.isWindows()) WindowsAudioOutputs.inventory() else null

    override fun open(id: String?): PcmOutput = open(id, false)

    override fun open(id: String?, exclusive: Boolean): PcmOutput {
        var failure: ExclusiveOutputFailure? = null
        val output = if (Platform.isWindows()) {
            try {
                if (exclusive) {
                    try {
                        return WindowsAudioOutputs.open(id, exclusive = true)
                    } catch (error: AudioOutputException) {
                        failure = error.exclusiveFailure
                    }
                }
                WindowsAudioOutputs.open(id)
            } catch (error: AudioOutputException) {
                if (id != null) throw error
                JavaSoundOutput()
            } catch (_: LinkageError) {
                if (id != null) throw AudioOutputException("Windows could not open the selected audio output")
                JavaSoundOutput()
            }
        } else JavaSoundOutput()
        val reason = failure ?: return output
        return object : PcmOutput by output {
            override val exclusiveFailure = reason
        }
    }
}
