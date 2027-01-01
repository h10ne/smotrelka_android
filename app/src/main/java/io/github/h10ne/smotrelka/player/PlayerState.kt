package io.github.h10ne.smotrelka.player

import android.content.ComponentName
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import io.github.h10ne.smotrelka.Settings
import io.github.h10ne.smotrelka.data.Video
import java.util.Locale
import java.util.concurrent.ExecutionException
import kotlin.math.min

data class AudioTrack(val language: String, val label: String, val selected: Boolean)

/**
 * Плеер из [PlaybackService] в виде состояния для Compose
 * @param onEnded Видео доиграло до конца
 * @param onRestored Приложение открыли заново, а в сервисе уже что-то играет
 */
class PlayerState(
    private val context: Context,
    private val settings: Settings,
    private val onEnded: () -> Unit,
    private val onRestored: (MediaItem) -> Unit,
) : Player.Listener {
    private val controllerFuture = MediaController.Builder(
        context, SessionToken(context, ComponentName(context, PlaybackService::class.java)),
    ).buildAsync()
    private var pending: Pair<MediaItem, Long>? = null

    var player by mutableStateOf<Player?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var ended by mutableStateOf(false)
        private set
    var failed by mutableStateOf(false)
        private set
    var hasFrame by mutableStateOf(false)
        private set
    var speed by mutableFloatStateOf(1f)
        private set
    var repeat by mutableStateOf(false)
        private set

    /** Отношение ширины кадра к высоте */
    var aspect by mutableFloatStateOf(DEFAULT_ASPECT)
        private set

    /** Качество текущего кадра: меньшая сторона, чтобы вертикальное 1080x1920 тоже было 1080p */
    var currentQuality by mutableStateOf<Int?>(null)
        private set
    var qualities by mutableStateOf(emptyList<Int>())
        private set
    var audioTracks by mutableStateOf(emptyList<AudioTrack>())
        private set

    /** Выбранное качество, 0 значит «Авто» */
    var quality by mutableIntStateOf(defaultQuality())
        private set

    init {
        controllerFuture.addListener({
            // Приложение закрыли раньше, чем сервис ответил
            if (controllerFuture.isCancelled) return@addListener
            val controller = try {
                controllerFuture.get()
            } catch (_: ExecutionException) {
                failed = true
                return@addListener
            }
            controller.addListener(this)
            controller.trackSelectionParameters = controller.trackSelectionParameters.buildUpon()
                .setPreferredAudioLanguage(settings.audio)
                .build()
            player = controller
            val waiting = pending
            val current = controller.currentMediaItem
            if (waiting != null) start(controller, waiting.first, waiting.second)
            else if (current != null) {
                sync(controller)
                onRestored(current)
            }
            pending = null
        }, ContextCompat.getMainExecutor(context))
    }

    fun play(video: Video, url: String, positionMs: Long = 0) {
        val metadata = MediaMetadata.Builder()
            .setTitle(video.title)
            .setArtist(video.channel?.name)
            .setArtworkUri(video.coverImageHorizontalSmallUrl?.let(Uri::parse))
            .build()
        val item = MediaItem.Builder()
            .setMediaId(video.id)
            .setUri(url)
            .setMimeType(MimeTypes.APPLICATION_M3U8)
            .setMediaMetadata(metadata)
            .build()
        reset()
        buffering = true
        quality = defaultQuality()
        player?.let { start(it, item, positionMs) } ?: run { pending = item to positionMs }
    }

    private fun start(player: Player, item: MediaItem, positionMs: Long) {
        // Повторная попытка того же видео не сбрасывает скорость
        if (player.currentMediaItem?.mediaId != item.mediaId) player.setPlaybackSpeed(settings.speed)
        player.setMediaItem(item, positionMs)
        player.prepare()
        player.play()
    }

    fun stop() {
        pending = null
        player?.run {
            stop()
            clearMediaItems()
        }
        reset()
    }

    fun release() = MediaController.releaseFuture(controllerFuture)

    fun togglePlay() {
        val player = player ?: return
        when {
            player.playbackState == Player.STATE_ENDED -> {
                player.seekTo(0)
                player.play()
            }
            player.playWhenReady -> player.pause()
            else -> player.play()
        }
    }

    fun seekBy(deltaMs: Long) {
        val player = player ?: return
        val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: return
        player.seekTo((player.currentPosition + deltaMs).coerceIn(0, duration))
    }

    fun changeSpeed(value: Float) {
        player?.setPlaybackSpeed(value)
    }

    fun changeRepeat(value: Boolean) {
        player?.repeatMode = if (value) Player.REPEAT_MODE_ONE else Player.REPEAT_MODE_OFF
    }

    fun changeQuality(value: Int) {
        quality = value
        if (settings.rememberQuality) {
            if (onMobileNetwork()) settings.mobileQuality = value else settings.wifiQuality = value
        }
        applyQuality()
    }

    fun changeAudio(language: String) {
        settings.audio = language
        player?.let {
            it.trackSelectionParameters =
                it.trackSelectionParameters.buildUpon().setPreferredAudioLanguage(language).build()
        }
    }

    private fun defaultQuality() = if (onMobileNetwork()) settings.mobileQuality else settings.wifiQuality

    private fun onMobileNetwork(): Boolean {
        val manager = context.getSystemService(ConnectivityManager::class.java)
        return manager.getNetworkCapabilities(manager.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true
    }

    private fun reset() {
        failed = false
        ended = false
        hasFrame = false
        buffering = false
        aspect = DEFAULT_ASPECT
        currentQuality = null
        qualities = emptyList()
        audioTracks = emptyList()
    }

    private fun sync(player: Player) {
        onIsPlayingChanged(player.isPlaying)
        onPlaybackStateChanged(player.playbackState)
        onPlaybackParametersChanged(player.playbackParameters)
        onRepeatModeChanged(player.repeatMode)
        onVideoSizeChanged(player.videoSize)
        onTracksChanged(player.currentTracks)
    }

    override fun onIsPlayingChanged(isPlaying: Boolean) {
        this.isPlaying = isPlaying
    }

    override fun onPlaybackStateChanged(playbackState: Int) {
        buffering = playbackState == Player.STATE_BUFFERING
        val wasEnded = ended
        ended = playbackState == Player.STATE_ENDED
        if (playbackState == Player.STATE_READY) failed = false
        if (ended && !wasEnded) onEnded()
    }

    override fun onPlayerError(error: PlaybackException) {
        failed = true
        buffering = false
    }

    override fun onRenderedFirstFrame() {
        hasFrame = true
    }

    override fun onPlaybackParametersChanged(playbackParameters: PlaybackParameters) {
        speed = playbackParameters.speed
    }

    override fun onRepeatModeChanged(repeatMode: Int) {
        repeat = repeatMode == Player.REPEAT_MODE_ONE
    }

    override fun onVideoSizeChanged(videoSize: VideoSize) {
        if (videoSize.width == 0 || videoSize.height == 0) return
        aspect = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
        currentQuality = min(videoSize.width, videoSize.height)
    }

    override fun onTracksChanged(tracks: Tracks) {
        qualities = videoFormats(tracks).map { it.quality }.distinct().sortedDescending()
        audioTracks = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO && it.isSupported }.mapNotNull {
            val format = it.getTrackFormat(0)
            val language = format.language ?: return@mapNotNull null
            val name = Locale.forLanguageTag(language).getDisplayLanguage(Locale.forLanguageTag("ru"))
            AudioTrack(language, name.replaceFirstChar(Char::uppercase), it.isSelected)
        }.distinctBy { it.language }
        applyQuality()
    }

    private class VideoFormat(val group: Tracks.Group, val index: Int, val quality: Int)

    private fun videoFormats(tracks: Tracks) = tracks.groups.filter { it.type == C.TRACK_TYPE_VIDEO }.flatMap { group ->
        (0 until group.length).filter { group.isTrackSupported(it) }.map {
            val format = group.getTrackFormat(it)
            VideoFormat(group, it, min(format.width, format.height))
        }
    }.filter { it.quality > 0 }

    private fun applyQuality() {
        val player = player ?: return
        val formats = videoFormats(player.currentTracks)
        if (formats.isEmpty()) return
        val params = player.trackSelectionParameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_VIDEO)
        chooseQuality(formats.map { it.quality }, quality)?.let { wanted ->
            val format = formats.first { it.quality == wanted }
            params.setOverrideForType(TrackSelectionOverride(format.group.mediaTrackGroup, format.index))
        }
        // Сравнение обязательно: смена параметров снова вызывает onTracksChanged
        val updated = params.build()
        if (updated != player.trackSelectionParameters) player.trackSelectionParameters = updated
    }

    companion object {
        const val DEFAULT_ASPECT = 16 / 9f
        val speeds = listOf(0.25f, 0.5f, 0.75f, 1f, 1.25f, 1.5f, 1.75f, 2f)
    }
}

/**
 * Запомненное качество есть не у каждого видео: берём ближайшее снизу, а если такого нет, самое низкое
 * @return null для «Авто»
 */
fun chooseQuality(available: List<Int>, wanted: Int): Int? = when {
    wanted == 0 || available.isEmpty() -> null
    else -> available.filter { it <= wanted }.maxOrNull() ?: available.min()
}
