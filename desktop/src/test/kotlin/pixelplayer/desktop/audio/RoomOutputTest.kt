package pixelplayer.desktop.audio

import kotlin.test.*

class RoomOutputTest {
    @Test fun keepsStereoAndReportsSourceTimeWhileRateChanges() {
        val data=ByteArray(PCM_CHUNK_BYTES)
        for (i in data.indices step 4) {
            putSample(data,i,i)
            putSample(data,i+2,-i)
        }
        val sink=object: PcmOutput {
            override var playedFrames=0L
            override fun start() {}
            override fun pause() {}
            override fun close() {}
            override fun write(buffer:ByteArray,count:Int) {
                for (i in 0 until count step 4) {
                    check(kotlin.math.abs(readSample(buffer,i)+readSample(buffer,i+2))<=1)
                }
                playedFrames+=count/PCM_FRAME_BYTES
            }
        }
        var speed=1f
        val out=RoomOutput(sink) { speed }
        out.write(data,data.size)
        assertEquals(480L,sink.playedFrames)
        speed=1.015f
        repeat(300) { out.write(data,data.size) }
        assertEquals(301*480L,out.playedFrames)
        assertTrue(sink.playedFrames < out.playedFrames-1500)
        speed=.985f
        repeat(700) { out.write(data,data.size) }
        assertEquals(1001*480L,out.playedFrames)
        assertTrue(sink.playedFrames > out.playedFrames+1000)
    }
}
