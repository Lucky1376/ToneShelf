package pixelplayer.desktop.library

import java.io.ByteArrayOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.file.Files
import java.nio.file.Path
import org.jaudiotagger.audio.ogg.util.OggCRCFactory

private const val PAGE_HEADER_SIZE = 27
private const val MAX_COMMENT_BYTES = 32 * 1024 * 1024
private const val CONTINUED = 1
private const val BEGINNING = 2
private const val END = 4
private val opusHead = "OpusHead".toByteArray(Charsets.US_ASCII)
private val opusTags = "OpusTags".toByteArray(Charsets.US_ASCII)

/** RFC 7845 keeps the Opus comment packet on separate pages from the audio packets. */
internal fun rewriteOpusLyrics(source: Path, target: Path, lyrics: String) {
    Files.newInputStream(source).buffered().use { input ->
        Files.newOutputStream(target).buffered().use { output ->
            val identification = input.readOggPage() ?: throw EOFException()
            require(identification.flags == BEGINNING && !identification.continuesPacket &&
                identification.isSinglePacket && identification.startsWith(opusHead))
            output.write(identification.bytes)

            var comment = input.readOggPage() ?: throw EOFException()
            val first = comment
            val packet = ByteArrayOutputStream()
            var continued = false
            var expectedSequence = identification.sequence + 1
            while (true) {
                require(comment.serial == identification.serial && comment.sequence == expectedSequence++)
                require(comment.flags and (BEGINNING or CONTINUED) == if (continued) CONTINUED else 0)
                require(comment.isSinglePacket && packet.size() + comment.payloadSize <= MAX_COMMENT_BYTES)
                packet.write(comment.bytes, comment.payloadOffset, comment.payloadSize)
                if (!comment.continuesPacket) break
                require(comment.flags and END == 0)
                continued = true
                comment = input.readOggPage() ?: throw EOFException()
            }

            val updated = withLyricsComment(packet.toByteArray(), lyrics.trim())
            val nextSequence = output.writeOpusComment(first.serial, first.sequence, comment.flags and END, updated)
            val shift = nextSequence - expectedSequence
            if (shift == 0 || comment.flags and END != 0) {
                input.copyTo(output)
            } else {
                while (true) {
                    val page = input.readOggPage() ?: break
                    if (page.serial == first.serial) {
                        require(page.sequence == expectedSequence++)
                        page.updateSequence(page.sequence + shift)
                    }
                    output.write(page.bytes)
                    if (page.serial == first.serial && page.flags and END != 0) {
                        input.copyTo(output)
                        break
                    }
                }
            }
        }
    }
}

private fun withLyricsComment(packet: ByteArray, lyrics: String): ByteArray {
    require(packet.copyOfRange(0, opusTags.size).contentEquals(opusTags))
    val input = packet.littleEndian().position(opusTags.size)
    val vendor = input.readCommentField()
    val count = input.int
    require(count in 0..(input.remaining() / Int.SIZE_BYTES))
    val savedFields = buildList {
        repeat(count) {
            val field = input.readCommentField()
            val separator = field.indexOf('='.code.toByte())
            val name = if (separator > 0) String(field, 0, separator, Charsets.US_ASCII) else ""
            if (!name.equals("LYRICS", true) && !name.equals("UNSYNCEDLYRICS", true) &&
                !name.equals("SYNCEDLYRICS", true)) add(field)
        }
        if (lyrics.isNotEmpty()) add("LYRICS=$lyrics".toByteArray(Charsets.UTF_8))
    }
    val size = opusTags.size + Int.SIZE_BYTES * (2 + savedFields.size) + vendor.size +
        savedFields.sumOf { it.size } + input.remaining()
    require(size <= MAX_COMMENT_BYTES)
    return ByteBuffer.allocate(size).order(ByteOrder.LITTLE_ENDIAN).apply {
        put(opusTags)
        putInt(vendor.size)
        put(vendor)
        putInt(savedFields.size)
        for (field in savedFields) {
            putInt(field.size)
            put(field)
        }
        put(input)
    }.array()
}

private fun ByteBuffer.readCommentField(): ByteArray {
    val size = int
    require(size in 0..remaining())
    return ByteArray(size).also { get(it) }
}

private fun OutputStream.writeOpusComment(serial: Int, firstSequence: Int, end: Int, packet: ByteArray): Int {
    val segments = packet.size / 255 + 1
    var segment = 0
    var sequence = firstSequence
    while (segment < segments) {
        val count = minOf(255, segments - segment)
        val finalPage = segment + count == segments
        val offset = segment * 255
        val payload = minOf(packet.size - offset, count * 255)
        val flags = (if (segment == 0) 0 else CONTINUED) or (if (finalPage) end else 0)
        val page = ByteBuffer.allocate(PAGE_HEADER_SIZE + count + payload).order(ByteOrder.LITTLE_ENDIAN)
        page.put("OggS".toByteArray(Charsets.US_ASCII)).put(0).put(flags.toByte())
        page.putLong(if (finalPage) 0 else -1).putInt(serial).putInt(sequence++).putInt(0)
        page.put(count.toByte())
        repeat(count) { page.put(minOf(255, packet.size - offset - it * 255).toByte()) }
        page.put(packet, offset, payload)
        val bytes = page.array()
        OggCRCFactory.computeCRC(bytes).copyInto(bytes, 22)
        write(bytes)
        segment += count
    }
    return sequence
}

private fun InputStream.readOggPage(): OggPage? {
    val header = readNBytes(PAGE_HEADER_SIZE)
    if (header.isEmpty()) return null
    require(header.size == PAGE_HEADER_SIZE && String(header, 0, 4, Charsets.US_ASCII) == "OggS" && header[4] == 0.toByte())
    val lacing = readNBytes(header[26].unsigned())
    require(lacing.size == header[26].unsigned())
    val size = lacing.sumOf { it.unsigned() }
    val payload = readNBytes(size)
    if (payload.size != size) throw EOFException()
    return OggPage(header + lacing + payload, lacing)
}

private class OggPage(val bytes: ByteArray, private val lacing: ByteArray) {
    private val header = bytes.littleEndian()
    val flags: Int get() = bytes[5].unsigned()
    val serial: Int get() = header.getInt(14)
    val sequence: Int get() = header.getInt(18)
    val continuesPacket: Boolean get() = lacing.lastOrNull()?.unsigned() == 255
    val isSinglePacket: Boolean get() = lacing.isNotEmpty() && (0 until lacing.lastIndex).all { lacing[it].unsigned() == 255 }
    val payloadOffset: Int get() = PAGE_HEADER_SIZE + lacing.size
    val payloadSize: Int get() = bytes.size - payloadOffset

    fun startsWith(marker: ByteArray): Boolean =
        payloadSize >= marker.size && marker.indices.all { marker[it] == bytes[payloadOffset + it] }

    fun updateSequence(sequence: Int) {
        val checksum = bytes.copyOfRange(22, 26)
        header.putInt(22, 0)
        require(OggCRCFactory.computeCRC(bytes).contentEquals(checksum))
        header.putInt(18, sequence)
        OggCRCFactory.computeCRC(bytes).copyInto(bytes, 22)
    }
}

private fun ByteArray.littleEndian(): ByteBuffer = ByteBuffer.wrap(this).order(ByteOrder.LITTLE_ENDIAN)
private fun Byte.unsigned(): Int = toInt() and 0xff
