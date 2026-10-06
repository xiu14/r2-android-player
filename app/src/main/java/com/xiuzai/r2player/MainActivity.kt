package com.xiuzai.r2player

import android.content.Context
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val settingsRevision = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        setContent {
            R2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    R2PlayerApp(
                        revision = settingsRevision.intValue,
                        window = window,
                        onOpenSettings = {
                            startActivity(Intent(this, SettingsActivity::class.java))
                        },
                        onCheckUpdate = {
                            startActivity(Intent(this, UpdateActivity::class.java))
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        settingsRevision.intValue += 1
    }
}

@Composable
private fun R2PlayerApp(
    revision: Int,
    window: Window,
    onOpenSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val config = remember(revision) { AppSettings.load(context) }
    val repository = remember(config) { AListRepository(config) }
    val thumbnailStore = remember(repository) { ThumbnailStore(context, repository) }
    val player = remember {
        ExoPlayer.Builder(context).build().apply {
            playWhenReady = true
        }
    }

    var library by remember(repository) { mutableStateOf<LibraryState?>(null) }
    var currentEntry by remember(repository) { mutableStateOf<LibraryEntry?>(null) }
    var playableTarget by remember(repository) { mutableStateOf<PlayableTarget?>(null) }
    var isLoading by remember(repository) { mutableStateOf(false) }
    var isFullscreen by remember { mutableStateOf(false) }
    var statusText by remember(repository) { mutableStateOf("正在加载视频列表...") }

    fun loadLibrary(path: String = config.rootPaths.firstOrNull() ?: "/") {
        scope.launch {
            isLoading = true
            statusText = "正在加载视频列表..."
            runCatching { repository.list(path) }
                .onSuccess { nextLibrary ->
                    library = nextLibrary
                    val nextVideo = nextLibrary.entries.firstOrNull { !it.isDirectory }
                    if (currentEntry == null || nextLibrary.entries.none { it.path == currentEntry?.path }) {
                        currentEntry = nextVideo
                        playableTarget = null
                    }
                    statusText = "已加载 ${nextLibrary.entries.size} 项"
                }
                .onFailure { error ->
                    statusText = error.message ?: "加载失败"
                }
            isLoading = false
        }
    }

    fun play(entry: LibraryEntry) {
        if (entry.isDirectory) {
            loadLibrary(entry.path)
            return
        }
        scope.launch {
            currentEntry = entry
            statusText = "正在准备播放..."
            runCatching { repository.resolvePlayable(entry) }
                .onSuccess { target ->
                    playableTarget = target
                    statusText = entry.name
                }
                .onFailure { error ->
                    statusText = error.message ?: "无法播放"
                }
        }
    }

    fun videos(): List<LibraryEntry> =
        library?.entries?.filter { !it.isDirectory }.orEmpty()

    fun currentVideoIndex(): Int =
        videos().indexOfFirst { it.path == playableTarget?.entry?.path }

    fun playNext() {
        val entries = videos()
        val index = currentVideoIndex()
        if (index >= 0 && index < entries.lastIndex) play(entries[index + 1])
    }

    fun playPrevious() {
        val entries = videos()
        val index = currentVideoIndex()
        if (index > 0) play(entries[index - 1])
    }

    LaunchedEffect(repository) {
        loadLibrary()
    }

    DisposableEffect(player) {
        onDispose { player.release() }
    }

    // 自动连播：播放到结尾自动切下一集
    DisposableEffect(player, config.autoPlayNext) {
        val listener = object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState == Player.STATE_ENDED && config.autoPlayNext) {
                    playNext()
                }
            }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(playableTarget?.url, playableTarget?.headers) {
        val target = playableTarget
        if (target == null) {
            player.stop()
            player.clearMediaItems()
            return@LaunchedEffect
        }

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(target.headers)
        val dataSourceFactory = DefaultDataSource.Factory(context, httpFactory)
        val mediaSource = DefaultMediaSourceFactory(dataSourceFactory)
            .createMediaSource(MediaItem.fromUri(target.url))
        player.setMediaSource(mediaSource)
        player.prepare()
        player.play()
    }

    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
    }

    FullscreenSystemUi(window = window, isFullscreen = isFullscreen)

    if (isFullscreen) {
        VideoPanel(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            player = player,
            target = playableTarget,
            fallbackTitle = currentEntry?.name ?: "请选择视频",
            window = window,
            isFullscreen = true,
            onToggleFullscreen = { isFullscreen = false },
            onNext = ::playNext,
            onPrevious = ::playPrevious,
        )
        return
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HeaderBar(
            title = config.appTitle,
            statusText = statusText,
            isLoading = isLoading,
            onRefresh = { loadLibrary(library?.currentPath ?: config.rootPaths.firstOrNull() ?: "/") },
            onOpenSettings = onOpenSettings,
            onCheckUpdate = onCheckUpdate,
        )

        VideoPanel(
            modifier = Modifier.fillMaxWidth(),
            player = player,
            target = playableTarget,
            fallbackTitle = currentEntry?.name ?: "请选择视频",
            window = window,
            isFullscreen = false,
            onToggleFullscreen = { isFullscreen = true },
            onNext = ::playNext,
            onPrevious = ::playPrevious,
        )

        library?.let { state ->
            LibraryBrowser(
                library = state,
                selectedPath = currentEntry?.path,
                thumbnailStore = thumbnailStore,
                onOpenPath = ::loadLibrary,
                onEntryClick = ::play,
            )
        } ?: Box(
            modifier = Modifier.fillMaxSize(),
            contentAlignment = Alignment.Center,
        ) {
            CircularProgressIndicator()
        }
    }
}

