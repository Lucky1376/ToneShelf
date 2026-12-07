package pixelplayer.desktop.i18n

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.NativeLibrary
import com.sun.jna.ptr.IntByReference
import java.util.Locale
import javax.swing.JComponent
import kotlinx.serialization.Serializable

@Serializable
enum class AppLanguage {
    SYSTEM, ENGLISH, RUSSIAN, CHINESE_SIMPLIFIED;

    val label: String
        get() = when (this) {
            SYSTEM -> tr("Язык системы")
            ENGLISH -> "English"
            RUSSIAN -> "Русский"
            CHINESE_SIMPLIFIED -> "简体中文"
        }
}

private val systemLanguage by lazy { resolveSystemLanguage(windowsPreferredLocales()) }
private var activeLanguage by mutableStateOf<AppLanguage?>(null)

internal val currentLocale: Locale get() = when (activeLanguage ?: systemLanguage) {
    AppLanguage.RUSSIAN -> Locale.forLanguageTag("ru")
    AppLanguage.CHINESE_SIMPLIFIED -> Locale.SIMPLIFIED_CHINESE
    else -> Locale.ENGLISH
}

internal fun useAppLanguage(option: AppLanguage) {
    activeLanguage = if (option == AppLanguage.SYSTEM) systemLanguage else option
    JComponent.setDefaultLocale(currentLocale)
}

internal fun resolveSystemLanguage(languageTags: List<String>): AppLanguage {
    for (tag in languageTags) {
        val locale = Locale.forLanguageTag(tag)
        when (locale.language) {
            "en" -> return AppLanguage.ENGLISH
            "ru" -> return AppLanguage.RUSSIAN
            "zh" -> if (locale.script != "Hant" && locale.country !in setOf("TW", "HK", "MO")) {
                return AppLanguage.CHINESE_SIMPLIFIED
            }
        }
    }
    return AppLanguage.ENGLISH
}

internal fun windowsPreferredLocales(): List<String> {
    if (System.getProperty("os.name").startsWith("Windows", ignoreCase = true)) {
        runCatching {
            val getter = NativeLibrary.getInstance("kernel32").getFunction("GetUserPreferredUILanguages", Function.ALT_CONVENTION)
            val count = IntByReference()
            val size = IntByReference()
            check(getter.invokeInt(arrayOf(0x8, count, null, size)) != 0 && size.value in 2..16_384)
            Memory(size.value * 2L).use { buffer ->
                check(getter.invokeInt(arrayOf(0x8, count, buffer, size)) != 0)
                return buffer.getCharArray(0, size.value).concatToString().split('\u0000').filter(String::isNotEmpty)
            }
        }
    }
    return listOf(Locale.getDefault(Locale.Category.DISPLAY).toLanguageTag())
}

private val placeholders = Regex("\\{(\\d+)}")
private val catalog by lazy {
    checkNotNull(AppLanguage::class.java.getResourceAsStream("/i18n/strings.tsv")).bufferedReader(Charsets.UTF_8).useLines { lines ->
        lines.filter { it.isNotBlank() && !it.startsWith('#') }.associate { line ->
            val fields = line.split('\t', limit = 3)
            fields[0] to Pair(fields[1], fields[2])
        }
    }
}

internal fun tr(source: String, vararg args: Any?): String = localizedText(activeLanguage ?: systemLanguage, source, *args)

internal fun localizedText(language: AppLanguage, source: String, vararg args: Any?): String {
    val template = when (language) {
        AppLanguage.ENGLISH -> catalog[source]?.first
        AppLanguage.CHINESE_SIMPLIFIED -> catalog[source]?.second
        else -> null
    } ?: source
    return if (args.isEmpty()) template else placeholders.replace(template) { match ->
        val index = match.groupValues[1].toInt()
        if (index in args.indices) args[index]?.toString().orEmpty() else match.value
    }
}
