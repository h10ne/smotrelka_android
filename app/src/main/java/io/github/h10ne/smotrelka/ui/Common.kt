package io.github.h10ne.smotrelka.ui

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconToggleButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.data.Pager
import io.github.h10ne.smotrelka.data.Video

@Composable
fun Thumbnail(video: Video, url: String?, modifier: Modifier = Modifier) {
    Box(modifier.aspectRatio(16 / 9f).background(MaterialTheme.colorScheme.surfaceVariant)) {
        AsyncImage(url, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        Row(
            Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(4.dp))
                .padding(horizontal = 5.dp, vertical = 1.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (video.locked) Icon(Icons.Default.Lock, "Для спонсоров", Modifier.size(12.dp), tint = Color.White)
            Text(video.durationFormatted.orEmpty(), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.Medium)
        }
        if (video.progressPercent > 0) {
            val part = (video.progressPercent / 100).toFloat().coerceIn(0f, 1f)
            Box(Modifier.align(Alignment.BottomStart).fillMaxWidth(part).height(3.dp).background(PlayerAccent))
        }
    }
}

/** Карточка во всю ширину, как в ленте */
@Composable
fun VideoCard(vm: AppViewModel, video: Video) {
    Column(Modifier.fillMaxWidth().clickable { vm.play(video) }.padding(bottom = 20.dp)) {
        Thumbnail(video, video.coverImageHorizontalUrl)
        Row(Modifier.padding(start = 12.dp, top = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            video.channel?.let { Avatar(it, 40.dp, Modifier.clickable { vm.openChannel(it) }) }
            Column(Modifier.weight(1f)) {
                Text(video.title, fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Secondary(listOfNotNull(video.channel?.name, video.viewCountFormated, video.publishedAt?.timeAgoInWords), maxLines = 2)
            }
            VideoMenu(vm, video)
        }
    }
}

/** @param onRemove Убрать из открытого списка, null, если это не личный список */
@Composable
private fun VideoMenu(vm: AppViewModel, video: Video, onRemove: (() -> Unit)? = null) {
    val context = LocalContext.current
    var open by remember { mutableStateOf(false) }

    @Composable
    fun item(title: String, onClick: () -> Unit) = DropdownMenuItem(
        text = { Text(title) },
        onClick = {
            open = false
            onClick()
        },
    )
    Box {
        IconButton({ open = true }, Modifier.size(36.dp)) { Icon(Icons.Default.MoreVert, "Ещё", Modifier.size(20.dp)) }
        DropdownMenu(open, { open = false }) {
            if (onRemove != null) item("Убрать из списка", onRemove)
            item("Смотреть позже") { vm.addToWatchLater(video) }
            item("Поделиться") { context.share(video.webUrl) }
        }
    }
}

/** Карточка с картинкой слева, как в списке видео канала */
@Composable
fun VideoRow(vm: AppViewModel, video: Video, showChannel: Boolean = false, onRemove: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().clickable { vm.play(video) }.padding(start = 12.dp, top = 8.dp, bottom = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Thumbnail(video, video.coverImageHorizontalSmallUrl, Modifier.width(160.dp).clip(RoundedCornerShape(8.dp)))
        VideoText(video, Modifier.weight(1f), showChannel)
        VideoMenu(vm, video, onRemove)
    }
}

/** Карточка для горизонтального ряда */
@Composable
fun VideoTile(vm: AppViewModel, video: Video, width: Dp = 220.dp, onRemove: (() -> Unit)? = null) {
    Column(Modifier.width(width).clickable { vm.play(video) }) {
        Thumbnail(video, video.coverImageHorizontalSmallUrl, Modifier.clip(RoundedCornerShape(10.dp)))
        Row(Modifier.padding(top = 8.dp)) {
            VideoText(video, Modifier.weight(1f), showChannel = true)
            VideoMenu(vm, video, onRemove)
        }
    }
}

@Composable
private fun VideoText(video: Video, modifier: Modifier, showChannel: Boolean = false) = Column(modifier) {
    Text(video.title, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 2, overflow = TextOverflow.Ellipsis)
    if (showChannel) Secondary(listOfNotNull(video.channel?.name))
    Secondary(listOfNotNull(video.viewCountFormated, video.publishedAt?.timeAgoInWords), maxLines = 2)
}

@Composable
fun Secondary(parts: List<String>, modifier: Modifier = Modifier, maxLines: Int = 1) = Text(
    parts.joinToString(" · "),
    modifier,
    color = MaterialTheme.colorScheme.onSurfaceVariant,
    fontSize = 12.sp,
    lineHeight = 17.sp,
    maxLines = maxLines,
    overflow = TextOverflow.Ellipsis,
)

@Composable
fun Avatar(channel: Channel, size: Dp, modifier: Modifier = Modifier) = AsyncImage(
    model = channel.avatarUrl,
    contentDescription = channel.name,
    contentScale = ContentScale.Crop,
    modifier = Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceVariant).then(modifier),
)

@Composable
fun ChannelName(channel: Channel, modifier: Modifier = Modifier, fontSize: Int = 14) =
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(
            channel.name,
            Modifier.weight(1f, fill = false),
            fontSize = fontSize.sp,
            fontWeight = FontWeight.Medium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (channel.verified) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.CheckCircle, "Подтверждён", Modifier.size(14.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }

@Composable
fun ChannelRow(channel: Channel, onClick: () -> Unit) = Row(
    Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 10.dp),
    horizontalArrangement = Arrangement.spacedBy(16.dp),
    verticalAlignment = Alignment.CenterVertically,
) {
    Avatar(channel, 64.dp)
    Column(Modifier.weight(1f)) {
        ChannelName(channel, fontSize = 16)
        Secondary(listOfNotNull(channel.handle))
        Secondary(listOf(subscribers(channel), plural(channel.videosCount, "видео", "видео", "видео")))
    }
}

fun subscribers(channel: Channel) = plural(channel.subscribersCount, "подписчик", "подписчика", "подписчиков")

@Composable
fun <T> Chips(options: List<T>, selected: T, title: (T) -> String, onSelect: (T) -> Unit, modifier: Modifier = Modifier) = Row(
    modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
) {
    options.forEach {
        FilterChip(
            selected = it == selected,
            onClick = { onSelect(it) },
            label = { Text(title(it)) },
            border = null,
            shape = RoundedCornerShape(8.dp),
            colors = FilterChipDefaults.filterChipColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant,
                labelColor = MaterialTheme.colorScheme.onSurface,
                selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                selectedLabelColor = MaterialTheme.colorScheme.surface,
            ),
        )
    }
}

/** Элементы списка с подгрузкой: сами данные, затем индикатор, ошибка или [empty] */
fun <T : Any> LazyListScope.pagerItems(
    pager: Pager<T>,
    key: (T) -> Any,
    empty: String,
    autoLoad: Boolean = true,
    content: @Composable (T) -> Unit,
) {
    items(pager.items.size, key = { key(pager.items[it]) }) { index ->
        // Следующая страница грузится заранее, за несколько карточек до конца
        if (autoLoad && index >= pager.items.size - 5 && !pager.failed) LaunchedEffect(pager.items.size) { pager.loadMore() }
        content(pager.items[index])
    }
    // Без ключа: иначе список удержит на экране индикатор загрузки и откроется прокрученным вниз
    item {
        LaunchedEffect(pager) { if (pager.items.isEmpty()) pager.loadMore() }
        val error = pager.error
        when {
            error != null -> Message(error, "Повторить", pager::loadMore)
            pager.isEmpty -> Message(empty)
            pager.loading && !pager.refreshing -> Loading()
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BackBar(vm: AppViewModel, title: String, actions: @Composable RowScope.() -> Unit = {}) = TopAppBar(
    title = { Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = 18.sp) },
    navigationIcon = { IconButton({ vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") } },
    actions = actions,
)

/** Кнопка подписки. На своём канале её нет */
@Composable
fun SubscribeButton(vm: AppViewModel, channel: Channel) {
    if (channel.id == vm.account.user?.id) return
    LaunchedEffect(channel.id, vm.account.signedIn) { vm.loadSubscription(channel) }
    val subscription = vm.subscribed[channel.id]
    val subscribed = subscription?.subscribed == true
    val colors = if (subscribed) ButtonDefaults.buttonColors(MaterialTheme.colorScheme.surfaceVariant, MaterialTheme.colorScheme.onSurface)
    else ButtonDefaults.buttonColors(MaterialTheme.colorScheme.onSurface, MaterialTheme.colorScheme.surface)
    Button({ vm.toggleSubscription(channel) }, colors = colors, contentPadding = PaddingValues(horizontal = 14.dp)) {
        Text(if (subscribed) "Вы подписаны" else "Подписаться", fontSize = 13.sp)
    }
    if (subscription != null && subscribed) {
        IconToggleButton(subscription.notificationsEnabled, { vm.toggleBell(channel) }) {
            Icon(
                if (subscription.notificationsEnabled) Icons.Filled.Notifications else Icons.Outlined.Notifications,
                "Уведомления о новых видео",
                tint = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}

@Composable
fun Loading() = Box(Modifier.fillMaxWidth().padding(24.dp), contentAlignment = Alignment.Center) {
    CircularProgressIndicator(Modifier.size(32.dp))
}

@Composable
fun Message(text: String, action: String? = null, onAction: () -> Unit = {}) = Column(
    Modifier.fillMaxWidth().padding(32.dp),
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(16.dp),
) {
    Text(text, textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant)
    if (action != null) Button(onAction) { Text(action) }
}

fun Context.share(url: String) {
    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, url)
    startActivity(Intent.createChooser(intent, null))
}
