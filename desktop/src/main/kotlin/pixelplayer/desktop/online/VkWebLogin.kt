package pixelplayer.desktop.online

import com.sun.jna.Platform
import me.friwi.jcefmaven.CefAppBuilder
import me.friwi.jcefmaven.CefBuildInfo
import me.friwi.jcefmaven.EnumPlatform
import me.friwi.jcefmaven.EnumProgress
import me.friwi.jcefmaven.impl.step.check.CefInstallationChecker
import org.cef.CefApp
import org.cef.browser.CefBrowser
import org.cef.browser.CefFrame
import org.cef.browser.CefRequestContext
import org.cef.handler.CefDisplayHandlerAdapter
import org.cef.handler.CefLoadHandlerAdapter
import org.cef.network.CefCookieManager
import java.awt.EventQueue
import java.awt.event.WindowAdapter
import java.awt.event.WindowEvent
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.nio.file.FileVisitResult
import java.nio.file.FileVisitResult.CONTINUE
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path
import java.nio.file.SimpleFileVisitor
import java.nio.file.attribute.BasicFileAttributes
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFrame
import javax.swing.Timer
import javax.swing.WindowConstants
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.coroutines.suspendCancellableCoroutine
import pixelplayer.desktop.i18n.tr

internal data class ChromiumPackage(val source: URI, val size: Long?)

internal fun chromiumSources(): List<URI> {
    val builder = CefAppBuilder()
    val platform = EnumPlatform.getCurrentPlatform().identifier
    val build = CefBuildInfo.fromClasspath()
    val version = CefAppBuilder::class.java.getResourceAsStream("/jcefmaven_build_meta.json")
        ?.bufferedReader()?.use { Json.parseToJsonElement(it.readText()).asVkObject()?.stringAt("version") }
    return builder.mirrors.mapNotNull { template ->
        if (version == null && "{mvn_version}" in template) return@mapNotNull null
        URI(template.replace("{platform}", platform).replace("{tag}", build.releaseTag)
            .replace("{mvn_version}", version.orEmpty()))
    }
}

internal suspend fun chromiumPackage(sources: List<URI>): ChromiumPackage? = runInterruptible(Dispatchers.IO) {
    for (source in sources) {
        val size = try {
            val connection = source.toURL().openConnection() as HttpURLConnection
            try {
                connection.requestMethod = "HEAD"
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                connection.contentLengthLong.takeIf { connection.responseCode in 200..299 && it > 0 }
            } finally {
                connection.disconnect()
            }
        } catch (_: IOException) {
            null
        }
        if (size != null) return@runInterruptible ChromiumPackage(source, size)
    }
    sources.firstOrNull()?.let { ChromiumPackage(it, null) }
}

internal data class VkWebCookie(val name: String, val value: String, val domain: String)

internal class VkBrowserNotInstalled : IOException(tr("Для входа в VK Music установи Chromium."))

/**
 * Окно входа через встроенный Chromium (jcefmaven): показывает настоящую страницу
 * vk.ru/login — куар нативно, пользователь входит любым способом. После входа
 * захватываем куки веб-сессии (с ними al_audio отдаёт личную библиотеку — проверено
 * на браузерной сессии).
 */
internal object VkWebLoginWindow {
    private val cefApp = AtomicReference<CefApp?>()
    @Volatile private var closed = false
    private var nativeStartupAttempted = false

    @Volatile
    private var settling = false

    fun isInstalled(installDir: File): Boolean =
        hasBrowserFiles(installDir) && CefInstallationChecker.checkInstallation(installDir)

    @Synchronized
    fun install(installDir: File, onProgress: (EnumProgress, Float) -> Unit) {
        // JCEF checks its version and lock file, so repair a partial runtime even when both are intact.
        if (!hasBrowserFiles(installDir)) Files.deleteIfExists(installDir.resolve("install.lock").toPath())
        CefAppBuilder().apply {
            setInstallDir(installDir)
            setProgressHandler { step, percent -> onProgress(step, percent) }
        }.install()
        if (!isInstalled(installDir)) throw VkBrowserNotInstalled()
    }

    @Synchronized
    fun remove(installDir: File): Boolean {
        // JCEF native libraries may stay loaded until the player process exits.
        if (nativeStartupAttempted) return false
        val target = installDir.toPath().toAbsolutePath().normalize()
        if (Files.notExists(target, NOFOLLOW_LINKS)) return true
        val root = target.parent.toRealPath().resolve(target.fileName)
        Files.walkFileTree(target, object : SimpleFileVisitor<Path>() {
            override fun preVisitDirectory(dir: Path, attrs: BasicFileAttributes): FileVisitResult {
                if (dir.toRealPath() != root.resolve(target.relativize(dir))) {
                    throw IOException("Chromium directory contains a redirected path")
                }
                return CONTINUE
            }

            override fun visitFile(file: Path, attrs: BasicFileAttributes): FileVisitResult {
                Files.delete(file)
                return CONTINUE
            }

            override fun postVisitDirectory(dir: Path, failure: IOException?): FileVisitResult {
                if (failure != null) throw failure
                Files.delete(dir)
                return CONTINUE
            }
        })
        return true
    }

