package pixelplayer.desktop.online

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import me.friwi.jcefmaven.EnumProgress
import pixelplayer.desktop.i18n.tr
import pixelplayer.desktop.platform.WindowsSecret
import java.io.IOException
import java.net.HttpCookie
import java.net.URI
import java.net.URLEncoder
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.time.Duration
import java.util.Base64
import java.util.UUID

/** Signed-in VK profile shown in the UI. */
@Serializable
internal data class VkMusicProfile(val handle: String, val name: String = "", val avatar: String = "")

/** Thrown when VK asks for a two-factor code during login. */
internal class VkLogin2FA(val rememberHash: String, val sid: String) : IOException(tr("Введите код двухфакторной проверки."))

/** Thrown when VK asks to solve a captcha during login. */
internal class VkLoginCaptcha(val captchaSid: String, val imageUrl: String) : IOException(tr("Пройди проверку капчи."))

internal fun epochSeconds() = System.currentTimeMillis() / 1000

internal sealed interface VkBrowserInstallation {
    data object Checking : VkBrowserInstallation
    data object Required : VkBrowserInstallation
    data class Installing(val step: EnumProgress, val percent: Float) : VkBrowserInstallation
    data object Installed : VkBrowserInstallation
    data object Failed : VkBrowserInstallation
    data object Removing : VkBrowserInstallation
    data object RemovalPending : VkBrowserInstallation
    data object RemovalFailed : VkBrowserInstallation
}

internal class VkMusicAccount(private val appDirectory: Path) {
    private val profileFile = appDirectory.resolve("vk-profile.json")
    private val sessionFile = appDirectory.resolve("vk-session.json")
    private val credentialsSecret = WindowsSecret(appDirectory.resolve("vk-credentials.dat"))
    private val cookiesSecret = WindowsSecret(appDirectory.resolve("vk-cookies.dat"))
    private val mutableProfile = MutableStateFlow(readProfile())
    val profile = mutableProfile.asStateFlow()
    @Volatile internal var catalogClient = VkAudioClient(this)
        private set
    private val browserDir = appDirectory.resolve("kcef").toFile()
    private val browserRemoval = appDirectory.resolve(".remove-vk-chromium")
    private val mutableBrowserInstallation = MutableStateFlow<VkBrowserInstallation>(VkBrowserInstallation.Checking)
    val browserInstallation = mutableBrowserInstallation.asStateFlow()

    @Volatile internal var cachedUserId: Long? = readSession()
    private val jar: VkCookieJar get() = vkSharedJar

    init {
        VkJarHolder.jar = vkSharedJar
        runCatching { jar.restore(cookiesSecret.read(VK_COOKIES_ADDRESS)) }
    }

    suspend fun signInStart(login: String, password: String) = login(login, password)

    suspend fun signIn2FA(login: String, password: String, rememberHash: String, sid: String, code: String) =
        login(login, password, rememberHash = rememberHash, twoFaSid = sid, code2Fa = code)

    suspend fun signInCaptcha(login: String, password: String, captchaSid: String, solution: String) =
        login(login, password, captchaSid = captchaSid, captchaKey = solution)

    suspend fun request2FaSms(login: String, sid: String) {
        val init = requestAuthInit()
        runInterruptible(Dispatchers.IO) {
            postForm(
                "https://api.vk.com/method/auth.validatePhone",
                linkedMapOf(
                    "v" to VK_AUTH_VERSION,
                    "client_id" to init.appId,
                    "device_id" to deviceId(),
                    "external_device_id" to "",
                    "service_group" to "",
                    "lang" to "ru",
                    "phone" to login,
                    "auth_token" to init.authToken,
                    "sid" to sid,
                    "allow_callreset" to "1",
                    "access_token" to "",
                ),
            )
        }
    }

    // ------------------------------ QR login (the vk.com login page flow, inside the app) ------------------------------

    /** Generates a fresh QR session: the payload to render and the key for polling. */
    suspend fun qrStart(): VkQrSession = runInterruptible(Dispatchers.IO) {
        debugLog("=== QR START ===")
        val apiToken = vkAnonymTokenBlocking()
        val verificationHash = vkVerificationHashBlocking()
        debugLog("verification_hash: " + verificationHash)
        val auth = vkAuthCodeBlocking(apiToken, verificationHash, forceRegenerate = true)
        VkQrSession(auth.authUrl, auth.authHash, anonymousToken = apiToken)
    }

    /** Polls the QR session state. */
    suspend fun qrPoll(authHash: String, anonymousToken: String, apiVersion: String = "5.126"): VkQrPoll =
        runInterruptible(Dispatchers.IO) {
        val json = vkMethodBlocking(
            "auth.checkAuthCode", "v=$apiVersion",
            linkedMapOf("auth_hash" to authHash, "web_auth" to "1", "anonymous_token" to anonymousToken),
            ruFirst = true,
        )
        val response = json["response"] as? JsonObject
            ?: throw IOException(tr("VK не вернул данные QR-входа."))
        debugLog("poll v=$apiVersion → status=" + vkLong(response, "status"))
        when (vkLong(response, "status")) {
            2L -> VkQrPoll.Confirmed(
                superAppToken = vkString(response, "super_app_token").orEmpty(),
                userId = vkLong(response, "user_id") ?: 0,
            )
            5L -> VkQrPoll.CodeRequired
            else -> VkQrPoll.Waiting
        }
    }

    /**
     * Переход страницы входа после скана: id.vk.com отдаёт свежий HTML состояния
     * qr_auth_scanned, в котором лежит новый анонимный токен для validateAuthCode
     * и дальнейшего поллинга.
     */
    suspend fun qrScanTransition(): String = runInterruptible(Dispatchers.IO) {
        val action = Base64.getEncoder().withoutPadding()
            .encodeToString("{\"name\":\"qr_auth\",\"token\":\"qr_auth_scanned\"}".toByteArray(Charsets.UTF_8))
        val page = get("https://id.vk.ru/auth?isRedesigned=1&action=" + URLEncoder.encode(action, Charsets.UTF_8))
            .ifBlank { get("https://id.vk.com/auth?isRedesigned=1&action=" + URLEncoder.encode(action, Charsets.UTF_8)) }
        // В HTML состояния лежит анонимный токен с префиксом anonym. — им ходят
        // getAuthCode/checkAuthCode/validateAuthCode после скана.
        val token = Regex("anonym\\.eyJ0eXAiOiJKV1QiLCJ[A-Za-z0-9_\\-.]+").find(page)?.value ?: ""
        if (token.isBlank()) throw IOException(tr("Не удалось получить токен после скана QR."))
        token
    }

