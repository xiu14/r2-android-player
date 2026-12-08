package com.xiuzai.r2player

import androidx.annotation.OptIn
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.PlayerView
import kotlinx.coroutines.delay

private const val GESTURE_HINT = "双击暂停 · 左右拖动快进快退\n左侧上下调亮度 · 右侧上下调音量"
private const val CONTROLS_HIDE_DELAY_MS = 3500L
private const val LOCK_HIDE_DELAY_MS = 2000L

/**
 * 播放器面板。全屏和小窗用的是同一个面板（只换尺寸），
 * PlayerView 不会因为切换全屏被重建，所以不会闪黑。
 */
@OptIn(UnstableApi::class)
@Composable
fun VideoPanel(
    viewModel: PlayerViewModel,
    isFullscreen: Boolean,
    modifier: Modifier = Modifier,
) {
    val player = viewModel.player
    val target = viewModel.target
    val window = LocalContext.current.findActivity()?.window
    val locked = isFullscreen && viewModel.isLocked

    var controlsVisible by remember { mutableStateOf(true) }
    var lastInteraction by remember { mutableLongStateOf(0L) }
    var position by remember { mutableLongStateOf(0L) }
    var buffered by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var seekPreview by remember { mutableStateOf<Long?>(null) }
    var feedback by remember { mutableStateOf<PanelFeedback?>(null) }

    fun touch() {
        lastInteraction = System.nanoTime()
        controlsVisible = true
    }

    // ViewModel 发来的提示（音轨不支持、屏幕已锁定等）
    LaunchedEffect(viewModel.hint) {
        viewModel.hint?.let { feedback = PanelFeedback(it.text, durationMs = it.durationMs) }
    }

    // 第一次播放时显示一次手势说明
    LaunchedEffect(target != null) {
        if (target != null && viewModel.consumeGestureHint()) {
            viewModel.showHint(GESTURE_HINT, 4000L)
        }
    }

    LaunchedEffect(feedback) {
        val current = feedback ?: return@LaunchedEffect
        delay(current.durationMs)
        feedback = null
    }

    // 暂停、出错时把控制条叫出来；播放中无操作自动隐藏（小窗也一样，不再一直挡着画面）
    LaunchedEffect(viewModel.isPlaying, viewModel.playbackError) {
        if (!viewModel.isPlaying || viewModel.playbackError != null) controlsVisible = true
    }
    LaunchedEffect(controlsVisible, viewModel.isPlaying, lastInteraction, seekPreview != null, locked) {
        if (controlsVisible && viewModel.isPlaying && seekPreview == null) {
            delay(if (locked) LOCK_HIDE_DELAY_MS else CONTROLS_HIDE_DELAY_MS)
            controlsVisible = false
        }
    }

    // 只在控制条可见时轮询进度
    LaunchedEffect(controlsVisible, target?.url) {
        while (controlsVisible) {
            position = player.currentPosition.coerceAtLeast(0L)
            buffered = player.bufferedPosition.coerceAtLeast(0L)
            duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
            delay(if (player.isPlaying) 250L else 500L)
        }
    }

    val title = target?.entry?.name ?: viewModel.currentEntry?.name.orEmpty()
    val showBuffering = viewModel.playbackError == null &&
        (viewModel.isResolving || (target != null && viewModel.playbackState == Player.STATE_BUFFERING))
    val showControls = target != null && controlsVisible && !locked && viewModel.playbackError == null

    Box(
        modifier = modifier
            .clip(if (isFullscreen) RectangleShape else RoundedCornerShape(12.dp))
            .background(Color.Black),
    ) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { viewContext ->
                PlayerView(viewContext).apply {
                    useController = false
                    setShutterBackgroundColor(android.graphics.Color.BLACK)
                    this.player = player
                }
            },
            update = { view ->
                if (view.player !== player) view.player = player
                // 只在真正播放时保持亮屏，翻列表时照常熄屏
                view.keepScreenOn = viewModel.isPlaying
            },
            onRelease = { it.player = null },
        )

        PlayerGestureLayer(
            player = player,
            window = window,
            dragEnabled = target != null && !locked,
            onTap = {
                if (controlsVisible) controlsVisible = false else touch()
            },
            onDoubleTap = {
                viewModel.togglePlayPause()
                feedback = PanelFeedback(if (player.playWhenReady) "继续播放" else "已暂停")
            },
            onFeedback = { feedback = it },
        )

        // 叠加层在全屏时避开刘海和临时呼出的系统栏
        val overlayModifier = if (isFullscreen) {
            Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)
        } else {
            Modifier.fillMaxSize()
        }

        Box(modifier = overlayModifier) {
            when {
                viewModel.playbackError != null -> Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(PlayerScrimColor),
                    contentAlignment = Alignment.Center,
                ) {
                    ErrorOverlay(
                        message = viewModel.playbackError.orEmpty(),
                        title = title,
                        hasNext = viewModel.hasNext,
                        compact = !isFullscreen,
                        onRetry = viewModel::retryPlayback,
                        onNext = viewModel::playNext,
                    )
                }
                target == null && !viewModel.isResolving -> IdleOverlay(
                    suggested = viewModel.suggestedEntry,
                    onPlay = viewModel::playSuggested,
                    modifier = Modifier.align(Alignment.Center),
                )
                showBuffering -> Column(
                    modifier = Modifier.align(Alignment.Center),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(36.dp))
                    if (target == null && title.isNotBlank()) {
                        Text(
                            text = "正在准备 $title",
                            color = Color.White.copy(alpha = 0.85f),
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(horizontal = 24.dp),
                        )
                    }
                }
            }

            // 切集准备中、出错时也保留顶栏，随时能退出全屏
            val topBarVisible = controlsVisible || viewModel.playbackError != null || target == null
            if (isFullscreen && !locked && topBarVisible) {
                FullscreenTopBar(
                    title = title,
                    onBack = viewModel::exitFullscreen,
                    modifier = Modifier.align(Alignment.TopCenter),
                )
            }

            if (showControls) {
                BottomControls(
                    isFullscreen = isFullscreen,
                    playIcon = when {
                        viewModel.playbackState == Player.STATE_ENDED -> PlayerIcons.Replay
                        viewModel.showPlayButton -> PlayerIcons.PlayArrow
                        else -> PlayerIcons.Pause
                    },
                    playDescription = if (viewModel.showPlayButton) "播放" else "暂停",
                    position = seekPreview ?: position,
                    buffered = buffered,
                    duration = duration,
                    hasPrevious = viewModel.hasPrevious,
                    hasNext = viewModel.hasNext,
                    onPlayPause = {
                        touch()
                        viewModel.togglePlayPause()
                    },
                    onPrevious = {
                        touch()
                        viewModel.playPrevious()
                    },
                    onNext = {
                        touch()
                        viewModel.playNext()
                    },
                    onToggleFullscreen = {
                        touch()
                        if (isFullscreen) viewModel.exitFullscreen() else viewModel.enterFullscreen()
                    },
                    onSeekStart = {
                        touch()
                        seekPreview = position
                    },
                    onSeekChange = { seekPreview = it },
                    onSeekEnd = {
                        seekPreview?.let {
                            player.seekTo(it)
                            position = it
                        }
                        seekPreview = null
                        touch()
                    },
                    modifier = Modifier.align(Alignment.BottomCenter),
                )
            }

            // 锁屏按钮：全屏时跟着控制条出现；锁定后只显示它
            if (isFullscreen && target != null && controlsVisible) {
                PlayerIconButton(
                    icon = if (locked) PlayerIcons.Lock else PlayerIcons.LockOpen,
                    contentDescription = if (locked) "解锁屏幕" else "锁定屏幕",
                    onClick = {
                        viewModel.toggleLock()
                        touch()
                        viewModel.showHint(if (viewModel.isLocked) "屏幕已锁定" else "已解锁", 1000L)
                    },
                    size = 44.dp,
                    background = Color.Black.copy(alpha = 0.45f),
                    modifier = Modifier
                        .align(Alignment.CenterStart)
                        .padding(start = 16.dp),
                )
            }

            feedback?.let {
                FeedbackOverlay(feedback = it, modifier = Modifier.align(Alignment.Center))
            }
        }
    }
}

