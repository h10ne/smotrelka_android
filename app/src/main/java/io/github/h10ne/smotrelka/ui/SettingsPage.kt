package io.github.h10ne.smotrelka.ui

import android.content.Intent
import android.provider.Settings as SystemSettings
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.BuildConfig
import io.github.h10ne.smotrelka.Settings
import io.github.h10ne.smotrelka.Tab
import io.github.h10ne.smotrelka.Theme
import io.github.h10ne.smotrelka.Updater
import io.github.h10ne.smotrelka.notificationsAllowed
import io.github.h10ne.smotrelka.player.PlayerState

private const val SOURCE_URL = "https://github.com/h10ne/smotrelka_android"

@Composable
fun SettingsPage(vm: AppViewModel) = Column(Modifier.fillMaxSize()) {
    val settings = vm.settings
    val links = LocalUriHandler.current
    BackBar(vm, "Настройки")
    Column(Modifier.verticalScroll(rememberScrollState()).padding(bottom = 24.dp)) {
        Header("Кнопки нижней панели")
        Tab.entries.filter { it != Tab.YOU }.forEach { tab ->
            SwitchRow(tab.title, tab in settings.tabs) { settings.showTab(tab, it) }
        }

        Header("Качество видео")
        ChoiceRow("По Wi-Fi", Settings.qualities, settings.wifiQuality, ::qualityName) { settings.wifiQuality = it }
        ChoiceRow("По мобильной сети", Settings.qualities, settings.mobileQuality, ::qualityName) { settings.mobileQuality = it }
        SwitchRow("Запоминать выбор в плеере", settings.rememberQuality) { settings.rememberQuality = it }

        Header("Плеер")
        ChoiceRow("Скорость по умолчанию", PlayerState.speeds, settings.speed, ::speedTitle) { settings.speed = it }
        ChoiceRow("Перемотка двойным касанием", Settings.seekSteps, settings.seekSeconds, { "$it с" }) { settings.seekSeconds = it }
        SwitchRow("Яркость свайпом слева", settings.brightnessGesture) { settings.brightnessGesture = it }
        SwitchRow("Громкость свайпом справа", settings.volumeGesture) { settings.volumeGesture = it }
        SwitchRow("Автовоспроизведение", settings.autoplay) { settings.autoplay = it }
        SwitchRow("Мини-окно при сворачивании", settings.pictureInPicture) { settings.pictureInPicture = it }

        Header("Уведомления")
        NotificationSettings(vm)

        Header("Общие")
        ChoiceRow("Тема", Theme.entries, settings.theme, Theme::title) { settings.theme = it }
        SwitchRow("Сохранять историю просмотра", settings.saveHistory) { settings.saveHistory = it }

        Header("О приложении")
        ValueRow("Исходный код", "GitHub") { links.openUri(SOURCE_URL) }
        UpdateRow(vm.updater)
    }
}

@Composable
private fun NotificationSettings(vm: AppViewModel) {
    val settings = vm.settings
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.notificationsAllowed()) }
    LifecycleResumeEffect(Unit) {
        allowed = context.notificationsAllowed()
        onPauseOrDispose { }
    }
    SwitchRow("Проверять новые видео в фоне", settings.notifications) {
        settings.notifications = it
        settings.askedNotifications = false
        vm.updateChecks()
    }
    Text(
        "Уведомления приходят о каналах, у которых включён колокольчик. Push-уведомлений у сайта нет, поэтому приложение " +
            "время от времени просыпается и спрашивает само. Одна проверка длится пару секунд и тратит около 20 КБ, " +
            "раз в 30 минут это до 1 МБ в день и немного заряда. Чем реже проверка, тем меньше расход. " +
            "Без сети и при низком заряде проверок нет.",
        Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        lineHeight = 18.sp,
    )
    if (!settings.notifications) return
    ChoiceRow("Как часто", Settings.checkPeriods, settings.checkMinutes, ::periodName) {
        settings.checkMinutes = it
        vm.updateChecks()
    }
    if (!allowed) {
        ValueRow("Android не разрешает уведомления", "Разрешить") {
            context.startActivity(
                Intent(SystemSettings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(SystemSettings.EXTRA_APP_PACKAGE, context.packageName),
            )
        }
    }
}

@Composable
fun UpdateRow(updater: Updater) {
    val context = LocalContext.current
    val state = updater.state
    val (title, details) = when (state) {
        Updater.State.Idle -> "Проверить обновления" to "Установлена версия ${BuildConfig.VERSION_NAME}"
        Updater.State.Checking -> "Проверяем обновления…" to "Установлена версия ${BuildConfig.VERSION_NAME}"
        Updater.State.Latest -> "Обновлений нет" to "Установлена последняя версия ${BuildConfig.VERSION_NAME}"
        is Updater.State.Failed -> "Проверить обновления" to state.message
        is Updater.State.Available -> "Доступна версия ${state.release.version}" to "Установлена ${BuildConfig.VERSION_NAME}"
        is Updater.State.Downloading -> "Скачиваем версию ${state.version}" to "${(state.progress * 100).toInt()}%"
        is Updater.State.Ready -> "Версия ${state.version} скачана" to "Осталось установить"
    }
    val canCheck = state is Updater.State.Idle || state is Updater.State.Latest || state is Updater.State.Failed
    Row(
        Modifier.fillMaxWidth().clickable(canCheck, onClick = updater::check).padding(horizontal = 24.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title)
            Text(details, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 13.sp)
            if (state is Updater.State.Downloading) {
                LinearProgressIndicator({ state.progress }, Modifier.fillMaxWidth().padding(top = 8.dp))
            }
        }
        if (state is Updater.State.Available) Button({ updater.download(state.release) }) { Text("Обновить") }
        if (state is Updater.State.Ready) Button({ updater.install(context) }) { Text("Установить") }
    }
}

private fun periodName(minutes: Int) = if (minutes < 60) "Раз в $minutes мин" else if (minutes == 60) "Раз в час" else "Раз в ${minutes / 60} ч"

private fun qualityName(quality: Int) = if (quality == 0) "Авто" else "${quality}p"

@Composable
private fun Header(title: String) = Text(
    title,
    Modifier.padding(start = 24.dp, top = 20.dp, bottom = 4.dp),
    color = MaterialTheme.colorScheme.primary,
    fontSize = 14.sp,
    fontWeight = FontWeight.Medium,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun <T> ChoiceRow(title: String, options: List<T>, selected: T, name: (T) -> String, onSelect: (T) -> Unit) {
    var open by remember { mutableStateOf(false) }
    ValueRow(title, name(selected)) { open = true }
    if (open) {
        ModalBottomSheet({ open = false }, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
            Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding()) {
                options.forEach {
                    OptionRow(name(it), it == selected) {
                        onSelect(it)
                        open = false
                    }
                }
            }
        }
    }
}
