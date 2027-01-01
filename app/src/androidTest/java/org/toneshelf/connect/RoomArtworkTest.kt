package org.toneshelf.connect

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.google.common.truth.Truth.assertThat
import java.io.ByteArrayOutputStream
import java.util.Base64
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomArtworkTest {
    @Test fun aspectAndResolutionSurviveTheAndroidCodec() {
        for (width in listOf(192, 1536, 2048)) {
            val original = Bitmap.createBitmap(width, width / 2, Bitmap.Config.ARGB_8888)
            val out = ByteArrayOutputStream()
            original.eraseColor(0xff516cf1.toInt())
            check(original.compress(Bitmap.CompressFormat.PNG, 100, out))
            original.recycle()
            val cover = linkCover(out.toByteArray())
            assertThat(cover.length).isAtMost(MAX_COVER_CHARS)
            val bytes = Base64.getDecoder().decode(cover)
            val received = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
            assertThat(received.width).isEqualTo(minOf(width, MAX_COVER_SIDE))
            assertThat(received.height * 2).isEqualTo(received.width)
            received.recycle()
        }
        assertThat(linkCover(byteArrayOf(1,2,3))).isEmpty()
    }
}
