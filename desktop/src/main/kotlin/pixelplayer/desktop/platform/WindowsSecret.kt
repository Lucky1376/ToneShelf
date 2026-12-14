package pixelplayer.desktop.platform

import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import pixelplayer.desktop.i18n.tr

internal class WindowsSecret(private val path: Path) : CredentialStore {
    override fun read(address: String): String? {
        if (!Files.isRegularFile(path) || Files.size(path) > 16_384) return null
        val stored = transform(Files.readAllBytes(path), protect = false).decodeToString()
        return stored.substringAfter('\n', "").takeIf { stored.substringBefore('\n') == address && it.isNotBlank() }
    }

    override fun write(address: String, token: String) {
        Files.createDirectories(path.parent)
        val encrypted = transform("$address\n$token".encodeToByteArray(), protect = true)
        val temp = Files.createTempFile(path.parent, "openai-", ".tmp")
        try {
            Files.write(temp, encrypted)
            Files.move(temp, path, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
        } finally {
            Files.deleteIfExists(temp)
        }
    }

    override fun clear() { Files.deleteIfExists(path) }

    private fun transform(bytes: ByteArray, protect: Boolean): ByteArray {
        val offset = Native.POINTER_SIZE.toLong()
        Memory(bytes.size.toLong()).use { input ->
            Memory(offset * 2).use { blob ->
                Memory(offset * 2).use { output ->
                    input.write(0, bytes, 0, bytes.size)
                    blob.clear()
                    output.clear()
                    blob.setInt(0, bytes.size)
                    blob.setPointer(offset, input)
                    val name = if (protect) "CryptProtectData" else "CryptUnprotectData"
                    val dpapi = NativeLibrary.getInstance("Crypt32").getFunction(name, Function.ALT_CONVENTION)
                    check(dpapi.invokeInt(arrayOf(blob, null, null, null, null, 1, output)) != 0) {
                        tr("Windows не удалось открыть защищённое хранилище токена.")
                    }
                    val result = output.getPointer(offset)
                    return try {
                        result.getByteArray(0, output.getInt(0))
                    } finally {
                        NativeLibrary.getInstance("Kernel32").getFunction("LocalFree", Function.ALT_CONVENTION)
                            .invokePointer(arrayOf(result))
                    }
                }
            }
        }
    }
}
