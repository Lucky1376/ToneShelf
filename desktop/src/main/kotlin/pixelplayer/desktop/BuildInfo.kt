package pixelplayer.desktop

object BuildInfo {
    const val NAME = "ToneShelf"
    const val REPOSITORY = "https://github.com/Lucky1376/ToneShelf"

    val version: String by lazy {
        BuildInfo::class.java.getResourceAsStream("/branding/version.txt")
            ?.bufferedReader()?.use { it.readText().trim() } ?: "dev"
    }
}
