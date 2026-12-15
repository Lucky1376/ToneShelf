package pixelplayer.desktop.platform

import java.io.ByteArrayOutputStream
import java.nio.file.Path
import java.util.Base64

// secret-tool has an 8 KiB input limit. Switch the manifest only after every chunk is stored.
internal class LinuxLargeSecret(private val path: Path) : CredentialStore {
    private val manifest = LinuxSecret(path)

    @Synchronized
    override fun read(address: String): String? {
        val saved = manifest.read(address) ?: return null
        val slot = parse(saved) ?: return saved
        val output = ByteArrayOutputStream()
        repeat(slot.count) { index ->
            val chunk = chunkStore(slot.bank, index).read(address) ?: return null
            output.write(Base64.getDecoder().decode(chunk))
        }
        return output.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }

    @Synchronized
    override fun write(address: String, token: String) {
        val bytes = token.encodeToByteArray()
        require(bytes.isNotEmpty() && bytes.size <= CHUNK_SIZE * MAX_CHUNKS)
        val previous = manifest.read(address)?.let(::parse)
        val bank = if (previous?.bank == 'a') 'b' else 'a'
        val count = (bytes.size + CHUNK_SIZE - 1) / CHUNK_SIZE
        repeat(count) { index ->
            val start = index * CHUNK_SIZE
            val chunk = bytes.copyOfRange(start, minOf(start + CHUNK_SIZE, bytes.size))
            chunkStore(bank, index).write(address, Base64.getEncoder().encodeToString(chunk))
        }
        manifest.write(address, "chunks:$bank:$count")
        if (previous != null) {
            repeat(previous.count) { index -> runCatching { chunkStore(previous.bank, index).clear() } }
        }
    }

    @Synchronized
    override fun clear() {
        manifest.clear()
        for (bank in listOf('a', 'b')) {
            repeat(MAX_CHUNKS) { index -> chunkStore(bank, index).clear() }
        }
    }

    private fun chunkStore(bank: Char, index: Int) =
        LinuxSecret(path.resolveSibling("${path.fileName}-$bank-$index"))

    private fun parse(value: String): Slot? {
        val match = MANIFEST.matchEntire(value) ?: return null
        val count = match.groupValues[2].toInt().takeIf { it in 1..MAX_CHUNKS } ?: return null
        return Slot(match.groupValues[1].single(), count)
    }

    private data class Slot(val bank: Char, val count: Int)

    private companion object {
        const val CHUNK_SIZE = 6_000
        const val MAX_CHUNKS = 8
        val MANIFEST = Regex("chunks:([ab]):([0-9])")
    }
}
