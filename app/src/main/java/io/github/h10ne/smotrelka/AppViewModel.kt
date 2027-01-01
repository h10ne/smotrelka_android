package io.github.h10ne.smotrelka

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.util.Patterns
import android.widget.Toast
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.Player
import io.github.h10ne.smotrelka.data.Account
import io.github.h10ne.smotrelka.data.Api
import io.github.h10ne.smotrelka.data.ApiException
import io.github.h10ne.smotrelka.data.Category
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.data.Comment
import io.github.h10ne.smotrelka.data.Page
import io.github.h10ne.smotrelka.data.Pager
import io.github.h10ne.smotrelka.data.Playlist
import io.github.h10ne.smotrelka.data.Reactions
import io.github.h10ne.smotrelka.data.SearchFilters
import io.github.h10ne.smotrelka.data.Section
import io.github.h10ne.smotrelka.data.SeekPreviews
import io.github.h10ne.smotrelka.data.Subscription
import io.github.h10ne.smotrelka.data.Video
import io.github.h10ne.smotrelka.data.WebCookies
import io.github.h10ne.smotrelka.data.confirmCode
import io.github.h10ne.smotrelka.data.userMessage
import io.github.h10ne.smotrelka.player.PlayerState
import io.github.h10ne.smotrelka.player.WatchSession
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Экран хранит свои данные и прокрутку сам, поэтому «Назад» возвращает ровно туда, где были */
sealed class Screen

class HomeScreen(private val scope: CoroutineScope, private val api: Api, private val account: Account) : Screen() {
    var listState by mutableStateOf(LazyListState())
        private set
    var categories by mutableStateOf(emptyList<Category>())
        private set
    var selected by mutableStateOf(ALL)
        private set
    var videos by mutableStateOf(pager(ALL))
        private set

    fun loadCategories() {
        if (categories.isNotEmpty()) return
        scope.launch {
            // Без категорий лента всё равно работает, поэтому ошибку не показываем
            try {
                categories = api.categories().categories
            } catch (_: IOException) {
            }
        }
    }

    fun select(category: Category) {
        if (category.id == selected.id) return
        selected = category
        reload()
    }

    /** После входа и выхода лента другая */
    fun reload() {
        listState = LazyListState()
        videos = pager(selected)
    }

    private fun pager(category: Category): Pager<Video> {
        val id = category.id.takeIf { category != ALL && category != RECENT }
        val sort = RECENT.id.takeIf { category == RECENT }
        var personal = false
        return Pager(scope, Video::id) { cursor ->
            if (cursor == null) personal = account.awaitProfile() != null
            if (personal) {
                val page = api.personalFeed(id, sort, cursor)
                // У нового профиля рекомендаций может ещё не быть, тогда показываем общую ленту
                if (cursor != null || page.items.isNotEmpty()) return@Pager Page(page.items.map { it.video }, page.nextCursor)
                personal = false
            }
            val page = api.feed(id, sort, cursor)
            Page(page.videos, page.nextCursor)
        }
    }

    companion object {
        val ALL = Category("all", "Все")
        val RECENT = Category("recently_uploaded", "Новые")
    }
}

class NavigatorScreen(scope: CoroutineScope, api: Api) : Screen() {
    val listState = LazyListState()
    val sections = Pager<Section>(scope, { it.category.id }) { Page(api.sections().sections, null) }
}

class SubscriptionsScreen(private val scope: CoroutineScope, private val api: Api) : Screen() {
    var listState by mutableStateOf(LazyListState())
        private set
    var channels by mutableStateOf(channels())
        private set
    var videos by mutableStateOf(videos())
        private set

    fun reload() {
        listState = LazyListState()
        channels = channels()
        videos = videos()
    }

    private fun channels() = Pager(scope, Channel::id) { Page(api.subscriptions().subscriptions, null) }

    private fun videos() = Pager(scope, Video::id) {
        val page = api.subscriptionFeed(it)
        Page(page.videos, page.pagination.next)
    }
}

