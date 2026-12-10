package pixelplayer.desktop

import java.nio.file.FileAlreadyExistsException
import java.nio.file.FileVisitResult
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.sql.DriverManager

internal fun linuxProfile(dataHome: String?, home: Path): Path =
    (dataHome?.takeIf(String::isNotEmpty)?.let(Path::of)?.takeIf(Path::isAbsolute)
        ?: home.resolve(".local/share")).resolve("toneshelf")

/** Import the old profile on first use while keeping absolute paths to existing music valid. */
internal fun defaultProfile(dataHome: Path): Path {
    val target = dataHome.resolve(BuildInfo.NAME)
    val old = dataHome.resolve("PixelPlayerOSS").resolve("Desktop")
    if (Files.exists(target, NOFOLLOW_LINKS) || !Files.isDirectory(old, NOFOLLOW_LINKS)) return target

    val staging = Files.createTempDirectory(dataHome, ".toneshelf-profile-")
    try {
        val database = old.resolve("library.sqlite")
        if (Files.isRegularFile(database, NOFOLLOW_LINKS)) {
            // Read a SQLite snapshot, including committed changes in the WAL if the old player is still open.
            DriverManager.getConnection("jdbc:sqlite:" + database.toUri().toASCIIString() + "?mode=ro").use { db ->
                db.createStatement().use { it.execute("PRAGMA busy_timeout = 5000") }
                db.prepareStatement("VACUUM INTO ?").use {
                    it.setString(1, staging.resolve(database.fileName).toString())
                    it.execute()
                }
            }
        }
        for (name in listOf("preferences.json", "window.json")) {
            val source = old.resolve(name)
            if (Files.isRegularFile(source, NOFOLLOW_LINKS)) Files.copy(source, staging.resolve(name))
        }
        for (name in listOf("artist-art", "tag-backups")) {
            val source = old.resolve(name)
            if (!Files.isDirectory(source, NOFOLLOW_LINKS)) continue
            Files.walkFileTree(source, object : SimpleFileVisitor<Path>() {
                override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isOther || Files.isSymbolicLink(dir)) return FileVisitResult.SKIP_SUBTREE
                    Files.createDirectory(staging.resolve(name).resolve(source.relativize(dir)))
                    return FileVisitResult.CONTINUE
                }

                override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                    if (attrs.isRegularFile) Files.copy(file, staging.resolve(name).resolve(source.relativize(file)))
                    return FileVisitResult.CONTINUE
                }
            })
        }
        try {
            Files.move(staging, target)
        } catch (_: FileAlreadyExistsException) {
            // Another invocation finished importing the profile first.
        }
        return target
    } finally {
        if (Files.exists(staging)) {
            Files.walk(staging).use { paths ->
                paths.sorted(Comparator.reverseOrder()).forEach(Files::deleteIfExists)
            }
        }
    }
}