@Composable
private fun HeaderBar(
    title: String,
    statusText: String,
    isLoading: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
    onCheckUpdate: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = statusText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (isLoading) {
            CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.5.dp)
            Spacer(Modifier.width(4.dp))
        }
        IconButton(onClick = onRefresh) {
            Icon(Icons.Filled.Refresh, contentDescription = "刷新")
        }
        IconButton(onClick = onCheckUpdate) {
            Icon(PlayerIcons.Download, contentDescription = "检查更新")
        }
        IconButton(onClick = onOpenSettings) {
            Icon(Icons.Filled.Settings, contentDescription = "设置")
        }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun VideoPanel(
    modifier: Modifier = Modifier,
    player: ExoPlayer,
    target: PlayableTarget?,
    fallbackTitle: String,
    window: Window,
    isFullscreen: Boolean,
    onToggleFullscreen: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
) {
    var controlsVisible by remember { mutableStateOf(!isFullscreen) }
    var isPlaying by remember { mutableStateOf(false) }
    var currentPosition by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var isSeeking by remember { mutableStateOf(false) }
    var dragPosition by remember { mutableLongStateOf(0L) }

    // 播放状态即时同步（图标切换不等轮询）
    DisposableEffect(player) {
        val listener = object : Player.Listener {
            override fun onIsPlayingChanged(playing: Boolean) { isPlaying = playing }
        }
        player.addListener(listener)
        onDispose { player.removeListener(listener) }
    }

    LaunchedEffect(isFullscreen) {
        controlsVisible = !isFullscreen
    }

    // 全屏时控制条无操作自动隐藏
    LaunchedEffect(isFullscreen, controlsVisible, isPlaying) {
        if (isFullscreen && controlsVisible && isPlaying) {
            delay(3000)
            controlsVisible = false
        }
    }

    // 进度轮询：拖动中不覆盖手指位置
    LaunchedEffect(player, target?.url) {
        while (true) {
            if (!isSeeking) {
                currentPosition = player.currentPosition.coerceAtLeast(0L)
            }
            duration = player.duration.takeIf { it > 0 } ?: 0L
            delay(500)
        }
    }

    val title = target?.entry?.name ?: fallbackTitle

    Box(
        modifier = modifier
            .fillMaxWidth()
            .then(
                if (isFullscreen) {
                    Modifier
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(0.dp))
                } else {
                    Modifier
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                },
            )
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    this.player = player
                }
            },
            update = { it.player = player },
        )

        PlayerGestureLayer(
            player = player,
            window = window,
            onToggleControls = { controlsVisible = !controlsVisible },
            onPlayPause = {
                if (player.isPlaying) player.pause() else player.play()
            },
        )

        if (target == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(PlayerScrimColor),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                )
            }
        }

        // 顶部条（全屏）：标题 + 退出全屏
        if (isFullscreen && controlsVisible) {
            Row(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .background(PlayerControlScrim)
                    .padding(horizontal = 8.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = title,
                    color = Color.White,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 8.dp),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(onClick = onToggleFullscreen) {
                    Icon(PlayerIcons.FullscreenExit, contentDescription = "退出全屏", tint = Color.White)
                }
            }
        }

        // 底部控制条
        if (!isFullscreen || controlsVisible) {
            PlayerControls(
                player = player,
                isPlaying = isPlaying,
                currentPosition = if (isSeeking) dragPosition else currentPosition,
                duration = duration,
                isFullscreen = isFullscreen,
                onPlayPause = {
                    if (player.isPlaying) player.pause() else player.play()
                },
                onSeekPreview = { dragPosition = it; isSeeking = true },
                onSeekFinished = {
                    player.seekTo(dragPosition)
                    isSeeking = false
                },
                onNext = onNext,
                onPrevious = onPrevious,
                onToggleFullscreen = onToggleFullscreen,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth(),
            )
        }
    }
}

