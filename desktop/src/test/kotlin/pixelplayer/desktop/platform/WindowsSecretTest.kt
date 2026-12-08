package pixelplayer.desktop.platform

import com.sun.jna.Platform
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull

class WindowsSecretTest {
    @Test
    fun storesAnEncryptedTokenForOneAddress() {
        if (!Platform.isWindows()) return
        val dir = Files.createTempDirectory("toneshelf-dpapi-")
        val path = dir.resolve("token.dat")
        try {
            val first = WindowsSecret(path)
            first.write("https://example.test/v1", "fixture-token")
            assertFalse(Files.readAllBytes(path).decodeToString().contains("fixture-token"))
            val reopened = WindowsSecret(path)
            assertEquals("fixture-token", reopened.read("https://example.test/v1"))
            assertNull(reopened.read("https://other.test/v1"))
        } finally {
            Files.deleteIfExists(path)
            Files.deleteIfExists(dir)
        }
    }
}
