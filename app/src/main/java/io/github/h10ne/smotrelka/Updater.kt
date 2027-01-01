package io.github.h10ne.smotrelka

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import io.github.h10ne.smotrelka.data.Api
import io.github.h10ne.smotrelka.data.Release
import io.github.h10ne.smotrelka.data.userMessage
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val APK_TYPE = "application/vnd.android.package-archive"

/** Обновление приложения из релизов на GitHub */
class Updater(private val context: Context, private val scope: CoroutineScope, private val api: Api) {
    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object Latest : State
        data class Failed(val message: String) : State
        data class Available(val release: Release) : State

        /** @property progress Доля скачанного от 0 до 1 */
        data class Downloading(val version: String, val progress: Float) : State
        data class Ready(val version: String, val apk: Uri) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set

    /** Установку пора открыть. Из фона Android этого не разрешает, поэтому ждём возвращения в приложение */
    var installPending by mutableStateOf(false)
        private set

    /** Плашка поверх экрана. Появляется, если новая версия нашлась при запуске */
    var bannerVisible by mutableStateOf(false)
        private set

    fun hideBanner() {
        bannerVisible = false
    }

    /** Проверка при запуске: об ошибках молчит, пользователь её не просил */
    fun checkOnStart() {
        scope.launch {
            val found = try {
                findUpdate()
            } catch (_: IOException) {
                null
            }
            if (found == null || state != State.Idle) return@launch
            state = found
            bannerVisible = true
        }
    }

    fun check() {
        state = State.Checking
        scope.launch {
            state = try {
                findUpdate() ?: State.Latest
            } catch (e: IOException) {
                State.Failed(e.userMessage)
            }
        }
    }

    private suspend fun findUpdate(): State? = api.latestRelease()
        ?.takeIf { it.apk != null && isNewer(it.version, BuildConfig.VERSION_NAME) }
        ?.let(State::Available)

    /** Качает системный загрузчик: он продолжает и со свёрнутым приложением, и после обрыва связи */
    fun download(release: Release) {
        val apk = release.apk ?: return
        val version = release.version
        state = State.Downloading(version, 0f)
        scope.launch {
            val manager = context.getSystemService(DownloadManager::class.java)
            context.getExternalFilesDir(null)?.listFiles { file -> file.extension == "apk" }?.forEach { it.delete() }
            val id = manager.enqueue(
                DownloadManager.Request(apk.browserDownloadUrl.toUri())
                    .setTitle("Смотрелка $version")
                    .setMimeType(APK_TYPE)
                    .setDestinationInExternalFilesDir(context, null, "smotrelka-$version.apk"),
            )
            while (state is State.Downloading) {
                delay(300)
                state = progress(manager, id, version)
            }
            installPending = state is State.Ready
        }
    }

    private fun progress(manager: DownloadManager, id: Long, version: String): State =
        manager.query(DownloadManager.Query().setFilterById(id)).use {
            // Загрузку отменили в шторке
            if (!it.moveToFirst()) return State.Idle
            fun column(name: String) = it.getLong(it.getColumnIndexOrThrow(name))
            when (column(DownloadManager.COLUMN_STATUS).toInt()) {
                DownloadManager.STATUS_SUCCESSFUL -> State.Ready(version, manager.getUriForDownloadedFile(id))
                DownloadManager.STATUS_FAILED -> State.Failed("Не удалось скачать обновление")
                else -> {
                    val total = column(DownloadManager.COLUMN_TOTAL_SIZE_BYTES)
                    val loaded = column(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)
                    State.Downloading(version, if (total > 0) loaded.toFloat() / total else 0f)
                }
            }
        }

    /** Открывает системное окно установки. Чужую подпись Android не примет */
    fun install(activity: Context) {
        installPending = false
        val apk = (state as? State.Ready)?.apk ?: return
        activity.startActivity(
            Intent(Intent.ACTION_VIEW).setDataAndType(apk, APK_TYPE).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        )
    }
}

/** Сравнивает версии вида 0.1.0 по числам: 0.10.0 новее 0.9.0 */
fun isNewer(version: String, current: String): Boolean {
    val (new, old) = listOf(version, current).map { text -> text.split('.').map { it.toIntOrNull() ?: 0 } }
    for (i in 0 until maxOf(new.size, old.size)) {
        val difference = new.getOrElse(i) { 0 } - old.getOrElse(i) { 0 }
        if (difference != 0) return difference > 0
    }
    return false
}
