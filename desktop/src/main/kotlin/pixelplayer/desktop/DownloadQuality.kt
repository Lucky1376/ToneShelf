package pixelplayer.desktop

import kotlinx.serialization.Serializable

@Serializable
enum class DownloadQuality(val bitrateKbps: Int?) {
    ORIGINAL(null),
    MP3_192(192),
    MP3_128(128),
}