@Composable
private fun PlayerControls(
    player: ExoPlayer,
    isPlaying: Boolean,
    currentPosition: Long,
    duration: Long,
    isFullscreen: Boolean,
    onPlayPause: () -> Unit,
    onSeekPreview: (Long) -> Unit,
    onSeekFinished: () -> Unit,
    onNext: () -> Unit,
    onPrevious: () -> Unit,
    onToggleFullscreen: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val positionValue = currentPosition.coerceIn(0L, duration.coerceAtLeast(0L)).toFloat()
    val range = 0f..duration.coerceAtLeast(1L).toFloat()

    Row(
        modifier = modifier
            .background(PlayerControlScrim)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = onPlayPause) {
            Icon(
                imageVector = if (isPlaying) PlayerIcons.Pause else PlayerIcons.PlayArrow,
                contentDescription = if (isPlaying) "暂停" else "播放",
                tint = Color.White,
                modifier = Modifier.size(30.dp),
            )
        }

        if (isFullscreen) {
            IconButton(onClick = onPrevious) {
                Icon(PlayerIcons.SkipPrevious, contentDescription = "上一个", tint = Color.White)
            }
            IconButton(onClick = onNext) {
                Icon(PlayerIcons.SkipNext, contentDescription = "下一个", tint = Color.White)
            }
        }

        Text(
            text = formatTime(currentPosition),
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )
        Slider(
            value = positionValue,
            onValueChange = { onSeekPreview(it.toLong()) },
            onValueChangeFinished = { onSeekFinished() },
            valueRange = range,
            enabled = duration > 0L,
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 8.dp),
        )
        Text(
            text = if (duration > 0L) formatTime(duration) else "--:--",
            color = Color.White,
            style = MaterialTheme.typography.labelSmall,
        )

        if (!isFullscreen) {
            Spacer(Modifier.width(4.dp))
            IconButton(onClick = onNext) {
                Icon(PlayerIcons.SkipNext, contentDescription = "下一个", tint = Color.White)
            }
        }
        IconButton(onClick = onToggleFullscreen) {
            Icon(
                imageVector = if (isFullscreen) PlayerIcons.FullscreenExit else PlayerIcons.Fullscreen,
                contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                tint = Color.White,
            )
        }
    }
}

@Composable
private fun FullscreenSystemUi(
    window: Window,
    isFullscreen: Boolean,
) {
    DisposableEffect(window, isFullscreen) {
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        if (isFullscreen) {
            WindowCompat.setDecorFitsSystemWindows(window, false)
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            controller.hide(WindowInsetsCompat.Type.systemBars())
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            WindowCompat.setDecorFitsSystemWindows(window, true)
        }

        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            WindowCompat.setDecorFitsSystemWindows(window, true)
        }
    }
}

private data class GestureFeedback(
    val text: String,
    val progress: Float?,
)

private enum class GestureMode {
    Seek,
    Brightness,
    Volume,
}

