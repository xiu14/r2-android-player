package com.xiuzai.r2player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * 播放器专用矢量图标，避免引入庞大的 material-icons-extended。
 * 图标均为 24x24 viewport，实际颜色由 Icon 的 tint 决定，此处填充色无关紧要。
 */
object PlayerIcons {
    val PlayArrow: ImageVector by lazy {
        ImageVector.Builder("PlayArrow", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(8f, 5f)
                lineTo(19f, 12f)
                lineTo(8f, 19f)
                close()
            }
        }.build()
    }

    val Pause: ImageVector by lazy {
        ImageVector.Builder("Pause", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 5f)
                lineTo(10f, 5f)
                lineTo(10f, 19f)
                lineTo(6f, 19f)
                close()
                moveTo(14f, 5f)
                lineTo(18f, 5f)
                lineTo(18f, 19f)
                lineTo(14f, 19f)
                close()
            }
        }.build()
    }

    val SkipNext: ImageVector by lazy {
        ImageVector.Builder("SkipNext", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 18f)
                lineTo(14.5f, 12f)
                lineTo(6f, 6f)
                close()
                moveTo(16f, 6f)
                lineTo(18f, 6f)
                lineTo(18f, 18f)
                lineTo(16f, 18f)
                close()
            }
        }.build()
    }

    val SkipPrevious: ImageVector by lazy {
        ImageVector.Builder("SkipPrevious", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 6f)
                lineTo(8f, 6f)
                lineTo(8f, 18f)
                lineTo(6f, 18f)
                close()
                moveTo(9.5f, 12f)
                lineTo(18f, 6f)
                lineTo(18f, 18f)
                close()
            }
        }.build()
    }

    val Fullscreen: ImageVector by lazy {
        ImageVector.Builder("Fullscreen", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(7f, 14f)
                lineTo(5f, 14f)
                lineTo(5f, 19f)
                lineTo(10f, 19f)
                lineTo(10f, 17f)
                lineTo(7f, 17f)
                close()
                moveTo(5f, 10f)
                lineTo(7f, 10f)
                lineTo(7f, 7f)
                lineTo(10f, 7f)
                lineTo(10f, 5f)
                lineTo(5f, 5f)
                close()
                moveTo(14f, 19f)
                lineTo(19f, 19f)
                lineTo(19f, 14f)
                lineTo(17f, 14f)
                lineTo(17f, 17f)
                lineTo(14f, 17f)
                close()
                moveTo(19f, 10f)
                lineTo(17f, 10f)
                lineTo(17f, 7f)
                lineTo(14f, 7f)
                lineTo(14f, 5f)
                lineTo(19f, 5f)
                close()
            }
        }.build()
    }

    val FullscreenExit: ImageVector by lazy {
        ImageVector.Builder("FullscreenExit", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(5f, 16f)
                lineTo(8f, 16f)
                lineTo(8f, 19f)
                lineTo(10f, 19f)
                lineTo(10f, 14f)
                lineTo(5f, 14f)
                close()
                moveTo(8f, 8f)
                lineTo(5f, 8f)
                lineTo(5f, 10f)
                lineTo(10f, 10f)
                lineTo(10f, 5f)
                lineTo(8f, 5f)
                close()
                moveTo(14f, 19f)
                lineTo(16f, 19f)
                lineTo(16f, 16f)
                lineTo(19f, 16f)
                lineTo(19f, 14f)
                lineTo(14f, 14f)
                close()
                moveTo(16f, 8f)
                lineTo(14f, 8f)
                lineTo(14f, 5f)
                lineTo(19f, 5f)
                lineTo(19f, 10f)
                lineTo(16f, 10f)
                close()
            }
        }.build()
    }

    val Download: ImageVector by lazy {
        ImageVector.Builder("Download", 24.dp, 24.dp, 24f, 24f).apply {
            path(fill = SolidColor(Color.Black)) {
                moveTo(19f, 9f)
                lineTo(15f, 9f)
                lineTo(15f, 3f)
                lineTo(9f, 3f)
                lineTo(9f, 9f)
                lineTo(5f, 9f)
                lineTo(12f, 16f)
                close()
                moveTo(5f, 18f)
                lineTo(5f, 20f)
                lineTo(19f, 20f)
                lineTo(19f, 18f)
                close()
            }
        }.build()
    }
}
