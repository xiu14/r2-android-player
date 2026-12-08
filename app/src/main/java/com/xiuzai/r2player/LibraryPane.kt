package com.xiuzai.r2player

import android.graphics.Bitmap
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** 目录浏览区：未配置 / 首次加载失败 / 加载中 / 列表，四种状态。 */
@Composable
fun LibraryPane(
    viewModel: PlayerViewModel,
    onOpenSettings: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val library = viewModel.library
    Column(modifier = modifier.fillMaxWidth()) {
        when {
            viewModel.needsSetup -> SetupState(onOpenSettings = onOpenSettings)
            library == null && viewModel.libraryError != null -> LoadErrorState(
                message = viewModel.libraryError.orEmpty(),
                onRetry = viewModel::retryLibrary,
                onOpenSettings = onOpenSettings,
            )
            library == null -> SkeletonList()
            else -> LibraryContent(viewModel = viewModel, library = library)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LibraryContent(
    viewModel: PlayerViewModel,
    library: LibraryState,
) {
    if (library.roots.size > 1) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            library.roots.forEach { root ->
                FilterChip(
                    selected = root.path == library.rootPath,
                    onClick = { viewModel.openPath(root.path) },
                    label = { Text(root.name, maxLines = 1) },
                )
            }
        }
    }

    PathBar(
        library = library,
        sortMode = viewModel.sortMode,
        onOpenPath = { viewModel.openPath(it) },
        onToggleSort = {
            viewModel.updateSortMode(if (viewModel.sortMode == SortMode.Name) SortMode.Modified else SortMode.Name)
        },
        onToggleSearch = { if (viewModel.isSearchOpen) viewModel.closeSearch() else viewModel.openSearch() },
        searchOpen = viewModel.isSearchOpen,
    )

    if (viewModel.isSearchOpen) {
        SearchField(
            query = viewModel.searchQuery,
            onQueryChange = viewModel::updateSearch,
            onClose = viewModel::closeSearch,
        )
    }

    // 进子目录时的细进度条（下拉刷新有自己的指示器）
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(2.dp),
    ) {
        if (viewModel.isLoadingLibrary && !viewModel.isRefreshing) {
            LinearProgressIndicator(modifier = Modifier.fillMaxSize())
        }
    }

    viewModel.libraryError?.let { message ->
        ErrorBanner(message = message, onRetry = viewModel::retryLibrary)
    }

    // 每个目录记住自己的滚动位置，返回上级时回到原来的地方
    val path = library.currentPath
    val listState = remember(path) {
        val saved = viewModel.scrollMemory[path]
        LazyListState(saved?.first ?: 0, saved?.second ?: 0)
    }
    DisposableEffect(path) {
        onDispose {
            viewModel.scrollMemory[path] = listState.firstVisibleItemIndex to listState.firstVisibleItemScrollOffset
        }
    }

    val entries = viewModel.visibleEntries
    val currentPath = viewModel.currentEntry?.path
    val currentLabel = when {
        viewModel.playbackError != null -> "播放失败"
        viewModel.isResolving -> "准备中"
        viewModel.isPlaying -> "正在播放"
        else -> "已暂停"
    }
    val navigationBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    PullToRefreshBox(
        isRefreshing = viewModel.isRefreshing,
        onRefresh = viewModel::refresh,
        modifier = Modifier.fillMaxSize(),
    ) {
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 8.dp, end = 8.dp, top = 4.dp, bottom = navigationBottom + 16.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            if (entries.isEmpty()) {
                item(key = "empty") {
                    EmptyState(
                        text = if (viewModel.searchQuery.isNotBlank()) {
                            "没有名字包含「${viewModel.searchQuery.trim()}」的视频或文件夹"
                        } else {
                            "这个文件夹里没有视频\n下拉可以刷新"
                        },
                    )
                }
            }
            items(entries, key = { it.path }) { entry ->
                LibraryRow(
                    entry = entry,
                    currentLabel = if (entry.path == currentPath) currentLabel else null,
                    thumbnailStore = viewModel.thumbnailStore,
                    onClick = { viewModel.onEntryClick(entry) },
                )
            }
        }
    }
}

/** 路径条：每一级都能点，长路径可横向滑动并自动滚到最后一级。 */
@Composable
private fun PathBar(
    library: LibraryState,
    sortMode: SortMode,
    searchOpen: Boolean,
    onOpenPath: (String) -> Unit,
    onToggleSort: () -> Unit,
    onToggleSearch: () -> Unit,
) {
    val scroll = rememberScrollState()
    LaunchedEffect(library.currentPath) {
        snapshotFlow { scroll.maxValue }.collect { scroll.scrollTo(it) }
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 8.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(scroll),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            library.breadcrumbs.forEachIndexed { index, crumb ->
                val isLast = index == library.breadcrumbs.lastIndex
                if (index > 0) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Text(
                    text = crumb.name,
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = if (isLast) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isLast) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .clickable(enabled = !isLast) { onOpenPath(crumb.path) }
                        .padding(horizontal = 6.dp, vertical = 10.dp),
                )
            }
        }
        TextButton(onClick = onToggleSort) {
            Icon(PlayerIcons.Sort, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(sortMode.label, style = MaterialTheme.typography.labelLarge)
        }
        IconButton(onClick = onToggleSearch) {
            Icon(
                imageVector = if (searchOpen) Icons.Filled.Close else Icons.Filled.Search,
                contentDescription = if (searchOpen) "关闭搜索" else "搜索",
            )
        }
    }
}

