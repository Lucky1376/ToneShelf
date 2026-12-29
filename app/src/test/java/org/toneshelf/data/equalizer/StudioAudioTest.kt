package org.toneshelf.data.equalizer

import com.google.common.truth.Truth.assertThat
import org.junit.jupiter.api.Test
import org.toneshelf.data.service.player.Waveform
import org.toneshelf.data.service.player.MomentLoop
import java.nio.ByteBuffer
import java.nio.ByteOrder
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.runCurrent
import org.toneshelf.data.preferences.EqualizerPreferencesRepository

class StudioAudioTest {
    @Test fun meterHonorsPositionEndiannessAndPresentationClock() {
        for (big in listOf(false, true)) {
            val pulse = PlaybackPulse()
            val samples = ByteBuffer.allocate(2 * 602).order(if (big) ByteOrder.BIG_ENDIAN else ByteOrder.LITTLE_ENDIAN)
            repeat(602) { samples.putShort(4_096) }
            samples.flip()
            samples.position(4)
            pulse.sample(samples, 500_000, 48000, 1, 2, false, big)
            assertThat(samples.position()).isEqualTo(4)
            pulse.present(499_999)
            assertThat(pulse.bass).isEqualTo(0f)
            pulse.present(500_000)
            assertThat(pulse.bass).isGreaterThan(.1f)
            pulse.reset()
            assertThat(PlaybackPulse.current()).isNull()
        }
    }

    @Test fun stereoSignalInRightChannelDrivesMotion() {
        val samples = ByteBuffer.allocate(4 * 600).order(ByteOrder.LITTLE_ENDIAN)
        repeat(600) { samples.putShort(4 * it + 2, 8192) }
        val pulse = PlaybackPulse()
        pulse.sample(samples, 0, 48000, 2, 2, false, false)
        pulse.present(0)
        assertThat(pulse.bass).isGreaterThan(.1f)
        assertThat(samples.position()).isEqualTo(0)
        pulse.reset()
        assertThat(pulse.bass).isEqualTo(0f)
    }

    @Test fun silenceAndInvalidFloatStayFinite() {
        val pulse = PlaybackPulse()
        val samples = ByteBuffer.allocate(600 * 4).order(ByteOrder.nativeOrder())
        samples.putFloat(0, Float.NaN)
        pulse.sample(samples, 0, 48_000, 1, 4, true, false)
        pulse.present(10_000)
        assertThat(pulse.treble).isEqualTo(0f)
        assertThat(pulse.bass).isEqualTo(0f)
        pulse.reset()
    }

    @Test fun peaksUseBothChannelsAndRespectDurationAndOffset() {
        val pcm = ByteBuffer.allocate(20).order(ByteOrder.LITTLE_ENDIAN)
        pcm.putShort(6, Short.MIN_VALUE)
        pcm.putShort(12, 16384)
        val bins = FloatArray(4)
        val energy = DoubleArray(4)
        val counts = IntArray(4)
        Waveform.accumulate(pcm, 4, 16, false, 4, 2, 0, 1_000_000, bins, energy, counts)
        assertThat(bins.toList()).containsExactly(1f, 0f, .5f, 0f).inOrder()
        val envelope = checkNotNull(Waveform.envelope(bins, energy, counts))
        assertThat(envelope[0].toInt() and 255).isEqualTo(255)
        assertThat(envelope[1].toInt()).isEqualTo(0)
        assertThat(envelope[2].toInt() and 255).isEqualTo(128)
        assertThat(Waveform.envelope(floatArrayOf(0f), doubleArrayOf(0.0), intArrayOf(1))).isNull()
        assertThat(pcm.position()).isEqualTo(0)
    }

    @Test fun floatingPcmUsesOnlyTheValidRangeAndKeepsTheDecoderPosition() {
        val data = ByteBuffer.allocateDirect(24).order(ByteOrder.nativeOrder())
        data.putFloat(0, 20f).putFloat(4, -1f).putFloat(8, Float.NaN)
            .putFloat(12, -.5f).putFloat(16, 0f).putFloat(20, 1f)
        data.position(4)
        val bins = FloatArray(2)
        val energy = DoubleArray(2)
        val counts = IntArray(2)
        Waveform.accumulate(data, 4, 16, true, 2, 2, 0, 1_000_000, bins, energy, counts)
        assertThat(data.position()).isEqualTo(4)
        assertThat(bins.toList()).containsExactly(1f, .5f).inOrder()
        assertThat(counts.toList()).containsExactly(2, 2).inOrder()
    }

    @Test fun partialWaveformUsesOnlyDecodedSamplesAndCannotChangeAfterDelivery() {
        val bins = FloatArray(4)
        val energy = DoubleArray(4)
        val counts = IntArray(4)
        val pcm = ByteBuffer.allocate(4).order(ByteOrder.nativeOrder())
        pcm.putShort(0, 4096)
        pcm.putShort(2, 8192)
        Waveform.accumulate(pcm, 0, 4, false, 4, 1, 0, 1_000_000, bins, energy, counts)
        val preview = checkNotNull(Waveform.envelope(bins, energy, counts))
        Waveform.accumulate(pcm, 0, 4, false, 4, 1, 500_000, 1_000_000, bins, energy, counts)
        val complete = checkNotNull(Waveform.envelope(bins, energy, counts))
        assertThat(preview.map { it.toInt() and 255 }).containsExactly(128, 255, 0, 0).inOrder()
        assertThat(complete.map { it.toInt() and 255 }).containsExactly(128, 255, 128, 255).inOrder()
    }

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    @Test fun outputProfilesOnlyChangeBandsAndRestoreTheBase() = runTest {
        val preferences = mockk<EqualizerPreferencesRepository>()
        every { preferences.outputPresets } returns flowOf(mapOf(
            SoundOutput.Bluetooth to EqualizerPreset.ROCK.name, SoundOutput.Wired to "my-profile"
        ))
        every { preferences.customPresetsFlow } returns flowOf(listOf(
            EqualizerPreset("my-profile", "Custom", listOf(-3, 0, 3), true)
        ))
        val manager = EqualizerManager(preferences, backgroundScope)
        manager.setEnabled(true)
        manager.applyPreset(EqualizerPreset.POP)
        manager.setLoudnessEnhancerStrength(125)
        runCurrent()
        val base = manager.settings.value
        assertThat(manager.playbackSettings.value).isEqualTo(base)
        manager.output.value = SoundOutput.Bluetooth
        runCurrent()
        assertThat(manager.playbackSettings.value).isEqualTo(base.copy(bandLevelsDb = EqualizerPreset.ROCK.bandLevels))
        manager.output.value = SoundOutput.Wired
        runCurrent()
        assertThat(manager.playbackSettings.value).isEqualTo(base.copy(bandLevelsDb = listOf(-3, 0, 3) + List(7) { 0 }))
        manager.output.value = SoundOutput.Speaker
        runCurrent()
        assertThat(manager.playbackSettings.value).isEqualTo(base)
    }

    @Test fun loopPollsCloseToBoundaryAndAdaptsToPlaybackRate() {
        val range = MomentLoop("local", 200, 2000)
        assertThat(range.untilSeek(1000, 1f)).isEqualTo(400L)
        assertThat(range.untilSeek(1800, 2f)).isEqualTo(100L)
        assertThat(range.untilSeek(2200, 1f)).isEqualTo(8L)
    }
}
