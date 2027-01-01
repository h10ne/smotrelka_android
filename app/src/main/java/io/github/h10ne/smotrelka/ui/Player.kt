package io.github.h10ne.smotrelka.ui

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.PointerInputScope
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.compose.PlayerSurface
import androidx.media3.ui.compose.SURFACE_TYPE_TEXTURE_VIEW
import coil3.SingletonImageLoader
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.toBitmap
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.Watch
import io.github.h10ne.smotrelka.data.Chapter
import io.github.h10ne.smotrelka.data.SeekPreviews
import io.github.h10ne.smotrelka.data.chaptersOf
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

/** Кадр и обложка поверх него, пока видео не началось */
@OptIn(UnstableApi::class)
@Composable
fun VideoSurface(vm: AppViewModel, watch: Watch, zoomed: Boolean, modifier: Modifier = Modifier) {
    val state = vm.player
    Box(modifier.background(Color.Black).clipToBounds()) {
        // TextureView, а не SurfaceView: окно плавно уменьшается до мини-плеера вместе с вёрсткой
        PlayerSurface(
            player = state.player,
            surfaceType = SURFACE_TYPE_TEXTURE_VIEW,
            modifier = Modifier.fitVideo(state.aspect, zoomed),
        )
        if (!state.hasFrame) {
            AsyncImage(
                model = watch.video.coverImageHorizontalUrl,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().background(Color.Black),
            )
        }
    }
}

private fun Modifier.fitVideo(aspect: Float, zoomed: Boolean) = layout { measurable, constraints ->
    val (boxWidth, boxHeight) = constraints.maxWidth to constraints.maxHeight
    val wider = aspect > boxWidth.toFloat() / boxHeight.coerceAtLeast(1)
    // Вписываем целиком либо заполняем экран с обрезкой краёв
    val byWidth = wider != zoomed
    val width = if (byWidth) boxWidth else (boxHeight * aspect).roundToInt()
    val height = if (byWidth) (boxWidth / aspect).roundToInt() else boxHeight
    val placeable = measurable.measure(Constraints.fixed(width, height))
    layout(boxWidth, boxHeight) { placeable.place((boxWidth - width) / 2, (boxHeight - height) / 2) }
}

private enum class Drag { SHEET, VOLUME, BRIGHTNESS, EXIT_FULLSCREEN, PINCH }

/** Что показать поверх видео во время жеста */
private data class Hint(val icon: ImageVector?, val text: String)

/**
 * Жесты и кнопки поверх видео.
 *
 * Двойное касание перематывает, удержание ускоряет до 2x. На весь экран: слева яркость, справа громкость,
 * по центру вниз выход, щипок растягивает кадр
 * @param onSheetDrag Сдвиг в пикселях, пока тянут видео в обычном режиме
 * @param onSheetDragEnd Палец отпущен, передаётся скорость в пикселях в секунду
 */
