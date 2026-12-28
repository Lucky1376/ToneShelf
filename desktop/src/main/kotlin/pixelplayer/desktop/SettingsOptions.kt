package pixelplayer.desktop

import com.sun.jna.Platform
import kotlinx.serialization.Serializable
import pixelplayer.desktop.i18n.tr

@Serializable
data class AppearanceSettings(
    val albumColors: Boolean = true,
    val artworkShape: ArtworkShape = ArtworkShape.ROUNDED,
    val animations: Boolean = true,
    val wavySeek: Boolean = true,
    val fileInfo: Boolean = false,
    val playerAlignment: PlayerAlignment = PlayerAlignment.CENTER,
    val artworkCornerRadiusDp: Float = 28f,
    val artworkPetalCount: Int = 8,
    val dockHeightDp: Float = 80f,
    val playerHeightPercent: Float = 100f,
    val seekThicknessDp: Float = 8f,
    val artistAlbumCoverFallback: Boolean = false,
    val artworkQuality: ArtworkQuality = ArtworkQuality.BALANCED,
    val minimizeBehavior: MinimizeBehavior = MinimizeBehavior.TASKBAR,
    val customAccentRgb: Int? = null,
    val playerOnLeft: Boolean = false,
    val realWaveform: Boolean = false,
    val liveBackground: Boolean = true,
    val beatStrength: Float = .30f,
    val visualizer: Visualizer = Visualizer.OFF,
    val miniWidthDp: Float = 390f,
    val miniOpacity: Float = .96f,
    val miniHeightDp: Float = 74f,
    val miniExpandedHeightDp: Float = 220f,
    val miniPinned: Boolean = false,
    val scene: SceneSettings = SceneSettings(),
) {
    val activeCustomAccentRgb: Int? get() = customAccentRgb.takeUnless { albumColors }

    fun normalized(): AppearanceSettings = copy(
        artworkCornerRadiusDp = artworkCornerRadiusDp.bounded(artworkCornerRadii, Default.artworkCornerRadiusDp),
        artworkPetalCount = artworkPetalCount.coerceIn(artworkPetalCounts),
        dockHeightDp = dockHeightDp.bounded(dockHeights, 80f),
        playerHeightPercent = playerHeightPercent.bounded(playerHeights, Default.playerHeightPercent),
        seekThicknessDp = seekThicknessDp.bounded(seekThicknesses, Default.seekThicknessDp),
        customAccentRgb = customAccentRgb?.takeIf { it in 0x000000..0xFFFFFF },
        beatStrength = beatStrength.bounded(0f..1f, .30f),
        miniWidthDp = miniWidthDp.bounded(miniWidths, 390f),
        miniHeightDp = miniHeightDp.bounded(miniHeights, 74f),
        miniExpandedHeightDp = miniExpandedHeightDp.bounded(miniExpandedHeights, 220f),
        miniOpacity = miniOpacity.bounded(.45f..1f, .96f),
        scene = scene.normalized(),
    )

    companion object {
        // Keep constructor defaults for old profiles and backups, which omit unchanged fields.
        val Default = AppearanceSettings(
            artworkCornerRadiusDp = 50f, playerHeightPercent = 115f, seekThicknessDp = 5f,
            minimizeBehavior = MinimizeBehavior.TRAY, fileInfo = true,
        )

        val artworkCornerRadii = 0f..96f
        val artworkPetalCounts = 4..16
        val dockHeights = 64f..120f
        val playerHeights = 70f..145f
        val seekThicknesses = 3f..20f
        val miniWidths = 320f..960f
        val miniHeights = 64f..152f
        val miniExpandedHeights = 216f..460f
    }
}

private fun Float.bounded(range: ClosedFloatingPointRange<Float>, fallback: Float): Float =
    if (isFinite()) coerceIn(range.start, range.endInclusive) else fallback

@Serializable
enum class Visualizer { OFF, WAVES, BLOOM, RINGS, LIVE_COVER, RAYS, INK, ORBIT, STRINGS, ECHO, GLOW }

@Serializable
data class SceneSettings(
    val artworkScale: Float = 1f,
    val artworkAlignment: PlayerAlignment = PlayerAlignment.CENTER,
    val textLeft: Boolean = false,
    val intensity: Float = 1f,
    val brand: Boolean = true,
    val title: Boolean = true,
    val times: Boolean = true,
    val seekBar: Boolean = true,
    val hideControls: Boolean = false,
) {
    internal fun zoomed(wheel: Float) = copy(
        artworkScale = (artworkScale + if (wheel < 0f) .05f else -.05f).coerceIn(.55f, 1.15f)
    )

    fun normalized() = copy(
        artworkScale = artworkScale.bounded(.55f..1.15f, 1f),
        intensity = intensity.bounded(0f..1f, 1f),
    )
}