@Composable
private fun PlayerGestureLayer(
    player: ExoPlayer,
    window: Window,
    onToggleControls: () -> Unit,
    onPlayPause: () -> Unit,
) {
    val context = LocalContext.current
    val audioManager = remember {
        context.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    }
    var size by remember { mutableStateOf(IntSize.Zero) }
    var startOffset by remember { mutableStateOf(Offset.Zero) }
    var dragX by remember { mutableStateOf(0f) }
    var dragY by remember { mutableStateOf(0f) }
    var mode by remember { mutableStateOf<GestureMode?>(null) }
    var initialPosition by remember { mutableLongStateOf(0L) }
    var previewPosition by remember { mutableLongStateOf(0L) }
    var initialBrightness by remember { mutableStateOf(0.5f) }
    var initialScreenBrightness by remember { mutableStateOf(-1f) }
    var initialVolume by remember { mutableIntStateOf(0) }
    var feedback by remember { mutableStateOf<GestureFeedback?>(null) }

    // 首次进入显示手势引导
    LaunchedEffect(Unit) {
        feedback = GestureFeedback("双击暂停 · 左右快进 · 上下调亮度/音量", null)
        delay(2200)
        feedback = null
    }

    // 反馈自动隐藏
    LaunchedEffect(feedback) {
        if (feedback != null) {
            delay(1200)
            feedback = null
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(player) {
                detectTapGestures(
                    onTap = { onToggleControls() },
                    onDoubleTap = {
                        onPlayPause()
                        feedback = GestureFeedback(if (player.isPlaying) "暂停" else "播放", null)
                    },
                )
            }
            .pointerInput(player, size) {
                detectDragGestures(
                    onDragStart = { offset ->
                        startOffset = offset
                        dragX = 0f
                        dragY = 0f
                        mode = null
                        initialPosition = player.currentPosition.coerceAtLeast(0L)
                        previewPosition = initialPosition
                        initialBrightness = currentBrightness(window)
                        initialScreenBrightness = window.attributes.screenBrightness
                        initialVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                        if (mode == null && abs(dragX) + abs(dragY) > 18f) {
                            mode = if (abs(dragX) >= abs(dragY)) {
                                GestureMode.Seek
                            } else if (startOffset.x < size.width / 2f) {
                                GestureMode.Brightness
                            } else {
                                GestureMode.Volume
                            }
                        }
                        when (mode) {
                            GestureMode.Seek -> {
                                val duration = player.duration.takeIf { it > 0 } ?: 30 * 60 * 1000L
                                val delta = (dragX / size.width.coerceAtLeast(1) * 90_000L).toLong()
                                previewPosition = (initialPosition + delta).coerceIn(0L, duration)
                                feedback = GestureFeedback(
                                    "快进 ${formatTime(previewPosition)} / ${formatTime(duration)}",
                                    (previewPosition.toFloat() / duration.coerceAtLeast(1).toFloat()).coerceIn(0f, 1f),
                                )
                            }
                            GestureMode.Brightness -> {
                                val next = (initialBrightness - dragY / size.height.coerceAtLeast(1))
                                    .coerceIn(0.02f, 1f)
                                setBrightness(window, next)
                                feedback = GestureFeedback(
                                    "亮度 ${(next * 100).roundToInt()}%",
                                    next,
                                )
                            }
                            GestureMode.Volume -> {
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
                                    .coerceAtLeast(1)
                                val next = (initialVolume - dragY / size.height.coerceAtLeast(1) * max)
                                    .roundToInt()
                                    .coerceIn(0, max)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                feedback = GestureFeedback(
                                    "音量 ${(next * 100f / max).roundToInt()}%",
                                    next / max.toFloat(),
                                )
                            }
                            null -> Unit
                        }
                    },
                    onDragEnd = {
                        when (mode) {
                            GestureMode.Seek -> {
                                player.seekTo(previewPosition)
                                feedback = GestureFeedback("跳到 ${formatTime(previewPosition)}", null)
                            }
                            GestureMode.Brightness -> {
                                restoreBrightness(window, initialScreenBrightness)
                            }
                            else -> Unit
                        }
                        mode = null
                    },
                    onDragCancel = {
                        if (mode == GestureMode.Brightness) {
                            restoreBrightness(window, initialScreenBrightness)
                        }
                        mode = null
                    },
                )
            }
            .then(Modifier.onSizeChanged { size = it }),
    ) {
        feedback?.let { fb ->
            GestureFeedbackOverlay(
                feedback = fb,
                modifier = Modifier.align(Alignment.Center),
            )
        }
    }
}

@Composable
private fun GestureFeedbackOverlay(
    feedback: GestureFeedback,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(PlayerControlScrim)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(feedback.text, color = Color.White, maxLines = 2)
        feedback.progress?.let { progress ->
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier
                    .fillMaxWidth()
                    .width(160.dp),
                color = Color.White,
                trackColor = Color(0x66FFFFFF),
            )
        }
    }
}

