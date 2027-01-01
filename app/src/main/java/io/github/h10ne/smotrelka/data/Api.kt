package io.github.h10ne.smotrelka.data

import io.github.h10ne.smotrelka.BuildConfig
import java.io.IOException
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runInterruptible
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNamingStrategy
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.decodeFromJsonElement
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

/** @param retryAt Когда можно повторить, в секундах Unix */
class ApiException(val code: String, val retryAt: Long? = null) : IOException(code)

val IOException.userMessage
    get() = when ((this as? ApiException)?.code) {
        null -> "Не удалось загрузить. Проверьте интернет"
        "rate_limit_exceeded" -> "Слишком много запросов, сайт просит немного подождать"
        "not_authed" -> "Нужно войти в профиль"
        "invalid_email" -> "Аккаунта с такой почтой нет. Зарегистрируйтесь или войдите через VK или Яндекс"
        "email_domain_blocked" -> "Этот почтовый сервис не поддерживается"
        "auth_code_locked" -> "Слишком много неверных попыток. Попробуйте позже"
        "oauth" -> "Не удалось войти. Попробуйте ещё раз"
        "not_found" -> "Это больше не доступно на сайте"
        else -> "Сайт ответил ошибкой. Попробуйте позже"
    }

/** Методы smotrelka.su. Без входа доступны каталог, поиск и комментарии */
class Api(
    private val baseUrl: HttpUrl = "https://smotrelka.su/api/v1/".toHttpUrl(),
    private val cookies: CookieJar = WebCookies,
    private val releaseUrl: String = "https://api.github.com/repos/h10ne/smotrelka_android/releases/latest",
) {
    private val client = OkHttpClient.Builder().cookieJar(cookies).build()
    private val redirectClient = client.newBuilder().followRedirects(false).build()

    /** Есть ли смысл спрашивать сайт, кто вошёл */
    val hasSession get() = cookies.loadForRequest(baseUrl).isNotEmpty()

    @OptIn(ExperimentalSerializationApi::class)
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
        // Часть идентификаторов может прийти числом
        isLenient = true
        namingStrategy = JsonNamingStrategy.SnakeCase
    }

    suspend fun categories(): CategoriesResponse = get("public_categories")

    suspend fun sections(): SectionsResponse = get("public_navigator")

    suspend fun feed(category: String?, sort: String?, cursor: String?): FeedResponse =
        get("public_feed", "category_id" to category, "sort" to sort, "cursor" to cursor)

    suspend fun video(id: String): VideoResponse = get("catalog_video.info", "id" to id)

    suspend fun related(id: String): VideosResponse = get("public_video_related", "id" to id)

    /** @param id Идентификатор канала или его имя вида `@handle` */
    suspend fun channel(id: String): ChannelResponse = get("public_channel_info", "id" to id)

    suspend fun channelVideos(channelId: String, sort: String, page: String?): VideosResponse =
        get("public_channel_videos", "channel_id" to channelId, "sort" to sort, "page" to page)

    suspend fun searchVideos(query: String, filters: SearchFilters, page: String?): VideosResponse = get(
        "videos.search",
        "query" to query,
        "duration" to filters.duration,
        "upload_date" to filters.uploadDate,
        "sort" to filters.sort,
        "page" to page,
    )

    suspend fun searchChannels(query: String, page: String?): ChannelsResponse =
        get("channels.search", "query" to query, "page" to page)

    suspend fun suggestions(query: String): VideosResponse = get("videos.suggestions", "query" to query)

    /** @param parentId Комментарий, ответы на который нужны, или null для верхнего уровня */
    suspend fun comments(videoId: String, parentId: Long?, order: String?, page: String?): CommentsResponse = get(
        "comments.list",
        "video_id" to videoId,
        "parent_id" to parentId?.toString(),
        "order" to order,
        "page" to page,
    )

    /** Последний релиз приложения на GitHub, null, если релизов ещё нет */
    suspend fun latestRelease(): Release? = runInterruptible(Dispatchers.IO) {
        client.newCall(Request.Builder().url(releaseUrl).build()).execute().use { response ->
            if (response.code == 404) return@use null
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            json.decodeFromString<Release>(response.body.string())
        }
    }

    // region Вход

    /** Отправляет письмо с кодом. Код подтверждает [confirmCode] */
    suspend fun sendAuthCode(email: String): AuthCodeResponse = post("auth.send_auth_code", "email" to email)

    /** Адрес страницы входа VK или Яндекса. Сайт запоминает начатый вход в cookie */
    suspend fun startOauth(provider: String): HttpUrl =
        redirect(baseUrl.newBuilder().encodedPath("/oauth/$provider/start").addQueryParameter("flow", "redirect").build())

    /** Завершает вход: сайт проверяет ответ VK или Яндекса и ставит cookie сессии */
    suspend fun finishOauth(provider: String, query: String?) {
        val target = redirect(baseUrl.newBuilder().encodedPath("/oauth/$provider").encodedQuery(query).build())
        if (target.queryParameter("error") != null || target.queryParameter("status") == "error") throw ApiException("oauth")
    }

    private suspend fun redirect(url: HttpUrl): HttpUrl = runInterruptible(Dispatchers.IO) {
        val request = Request.Builder().url(url).header("User-Agent", userAgent).build()
        redirectClient.newCall(request).execute().use { response ->
            response.header("Location")?.let(url::resolve) ?: throw IOException("HTTP ${response.code}")
        }
    }

    // endregion

    // region После входа

    suspend fun identity(): IdentityResponse = post("users.identity")

    suspend fun viewerProfiles(): ProfilesResponse = post("scoring2.profiles")

    /** Личные рекомендации */
    suspend fun personalFeed(category: String?, sort: String?, cursor: String?): PersonalFeedResponse =
        post("scoring2.feed", "category_id" to category, "sort" to sort, "cursor" to cursor)

    suspend fun subscriptionFeed(page: String?): VideosResponse = post("subscription_feed.list", "page" to number(page))

    suspend fun subscriptions(): SubscriptionsResponse = post("subscriptions.list")

    suspend fun subscription(channelId: String): Subscription = get("subscriptions.status", "channel_id" to channelId)

    suspend fun subscribe(channelId: String, subscribe: Boolean): JsonObject =
        post(if (subscribe) "subscriptions.subscribe" else "subscriptions.unsubscribe", "channel_id" to channelId)

    suspend fun subscriptionsOverview(): SubscriptionsOverviewResponse = post("subscriptions.overview")

    /** Колокольчик канала. Сайт по нему шлёт письма о новых видео */
    suspend fun setBell(channelId: String, enabled: Boolean): JsonObject =
        post("subscriptions.toggle_notifications", "channel_id" to channelId, "enabled" to enabled)

    /** @param list `watch_later`, `watch_history` или `liked_videos` */
    suspend fun library(list: String, page: String?): VideosResponse = post("$list.list", "page" to number(page))

    suspend fun removeFromLibrary(list: String, videoId: String): JsonObject = post("$list.remove", "id" to videoId)

    suspend fun isInWatchLater(videoId: String): SavedResponse = post("watch_later.status", "id" to videoId)

    suspend fun addToWatchLater(videoId: String): JsonObject = post("watch_later.add", "id" to videoId)

    suspend fun playlists(): PlaylistsResponse = post("playlists.list")

    suspend fun playlistVideos(id: String, page: String?): VideosResponse =
        post("playlists.videos", "id" to id, "page" to number(page))

    suspend fun removeFromPlaylist(id: String, videoId: String): JsonObject =
        post("playlists.remove", "id" to id, "video_id" to videoId)

    suspend fun reactions(videoId: String): Reactions = post("video_interactions.status", "id" to videoId)

    /** Повторный вызов снимает отметку */
    suspend fun react(videoId: String, like: Boolean): JsonObject =
        post(if (like) "video_interactions.like" else "video_interactions.dislike", "id" to videoId)

    suspend fun startWatching(videoId: String): WatchStartResponse = post(
        "scoring2.start",
        "video_id" to videoId,
        "event_key" to UUID.randomUUID().toString(),
        "source" to "direct",
    )

    suspend fun reportWatching(profileId: String, event: JsonObject): JsonObject =
        post("scoring2.events", "profile_id" to profileId, "events" to JsonArray(listOf(event)))

    // endregion

    private fun number(page: String?) = page?.toIntOrNull() ?: 1

    private suspend inline fun <reified T> get(method: String, vararg query: Pair<String, String?>): T {
        val url = baseUrl.newBuilder().addPathSegment(method).apply {
            query.forEach { (name, value) -> if (value != null) addQueryParameter(name, value) }
        }.build()
        return decode(method, fetch(Request.Builder().url(url)))
    }

    private suspend inline fun <reified T> post(method: String, vararg fields: Pair<String, Any?>): T {
        val body = buildJsonObject {
            fields.forEach { (name, value) ->
                when (value) {
                    null -> Unit
                    is JsonElement -> put(name, value)
                    is Number -> put(name, value)
                    is Boolean -> put(name, value)
                    else -> put(name, value.toString())
                }
            }
        }
        val url = baseUrl.newBuilder().addPathSegment(method).build()
        return decode(method, fetch(Request.Builder().url(url).post(body.toString().toRequestBody(jsonType))))
    }

    private inline fun <reified T> decode(method: String, body: JsonObject): T {
        return try {
            json.decodeFromJsonElement<T>(body)
        } catch (e: SerializationException) {
            throw IOException("Unexpected $method response", e)
        }
    }

    private suspend fun fetch(builder: Request.Builder): JsonObject = runInterruptible(Dispatchers.IO) {
        val request = builder.header("User-Agent", userAgent).build()
        client.newCall(request).execute().use { response ->
            val body = try {
                json.parseToJsonElement(response.body.string()).jsonObject
            } catch (e: IllegalArgumentException) {
                // Вместо JSON пришла страница ошибки прокси
                throw IOException("HTTP ${response.code}", e)
            }
            // Ошибка бывает и с кодом 200: {"ok":false,"error":"not_authed"}
            if (!response.isSuccessful || body["ok"]?.jsonPrimitive?.booleanOrNull == false) {
                throw ApiException(
                    body["error"]?.jsonPrimitive?.contentOrNull ?: "http_${response.code}",
                    body["retry_at"]?.jsonPrimitive?.longOrNull,
                )
            }
            body
        }
    }

    companion object {
        private val jsonType = "application/json".toMediaType()
        const val userAgent = "SmotrelkaAndroid/${BuildConfig.VERSION_NAME}"

        /** Подменяется в тестах */
        var instance = Api()
    }
}

data class SearchFilters(val duration: String? = null, val uploadDate: String? = null, val sort: String? = null) {
    val isDefault get() = this == SearchFilters()

    companion object {
        val durations = listOf(null to "Любая", "short" to "Менее 3 минут", "medium" to "3–20 минут", "long" to "Более 20 минут")
        val uploadDates = listOf(
            null to "За всё время", "today" to "Сегодня", "week" to "За эту неделю", "month" to "За этот месяц", "year" to "За этот год",
        )
        val sorts = listOf(null to "По релевантности", "popular" to "По популярности")
    }
}