    private fun vkWebAnonymTokenBlocking(previous: String): String {
        // При первичном получении поля anonymous_token нет вовсе — только при продлении после скана.
        val fields = linkedMapOf(
            "client_secret" to VK_WEB_CLIENT_SECRET,
            "client_id" to VK_WEB_CLIENT_ID,
            "scopes" to VK_WEB_CLIENT_SCOPES,
            "isApiOauthAnonymEnabled" to "false",
            "version" to "1",
            "app_id" to VK_WEB_CLIENT_ID,
        )
        if (previous.isNotBlank()) fields["anonymous_token"] = previous
        val json = postJson("https://login.vk.ru/?act=get_anonym_token", fields)
        val data = json["data"] as? JsonObject
        val token = vkString(data, "access_token").orEmpty()
        if (token.isBlank()) throw IOException(
            tr("Не удалось обновить анонимный токен: {0}", json.toString().take(200))
        )
        return token
    }

    /**
     * Submits the 6-digit code shown by the VK mobile app after the scan.
     * Валидация пробует оба токена; затем поллинг статуса до подтверждения
     * (перебор токенов/зеркал, серверные коды 10 ретраятся).
     */
    suspend fun qrValidateCode(authHash: String, code: String, anonymousToken: String): VkQrConfirmed =
        runInterruptible(Dispatchers.IO) {
        postJson("https://login.vk.ru/?act=connect_internal", linkedMapOf(
            "uuid" to UUID.randomUUID().toString().replace("-", "").take(6),
            "service_group" to "", "device_id" to deviceId(),
            "oauth_version" to "", "version" to "1", "app_id" to VK_HOST_APP_ID,
        ))
        val freshApiToken = vkAnonymTokenBlocking()
        debugLog("=== VALIDATE === T5 len=" + anonymousToken.length + " | fresh len=" + freshApiToken.length)
        val tokenVariants = listOf(
            "токен перехода (id.vk.ru/auth)" to anonymousToken,
            "свежий api-токен" to freshApiToken,
        )
        val results = mutableListOf<String>()
        var workingToken: String? = null
        for ((kind, token) in tokenVariants) {
            try {
                vkMethodBlocking(
                    "auth.validateAuthCode", "v=5.280",
                    linkedMapOf("auth_hash" to authHash, "validation_code" to code, "access_token" to token),
                    ruFirst = true,
                )
                workingToken = token
                break
            } catch (e: VkApiException) {
                results += "validate $kind → ${e.message}"
                debugLog("validate $kind → FAIL ${e.message}")
            } catch (e: IOException) {
                results += "validate $kind → сеть (${e.message})"
                debugLog("validate $kind → сеть FAIL")
            }
        }
        val token = workingToken
            ?: throw IOException("validateAuthCode не принял код:\n" + results.joinToString("\n") +
                "\n\n[DEBUG] дамп сохранён в vk-debug.txt в папке профиля").also {
                runCatching {
                    Files.createDirectories(appDirectory)
                    Files.writeString(appDirectory.resolve("vk-debug.txt"), buildString {
                        appendLine("=== validateAuthCode DEBUG ===")
                        appendLine("T5 (переход): len=" + anonymousToken.length + " prefix=" + anonymousToken.take(30))
                        appendLine("fresh (api): len=" + freshApiToken.length + " prefix=" + freshApiToken.take(30))
                        appendLine("cookie header (api.vk.ru): " + vkSharedJar.header("https://api.vk.ru/method/auth.validateAuthCode"))
                        appendLine("cookie header (vk.ru/al_audio): " + vkSharedJar.header("https://vk.ru/al_audio.php"))
                        appendLine("результаты:")
                        results.forEach { appendLine("  · $it") }
                    })
                }
            }
        // Поллинг до статуса 2 (подтверждено): перебор токенов и зеркал, ретраи серверных ошибок.
        val deadline = System.currentTimeMillis() + 90_000
        var lastError: String? = null
        while (System.currentTimeMillis() < deadline) {
            for (pollToken in listOf(token, anonymousToken).distinct()) {
                for (ru in listOf(true, false)) {
                    try {
                        val json = vkMethodBlocking(
                            "auth.checkAuthCode", "v=5.280",
                            linkedMapOf("auth_hash" to authHash, "web_auth" to "1", "anonymous_token" to pollToken),
                            ruFirst = ru,
                        )
                        val responseObject = json["response"] as? JsonObject
                        when (vkLong(responseObject, "status")) {
                            2L -> {
                                val superAppToken = vkString(responseObject, "super_app_token").orEmpty()
                                if (superAppToken.isBlank()) throw IOException(tr("VK не вернул super_app_token."))
                                return@runInterruptible VkQrConfirmed(
                                    superAppToken = superAppToken,
                                    userId = vkLong(responseObject, "user_id") ?: 0,
                                )
                            }
                            else -> lastError = "status=${vkLong(responseObject, "status")}"
                        }
                    } catch (e: VkApiException) {
                        if (e.accessDenied) throw e
                        lastError = e.message
                    } catch (e: IOException) {
                        lastError = e.message
                    }
                }
            }
            Thread.sleep(2000)
        }
        throw IOException(tr("Статус подтверждения не получен за 90 секунд. Последняя ошибка: {0}", lastError ?: "?"))
    }

