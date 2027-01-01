package io.github.h10ne.smotrelka.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import io.github.h10ne.smotrelka.AppViewModel
import io.github.h10ne.smotrelka.ChannelScreen
import io.github.h10ne.smotrelka.ChannelSort
import io.github.h10ne.smotrelka.HomeScreen
import io.github.h10ne.smotrelka.NavigatorScreen
import io.github.h10ne.smotrelka.SearchScreen
import io.github.h10ne.smotrelka.SearchType
import io.github.h10ne.smotrelka.data.Channel
import io.github.h10ne.smotrelka.data.SearchFilters
import io.github.h10ne.smotrelka.data.Video

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Home(vm: AppViewModel, screen: HomeScreen) {
    LaunchedEffect(Unit) { screen.loadCategories() }
    val scroll = TopAppBarDefaults.enterAlwaysScrollBehavior()
    Column(Modifier.fillMaxSize().nestedScroll(scroll.nestedScrollConnection)) {
        TopAppBar(
            title = {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        Modifier.size(28.dp).background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.small),
                        contentAlignment = Alignment.Center,
                    ) { Icon(Icons.Default.PlayArrow, null, tint = MaterialTheme.colorScheme.onPrimary) }
                    Text("Смотрелка", fontWeight = FontWeight.Bold, fontSize = 20.sp)
                }
            },
            actions = { SearchAction(vm) },
            colors = TopAppBarDefaults.topAppBarColors(scrolledContainerColor = MaterialTheme.colorScheme.surface),
            scrollBehavior = scroll,
        )
        Chips(
            options = listOf(HomeScreen.ALL, HomeScreen.RECENT) + screen.categories,
            selected = screen.selected,
            title = { it.title },
            onSelect = screen::select,
        )
        PullToRefreshBox(
            isRefreshing = screen.videos.refreshing,
            onRefresh = {
                screen.loadCategories()
                screen.videos.refresh()
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(top = 4.dp)) {
                pagerItems(screen.videos, Video::id, "Здесь пока нет видео") { VideoCard(vm, it) }
            }
        }
    }
}