/** Вкладка «Вы» с личными списками */
class YouScreen(private val scope: CoroutineScope, private val api: Api) : Screen() {
    val scroll = ScrollState(0)
    val history = library("watch_history", "История", "Здесь появятся просмотренные видео", removable = true)
    val watchLater =
        library("watch_later", "Смотреть позже", "Сохраняйте сюда видео, чтобы посмотреть их потом", removable = true)
    val liked = library("liked_videos", "Понравившиеся", "Здесь появятся видео, которым вы поставили лайк", removable = false)
    val playlists = Pager(scope, Playlist::id) { Page(api.playlists().playlists, null) }

    private val pagers get() = listOf(history.videos, watchLater.videos, liked.videos, playlists)

    fun refresh() = pagers.forEach { it.refresh() }

    fun reset() = pagers.forEach { it.reset() }

    private fun library(list: String, title: String, empty: String, removable: Boolean) = VideoListScreen(
        title, empty,
        Pager(scope, Video::id) {
            val page = api.library(list, it)
            Page(page.videos, page.pagination.next, page.pagination.totalCount)
        },
        if (removable) { video -> api.removeFromLibrary(list, video.id) } else null,
    )
}

enum class Provider(val id: String, val title: String) { VK("vk", "VK ID"), YANDEX("yandex", "Яндекс") }

/** Вход. Состояние живёт в модели, чтобы не пропасть, пока пользователь в почте или в приложении VK */
class LoginScreen : Screen() {
    var email by mutableStateOf("")
    var code by mutableStateOf("")
    var codeSent by mutableStateOf(false)

    /** Когда можно запросить новое письмо, в секундах Unix */
    var retryAt by mutableLongStateOf(0)
    var busy by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)

    /** Страница VK или Яндекса, которую пора открыть */
    var page by mutableStateOf<Uri?>(null)

    fun editEmail() {
        codeSent = false
        error = null
    }
}

data object SettingsScreen : Screen()

/** Каналы, на которые подписан пользователь */
data object ChannelsScreen : Screen()

class PlaylistsScreen(val playlists: Pager<Playlist>) : Screen() {
    val listState = LazyListState()
}

/**
 * Личный список: история, «Смотреть позже», понравившиеся или плейлист
 * @param remove Убирает видео из списка, null, если так нельзя
 */
class VideoListScreen(
    val title: String,
    val empty: String,
    val videos: Pager<Video>,
    val remove: (suspend (Video) -> Unit)? = null,
) : Screen() {
    val listState = LazyListState()
}

enum class SearchType(val title: String) { ALL("Все"), VIDEOS("Видео"), CHANNELS("Каналы") }

class SearchScreen(private val scope: CoroutineScope, private val api: Api) : Screen() {
    var listState by mutableStateOf(LazyListState())
        private set
    var text by mutableStateOf("")
        private set
    var suggestions by mutableStateOf(emptyList<String>())
        private set
    var type by mutableStateOf(SearchType.ALL)
    var filters by mutableStateOf(SearchFilters())
        private set

    /** null, пока пользователь набирает запрос */
    var results by mutableStateOf<Results?>(null)
        private set

    class Results(val query: String, val videos: Pager<Video>, val channels: Pager<Channel>)

    private var suggestJob: Job? = null

    fun type(value: String) {
        text = value
        results = null
        suggestJob?.cancel()
        if (value.isBlank()) {
            suggestions = emptyList()
            return
        }
        suggestJob = scope.launch {
            delay(300)
            try {
                suggestions = api.suggestions(value.trim()).videos.map { it.title }.distinct()
            } catch (_: IOException) {
            }
        }
    }

    fun submit(query: String = text) {
        val trimmed = query.trim().take(200)
        if (trimmed.isEmpty()) return
        suggestJob?.cancel()
        text = trimmed
        listState = LazyListState()
        val filters = filters
        results = Results(
            query = trimmed,
            videos = Pager(scope, Video::id) {
                val page = api.searchVideos(trimmed, filters, it)
                Page(page.videos, page.pagination.next)
            },
            channels = Pager(scope, Channel::id) {
                val page = api.searchChannels(trimmed, it)
                Page(page.channels, page.pagination.next)
            },
        )
    }

    fun filter(value: SearchFilters) {
        filters = value
        submit()
    }
}

enum class ChannelSort(val id: String, val title: String) {
    LATEST("latest", "Новые"), POPULAR("popular", "Популярные"), OLDEST("oldest", "Старые")
}

