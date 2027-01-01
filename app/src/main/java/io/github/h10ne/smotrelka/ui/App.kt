package io.github.h10ne.smotrelka.ui

import android.Manifest
import android.content.pm.ActivityInfo
import android.os.Build
import android.provider.Settings
import android.view.OrientationEventListener
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.util.lerp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.ChannelScreen
import io.github.h10ne.smotrelka.ChannelsScreen
import io.github.h10ne.smotrelka.HomeScreen
import io.github.h10ne.smotrelka.LoginScreen
import io.github.h10ne.smotrelka.NavigatorScreen
import io.github.h10ne.smotrelka.PlaylistsScreen
import io.github.h10ne.smotrelka.SearchScreen
import io.github.h10ne.smotrelka.SettingsScreen
import io.github.h10ne.smotrelka.SubscriptionsScreen
import io.github.h10ne.smotrelka.Tab
import io.github.h10ne.smotrelka.Theme
import io.github.h10ne.smotrelka.Updater
import io.github.h10ne.smotrelka.VideoListScreen
import io.github.h10ne.smotrelka.Watch
import io.github.h10ne.smotrelka.YouScreen
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.notificationsAllowed
import io.github.h10ne.smotrelka.player.PlayerState
import kotlin.math.roundToInt
import kotlinx.coroutines.launch

private val MiniHeight = 60.dp
private val MiniWidth = 106.dp
private val TabsHeight = 56.dp

@Composable
fun App(vm: AppViewModel) {
    val dark = when (vm.settings.theme) {
        Theme.SYSTEM -> isSystemInDarkTheme()
        Theme.LIGHT -> false
        Theme.DARK -> true
    }
    AppTheme(dark) { Content(vm, dark) }
}

@Composable
private fun Content(vm: AppViewModel, darkTheme: Boolean) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        BackHandler(enabled = vm.canGoBack) { vm.back() }
        KeepScreenOn(vm.player.isPlaying && vm.expanded)
        FullscreenEffects(vm, darkTheme)
        NotificationPermission(vm)
        if (vm.updater.installPending) {
            val context = LocalContext.current
            LifecycleResumeEffect(Unit) {
                vm.updater.install(context)
                onPauseOrDispose { }
            }
        }
        val watch = vm.watch
        Box(Modifier.fillMaxSize()) {
            if (!vm.inPictureInPicture && !vm.fullscreen) {
                Column(Modifier.fillMaxSize()) {
                    Box(Modifier.weight(1f).padding(bottom = if (watch != null) MiniHeight else 0.dp)) { Screens(vm) }
                    Tabs(vm)
                }
                if (vm.updater.bannerVisible) UpdateBanner(vm.updater)
            }
            if (watch != null) WatchSheet(vm, watch)
        }
    }
}

@Composable
private fun Screens(vm: AppViewModel) = when (val screen = vm.screen) {
    is HomeScreen -> Home(vm, screen)
    is NavigatorScreen -> Navigator(vm, screen)
    is SearchScreen -> Box(Modifier.statusBarsPadding()) { Search(vm, screen) }
    is ChannelScreen -> ChannelPage(vm, screen)
    is SubscriptionsScreen -> Subscriptions(vm, screen)
    is YouScreen -> You(vm, screen)
    is LoginScreen -> Login(vm, screen)
    is SettingsScreen -> SettingsPage(vm)
    is ChannelsScreen -> Channels(vm)
    is PlaylistsScreen -> Playlists(vm, screen)
    is VideoListScreen -> VideoList(vm, screen)
}

/** Выбранная вкладка отличается закрашенным значком и жирной подписью, без подложки */
@Composable
private fun Tabs(vm: AppViewModel) {
    val scope = rememberCoroutineScope()
    Row(Modifier.fillMaxWidth().navigationBarsPadding().height(TabsHeight).selectableGroup()) {
        @Composable
        fun tab(tab: Tab, icon: ImageVector, selectedIcon: ImageVector, avatar: Channel? = null, scrollToTop: suspend () -> Unit = {}) {
            val screen = vm.root(tab)
            val selected = vm.tab == screen
            Column(
                Modifier.weight(1f).fillMaxHeight().selectable(
                    selected = selected,
                    interactionSource = null,
                    indication = null,
                    role = Role.Tab,
                    // Повторное нажатие на открытую вкладку возвращает к началу списка
                    onClick = { if (vm.screen == screen) scope.launch { scrollToTop() } else vm.selectTab(screen) },
                ),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterVertically),
            ) {
                if (avatar?.avatarUrl != null) {
                    val ring = if (selected) Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape) else Modifier
                    Avatar(avatar, 26.dp, ring)
                } else {
                    Icon(if (selected) selectedIcon else icon, null, Modifier.size(26.dp))
                }
                Text(tab.title, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
            }
        }
        vm.settings.tabs.forEach {
            when (it) {
                Tab.HOME -> tab(it, Icons.Outlined.Home, Icons.Default.Home) { vm.home.listState.animateScrollToItem(0) }
                Tab.NAVIGATOR -> tab(it, AppIcons.ExploreOutlined, AppIcons.Explore) { vm.navigator.listState.animateScrollToItem(0) }
                Tab.SUBSCRIPTIONS ->
                    tab(it, AppIcons.SubscriptionsOutlined, AppIcons.Subscriptions) { vm.subscriptions.listState.animateScrollToItem(0) }
                Tab.SEARCH -> tab(it, Icons.Default.Search, AppIcons.SearchFilled) { vm.search.listState.animateScrollToItem(0) }
                Tab.YOU -> tab(it, Icons.Outlined.AccountCircle, Icons.Default.AccountCircle, vm.account.user)
            }
        }
    }
}