    /** Exchanges the confirmed login for the vk.com web session (cookies) used by the music client. */
    suspend fun qrFinish(superAppToken: String) = runInterruptible(Dispatchers.IO) {
        val uuid = UUID.randomUUID().toString().replace("-", "").take(6)
        postJson("https://login.vk.ru/?act=connect_internal", linkedMapOf(
            "uuid" to uuid, "service_group" to "", "device_id" to deviceId(),
            "oauth_version" to "", "version" to "1", "app_id" to VK_HOST_APP_ID,
        ))
        val connect = postJson("https://login.vk.ru/?act=connect_code_auth", linkedMapOf(
            "token" to superAppToken, "uuid" to uuid, "app_id" to VK_HOST_APP_ID,
            "flow_start_state" to "", "is_external_carousel" to "", "oauth_version" to "", "sid" to "",
            "oauth_force_hash" to "0", "is_registration" to "0", "oauth_response_type" to "silent_token",
            "vkid_oauth_hash" to "", "is_oauth_migrated_flow" to "0", "oauth_state" to "",
            "to" to Base64.getEncoder().encodeToString("https://vk.ru".toByteArray()), "version" to "1",
        ))
        val user = ((connect["data"] as? JsonObject)?.get("auth_info") as? JsonObject)?.get("user") as? JsonObject
        val userId = vkLong(user, "id") ?: throw IOException(tr("VK не вернул ID пользователя."))
        val name = listOf(vkString(user, "first_name"), vkString(user, "last_name"))
            .filterNotNull().filter { it.isNotBlank() }.joinToString(" ")
        debugLog("connect_code_auth OK: user=$userId ($name)")
        // POST vk.ru/ обновляет куки веб-сессии — обязательный шаг после connect_code_auth
        // (без него al_audio отвечает ошибкой авторизации). Редирект после него не обязателен.
        postFormLocation("https://vk.ru/", linkedMapOf(), mapOf(
            "Origin" to "https://id.vk.ru", "Referer" to "https://id.vk.ru/",
        ))
        debugCookies("после refresh POST vk.ru", "https://vk.ru/al_audio.php")
        jar.save(cookiesSecret, VK_COOKIES_ADDRESS)
        // Диагностика музыки: оба варианта owner_id, ответ в трассу
        for (owner in listOf("", userId.toString())) {
            runCatching {
                val audioResponse = postForm("https://vk.ru/al_audio.php", linkedMapOf(
                    "al" to "1", "claim" to "0", "act" to "section", "is_layer" to "0",
                    "owner_id" to owner, "section" to "all",
                ), mapOf("X-Requested-With" to "XMLHttpRequest"))
                debugLog("al_audio owner_id='$owner' → " + audioResponse.take(250))
            }
        }
        debugLog("=== QR FINISH END ===")
        cachedUserId = userId
        Files.createDirectories(appDirectory)
        Files.writeString(sessionFile, Json.encodeToString(VkSessionInfo(userId)))
        if (mutableProfile.value == null) {
            VkMusicProfile("id$userId", name).validated()?.let(::updateProfile)
        }
    }

    fun disconnect() {
        updateProfile(null)
        cachedUserId = null
        Files.deleteIfExists(sessionFile)
        jar.clear()
        runCatching { cookiesSecret.clear() }
        runCatching { credentialsSecret.clear() }
    }

    suspend fun checkBrowserInstallation() {
        if (mutableBrowserInstallation.value != VkBrowserInstallation.Checking) return
        val state = withContext(Dispatchers.IO) {
            try {
                if (Files.exists(browserRemoval)) finishBrowserRemoval()
                else if (VkWebLoginWindow.isInstalled(browserDir)) VkBrowserInstallation.Installed
                else VkBrowserInstallation.Required
            } catch (e: Exception) {
                debugLog("Проверка Chromium: ${e.message}")
                VkBrowserInstallation.Failed
            }
        }
        mutableBrowserInstallation.compareAndSet(VkBrowserInstallation.Checking, state)
    }

    suspend fun installBrowser() = withContext(Dispatchers.IO) {
        val previous = mutableBrowserInstallation.value
        if (previous != VkBrowserInstallation.Required && previous != VkBrowserInstallation.Failed) return@withContext
        val starting = VkBrowserInstallation.Installing(EnumProgress.LOCATING, EnumProgress.NO_ESTIMATION)
        if (!mutableBrowserInstallation.compareAndSet(previous, starting)) return@withContext
        try {
            VkWebLoginWindow.install(browserDir) { step, percent ->
                mutableBrowserInstallation.value = VkBrowserInstallation.Installing(step, percent)
            }
            mutableBrowserInstallation.value = VkBrowserInstallation.Installed
        } catch (e: Exception) {
            debugLog("Установка Chromium: ${e.message}")
            mutableBrowserInstallation.value = VkBrowserInstallation.Failed
        }
    }

    suspend fun removeBrowser() = withContext(Dispatchers.IO) {
        val previous = mutableBrowserInstallation.value
        if (previous != VkBrowserInstallation.Installed && previous != VkBrowserInstallation.RemovalFailed) return@withContext
        if (!mutableBrowserInstallation.compareAndSet(previous, VkBrowserInstallation.Removing)) return@withContext
        mutableBrowserInstallation.value = try {
            Files.write(browserRemoval, byteArrayOf(), StandardOpenOption.CREATE, StandardOpenOption.WRITE)
            finishBrowserRemoval()
        } catch (e: IOException) {
            debugLog("Удаление Chromium: ${e.message}")
            VkBrowserInstallation.RemovalFailed
        }
    }

    private fun finishBrowserRemoval(): VkBrowserInstallation = try {
        if (VkWebLoginWindow.remove(browserDir)) {
            Files.deleteIfExists(browserRemoval)
            VkBrowserInstallation.Required
        } else {
            VkBrowserInstallation.RemovalPending
        }
    } catch (e: IOException) {
        debugLog("Удаление Chromium: ${e.message}")
        VkBrowserInstallation.RemovalFailed
    }

    /** Вход через встроенный браузер: настоящая страница vk.ru/login → куки веб-сессии. */
    internal val webLoginStatus = MutableStateFlow<String?>(null)

