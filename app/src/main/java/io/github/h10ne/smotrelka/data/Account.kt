package io.github.h10ne.smotrelka.data

import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl

/** Cookie, общие со страницей входа в WebView: после входа запросы приложения идут от имени пользователя */
object WebCookies : CookieJar {
    override fun loadForRequest(url: HttpUrl): List<Cookie> =
        manager()?.getCookie(url.toString()).orEmpty().split(';').mapNotNull { Cookie.parse(url, it.trim()) }

    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val manager = manager() ?: return
        cookies.forEach { manager.setCookie(url.toString(), it.toString()) }
    }

    /** Сразу пишет cookie на диск, иначе вход может потеряться при закрытии приложения */
    fun flush() {
        manager()?.flush()
    }

    fun clear() {
        val manager = manager() ?: return
        manager.removeAllCookies(null)
        manager.flush()
        WebStorage.getInstance().deleteAllData()
    }

    // WebView на телефоне может быть отключён или как раз обновляться: тогда работаем без входа
    private fun manager(): CookieManager? = try {
        CookieManager.getInstance()
    } catch (_: RuntimeException) {
        null
    }
}

/** Вошедший пользователь. Все методы вызываются из главного потока */
class Account(private val scope: CoroutineScope, private val api: Api) {
    var user by mutableStateOf<Channel?>(null)
        private set

    /** Профиль зрителя: у одного аккаунта их может быть несколько, сайт помнит выбранный */
    var profile: ViewerProfile? = null
        private set
    var tracking = Tracking()
        private set
    var error by mutableStateOf<String?>(null)
        private set
    val signedIn get() = user != null

    private var job: Job? = null

    init {
        refresh()
    }

    fun refresh(): Job {
        // Старый ответ не должен затереть новый
        job?.cancel()
        return scope.launch { load() }.also { job = it }
    }

    private suspend fun load() {
        error = null
        if (!withContext(Dispatchers.IO) { api.hasSession }) return clear()
        try {
            val user = api.identity().user
            val profiles = api.viewerProfiles()
            this@Account.user = user
            profile = profiles.current
            tracking = profiles.tracking
        } catch (_: ApiException) {
            // Вход истёк или его не было
            clear()
        } catch (e: IOException) {
            error = e.userMessage
        }
    }

    /** Ждёт, пока выяснится, вошёл ли пользователь */
    suspend fun awaitProfile(): ViewerProfile? {
        job?.join()
        return profile
    }

    fun clear() {
        user = null
        profile = null
    }
}