    private fun hasBrowserFiles(installDir: File): Boolean {
        val required = when {
            Platform.isWindows() -> listOf("jcef.dll", "libcef.dll", "jcef_helper.exe")
            Platform.isLinux() -> listOf("libjcef.so", "libcef.so", "jcef_helper")
            else -> return true
        } + listOf("icudtl.dat", "resources.pak")
        return required.all { name -> installDir.resolve(name).let { it.isFile && it.length() > 0 } }
    }

    suspend fun openAndCapture(installDir: File, onStatus: (String) -> Unit): List<VkWebCookie> =
        suspendCancellableCoroutine { continuation ->
            Thread {
                try {
                    val app = getCefApp(installDir)
                    EventQueue.invokeLater {
                        if (!continuation.isActive) return@invokeLater
                        try {
                            showWindow(continuation, onStatus, app)
                        } catch (t: Throwable) {
                            if (continuation.isActive) continuation.resumeWith(Result.failure(t))
                        }
                    }
                } catch (t: Throwable) {
                    if (continuation.isActive) continuation.resumeWith(Result.failure(t))
                }
            }.apply { isDaemon = true }.start()
        }

    suspend fun openYandex(installDir: File): String =
        suspendCancellableCoroutine { continuation ->
            Thread {
                try {
                    val app = getCefApp(installDir)
                    EventQueue.invokeLater {
                        if (continuation.isActive) {
                            try {
                                showYandexWindow(app, continuation)
                            } catch (failure: Exception) {
                                continuation.resumeWith(Result.failure(failure))
                            }
                        }
                    }
                } catch (failure: Exception) {
                    continuation.resumeWith(Result.failure(failure))
                }
            }.apply { isDaemon = true }.start()
        }

    private fun showYandexWindow(app: CefApp, continuation: CancellableContinuation<String>) {
        val window = JFrame(tr("Вход в Яндекс Музыку"))
        val client = app.createClient()
        val context = CefRequestContext.createContext(null)
        val state = UUID.randomUUID().toString()
        var closed = false

        fun closeWindow() {
            if (closed) return
            closed = true
            try {
                client.dispose()
            } finally {
                context.dispose()
                window.dispose()
            }
        }

        fun complete(result: Result<String>) {
            if (closed) return
            closeWindow()
            if (continuation.isActive) continuation.resumeWith(result)
        }

        try {
            client.addDisplayHandler(object : CefDisplayHandlerAdapter() {
                override fun onAddressChange(browser: CefBrowser, frame: CefFrame, url: String) {
                    if (!frame.isMain) return
                    val token = yandexOAuthToken(url, state) ?: return
                    EventQueue.invokeLater { complete(Result.success(token)) }
                }
            })
            val browser = client.createBrowser("$YANDEX_MUSIC_LOGIN&force_confirm=yes&state=$state", false, false, context)
            window.contentPane.add(browser.uiComponent)
            window.setSize(1000, 740)
            window.setLocationRelativeTo(null)
            window.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            window.addWindowListener(object : WindowAdapter() {
                override fun windowClosing(e: WindowEvent) {
                    complete(Result.failure(IOException(tr("Вход отменён."))))
                }
            })
            continuation.invokeOnCancellation { EventQueue.invokeLater { closeWindow() } }
            window.isVisible = true
        } catch (failure: Exception) {
            closeWindow()
            throw failure
        }
    }

    fun close() {
        closed = true
        cefApp.getAndSet(null)?.let { app -> EventQueue.invokeLater { app.dispose() } }
    }

    @Synchronized
    private fun getCefApp(installDir: File): CefApp {
        check(!closed)
        if (!isInstalled(installDir)) throw VkBrowserNotInstalled()
        cefApp.get()?.let { return it }
        val builder = CefAppBuilder().apply {
            setInstallDir(installDir)
            setSkipInstallation(true)
            // The native browser window needs this mode for input on Linux and the message loop on Windows.
            if (Platform.isWindows() || Platform.isLinux()) cefSettings.windowless_rendering_enabled = false
        }
        try {
            nativeStartupAttempted = true
            return builder.build().also {
                cefApp.set(it)
                if (closed) {
                    close()
                    throw IOException(tr("Вход отменён."))
                }
            }
        } catch (e: LinkageError) {
            throw IOException(tr("Не удалось запустить Chromium."), e)
        }
    }

