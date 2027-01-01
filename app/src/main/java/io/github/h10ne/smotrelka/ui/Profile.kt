package io.github.h10ne.smotrelka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.ChannelsScreen
import io.github.h10ne.smotrelka.PlaylistsScreen
import io.github.h10ne.smotrelka.SettingsScreen
import io.github.h10ne.smotrelka.SubscriptionsScreen
import io.github.h10ne.smotrelka.VideoListScreen
import io.github.h10ne.smotrelka.YouScreen
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.data.Pager
import io.github.h10ne.smotrelka.data.Playlist
import io.github.h10ne.smotrelka.data.Video

/** Вкладка «Вы» */
@Composable
fun You(vm: AppViewModel, screen: YouScreen) = Column(Modifier.fillMaxSize()) {
    TabBar(vm, "Вы") { IconButton({ vm.open(SettingsScreen) }) { Icon(Icons.Outlined.Settings, "Настройки") } }
    val user = vm.account.user
    if (user == null) {
        SignInMessage(vm, "Войдите, чтобы видеть подписки, историю и список «Смотреть позже»")
        return@Column
    }
    // При каждом открытии и после сворачивания видео: история уже другая
    LaunchedEffect(user.id, vm.expanded) { if (!vm.expanded) screen.refresh() }
    Column(Modifier.verticalScroll(screen.scroll).padding(bottom = 16.dp)) {
        val hasChannel = user.channelCreationEnabled
        Row(
            Modifier.fillMaxWidth().clickable(hasChannel) { vm.openChannel(user) }.padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (user.avatarUrl != null) Avatar(user, 72.dp) else Icon(Icons.Default.AccountCircle, null, Modifier.size(72.dp))
            Column {
                Text(user.name, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Secondary(listOfNotNull(user.handle, "Перейти на канал".takeIf { hasChannel }))
            }
        }

        SectionHeader("История") { vm.open(screen.history) }
        TileRow(screen.history.videos, Video::id, screen.history.empty) {
            VideoTile(vm, it, tileWidth) { vm.remove(screen.history, it) }
        }

        SectionHeader("Плейлисты", vm::openPlaylists)
        LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            item { PlaylistTile(screen.watchLater, AppIcons.Later) { vm.open(screen.watchLater) } }
            item { PlaylistTile(screen.liked, Icons.Outlined.ThumbUp) { vm.open(screen.liked) } }
            items(screen.playlists.items, key = { it.id }) {
                PlaylistTile(it.title, it.coverUrl, it.videoCount, AppIcons.Playlist) { vm.openPlaylist(it) }
            }
        }

        HorizontalDivider(Modifier.padding(top = 20.dp, bottom = 8.dp))
        MenuRow(AppIcons.SubscriptionsOutlined, "Мои подписки") { vm.open(ChannelsScreen) }
        MenuRow(Icons.AutoMirrored.Filled.ExitToApp, "Выйти", vm::signOut)
    }
}

private val tileWidth = 160.dp

@Composable
private fun SectionHeader(title: String, onClick: () -> Unit) = Row(
    Modifier.padding(top = 8.dp).clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Text(title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
}

/** Начало списка в одну строку. Целиком он открывается по заголовку */
@Composable
private fun <T : Any> TileRow(pager: Pager<T>, key: (T) -> Any, empty: String, tile: @Composable (T) -> Unit) {
    val error = pager.error
    when {
        pager.items.isNotEmpty() -> LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) { items(pager.items.take(10), key) { tile(it) } }
        error != null -> Message(error, "Повторить", pager::refresh)
        pager.isEmpty -> Secondary(listOf(empty), Modifier.padding(horizontal = 16.dp))
        else -> Loading()
    }
}

@Composable
private fun PlaylistTile(list: VideoListScreen, icon: ImageVector, onClick: () -> Unit) {
    val videos = list.videos
    PlaylistTile(list.title, videos.items.firstOrNull()?.coverImageHorizontalSmallUrl, videos.total, icon, onClick)
}

