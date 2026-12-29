package pixelplayer.desktop.platform

import java.io.ByteArrayInputStream
import java.nio.file.Files
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import javax.sound.sampled.AudioFileFormat
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioInputStream
import javax.sound.sampled.AudioSystem
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import pixelplayer.desktop.PlayerModel
import pixelplayer.desktop.Preferences
import pixelplayer.desktop.PreferencesStore
import pixelplayer.desktop.library.MusicLibrary
import kotlin.test.Test
import kotlin.test.assertContains
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class LinuxMediaSessionTest {
    @Test
    fun `standard D-Bus clients can read properties and control the model`() = runBlocking {
        if (System.getenv("DBUS_SESSION_BUS_ADDRESS") == null ||
            !System.getProperty("os.name").equals("Linux", ignoreCase = true)
        ) return@runBlocking

        val profile = Files.createTempDirectory("toneshelf-mpris-test")
        try {
            val music = Files.createDirectory(profile.resolve("music"))
            val track = music.resolve("Example.wav")
            val format = AudioFormat(8000.0f, 16, 1, true, false)
            AudioInputStream(ByteArrayInputStream(ByteArray(32_000)), format, 16_000).use {
                AudioSystem.write(it, AudioFileFormat.Type.WAVE, track.toFile())
            }
            val nextTrack = Files.copy(track, music.resolve("Next.wav"))
            MusicLibrary(profile).use { it.scan(music) }
            PreferencesStore(profile.resolve("preferences.json")).write(
                Preferences(track = track.toString(), queue = listOf(nextTrack.toString()))
            )

            PlayerModel(profile).use { model ->
                withTimeout(5_000) { model.startupReady.first { it } }
                val raised = AtomicBoolean(false)
                LinuxMediaSession(model, raise = { raised.set(true) }, quit = {}).use {
                    val destination = "org.mpris.MediaPlayer2.toneshelf.instance${ProcessHandle.current().pid()}"
                    val mediaPath = "/org/mpris/MediaPlayer2"
                    val player = "org.mpris.MediaPlayer2.Player"
                    val properties = "org.freedesktop.DBus.Properties"
                    fun call(method: String, vararg args: String): Pair<Int, String> {
                        val process = ProcessBuilder(
                            "gdbus", "call", "--session", "--timeout", "2", "--dest", destination,
                            "--object-path", mediaPath, "--method", method, *args,
                        ).redirectErrorStream(true).start()
                        assertTrue(process.waitFor(4, TimeUnit.SECONDS))
                        return process.exitValue() to process.inputStream.bufferedReader().use { it.readText() }
                    }

                    withTimeout(5_000) {
                        while (call("org.freedesktop.DBus.Peer.Ping").first != 0) delay(50)
                    }
                    val (getExit, getOutput) = call("$properties.GetAll", player)
                    assertEquals(0, getExit, getOutput)
                    assertContains(call("$properties.Get", "org.mpris.MediaPlayer2", "DesktopEntry").second, "<'toneshelf-ToneShelf'>")
                    assertContains(getOutput, "'PlaybackStatus': <'Paused'>")
                    assertContains(getOutput, "'xesam:title': <'Example'>")
                    assertContains(getOutput, "'mpris:length': <int64 2000000>")
                    val (metadataExit, metadata) = call("$properties.Get", player, "Metadata")
                    assertEquals(0, metadataExit, metadata)
                    assertContains(metadata, "'xesam:title': <'Example'>")
                    assertContains(metadata, "'mpris:length': <int64 2000000>")
                    assertContains(call("$properties.Get", "org.mpris.MediaPlayer2", "SupportedUriSchemes").second, "<@as []>")

                    val (setExit, setOutput) = call("$properties.Set", player, "Volume", "<0.25>")
                    assertEquals(0, setExit, setOutput)
                    withTimeout(5_000) { model.state.first { it.volume == 0.25f } }
                    assertContains(call("$properties.Get", player, "Volume").second, "<0.25>")

                    val (raiseExit, raiseOutput) = call("org.mpris.MediaPlayer2.Raise")
                    assertEquals(0, raiseExit, raiseOutput)
                    withTimeout(5_000) { while (!raised.get()) delay(10) }

                    val (seekExit, seekOutput) = call("$player.Seek", "750000")
                    assertEquals(0, seekExit, seekOutput)
                    withTimeout(5_000) { model.state.first { it.audio.positionMs == 750L } }
                    assertContains(call("$properties.Get", player, "Position").second, "<int64 750000>")

                    fun switchTrack(command: String) {
                        val (exit, output) = call("$player.$command")
                        assertEquals(0, exit, output)
                    }

                    switchTrack("Next")
                    withTimeout(5_000) { model.state.first { it.current?.path == nextTrack.toString() } }
                    assertContains(call("$properties.Get", player, "Metadata").second, "'xesam:title': <'Next'>")
                    assertContains(call("$properties.Get", player, "PlaybackStatus").second, "<'Paused'>")

                    val (stopExit, stopOutput) = call("$player.Stop")
                    assertEquals(0, stopExit, stopOutput)
                    withTimeout(5_000) { model.state.first { it.audio.positionMs == 0L && it.audio.source == null } }
                    assertContains(call("$properties.Get", player, "PlaybackStatus").second, "<'Stopped'>")

                    switchTrack("Previous")
                    withTimeout(5_000) { model.state.first { it.current?.path == track.toString() } }
                    assertContains(call("$properties.Get", player, "PlaybackStatus").second, "<'Stopped'>")
                }
            }
        } finally {
            profile.toFile().deleteRecursively()
        }
    }
}