    suspend fun webLogin(): VkQrConfirmed {
        webLoginStatus.value = null
        // Явный вход через браузер ВСЕГДА открывает окно для свежего QR — даже если
        // сохранённая сессия ещё жива. Тихое восстановление живёт в restoreSession().
        val cookies = try {
            VkWebLoginWindow.openAndCapture(browserDir) { status ->
                debugLog("webLogin окно: $status")
                webLoginStatus.value = status
            }
        } catch (e: VkBrowserNotInstalled) {
            mutableBrowserInstallation.value = VkBrowserInstallation.Required
            throw e
        }
        if (cookies.isEmpty()) throw IOException(tr("Вход отменён."))
        debugLog("webLogin захват: ${cookies.size} кук [" + cookies.joinToString(",") { it.name } + "]" +
            " | remixsid: " + cookies.filter { it.name == "remixsid" }
                .joinToString("; ") { "${it.domain}=${it.value.take(12)}…" })
        jar.importWeb(cookies)
        jar.save(cookiesSecret, VK_COOKIES_ADDRESS)
        // Сразу после ввода кода куки и сессия ещё оседают — al_audio может отвечать "3"
        // несколько секунд. Повторяем проверку, прежде чем объявлять сессию негодной.
        var ownerId: Long? = null
        var authError: IOException? = null
        for (attempt in 1..5) {
            try {
                ownerId = resolveSessionOwner()
                break
            } catch (e: IOException) {
                authError = e
                if (attempt < 5) {
                    debugLog("webLogin: VK не принял сессию (попытка $attempt/5), ждём 3 с")
                    delay(3000)
                }
            }
        }
        val finalOwnerId = ownerId ?: throw (authError
            ?: IOException(tr("Не удалось определить пользователя VK.")))
        debugLog("webLogin owner_id=$finalOwnerId")
        finishWebLogin(finalOwnerId)
        return VkQrConfirmed(superAppToken = "", userId = finalOwnerId)
    }

    /**
     * Тихое восстановление сессии по сохранённым кукам (при старте приложения):
     * без окна и без QR. False — кук нет или они больше не работают.
     */
    suspend fun restoreSession(): Boolean {
        if (jar.notEmpty() && cachedUserId == null) {
            runCatching { resolveSessionOwner() }.getOrNull()?.let { ownerId ->
                debugLog("restoreSession: owner_id=$ownerId по сохранённым кукам")
                finishWebLogin(ownerId)
                return true
            }
        }
        return false
    }

    /**
     * Проверяет веб-сессию запросом личной секции аудио. Ответ payload "3" — VK сессию
     * не принял; иначе owner_id берём из statsMeta.id ответа (remixuid/числовая p/feed
     * надёжно не работают: remixuid отсутствует, p — токен vk1.a, feed отдаёт 302).
     */
    private suspend fun resolveSessionOwner(): Long? {
        val body = runCatching {
            postForm("https://vk.ru/al_audio.php", linkedMapOf(
                "al" to "1", "claim" to "0", "act" to "section", "is_layer" to "0", "section" to "all",
            ), mapOf("X-Requested-With" to "XMLHttpRequest"))
        }.getOrNull() ?: return null.also { debugLog("webLogin: al_audio недоступен") }
        val json = runCatching { Json.parseToJsonElement(
            if (body.startsWith("<!--")) body.removePrefix("<!--") else body) }.getOrNull() as? JsonObject
        val status = (json?.get("payload") as? JsonArray)?.firstOrNull()?.let { it as? JsonPrimitive }?.content
        val ownerId = (json?.get("statsMeta") as? JsonObject)?.get("id")
            ?.let { it as? JsonPrimitive }?.content?.toLongOrNull()?.takeIf { it >= 1000 }
        debugLog("webLogin al_audio → payload[0]=$status, statsMeta.id=$ownerId, ${body.length} байт")
        if (status == "3") throw IOException(tr("VK не принял сессию для музыки — войди заново."))
        if (status != "0") return null
        return ownerId ?: jar.value("remixuid")?.toLongOrNull()?.takeIf { it >= 1000 }
    }

    private fun finishWebLogin(ownerId: Long) {
        cachedUserId = ownerId
        Files.createDirectories(appDirectory)
        Files.writeString(sessionFile, Json.encodeToString(VkSessionInfo(ownerId)))
        if (mutableProfile.value == null) {
            VkMusicProfile("id$ownerId").validated()?.let(::updateProfile)
        }
    }

    // ------------------------------ login flow (as Meridius: VK ID → web cookies) ------------------------------

