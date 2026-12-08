package pixelplayer.desktop.online

import kotlinx.serialization.Serializable
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.library.Track
import java.util.Locale

@Serializable
enum class AiProvider {
    OPENAI, COMPATIBLE;

    val label: String
        get() = when (this) {
            OPENAI -> "OpenAI"
            COMPATIBLE -> tr("Совместимый с OpenAI")
        }
}

@Serializable
data class AiConnection(val url: String = "", val model: String = "") {
    internal val configured get() = url.isNotBlank() && model.isNotBlank()
}

@Serializable
enum class PlaylistPrompt {
    BALANCED, DISCOVERY, FLOW, CUSTOM;

    internal val instruction get() = when (this) {
        BALANCED -> tr("Следуй запросу слушателя и избегай однообразной подборки.")
        DISCOVERY -> tr("Предлагай новые находки и разных исполнителей, если они подходят под запрос. Избегай нескольких треков с одного альбома.")
        FLOW -> tr("Подбирай соседние треки по жанру, эпохе и настроению, опираясь на метаданные. Делай переходы плавными.")
        CUSTOM -> ""
    }

    val label get() = when (this) {
        BALANCED -> tr("По запросу")
        DISCOVERY -> tr("Новые находки")
        FLOW -> tr("Плавные переходы")
        CUSTOM -> tr("Свой промпт")
    }
}

@Serializable
data class SavedPlaylistPrompt(val id: String, val name: String, val text: String)

internal val aiTimeoutRange = 15..600

@Serializable
data class AiSettings(
    val provider: AiProvider = AiProvider.OPENAI,
    val connections: Map<AiProvider, AiConnection> = emptyMap(),
    val economy: Boolean = false,
    val sampleSize: Int = 40,
    val extendedMetadata: Boolean = true,
    val includeLyrics: Boolean = true,
    val webSearch: Boolean = false,
    val maxOutputTokens: Int = 4096,
    val prompt: PlaylistPrompt = PlaylistPrompt.BALANCED,
    val systemPrompt: String = "",
    val customSampling: Boolean = false,
    val temperature: Float = 0.7f,
    val topP: Float = 0.95f,
    val presencePenalty: Float = 0f,
    val frequencyPenalty: Float = 0f,
    val requestTimeoutSeconds: Int = 120,
    val savedPrompts: List<SavedPlaylistPrompt> = emptyList(),
    val customPromptId: String? = null,
) {
    val connection get() = connections[provider] ?: AiConnection()
    internal val sendsLyrics get() = includeLyrics && !economy
    internal val selectedCustomPrompt get() = savedPrompts.firstOrNull { it.id == customPromptId }
    internal val promptText get() = if (prompt == PlaylistPrompt.CUSTOM) {
        selectedCustomPrompt?.text ?: systemPrompt
    } else {
        prompt.instruction
    }

    internal fun candidates(wish: String, catalog: List<Track>, dailyMix: List<Track>): List<Track> {
        if (!economy || catalog.size <= sampleSize) return catalog
        val words = Regex("[\\p{L}\\p{N}]+").findAll(wish.lowercase(Locale.ROOT))
            .map { it.value }.filter { it.length >= 3 || it.all(Char::isDigit) }.toSet()
        val preferred = dailyMix.mapTo(hashSetOf(), Track::path)
        val ranked = catalog.map { track ->
            val tags = listOf(track.title, track.artist, track.album, track.genre, track.composer, track.year)
                .joinToString(" ").lowercase(Locale.ROOT)
            track to (words.count(tags::contains) * 2 + if (track.path in preferred) 1 else 0)
        }.sortedByDescending { it.second }.map { it.first }
        return ranked.take(sampleSize)
    }

    internal fun normalized() = copy(
        sampleSize = sampleSize.coerceIn(20, 160),
        maxOutputTokens = maxOutputTokens.coerceIn(128, 8192),
        systemPrompt = systemPrompt.trim().take(4000),
        requestTimeoutSeconds = requestTimeoutSeconds.coerceIn(aiTimeoutRange),
        savedPrompts = savedPrompts.map { it.copy(name = it.name.trim().take(80), text = it.text.trim().take(4000)) },
        temperature = temperature.coerceIn(0f, 2f),
        topP = topP.coerceIn(0f, 1f),
        presencePenalty = presencePenalty.coerceIn(-2f, 2f),
        frequencyPenalty = frequencyPenalty.coerceIn(-2f, 2f),
    )
}
