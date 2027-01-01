package org.toneshelf.data.stats

import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.DocumentsContract
import org.json.JSONObject
import org.toneshelf.data.model.Song

/** Service IDs are namespaced. Library IDs (including synced servers) are numeric or legacy bare IDs. */
internal fun personalSongId(id: String): Boolean =
    id.isNotBlank() && (':' !in id || id.startsWith("external:") || id.startsWith("navidrome:") || id.startsWith("jellyfin:"))

internal fun personalSource(id: String, path: String?, uri: String?): Boolean {
    if (!personalSongId(id)) return false
    val scheme = uri?.substringBefore(':', "")
    if (!scheme.isNullOrBlank() && scheme != "content" && scheme != "file" && scheme != "jellyfin" && scheme != "navidrome") return false
    if (path == null || scheme == "navidrome" || scheme == "jellyfin") return true
    return !path.contains("/Music/ToneShelf/VK/", true) && !path.contains("/Music/ToneShelf/JioSaavn/", true)
}

internal fun Song.isPersonalTrack() = personalSource(id, path, contentUriString)

// A user-selected folder may contain their own songs. Remember only documents we actually wrote.
internal fun externalFile(document: Uri): String? {
    if (document.authority != "com.android.externalstorage.documents") return null
    val id = DocumentsContract.getDocumentId(document)
    val storage = id.substringBefore(':')
    val relative = id.substringAfter(':', "")
    if (relative.isBlank()) return null
    val root = if (storage == "primary") Environment.getExternalStorageDirectory().path else "/storage/$storage"
    return "$root/$relative"
}

internal fun Context.noteServiceDownload(document: Uri) {
    val path = runCatching { externalFile(document) }.getOrNull() ?: return
    getSharedPreferences("service_audio_paths", Context.MODE_PRIVATE).edit().putBoolean(path, true).apply()
}

internal fun Context.serviceAudioPaths(): Set<String> {
    val files = getSharedPreferences("service_audio_paths", Context.MODE_PRIVATE).all.keys.toMutableSet()
    getSharedPreferences("toneshelf_online_downloads", Context.MODE_PRIVATE).all.values.forEach { raw ->
        runCatching { externalFile(Uri.parse(JSONObject(raw as String).getString("uri"))) }.getOrNull()?.let(files::add)
    }
    return files
}