@Composable
private fun LibraryBrowser(
    library: LibraryState,
    selectedPath: String?,
    thumbnailStore: ThumbnailStore,
    onOpenPath: (String) -> Unit,
    onEntryClick: (LibraryEntry) -> Unit,
) {
    Column(
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (library.roots.size > 1) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                library.roots.forEach { root ->
                    FilterChip(
                        selected = root.path == library.rootPath,
                        onClick = { onOpenPath(root.path) },
                        label = { Text(root.name, maxLines = 1) },
                    )
                }
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { library.parentPath?.let(onOpenPath) },
                enabled = library.parentPath != null,
            ) {
                Icon(
                    imageVector = Icons.Filled.KeyboardArrowUp,
                    contentDescription = "上级",
                )
            }
            Text(
                text = library.breadcrumbs.joinToString(" / ") { it.name },
                modifier = Modifier.weight(1f),
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
            )
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = 18.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            items(library.entries, key = { it.path }) { entry ->
                LibraryRow(
                    entry = entry,
                    selected = selectedPath == entry.path,
                    thumbnailStore = thumbnailStore,
                    onClick = { onEntryClick(entry) },
                )
            }
        }
    }
}

@Composable
private fun LibraryRow(
    entry: LibraryEntry,
    selected: Boolean,
    thumbnailStore: ThumbnailStore,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(10.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceVariant,
            )
            .border(
                width = 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
                shape = shape,
            )
            .clickable(onClick = onClick)
            .padding(8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ThumbnailBox(entry = entry, thumbnailStore = thumbnailStore)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = entry.name,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            val detail = if (entry.isDirectory) {
                "目录"
            } else {
                listOf(entry.displaySize, entry.modified).filter { it.isNotBlank() }.joinToString(" · ")
            }
            Text(
                text = detail.ifBlank { entry.extension.uppercase().ifBlank { "VIDEO" } },
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
private fun ThumbnailBox(
    entry: LibraryEntry,
    thumbnailStore: ThumbnailStore,
) {
    var bitmap by remember(entry.path) { mutableStateOf<android.graphics.Bitmap?>(null) }
    var failed by remember(entry.path) { mutableStateOf(false) }

    LaunchedEffect(entry.path) {
        bitmap = null
        failed = false
        if (!entry.isDirectory) {
            bitmap = thumbnailStore.load(entry)
            failed = bitmap == null
        }
    }

    Box(
        modifier = Modifier
            .size(width = 112.dp, height = 63.dp)
            .clip(RoundedCornerShape(6.dp))
            .background(ThumbnailPlaceholder),
        contentAlignment = Alignment.Center,
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text(
                text = if (entry.isDirectory) "DIR" else if (failed) entry.extension.uppercase().ifBlank { "VIDEO" } else "...",
                color = Color.White,
                style = MaterialTheme.typography.labelLarge,
            )
        }
    }
}

private fun currentBrightness(window: Window): Float {
    val value = window.attributes.screenBrightness
    if (value in 0f..1f) return value
    val system = Settings.System.getInt(
        window.context.contentResolver,
        Settings.System.SCREEN_BRIGHTNESS,
        128,
    )
    return (system / 255f).coerceIn(0f, 1f)
}

private fun setBrightness(window: Window, value: Float) {
    val attributes = window.attributes
    attributes.screenBrightness = value
    window.attributes = attributes
}

private fun restoreBrightness(window: Window, original: Float) {
    val attributes = window.attributes
    attributes.screenBrightness = original
    window.attributes = attributes
}

private fun formatTime(millis: Long): String {
    val totalSeconds = (millis / 1000).coerceAtLeast(0)
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%02d:%02d".format(minutes, seconds)
    }
}
