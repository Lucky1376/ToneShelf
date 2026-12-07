package pixelplayer.desktop.audio

import kotlin.test.Test
import kotlin.test.assertEquals

class AudioOutputDeviceKindTest {
    @Test
    fun usesTheReportedDeviceTypeWithoutDependingOnLocalizedNames() {
        assertEquals(AudioOutputKind.Headphones, audioOutputKind("Personal audio", 3, null))
        assertEquals(AudioOutputKind.Display, audioOutputKind("Mi Monitor", 9, null))
        assertEquals(AudioOutputKind.Speakers, audioOutputKind("Built-in audio", 1, null))
    }

    @Test
    fun bluetoothAndVirtualDriversOverrideTheGenericEndpointForm() {
        assertEquals(AudioOutputKind.Bluetooth, audioOutputKind("FreeBuds Pro 4", 3, "BTHENUM"))
        assertEquals(AudioOutputKind.Bluetooth, audioOutputKind("Headphones (Bluetooth Audio)", 3, null))
        assertEquals(AudioOutputKind.Virtual, audioOutputKind("CABLE In 16ch (VB-Audio Virtual Cable)", 1, null))
        assertEquals(AudioOutputKind.Other, audioOutputKind("OEM device", null, null))
    }
}
