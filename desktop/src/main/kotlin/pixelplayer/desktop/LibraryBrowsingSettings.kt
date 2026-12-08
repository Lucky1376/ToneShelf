package pixelplayer.desktop

import kotlinx.serialization.Serializable

@Serializable
data class LibraryBrowsingSettings(
    val sections: Map<String, LibrarySectionSettings> = emptyMap(),
    val albumGrid: Boolean = true,
) {
    fun section(id: String): LibrarySectionSettings = sections[id] ?: LibrarySectionSettings()

    fun updateSection(id: String, edit: (LibrarySectionSettings) -> LibrarySectionSettings): LibraryBrowsingSettings {
        val updated = edit(section(id))
        val next = if (updated == LibrarySectionSettings()) sections - id else sections + (id to updated)
        return copy(sections = next)
    }
}

@Serializable
data class LibrarySectionSettings(
    val query: String = "",
    val sort: String = "Title",
    val descending: Boolean = false,
    val tiles: Boolean = true,
)
