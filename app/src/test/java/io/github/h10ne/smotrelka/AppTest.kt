package io.github.h10ne.smotrelka

import android.app.Application
import android.app.Notification
import android.app.NotificationManager
import android.app.job.JobScheduler
import android.content.ComponentName
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTextReplacement
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipe
import androidx.core.net.toUri
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import io.github.h10ne.smotrelka.data.Api
import io.github.h10ne.smotrelka.player.PlaybackService
import kotlinx.coroutines.runBlocking
import mockwebserver3.Dispatcher
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import mockwebserver3.RecordedRequest
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.Headers
import okhttp3.HttpUrl
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** Проходит по приложению так, как это делает пользователь. Вместо сайта отвечает локальный сервер */
@OptIn(ExperimentalTestApi::class)
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [36], qualifiers = "w400dp-h800dp-xhdpi")
class AppTest {
    @get:Rule
    val compose = createEmptyComposeRule()

    private val server = MockWebServer()
    private lateinit var scenario: ActivityScenario<MainActivity>

    private val channel = """{"id":"c1","name":"Канал Тест","handle":"@test","subscribers_count":734,"videos_count":2,"verified":true}"""
    private fun video(id: String, title: String) =
        """{"id":"$id","title":"$title","duration_formatted":"1:00","comments_count":1,"likes_count":5,"channel":$channel,
        "description":"Глава 0:30","required_support_level":1,"support_accessible":false}"""
    private val lastPage = """"pagination":{"is_last_page":true,"next_page":0}"""

    private fun comment(id: Int, body: String, replies: Int) =
        """{"id":$id,"body":"$body","replies_count":$replies,"author":$channel}"""