@Composable
private fun SearchField(
    query: String,
    onQueryChange: (String) -> Unit,
    onClose: () -> Unit,
) {
    val focusRequester = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusRequester.requestFocus() }
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        singleLine = true,
        placeholder = { Text("在当前文件夹里搜索") },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = {
            IconButton(onClick = { if (query.isEmpty()) onClose() else onQueryChange("") }) {
                Icon(Icons.Filled.Close, contentDescription = "清空")
            }
        },
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .focusRequester(focusRequester),
    )
}

@Composable
private fun ErrorBanner(message: String, onRetry: () -> Unit) {
    Surface(
        color = MaterialTheme.colorScheme.errorContainer,
        shape = RoundedCornerShape(10.dp),
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp),
    ) {
        Row(
            modifier = Modifier.padding(start = 12.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onErrorContainer,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = message,
                color = MaterialTheme.colorScheme.onErrorContainer,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 8.dp),
            )
            TextButton(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun LibraryRow(
    entry: LibraryEntry,
    currentLabel: String?,
    thumbnailStore: ThumbnailStore,
    onClick: () -> Unit,
) {
    val isCurrent = currentLabel != null
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (isCurrent) MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)
                else Color.Transparent,
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThumbnailBox(entry = entry, thumbnailStore = thumbnailStore)
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Text(
                text = entry.name,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (isCurrent) FontWeight.SemiBold else FontWeight.Medium,
                color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (currentLabel != null) {
                    Icon(
                        imageVector = PlayerIcons.Equalizer,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = currentLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                Text(
                    text = entryDetail(entry),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

private fun entryDetail(entry: LibraryEntry): String {
    val time = formatModified(entry.modifiedAt)
    val parts = if (entry.isDirectory) {
        listOf("文件夹", time)
    } else {
        listOf(entry.displaySize, time)
    }
    return parts.filter { it.isNotBlank() }.joinToString(" · ")
        .ifBlank { entry.extension.uppercase() }
}

@Composable
private fun ThumbnailBox(
    entry: LibraryEntry,
    thumbnailStore: ThumbnailStore,
) {
    var bitmap by remember(entry.path, thumbnailStore) { mutableStateOf<Bitmap?>(thumbnailStore.cached(entry)) }
    var failed by remember(entry.path, thumbnailStore) { mutableStateOf(false) }

    LaunchedEffect(entry.path, thumbnailStore) {
        if (!entry.isDirectory && bitmap == null) {
            bitmap = thumbnailStore.load(entry)
            failed = bitmap == null
        }
    }

    Box(
        modifier = Modifier
            .size(width = 112.dp, height = 63.dp)
            .clip(RoundedCornerShape(8.dp))
            .background(ThumbnailPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        when {
            entry.isDirectory -> Icon(
                imageVector = PlayerIcons.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.85f),
                modifier = Modifier.size(32.dp),
            )
            image != null -> {
                val imageBitmap = remember(image) { image.asImageBitmap() }
                Image(
                    bitmap = imageBitmap,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            }
            failed -> Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Icon(
                    imageVector = PlayerIcons.Movie,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(22.dp),
                )
                if (entry.extension.isNotBlank()) {
                    Text(
                        text = entry.extension.uppercase(),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            else -> PulsePlaceholder(Modifier.fillMaxSize())
        }
    }
}

/** 骨架屏的呼吸动画。 */
@Composable
private fun PulsePlaceholder(modifier: Modifier = Modifier) {
    val transition = rememberInfiniteTransition(label = "pulse")
    val alpha by transition.animateFloat(
        initialValue = 0.35f,
        targetValue = 0.8f,
        animationSpec = infiniteRepeatable(tween(800), RepeatMode.Reverse),
        label = "pulse-alpha",
    )
    Box(
        modifier = modifier
            .alpha(alpha)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
    )
}

@Composable
private fun SkeletonList() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        repeat(6) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                PulsePlaceholder(
                    Modifier
                        .size(width = 112.dp, height = 63.dp)
                        .clip(RoundedCornerShape(8.dp)),
                )
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    PulsePlaceholder(
                        Modifier
                            .fillMaxWidth(0.8f)
                            .height(14.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                    PulsePlaceholder(
                        Modifier
                            .fillMaxWidth(0.45f)
                            .height(10.dp)
                            .clip(RoundedCornerShape(4.dp)),
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyState(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 24.dp, vertical = 48.dp),
    )
}

@Composable
private fun SetupState(onOpenSettings: () -> Unit) {
    CenteredState(
        title = "还没有配置 AList",
        message = "填好 AList 地址，再填 Token 或账号密码，就能浏览视频了。",
    ) {
        Button(onClick = onOpenSettings) {
            Icon(Icons.Filled.Settings, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(8.dp))
            Text("去设置")
        }
    }
}

@Composable
private fun LoadErrorState(message: String, onRetry: () -> Unit, onOpenSettings: () -> Unit) {
    CenteredState(title = "视频列表加载失败", message = message) {
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            OutlinedButton(onClick = onOpenSettings) { Text("检查设置") }
            Button(onClick = onRetry) { Text("重试") }
        }
    }
}

@Composable
private fun CenteredState(
    title: String,
    message: String,
    actions: @Composable () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp, vertical = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        Text(
            text = message,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(20.dp))
        actions()
    }
}
