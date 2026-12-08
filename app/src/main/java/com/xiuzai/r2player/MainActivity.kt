package com.xiuzai.r2player

import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat

class MainActivity : ComponentActivity() {
    private val viewModel: PlayerViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableR2EdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            R2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    MainScreen(
                        viewModel = viewModel,
                        onOpenSettings = {
                            startActivity(Intent(this, SettingsActivity::class.java))
                        },
                    )
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.reloadSettings()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onBackground()
        resetWindowBrightness(window)
    }
}

@Composable
private fun MainScreen(
    viewModel: PlayerViewModel,
    onOpenSettings: () -> Unit,
) {
    val activity = LocalContext.current.findActivity()
    val configuration = LocalConfiguration.current
    val isCompact = configuration.smallestScreenWidthDp < 600
    val isFullscreen = viewModel.isFullscreen
    val portraitVideo = viewModel.videoAspectRatio in 0.01f..0.95f

    // 手机：主界面锁竖屏；全屏时横屏视频自动转横屏（可左右翻转），竖屏视频保持竖屏
    LaunchedEffect(isFullscreen, portraitVideo, isCompact) {
        activity?.requestedOrientation = when {
            isFullscreen && !portraitVideo -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            isCompact -> ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            else -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    // 退出全屏时把手势调过的亮度还给系统
    LaunchedEffect(isFullscreen) {
        if (!isFullscreen) activity?.window?.let(::resetWindowBrightness)
    }

    FullscreenSystemBars(isFullscreen = isFullscreen)

    val canNavigateUp = viewModel.library?.parentPath != null
    BackHandler(enabled = isFullscreen || viewModel.isSearchOpen || canNavigateUp) {
        when {
            isFullscreen && viewModel.isLocked -> viewModel.showHint("屏幕已锁定，点左侧的锁解锁")
            isFullscreen -> viewModel.exitFullscreen()
            viewModel.isSearchOpen -> viewModel.closeSearch()
            else -> viewModel.navigateUp()
        }
    }

    val header: @Composable () -> Unit = {
        HeaderBar(
            title = headerTitle(viewModel),
            subtitle = headerSubtitle(viewModel),
            isLoading = viewModel.isLoadingLibrary,
            showUpdateDot = viewModel.updateAvailable,
            onRefresh = viewModel::refresh,
            onOpenSettings = onOpenSettings,
        )
    }
    val contentInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)

    val wideLayout = !isCompact && !isFullscreen && configuration.orientation == Configuration.ORIENTATION_LANDSCAPE
    if (wideLayout) {
        // 平板横屏：左边播放器，右边列表
        Row(
            modifier = Modifier
                .fillMaxSize()
                .windowInsetsPadding(contentInsets),
        ) {
            Column(modifier = Modifier.weight(1.4f)) {
                header()
                VideoPanel(
                    viewModel = viewModel,
                    isFullscreen = false,
                    modifier = Modifier
                        .padding(horizontal = 12.dp)
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f),
                )
            }
            LibraryPane(
                viewModel = viewModel,
                onOpenSettings = onOpenSettings,
                modifier = Modifier
                    .weight(1f)
                    .padding(top = 8.dp),
            )
        }
        return
    }

    // 全屏和竖屏共用这一棵树：VideoPanel 的位置不变，切全屏时播放画面不会被重建
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (isFullscreen) Modifier else Modifier.windowInsetsPadding(contentInsets)),
    ) {
        if (!isFullscreen) header()
        VideoPanel(
            viewModel = viewModel,
            isFullscreen = isFullscreen,
            modifier = if (isFullscreen) {
                Modifier.fillMaxSize()
            } else {
                Modifier
                    .padding(horizontal = 12.dp)
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
            },
        )
        if (!isFullscreen) {
            Spacer(Modifier.height(8.dp))
            LibraryPane(
                viewModel = viewModel,
                onOpenSettings = onOpenSettings,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

/** 根目录显示 App 标题，进了子目录显示当前文件夹名。 */
private fun headerTitle(viewModel: PlayerViewModel): String {
    val library = viewModel.library ?: return viewModel.config.appTitle
    return if (library.parentPath == null) viewModel.config.appTitle else library.breadcrumbs.last().name
}

private fun headerSubtitle(viewModel: PlayerViewModel): String {
    if (viewModel.needsSetup) return "未配置 AList"
    val library = viewModel.library ?: return if (viewModel.libraryError != null) "加载失败" else "正在加载…"
    val videos = library.entries.count { !it.isDirectory }
    val folders = library.entries.size - videos
    return listOfNotNull(
        videos.takeIf { it > 0 }?.let { "$it 个视频" },
        folders.takeIf { it > 0 }?.let { "$it 个文件夹" },
    ).joinToString(" · ").ifBlank { "空文件夹" }
}

@Composable
private fun HeaderBar(
    title: String,
    subtitle: String,
    isLoading: Boolean,
    showUpdateDot: Boolean,
    onRefresh: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Box(modifier = Modifier.size(48.dp), contentAlignment = Alignment.Center) {
            if (isLoading) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "刷新")
                }
            }
        }
        IconButton(onClick = onOpenSettings) {
            DotIcon(
                imageVector = Icons.Filled.Settings,
                contentDescription = if (showUpdateDot) "设置（有新版本）" else "设置",
                showDot = showUpdateDot,
            )
        }
    }
}

@Composable
private fun FullscreenSystemBars(isFullscreen: Boolean) {
    val view = LocalView.current
    DisposableEffect(isFullscreen) {
        val window = view.context.findActivity()?.window
        val controller = window?.let { WindowCompat.getInsetsController(it, view) }
        if (controller != null) {
            if (isFullscreen) {
                controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                controller.hide(WindowInsetsCompat.Type.systemBars())
            } else {
                controller.show(WindowInsetsCompat.Type.systemBars())
            }
        }
        onDispose {
            controller?.show(WindowInsetsCompat.Type.systemBars())
        }
    }
}