    private fun showWindow(
        continuation: CancellableContinuation<List<VkWebCookie>>,
        onStatus: (String) -> Unit,
        app: CefApp,
    ) {
        val frame = JFrame("Вход ВКонтакте")
        val client = app.createClient()
        val timer = Timer(2000, null)
        var closed = false
        settling = false

        fun closeWindow() {
            if (closed) return
            closed = true
            timer.stop()
            try {
                client.dispose()
            } finally {
                frame.dispose()
            }
        }

        fun complete(result: Result<List<VkWebCookie>>) {
            if (closed) return
            closeWindow()
            if (continuation.isActive) continuation.resumeWith(result)
        }

        fun checkSession() {
            if (closed || !continuation.isActive) return
            visitSessionCookies { cookies ->
                EventQueue.invokeLater { complete(Result.success(cookies)) }
            }
        }

        try {
            // Важно: в памяти Chromium могут остаться куки прошлой сессии (профиль CEF
            // живёт до конца работы приложения). Без очистки браузер сразу «уже залогинен»
            // и захват вернёт старые куки вместо свежего QR. Чистим и списком хостов,
            // и каждую куку по точному имени и пути — deleteCookies асинхронный, поэтому
            // навигацию на vk.ru/login откладываем на секунду.
            runCatching {
                val manager = CefCookieManager.getGlobalManager()
                for (host in listOf("https://vk.ru", "https://vk.com", "https://id.vk.ru",
                                    "https://id.vk.com", "https://login.vk.ru", "https://login.vk.com")) {
                    manager.deleteCookies(host, "")
                }
                manager.visitAllCookies { cookie, _, _, _ ->
                    val domain = cookie.domain.removePrefix(".")
                    manager.deleteCookies("https://$domain${cookie.path}", cookie.name)
                    true
                }
            }
            val browser = client.createBrowser("about:blank", false, false)
            client.addLoadHandler(object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(browser: CefBrowser, frame: CefFrame?, status: Int) {
                    val url = browser.getURL() ?: return
                    if (url.contains("/feed") || url.contains("/index.php") || url.contains("/im")) {
                        EventQueue.invokeLater { checkSession() }
                    }
                }
            })

            frame.contentPane.add(browser.uiComponent)
            frame.setSize(1100, 760)
            frame.setLocationRelativeTo(null)
            frame.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            frame.addWindowListener(object : WindowAdapter() {
                override fun windowClosing(e: WindowEvent) {
                    complete(Result.failure(IOException("Вход отменён.")))
                }
            })
            continuation.invokeOnCancellation { EventQueue.invokeLater { closeWindow() } }
            frame.isVisible = true
            timer.addActionListener { checkSession() }
            timer.start()
            // даём асинхронному deleteCookies секунду, потом открываем страницу входа
            Timer(1000) { browser.loadURL("https://vk.ru/login") }.apply { isRepeats = false }.start()
            onStatus("Отсканируй QR приложением ВК или войди любым способом")
        } catch (failure: Throwable) {
            closeWindow()
            throw failure
        }
    }

    /** Снимает все куки VK; если есть живой remixsid — даём им 2.5 с «дозреть» и снимаем повторно. */
    private fun visitSessionCookies(complete: (List<VkWebCookie>) -> Unit) {
        try {
            val collected = mutableListOf<VkWebCookie>()
            CefCookieManager.getGlobalManager().visitAllCookies { cookie, count, total, _ ->
                if (cookie.domain.contains("vk.")) {
                    collected.add(VkWebCookie(cookie.name, cookie.value, cookie.domain))
                }
                if (count + 1 == total && collected.any {
                        it.name == "remixsid" && it.value.length > 40 && it.value != "DELETED"
                    }) {
                    if (!settling) {
                        settling = true
                        // после ввода кода куки оседают порциями (редиректы login.vk.ru → vk.ru):
                        // повторный снимок забирает дозревший полный набор
                        Timer(2500) { snapshotCookies(collected, complete) }.apply { isRepeats = false }.start()
                    }
                }
                true
            }
        } catch (_: Exception) {
            // сессия ещё не готова — попробуем на следующем тике
        }
    }

    private fun snapshotCookies(fallback: List<VkWebCookie>, complete: (List<VkWebCookie>) -> Unit) {
        try {
            val fresh = mutableListOf<VkWebCookie>()
            CefCookieManager.getGlobalManager().visitAllCookies { cookie, count, total, _ ->
                if (cookie.domain.contains("vk.")) {
                    fresh.add(VkWebCookie(cookie.name, cookie.value, cookie.domain))
                }
                if (count + 1 == total) {
                    complete(if (fresh.any { it.name == "remixsid" && it.value.length > 40 }) fresh else fallback)
                }
                true
            }
        } catch (_: Exception) {
            complete(fallback)
        }
    }
}