@Composable
private fun FullscreenTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Black.copy(alpha = 0.7f), Color.Transparent)))
            .padding(start = 8.dp, end = 16.dp, top = 8.dp, bottom = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PlayerIconButton(
            icon = Icons.AutoMirrored.Filled.ArrowBack,
            contentDescription = "退出全屏",
            onClick = onBack,
        )
        Text(
            text = title,
            color = Color.White,
            style = MaterialTheme.typography.titleMedium,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(start = 4.dp),
        )
    }
}

/** 两行控制条：上面一整行进度条，下面放按钮和时间，竖屏全屏也不挤。 */
@Composable
private fun BottomControls(
    isFullscreen: Boolean,
    playIcon: ImageVector,
    playDescription: String,
    position: Long,
    buffered: Long,
    duration: Long,
    hasPrevious: Boolean,
    hasNext: Boolean,
    onPlayPause: () -> Unit,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onToggleFullscreen: () -> Unit,
    onSeekStart: () -> Unit,
    onSeekChange: (Long) -> Unit,
    onSeekEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val horizontalPadding = if (isFullscreen) 16.dp else 6.dp
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.75f))))
            .padding(start = horizontalPadding, end = horizontalPadding, top = 24.dp, bottom = if (isFullscreen) 8.dp else 2.dp),
    ) {
        SeekBar(
            position = position,
            buffered = buffered,
            duration = duration,
            onSeekStart = onSeekStart,
            onSeekChange = onSeekChange,
            onSeekEnd = onSeekEnd,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            PlayerIconButton(icon = playIcon, contentDescription = playDescription, onClick = onPlayPause, iconSize = 28.dp)
            PlayerIconButton(
                icon = PlayerIcons.SkipPrevious,
                contentDescription = "上一个",
                onClick = onPrevious,
                enabled = hasPrevious,
            )
            PlayerIconButton(
                icon = PlayerIcons.SkipNext,
                contentDescription = "下一个",
                onClick = onNext,
                enabled = hasNext,
            )
            Text(
                text = "${formatTime(position)} / ${if (duration > 0L) formatTime(duration) else "--:--"}",
                color = Color.White,
                style = MaterialTheme.typography.labelMedium,
                maxLines = 1,
                modifier = Modifier.padding(start = 6.dp),
            )
            Spacer(Modifier.weight(1f))
            PlayerIconButton(
                icon = if (isFullscreen) PlayerIcons.FullscreenExit else PlayerIcons.Fullscreen,
                contentDescription = if (isFullscreen) "退出全屏" else "全屏",
                onClick = onToggleFullscreen,
            )
        }
    }
}