    private suspend fun login(
        loginValue: String,
        password: String,
        rememberHash: String = "",
        twoFaSid: String = "",
        code2Fa: String = "",
        captchaSid: String = "",
        captchaKey: String = "",
    ) {
        val init = requestAuthInit()
        val response = runInterruptible(Dispatchers.IO) {
            postJson("https://login.vk.com/?act=connect_authorize", linkedMapOf(
                "username" to loginValue,
                "password" to password,
                "auth_token" to init.authToken,
                "sid" to "",
                "uuid" to UUID.randomUUID().toString(),
                "v" to VK_AUTH_VERSION,
                "device_id" to deviceId(),
                "service_group" to "",
                "expire" to "",
                "save_user" to "1",
                "version" to "1",
                "app_id" to init.appId,
                "access_token" to init.authToken,
                "remember_hash" to rememberHash,
                "code_2fa" to code2Fa,
                "captcha_sid" to captchaSid,
                "captcha_key" to captchaKey,
            ), mapOf(
                "Origin" to "https://id.vk.com",
                "Referer" to "https://id.vk.com/",
            ))
        }
        val type = vkString(response, "type")
        when (type) {
            "error" -> {
                val code = vkString(response, "error_code")
                val info = vkString(response, "error_info", "error_description", "error_text")
                    ?: tr("VK ID отклонил вход. Проверь логин и пароль.")
                if (code == "code_invalid" || code == "incorrect_code") {
                    throw VkLogin2FA(
                        rememberHash = vkString(response, "remember_hash").orEmpty(),
                        sid = vkString(response, "sid").orEmpty(),
                    )
                }
                throw IOException(info)
            }
            "captcha" -> throw VkLoginCaptcha(
                captchaSid = vkString(response, "captcha_sid").orEmpty(),
                imageUrl = vkString(response, "captcha_img").orEmpty(),
            )
            "okay" -> {
                val responseData = response["data"] as? JsonObject
                if (vkString(responseData, "response_type") == "need_2fa") {
                    val validate = responseData?.get("validate_info") as? JsonObject
                    throw VkLogin2FA(
                        rememberHash = vkString(validate, "remember_hash").orEmpty(),
                        sid = vkString(validate, "sid").orEmpty(),
                    )
                }
            }
            else -> throw IOException(tr("VK ID вернул неожиданный ответ."))
        }
        runInterruptible(Dispatchers.IO) { get("https://vk.com/feed") }
        jar.save(cookiesSecret, VK_COOKIES_ADDRESS)
        runInterruptible(Dispatchers.IO) {
            credentialsSecret.write(VK_CREDENTIALS_ADDRESS, Json.encodeToString(VkCredentials(loginValue, password)))
        }
        val userId = resolveUserId(response)
        cachedUserId = userId
        Files.createDirectories(appDirectory)
        Files.writeString(sessionFile, Json.encodeToString(VkSessionInfo(userId)))
        if (mutableProfile.value == null) {
            VkMusicProfile("id$userId").validated()?.let(::updateProfile)
        }

    }

    /** Silently restores the web session from stored credentials (Meridius-style auto re-login). */
    suspend fun ensureSession(): Long {
        cachedUserId?.let { if (jar.notEmpty()) return it }
        if (restoreSession()) return checkNotNull(cachedUserId)
        val credentials = savedCredentials() ?: throw IOException(tr("Войди в VK через браузер в настройках."))
        login(credentials.login, credentials.password)
        return checkNotNull(cachedUserId)
    }

    private suspend fun resolveUserId(loginResponse: JsonObject): Long {
        deepFindUserId(loginResponse)?.let { return it }
        val feed = runInterruptible(Dispatchers.IO) { get("https://vk.com/feed") }
        userIdFromHtml(feed)?.let { return it }
        val section = runInterruptible(Dispatchers.IO) {
            postForm("https://vk.ru/al_audio.php", linkedMapOf(
                "act" to "section", "al" to "1", "claim" to "0", "is_layer" to "0",
                "owner_id" to "0", "section" to "all",
            ))
        }
        userIdFromHtml(section)?.let { return it }
        throw IOException(tr("Не удалось определить ID пользователя VK."))
    }

    private suspend fun requestAuthInit(): VkAuthInit {
        val page = runInterruptible(Dispatchers.IO) { get("https://id.vk.com/") }
        val initJson = Regex("window\\.init = (.*?);").find(page)?.groupValues?.get(1)
        val parsed = initJson?.let { runCatching { Json.parseToJsonElement(it) }.getOrNull() }?.asVkObject()
        val auth = parsed?.get("auth") as? JsonObject
        val token = vkString(auth, "access_token").orEmpty()
        if (token.isBlank()) throw IOException(tr("Не удалось начать вход в VK ID. Попробуй ещё раз."))
        val appId = vkString(auth, "host_app_id")?.takeIf { it.all(Char::isDigit) } ?: VK_HOST_APP_ID
        return VkAuthInit(token, appId)
    }

    private suspend fun savedCredentials(): VkCredentials? {
        val stored = runInterruptible(Dispatchers.IO) { credentialsSecret.read(VK_CREDENTIALS_ADDRESS) } ?: return null
        return runCatching { Json.decodeFromString<VkCredentials>(stored) }.getOrNull()
    }

    private fun deviceId(): String {
        val file = appDirectory.resolve("vk-device-id.txt")
        if (Files.isRegularFile(file)) {
            Files.readString(file).trim().takeIf { it.isNotEmpty() }?.let { return it }
        }
        Files.createDirectories(appDirectory)
        val fresh = UUID.randomUUID().toString()
        Files.writeString(file, fresh)
        return fresh
    }

    @Synchronized
    private fun updateProfile(profile: VkMusicProfile?) {
        if (profile == mutableProfile.value) return
        val accountChanged = profile?.handle != mutableProfile.value?.handle
        if (profile == null) Files.deleteIfExists(profileFile)
        else {
            Files.createDirectories(appDirectory)
            val temporary = Files.createTempFile(appDirectory, "vk-profile-", ".tmp")
            try {
                Files.writeString(temporary, Json.encodeToString(profile))
                replaceFile(temporary, profileFile)
            } finally {
                Files.deleteIfExists(temporary)
            }
        }
        if (accountChanged) catalogClient = VkAudioClient(this)
        mutableProfile.value = profile
    }

    private fun debugLog(message: String) {
        runCatching {
            Files.createDirectories(appDirectory)
            val file = appDirectory.resolve("vk-debug.txt")
            // лог диагностический и не должен расти вечно: пережил 256 КБ — оставляем хвост
            if (Files.exists(file) && Files.size(file) > 256_000) {
                val tail = Files.readString(file).takeLast(96_000)
                Files.writeString(file, tail, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)
            }
            Files.writeString(
                file,
                message + "\n",
                StandardOpenOption.CREATE, StandardOpenOption.APPEND,
            )
        }
    }

    /** Отладка воспроизведения (вызывается из VkAudioClient) — пишет в vk-debug.txt. */
    internal fun debug(message: String) = debugLog(message)

    private fun debugCookies(label: String, url: String) {
        debugLog("$label | cookies: " + jar.header(url))
    }

    private fun readProfile(): VkMusicProfile? = runCatching {
        if (Files.size(profileFile) > 16_384) return null
        Json.decodeFromString<VkMusicProfile>(Files.readString(profileFile)).validated()
    }.getOrNull()

