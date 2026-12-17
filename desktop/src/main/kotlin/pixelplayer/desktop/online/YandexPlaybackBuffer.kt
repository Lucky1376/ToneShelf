package pixelplayer.desktop.online

import java.io.IOException
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.time.Duration

/** Keeps the current and upcoming streams seekable for the lifetime of the queue. */
internal class YandexPlaybackBuffer(private val music: YandexMusic) : AutoCloseable {
    private val client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(6)).build()
    private val directory = lazy {
        Files.createTempDirectory("toneshelf-yandex-").also { it.toFile().deleteOnExit() }
    }
    private val files = mutableMapOf<String, Path>()
    private var wanted = emptySet<String>()

    @Synchronized
    fun retain(sources: Set<String>) {
        wanted = sources
        prune()
    }

    @Synchronized
    fun prune() {
        val iterator = files.iterator()
        while (iterator.hasNext()) {
            val (source, file) = iterator.next()
            if (source !in wanted && runCatching { Files.deleteIfExists(file) }.isSuccess) iterator.remove()
        }
    }

    @Synchronized
    fun file(source: String): Path? = files[source]?.takeIf(Files::isRegularFile)

    @Throws(IOException::class, InterruptedException::class)
    fun prepare(source: String) {
        if (file(source) != null) return
        val uri = URI.create(music.playbackUrl(source))
        val request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(12)).build()
        val response = client.send(request, HttpResponse.BodyHandlers.ofInputStream())
        val content = response.body().use { input ->
            if (response.statusCode() != 200 ||
                response.headers().firstValueAsLong("Content-Length").orElse(0) > MAX_BYTES
            ) return
            input.readNBytes(MAX_BYTES + 1)
        }
        if (content.isEmpty() || content.size > MAX_BYTES) return
        synchronized(this) {
            if (source !in wanted || files.containsKey(source)) return
            val file = Files.createTempFile(directory.value, "track-", ".mp3")
            file.toFile().deleteOnExit()
            try {
                Files.write(file, content)
                files[source] = file
            } catch (failure: IOException) {
                Files.deleteIfExists(file)
                throw failure
            }
        }
    }

    @Synchronized
    override fun close() {
        retain(emptySet())
        if (directory.isInitialized()) runCatching { Files.deleteIfExists(directory.value) }
    }

    private companion object {
        const val MAX_BYTES = 16 * 1024 * 1024
    }
}