/** @param preview То, что уже известно о канале из карточки видео */
class ChannelScreen(private val scope: CoroutineScope, private val api: Api, preview: Channel) : Screen() {
    private val id = preview.id
    val listState = LazyListState()
    var channel by mutableStateOf(preview)
        private set
    var sort by mutableStateOf(ChannelSort.LATEST)
        private set
    var videos by mutableStateOf(pager(ChannelSort.LATEST))
        private set

    init {
        load()
    }

    fun load() {
        scope.launch {
            try {
                channel = api.channel(id).channel
            } catch (_: IOException) {
                // Имя и аватар уже есть, об отсутствии сети скажет список видео
            }
        }
    }

    fun sort(value: ChannelSort) {
        if (value == sort) return
        sort = value
        videos = pager(value)
    }

    private fun pager(sort: ChannelSort) = Pager(scope, Video::id) {
        val page = api.channelVideos(id, sort.id, it)
        Page(page.videos, page.pagination.next)
    }
}

enum class WatchPanel { DESCRIPTION, COMMENTS }

class Watch(private val scope: CoroutineScope, private val api: Api, preview: Video) {
    val id = preview.id
    val listState = LazyListState()
    val commentsState = LazyListState()
    var video by mutableStateOf(preview)
        private set
    var seekPreviews by mutableStateOf<SeekPreviews?>(null)
        private set
    var panel by mutableStateOf<WatchPanel?>(null)
    val related = Pager(scope, Video::id) { Page(api.related(id).videos.filter { it.id != id }, null) }

    var oldestFirst by mutableStateOf(false)
        private set
    var comments by mutableStateOf(comments(parentId = null))
        private set
    val replies = mutableStateMapOf<Long, Pager<Comment>>()

    /** Отметки пользователя, null, пока не загружены или без входа */
    var reactions by mutableStateOf<Reactions?>(null)
    var inWatchLater by mutableStateOf<Boolean?>(null)

    suspend fun load() {
        val response = api.video(id)
        video = response.video
        seekPreviews = response.seekPreviews
    }

    fun sortComments(oldest: Boolean) {
        if (oldest == oldestFirst) return
        oldestFirst = oldest
        comments = comments(parentId = null)
    }

    fun toggleReplies(comment: Comment) {
        if (replies.remove(comment.id) == null) {
            replies[comment.id] = comments(comment.id).apply { loadMore() }
        }
    }

    private fun comments(parentId: Long?) = Pager(scope, Comment::id) {
        val order = if (parentId != null) null else if (oldestFirst) "oldest" else "newest"
        val page = api.comments(id, parentId, order, it)
        Page(page.comments, page.pagination.next)
    }
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val api = Api.instance

    val settings = Settings(app)
    val account = Account(viewModelScope, api)

    val home = HomeScreen(viewModelScope, api, account)
    val navigator = NavigatorScreen(viewModelScope, api)
    val subscriptions = SubscriptionsScreen(viewModelScope, api)
    val search = SearchScreen(viewModelScope, api)
    val you = YouScreen(viewModelScope, api)

    /** Первая вкладка панели: с неё приложение начинается и на неё возвращает «Назад» */
    private val start get() = root(settings.tabs.first())
    var tab by mutableStateOf(start)
        private set
    private val stack = mutableStateListOf<Screen>()
    val screen get() = stack.lastOrNull() ?: tab

    var watch by mutableStateOf<Watch?>(null)
        private set
    var expanded by mutableStateOf(false)
    var fullscreen by mutableStateOf(false)
    var inPictureInPicture by mutableStateOf(false)

    private val watched = mutableStateListOf<Video>()
    val hasPrevious get() = watched.isNotEmpty()

    val player: PlayerState = PlayerState(
        app,
        settings,
        onEnded = { if (settings.autoplay) playNext() },
        onRestored = { item ->
            if (watch == null) {
                open(Video(item.mediaId, title = item.mediaMetadata.title?.toString().orEmpty()), start = false)
            }
        },
    )

    val updater = Updater(app, viewModelScope, api)

    init {
        viewModelScope.launch { reportWatching() }
        updater.checkOnStart()
    }

    // region Навигация

    fun root(tab: Tab): Screen = when (tab) {
        Tab.HOME -> home
        Tab.NAVIGATOR -> navigator
        Tab.SUBSCRIPTIONS -> subscriptions
        Tab.SEARCH -> search
        Tab.YOU -> you
    }

