package pixelplayer.desktop.platform

import java.nio.file.Files
import java.nio.file.Path
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull

class SingleInstanceTest {
    @Test
    fun `second launch sends its input to the owner without taking its lock`() = runBlocking<Unit> {
        val folder = Files.createTempDirectory("toneshelf-instance")
        val profile = folder.resolve("profile")
        val input = folder.resolve("Live performance — 演出.flac")
        try {
            val owner = assertIs<SingleInstance.Primary>(SingleInstance.open(profile, null, allowForeground = {}))
            owner.use {
                assertIs<SingleInstance.Activated>(SingleInstance.open(profile, input, allowForeground = {}))
                assertEquals(input, owner.receive())
                assertIs<SingleInstance.Activated>(SingleInstance.open(profile, null, allowForeground = {}))
                assertNull(owner.receive())
                assertIs<SingleInstance.Primary>(SingleInstance.open(folder.resolve("other"), null, allowForeground = {})).close()
            }
            assertIs<SingleInstance.Primary>(SingleInstance.open(profile, null, allowForeground = {})).close()
        } finally {
            Files.list(folder).use { files -> files.forEach(Files::deleteIfExists) }
            Files.delete(folder)
        }
    }

    private suspend fun SingleInstance.Primary.receive(): Path? = withTimeout(2_000) { activations.receive().input }
}
