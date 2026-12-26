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
import org.cef.handler.CefLoadHandler.ErrorCode
import org.cef.handler.CefLoadHandlerAdapter
import java.awt.EventQueue
import java.awt.KeyboardFocusManager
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
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference
import javax.swing.JFrame
import javax.swing.JButton
import javax.swing.Timer
import javax.swing.WindowConstants
import kotlinx.coroutines.CancellableContinuation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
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

internal fun isVkWebHost(domain: String): Boolean {
    val host = domain.trimStart('.').lowercase()
    return host == "vk.ru" || host == "vk.com" || host.endsWith(".vk.ru") || host.endsWith(".vk.com")
}

internal class VkBrowserSession(val userId: Long, val cookies: List<VkWebCookie>)

internal fun vkBrowserUserId(response: String): Long? =
    vkLong(Json.parseToJsonElement(response).asVkObject()?.objectAt("result"), "value")?.takeIf { it > 0 }

internal fun vkBrowserMusicCookies(response: String): List<VkWebCookie>? {
    val items = Json.parseToJsonElement(response).asVkObject()?.get("cookies") as? JsonArray ?: return null
    val cookies = items.mapNotNull { item ->
        val cookie = item.asVkObject() ?: return@mapNotNull null
        val name = cookie.stringAt("name") ?: return@mapNotNull null
        val value = cookie.stringAt("value") ?: return@mapNotNull null
        val domain = cookie.stringAt("domain") ?: return@mapNotNull null
        if (!domain.trimStart('.').equals("vk.ru", true)) return@mapNotNull null
        VkWebCookie(name, value, domain)
    }.distinctBy { it.name }
    return cookies.takeIf { list -> list.any { it.name == "remixsid" && it.value.length > 40 } }
}

private val vkBrowserUserQuery = buildJsonObject {
    put("expression", """
        (async () => {
            if (location.origin !== "https://vk.ru" || /^\/(login|join|auth)(\/|$)/.test(location.pathname)) return null;
            const currentId = Number(globalThis.vk?.id);
            if (Number.isSafeInteger(currentId) && currentId > 0) return currentId;
            const response = await fetch("/al_audio.php", {
                method: "POST",
                headers: {
                    "Content-Type": "application/x-www-form-urlencoded",
                    "X-Requested-With": "XMLHttpRequest"
                },
                body: "al=1&claim=0&act=section&is_layer=0&section=all"
            });
            if (!response.ok) return null;
            const result = JSON.parse((await response.text()).replace(/^<!--/, ""));
            return String(result.payload?.[0]) === "0" ? Number(result.statsMeta?.id) || null : null;
        })()
    """.trimIndent())
    put("awaitPromise", true)
    put("returnByValue", true)
}.toString()