    private fun readSession(): Long? = runCatching {
        if (Files.size(sessionFile) > 4_096) return null
        Json.decodeFromString<VkSessionInfo>(Files.readString(sessionFile)).userId
    }.getOrNull()
}

@Serializable
private data class VkCredentials(val login: String, val password: String)

@Serializable
private data class VkSessionInfo(val userId: Long)

private data class VkAuthInit(val authToken: String, val appId: String)

internal fun VkMusicProfile.validated(): VkMusicProfile? {
    if (!Regex("[A-Za-z0-9_.-]{1,64}").matches(handle)) return null
    val image = avatar.takeIf { it.length <= 2048 && vkAvatarUri(it) != null }.orEmpty()
    return copy(name = name.trim().take(128), avatar = image)
}

internal fun vkAvatarUri(url: String): URI? {
    val uri = runCatching { URI(url) }.getOrNull() ?: return null
    val host = uri.host?.lowercase() ?: return null
    val cdn = listOf("userapi.com", "vkuserphoto.ru", "vkuserphoto.com", "vkcdn.ru")
    return uri.takeIf {
        it.scheme == "https" && it.userInfo == null && (it.port == -1 || it.port == 443) &&
            cdn.any { domain -> host == domain || host.endsWith(".$domain") }
    }
}

/**
 * Cookie jar for the VK web session, persisted through DPAPI like other ToneShelf secrets.
 * Ключ — имя куки (как у браузера для одной сессии VK): последнее полученное значение
 * имени выигрывает, дубли с разных поддоменов VK не отправляются.
 */
internal class VkCookieJar {
    private data class Entry(
        val name: String,
        val value: String,
        val domain: String,
        val secure: Boolean,
        val expiresAtMs: Long, // 0 = session cookie
    )

    private val cookies = LinkedHashMap<String, Entry>() // key = name

    /** Все накопленные куки уходят на любой хост семейства VK — как в браузере vk.com. */
    @Synchronized
    fun header(url: String): String {
        if (cookies.isEmpty()) return ""
        val host = runCatching { URI(url) }.getOrNull()?.host?.lowercase() ?: return ""
        val vkHost = host == "vk.com" || host == "vk.ru" || host == "login.vk.com" || host == "login.vk.ru" ||
            host == "id.vk.com" || host == "id.vk.ru" || host.endsWith(".vk.com") || host.endsWith(".vk.ru")
        if (!vkHost) return ""
        val now = System.currentTimeMillis()
        return cookies.values
            .filter { it.expiresAtMs == 0L || it.expiresAtMs > now }
            .joinToString("; ") { "${it.name}=${it.value}" }
    }

    @Synchronized
    fun absorb(url: String, setCookieHeaders: List<String>) {
        val now = System.currentTimeMillis()
        for (headerValue in setCookieHeaders) {
            for (cookie in runCatching { HttpCookie.parse(headerValue) }.getOrDefault(emptyList())) {
                val domain = cookie.domain?.lowercase()?.takeIf { it.isNotBlank() }
                    ?: runCatching { URI(url) }.getOrNull()?.host?.lowercase()
                    ?: continue
                cookies[cookie.name] = Entry(
                    name = cookie.name,
                    value = cookie.value,
                    domain = domain,
                    secure = cookie.secure,
                    expiresAtMs = if (cookie.maxAge > 0) now + cookie.maxAge * 1000 else 0,
                )
            }
        }
    }

    @Synchronized
    fun value(name: String): String? = cookies[name]?.value

    @Synchronized
    fun notEmpty() = cookies.isNotEmpty()

    @Synchronized
    fun clear() = cookies.clear()

    @Synchronized
    fun save(secret: WindowsSecret, address: String) {
        val list = cookies.values.map {
            VkStoredCookie(it.name, it.value, it.domain, it.expiresAtMs / 1000, it.secure)
        }
        val payload = Json.encodeToString(list)
        check(payload.length <= 16_000) { tr("Слишком много кук VK.") }
        secret.write(address, payload)
    }

    @Synchronized
    fun importWeb(entries: List<VkWebCookie>) {
        for (c in entries) {
            cookies[c.name] = Entry(name = c.name, value = c.value, domain = c.domain, secure = true, expiresAtMs = 0)
        }
    }

    @Synchronized
    fun restore(payload: String?) {
        if (payload.isNullOrBlank()) return
        val list = runCatching {
            Json { ignoreUnknownKeys = true }.decodeFromString<List<VkStoredCookie>>(payload)
        }.getOrNull() ?: return
        for (stored in list) {
            cookies[stored.name] = Entry(
                stored.name, stored.value, stored.domain, stored.secure,
                if (stored.expiresAt > 0) stored.expiresAt * 1000 else 0,
            )
        }
    }
}

@Serializable
private data class VkStoredCookie(
    val name: String,
    val value: String,
    val domain: String,
    val expiresAt: Long,
    val secure: Boolean,
)

// ------------------------------ low-level HTTP for the VK web session ------------------------------

private const val VK_COOKIES_ADDRESS = "vk-cookies"
private const val VK_CREDENTIALS_ADDRESS = "vk-credentials"
private const val VK_AUTH_VERSION = "5.189"

/** VK ID app used by the connect_authorize handshake; id.vk.com normally reports this as host_app_id. */
internal const val VK_HOST_APP_ID = "7913379"

/** VK web client used by the login page for anonymous-token refreshes (act=get_anonym_token). */
private const val VK_WEB_CLIENT_ID = "6287487"
private const val VK_WEB_CLIENT_SECRET = "QbYic1K3lEV5kTGiqlq2"
private const val VK_WEB_CLIENT_SCOPES = "audio_anonymous,video_anonymous,photos_anonymous,profile_anonymous"

private val vkWebClient: HttpClient = HttpClient.newBuilder()
    .connectTimeout(Duration.ofSeconds(12))
    .followRedirects(HttpClient.Redirect.NEVER)
    .build()

/** Single web-session cookie jar (there is one VK account per app instance). */
internal val vkSharedJar = VkCookieJar()
private object VkJarHolder {
    @Volatile var jar: VkCookieJar? = null
}