@Serializable
enum class LyricBackground { COVER, TINT, CUSTOM }

@Serializable
data class SearchShortcut(
    val code: Int = 'K'.code, val ctrl: Boolean = true, val alt: Boolean = false, val shift: Boolean = false,
) {
    val valid: Boolean get() = (ctrl || alt) &&
        (code in 'A'.code..'Z'.code || code in '0'.code..'9'.code || code in 112..122 || code == 32 && ctrl) &&
        !(alt && !ctrl && code == 115) &&
        !(ctrl && !shift && !alt && (code == 'F'.code || code == 'O'.code || code == 'M'.code && Platform.isLinux()))
    val label: String get() = buildString {
        if (ctrl) append("Ctrl+")
        if (alt) append("Alt+")
        if (shift) append("Shift+")
        append(java.awt.event.KeyEvent.getKeyText(code))
    }
}

@Serializable
data class DesktopSettings(
    val displayId: String? = null,
    val autoDisplay: Boolean = false,
    val lyricFont: Float = 27f,
    val lyricWidth: Float = 820f,
    val lyricHeight: Float = 108f,
    val lyricBackground: LyricBackground = LyricBackground.COVER,
    val lyricColor: Int = 0x303047,
    val lyricOpacity: Float = .78f,
    val lyricBlur: Float = 16f,
    val clickThrough: Boolean = false,
    val lyricX: Int? = null,
    val lyricY: Int? = null,
    val game: Boolean = false,
    val gameFps: Int = 60,
    val searchShortcut: SearchShortcut = SearchShortcut(),
    val globalSearch: Boolean = false,
) {
    fun normalized() = copy(
        lyricFont = lyricFont.bounded(16f..48f, 27f),
        lyricWidth = lyricWidth.bounded(lyricWidths, 820f),
        lyricHeight = lyricHeight.bounded(lyricHeights, 108f),
        lyricColor = lyricColor.takeIf { it in 0..0xFFFFFF } ?: 0x303047,
        lyricOpacity = lyricOpacity.bounded(0f..1f, .78f),
        lyricBlur = lyricBlur.bounded(0f..32f, 16f),
        gameFps = gameFps.coerceIn(15, 144),
        searchShortcut = searchShortcut.takeIf { it.valid } ?: SearchShortcut(),
        globalSearch = globalSearch && searchShortcut.valid,
    )

    companion object {
        val lyricWidths = 320f..1600f
        val lyricHeights = 60f..540f
    }
}

@Serializable
enum class ArtworkShape { ROUNDED, SQUARE, CIRCLE, BLOSSOM, SQUIRCLE, DIAMOND, CLOVER, STAR, CAPSULE }

@Serializable
data class ArtistHeroView(
    val shape: ArtworkShape = ArtworkShape.CIRCLE,
    val banner: Boolean = false,
)

@Serializable
enum class ArtworkQuality { ECONOMY, BALANCED, ORIGINAL }

@Serializable
enum class ArtistPhotoSource(val label: String) {
    DEEZER("Deezer"), WIKIMEDIA("Wikimedia Commons"),
}

@Serializable
enum class PlayerAlignment { TOP, CENTER, BOTTOM }

@Serializable
enum class MinimizeBehavior { TASKBAR, TRAY }

@Serializable
data class PlaybackSettings(
    val lyricsAutoScroll: Boolean = true,
    val lyricsSize: LyricsSize = LyricsSize.MEDIUM,
    val seekStepSeconds: Int = 5,
    val rememberPosition: Boolean = true,
    val lyricsFontSizeSp: Float = lyricsSize.sp.toFloat(),
    val lyricsAnchor: LyricsAnchor = LyricsAnchor.CENTER,
    val lyricsTextAlignment: LyricsTextAlignment = LyricsTextAlignment.LEFT,
    val lyricsView: LyricsView = LyricsView.SYNCED,
    val lyricsMotion: Boolean = true,
    val lyricsBlur: Boolean = false,
    val lyricsBlurStrength: Float = 1f,
    val lyricsDistanceBlur: Boolean = false,
    val lyricsSpinArtwork: Boolean = false,
    val lyricsBlurNearLines: Int = 2,
    val lyricsInactiveOpacity: Float = .6f,
) {
    fun normalized(): PlaybackSettings = copy(
        seekStepSeconds = seekStepSeconds.takeIf { it in seekSteps } ?: 5,
        lyricsFontSizeSp = if (lyricsFontSizeSp.isFinite()) {
            lyricsFontSizeSp.coerceIn(lyricsFontSizes.start, lyricsFontSizes.endInclusive)
        } else lyricsSize.sp.toFloat(),
        lyricsBlurStrength = if (lyricsBlurStrength.isFinite()) {
            lyricsBlurStrength.coerceIn(lyricsBlurAmounts.start, lyricsBlurAmounts.endInclusive)
        } else 1f,
        lyricsBlurNearLines = lyricsBlurNearLines.coerceIn(lyricsBlurNearLineRange),
        lyricsInactiveOpacity = lyricsInactiveOpacity.takeIf(Float::isFinite)?.coerceIn(lyricsOpacityRange) ?: .6f,
    )

    companion object {
        val seekSteps = listOf(5, 10, 15, 30)
        val lyricsFontSizes = 16f..42f
        val lyricsOpacityRange = .1f..1f
        val lyricsBlurAmounts = 0.1f..2f
        val lyricsBlurNearLineRange = 0..8
    }
}

