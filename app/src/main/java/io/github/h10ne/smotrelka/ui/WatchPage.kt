package io.github.h10ne.smotrelka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.ThumbUp
import androidx.compose.material.icons.outlined.ThumbUp
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.Watch
import io.github.h10ne.smotrelka.WatchPanel
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.data.Comment
import io.github.h10ne.smotrelka.data.Reactions
import io.github.h10ne.smotrelka.data.Video

/** Всё, что ниже плеера: описание, комментарии и похожие видео */
@Composable
fun WatchPage(vm: AppViewModel, watch: Watch, modifier: Modifier = Modifier) {
    val seek: (Long) -> Unit = { vm.player.player?.seekTo(it) }
    Box(modifier) {
        LazyColumn(state = watch.listState, modifier = Modifier.fillMaxSize()) {
            item(key = "info") { Info(vm, watch) }
            pagerItems(watch.related, Video::id, "Похожих видео нет") { VideoCard(vm, it) }
        }
        when (watch.panel) {
            WatchPanel.DESCRIPTION -> Panel(vm, "Описание") { Description(watch.video, seek) }
            WatchPanel.COMMENTS -> Panel(vm, "Комментарии ${compact(watch.video.commentsCount)}") { Comments(vm, watch, seek) }
            null -> Unit
        }
    }
}

@Composable
private fun Panel(vm: AppViewModel, title: String, content: @Composable () -> Unit) {
    // Пустой clickable не пропускает касания к списку под панелью
    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)
            .clickable(interactionSource = null, indication = null) {},
    ) {
        Row(Modifier.padding(start = 16.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
            IconButton({ vm.back() }) { Icon(Icons.Default.Close, "Закрыть") }
        }
        HorizontalDivider()
        content()
    }
}

@Composable
private fun Info(vm: AppViewModel, watch: Watch) {
    val context = LocalContext.current
    val video = watch.video
    LaunchedEffect(watch, vm.account.signedIn) { vm.loadMarks(watch) }
    Column {
        Column(Modifier.fillMaxWidth().clickable { watch.panel = WatchPanel.DESCRIPTION }.padding(12.dp)) {
            Text(video.title, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Secondary(listOfNotNull(video.viewCountFormated, video.publishedAt?.timeAgoInWords, "ещё"), Modifier.padding(top = 4.dp))
        }
        video.channel?.let { channel ->
            Row(
                Modifier.fillMaxWidth().clickable { vm.openChannel(channel) }.padding(horizontal = 12.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(channel, 36.dp)
                Column(Modifier.weight(1f)) {
                    ChannelName(channel, fontSize = 15)
                    // В карточке из ленты числа подписчиков нет, оно приходит вместе с подробностями
                    if (channel.subscribersCount > 0) Secondary(listOf(subscribers(channel)))
                }
                SubscribeButton(vm, channel)
            }
        }
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val marks = watch.reactions ?: Reactions(likesCount = video.likesCount, dislikesCount = video.dislikesCount)
            Pill(Modifier.toggleable(marks.liked, role = Role.Checkbox) { vm.react(watch, like = true) }) {
                Icon(if (marks.liked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp, "Нравится", Modifier.size(16.dp))
                Text(compact(marks.likesCount), fontSize = 13.sp)
            }
            Pill(Modifier.toggleable(marks.disliked, role = Role.Checkbox) { vm.react(watch, like = false) }) {
                Icon(
                    if (marks.disliked) Icons.Filled.ThumbUp else Icons.Outlined.ThumbUp,
                    "Не нравится",
                    Modifier.size(16.dp).rotate(180f),
                )
                Text(compact(marks.dislikesCount), fontSize = 13.sp)
            }
            val saved = watch.inWatchLater == true
            Pill(Modifier.toggleable(saved, role = Role.Checkbox) { vm.toggleWatchLater(watch) }) {
                Icon(if (saved) Icons.Default.Check else AppIcons.Later, null, Modifier.size(16.dp))
                Text(if (saved) "В списке" else "Позже", fontSize = 13.sp)
            }
            Pill(Modifier.clickable { context.share(video.webUrl) }) {
                Icon(Icons.Default.Share, null, Modifier.size(16.dp))
                Text("Поделиться", fontSize = 13.sp)
            }
        }
        Row(
            Modifier
                .fillMaxWidth()
                .padding(12.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .clickable(enabled = video.commentsEnabled) { watch.panel = WatchPanel.COMMENTS }
                .padding(14.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(if (video.commentsEnabled) "Комментарии" else "Комментарии отключены", fontWeight = FontWeight.Medium)
            if (video.commentsEnabled) Text(compact(video.commentsCount), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Pill(modifier: Modifier, content: @Composable RowScope.() -> Unit) = Row(
    Modifier.clip(RoundedCornerShape(50)).background(MaterialTheme.colorScheme.surfaceVariant).then(modifier)
        .padding(horizontal = 14.dp, vertical = 9.dp),
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalAlignment = Alignment.CenterVertically,
    content = content,
)

@Composable
private fun Description(video: Video, onSeek: (Long) -> Unit) {
    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(video.title, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Secondary(listOfNotNull(video.viewCountFormated, video.publishedAt?.date))
        SelectionContainer {
            Text(linkify(video.description.orEmpty().ifBlank { "Описания нет" }, MaterialTheme.colorScheme.primary, onSeek), fontSize = 14.sp)
        }
    }
}

@Composable
private fun Comments(vm: AppViewModel, watch: Watch, onSeek: (Long) -> Unit) {
    LazyColumn(state = watch.commentsState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
        item(key = "order") {
            Chips(listOf(false, true), watch.oldestFirst, { if (it) "Сначала старые" else "Сначала новые" }, watch::sortComments)
        }
        pagerItems(watch.comments, Comment::id, "Комментариев пока нет") { comment ->
            Column {
                CommentItem(comment, vm::openChannel, onSeek)
                val replies = watch.replies[comment.id]
                if (comment.repliesCount > 0) {
                    TextButton({ watch.toggleReplies(comment) }, Modifier.padding(start = 52.dp)) {
                        Text(if (replies != null) "Скрыть ответы" else plural(comment.repliesCount, "ответ", "ответа", "ответов"))
                    }
                }
                if (replies != null) {
                    Column(Modifier.padding(start = 40.dp)) {
                        replies.items.forEach { CommentItem(it, vm::openChannel, onSeek) }
                        when {
                            replies.loading -> Loading()
                            replies.failed -> Message(replies.error.orEmpty(), "Повторить", replies::loadMore)
                            !replies.ended -> TextButton(replies::loadMore, Modifier.padding(start = 8.dp)) { Text("Ещё ответы") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CommentItem(comment: Comment, onChannel: (Channel) -> Unit, onSeek: (Long) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        comment.author?.let { Avatar(it, 32.dp, Modifier.clickable { onChannel(it) }) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            val name = comment.author?.name.orEmpty()
            Secondary(
                listOfNotNull(
                    if (comment.byChannelOwner) "$name (автор)" else name,
                    comment.createdAt?.timeAgoInWords,
                    "закреплён".takeIf { comment.pinned },
                ),
            )
            // Комментарий без текста состоит из одного стикера, картинку стикера API не отдаёт
            Text(linkify(comment.body.orEmpty().ifBlank { "[стикер]" }, MaterialTheme.colorScheme.primary, onSeek), fontSize = 14.sp, lineHeight = 19.sp)
            if (comment.likesCount > 0) {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.ThumbUp, "Нравится", Modifier.size(12.dp), tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Secondary(listOf(compact(comment.likesCount)))
                }
            }
        }
    }
}
