package org.toneshelf.connect

import java.io.File
import java.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withContext
import org.toneshelf.data.model.Lyrics
import org.toneshelf.data.model.Song
import org.toneshelf.data.model.SyncedLine
import org.toneshelf.data.model.SyncedWord
import org.toneshelf.presentation.viewmodel.StablePlayerState

internal fun Media.asRoomPlayer(artwork: String?): StablePlayerState {
    val id = "room:" + key.digest()
    val song = Song.emptySong().copy(id = id, title = title, artist = artist, album = album,
        contentUriString = id, duration = duration, albumArtUriString = artwork)
    val timed = lines.filter { it.ms >= 0 }.map { line ->
        var cursor = 0
        val words = line.words.map { part ->
            val text = part.text.trimStart()
            val index = line.text.indexOf(text, cursor)
            val starts = index <= 0 || text.length < part.text.length || line.text[index - 1].isWhitespace()
            if (index >= 0) cursor = index + text.length
            SyncedWord(part.ms.coerceIn(0L, Int.MAX_VALUE.toLong()).toInt(), text, starts)
        }
        SyncedLine(line.ms.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(), line.text, words.ifEmpty { null })
    }
    val lyrics = if (lines.isEmpty()) null else Lyrics(lines.map { it.text }, timed.ifEmpty { null })
    return StablePlayerState(currentSong = song, currentMediaItemIndex = 0, totalDuration = duration, lyrics = lyrics)
}

internal fun Flow<StablePlayerState>.withRoomPlayer(
    hub: LinkHub, cache: File, localArt: (String) -> String?,
): Flow<StablePlayerState> {
    val shown = hub.state.map { it.now.media.takeIf { _ -> it.takesPlayback } }.distinctUntilChanged().map { media ->
        withContext(Dispatchers.IO) {
            val folder = File(cache, "room-art")
            val original = media?.let(hub::ownTrack)?.let { localArt(it.id) }
            val art = media?.takeIf { original == null && it.cover.isNotBlank() }?.let {
                runCatching {
                    val bytes = Base64.getDecoder().decode(it.cover)
                    folder.mkdirs()
                    val file = File(folder, it.cover.digest() + ".jpg")
                    if (!file.isFile || file.length() != bytes.size.toLong()) file.writeBytes(bytes)
                    file
                }.getOrNull()
            }
            folder.listFiles()?.filter { it != art && it.extension == "jpg" }?.forEach { it.delete() }
            media?.asRoomPlayer(original ?: art?.toURI()?.toString())
        }
    }
    return combine(this, shown, hub.state) { local, room, link ->
        when {
            !link.takesPlayback -> local
            room == null || link.now.media == null -> StablePlayerState()
            else -> room.copy(isPlaying = link.playingHere, playWhenReady = link.playingHere, isBuffering = link.now.buffered)
        }
    }
}