/**
 * Страница видео поверх остальных экранов. Сворачивается в мини-плеер над вкладками.
 *
 * Кадр всегда остаётся одним и тем же элементом вёрстки и только меняет размер, поэтому видео не прерывается
 */
@Composable
private fun WatchSheet(vm: AppViewModel, watch: Watch) = BoxWithConstraints(Modifier.fillMaxSize()) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    val activity = LocalActivity.current
    val immersive = vm.fullscreen || vm.inPictureInPicture
    var zoomed by remember { mutableStateOf(false) }

    // 0 развёрнуто, 1 свёрнуто
    val collapse = remember { Animatable(1f) }
    LaunchedEffect(vm.expanded) { collapse.animateTo(if (vm.expanded) 0f else 1f) }

    val statusBar = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navigationBar = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val travel = with(density) { (maxHeight - TabsHeight - navigationBar - MiniHeight).toPx() }
    // Вертикальному видео отдаём больше места, но не больше половины экрана
    val videoHeight = maxOf(maxWidth / PlayerState.DEFAULT_ASPECT, minOf(maxWidth / vm.player.aspect, maxHeight / 2))

    fun settle(velocity: Float) {
        val value = collapse.value
        val flick = with(density) { FlickSpeed.toPx() }
        val target = when {
            // Короткое быстрое смахивание решает само
            velocity > flick -> false
            velocity < -flick -> true
            // Медленно тянуть надо хотя бы четверть пути
            else -> if (vm.expanded) value < 0.25f else value < 0.75f
        }
        vm.expanded = target
        scope.launch { collapse.animateTo(if (target) 0f else 1f) }
    }

    fun drag(dy: Float) {
        scope.launch { collapse.snapTo((collapse.value + dy / travel).coerceIn(0f, 1f)) }
    }

    Box(
        Modifier
            .offset { IntOffset(0, if (immersive) 0 else (collapse.value * travel).roundToInt()) }
            .fillMaxSize(),
    ) {
        if (!immersive) {
            // Фон страницы, под ним не должен просвечивать список
            Box(
                Modifier.fillMaxSize().graphicsLayer { alpha = (1 - collapse.value * 1.5f).coerceIn(0f, 1f) }
                    .background(MaterialTheme.colorScheme.background),
            ) {
                Box(Modifier.fillMaxWidth().height(statusBar).background(Color.Black))
                if (vm.expanded || collapse.value < 1f) {
                    WatchPage(vm, watch, Modifier.fillMaxSize().padding(top = statusBar + videoHeight).navigationBarsPadding())
                }
            }
            if (!vm.expanded) MiniBar(vm, watch, collapse.value, ::drag, ::settle)
        }

        Box(
            if (immersive) Modifier.fillMaxSize()
            else Modifier.layout { measurable, constraints ->
                val part = collapse.value
                val width = lerp(constraints.maxWidth, MiniWidth.roundToPx(), part)
                val height = lerp(videoHeight.roundToPx(), MiniHeight.roundToPx(), part)
                val top = lerp(statusBar.roundToPx(), 0, part)
                val placeable = measurable.measure(Constraints.fixed(width, height))
                layout(width, height + top) { placeable.place(0, top) }
            },
        ) {
            VideoSurface(vm, watch, zoomed && vm.fullscreen, Modifier.fillMaxSize())
            if (vm.expanded && !vm.inPictureInPicture) {
                PlayerOverlay(
                    vm = vm,
                    watch = watch,
                    zoomed = zoomed,
                    onZoom = { zoomed = it },
                    onSheetDrag = ::drag,
                    onSheetDragEnd = ::settle,
                )
            } else if (!vm.inPictureInPicture) {
                Box(
                    Modifier.matchParentSize().draggableVertically(::drag, ::settle)
                        .clickable(onClickLabel = "Развернуть") { vm.expanded = true },
                )
            }
        }
    }
    DisposableEffect(vm.fullscreen) {
        // Яркость, выставленная жестом, действует только на полном экране
        onDispose { activity?.changeBrightness(-1f) }
    }
}

