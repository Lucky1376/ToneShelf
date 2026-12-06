package pixelplayer.desktop.platform

import com.sun.jna.Function
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Platform
import com.sun.jna.WString
import com.sun.jna.ptr.IntByReference
import java.nio.file.Files
import java.nio.file.Path
import java.util.Locale
import javax.swing.JOptionPane

internal data class RegisteredInstall(val productCode: String, val location: Path)

private val productCodeFormat =
    Regex("\\{[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}}", RegexOption.IGNORE_CASE)

internal fun productAt(directory: Path, installs: List<RegisteredInstall>): String? {
    val matches = installs.filter { install ->
        productCodeFormat.matches(install.productCode) &&
            runCatching { Files.isSameFile(directory, install.location) }.getOrDefault(false)
    }
    return matches.singleOrNull()?.productCode
}

fun main() {
    if (!Platform.isWindows()) return
    val russian = Locale.getDefault().language == "ru"
    try {
        val directory = ProcessHandle.current().info().command().orElse(null)?.let { Path.of(it).parent }
        val upgradeCode = object {}.javaClass.getResourceAsStream("/branding/windows-upgrade-code.txt")
            ?.bufferedReader()?.use { it.readText().trim() }?.let { "{$it}" }
            ?: error("Missing Windows upgrade code")
        val product = directory?.let { productAt(it, findInstalledProducts(upgradeCode)) }
        if (product == null) {
            JOptionPane.showMessageDialog(
                null,
                if (russian) "В этой папке нет установленной копии ToneShelf. Переносную версию можно удалить вместе с её папкой."
                else "This folder does not contain an installed copy of ToneShelf. To remove the portable version, delete its folder.",
                "ToneShelf",
                JOptionPane.INFORMATION_MESSAGE,
            )
            return
        }
        val systemDirectory = CharArray(32_768)
        val length = NativeLibrary.getInstance("kernel32").getFunction("GetSystemDirectoryW", Function.ALT_CONVENTION)
            .invokeInt(arrayOf(systemDirectory, systemDirectory.size))
        check(length in 1 until systemDirectory.size) { "Windows system directory not found" }
        val installer = Path.of(Native.toString(systemDirectory), "msiexec.exe")
        ProcessBuilder(installer.toString(), "/x", product, "/norestart")
            .directory(installer.parent.toFile())
            .start()
    } catch (failure: Exception) {
        JOptionPane.showMessageDialog(
            null,
            if (russian) "Не удалось открыть мастер удаления. Удалите ToneShelf через список приложений Windows."
            else "Could not start the uninstaller. You can remove ToneShelf from Windows Installed apps.",
            "ToneShelf",
            JOptionPane.ERROR_MESSAGE,
        )
    }
}

private fun findInstalledProducts(upgradeCode: String): List<RegisteredInstall> {
    check(productCodeFormat.matches(upgradeCode)) { "Invalid Windows upgrade code" }
    val msi = NativeLibrary.getInstance("msi")
    val enumerate = msi.getFunction("MsiEnumRelatedProductsW", Function.ALT_CONVENTION)
    val query = msi.getFunction("MsiGetProductInfoW", Function.ALT_CONVENTION)
    val installs = mutableListOf<RegisteredInstall>()
    val productCodeBuffer = CharArray(39)
    val pathBuffer = CharArray(32_768)
    var index = 0
    while (true) {
        when (val status = enumerate.invokeInt(arrayOf(WString(upgradeCode), 0, index++, productCodeBuffer))) {
            259 -> return installs // ERROR_NO_MORE_ITEMS
            0 -> {
                val code = Native.toString(productCodeBuffer)
                val length = IntByReference(pathBuffer.size)
                val result = query.invokeInt(arrayOf(WString(code), WString("InstallLocation"), pathBuffer, length))
                if (result == 0 && length.value in 1 until pathBuffer.size) {
                    installs.add(RegisteredInstall(code, Path.of(Native.toString(pathBuffer))))
                }
            }
            else -> error("Windows Installer enumeration failed ($status)")
        }
    }
}
