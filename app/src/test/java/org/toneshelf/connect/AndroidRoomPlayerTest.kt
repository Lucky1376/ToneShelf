package org.toneshelf.connect

import com.google.common.truth.Truth.assertThat
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.nio.ByteBuffer
import org.junit.jupiter.api.Test

class AndroidRoomPlayerTest {
    @Test fun detailedCoversStepDownOnlyWhenTheFrameIsFull() {
        val attempts = mutableListOf<Int>()
        val jpeg = ByteArray(MAX_COVER_CHARS / 4 * 3)
        val sent = encodeLinkCover(2400) { side, _ ->
            attempts += side
            if (side > 1300) jpeg.copyOf(jpeg.size + 1) else jpeg
        }
        assertThat(attempts).containsExactly(1536, 1228).inOrder()
        assertThat(sent.length).isEqualTo(MAX_COVER_CHARS)
        assertThat(java.util.Base64.getDecoder().decode(sent)).isEqualTo(jpeg)
        val media = Media("cover", "Original", bytes = 1, ext = "wav", cover = sent)
        assertThat(media.valid()).isTrue()
        assertThat(media.copy(cover = sent + "a").valid()).isFalse()
        assertThat(media.brief().cover).isEmpty()
        assertThat(encodeLinkCover(32) { _, _ -> null }).isEmpty()
    }

    @Test fun roomTrackStaysOutsideTheLocalLibrary() {
        val media = Media("a", "Cloud", "Lab", duration = 60_000,
            lines = listOf(Line(200, "Hello", listOf(Word(200, "Hello")))))
        val player = media.asRoomPlayer("file:///cover.jpg")
        assertThat(player.currentSong?.title).isEqualTo(media.title)
        assertThat(player.currentSong?.isLinkSource()).isFalse()
        assertThat(player.currentSong?.albumArtUriString).isEqualTo("file:///cover.jpg")
        assertThat(player.totalDuration).isEqualTo(media.duration)
        assertThat(player.lyrics?.synced?.single()?.words?.single()?.word).isEqualTo("Hello")
        assertThat(player.lyrics?.areFromRemote).isFalse()
        val words = media.copy(lines = listOf(Line(300, "Echo echo", listOf(
            Word(300, "Ec"), Word(400, "ho"), Word(500, "echo")
        )))).asRoomPlayer(null).lyrics?.synced?.single()?.words
        assertThat(words?.map { it.startsNewWord }).containsExactly(true, false, true).inOrder()
        assertThat(media.copy(lines = listOf(Line(-1, "plain"))).asRoomPlayer(null).lyrics?.synced).isNull()
    }

    @Test fun cameraRecognizesRoomAndDeviceQrWithPaddedRows() {
        for (room in listOf(true,false)) {
            val value = (if (room) "toneshelf://room/" else "toneshelf://pair/") + "192.168.1.23:42157"
            val code = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, 400,400)
            val stride = 416
            val pixels = ByteBuffer.allocate(stride * 399 + 400)
            for (y in 0 until 400) for (x in 0 until 400) {
                pixels.put(y*stride+x, if (code[399-y,x]) 0.toByte() else 255.toByte())
            }
            val decoded = decodeQrFrame(pixels,400,400,stride)
            assertThat(decoded).isEqualTo(value)
            assertThat(invitation(decoded!!)).isEqualTo(Invitation(room,"192.168.1.23:42157"))
        }
        assertThat(decodeQrFrame(ByteBuffer.allocate(16),400,400,416)).isNull()
        assertThat(invitation("toneshelf://room/8.8.8.8:42157")).isNull()
    }
}