@Composable
fun BoxScope.PlayerOverlay(
    vm: AppViewModel,
    watch: Watch,
    zoomed: Boolean,
    onZoom: (Boolean) -> Unit,
    onSheetDrag: (Float) -> Unit,
    onSheetDragEnd: (Float) -> Unit,
) {
    val state = vm.player
    val context = LocalContext.current
    val activity = LocalActivity.current
    val haptic = LocalHapticFeedback.current
    val fullscreen = vm.fullscreen
    val locked = watch.video.locked

    var controls by remember { mutableStateOf(false) }
    var touches by remember { mutableIntStateOf(0) }
    var scrubbing by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    var chapters by remember(watch) { mutableStateOf<List<Chapter>?>(null) }
    var hint by remember { mutableStateOf<Hint?>(null) }
    var speedBeforeBoost by remember { mutableStateOf<Float?>(null) }
    // Накопленная перемотка двойными касаниями, знак задаёт сторону
    var skipped by remember { mutableLongStateOf(0) }

    LaunchedEffect(controls, touches, state.isPlaying, scrubbing, settings, chapters) {
        if (controls && state.isPlaying && !scrubbing && !settings && chapters == null) {
            delay(3000)
            controls = false
        }
    }
    LaunchedEffect(skipped) {
        if (skipped != 0L) {
            delay(700)
            skipped = 0
        }
    }

    fun skip(forward: Boolean, steps: Int) {
        val delta = vm.settings.seekSeconds * if (forward) 1000L else -1000L
        if (skipped != 0L && (skipped > 0) != forward) skipped = 0
        skipped += delta * steps
        state.seekBy(delta * steps)
        controls = false
    }

    val sheetDrag by rememberUpdatedState(onSheetDrag)
    val sheetDragEnd by rememberUpdatedState(onSheetDragEnd)
    val zoom by rememberUpdatedState(onZoom)

    Box(
        Modifier
            .matchParentSize()
            .semantics { contentDescription = "Видео" }
            .pointerInput(locked) {
                if (locked) return@pointerInput
                detectTapGestures(
                    onPress = {
                        tryAwaitRelease()
                        speedBeforeBoost?.let(state::changeSpeed)
                        speedBeforeBoost = null
                    },
                    onLongPress = {
                        if (state.isPlaying) {
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            speedBeforeBoost = state.speed
                            state.changeSpeed(2f)
                            controls = false
                        }
                    },
                    onDoubleTap = { skip(forward = it.x > size.width / 2, steps = if (skipped != 0L) 2 else 1) },
                    onTap = {
                        // Пока идёт перемотка, каждое касание добавляет ещё шаг
                        if (skipped != 0L) skip(forward = it.x > size.width / 2, steps = 1) else controls = !controls
                    },
                )
            }
            .pointerInput(fullscreen) {
                val audio = context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                val maxVolume = audio.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                var volume = 0f
                var brightness = 0f
                var pulled = 0f
                var pinch = 1f
                detectPlayerDrags(
                    choose = { start, delta ->
                        // У краёв экрана жесты принадлежат системе
                        val edge = 32.dp.toPx()
                        when {
                            !fullscreen -> Drag.SHEET
                            start.y < edge || start.y > size.height - edge -> null
                            start.x < size.width * 0.35f && vm.settings.brightnessGesture -> Drag.BRIGHTNESS
                            start.x > size.width * 0.65f && vm.settings.volumeGesture -> Drag.VOLUME
                            delta.y > 0 -> Drag.EXIT_FULLSCREEN
                            else -> null
                        }
                    },
                    onStart = {
                        pulled = 0f
                        pinch = 1f
                        volume = audio.getStreamVolume(AudioManager.STREAM_MUSIC).toFloat() / maxVolume
                        brightness = activity?.currentBrightness() ?: 0.5f
                    },
                    onDrag = { drag, dy ->
                        // Полный ход жеста занимает 70% высоты
                        val change = -dy / (size.height * 0.7f)
                        when (drag) {
                            Drag.SHEET -> {
                                pulled += dy
                                sheetDrag(dy)
                            }
                            Drag.EXIT_FULLSCREEN -> pulled += dy
                            Drag.VOLUME -> {
                                volume = (volume + change).coerceIn(0f, 1f)
                                audio.setStreamVolume(AudioManager.STREAM_MUSIC, (volume * maxVolume).roundToInt(), 0)
                                hint = Hint(AppIcons.Volume, percent(volume))
                            }
                            Drag.BRIGHTNESS -> {
                                brightness = (brightness + change).coerceIn(0.01f, 1f)
                                activity?.changeBrightness(brightness)
                                hint = Hint(AppIcons.Brightness, percent(brightness))
                            }
                            Drag.PINCH -> Unit
                        }
                    },
                    onPinch = { pinch *= it },
                    onEnd = { drag, velocity ->
                        hint = null
                        val flick = FlickSpeed.toPx()
                        when (drag) {
                            Drag.SHEET ->
                                if (pulled < -48.dp.toPx() || (pulled < 0 && velocity < -flick)) vm.fullscreen = true
                                else sheetDragEnd(velocity)
                            Drag.EXIT_FULLSCREEN -> if (pulled > 48.dp.toPx() || velocity > flick) vm.fullscreen = false
                            Drag.PINCH -> if (pinch > 1.1f) zoom(true) else if (pinch < 0.9f) zoom(false)
                            else -> Unit
                        }
                    },
                    pinchEnabled = fullscreen,
                )
            },
    )

    if (locked) {
        LockedMessage(Modifier.matchParentSize())
        return
    }

    if (skipped != 0L) SkipHint(skipped)
    val shownHint = hint ?: if (speedBeforeBoost != null) Hint(null, "Скорость 2x") else null
    shownHint?.let {
        Row(
            Modifier
                .align(Alignment.TopCenter)
                .padding(top = 24.dp)
                .background(Color.Black.copy(alpha = 0.6f), CircleShape)
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (it.icon != null) Icon(it.icon, null, tint = Color.White, modifier = Modifier.size(20.dp))
            Text(it.text, color = Color.White, fontWeight = FontWeight.Medium)
        }
    }

    // Пауза, ошибка и конец ролика не должны оставлять пользователя без кнопок
    val visible = controls || state.ended || state.failed
    AnimatedVisibility(visible, Modifier.matchParentSize(), enter = fadeIn(), exit = fadeOut()) {
        Controls(
            vm = vm,
            watch = watch,
            scrubbing = scrubbing,
            onTouch = { touches++ },
            onScrub = { scrubbing = it },
            onSettings = { settings = true },
            onChapters = { chapters = it },
        )
    }
    if (state.buffering && !state.failed && !visible) {
        CircularProgressIndicator(Modifier.align(Alignment.Center), color = Color.White)
    }
    if (!visible && !fullscreen) {
        val progress = rememberProgress(state.player)
        Box(
            Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth(progress.fraction)
                .height(2.dp)
                .background(PlayerAccent),
        )
    }
    if (settings) PlayerSettings(state, vm.settings, zoomed, onZoom) { settings = false }
    chapters?.let { list ->
        ChapterList(list, state.player?.currentPosition ?: 0, { state.player?.seekTo(it.startMs) }) { chapters = null }
    }
}