@Composable
private fun PlaylistTile(title: String, cover: String?, count: Long?, icon: ImageVector, onClick: () -> Unit) =
    Column(Modifier.width(tileWidth).clickable(onClick = onClick)) {
        val shape = RoundedCornerShape(10.dp)
        Box(
            Modifier.fillMaxWidth().aspectRatio(16 / 9f).clip(shape).background(Color(0xFF2A2A2A)),
            contentAlignment = Alignment.Center,
        ) {
            AsyncImage(cover, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.5f)))
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(icon, null, tint = Color.White)
                if (count != null) Text("$count", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium)
            }
        }
        Text(
            title,
            Modifier.padding(top = 8.dp),
            fontSize = 14.sp,
            lineHeight = 19.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }

@Composable
private fun SignInMessage(vm: AppViewModel, text: String) {
    val error = vm.account.error
    if (error != null) Message(error, "Повторить") { vm.account.refresh() }
    else Message(text, "Войти") { vm.open(vm.login) }
}

@Composable
private fun MenuRow(icon: ImageVector, title: String, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 20.dp, vertical = 14.dp),
    horizontalArrangement = Arrangement.spacedBy(20.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Icon(icon, null)
    Text(title, fontSize = 16.sp)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Subscriptions(vm: AppViewModel, screen: SubscriptionsScreen) = Column(Modifier.fillMaxSize()) {
    TabBar(vm, "Подписки")
    if (!vm.account.signedIn) {
        SignInMessage(vm, "Войдите, чтобы видеть новые видео каналов, на которые вы подписаны")
        return@Column
    }
    PullToRefreshBox(
        isRefreshing = screen.videos.refreshing,
        onRefresh = {
            screen.channels.refresh()
            screen.videos.refresh()
        },
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize()) {
            item(key = "channels") {
                LaunchedEffect(screen.channels) {
                    if (screen.channels.items.isEmpty()) screen.channels.loadMore()
                }
                Row(Modifier.padding(bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    LazyRow(Modifier.weight(1f)) {
                        items(screen.channels.items, key = { it.id }) { channel ->
                            Column(
                                Modifier.width(80.dp).clickable { vm.openChannel(channel) }.padding(4.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Avatar(channel, 56.dp)
                                Text(channel.name, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
                            }
                        }
                    }
                    if (screen.channels.items.isNotEmpty()) TextButton({ vm.open(ChannelsScreen) }) { Text("Все") }
                }
            }
            pagerItems(screen.videos, Video::id, "Здесь появятся новые видео ваших каналов") { VideoCard(vm, it) }
        }
    }
}

@Composable
fun Channels(vm: AppViewModel) = Column(Modifier.fillMaxSize()) {
    BackBar(vm, "Мои подписки")
    LazyColumn(Modifier.fillMaxSize()) {
        pagerItems(vm.subscriptions.channels, Channel::id, "Вы пока ни на кого не подписаны") { ChannelRow(it) { vm.openChannel(it) } }
    }
}

@Composable
fun Playlists(vm: AppViewModel, screen: PlaylistsScreen) = Column(Modifier.fillMaxSize()) {
    BackBar(vm, "Плейлисты")
    LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize()) {
        pagerItems(screen.playlists, Playlist::id, "Плейлистов пока нет. Создать их можно на сайте") { playlist ->
            Row(
                Modifier.fillMaxWidth().clickable { vm.openPlaylist(playlist) }.padding(horizontal = 20.dp, vertical = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(AppIcons.Playlist, null)
                Column {
                    Text(playlist.title, fontSize = 16.sp)
                    Secondary(listOf(plural(playlist.videoCount, "видео", "видео", "видео")))
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VideoList(vm: AppViewModel, screen: VideoListScreen) = Column(Modifier.fillMaxSize()) {
    BackBar(vm, screen.title)
    PullToRefreshBox(screen.videos.refreshing, screen.videos::refresh, Modifier.fillMaxSize()) {
        LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize()) {
            pagerItems(screen.videos, Video::id, screen.empty) { video ->
                val remove = { vm.remove(screen, video) }
                VideoRow(vm, video, showChannel = true, onRemove = remove.takeIf { screen.remove != null })
            }
        }
    }
}