    fun open(screen: Screen) {
        fullscreen = false
        expanded = false
        if (this.screen != screen) stack += screen
    }

    fun selectTab(screen: Screen) {
        stack.clear()
        tab = screen
    }

    fun openCategory(category: Category) {
        home.select(category)
        selectTab(home)
    }

    fun openChannel(channel: Channel) {
        val current = screen
        open(if (current is ChannelScreen && current.channel.id == channel.id) current else ChannelScreen(viewModelScope, api, channel))
    }

    val canGoBack get() = fullscreen || (watch != null && expanded) || stack.isNotEmpty() || tab != start

    fun back() {
        val watch = watch
        when {
            fullscreen -> fullscreen = false
            watch != null && expanded -> if (watch.panel != null) watch.panel = null else expanded = false
            stack.isNotEmpty() -> stack.removeAt(stack.lastIndex)
            else -> tab = start
        }
    }

    /** Открывает в приложении страницу, на которую ведёт ссылка сайта */
    fun openLink(url: Uri?) {
        if (url?.scheme != "https" || url.host != "smotrelka.su") return
        val path = url.pathSegments
        val first = path.firstOrNull().orEmpty()
        when {
            first == "oauth" -> returnFromProvider(url)
            first == "watch" -> path.getOrNull(1)?.let { play(Video(it)) }
            first == "channel" -> path.getOrNull(1)?.let(::openChannel)
            first.startsWith("@") -> openChannel(first)
            first == "navigator" -> selectTab(navigator)
            first == "subscriptions" -> selectTab(subscriptions)
            first == "search" -> {
                selectTab(search)
                url.getQueryParameter("q")?.let(search::submit)
            }
            first == "history" -> openPersonal(you.history)
            first == "watch-later" -> openPersonal(you.watchLater)
            first == "likes" -> openPersonal(you.liked)
            first == "playlists" -> openPersonal(PlaylistsScreen(you.playlists))
            else -> selectTab(home)
        }
    }

    /** @param id Идентификатор канала или его имя вида `@handle` */
    private fun openChannel(id: String) {
        viewModelScope.launch {
            try {
                openChannel(api.channel(id).channel)
            } catch (e: IOException) {
                toast(e.userMessage)
            }
        }
    }

    /** Гостю вместо личного списка показываем вкладку «Вы» с предложением войти */
    private fun openPersonal(screen: Screen) {
        viewModelScope.launch {
            account.awaitProfile()
            expanded = false
            selectTab(you)
            if (account.signedIn) open(screen)
        }
    }

    // endregion

    // region Профиль

    /** Подписки и колокольчики пользователя по идентификатору канала */
    val subscribed = mutableStateMapOf<String, Subscription>()

    var login by mutableStateOf(LoginScreen())
        private set

    fun sendCode() {
        val email = login.email.trim()
        if (!Patterns.EMAIL_ADDRESS.matcher(email).matches()) {
            login.error = "Проверьте адрес почты"
            return
        }
        signIn {
            login.retryAt = try {
                api.sendAuthCode(email).retryAt ?: 0
            } catch (e: ApiException) {
                if (e.code != "auth_code_rate_limited") throw e
                login.error = "Письмо уже отправлено, введите код из него"
                e.retryAt ?: 0
            }
            login.code = ""
            login.codeSent = true
        }
    }

    fun confirmCode() = signIn {
        login.error = confirmCode(getApplication(), login.email.trim(), login.code)
        if (login.error == null) finishLogin() else login.code = ""
    }

    fun openProvider(provider: Provider) = signIn {
        val page = api.startOauth(provider.id)
        settings.loginState = page.queryParameter("state")
        withContext(Dispatchers.IO) { WebCookies.flush() }
        login.page = page.toString().toUri()
    }

    /** Ссылку может открыть кто угодно, поэтому принимаем только ответ на вход, начатый здесь */
    fun returnFromProvider(url: Uri?) {
        if (url?.scheme != "https" || url.host != "smotrelka.su") return
        val provider = Provider.entries.find { url.path == "/oauth/${it.id}" } ?: return
        val expected = settings.loginState ?: return
        open(login)
        if (url.getQueryParameter("state") != expected) {
            login.error = "Не удалось завершить вход. Попробуйте ещё раз"
            return
        }
        settings.loginState = null
        login.page = null
        signIn {
            api.finishOauth(provider.id, url.encodedQuery)
            finishLogin()
        }
    }

