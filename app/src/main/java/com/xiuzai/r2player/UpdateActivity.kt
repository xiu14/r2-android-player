package com.xiuzai.r2player

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.io.File

class UpdateActivity : ComponentActivity() {
    // 从「安装未知应用」授权页回来时，界面据此继续安装
    private val resumeTick = mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        enableR2EdgeToEdge()
        super.onCreate(savedInstanceState)
        setContent {
            R2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    UpdateScreen(resumeTick = resumeTick.intValue, onClose = ::finish)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue += 1
    }
}

private sealed interface UpdateUiState {
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo) : UpdateUiState
    data class ReadyToInstall(val info: UpdateInfo, val apk: File) : UpdateUiState
    data class Error(val message: String, val info: UpdateInfo?) : UpdateUiState
}

@Composable
private fun UpdateScreen(resumeTick: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { UpdateManager(context) }

    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Checking) }
    var downloadProgress by remember { mutableFloatStateOf(0f) }
    var awaitingPermission by remember { mutableStateOf(false) }

    fun check() {
        scope.launch {
            state = UpdateUiState.Checking
            state = try {
                val info = manager.fetchLatest()
                when {
                    info == null || info.versionCode <= BuildConfig.VERSION_CODE -> UpdateUiState.UpToDate
                    else -> manager.findDownloaded(info)
                        ?.let { UpdateUiState.ReadyToInstall(info, it) }
                        ?: UpdateUiState.Available(info)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                UpdateUiState.Error(e.message ?: "检查更新失败", null)
            }
        }
    }

    fun install(info: UpdateInfo, apk: File) {
        state = UpdateUiState.ReadyToInstall(info, apk)
        awaitingPermission = try {
            !manager.install(apk)
        } catch (e: Exception) {
            state = UpdateUiState.Error("打开安装器失败：${e.message ?: e.javaClass.simpleName}", info)
            false
        }
    }

    fun download(info: UpdateInfo) {
        scope.launch {
            state = UpdateUiState.Downloading(info)
            downloadProgress = 0f
            try {
                val apk = manager.download(info) { progress -> downloadProgress = progress }
                install(info, apk)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                state = UpdateUiState.Error(e.message ?: "下载失败", info)
            }
        }
    }

    LaunchedEffect(Unit) { check() }

    // 去开了安装权限再回来：直接继续安装，不用重新下载
    LaunchedEffect(resumeTick) {
        val ready = state as? UpdateUiState.ReadyToInstall ?: return@LaunchedEffect
        if (awaitingPermission && manager.canInstall()) {
            install(ready.info, ready.apk)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState()),
    ) {
        ScreenTopBar(title = "检查更新", onBack = onClose)

        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text(
                text = "当前版本 ${BuildConfig.VERSION_NAME}（build ${BuildConfig.VERSION_CODE}）",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            when (val s = state) {
                UpdateUiState.Checking -> {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.5.dp)
                        Text("正在检查更新…")
                    }
                }

                UpdateUiState.UpToDate -> {
                    Text("已是最新版本", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    OutlinedButton(onClick = ::check, modifier = Modifier.fillMaxWidth()) {
                        Text("重新检查")
                    }
                }

                is UpdateUiState.Available -> {
                    UpdateInfoCard(s.info)
                    Button(onClick = { download(s.info) }, modifier = Modifier.fillMaxWidth()) {
                        Text("下载并安装")
                    }
                }

                is UpdateUiState.Downloading -> {
                    UpdateInfoCard(s.info)
                    Text("正在下载…", fontWeight = FontWeight.SemiBold)
                    LinearProgressIndicator(
                        progress = { downloadProgress },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    val sizeText = if (s.info.size > 0) {
                        "${formatBytes((s.info.size * downloadProgress).toLong()).ifBlank { "0 B" }} / ${formatBytes(s.info.size)}"
                    } else {
                        "${(downloadProgress * 100).toInt()}%"
                    }
                    Text(
                        text = sizeText,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                is UpdateUiState.ReadyToInstall -> {
                    UpdateInfoCard(s.info)
                    Text("安装包已下载并校验通过", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    if (!manager.canInstall()) {
                        Text(
                            text = "需要允许 R2 Player 安装应用：点「安装」会打开系统设置，打开开关后返回这里就会继续安装。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Button(onClick = { install(s.info, s.apk) }, modifier = Modifier.fillMaxWidth()) {
                        Text("安装")
                    }
                }

                is UpdateUiState.Error -> {
                    Text(
                        text = s.message,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Button(
                        onClick = { if (s.info != null) download(s.info) else check() },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(if (s.info != null) "重新下载" else "重试")
                    }
                }
            }

            Spacer(Modifier.height(8.dp))
            Text(
                text = "安装包从 GitHub Release 下载，安装前会校验 SHA-256。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun UpdateInfoCard(info: UpdateInfo) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = "新版本 ${info.versionName}",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (info.size > 0) {
                Text(
                    text = "大小 ${formatBytes(info.size)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (info.changelog.isNotBlank()) {
                Text(
                    text = info.changelog,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
    }
}