private const val vkBrowserCookieQuery = """{"urls":["https://vk.ru/al_audio.php"]}"""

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

    suspend fun openAndCapture(installDir: File, onStatus: (String) -> Unit): VkBrowserSession =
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
        continuation: CancellableContinuation<VkBrowserSession>,
        onStatus: (String) -> Unit,
        app: CefApp,
    ) {
        val owner = KeyboardFocusManager.getCurrentKeyboardFocusManager().activeWindow
        val window = JFrame("Вход ВКонтакте")
        val continueButton = JButton(tr("Проверить выбранный аккаунт VK"))
        window.contentPane.add(continueButton, java.awt.BorderLayout.SOUTH)
        val client = app.createClient()
        val openTimer = Timer(200, null)
        val timer = Timer(2000, null)
        var context: CefRequestContext? = null
        var browser: CefBrowser? = null
        var closed = false
        var checking = false
        var observedUser: Long? = null

        fun closeWindow() {
            if (closed) return
            closed = true
            timer.stop()
            openTimer.stop()
            try {
                client.dispose()
            } finally {
                context?.dispose()
                window.dispose()
            }
        }

        fun complete(result: Result<VkBrowserSession>) {
            if (closed) return
            closeWindow()
            if (continuation.isActive) continuation.resumeWith(result)
        }

        try {
            timer.addActionListener {
                if (closed || checking || !continuation.isActive) return@addActionListener
                val browser = browser ?: return@addActionListener
                val location = runCatching { URI(browser.url) }.getOrNull()
                val tools = browser.devToolsClient
                if (location?.host != "vk.ru" || location.path == "/login" || tools == null) {
                    timer.stop()
                    continueButton.isEnabled = true
                    return@addActionListener
                }
                checking = true
                tools.executeDevToolsMethod("Runtime.evaluate", vkBrowserUserQuery)
                    .thenCompose<VkBrowserSession?> { response ->
                        val userId = vkBrowserUserId(response)
                            ?: return@thenCompose CompletableFuture.completedFuture(null)
                        tools.executeDevToolsMethod("Network.getCookies", vkBrowserCookieQuery)
                            .thenApply { cookies -> vkBrowserMusicCookies(cookies)?.let { VkBrowserSession(userId, it) } }
                    }
                    .orTimeout(6, TimeUnit.SECONDS)
                    .whenComplete { session, _ ->
                        EventQueue.invokeLater {
                            checking = false
                            if (!closed && continuation.isActive) {
                                // Allow redirects to settle before committing the selected identity.
                                if (session != null && observedUser == session.userId) {
                                    complete(Result.success(session))
                                } else if (session == null) {
                                    timer.stop()
                                    continueButton.isEnabled = true
                                }
                                observedUser = session?.userId
                            }
                        }
                    }
            }
            client.addLoadHandler(object : CefLoadHandlerAdapter() {
                override fun onLoadEnd(browser: CefBrowser, frame: CefFrame?, status: Int) {
                    if (frame?.isMain != true) return
                    val host = runCatching { URI(frame.url).host }.getOrNull()
                    if (host != null && isVkWebHost(host)) {
                        EventQueue.invokeLater { if (!closed) onStatus("Страница входа VK: HTTP $status") }
                    }
                }

                override fun onLoadError(browser: CefBrowser, frame: CefFrame?, code: ErrorCode, text: String?, url: String?) {
                    if (frame?.isMain != true || code == ErrorCode.ERR_ABORTED) return
                    EventQueue.invokeLater { if (!closed) onStatus("Ошибка загрузки страницы входа VK: ${code.name}") }
                }
            })
            window.setSize(1100, 760)
            window.setLocationRelativeTo(owner)
            window.defaultCloseOperation = WindowConstants.DO_NOTHING_ON_CLOSE
            window.addWindowListener(object : WindowAdapter() {
                override fun windowClosing(e: WindowEvent) {
                    complete(Result.failure(IOException(tr("Вход отменён."))))
                }
            })
            continuation.invokeOnCancellation { EventQueue.invokeLater { closeWindow() } }
            // The first client starts the native runtime asynchronously.
            val deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10)
            openTimer.addActionListener {
                if (closed || !continuation.isActive) return@addActionListener
                try {
                    val isolated = CefRequestContext.createContext(null)
                    if (isolated == null) {
                        if (System.nanoTime() >= deadline) {
                            complete(Result.failure(IOException(tr("Не удалось запустить Chromium."))))
                        }
                        return@addActionListener
                    }
                    context = isolated
                    check(!isolated.isGlobal)
                    openTimer.stop()
                    val created = client.createBrowser("https://vk.ru/login", false, false, isolated)
                    browser = created
                    window.contentPane.add(created.uiComponent)
                    window.isVisible = true
                    // Let the user finish selecting an account in VK before checking it.
                    continueButton.addActionListener {
                        observedUser = null
                        continueButton.isEnabled = false
                        timer.initialDelay = 0
                        timer.start()
                    }
                    onStatus("Отсканируй QR приложением ВК или войди любым способом")
                } catch (failure: Exception) {
                    complete(Result.failure(failure))
                }
            }
            openTimer.start()
        } catch (failure: Exception) {
            closeWindow()
            throw failure
        }
    }
}