    private var signedIn = false
    private var bell = false
    private var release = false
    private val removed = mutableListOf<String>()
    private val session = object : CookieJar {
        override fun loadForRequest(url: HttpUrl) =
            if (signedIn) listOf(Cookie.Builder().name("session").value("1").domain(url.host).build()) else emptyList()

        override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) = Unit
    }

    /** Личные методы сайт отдаёт только с сессией */
    private fun personal(request: RecordedRequest): String? {
        if (request.method != "POST" || request.headers["Cookie"] != "session=1") return null
        return when (request.url.pathSegments.last()) {
            "users.identity" -> """"user":{"id":7,"name":"Зритель","handle":"@me"}"""
            "scoring2.profiles" -> """"profiles":[],"current":{"id":"p1","kind":"adult"},"tracking":{"heartbeat_seconds":10}"""
            "scoring2.feed" -> """"items":[{"video":${video("v5", "Личная рекомендация")},"slot_id":"s"}],"next_cursor":null"""
            "subscriptions.list" -> """"subscriptions":[$channel]"""
            "subscription_feed.list" -> {
                val fresh = video("v6", "Новое у канала").replaceFirst("{", """{"published_at":{"timestamp":${System.currentTimeMillis() / 1000}},""")
                """"videos":[$fresh],$lastPage"""
            }
            "subscriptions.overview" -> """"data":[{"channel_id":"c1","notifications":$bell}]"""
            "subscriptions.toggle_notifications" -> """"subscribed":true""".also { bell = "true" in request.body?.utf8().orEmpty() }
            "watch_later.list" -> """"videos":[${video("v7", "Отложенное видео")}],$lastPage"""
            "watch_history.list" -> """"videos":[${video("v8", "Просмотренное видео")}],$lastPage"""
            "liked_videos.list" -> """"videos":[],$lastPage"""
            "playlists.list" -> """"playlists":[{"id":"p1","title":"Мой плейлист","video_count":3}]"""
            "watch_later.remove" -> """"id":"v7"""".also { removed += request.body?.utf8().orEmpty() }
            else -> null
        }
    }

    private fun redirect(url: String) = MockResponse(code = 307, headers = Headers.headersOf("Location", url))

    private val site = object : Dispatcher() {
        override fun dispatch(request: RecordedRequest): MockResponse {
            val body = when (request.url.pathSegments.last()) {
                "public_feed" -> """"videos":[${video("v1", "Первое видео")},${(10..20).joinToString(",") { video("v$it", "Ролик $it") }}],"next_cursor":null"""
                "public_categories" -> """"categories":[{"id":"games","title":"Игры"}]"""
                "public_navigator" -> """"sections":[{"category":{"id":"games","title":"Игры"},"videos":[${video("v1", "Первое видео")}]}]"""
                "catalog_video.info" -> """"video":${video("v1", "Первое видео")}"""
                "public_video_related" -> """"videos":[${video("v2", "Похожее видео")}]"""
                "public_channel_info" -> """"channel":$channel"""
                "public_channel_videos" -> """"videos":[${video("v3", "Видео канала")}],$lastPage"""
                "channels.search" -> """"channels":[$channel],$lastPage"""
                "videos.search" -> """"videos":[${video("v4", "Найденное видео")}],$lastPage"""
                "videos.suggestions" -> """"videos":[]"""
                "comments.list" ->
                    if (request.url.queryParameter("parent_id") == null) """"comments":[${comment(1, "Отличный ролик", 1)}],$lastPage"""
                    else """"comments":[${comment(2, "Согласен", 0)}],$lastPage"""
                "subscriptions.status" -> """"subscribed":$signedIn,"notifications_enabled":$bell"""
                "auth.send_auth_code" ->
                    if ("me@example.com" in request.body?.utf8().orEmpty()) """"retry_at":${System.currentTimeMillis() / 1000 + 60}"""
                    else return MockResponse(body = """{"ok":false,"error":"invalid_email","retry_at":null}""")
                "start" -> return redirect("https://id.vk.ru/authorize?state=mine")
                "vk" -> return redirect("/home").also { signedIn = true }
                "release" -> return if (release) {
                    MockResponse(body = """{"tag_name":"v99.0.0","assets":[{"name":"a.apk","browser_download_url":"https://example.com/a.apk"}]}""")
                } else {
                    MockResponse(code = 404)
                }
                else -> personal(request) ?: return MockResponse(code = 404, body = """{"ok":false,"error":"not_found"}""")
            }
            return MockResponse(body = """{"ok":true,"error":null,$body}""")
        }
    }

    @Before
    fun start() {
        server.dispatcher = site
        server.start()
        Api.instance = Api(server.url("/api/v1/"), session, server.url("/release").toString())
        // Robolectric не умеет подключаться к MediaSessionService, поэтому видео в этих тестах не играет
        val app = ApplicationProvider.getApplicationContext<Application>()
        shadowOf(app).declareComponentUnbindable(ComponentName(app, PlaybackService::class.java))
        scenario = ActivityScenario.launch(MainActivity::class.java)
    }

    @After
    fun stop() {
        scenario.close()
        server.close()
        Api.instance = Api()
    }

    private fun waitFor(text: String) = compose.waitUntilAtLeastOneExists(hasText(text, substring = true), 10_000)

    private fun waitUntil(condition: () -> Boolean) = compose.waitUntil(5_000) {
        compose.waitForIdle()
        condition()
    }

    private fun tap(text: String) {
        waitFor(text)
        compose.onAllNodesWithText(text, substring = true).onFirst().performClick()
    }

    @Test
    fun `video comments and replies`() {
        waitFor("Первое видео")
        // Лента открывается с начала, а не прокрученной к индикатору загрузки
        compose.onNodeWithText("Первое видео").assertIsDisplayed()
        tap("Первое видео")
        waitFor("Похожее видео")
        // Ролик для спонсоров: плеера нет, есть пояснение
        compose.onNodeWithText("спонсорам", substring = true).assertExists()
        tap("Комментарии")
        waitFor("Отличный ролик")
        tap("1 ответ")
        waitFor("Согласен")
        compose.onNodeWithContentDescription("Закрыть").performClick()
        compose.onAllNodesWithText("Отличный ролик").assertCountEquals(0)
    }

    @Test
    fun `short flick minimizes video and slow drag does not`() {
        tap("Первое видео")
        waitFor("Поделиться")
        val video = compose.onNodeWithContentDescription("Видео")
        video.performTouchInput { swipe(center, center + Offset(0f, 150f), durationMillis = 1500) }
        compose.onNodeWithText("Поделиться").assertExists()
        video.performTouchInput { swipe(center, center + Offset(0f, 150f), durationMillis = 80) }
        compose.onAllNodesWithText("Поделиться").assertCountEquals(0)
        // Плашка сама едет за пальцем, и скорость не должна от этого теряться
        compose.onNodeWithContentDescription("Закрыть").performTouchInput {
            swipe(center, center - Offset(0f, 150f), durationMillis = 80)
        }
        compose.onNodeWithText("Поделиться").assertExists()
    }

    @Test
    fun `search opens channel and back returns to results`() {
        waitFor("Первое видео")
        compose.onNodeWithContentDescription("Поиск").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("тест")
        compose.onNode(hasSetTextAction()).performImeAction()
        waitFor("Найденное видео")
        tap("734 подписчика")
        waitFor("Видео канала")
        compose.onNodeWithContentDescription("Назад").performClick()
        waitFor("Найденное видео")
    }

    private fun returnFromVk(state: String) = scenario.onActivity {
        ViewModelProvider(it)[AppViewModel::class.java].returnFromProvider("https://smotrelka.su/oauth/vk?code=1&state=$state".toUri())
    }

    private fun signInWithVk() {
        tap("Вы")
        compose.onNodeWithText("Войти").performClick()
        tap("VK ID")
        waitFor("Вход через приложение")
        returnFromVk("mine")
        waitFor("Зритель")
    }

    @Test
    fun `sign in opens personal lists`() {
        waitFor("Первое видео")
        signInWithVk()
        // История и плейлисты видны сразу
        waitFor("Просмотренное видео")
        waitFor("Мой плейлист")
        tap("Смотреть позже")
        waitFor("Отложенное видео")
        compose.onNodeWithContentDescription("Ещё").performClick()
        tap("Убрать из списка")
        waitFor("Сохраняйте сюда")
        assertEquals(listOf("""{"id":"v7"}"""), removed)
        compose.onNodeWithContentDescription("Назад").performClick()
        compose.onNodeWithText("Мои подписки").performScrollTo().performClick()
        tap("Канал Тест")
        waitFor("Видео канала")
        waitFor("Вы подписаны")
        tap("Главная")
        waitFor("Личная рекомендация")
        tap("Подписки")
        waitFor("Новое у канала")
    }

    @Test
    fun `bell turns on notifications and settings turn them off`() {
        // ViewModelProvider помнит Application первого теста, а задания и уведомления у каждого свои
        lateinit var app: Application
        scenario.onActivity { app = ViewModelProvider(it)[AppViewModel::class.java].getApplication() }
        val notifications = shadowOf(app.getSystemService(NotificationManager::class.java))
        val jobs = app.getSystemService(JobScheduler::class.java)
        notifications.setNotificationsEnabled(true)
        fun check() = runBlocking { checkNewVideos(app, Api.instance) }

        signInWithVk()
        waitUntil { jobs.allPendingJobs.size == 1 }
        check()
        assertEquals(0, notifications.size())

        compose.onNodeWithText("Мои подписки").performScrollTo().performClick()
        tap("Канал Тест")
        waitFor("Вы подписаны")
        compose.onNodeWithContentDescription("Уведомления о новых видео").performClick()
        waitUntil { bell }
        check()
        val shown = notifications.allNotifications.single()
        assertEquals("Новое у канала", shown.extras.getString(Notification.EXTRA_TEXT))
        // Об одном видео сообщаем один раз
        app.getSystemService(NotificationManager::class.java).cancelAll()
        check()
        assertEquals(0, notifications.size())

        scenario.onActivity { ViewModelProvider(it)[AppViewModel::class.java].open(SettingsScreen) }
        val switch = compose.onNodeWithText("Проверять новые видео в фоне").performScrollTo()
        switch.performClick()
        waitUntil { jobs.allPendingJobs.isEmpty() }
        // Настройки переживают тест, поэтому возвращаем как было
        switch.performClick()
    }

    @Test
    fun `new version banner can be closed`() {
        compose.onAllNodesWithText("Обновить").assertCountEquals(0)
        release = true
        scenario.onActivity { ViewModelProvider(it)[AppViewModel::class.java].updater.checkOnStart() }
        waitFor("Доступна версия 99.0.0")
        compose.onNodeWithText("Обновить").assertIsDisplayed()
        compose.onNodeWithContentDescription("Закрыть").performClick()
        compose.onAllNodesWithText("Обновить").assertCountEquals(0)
    }

    @Test
    fun `site links open pages in the app`() {
        fun link(path: String) = scenario.onActivity {
            ViewModelProvider(it)[AppViewModel::class.java].openLink("https://smotrelka.su$path".toUri())
        }
        link("/@test")
        waitFor("Канал Тест")
        lateinit var vm: AppViewModel
        scenario.onActivity { vm = ViewModelProvider(it)[AppViewModel::class.java] }
        assertTrue(vm.screen is ChannelScreen)
        link("/watch/v1?source=channel")
        assertEquals("v1", vm.watch?.id)
        link("/search?q=test")
        assertEquals("test", vm.search.results?.query)
        // Личный список гостю не показываем
        link("/history")
        compose.waitForIdle()
        assertEquals(vm.you, vm.screen)
    }

    @Test
    fun `foreign sign in link is ignored`() {
        // Вход здесь не начинали
        returnFromVk("other")
        compose.onAllNodesWithText("Вход").assertCountEquals(0)
        tap("Вы")
        compose.onNodeWithText("Войти").performClick()
        tap("VK ID")
        waitFor("Вход через приложение")
        returnFromVk("other")
        waitFor("Не удалось завершить вход")
        assertEquals(false, signedIn)
    }

    @Test
    fun `email sign in asks for the code`() {
        tap("Вы")
        compose.onNodeWithText("Войти").performClick()
        compose.onNode(hasSetTextAction()).performTextInput("new@example.com")
        tap("Получить код")
        waitFor("Аккаунта с такой почтой нет")
        compose.onNode(hasSetTextAction()).performTextReplacement("me@example.com")
        tap("Получить код")
        waitFor("Код из письма")
        waitFor("Отправить ещё раз через")
        tap("Изменить адрес")
        waitFor("Получить код")
    }

    @Test
    fun `hidden tab disappears from the bar`() {
        tap("Вы")
        compose.onNodeWithContentDescription("Настройки").performClick()
        // Вкладка и переключатель с тем же названием
        compose.onAllNodesWithText("Навигатор").assertCountEquals(2)
        compose.onAllNodesWithText("Навигатор").onFirst().performClick()
        compose.onAllNodesWithText("Навигатор").assertCountEquals(1)
        // Настройки переживают тест, поэтому возвращаем как было
        compose.onNodeWithText("Навигатор").performClick()
        compose.onAllNodesWithText("Навигатор").assertCountEquals(2)
    }

    @Test
    fun `navigator opens category`() {
        tap("Навигатор")
        compose.onNodeWithContentDescription("Вся категория").performClick()
        waitFor("Первое видео")
        compose.onNodeWithText("Новые").assertExists()
    }
}