@Composable
private fun MiniBar(vm: AppViewModel, watch: Watch, shown: Float, onDrag: (Float) -> Unit, onDragEnd: (Float) -> Unit) {
    val state = vm.player
    val progress = rememberProgress(state.player)
    Surface(
        Modifier
            .fillMaxWidth()
            .height(MiniHeight)
            .alpha(((shown - 0.7f) / 0.3f).coerceIn(0f, 1f))
            .draggableVertically(onDrag, onDragEnd)
            .clickable { vm.expanded = true },
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Box {
            Row(Modifier.fillMaxSize().padding(start = MiniWidth + 12.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(watch.video.title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                    Secondary(listOfNotNull(watch.video.channel?.name))
                }
                IconButton(state::togglePlay) {
                    if (state.isPlaying) Icon(AppIcons.Pause, "Пауза") else Icon(Icons.Default.PlayArrow, "Смотреть")
                }
                IconButton(vm::close) { Icon(Icons.Default.Close, "Закрыть") }
            }
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(progress.fraction).height(2.dp).background(PlayerAccent))
        }
    }
}

@Composable
private fun Modifier.draggableVertically(onDrag: (Float) -> Unit, onDragEnd: (Float) -> Unit): Modifier {
    val drag by rememberUpdatedState(onDrag)
    val dragEnd by rememberUpdatedState(onDragEnd)
    return pointerInput(Unit) {
        val tracker = VelocityTracker()
        var total = 0f
        detectVerticalDragGestures(
            onDragStart = {
                tracker.resetTracking()
                total = 0f
            },
            onDragEnd = { dragEnd(tracker.calculateVelocity().y) },
            onDragCancel = { dragEnd(0f) },
        ) { change, dy ->
            change.consume()
            total += dy
            tracker.addTravel(change, Offset(0f, total))
            drag(dy)
        }
    }
}

/** Ориентация экрана и системные панели. Поворот телефона открывает и закрывает полный экран */
@Composable
private fun UpdateBanner(updater: Updater) = Surface(
    Modifier.statusBarsPadding().padding(8.dp).fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceVariant,
    shadowElevation = 8.dp,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.weight(1f)) { UpdateRow(updater) }
        IconButton(updater::hideBanner) { Icon(Icons.Default.Close, "Закрыть") }
    }
}

/** С Android 13 уведомления нужно разрешить. Гостю они не нужны, его не спрашиваем */
@Composable
private fun NotificationPermission(vm: AppViewModel) {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
    val context = LocalContext.current
    val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        vm.settings.askedNotifications = true
        vm.updateChecks()
    }
    val needed = vm.account.signedIn && vm.settings.notifications && !vm.settings.askedNotifications
    LaunchedEffect(needed) {
        if (needed && !context.notificationsAllowed()) request.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
}

@Composable
private fun FullscreenEffects(vm: AppViewModel, darkTheme: Boolean) {
    val activity = LocalActivity.current ?: return
    val fullscreen = vm.fullscreen
    val horizontal = vm.player.aspect >= 1f

    LaunchedEffect(fullscreen, horizontal) {
        activity.requestedOrientation =
            if (fullscreen && horizontal) ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        if (fullscreen) bars.hide(WindowInsetsCompat.Type.systemBars()) else bars.show(WindowInsetsCompat.Type.systemBars())
    }

    LaunchedEffect(vm.expanded, darkTheme) {
        // Над открытым видео статус-бар чёрный, значки на нём должны быть светлыми
        val bars = WindowCompat.getInsetsController(activity.window, activity.window.decorView)
        bars.isAppearanceLightStatusBars = !vm.expanded && !darkTheme
        bars.isAppearanceLightNavigationBars = !darkTheme
    }

    DisposableEffect(vm.expanded) {
        val listener = object : OrientationEventListener(activity) {
            private var sideways: Boolean? = null

            override fun onOrientationChanged(degrees: Int) {
                val now = when (degrees) {
                    in 60..120, in 240..300 -> true
                    in 0..30, in 330..359 -> false
                    else -> return
                }
                // Реагируем только на сам поворот, иначе кнопка полного экрана сразу отменялась бы
                val turned = sideways != null && sideways != now
                sideways = now
                val autoRotate = Settings.System.getInt(activity.contentResolver, Settings.System.ACCELEROMETER_ROTATION, 0) == 1
                if (turned && autoRotate && vm.player.aspect >= 1f) vm.fullscreen = now
            }
        }
        if (vm.expanded) listener.enable()
        onDispose(listener::disable)
    }
}