/** GET with manual redirect following, absorbing Set-Cookie on every hop into the shared jar. */
internal fun get(url: String, hops: Int = 0): String {
    val request = HttpRequest.newBuilder(URI(url))
        .timeout(Duration.ofSeconds(20))
        .header("User-Agent", VK_WEB_UA)
        .header("Accept", "text/html,application/xhtml+xml,application/xml;q=0.9,*/*;q=0.8")
        .apply { val cookie = vkSharedJar.header(url); if (cookie.isNotEmpty()) header("Cookie", cookie) }
        .GET()
        .build()
    val response = vkWebClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
    vkSharedJar.absorb(url, response.headers().allValues("Set-Cookie"))
    response.body().use { body ->
        val status = response.statusCode()
        if (status in 300..399 && hops < 5) {
            val location = response.headers().firstValue("Location").orElse(null) ?: return ""
            return get(URI(url).resolve(location).toString(), hops + 1)
        }
        val bytes = body.readNBytes(VK_HTML_LIMIT + 1)
        if (bytes.size > VK_HTML_LIMIT) throw IOException(tr("VK вернул слишком большую страницу."))
        return bytes.decodeToString()
    }
}

internal fun postFormFull(
    url: String,
    fields: Map<String, String>,
    extraHeaders: Map<String, String> = emptyMap(),
): Pair<Int, String> {
    val request = HttpRequest.newBuilder(URI(url))
        .timeout(Duration.ofSeconds(20))
        .header("User-Agent", VK_WEB_UA)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .apply { val cookie = vkSharedJar.header(url); if (cookie.isNotEmpty()) header("Cookie", cookie) }
        .apply { extraHeaders.forEach { (key, value) -> header(key, value) } }
        .POST(HttpRequest.BodyPublishers.ofString(
            fields.entries.joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, Charsets.UTF_8)}=${URLEncoder.encode(value, Charsets.UTF_8)}"
            }
        ))
        .build()
    val response = vkWebClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
    vkSharedJar.absorb(url, response.headers().allValues("Set-Cookie"))
    val contentType = response.headers().firstValue("Content-Type").orElse("")
    val charsetName = contentType.substringAfter("charset=", "").substringBefore(';').trim()
    val charset = charsetName.takeIf { it.isNotEmpty() }
        ?.let { name -> runCatching { java.nio.charset.Charset.forName(name) }.getOrNull() }
        ?: Charsets.UTF_8
    response.body().use { body ->
        val bytes = body.readNBytes(VK_HTML_LIMIT + 1)
        if (bytes.size > VK_HTML_LIMIT) throw IOException(tr("VK вернул слишком большой ответ."))
        return response.statusCode() to bytes.toString(charset)
    }
}

internal fun postForm(url: String, fields: Map<String, String>, extraHeaders: Map<String, String> = emptyMap()): String =
    postFormFull(url, fields, extraHeaders).second

internal fun postJson(url: String, fields: Map<String, String>, extraHeaders: Map<String, String> = emptyMap()): JsonObject {
    val text = postForm(url, fields, extraHeaders)
    return runCatching { Json.parseToJsonElement(text) }.getOrNull() as? JsonObject
        ?: throw IOException(tr("VK ID вернул неожиданный ответ."))
}

/** POST that returns only the redirect Location (used by the final QR web-session exchange). */
internal fun postFormLocation(url: String, fields: Map<String, String>, extraHeaders: Map<String, String> = emptyMap()): String? {
    val request = HttpRequest.newBuilder(URI(url))
        .timeout(Duration.ofSeconds(20))
        .header("User-Agent", VK_WEB_UA)
        .header("Content-Type", "application/x-www-form-urlencoded")
        .apply { val cookie = vkSharedJar.header(url); if (cookie.isNotEmpty()) header("Cookie", cookie) }
        .apply { extraHeaders.forEach { (key, value) -> header(key, value) } }
        .POST(HttpRequest.BodyPublishers.ofString(
            fields.entries.joinToString("&") { (key, value) ->
                "${URLEncoder.encode(key, Charsets.UTF_8)}=${URLEncoder.encode(value, Charsets.UTF_8)}"
            }
        ))
        .build()
    val response = vkWebClient.send(request, HttpResponse.BodyHandlers.ofInputStream())
    vkSharedJar.absorb(url, response.headers().allValues("Set-Cookie"))
    response.body().use { }
    return response.headers().firstValue("Location").orElse(null)
}

private const val VK_WEB_UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/158.0.0.0 Safari/537.36"
private const val VK_HTML_LIMIT = 8 * 1024 * 1024

// --------------------------------- JSON helpers shared with VkAudioApi ---------------------------------

internal fun JsonElement?.asVkObject(): JsonObject? = this as? JsonObject

internal fun vkString(source: JsonObject?, vararg keys: String): String? {
    for (key in keys) {
        val value = source?.get(key)
        if (value is JsonPrimitive) return value.content.takeIf { it.isNotBlank() }
    }
    return null
}

internal fun vkLong(source: JsonObject?, key: String): Long? = when (val value = source?.get(key)) {
    is JsonPrimitive -> value.content.toLongOrNull()
    else -> null
}

internal fun deepFindUserId(element: JsonElement?): Long? {
    val queue = ArrayDeque<JsonElement>()
    element?.let { queue.add(it) }
    val keys = setOf("user_id", "userID", "uid")
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        when (current) {
            is JsonObject -> for ((key, value) in current) {
                if (key in keys && value is JsonPrimitive) {
                    value.content.toLongOrNull()?.takeIf { it in 1..9_999_999_999 }?.let { return it }
                }
                if (value is JsonObject || value is JsonArray) queue.add(value)
            }
            is JsonArray -> queue.addAll(current)
            else -> Unit
        }
    }
    return null
}

