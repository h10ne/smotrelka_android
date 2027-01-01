package io.github.h10ne.smotrelka.data

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement

// Имена полей повторяют API в camelCase, см. JsonNamingStrategy.SnakeCase в Api

@Serializable
data class Video(
    val id: String,
    val title: String = "",
    val description: String? = null,
    val hlsUrl: String? = null,
    val durationFormatted: String? = null,
    val coverImageHorizontalUrl: String? = null,
    val coverImageHorizontalSmallUrl: String? = null,
    // Опечатка в самом API
    val viewCountFormated: String? = null,
    val likesCount: Long = 0,
    val dislikesCount: Long = 0,
    val commentsEnabled: Boolean = true,
    val commentsOrder: String? = null,
    val commentsCount: Long = 0,
    val channel: Channel? = null,
    val publishedAt: Date? = null,
    // Тип в API не известен: в открытых видео всегда null
    val requiredSupportLevel: JsonElement? = null,
    val supportAccessible: Boolean? = null,
    // Приходят только в личных списках
    val progressSeconds: Double = 0.0,
    val progressPercent: Double = 0.0,
) {
    /** Откуда продолжить. Почти досмотренное начинаем заново */
    val resumeMs get() = if (progressPercent < 95) (progressSeconds * 1000).toLong() else 0

    /** Видео для спонсоров: сайт не показывает для него плеер, приложение тоже */
    val locked get() = requiredSupportLevel != null && supportAccessible != true

    /** Ссылка на поток или null, если смотреть нельзя */
    val streamUrl get() = hlsUrl?.trim()?.takeIf { it.isNotEmpty() && !locked }?.let(::fullQualityUrl)

    val webUrl get() = "https://smotrelka.su/watch/$id"
}

private val masterPlaylist = Regex("""(/api/v1/playback/[^/]+/)master\.m3u8$""")

/** В master.m3u8 качество ограничено 720p, 1080p есть только в desktop.m3u8 */
fun fullQualityUrl(url: String) = masterPlaylist.replace(url, "$1desktop.m3u8")

@Serializable
data class Date(val date: String? = null, val timeAgoInWords: String? = null, val timestamp: Long? = null)

@Serializable
data class Channel(
    val id: String,
    val name: String = "",
    val handle: String? = null,
    val avatarUrl: String? = null,
    val bannerImageUrl: String? = null,
    val description: String? = null,
    val subscribersCount: Long = 0,
    val videosCount: Long = 0,
    val verified: Boolean = false,
    val channelPath: String? = null,
    val socialLinks: List<SocialLink> = emptyList(),
    val joinedAt: Date? = null,
    /** Есть только у самого пользователя */
    val channelCreationEnabled: Boolean = false,
)

@Serializable
data class SocialLink(val title: String = "", val url: String = "")

@Serializable
data class Category(val id: String, val title: String = "")

@Serializable
data class Section(val category: Category, val videos: List<Video> = emptyList())

@Serializable
data class Comment(
    val id: Long,
    val body: String? = null,
    val likesCount: Long = 0,
    val pinned: Boolean = false,
    val byChannelOwner: Boolean = false,
    val repliesCount: Long = 0,
    val author: Channel? = null,
    val createdAt: Date? = null,
)

/** Листы с кадрами для перемотки: [grid] x [grid] кадров на листе, по кадру на [interval] секунд */
@Serializable
data class SeekPreviews(
    val interval: Int = 0,
    val grid: Int = 0,
    val count: Int = 0,
    val urls: List<String> = emptyList(),
) {
    data class Frame(val url: String, val column: Int, val row: Int)

    fun frameAt(positionMs: Long): Frame? {
        if (interval <= 0 || grid <= 0 || count <= 0) return null
        val index = (positionMs / 1000 / interval).toInt().coerceIn(0, count - 1)
        val perSheet = grid * grid
        val url = urls.getOrNull(index / perSheet) ?: return null
        return Frame(url, column = index % perSheet % grid, row = index % perSheet / grid)
    }
}

@Serializable
data class Pagination(val isLastPage: Boolean = true, val nextPage: Int? = null, val totalCount: Long? = null) {
    val next get() = nextPage?.takeIf { !isLastPage && it > 0 }?.toString()
}

@Serializable
data class FeedResponse(val videos: List<Video> = emptyList(), val nextCursor: String? = null)

@Serializable
data class VideosResponse(val videos: List<Video> = emptyList(), val pagination: Pagination = Pagination())

@Serializable
data class ChannelsResponse(val channels: List<Channel> = emptyList(), val pagination: Pagination = Pagination())

@Serializable
data class CommentsResponse(val comments: List<Comment> = emptyList(), val pagination: Pagination = Pagination())

@Serializable
data class CategoriesResponse(val categories: List<Category> = emptyList())

@Serializable
data class SectionsResponse(val sections: List<Section> = emptyList())

@Serializable
data class VideoResponse(val video: Video, val seekPreviews: SeekPreviews? = null)

@Serializable
data class ChannelResponse(val channel: Channel)

/** @property retryAt Когда можно запросить новое письмо, в секундах Unix */
@Serializable
data class AuthCodeResponse(val retryAt: Long? = null)

@Serializable
data class IdentityResponse(val user: Channel? = null)

@Serializable
data class ViewerProfile(val id: String)

/** Как часто сообщать о просмотре и через сколько простоя он считается новым, в секундах */
@Serializable
data class Tracking(val heartbeatSeconds: Double = 10.0, val timeoutSeconds: Double = 120.0)

@Serializable
data class ProfilesResponse(val current: ViewerProfile? = null, val tracking: Tracking = Tracking())

@Serializable
data class FeedItem(val video: Video)

@Serializable
data class PersonalFeedResponse(val items: List<FeedItem> = emptyList(), val nextCursor: String? = null)

@Serializable
data class SubscriptionsResponse(val subscriptions: List<Channel> = emptyList())

@Serializable
data class Release(val tagName: String, val assets: List<Asset> = emptyList()) {
    val version get() = tagName.removePrefix("v")
    val apk get() = assets.find { it.name.endsWith(".apk") }

    @Serializable
    data class Asset(val name: String, val browserDownloadUrl: String, val size: Long = 0)
}

@Serializable
data class Subscription(val subscribed: Boolean = false, val notificationsEnabled: Boolean = false)

/** @property notifications Включён ли колокольчик */
@Serializable
data class SubscriptionSummary(val channelId: String? = null, val notifications: Boolean = false)

@Serializable
data class SubscriptionsOverviewResponse(val data: List<SubscriptionSummary> = emptyList())

@Serializable
data class SavedResponse(val saved: Boolean = false)

@Serializable
data class Playlist(val id: String, val title: String = "", val videoCount: Long = 0, val coverUrl: String? = null)

@Serializable
data class PlaylistsResponse(val playlists: List<Playlist> = emptyList())

@Serializable
data class Reactions(
    val liked: Boolean = false,
    val disliked: Boolean = false,
    val likesCount: Long = 0,
    val dislikesCount: Long = 0,
)

@Serializable
data class WatchStartResponse(val sessionKey: String? = null)
