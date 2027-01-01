package io.github.h10ne.smotrelka.ui

import android.annotation.SuppressLint
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.verify.domain.DomainVerificationManager
import android.content.pm.verify.domain.DomainVerificationUserState
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.view.ViewGroup
import android.view.ViewGroup.LayoutParams.MATCH_PARENT
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.autofill.ContentType
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.contentType
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.net.toUri
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.LoginScreen
import io.github.h10ne.smotrelka.Provider
import kotlinx.coroutines.delay

/** Вход по почте, через VK или Яндекс */
@Composable
fun Login(vm: AppViewModel, screen: LoginScreen) = Column(Modifier.fillMaxSize()) {
    /** Страница VK или Яндекса, открытая внутри приложения */
    var inner by remember { mutableStateOf<Uri?>(null) }
    BackBar(vm, "Вход")
    val page = inner
    if (page != null) {
        ProviderPage(vm, page) { inner = null }
        return@Column
    }
    BackHandler(screen.codeSent && !vm.expanded) { screen.editEmail() }
    OpenProvider(screen) { inner = it }
    Column(
        Modifier.fillMaxSize().imePadding().verticalScroll(rememberScrollState()).padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (screen.codeSent) CodeForm(vm, screen) else EmailForm(vm, screen)
    }
}

@Composable
private fun EmailForm(vm: AppViewModel, screen: LoginScreen) {
    val links = LocalUriHandler.current
    Title("Вход в Смотрелку", "Без пароля: пришлём код на почту")
    OutlinedTextField(
        value = screen.email,
        onValueChange = {
            screen.email = it
            screen.error = null
        },
        modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.EmailAddress },
        label = { Text("Электронная почта") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions { vm.sendCode() },
    )
    ErrorText(screen)
    MainButton("Получить код", screen.busy, screen.email.isNotBlank(), vm::sendCode)
    Row(
        Modifier.padding(vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f))
        Secondary(listOf("или через"))
        HorizontalDivider(Modifier.weight(1f))
    }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Provider.entries.forEach { provider ->
            OutlinedButton({ vm.openProvider(provider) }, Modifier.weight(1f).height(48.dp), enabled = !screen.busy) {
                val (letter, color) = when (provider) {
                    Provider.VK -> "VK" to Color(0xFF0077FF)
                    Provider.YANDEX -> "Я" to Color(0xFFFC3F1D)
                }
                Box(Modifier.size(22.dp).background(color, RoundedCornerShape(6.dp)), contentAlignment = Alignment.Center) {
                    Text(letter, color = Color.White, fontSize = 11.sp, lineHeight = 11.sp, fontWeight = FontWeight.Black)
                }
                Spacer(Modifier.width(8.dp))
                Text(provider.title, color = MaterialTheme.colorScheme.onSurface)
            }
        }
    }
    TextButton({ links.openUri("https://smotrelka.su/register") }) { Text("Регистрация по почте на сайте") }
}

@Composable
private fun CodeForm(vm: AppViewModel, screen: LoginScreen) {
    Title("Код из письма", "Отправили на ${screen.email.trim()}. Если письма нет, проверьте «Спам»")
    OutlinedTextField(
        value = screen.code,
        onValueChange = { text ->
            screen.code = text.filter { it in '0'..'9' }.take(6)
            screen.error = null
            if (screen.code.length == 6) vm.confirmCode()
        },
        modifier = Modifier.fillMaxWidth().semantics { contentType = ContentType.SmsOtpCode },
        enabled = !screen.busy,
        label = { Text("Шесть цифр") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword, imeAction = ImeAction.Done),
    )
    ErrorText(screen)
    MainButton("Подтвердить", screen.busy, screen.code.length == 6, vm::confirmCode)
    val wait by produceState(0L, screen.retryAt) {
        do {
            value = screen.retryAt - System.currentTimeMillis() / 1000
            delay(500)
        } while (value > 0)
    }
    TextButton(vm::sendCode, enabled = wait <= 0 && !screen.busy) {
        Text(if (wait > 0) "Отправить ещё раз через ${formatTime(wait * 1000)}" else "Отправить ещё раз")
    }
    TextButton(screen::editEmail, enabled = !screen.busy) { Text("Изменить адрес") }
}