/** Поиск доступен отовсюду, даже если его вкладка скрыта */
@Composable
fun SearchAction(vm: AppViewModel) = IconButton({ vm.selectTab(vm.search) }) { Icon(Icons.Default.Search, "Поиск") }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TabBar(vm: AppViewModel, title: String, actions: @Composable () -> Unit = {}) = TopAppBar(
    title = { Text(title, fontWeight = FontWeight.Bold, fontSize = 20.sp) },
    actions = {
        SearchAction(vm)
        actions()
    },
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun Navigator(vm: AppViewModel, screen: NavigatorScreen) {
    Column(Modifier.fillMaxSize()) {
        TabBar(vm, "Навигатор")
        PullToRefreshBox(screen.sections.refreshing, screen.sections::refresh, Modifier.fillMaxSize()) {
            LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize()) {
                pagerItems(screen.sections, { it.category.id }, "Здесь пока нет видео") { section ->
                    Column(Modifier.padding(bottom = 20.dp)) {
                        Row(
                            Modifier.fillMaxWidth().clickable { vm.openCategory(section.category) }.padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(section.category.title, Modifier.weight(1f), fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Вся категория")
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 12.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            items(section.videos.distinctBy { it.id }, key = { it.id }) { VideoTile(vm, it) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun Search(vm: AppViewModel, screen: SearchScreen) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    var showFilters by remember { mutableStateOf(false) }
    val results = screen.results

    fun submit(query: String) {
        focusManager.clearFocus()
        screen.submit(query)
    }

    LaunchedEffect(Unit) { if (screen.text.isEmpty()) focus.requestFocus() }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(end = 12.dp, top = 8.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton({ vm.back() }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Назад") }
            TextField(
                value = screen.text,
                onValueChange = screen::type,
                placeholder = { Text("Видео и каналы") },
                singleLine = true,
                shape = CircleShape,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { submit(screen.text) }),
                trailingIcon = {
                    if (screen.text.isNotEmpty()) {
                        IconButton({
                            screen.type("")
                            focus.requestFocus()
                        }) { Icon(Icons.Default.Clear, "Очистить") }
                    }
                },
                colors = TextFieldDefaults.colors(
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                ),
                modifier = Modifier.weight(1f).focusRequester(focus),
            )
        }
        if (results == null) {
            LazyColumn(Modifier.fillMaxSize()) {
                items(screen.suggestions) { suggestion ->
                    Row(
                        Modifier.fillMaxWidth().clickable { submit(suggestion) }.padding(horizontal = 16.dp, vertical = 14.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                    ) {
                        Icon(Icons.Default.Search, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(suggestion, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            return
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Chips(SearchType.entries, screen.type, { it.title }, { screen.type = it }, Modifier.weight(1f))
            if (screen.type != SearchType.CHANNELS) {
                TextButton({ showFilters = true }) { Text(if (screen.filters.isDefault) "Фильтры" else "Фильтры •") }
            }
        }
        LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize()) {
            when (screen.type) {
                SearchType.CHANNELS -> pagerItems(results.channels, Channel::id, "Каналы не найдены") {
                    ChannelRow(it) { vm.openChannel(it) }
                }
                SearchType.VIDEOS -> videos(vm, results)
                SearchType.ALL -> {
                    item { LaunchedEffect(results) { if (results.channels.items.isEmpty()) results.channels.loadMore() } }
                    items(results.channels.items.take(3), key = { "channel-${it.id}" }) { ChannelRow(it) { vm.openChannel(it) } }
                    if (results.channels.items.size > 3) {
                        item { TextButton({ screen.type = SearchType.CHANNELS }, Modifier.padding(horizontal = 8.dp)) { Text("Все каналы") } }
                    }
                    videos(vm, results)
                }
            }
        }
    }
    if (showFilters) Filters(screen.filters, screen::filter) { showFilters = false }
}

private fun LazyListScope.videos(vm: AppViewModel, results: SearchScreen.Results) =
    pagerItems(results.videos, Video::id, "Видео не найдены") { VideoCard(vm, it) }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Filters(filters: SearchFilters, onChange: (SearchFilters) -> Unit, onDismiss: () -> Unit) {
    @Composable
    fun group(title: String, options: List<Pair<String?, String>>, selected: String?, onSelect: (String?) -> Unit) {
        Text(title, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 4.dp), fontWeight = FontWeight.Medium)
        Chips(options, options.first { it.first == selected }, { it.second }, { onSelect(it.first) })
    }
    ModalBottomSheet(onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.verticalScroll(rememberScrollState()).navigationBarsPadding().padding(bottom = 16.dp)) {
            group("Сортировка", SearchFilters.sorts, filters.sort) { onChange(filters.copy(sort = it)) }
            group("Дата загрузки", SearchFilters.uploadDates, filters.uploadDate) { onChange(filters.copy(uploadDate = it)) }
            group("Длительность", SearchFilters.durations, filters.duration) { onChange(filters.copy(duration = it)) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChannelPage(vm: AppViewModel, screen: ChannelScreen) {
    val context = LocalContext.current
    val channel = screen.channel
    Column(Modifier.fillMaxSize()) {
        BackBar(vm, channel.name) {
            channel.channelPath?.let { path ->
                IconButton({ context.share("https://smotrelka.su$path") }) { Icon(Icons.Default.Share, "Поделиться") }
            }
        }
        PullToRefreshBox(
            isRefreshing = screen.videos.refreshing,
            onRefresh = {
                screen.load()
                screen.videos.refresh()
            },
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(state = screen.listState, modifier = Modifier.fillMaxSize()) {
                item(key = "header") { ChannelHeader(vm, channel) }
                item(key = "sort") {
                    Chips(ChannelSort.entries, screen.sort, { it.title }, screen::sort, Modifier.padding(vertical = 4.dp))
                }
                pagerItems(screen.videos, Video::id, "На канале пока нет видео") { VideoRow(vm, it) }
            }
        }
    }
}

@Composable
private fun ChannelHeader(vm: AppViewModel, channel: Channel) {
    var expanded by remember { mutableStateOf(false) }
    Column {
        if (channel.bannerImageUrl != null) {
            AsyncImage(
                channel.bannerImageUrl, null,
                Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(96.dp).clip(MaterialTheme.shapes.medium),
                contentScale = ContentScale.Crop,
            )
        }
        Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Avatar(channel, 72.dp)
            Column(Modifier.weight(1f)) {
                ChannelName(channel, fontSize = 20)
                Secondary(listOfNotNull(channel.handle))
                Secondary(listOf(subscribers(channel), plural(channel.videosCount, "видео", "видео", "видео")))
            }
        }
        Row(Modifier.padding(start = 16.dp, bottom = 8.dp)) { SubscribeButton(vm, channel) }
        val links = channel.socialLinks.joinToString("\n") { "${it.title}: ${it.url}" }
        val about = listOfNotNull(channel.description?.trim(), links).filter { it.isNotEmpty() }.joinToString("\n\n")
        if (about.isNotEmpty()) {
            Text(
                linkify(about, MaterialTheme.colorScheme.primary, onSeek = null),
                Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(horizontal = 16.dp, vertical = 4.dp),
                maxLines = if (expanded) Int.MAX_VALUE else 2,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                fontSize = 14.sp,
            )
        }
    }
}
