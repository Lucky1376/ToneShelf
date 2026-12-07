package pixelplayer.desktop.i18n

import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import pixelplayer.desktop.Preferences
import pixelplayer.desktop.PreferencesStore

class AppLanguageTest {
    @Test
    fun `system mode reads ordered language preferences and falls back to English`() {
        assertEquals(AppLanguage.RUSSIAN, resolveSystemLanguage(listOf("ru-RU", "en-US")))
        assertEquals(AppLanguage.CHINESE_SIMPLIFIED, resolveSystemLanguage(listOf("fr-FR", "zh-Hans-CN", "en")))
        assertEquals(AppLanguage.ENGLISH, resolveSystemLanguage(listOf("zh-Hant-HK", "de-DE")))
        assertTrue(windowsPreferredLocales().isNotEmpty())
    }

    @Test
    fun `catalog formats localized templates without changing filenames`() {
        assertEquals("Settings", localizedText(AppLanguage.ENGLISH, "Настройки"))
        assertEquals("Настройки", localizedText(AppLanguage.RUSSIAN, "Настройки"))
        assertEquals("设置", localizedText(AppLanguage.CHINESE_SIMPLIFIED, "Настройки"))
        assertEquals("替换“Трек {1}.flac”？", localizedText(AppLanguage.CHINESE_SIMPLIFIED, "Заменить файл «{0}»?", "Трек {1}.flac"))
        assertEquals("Replace “Трек.flac”?", localizedText(AppLanguage.ENGLISH, "Заменить файл «{0}»?", "Трек.flac"))
    }

    @Test
    fun `old profiles use System while a saved language survives a restart`() {
        val directory = Files.createTempDirectory("toneshelf-language")
        val file = directory.resolve("preferences.json")
        try {
            val store = PreferencesStore(file)
            assertEquals(AppLanguage.SYSTEM, store.decode("""{"volume":0.5}""").language)
            store.write(Preferences(language = AppLanguage.CHINESE_SIMPLIFIED))
            assertEquals(AppLanguage.CHINESE_SIMPLIFIED, PreferencesStore(file).read().language)
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(directory)
        }
    }
}
