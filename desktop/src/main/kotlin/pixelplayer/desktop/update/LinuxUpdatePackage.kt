package pixelplayer.desktop.update

import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path

internal enum class LinuxUpdateFormat(val id: String) {
    DEB("deb"), RPM("rpm"), APP_IMAGE("appimage"), ZIP("zip"),
}

internal class LinuxUpdatePackage private constructor(
    val format: LinuxUpdateFormat,
    private val appImageArch: String,
    private val packageArch: String,
) {
    fun assetName(version: String): String = when (format) {
        LinuxUpdateFormat.DEB -> "ToneShelf-$version-debian-$packageArch.deb"
        LinuxUpdateFormat.RPM -> "ToneShelf-$version-fedora-$packageArch.rpm"
        LinuxUpdateFormat.APP_IMAGE -> "ToneShelf-$version-$appImageArch.AppImage"
        LinuxUpdateFormat.ZIP -> "ToneShelf-$version-linux-$packageArch.zip"
    }

    companion object {
        fun detect(format: String?, architecture: String): LinuxUpdatePackage? {
            val knownFormat = LinuxUpdateFormat.entries.firstOrNull { it.id == format } ?: return null
            return when (architecture) {
                "amd64", "x86_64" -> LinuxUpdatePackage(knownFormat, "x86_64", "amd64")
                "arm64", "aarch64" -> LinuxUpdatePackage(knownFormat, "aarch64", "arm64")
                else -> null
            }
        }
    }
}

private val extractedAppDir = Regex("appimage_extracted_[0-9a-f]{32}")

internal fun prepareAppImageLaunch(file: Path, profile: Path, appDir: String? = System.getenv("APPDIR")): ProcessBuilder {
    if (!file.toFile().setExecutable(true, true) || !Files.isExecutable(file)) {
        throw IOException("The AppImage cannot be executed from $file")
    }
    val command = mutableListOf(file.toString())
    if (appDir?.substringAfterLast('/')?.matches(extractedAppDir) == true) {
        command += "--appimage-extract-and-run"
    }
    command += "--profile=$profile"
    return ProcessBuilder(command).inheritIO().apply {
        // The bundled jpackage launcher sets its own stage marker on a fresh launch.
        environment().keys.removeAll(setOf("APPIMAGE", "APPDIR", "ARGV0", "OWD", "_JPACKAGE_LAUNCHER"))
    }
}

internal fun openUpdatePath(path: Path) {
    if (!Files.isDirectory(path)) {
        val mimeType = queryMime("filetype", path.toString()).substringBefore(';')
        // Without an association, xdg-open can fall through to a web browser.
        if (mimeType.isEmpty() || queryMime("default", mimeType).isEmpty()) {
            throw IOException("No package handler is associated with $path")
        }
    }
    val process = ProcessBuilder("xdg-open", path.toString()).inheritIO().start()
    if (process.waitFor() != 0) throw IOException("xdg-open could not open $path")
}

private fun queryMime(query: String, argument: String): String {
    val process = ProcessBuilder("xdg-mime", "query", query, argument)
        .redirectError(ProcessBuilder.Redirect.INHERIT).start()
    val result = process.inputStream.bufferedReader().use { it.readText().trim() }
    return if (process.waitFor() == 0) result else ""
}

internal fun packageInstallCommand(format: LinuxUpdateFormat, path: Path): String {
    val manager = if (format == LinuxUpdateFormat.DEB) "apt" else "dnf"
    val argument = path.toString().replace("'", "'\"'\"'")
    return "sudo $manager install '$argument'"
}
