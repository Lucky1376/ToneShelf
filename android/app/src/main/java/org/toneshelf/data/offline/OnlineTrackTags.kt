package org.toneshelf.data.offline

import android.graphics.BitmapFactory
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.jaudiotagger.tag.images.AndroidArtwork
import org.jaudiotagger.tag.id3.AbstractID3v2Tag
import org.jaudiotagger.tag.id3.ID3v24Tag
import java.io.File
import okhttp3.Response

internal fun Response.coverBytes(): ByteArray? {
    if (!isSuccessful || body.contentType()?.type != "image") return null
    val source = body.source()
    if (source.request(2_097_153L)) return null
    return source.readByteArray()
}

internal fun writeTrackTags(file: File, title: String, artist: String, album: String, image: ByteArray?) {
    val audio = AudioFileIO.read(file)
    val tag = if (file.extension == "mp3") {
        audio.tag as? AbstractID3v2Tag ?: ID3v24Tag().also { audio.tag = it }
    } else {
        audio.tag ?: audio.createDefaultTag().also { audio.tag = it }
    }
    tag.setField(FieldKey.TITLE, title)
    if (artist.isNotBlank()) tag.setField(FieldKey.ARTIST, artist)
    if (album.isNotBlank()) tag.setField(FieldKey.ALBUM, album)
    image?.let { bytes ->
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
        if (bounds.outWidth > 0 && bounds.outHeight > 0) {
            tag.deleteArtworkField()
            tag.setField(AndroidArtwork().apply {
                binaryData = bytes
                mimeType = bounds.outMimeType ?: "image/jpeg"
                pictureType = 3
                width = bounds.outWidth
                height = bounds.outHeight
            })
        }
    }
    audio.commit()
}
