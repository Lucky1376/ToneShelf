package pixelplayer.desktop.platform

import com.sun.jna.Native
import java.awt.Frame
import java.time.Duration
import java.util.Base64
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import javax.swing.SwingUtilities

// Run in a Windows desktop session, with JNA and Smtc.kt on the classpath.
// Run verify.ps1 during the 30-second window to drive the Windows media session.
fun main() {
    val frame = Frame("PixelPlayerOSS SMTC smoke test")
    SwingUtilities.invokeAndWait {
        frame.setSize(420, 120)
        frame.isVisible = true
    }
    val actions = LinkedBlockingQueue<MediaAction>()
    try {
        Smtc.open(Native.getComponentPointer(frame), actions::add).use { session ->
            val artwork = Base64.getDecoder().decode(
                "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVQIHWP4z8DwHwAFgAI/ScLttAAAAABJRU5ErkJggg==",
            )
            session.updateMetadata("Системная панель · 検証", "PixelPlayerOSS", "Windows smoke", artwork)
            session.updatePlayback(true, true, true)
            println("SMTC READY")
            val expected = setOf(MediaAction.PAUSE, MediaAction.PLAY, MediaAction.NEXT, MediaAction.PREVIOUS)
            val remaining = expected.toMutableSet()
            val until = System.nanoTime() + Duration.ofSeconds(30).toNanos()
            while (remaining.isNotEmpty()) {
                val wait = (until - System.nanoTime()).coerceAtLeast(0)
                val action = actions.poll(wait, TimeUnit.NANOSECONDS) ?: break
                println("ACTION " + action.name)
                when (action) {
                    MediaAction.PAUSE -> session.updatePlayback(false, true, true)
                    MediaAction.PLAY -> session.updatePlayback(true, true, true)
                    else -> Unit
                }
                remaining.remove(action)
            }
            check(remaining.isEmpty()) { "Windows did not send " + remaining.joinToString() }
        }
    } finally {
        SwingUtilities.invokeAndWait { frame.dispose() }
    }
}
