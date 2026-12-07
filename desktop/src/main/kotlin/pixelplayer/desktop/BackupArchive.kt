package pixelplayer.desktop

import pixelplayer.desktop.i18n.tr

import java.nio.file.AtomicMoveNotSupportedException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream

internal object BackupArchive {
    private const val SETTINGS = "preferences.json"
    private const val LIBRARY = "library.db"
    private const val MAX_SETTINGS = 4 * 1024 * 1024
    private const val MAX_LIBRARY = 1024L * 1024 * 1024

    fun write(path: Path, settings: String, exportLibrary: (Path) -> Unit) {
        val absolute = path.toAbsolutePath()
        val temp = Files.createTempFile(absolute.parent, "pixelplayer-backup-", ".tmp")
        val db = Files.createTempFile("pixelplayer-db-", ".db")
        try {
            exportLibrary(db)
            require(Files.size(db) in 1..MAX_LIBRARY)
            val settingsBytes = settings.toByteArray()
            require(settingsBytes.size <= MAX_SETTINGS)
            ZipOutputStream(Files.newOutputStream(temp)).use { zip ->
                zip.putNextEntry(ZipEntry(SETTINGS))
                zip.write(settingsBytes)
                zip.closeEntry()
                zip.putNextEntry(ZipEntry(LIBRARY))
                Files.copy(db, zip)
                zip.closeEntry()
            }
            try {
                Files.move(temp, absolute, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING)
            } catch (_: AtomicMoveNotSupportedException) {
                Files.move(temp, absolute, StandardCopyOption.REPLACE_EXISTING)
            }
        } finally {
            Files.deleteIfExists(temp)
            Files.deleteIfExists(db)
        }
    }

    fun read(path: Path, decode: (String) -> Preferences, importLibrary: (Path) -> Unit): Preferences {
        val db = Files.createTempFile("pixelplayer-restore-", ".db")
        try {
            ZipFile(path.toFile()).use { zip ->
                require(zip.size() == 2) { tr("Неверный формат резервной копии {0}.", BuildInfo.NAME) }
                val settings = zip.getEntry(SETTINGS)
                val library = zip.getEntry(LIBRARY)
                require(settings != null && settings.size in 1..MAX_SETTINGS.toLong() &&
                    library != null && library.size in 1..MAX_LIBRARY) {
                    tr("В резервной копии отсутствуют настройки или библиотека.")
                }
                val prefs = zip.getInputStream(settings).use {
                    val bytes = it.readNBytes(MAX_SETTINGS + 1)
                    require(bytes.size <= MAX_SETTINGS)
                    decode(bytes.decodeToString())
                }
                zip.getInputStream(library).use { input ->
                    Files.newOutputStream(db).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var length = 0L
                        while (true) {
                            val n = input.read(buffer)
                            if (n < 0) break
                            length += n
                            require(length <= MAX_LIBRARY)
                            output.write(buffer, 0, n)
                        }
                        require(length == library.size) { tr("Резервная копия библиотеки повреждена.") }
                    }
                }
                importLibrary(db)
                return prefs
            }
        } finally {
            Files.deleteIfExists(db)
        }
    }
}
