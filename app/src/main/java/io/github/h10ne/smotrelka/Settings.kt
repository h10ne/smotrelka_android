package io.github.h10ne.smotrelka

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.edit
import kotlin.reflect.KProperty

enum class Tab(val title: String) {
    HOME("Главная"), NAVIGATOR("Навигатор"), SUBSCRIPTIONS("Подписки"), SEARCH("Поиск"), YOU("Вы")
}

enum class Theme(val title: String) { SYSTEM("Как в системе"), LIGHT("Светлая"), DARK("Тёмная") }

/** Настройки приложения: изменения сразу видны на экране и сохраняются */
class Settings(context: Context) {
    private val prefs = context.getSharedPreferences("player", Context.MODE_PRIVATE)

    private inner class Saved<T>(initial: T, private val save: SharedPreferences.Editor.(T) -> Unit) {
        private var state by mutableStateOf(initial)

        operator fun getValue(owner: Any?, property: KProperty<*>) = state

        operator fun setValue(owner: Any?, property: KProperty<*>, value: T) {
            state = value
            prefs.edit { save(value) }
        }
    }

    private fun flag(key: String, default: Boolean) = Saved(prefs.getBoolean(key, default)) { putBoolean(key, it) }
    private fun number(key: String, default: Int) = Saved(prefs.getInt(key, default)) { putInt(key, it) }

    private var hiddenTabs by Saved(prefs.getStringSet("hidden_tabs", null).orEmpty().toSet()) { putStringSet("hidden_tabs", it) }

    /** «Вы» скрыть нельзя: там сами настройки */
    val tabs get() = Tab.entries.filter { it == Tab.YOU || it.name !in hiddenTabs }

    fun showTab(tab: Tab, show: Boolean) {
        hiddenTabs = if (show) hiddenTabs - tab.name else hiddenTabs + tab.name
    }

    private var themeIndex by number("theme", 0)
    var theme
        get() = Theme.entries.getOrElse(themeIndex) { Theme.SYSTEM }
        set(value) {
            themeIndex = value.ordinal
        }

    /** Качество, 0 значит «Авто» */
    var wifiQuality by number("quality_wifi", 0)
    var mobileQuality by number("quality_mobile", 0)

    /** Сохранять качество, выбранное в плеере, для текущего типа сети */
    var rememberQuality by flag("remember_quality", true)
    var speed by Saved(prefs.getFloat("speed", 1f)) { putFloat("speed", it) }

    /** Язык звуковой дорожки */
    var audio by Saved(prefs.getString("audio", null) ?: "ru") { putString("audio", it) }
    var autoplay by flag("autoplay", true)

    /** Открывать мини-окно при сворачивании, иначе остаётся только звук */
    var pictureInPicture by flag("pip", true)
    var seekSeconds by number("seek_seconds", 10)
    var brightnessGesture by flag("brightness_gesture", true)
    var volumeGesture by flag("volume_gesture", true)

    /** Сообщать сайту о просмотрах: из них складывается история */
    var saveHistory by flag("save_history", true)

    /** Проверять в фоне новые видео каналов с колокольчиком */
    var notifications by flag("notifications", true)
    var checkMinutes by number("check_minutes", 30)

    /** Разрешение на уведомления просим один раз, дальше только по действию пользователя */
    var askedNotifications by flag("asked_notifications", false)

    /** Вход через VK или Яндекс, который сейчас идёт вне приложения. Система может выгрузить приложение, пока он длится */
    var loginState by Saved(prefs.getString("login_state", null)) { putString("login_state", it) }

    companion object {
        val qualities = listOf(0, 1080, 720, 480, 360)
        // Чаще раза в 15 минут Android фоновые проверки не запускает
        val checkPeriods = listOf(15, 30, 60, 180, 360)
        val seekSteps = listOf(5, 10, 15, 20, 30)
    }
}