    private suspend fun finishLogin() {
        withContext(Dispatchers.IO) { WebCookies.flush() }
        account.refresh().join()
        if (!account.signedIn) {
            login.error = account.error ?: "Не удалось войти. Попробуйте ещё раз"
            return
        }
        stack.remove(login)
        login = LoginScreen()
        reloadPersonal()
    }

    private fun signIn(action: suspend () -> Unit) {
        val login = login
        if (login.busy) return
        login.busy = true
        login.error = null
        viewModelScope.launch {
            try {
                action()
            } catch (e: IOException) {
                login.error = e.userMessage
            }
            login.busy = false
        }
    }

    fun signOut() {
        WebCookies.clear()
        account.clear()
        stack.clear()
        reloadPersonal()
    }

    private fun reloadPersonal() {
        home.reload()
        subscriptions.reload()
        you.reset()
        subscribed.clear()
        updateChecks()
        watch?.run {
            reactions = null
            inWatchLater = null
        }
    }

    fun openPlaylists() = open(PlaylistsScreen(you.playlists))

    fun openPlaylist(playlist: Playlist) = open(
        VideoListScreen(
            playlist.title, "В плейлисте пока нет видео",
            Pager(viewModelScope, Video::id) {
                val page = api.playlistVideos(playlist.id, it)
                Page(page.videos, page.pagination.next)
            },
            { api.removeFromPlaylist(playlist.id, it.id) },
        ),
    )

    fun remove(screen: VideoListScreen, video: Video) = personal {
        screen.remove?.invoke(video)
        screen.videos.remove(video)
        if (watch?.id == video.id) watch?.inWatchLater = null
    }

    fun addToWatchLater(video: Video) = personal {
        api.addToWatchLater(video.id)
        if (watch?.id == video.id) watch?.inWatchLater = true
        you.watchLater.videos.refresh()
        toast("Добавлено в «Смотреть позже»")
    }

    fun toggleWatchLater(watch: Watch) {
        if (watch.inWatchLater != true) return addToWatchLater(watch.video)
        personal {
            api.removeFromLibrary("watch_later", watch.id)
            watch.inWatchLater = false
            you.watchLater.videos.refresh()
        }
    }

    fun toggleSubscription(channel: Channel) = personal {
        api.subscribe(channel.id, subscribed[channel.id]?.subscribed != true)
        subscribed[channel.id] = api.subscription(channel.id)
        subscriptions.reload()
    }

    fun toggleBell(channel: Channel) = personal {
        val enabled = subscribed[channel.id]?.notificationsEnabled != true
        api.setBell(channel.id, enabled)
        subscribed[channel.id] = Subscription(subscribed = true, notificationsEnabled = enabled)
        if (enabled) {
            settings.askedNotifications = false
            toast(if (settings.notifications) "Сообщим о новых видео" else "Включите проверку новых видео в настройках")
        }
    }

    /** Включает или отключает фоновую проверку по настройкам, входу и разрешению */
    fun updateChecks() {
        viewModelScope.launch {
            account.awaitProfile()
            // Без связи неизвестно, вошёл ли пользователь: оставляем как есть
            if (account.error != null) return@launch
            val app = getApplication<Application>()
            val needed = account.signedIn && settings.notifications && app.notificationsAllowed()
            scheduleNewVideos(app, if (needed) settings.checkMinutes else 0)
        }
    }

    fun react(watch: Watch, like: Boolean) = personal {
        api.react(watch.id, like)
        watch.reactions = api.reactions(watch.id)
    }

    /** Отметки под видео. Без них страница работает, поэтому об ошибке не сообщаем */
    suspend fun loadMarks(watch: Watch) {
        if (!account.signedIn) return
        try {
            watch.reactions = api.reactions(watch.id)
            watch.inWatchLater = api.isInWatchLater(watch.id).saved
        } catch (_: IOException) {
        }
    }

    suspend fun loadSubscription(channel: Channel) {
        if (!account.signedIn || channel.id in subscribed) return
        try {
            subscribed[channel.id] = api.subscription(channel.id)
        } catch (_: IOException) {
        }
    }