@Composable
private fun Title(title: String, description: String) {
    Text(title, fontSize = 24.sp, fontWeight = FontWeight.Bold)
    Text(description, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
}

@Composable
private fun ErrorText(screen: LoginScreen) {
    screen.error?.let { Text(it, Modifier.fillMaxWidth(), color = MaterialTheme.colorScheme.error, fontSize = 14.sp) }
}

@Composable
private fun MainButton(title: String, busy: Boolean, enabled: Boolean, onClick: () -> Unit) =
    Button(onClick, Modifier.fillMaxWidth().height(48.dp), enabled = enabled && !busy) {
        if (busy) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp) else Text(title)
    }

/** Открывает [LoginScreen.page] в браузере или приложении VK и Яндекса, где пользователь обычно уже вошёл */
@Composable
private fun OpenProvider(screen: LoginScreen, openHere: (Uri) -> Unit) {
    val context = LocalContext.current
    val page = screen.page

    /** Снаружи уже пробовали: раз пользователь снова здесь, вход мог не вернуться в приложение */
    var wentOutside by remember { mutableStateOf(false) }

    fun here() {
        page?.let(openHere)
        screen.page = null
    }

    fun outside() {
        try {
            context.startActivity(Intent(Intent.ACTION_VIEW, page ?: return))
            wentOutside = true
            screen.page = null
        } catch (_: ActivityNotFoundException) {
            here()
        }
    }

    val linkSettings = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (context.opensReturnLinks()) outside()
    }
    LaunchedEffect(page) { if (page != null && !wentOutside && context.opensReturnLinks()) outside() }
    if (page != null && wentOutside) {
        AlertDialog(
            onDismissRequest = { screen.page = null },
            title = { Text("Вход не завершён") },
            text = { Text("Если после входа открылся сайт, а не приложение, войдите прямо здесь") },
            confirmButton = { TextButton(::here) { Text("Войти здесь") } },
            dismissButton = { TextButton(::outside) { Text("Ещё раз") } },
        )
    } else if (page != null && !context.opensReturnLinks()) {
        AlertDialog(
            onDismissRequest = { screen.page = null },
            title = { Text("Вход через приложение") },
            text = {
                Text(
                    "Чтобы VK или Яндекс вернули вас сюда после входа, один раз разрешите открывать ссылки smotrelka.su " +
                        "в этом приложении: «Добавить ссылку», затем отметьте smotrelka.su",
                )
            },
            confirmButton = { TextButton({ linkSettings.launch(linkSettingsIntent(context)) }) { Text("Разрешить") } },
            dismissButton = { TextButton(::here) { Text("Войти здесь") } },
        )
    }
}

/** Страница VK или Яндекса внутри приложения. Ответ для сайта перехватываем, его страниц пользователь не видит */
@SuppressLint("SetJavaScriptEnabled")
@Composable
private fun ProviderPage(vm: AppViewModel, page: Uri, onClose: () -> Unit) {
    var web by remember { mutableStateOf<WebView?>(null) }
    BackHandler(!vm.expanded) { if (web?.canGoBack() == true) web?.goBack() else onClose() }
    AndroidView(
        factory = { context ->
            WebView(context).apply {
                // С размером по содержимому 100vh на странице равен нулю, и вход VK рисуется пустым
                layoutParams = ViewGroup.LayoutParams(MATCH_PARENT, MATCH_PARENT)
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                webViewClient = object : WebViewClient() {
                    override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
                        if (request.url.host != "smotrelka.su") return request.url.scheme != "https"
                        onClose()
                        vm.returnFromProvider(request.url)
                        return true
                    }

                    override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                        if (!request.isForMainFrame) return
                        onClose()
                        vm.login.error = "Не удалось открыть страницу входа. Проверьте интернет"
                    }
                }
                loadUrl(page.toString())
                web = this
            }
        },
        modifier = Modifier.fillMaxSize().imePadding(),
        onRelease = WebView::destroy,
    )
}

/** До Android 12 система сама предложит выбрать приложение, с него нужно разрешение пользователя */
private fun Context.opensReturnLinks(): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    val state = getSystemService(DomainVerificationManager::class.java)?.getDomainVerificationUserState(packageName) ?: return false
    val host = state.hostToStateMap["smotrelka.su"] ?: DomainVerificationUserState.DOMAIN_STATE_NONE
    return state.isLinkHandlingAllowed && host != DomainVerificationUserState.DOMAIN_STATE_NONE
}

private fun linkSettingsIntent(context: Context) = Intent(
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Settings.ACTION_APP_OPEN_BY_DEFAULT_SETTINGS
    else Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
    "package:${context.packageName}".toUri(),
)
