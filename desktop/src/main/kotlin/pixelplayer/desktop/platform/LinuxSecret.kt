package pixelplayer.desktop.platform

import java.io.IOException
import java.nio.file.Path
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.ExecutionException
import java.util.concurrent.FutureTask
import java.util.concurrent.TimeUnit
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.Tuple
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.annotations.Position
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import pixelplayer.desktop.i18n.tr

private const val MaxSecretBytes = 8191

internal class LinuxSecret(
    path: Path,
    private val secretTool: Path = Path.of("/usr/bin/secret-tool"),
    private val itemExists: (String) -> Boolean = ::secretItemExists,
) : CredentialStore {
    private val slot = digest(path.toAbsolutePath().normalize().toString())

    override fun read(address: String): String? {
        val stored = lookup() ?: return null
        return try {
            val entry = stored.decodeToString(throwOnInvalidSequence = true)
            entry.substringAfter('\n', "").takeIf { entry.substringBefore('\n') == digest(address) && it.isNotBlank() }
        } finally {
            stored.fill(0)
        }
    }

    override fun write(address: String, token: String) {
        val data = "${digest(address)}\n$token".encodeToByteArray()
        try {
            require(data.size <= MaxSecretBytes && '\u0000' !in token)
            request("store", input = data)
        } finally {
            data.fill(0)
        }
    }

    override fun clear() {
        // The helper clears unlocked entries only. Lookup can prompt the user to unlock this slot.
        val stored = lookup() ?: return
        stored.fill(0)
        request("clear")
        if (itemExists(slot)) throw SecretStorageUnavailable()
    }

    private fun lookup(): ByteArray? {
        val stored = request("lookup", allowMissing = true)
        // A dismissed unlock prompt and an absent item both produce an empty helper result.
        if (stored == null && itemExists(slot)) throw SecretStorageUnavailable()
        return stored
    }

    private fun request(operation: String, input: ByteArray? = null, allowMissing: Boolean = false): ByteArray? {
        val arguments = buildList {
            add(secretTool.toString())
            add(operation)
            if (operation == "store") add("--label=ToneShelf")
            add("toneshelf-slot")
            add(slot)
        }
        val process = try {
            ProcessBuilder(arguments).start()
        } catch (_: IOException) {
            throw SecretStorageUnavailable()
        }
        val stdin = FutureTask { process.outputStream.use { stream -> if (input != null) stream.write(input) } }
        val stdout = FutureTask { process.inputStream.use { it.readNBytes(MaxSecretBytes + 1) } }
        val stderr = FutureTask { process.errorStream.use { it.readNBytes(4096).isNotEmpty() } }
        Thread.startVirtualThread(stdin)
        Thread.startVirtualThread(stdout)
        Thread.startVirtualThread(stderr)
        return try {
            if (!process.waitFor(30, TimeUnit.SECONDS)) throw SecretStorageUnavailable()
            stdin.get()
            val output = stdout.get()
            when {
                process.exitValue() == 0 && output.size <= MaxSecretBytes -> output
                allowMissing && process.exitValue() == 1 && output.isEmpty() && !stderr.get() -> null
                else -> throw SecretStorageUnavailable()
            }
        } catch (e: InterruptedException) {
            Thread.currentThread().interrupt()
            throw SecretStorageUnavailable()
        } catch (_: ExecutionException) {
            throw SecretStorageUnavailable()
        } finally {
            process.destroyForcibly()
        }
    }

    private fun digest(value: String): String =
        HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.encodeToByteArray()))
}

@DBusInterfaceName("org.freedesktop.Secret.Service")
internal interface LinuxSecretService : DBusInterface {
    fun SearchItems(attributes: Map<String, String>): SecretSearchItemsReply<List<DBusPath>, List<DBusPath>>
}

internal class SecretSearchItemsReply<A, B>(
    @field:Position(0) val unlocked: A,
    @field:Position(1) val locked: B,
) : Tuple()

private fun secretItemExists(slot: String): Boolean {
    try {
        return DBusConnectionBuilder.forSessionBus().withShared(false).build().use { bus ->
            val service = bus.getRemoteObject("org.freedesktop.secrets", "/org/freedesktop/secrets", LinuxSecretService::class.java)
            val items = service.SearchItems(mapOf("toneshelf-slot" to slot))
            items.unlocked.isNotEmpty() || items.locked.isNotEmpty()
        }
    } catch (_: Exception) {
        throw SecretStorageUnavailable()
    }
}

internal class SecretStorageUnavailable : RuntimeException(
    tr("Хранилище паролей Linux недоступно. Разблокируй системную связку ключей и проверь, что установлен secret-tool."),
)
