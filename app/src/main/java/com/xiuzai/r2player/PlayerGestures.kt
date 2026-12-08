package com.xiuzai.r2player

import android.content.Context
import android.media.AudioManager
import android.provider.Settings
import android.view.Window
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.media3.common.C
import androidx.media3.common.Player
import kotlin.math.abs
import kotlin.math.roundToInt

/** 播放器中间的反馈浮层：手势进度、播放/暂停、各种提示。 */
data class PanelFeedback(
    val text: String,
    val secondary: String? = null,
    val progress: Float? = null,
    val durationMs: Long = 1200L,
)

private enum class GestureMode { Seek, Brightness, Volume }

/** 横向拖满整个宽度最多跳 3 分钟；短视频按实际时长，拖满正好从头到尾。 */
private const val MAX_SEEK_SPAN_MS = 3 * 60 * 1000L
private const val DRAG_SLOP_PX = 18f

/**
 * 手势：单击显示/隐藏控制条，双击播放/暂停，左右拖动快进快退，
 * 左半边上下调亮度，右半边上下调音量。dragEnabled=false 时（锁屏、没有视频）只响应单击。
 */
@Composable
fun PlayerGestureLayer(
    player: Player,
    window: Window?,
    dragEnabled: Boolean,
    onTap: () -> Unit,
    onDoubleTap: () -> Unit,
    onFeedback: (PanelFeedback) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    val currentOnTap by rememberUpdatedState(onTap)
    val currentOnDoubleTap by rememberUpdatedState(onDoubleTap)
    val currentOnFeedback by rememberUpdatedState(onFeedback)
    val currentWindow by rememberUpdatedState(window)

    Box(
        modifier = modifier
            .fillMaxSize()
            .pointerInput(dragEnabled) {
                detectTapGestures(
                    onTap = { currentOnTap() },
                    onDoubleTap = if (dragEnabled) {
                        { currentOnDoubleTap() }
                    } else {
                        null
                    },
                )
            }
            .pointerInput(dragEnabled) {
                if (!dragEnabled) return@pointerInput
                var startOffset = Offset.Zero
                var dragX = 0f
                var dragY = 0f
                var mode: GestureMode? = null
                var initialPosition = 0L
                var previewPosition = 0L
                var duration = 0L
                var initialBrightness = 0.5f
                var initialVolume = 0

                detectDragGestures(
                    onDragStart = { offset ->
                        startOffset = offset
                        dragX = 0f
                        dragY = 0f
                        mode = null
                        initialPosition = player.currentPosition.coerceAtLeast(0L)
                        previewPosition = initialPosition
                        duration = player.duration.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L
                        initialBrightness = currentWindow?.let(::currentBrightness) ?: 0.5f
                        initialVolume = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                        if (mode == null && abs(dragX) + abs(dragY) > DRAG_SLOP_PX) {
                            mode = when {
                                abs(dragX) >= abs(dragY) -> GestureMode.Seek
                                startOffset.x < size.width / 2f -> GestureMode.Brightness
                                else -> GestureMode.Volume
                            }
                        }
                        when (mode) {
                            GestureMode.Seek -> {
                                if (duration <= 0L) {
                                    currentOnFeedback(PanelFeedback("这个视频暂时不能拖动进度"))
                                } else {
                                    val span = duration.coerceAtMost(MAX_SEEK_SPAN_MS)
                                    val delta = (dragX / size.width.coerceAtLeast(1) * span).toLong()
                                    previewPosition = (initialPosition + delta).coerceIn(0L, duration)
                                    currentOnFeedback(seekFeedback(previewPosition - initialPosition, previewPosition, duration))
                                }
                            }
                            GestureMode.Brightness -> {
                                val next = (initialBrightness - dragY / size.height.coerceAtLeast(1))
                                    .coerceIn(0.02f, 1f)
                                currentWindow?.let { setWindowBrightness(it, next) }
                                currentOnFeedback(PanelFeedback("亮度 ${(next * 100).roundToInt()}%", progress = next))
                            }
                            GestureMode.Volume -> {
                                val max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC).coerceAtLeast(1)
                                val next = (initialVolume - dragY / size.height.coerceAtLeast(1) * max)
                                    .roundToInt()
                                    .coerceIn(0, max)
                                audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, next, 0)
                                currentOnFeedback(
                                    PanelFeedback("音量 ${(next * 100f / max).roundToInt()}%", progress = next / max.toFloat()),
                                )
                            }
                            null -> Unit
                        }
                    },
                    onDragEnd = {
                        if (mode == GestureMode.Seek && duration > 0L) {
                            player.seekTo(previewPosition)
                            currentOnFeedback(
                                PanelFeedback("跳到 ${formatTime(previewPosition)}", secondary = "/ ${formatTime(duration)}"),
                            )
                        }
                        // 亮度不在松手时还原：保持到退出全屏或离开页面
                        mode = null
                    },
                    onDragCancel = { mode = null },
                )
            },
    )
}

private fun seekFeedback(offset: Long, preview: Long, duration: Long): PanelFeedback {
    val label = if (offset >= 0) "快进 +${formatTime(offset)}" else "快退 -${formatTime(-offset)}"
    return PanelFeedback(
        text = label,
        secondary = "${formatTime(preview)} / ${formatTime(duration)}",
        progress = (preview.toFloat() / duration.coerceAtLeast(1)).coerceIn(0f, 1f),
    )
}

@Composable
fun FeedbackOverlay(
    feedback: PanelFeedback,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .padding(horizontal = 24.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(PlayerControlScrim)
            .padding(horizontal = 18.dp, vertical = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = feedback.text,
            color = Color.White,
            style = MaterialTheme.typography.titleSmall,
            textAlign = TextAlign.Center,
            maxLines = 3,
        )
        feedback.secondary?.let {
            Text(
                text = it,
                color = Color.White.copy(alpha = 0.75f),
                style = MaterialTheme.typography.bodySmall,
            )
        }
        feedback.progress?.let { progress ->
            LinearProgressIndicator(
                progress = { progress },
                modifier = Modifier.width(160.dp),
                color = Color.White,
                trackColor = Color(0x66FFFFFF),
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

private fun setWindowBrightness(window: Window, value: Float) {
    val attributes = window.attributes
    attributes.screenBrightness = value
    window.attributes = attributes
}

/** 交还给系统亮度（退出全屏、切到后台时调用）。 */
fun resetWindowBrightness(window: Window) {
    val attributes = window.attributes
    if (attributes.screenBrightness == WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) return
    attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    window.attributes = attributes
}

fun formatTime(millis: Long): String {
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