/** Движение быстрее этого считается смахиванием: путь уже не важен */
val FlickSpeed = 400.dp

/**
 * Учитывает движение пальца вместе с промежуточными точками: если кадр задержался, они приходят одной пачкой,
 * и без них у короткого смахивания скорость получается нулевой
 * @param total Пройденный путь. Считаем по нему, а не по координатам, потому что элемент сам едет за пальцем
 */
fun VelocityTracker.addTravel(change: PointerInputChange, total: Offset) {
    change.historical.forEach { addPosition(it.uptimeMillis, total - (change.position - it.position)) }
    addPosition(change.uptimeMillis, total)
}

private suspend fun PointerInputScope.detectPlayerDrags(
    choose: (start: Offset, delta: Offset) -> Drag?,
    onStart: () -> Unit,
    onDrag: (Drag, Float) -> Unit,
    onPinch: (Float) -> Unit,
    onEnd: (Drag, velocity: Float) -> Unit,
    pinchEnabled: Boolean,
) = awaitEachGesture {
    val down = awaitFirstDown(requireUnconsumed = false)
    var total = Offset.Zero
    var drag: Drag? = null
    val tracker = VelocityTracker()
    var movedAt = down.uptimeMillis
    var releasedAt = down.uptimeMillis
    while (true) {
        val event = awaitPointerEvent()
        val pressed = event.changes.filter { it.pressed }
        if (pressed.isEmpty()) {
            releasedAt = event.changes.maxOf { it.uptimeMillis }
            break
        }
        if (pressed.size > 1 && pinchEnabled && (drag == null || drag == Drag.PINCH)) {
            if (drag == null) onStart()
            drag = Drag.PINCH
            onPinch(event.calculateZoom())
            event.changes.forEach { it.consume() }
            continue
        }
        if (drag == Drag.PINCH) {
            event.changes.forEach { it.consume() }
            continue
        }
        val change = event.changes.firstOrNull { it.id == down.id } ?: break
        if (drag == null && change.isConsumed) break
        val delta = change.positionChange()
        total += delta
        movedAt = change.uptimeMillis
        tracker.addTravel(change, total)
        if (drag == null) {
            if (total.getDistance() < viewConfiguration.touchSlop) continue
            if (abs(total.y) < abs(total.x)) break
            drag = choose(down.position, total) ?: break
            onStart()
        }
        change.consume()
        onDrag(drag, delta.y)
    }
    // Палец остановился и только потом отпущен: это не смахивание
    val velocity = if (releasedAt - movedAt > 80) 0f else tracker.calculateVelocity().y
    drag?.let { onEnd(it, velocity) }
}

private fun percent(value: Float) = "${(value * 100).roundToInt()}%"

private fun Activity.currentBrightness(): Float {
    val own = window.attributes.screenBrightness
    if (own >= 0) return own
    return Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS, 128) / 255f
}

/** @param value От 0 до 1, отрицательное возвращает системную яркость */
fun Activity.changeBrightness(value: Float) {
    window.attributes = window.attributes.apply { screenBrightness = value }
}