@Serializable
enum class LyricsSize(val sp: Int) { SMALL(20), MEDIUM(29), LARGE(36) }

@Serializable
enum class LyricsAnchor { TOP, CENTER, BOTTOM }

@Serializable
enum class LyricsTextAlignment { LEFT, CENTER, RIGHT }

@Serializable
enum class LyricsView { SYNCED, PLAIN }

private fun windowsKeywords(vararg words: String) = if (Platform.isWindows()) words else emptyArray()

internal enum class SettingsSection(private val sourceTitle: String, private val sourceDescription: String, private vararg val keywords: String) {
    LANGUAGE("Язык", "Язык интерфейса и диалогов", "English", "Русский", "简体中文"),
    LIBRARY("Медиатека", "Папки с музыкой, серверы и обложки", "обновить", "сканирование", "Jellyfin", "Navidrome", "Subsonic", "Deezer", "фото исполнителей", "обложка альбома вместо фото"),
    OFFLINE("Скачанное и офлайн", "Загрузки, сохранённые плейлисты и место на диске", "скачать", "офлайн", "очередь"),
    APPEARANCE("Оформление", "Тема, форма обложки и анимация", "Мои стили", "Звуковая волна", "Визуализатор", "Живой фон", "Плавающий мини-плеер", "F11",
        "Быстрый поиск", "Сочетание клавиш", "Ctrl+K", "Второй экран", "Второй монитор", "Открывать при запуске музыки",
        "Текст поверх окон", "Плавающая строка", "Фон строки", "Высота окна", "Оставлять развёрнутым",
        *windowsKeywords("Пропускать нажатия"), "Непрозрачность фона", "Размытие обложки", "Игровой режим", "Снизить нагрузку", "FPS",
        "цвета альбома", "акцент", "свой цвет", "волнистая шкала", "информация о файле", "положение плеера", "радиус углов", "лепестки", "нижняя панель", "толщина шкалы", "сворачивание окна", "панель задач", "трей"),
    PLAYBACK("Воспроизведение", "Переходы между треками, перемотка и таймер сна", "кроссфейд", "позиция трека", "восстановить позицию"),
    EQUALIZER("Эквалайзер", "Пресеты, частоты и звуковые эффекты",
        *windowsKeywords("Звук по устройствам", "Отдельное звучание", "Устройство вывода", "Профили звука"),
        "бас", "громкость", "стерео", "рок", "джаз"),
    LYRICS("Тексты песен", "Размер текста, автопрокрутка и источники поиска", "поиск текстов", "синхронизация", "слова", "выравнивание", "анимация", "размытие", "Вращать диск в тексте", "вращение обложки", "spin artwork"),
    AI("Интеграция с ИИ", "Провайдер, промпты и настройки генерации", "OpenAI", "модель", "токен", "API"),
    ONLINE_SERVICES("Онлайн-сервисы", "Поиск, воспроизведение и загрузки", "Soulseek", "JioSaavn"),
    MUSIC_INTEGRATIONS("Интеграция с музыкальными сервисами", "VK Music, Яндекс Музыка и Chromium",
        "VK Music", "Яндекс Музыка", "Yandex Music", "Chromium"),
    BACKUP("Резервная копия", "Сохранение и восстановление данных", "импорт", "экспорт", "zip"),
    ABOUT("О приложении", "Версия, обновления и лицензия", BuildInfo.NAME, "GitHub", "версия", "обновления");

    val title: String get() = tr(sourceTitle)
    val description: String get() = tr(sourceDescription)

    fun matches(query: String): Boolean {
        val index = (listOf(title, description, sourceTitle, sourceDescription) + keywords + keywords.map { tr(it) })
            .joinToString(" ").lowercase().replace('ё', 'е')
        return query.lowercase().replace('ё', 'е').split(Regex("\\s+")).all(index::contains)
    }
}
