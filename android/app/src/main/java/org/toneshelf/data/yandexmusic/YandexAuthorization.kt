package org.toneshelf.data.yandexmusic

import android.net.Uri
import java.util.UUID

internal data class YandexAccessToken(val token: String, val expiresIn: Long)

internal object YandexAuthorization {
    private const val MUSIC_BROWSER_CLIENT = "23cabbbdc6cd418abb4b39c32c41195d"
    private const val MAX_SESSION_SECONDS = 366L * 24 * 3600

    class Attempt internal constructor(val url: String, private val state: String) {
        fun isCallback(uri: Uri): Boolean =
            uri.scheme == "https" && uri.host == "music.yandex.ru" &&
                uri.path == "/" && uri.port == -1 && uri.userInfo == null &&
                uri.encodedFragment != null

        fun token(uri: Uri): YandexAccessToken? {
            if (!isCallback(uri)) return null
            val result = Uri.Builder().encodedQuery(uri.encodedFragment).build()
            if (result.getQueryParameters("state").singleOrNull() != state) return null
            val value = result.getQueryParameters("access_token").singleOrNull()
                ?.takeIf { it.matches(Regex("[a-zA-Z0-9._~-]{12,2048}")) }
                ?: return null
            val expiresIn = result.getQueryParameter("expires_in")?.toLongOrNull()
                ?.takeIf { it > 0 }?.coerceAtMost(MAX_SESSION_SECONDS) ?: MAX_SESSION_SECONDS
            return YandexAccessToken(value, expiresIn)
        }
    }

    fun begin(): Attempt {
        val state = UUID.randomUUID().toString()
        val url = Uri.parse("https://oauth.yandex.ru/authorize").buildUpon()
            .appendQueryParameter("response_type", "token")
            .appendQueryParameter("client_id", MUSIC_BROWSER_CLIENT)
            .appendQueryParameter("force_confirm", "yes")
            .appendQueryParameter("state", state)
            .build().toString()
        return Attempt(url, state)
    }

    fun allowsNavigation(uri: Uri): Boolean =
        uri.scheme == "https" && uri.userInfo == null && uri.port == -1 &&
            uri.host?.let {
                it == "yandex.ru" || it.endsWith(".yandex.ru") ||
                    it == "yandex.com" || it.endsWith(".yandex.com") || it == "ya.ru" || it.endsWith(".ya.ru")
            } == true
}