@Composable
private fun BoxScope.SkipHint(skippedMs: Long) {
    val forward = skippedMs > 0
    Box(
        Modifier
            .align(if (forward) Alignment.CenterEnd else Alignment.CenterStart)
            .fillMaxHeight()
            .fillMaxWidth(0.4f)
            .clip(
                if (forward) RoundedCornerShape(topStartPercent = 50, bottomStartPercent = 50)
                else RoundedCornerShape(topEndPercent = 50, bottomEndPercent = 50),
            )
            .background(Color.White.copy(alpha = 0.2f)),
        contentAlignment = Alignment.Center,
    ) {
        Text("${if (forward) "+" else "−"}${abs(skippedMs) / 1000} сек.", color = Color.White, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun LockedMessage(modifier: Modifier) {
    Box(modifier.background(Color.Black.copy(alpha = 0.75f)).padding(24.dp), contentAlignment = Alignment.Center) {
        Text("Видео доступно спонсорам канала на сайте smotrelka.su", color = Color.White)
    }
}

data class Progress(val position: Long = 0, val buffered: Long = 0, val duration: Long = 0) {
    val fraction get() = if (duration > 0) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedFraction get() = if (duration > 0) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f
}

/** У Player нет события «позиция изменилась», её положено опрашивать */
@Composable
fun rememberProgress(player: Player?): Progress {
    var progress by remember { mutableStateOf(Progress()) }
    LaunchedEffect(player) {
        while (isActive && player != null) {
            val duration = player.duration.takeIf { it != C.TIME_UNSET } ?: 0
            progress = Progress(player.currentPosition, player.bufferedPosition, duration)
            delay(250)
        }
    }
    return progress
}

@Composable
private fun Controls(
    vm: AppViewModel,
    watch: Watch,
    scrubbing: Boolean,
    onTouch: () -> Unit,
    onScrub: (Boolean) -> Unit,
    onSettings: () -> Unit,
    onChapters: (List<Chapter>) -> Unit,
) {
    val state = vm.player
    val side = if (vm.fullscreen) 24.dp else 4.dp
    // Слой без обработчиков касаний: мимо кнопок жесты проходят к видео
    Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f))) {
        // Во время перемотки место отдано кадру над полосой
        if (!scrubbing) Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().padding(horizontal = side),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerButton(Icons.Default.KeyboardArrowDown, "Свернуть") { vm.back() }
            Text(
                text = if (vm.fullscreen) watch.video.title else "",
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp),
            )
            Text("Автоплей", color = Color.White, fontSize = 12.sp)
            Switch(
                checked = vm.settings.autoplay,
                onCheckedChange = {
                    vm.settings.autoplay = it
                    onTouch()
                },
                modifier = Modifier.scale(0.7f).semantics { contentDescription = "Автовоспроизведение" },
            )
            PlayerButton(Icons.Default.Settings, "Настройки", onClick = onSettings)
        }

        if (!scrubbing) Row(
            Modifier.align(Alignment.Center),
            horizontalArrangement = Arrangement.spacedBy(32.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            PlayerButton(AppIcons.Previous, "Предыдущее видео", enabled = vm.hasPrevious) { vm.playPrevious() }
            when {
                state.failed -> TextButton(onClick = vm::retry) { Text("Не удалось загрузить\nПовторить", color = Color.White) }
                state.buffering -> CircularProgressIndicator(Modifier.size(56.dp), color = Color.White)
                else -> IconButton(
                    onClick = {
                        state.togglePlay()
                        onTouch()
                    },
                    modifier = Modifier.size(56.dp),
                ) {
                    val (icon, label) = when {
                        state.ended -> AppIcons.Replay to "Сначала"
                        state.isPlaying -> AppIcons.Pause to "Пауза"
                        else -> Icons.Default.PlayArrow to "Смотреть"
                    }
                    Icon(icon, label, Modifier.size(48.dp), tint = Color.White)
                }
            }
            PlayerButton(AppIcons.Next, "Следующее видео") { vm.playNext() }
        }

        SeekBar(
            player = state.player,
            previews = watch.seekPreviews,
            description = watch.video.description,
            onChapters = onChapters,
            fullscreen = vm.fullscreen,
            onFullscreen = { vm.fullscreen = !vm.fullscreen },
            onScrub = onScrub,
            modifier = Modifier.align(Alignment.BottomCenter).padding(horizontal = side + 8.dp),
        )
    }
}

@Composable
private fun PlayerButton(icon: ImageVector, label: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick, enabled = enabled) {
        Icon(icon, label, tint = Color.White.copy(alpha = if (enabled) 1f else 0.3f))
    }
}