/** 细进度条：点按跳转、横向拖动预览，松手才真正 seek；浅色一段是已缓冲。 */
@Composable
private fun SeekBar(
    position: Long,
    buffered: Long,
    duration: Long,
    onSeekStart: () -> Unit,
    onSeekChange: (Long) -> Unit,
    onSeekEnd: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val enabled = duration > 0L
    var dragging by remember { mutableStateOf(false) }
    val currentDuration by rememberUpdatedState(duration)
    val progressColor = MaterialTheme.colorScheme.primary
    val fraction = if (enabled) (position.toFloat() / duration).coerceIn(0f, 1f) else 0f
    val bufferedFraction = if (enabled) (buffered.toFloat() / duration).coerceIn(0f, 1f) else 0f

    BoxWithConstraints(
        modifier = modifier
            .fillMaxWidth()
            .height(28.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures { offset ->
                    onSeekStart()
                    onSeekChange(((offset.x / size.width).coerceIn(0f, 1f) * currentDuration).toLong())
                    onSeekEnd()
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                fun toMs(x: Float) = ((x / size.width).coerceIn(0f, 1f) * currentDuration).toLong()
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        dragging = true
                        onSeekStart()
                        onSeekChange(toMs(offset.x))
                    },
                    onDragEnd = {
                        dragging = false
                        onSeekEnd()
                    },
                    onDragCancel = {
                        dragging = false
                        onSeekEnd()
                    },
                    onHorizontalDrag = { change, _ ->
                        change.consume()
                        onSeekChange(toMs(change.position.x))
                    },
                )
            },
        contentAlignment = Alignment.CenterStart,
    ) {
        val trackHeight = if (dragging) 5.dp else 3.dp
        val thumbSize = if (dragging) 16.dp else 12.dp
        Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight),
        ) {
            val radius = CornerRadius(size.height / 2f)
            drawRoundRect(color = Color.White.copy(alpha = 0.25f), cornerRadius = radius)
            drawRoundRect(
                color = Color.White.copy(alpha = 0.45f),
                size = Size(size.width * bufferedFraction, size.height),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = progressColor,
                topLeft = Offset.Zero,
                size = Size(size.width * fraction, size.height),
                cornerRadius = radius,
            )
        }
        if (enabled) {
            val thumbOffset = maxWidth * fraction - thumbSize / 2
            Box(
                modifier = Modifier
                    .offset(x = thumbOffset)
                    .size(thumbSize)
                    .background(Color.White, CircleShape),
            )
        }
    }
}

