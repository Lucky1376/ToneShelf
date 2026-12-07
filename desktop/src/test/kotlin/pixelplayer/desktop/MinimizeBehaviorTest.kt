package pixelplayer.desktop

import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals

class MinimizeBehaviorTest {
    @Test
    fun existingProfilesKeepWindowsTaskbarMinimize() {
        val saved = Json.decodeFromString<Preferences>("""{"appearance":{"animations":false}}""")
        assertEquals(MinimizeBehavior.TASKBAR, saved.appearance.minimizeBehavior)
    }

    @Test
    fun trayModePersistsInTheUserProfile() {
        val saved = Preferences(appearance = AppearanceSettings(minimizeBehavior = MinimizeBehavior.TRAY))
        val reloaded = Json.decodeFromString<Preferences>(Json.encodeToString(saved))
        assertEquals(MinimizeBehavior.TRAY, reloaded.appearance.normalized().minimizeBehavior)
    }
}
