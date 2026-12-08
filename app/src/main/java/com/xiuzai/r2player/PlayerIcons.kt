package com.xiuzai.r2player

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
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

    // 以下直接用 Material 图标的路径数据（core 图标库里没有这些）
    val Folder: ImageVector by lazy {
        pathIcon("Folder", "M10 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V8c0-1.1-.9-2-2-2h-8l-2-2z")
    }

    val Movie: ImageVector by lazy {
        pathIcon(
            "Movie",
            "M18 4l2 4h-3l-2-4h-2l2 4h-3l-2-4H8l2 4H7L5 4H4c-1.1 0-1.99.9-1.99 2L2 18c0 1.1.9 2 2 2h16c1.1 0 2-.9 2-2V4h-4z",
        )
    }

    val Lock: ImageVector by lazy {
        pathIcon(
            "Lock",
            "M18 8h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm-6 9c-1.1 0-2-.9-2-2s.9-2 2-2 2 .9 2 2-.9 2-2 2zm3.1-9H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2z",
        )
    }

    val LockOpen: ImageVector by lazy {
        pathIcon(
            "LockOpen",
            "M12 17c1.1 0 2-.9 2-2s-.9-2-2-2-2 .9-2 2 .9 2 2 2zm6-9h-1V6c0-2.76-2.24-5-5-5S7 3.24 7 6h1.9c0-1.71 1.39-3.1 3.1-3.1 1.71 0 3.1 1.39 3.1 3.1v2H6c-1.1 0-2 .9-2 2v10c0 1.1.9 2 2 2h12c1.1 0 2-.9 2-2V10c0-1.1-.9-2-2-2zm0 12H6V10h12v10z",
        )
    }

    val Visibility: ImageVector by lazy {
        pathIcon(
            "Visibility",
            "M12 4.5C7 4.5 2.73 7.61 1 12c1.73 4.39 6 7.5 11 7.5s9.27-3.11 11-7.5c-1.73-4.39-6-7.5-11-7.5zM12 17c-2.76 0-5-2.24-5-5s2.24-5 5-5 5 2.24 5 5-2.24 5-5 5zm0-8c-1.66 0-3 1.34-3 3s1.34 3 3 3 3-1.34 3-3-1.34-3-3-3z",
        )
    }

    val VisibilityOff: ImageVector by lazy {
        pathIcon(
            "VisibilityOff",
            "M12 7c2.76 0 5 2.24 5 5 0 .65-.13 1.26-.36 1.83l2.92 2.92c1.51-1.26 2.7-2.89 3.43-4.75-1.73-4.39-6-7.5-11-7.5-1.4 0-2.74.25-3.98.7l2.16 2.16C10.74 7.13 11.35 7 12 7zM2 4.27l2.28 2.28.46.46C3.08 8.3 1.78 10.02 1 12c1.73 4.39 6 7.5 11 7.5 1.55 0 3.03-.3 4.38-.84l.42.42L19.73 22 21 20.73 3.27 3 2 4.27zM7.53 9.8l1.55 1.55c-.05.21-.08.43-.08.65 0 1.66 1.34 3 3 3 .22 0 .44-.03.65-.08l1.55 1.55c-.67.33-1.41.53-2.2.53-2.76 0-5-2.24-5-5 0-.79.2-1.53.53-2.2zm4.31-.78l3.15 3.15.02-.16c0-1.66-1.34-3-3-3l-.17.01z",
        )
    }

    val Sort: ImageVector by lazy {
        pathIcon("Sort", "M3 18h6v-2H3v2zM3 6v2h18V6H3zm0 7h12v-2H3v2z")
    }

    val Replay: ImageVector by lazy {
        pathIcon(
            "Replay",
            "M12 5V1L7 6l5 5V7c3.31 0 6 2.69 6 6s-2.69 6-6 6-6-2.69-6-6H4c0 4.42 3.58 8 8 8s8-3.58 8-8-3.58-8-8-8z",
        )
    }

    val Equalizer: ImageVector by lazy {
        pathIcon("Equalizer", "M10 20h4V4h-4v16zm-6 0h4v-8H4v8zM16 9v11h4V9h-4z")
    }

    private fun pathIcon(name: String, pathData: String): ImageVector =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f)
            .addPath(
                pathData = PathParser().parsePathString(pathData).toNodes(),
                fill = SolidColor(Color.Black),
            )
            .build()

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
