package io.github.h10ne.smotrelka.data

import android.annotation.SuppressLint
import android.content.Context
import android.webkit.WebView
import android.webkit.WebViewClient
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONArray
import org.json.JSONObject

/**
 * Подтверждает код из письма на невидимой странице сайта: cookie сессии ставит она сама, открытого метода для этого нет
 * @param email Почта, на которую пришёл код
 * @param code Шесть цифр
 * @return Текст ошибки с сайта или null, если код подошёл
 */
@SuppressLint("SetJavaScriptEnabled")
suspend fun confirmCode(context: Context, email: String, code: String): String? = withContext(Dispatchers.Main) {
    require(code.length == 6 && code.all { it in '0'..'9' })
    val web = try {
        WebView(context)
    } catch (e: RuntimeException) {
        throw IOException("WebView is unavailable", e)
    }
    try {
        web.settings.javaScriptEnabled = true
        web.settings.domStorageEnabled = true
        web.webViewClient = WebViewClient()
        // Страница кода берёт почту из sessionStorage, туда её кладёт предыдущий шаг входа
        val start = "sessionStorage.setItem('auth.pendingEmail', ${JSONObject.quote(email)});location.replace('/login/code?mode=login')"
        fun open() = web.loadDataWithBaseURL("https://smotrelka.su/", "<script>$start</script>", "text/html", "utf-8", null)
        open()
        val result = withTimeoutOrNull(25.seconds) {
            var sent = false
            var waiting = 0
            while (true) {
                delay(300)
                // Отправленный код повторять нельзя: он одноразовый
                if (!sent && ++waiting % 27 == 0) open()
                // При смене страницы WebView может потерять скрипт и не ответить никогда
                val (state, error) = withTimeoutOrNull(1.seconds) { web.run(submitScript(code)) } ?: continue
                when {
                    state == "sent" -> sent = true
                    // После верного кода сайт сам уходит со страницы
                    state == "away" && sent -> return@withTimeoutOrNull ""
                    state == "error" -> return@withTimeoutOrNull error
                }
            }
            @Suppress("UNREACHABLE_CODE") ""
        } ?: throw IOException("Code page did not answer")
        result.ifEmpty { null }
    } finally {
        web.destroy()
    }
}

private fun submitScript(code: String) = """
    (() => {
      if (location.pathname !== '/login/code') return ['away', ''];
      if (!window.codeSent) {
        const input = document.getElementById('magicCode');
        if (!input || input.disabled) return ['wait', ''];
        window.codeSent = true;
        Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, '$code');
        input.dispatchEvent(new Event('input', { bubbles: true }));
        return ['sent', ''];
      }
      const alert = document.querySelector('form [role=alert]');
      return alert ? ['error', alert.innerText] : ['sent', ''];
    })()
"""

private suspend fun WebView.run(script: String): Pair<String, String> = suspendCancellableCoroutine { continuation ->
    evaluateJavascript(script) {
        // Пока страница меняется, вместо ответа приходит null
        val answer = if (it.startsWith("[")) JSONArray(it) else JSONArray(listOf("wait", ""))
        continuation.resume(answer.getString(0) to answer.getString(1))
    }
}
