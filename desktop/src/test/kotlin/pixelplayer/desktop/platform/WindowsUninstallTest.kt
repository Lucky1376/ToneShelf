package pixelplayer.desktop.platform

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

class WindowsUninstallTest {
    private val firstCode = "{D53046CC-5BE1-425E-B55A-EF2A50958DE8}"
    private val secondCode = "{09071267-B2E9-48C0-ABB6-293339029BB0}"

    @Test
    fun targetsTheRegisteredProductAtTheLaunchersLocation() {
        withFixtures { first, second ->
            val installations = listOf(RegisteredInstall(firstCode, first), RegisteredInstall(secondCode, second))
            assertEquals(secondCode, productAt(second.resolve("."), installations))
            assertEquals(firstCode, productAt(first, installations))
        }
    }

    @Test
    fun refusesOtherPathsMalformedCodesAndAmbiguousMatches() {
        withFixtures { first, second ->
            assertNull(productAt(first, listOf(RegisteredInstall(firstCode, second))))
            assertNull(productAt(first, listOf(RegisteredInstall(" /x another-app", first))))
            assertNull(productAt(first, listOf(RegisteredInstall(firstCode, first), RegisteredInstall(secondCode, first))))
        }
    }

    private fun withFixtures(test: (Path, Path) -> Unit) {
        val first = createTempDirectory("toneshelf-installed-")
        val second = createTempDirectory("toneshelf-portable-")
        try {
            test(first, second)
        } finally {
            Files.deleteIfExists(second)
            Files.deleteIfExists(first)
        }
    }
}