    /** Действие, для которого нужен вход */
    private fun personal(action: suspend () -> Unit) {
        if (!account.signedIn) {
            toast("Сначала войдите в профиль")
            open(login)
            return
        }
        viewModelScope.launch {
            try {
                action()
            } catch (e: IOException) {
                toast(e.userMessage)
            }
        }
    }

    private fun toast(text: String) = Toast.makeText(getApplication(), text, Toast.LENGTH_SHORT).show()

    /** Раз в несколько секунд сообщает сайту, что посмотрено: так видео попадает в историю и засчитывается автору */
    private suspend fun reportWatching() {
        var session: WatchSession? = null
        var position = 0.0
        var tickAt = 0L
        var playedAt = 0L
        var sentAt = 0L

        suspend fun send(ended: Boolean) {
            val current = session ?: return
            val profile = account.profile
            if (profile == null || !current.hasNews) return
            try {
                api.reportWatching(profile.id, current.report(ended))
            } catch (_: IOException) {
                // Следующий отчёт содержит и то, что было в этом
            }
        }

        while (true) {
            delay(1000)
            val now = SystemClock.elapsedRealtime()
            val player = player.player
            val id = player?.currentMediaItem?.mediaId
            val timeout = account.tracking.timeoutSeconds * 1000
            if (session != null && (session.videoId != id || now - playedAt > timeout || player.playbackState == Player.STATE_ENDED)) {
                send(ended = true)
                session = null
            }
            if (player == null || id == null || !player.isPlaying) {
                tickAt = 0
                continue
            }
            val previous = position
            position = player.currentPosition / 1000.0
            playedAt = now
            if (session == null) {
                if (account.profile == null || !settings.saveHistory || now - sentAt < 5000) continue
                sentAt = now
                session = try {
                    api.startWatching(id).sessionKey?.let { WatchSession(id, it) }
                } catch (_: IOException) {
                    null
                }
                tickAt = 0
                continue
            }
            if (tickAt != 0L) session.advance(previous, position, (now - tickAt) / 1000.0, player.playbackParameters.speed)
            tickAt = now
            if (now - sentAt >= account.tracking.heartbeatSeconds * 1000) {
                sentAt = now
                if (settings.saveHistory) send(ended = false)
            }
        }
    }

    // endregion

    // region Просмотр

    fun play(video: Video) {
        val current = watch
        if (current?.id == video.id) {
            expanded = true
            return
        }
        if (current != null) watched += current.video
        expanded = true
        open(video, start = true)
    }

    fun playNext() {
        val watch = watch ?: return
        val seen = watched.mapTo(HashSet()) { it.id }
        val next = watch.related.items.firstOrNull { it.streamUrl != null && it.id !in seen } ?: return
        watched += watch.video
        open(next, start = true)
    }

    fun playPrevious() {
        if (watched.isNotEmpty()) open(watched.removeAt(watched.lastIndex), start = true)
    }

    fun close() {
        watch = null
        expanded = false
        fullscreen = false
        watched.clear()
        player.stop()
    }

    /** Ссылка на поток могла устареть, поэтому сначала берём свежую */
    fun retry() {
        val watch = watch ?: return
        val position = player.player?.currentPosition ?: 0
        viewModelScope.launch {
            try {
                watch.load()
            } catch (_: IOException) {
                // Сети нет: попробуем со старой ссылкой, ошибку покажет плеер
            }
            val url = watch.video.streamUrl
            if (this@AppViewModel.watch === watch && url != null) player.play(watch.video, url, position)
        }
    }

    private fun open(video: Video, start: Boolean) {
        val watch = Watch(viewModelScope, api, video)
        this.watch = watch
        watch.related.loadMore()
        var started = !start
        if (start) {
            val url = video.streamUrl
            if (url != null) {
                player.play(video, url, video.resumeMs)
                started = true
            } else {
                player.stop()
            }
        }
        viewModelScope.launch {
            try {
                watch.load()
            } catch (_: IOException) {
                return@launch
            }
            val url = watch.video.streamUrl
            if (!started && url != null && this@AppViewModel.watch === watch) player.play(watch.video, url)
        }
    }

    // endregion

    override fun onCleared() = player.release()
}
