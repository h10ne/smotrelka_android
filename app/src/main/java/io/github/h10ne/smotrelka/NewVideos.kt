package io.github.h10ne.smotrelka

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.Icon
import androidx.core.content.edit
import coil3.SingletonImageLoader
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.h10ne.smotrelka.data.Api
import io.github.h10ne.smotrelka.data.Video
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

private const val JOB_ID = 1
private const val CHANNEL_ID = "new_videos"
private const val HOUR = 3600L

/** Фоновая проверка новых видео. Push-уведомлений у сайта нет, поэтому приложение время от времени спрашивает само */
class NewVideosJob : JobService() {
    private var job: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        job = CoroutineScope(Dispatchers.Main).launch {
            try {
                checkNewVideos(this@NewVideosJob, Api.instance)
            } catch (_: IOException) {
                // Нет связи или истёк вход: попробуем в следующий раз
            }
            jobFinished(params, false)
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        job?.cancel()
        return false
    }
}

fun Context.notificationsAllowed() = getSystemService(NotificationManager::class.java).areNotificationsEnabled()

/** @param minutes Как часто проверять, 0 отключает проверку */
fun scheduleNewVideos(context: Context, minutes: Int) {
    val scheduler = context.getSystemService(JobScheduler::class.java)
    if (minutes == 0) {
        scheduler.cancel(JOB_ID)
        state(context).edit { clear() }
        return
    }
    val period = minutes * 60_000L
    // Повторная постановка сбросила бы отсчёт
    if (scheduler.getPendingJob(JOB_ID)?.intervalMillis == period) return
    if ("checked_at" !in state(context)) state(context).edit { putLong("checked_at", now()) }
    scheduler.schedule(
        JobInfo.Builder(JOB_ID, ComponentName(context, NewVideosJob::class.java))
            .setPeriodic(period)
            .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
            .setRequiresBatteryNotLow(true)
            .setPersisted(true)
            .build(),
    )
}

/** Сообщает о видео, вышедших с прошлой проверки на каналах с включённым колокольчиком */
suspend fun checkNewVideos(context: Context, api: Api) {
    val bells = api.subscriptionsOverview().data.filter { it.notifications }.mapNotNull { it.channelId }.toSet()
    val state = state(context)
    val startedAt = now()
    if (bells.isNotEmpty()) {
        val videos = api.subscriptionFeed(null).videos
        val seen = state.getStringSet("seen", null).orEmpty()
        freshVideos(videos, bells, seen, state.getLong("checked_at", startedAt)).forEach { notify(context, it) }
        state.edit { putStringSet("seen", videos.map { it.id }.toSet()) }
    }
    state.edit { putLong("checked_at", startedAt) }
}

/**
 * @param bells Каналы с включённым колокольчиком
 * @param seen Видео, которые уже были в ленте
 * @param since Время прошлой проверки в секундах Unix
 */
fun freshVideos(videos: List<Video>, bells: Set<String>, seen: Set<String>, since: Long) = videos.filter {
    // Час запаса: видео может появиться в ленте позже, чем указано в дате
    it.channel?.id in bells && it.id !in seen && (it.publishedAt?.timestamp ?: 0) > since - HOUR
}

private fun state(context: Context) = context.getSharedPreferences("new_videos", Context.MODE_PRIVATE)

private fun now() = System.currentTimeMillis() / 1000

private suspend fun notify(context: Context, video: Video) {
    val manager = context.getSystemService(NotificationManager::class.java)
    manager.createNotificationChannel(
        NotificationChannel(CHANNEL_ID, "Новые видео", NotificationManager.IMPORTANCE_DEFAULT),
    )
    val open = Intent(context, MainActivity::class.java).putExtra(EXTRA_VIDEO, video.id).putExtra(EXTRA_TITLE, video.title)
    val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    val builder = Notification.Builder(context, CHANNEL_ID)
        .setSmallIcon(R.drawable.ic_notification)
        .setContentTitle(video.channel?.name)
        .setContentText(video.title)
        .setContentIntent(PendingIntent.getActivity(context, video.id.hashCode(), open, flags))
        .setAutoCancel(true)
    cover(context, video)?.let {
        builder.setLargeIcon(it).setStyle(Notification.BigPictureStyle().bigPicture(it).bigLargeIcon(null as Icon?))
    }
    manager.notify(video.id, JOB_ID, builder.build())
}

private suspend fun cover(context: Context, video: Video): Bitmap? {
    val request = ImageRequest.Builder(context).data(video.coverImageHorizontalSmallUrl ?: return null).allowHardware(false).build()
    return SingletonImageLoader.get(context).execute(request).image?.toBitmap()
}

const val EXTRA_VIDEO = "video"
const val EXTRA_TITLE = "title"