internal fun userIdFromHtml(html: String): Long? {
    if (html.length > VK_HTML_LIMIT) return null
    val patterns = listOf(
        Regex(""""user_id"\s*:\s*(\d{3,12})"""),
        Regex("""vk\.id\s*=\s*(\d{3,12})"""),
        Regex("""AudioPage\.init\(\{"owner_id"\s*:\s*(\d{3,12})"""),
        Regex(""""owner_id"\s*:\s*(\d{3,12})"""),
        Regex(""""uid"\s*:\s*(\d{3,12})"""),
    )
    for (pattern in patterns) {
        pattern.find(html)?.groupValues?.get(1)?.toLongOrNull()?.let { return it }
    }
    return null
}

internal fun vkUnescape(text: String): String {
    if (!text.contains('&')) return text
    return text.replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
        .replace("&nbsp;", " ")
        .replace(Regex("&#x([0-9a-fA-F]{1,6});")) { it.groupValues[1].toInt(16).toChar().toString() }
        .replace(Regex("&#(\\d{1,7});")) { runCatching { it.groupValues[1].toInt().toChar() }.getOrNull()?.toString() ?: "" }
}

// ------------------------------ QR protocol helpers ------------------------------

internal class VkQrSession(val authUrl: String, val authHash: String, val anonymousToken: String)

internal data class VkQrConfirmed(val superAppToken: String, val userId: Long)

internal sealed interface VkQrPoll {
    data object Waiting : VkQrPoll
    data object CodeRequired : VkQrPoll
    data class Confirmed(val superAppToken: String, val userId: Long) : VkQrPoll
}

private fun vkQrHeaders(): Map<String, String> = mapOf(
    "Origin" to "https://id.vk.ru",
    "Referer" to "https://id.vk.ru/",
)

private fun vkMethodBlocking(
    method: String,
    versionQuery: String,
    fields: Map<String, String>,
    ruFirst: Boolean = true,
    extraHeaders: Map<String, String> = vkQrHeaders(),
): JsonObject {
    var lastError: IOException? = null
    val hosts = if (ruFirst) listOf("api.vk.ru", "api.vk.com") else listOf("api.vk.com", "api.vk.ru")
    for (host in hosts) {
        val url = "https://$host/method/$method?$versionQuery&client_id=$VK_HOST_APP_ID"
        try {
            val (status, body) = postFormFull(url, fields, extraHeaders)
            if (status != 200) throw IOException(tr("VK API {0} → HTTP {1}: {2}", method, status, body.take(200)))
            val json = runCatching { Json.parseToJsonElement(body) }.getOrNull().asVkObject()
                ?: throw IOException(tr("VK API {0} → не JSON: {1}", method, body.take(200)))
            val error = json["error"] as? JsonObject
            if (error != null) {
                val code = vkLong(error, "error_code")?.toInt() ?: 0
                throw VkApiException(code, tr("VK API {0} (код {1}): {2}", method, code, error.toString().take(250)))
            }
            return json
        } catch (e: VkApiException) {
            if (e.code != 10) throw e // Internal server error — пробуем зеркало
            lastError = e
        } catch (e: IOException) {
            lastError = e
        }
    }
    throw lastError ?: IOException(tr("Не удалось выполнить вход через QR. Попробуй ещё раз."))
}

private fun vkAnonymTokenBlocking(previous: String = ""): String {
    val json = postJson("https://api.vk.ru/method/auth.getAnonymToken?v=5.276&client_id=$VK_HOST_APP_ID",
        linkedMapOf("client_id" to VK_HOST_APP_ID, "access_token" to previous))
    val token = vkString(json["response"] as? JsonObject, "token").orEmpty()
    if (token.isBlank()) throw IOException(
        tr("Не удалось начать вход через QR: {0}", json.toString().take(200))
    )
    return token
}

private fun vkVerificationHashBlocking(): String {
    val json = vkMethodBlocking("auth.getQrAuthData", "v=5.276", linkedMapOf(
        "app_id" to VK_HOST_APP_ID, "origin" to "https://vk.ru", "app_settings" to "", "uuid" to "",
        "scope" to "", "scope_string" to "", "oauth_version" to "", "scheme" to "", "http_referer" to "",
        "http_origin" to "", "lang" to "0", "access_token" to "",
    ))
    val direct = vkString(json["response"] as? JsonObject, "code_auth_verification_hash")
    ?: deepFindString(json, "verification_hash").orEmpty()
    return direct
}

private fun vkAuthCodeBlocking(anonymousToken: String, verificationHash: String, forceRegenerate: Boolean): VkAuthCode {
    val json = postJson("https://api.vk.ru/method/auth.getAuthCode?v=5.126&client_id=$VK_HOST_APP_ID",
        linkedMapOf(
            "device_name" to deviceName(), "auth_code_flow" to "0", "verification_hash" to verificationHash,
            "force_regenerate" to if (forceRegenerate) "1" else "0", "anonymous_token" to anonymousToken,
            "is_switcher_flow" to "",
        ))
    val response = json["response"] as? JsonObject ?: throw IOException(tr("VK не вернул данные QR-входа."))
    val authUrl = vkString(response, "auth_url").orEmpty()
    val authHash = vkString(response, "auth_hash").orEmpty()
    if (authUrl.isBlank() || authHash.isBlank()) throw IOException(tr("VK не вернул данные QR-входа."))
    return VkAuthCode(authUrl, authHash)
}

private data class VkAuthCode(val authUrl: String, val authHash: String)

private fun deviceName(): String {
    val arch = System.getProperty("os.arch", "x64")
    return "${System.getProperty("os.name", "Windows")}; ${if (arch.contains("64")) "Win64; x64" else arch}"
}

private fun deepFindString(element: JsonElement?, key: String): String? {
    val queue = ArrayDeque<JsonElement>()
    element?.let { queue.add(it) }
    while (queue.isNotEmpty()) {
        val current = queue.removeFirst()
        when (current) {
            is JsonObject -> for ((name, value) in current) {
                if (name == key && value is JsonPrimitive) return value.content.takeIf { it.isNotBlank() }
                if (value is JsonObject || value is JsonArray) queue.add(value)
            }
            is JsonArray -> queue.addAll(current)
            else -> Unit
        }
    }
    return null
}
