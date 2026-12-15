package pixelplayer.desktop.platform

import com.sun.jna.Platform
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermissions
import org.junit.jupiter.api.io.TempDir
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull

class LinuxSecretTest {
    @TempDir
    lateinit var dir: Path

    @Test
    fun keepsLargeVkSessionsInSecretServiceAcrossReopen() {
        if (!Platform.isLinux() || System.getenv("TONESHELF_TEST_SECRET_SERVICE") != "1") return
        val path = dir.resolve("vk-cookies.dat")
        val session = "测试cookie🙂".repeat(1_500)
        LinuxLargeSecret(path).write("vk-cookies", session)
        val reopened = LinuxLargeSecret(path)
        assertEquals(session, reopened.read("vk-cookies"))
        reopened.write("vk-cookies", "other-session")
        assertEquals("other-session", LinuxLargeSecret(path).read("vk-cookies"))
        reopened.clear()
        assertNull(reopened.read("vk-cookies"))
        assertFalse(Files.exists(path))
    }

    @Test
    fun keepsEachProfileAndAddressSeparate() {
        if (!Platform.isLinux()) return
        val helper = dir.resolve("secret-tool")
        Files.writeString(helper, """
            #!/bin/sh
            slot="${'$'}{0%/*}/${'$'}{4:-${'$'}3}"
            case "${'$'}1" in
                store) [ "${'$'}#" = 4 ] && cat > "${'$'}slot" ;;
                lookup) [ -f "${'$'}slot" ] && cat "${'$'}slot" ;;
                clear) [ -f "${'$'}slot" ] && unlink "${'$'}slot" ;;
            esac
        """.trimIndent())
        Files.setPosixFilePermissions(helper, PosixFilePermissions.fromString("rwx------"))
        val path = dir.resolve("profile/credentials.dat")
        val stored: (String) -> Boolean = { Files.exists(dir.resolve(it)) }
        LinuxSecret(path, helper, stored).write("https://example.test", " fixture-密匙 ")
        val reopened = LinuxSecret(path, helper, stored)
        assertEquals(" fixture-密匙 ", reopened.read("https://example.test"))
        assertNull(reopened.read("https://other.test"))
        assertNull(LinuxSecret(dir.resolve("other/credentials.dat"), helper, stored).read("https://example.test"))
        assertFalse(Files.exists(path))
        reopened.clear()
        reopened.clear()
        assertNull(reopened.read("https://example.test"))
    }

    @Test
    fun dismissedUnlockPromptDoesNotTreatTheItemAsDeleted() {
        if (!Platform.isLinux()) return
        val helper = dir.resolve("secret-tool")
        Files.writeString(helper, "#!/bin/sh\nexit 1\n")
        Files.setPosixFilePermissions(helper, PosixFilePermissions.fromString("rwx------"))
        val store = LinuxSecret(dir.resolve("credentials.dat"), helper) { true }
        assertFailsWith<SecretStorageUnavailable> { store.read("https://example.test") }
        assertFailsWith<SecretStorageUnavailable> { store.clear() }
    }

    @Test
    fun reportsUnavailableStorageInsteadOfWritingToDisk() {
        if (!Platform.isLinux()) return
        val path = dir.resolve("credentials.dat")
        val store = LinuxSecret(path, dir.resolve("missing-secret-tool"))
        assertFailsWith<SecretStorageUnavailable> { store.write("https://example.test", "fixture-token") }
        assertFailsWith<SecretStorageUnavailable> { store.read("https://example.test") }
        assertFailsWith<SecretStorageUnavailable> { store.clear() }
        assertFalse(Files.exists(path))
    }
}