@Composable
fun PlayerIconButton(
    icon: ImageVector,
    contentDescription: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    size: Dp = 40.dp,
    iconSize: Dp = 24.dp,
    background: Color = Color.Transparent,
) {
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
            .background(background)
            .clickable(enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = Color.White.copy(alpha = if (enabled) 1f else 0.35f),
            modifier = Modifier.size(iconSize),
        )
    }
}

/** 还没开始播放：给一个大播放按钮，点了就播当前目录第一个视频。 */
@Composable
private fun IdleOverlay(
    suggested: LibraryEntry?,
    onPlay: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (suggested != null) {
            Box(
                modifier = Modifier
                    .size(56.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary)
                    .clickable(role = Role.Button, onClick = onPlay),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = PlayerIcons.PlayArrow,
                    contentDescription = "播放",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(32.dp),
                )
            }
            Text(
                text = suggested.name,
                color = Color.White.copy(alpha = 0.85f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = "选择一个视频开始播放",
                color = Color.White.copy(alpha = 0.7f),
                style = MaterialTheme.typography.bodyMedium,
            )
        }
    }
}

@Composable
private fun ErrorOverlay(
    message: String,
    title: String,
    hasNext: Boolean,
    compact: Boolean,
    onRetry: () -> Unit,
    onNext: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier.padding(horizontal = 20.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(if (compact) 6.dp else 10.dp),
    ) {
        if (!compact) {
            Icon(
                imageVector = Icons.Filled.Warning,
                contentDescription = null,
                tint = Color.White.copy(alpha = 0.8f),
                modifier = Modifier.size(32.dp),
            )
        }
        Text(
            text = message,
            color = Color.White,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.Center,
            maxLines = 3,
        )
        if (title.isNotBlank() && !compact) {
            Text(
                text = title,
                color = Color.White.copy(alpha = 0.6f),
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Button(onClick = onRetry) {
                Text("重试")
            }
            if (hasNext) {
                OutlinedButton(
                    onClick = onNext,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.6f)),
                ) {
                    Text("下一个", color = Color.White)
                }
            }
        }
    }
}