@kotlin.OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SeekBar(
    player: Player?,
    previews: SeekPreviews?,
    description: String?,
    onChapters: (List<Chapter>) -> Unit,
    fullscreen: Boolean,
    onFullscreen: () -> Unit,
    onScrub: (Boolean) -> Unit,
    modifier: Modifier,
) {
    val progress = rememberProgress(player)
    var target by remember { mutableStateOf<Float?>(null) }
    val fraction = target ?: progress.fraction
    val position = (fraction * progress.duration).toLong()
    val chapters = remember(description, progress.duration) { chaptersOf(description, progress.duration) }
    val chapter = chapters.lastOrNull { it.startMs <= position }

    Column(modifier) {
        target?.let { SeekPreview(previews, position, it, chapter?.title) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "${formatTime(position)} / ${formatTime(progress.duration)}",
                color = Color.White,
                fontSize = 12.sp,
            )
            Box(Modifier.weight(1f)) {
                if (chapter != null) ChapterTitle(chapter.title) { onChapters(chapters) }
            }
            PlayerButton(
                if (fullscreen) AppIcons.FullscreenExit else AppIcons.Fullscreen,
                if (fullscreen) "Выйти из полноэкранного режима" else "На весь экран",
                onClick = onFullscreen,
            )
        }
        Slider(
            value = fraction,
            onValueChange = {
                target = it
                onScrub(true)
            },
            onValueChangeFinished = {
                target?.let { player?.seekTo((it * progress.duration).toLong()) }
                target = null
                onScrub(false)
            },
            enabled = progress.duration > 0,
            modifier = Modifier.height(28.dp).semantics { contentDescription = "Перемотка" },
            thumb = { Box(Modifier.size(14.dp).background(PlayerAccent, CircleShape)) },
            track = {
                Canvas(Modifier.fillMaxWidth().height(3.dp)) {
                    // Без глав это один отрезок на всю ширину
                    val starts = chapters.map { it.startMs.toFloat() / progress.duration }.ifEmpty { listOf(0f) }
                    val gap = 2.dp.toPx()
                    fun bar(part: Float, color: Color) = starts.forEachIndexed { index, start ->
                        val next = starts.getOrNull(index + 1)
                        val left = start * size.width
                        val right = minOf(part * size.width, if (next != null) next * size.width - gap else size.width)
                        if (right > left) {
                            drawRoundRect(color, Offset(left, 0f), Size(right - left, size.height), CornerRadius(size.height / 2))
                        }
                    }
                    bar(1f, Color.White.copy(alpha = 0.3f))
                    bar(progress.bufferedFraction, Color.White.copy(alpha = 0.5f))
                    bar(fraction, PlayerAccent)
                }
            },
        )
    }
}

/** Название текущей главы рядом со временем, открывает список глав */
@Composable
private fun ChapterTitle(title: String, onClick: () -> Unit) = Row(
    Modifier.clip(CircleShape).clickable(onClickLabel = "Список глав", onClick = onClick).padding(horizontal = 6.dp, vertical = 8.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(
        "• $title",
        Modifier.weight(1f, fill = false),
        color = Color.White,
        fontSize = 12.sp,
        fontWeight = FontWeight.Medium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, Modifier.size(16.dp), tint = Color.White)
}

/** Кадр, глава и время над пальцем во время перемотки */
@Composable
private fun SeekPreview(previews: SeekPreviews?, position: Long, fraction: Float, chapter: String?) {
    val frame = previews?.frameAt(position)
    val sheet = rememberSheet(frame?.url)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val width = 220.dp
        Column(
            Modifier.width(width).offset(x = ((maxWidth * fraction) - width / 2).coerceIn(0.dp, (maxWidth - width).coerceAtLeast(0.dp))),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            if (frame != null && sheet != null) {
                Canvas(Modifier.size(144.dp, 81.dp).clip(RoundedCornerShape(8.dp)).background(Color.Black)) {
                    val cell = IntSize(sheet.width / previews.grid, sheet.height / previews.grid)
                    drawImage(
                        sheet,
                        srcOffset = IntOffset(frame.column * cell.width, frame.row * cell.height),
                        srcSize = cell,
                        dstSize = IntSize(size.width.toInt(), size.height.toInt()),
                    )
                }
            }
            if (chapter != null) {
                Text(chapter, color = Color.White, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Text(formatTime(position), color = Color.White, fontWeight = FontWeight.Medium)
        }
    }
}

@Composable
private fun rememberSheet(url: String?): ImageBitmap? {
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        sheet = null
        if (url != null) {
            val request = ImageRequest.Builder(context).data(url).allowHardware(false).build()
            sheet = SingletonImageLoader.get(context).execute(request).image?.toBitmap()?.asImageBitmap()
        }
    }
    return sheet
}

/** Экран не гаснет, пока идёт видео */
@Composable
fun KeepScreenOn(enabled: Boolean) {
    val view = LocalView.current
    DisposableEffect(enabled) {
        view.keepScreenOn = enabled
        onDispose { view.keepScreenOn = false }
    }
}
