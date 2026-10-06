package com.xiuzai.r2player

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private val R2DarkColorScheme = darkColorScheme(
    primary = Color(0xFF5B9BFF),
    onPrimary = Color(0xFF0A1428),
    primaryContainer = Color(0xFF1C2B4A),
    onPrimaryContainer = Color(0xFFD6E4FF),
    secondary = Color(0xFF9BC0E8),
    onSecondary = Color(0xFF0E1621),
    tertiary = Color(0xFF5FD6C4),
    onTertiary = Color(0xFF062019),
    background = Color(0xFF0B0E14),
    onBackground = Color(0xFFE7EDF5),
    surface = Color(0xFF12151C),
    onSurface = Color(0xFFE7EDF5),
    surfaceVariant = Color(0xFF1A1F29),
    onSurfaceVariant = Color(0xFFB7C2CF),
    surfaceContainerHigh = Color(0xFF1E242E),
    outline = Color(0xFF314152),
    outlineVariant = Color(0xFF232B37),
)

// 播放器统一色（遮罩 / 控制条底 / 缩略图占位），全部从这里取，避免散落硬编码
val PlayerScrimColor = Color(0xCC0B0E14)
val PlayerControlScrim = Color(0xE612151C)
val ThumbnailPlaceholder = Color(0xFF1A1F29)

@Composable
fun R2Theme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = R2DarkColorScheme,
        content = content,
    )
}
