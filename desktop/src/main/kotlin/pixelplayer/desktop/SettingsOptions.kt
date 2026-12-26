package pixelplayer.desktop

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
) {
    val activeCustomAccentRgb: Int? get() = customAccentRgb.takeUnless { albumColors }

    fun normalized(): AppearanceSettings = copy(
        artworkCornerRadiusDp = artworkCornerRadiusDp.bounded(artworkCornerRadii, Default.artworkCornerRadiusDp),
        artworkPetalCount = artworkPetalCount.coerceIn(artworkPetalCounts),
        dockHeightDp = dockHeightDp.bounded(dockHeights, 80f),
        playerHeightPercent = playerHeightPercent.bounded(playerHeights, Default.playerHeightPercent),
        seekThicknessDp = seekThicknessDp.bounded(seekThicknesses, Default.seekThicknessDp),
        customAccentRgb = customAccentRgb?.takeIf { it in 0x000000..0xFFFFFF },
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
    }
}

private fun Float.bounded(range: ClosedFloatingPointRange<Float>, fallback: Float): Float =
    if (isFinite()) coerceIn(range.start, range.endInclusive) else fallback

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

internal enum class SettingsSection(private val sourceTitle: String, private val sourceDescription: String, private vararg val keywords: String) {
    LANGUAGE("Язык", "Язык интерфейса и диалогов", "English", "Русский", "简体中文"),
    LIBRARY("Медиатека", "Папки с музыкой, серверы и обложки", "обновить", "сканирование", "Jellyfin", "Navidrome", "Subsonic", "Deezer", "фото исполнителей", "обложка альбома вместо фото"),
    OFFLINE("Скачанное и офлайн", "Загрузки, сохранённые плейлисты и место на диске", "скачать", "офлайн", "очередь"),
    APPEARANCE("Оформление", "Тема, форма обложки и анимация", "цвета альбома", "акцент", "свой цвет", "волнистая шкала", "информация о файле", "положение плеера", "радиус углов", "лепестки", "нижняя панель", "толщина шкалы", "сворачивание окна", "панель задач", "трей"),
    PLAYBACK("Воспроизведение", "Переходы между треками, перемотка и таймер сна", "кроссфейд", "позиция трека", "восстановить позицию"),
    EQUALIZER("Эквалайзер", "Пресеты, частоты и звуковые эффекты", "бас", "громкость", "стерео", "рок", "джаз"),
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
