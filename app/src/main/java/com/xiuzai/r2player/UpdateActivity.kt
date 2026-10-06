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
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.io.File

class UpdateActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            R2Theme {
                Surface(
                    modifier = Modifier.fillMaxSize(),
                    color = MaterialTheme.colorScheme.background,
                ) {
                    UpdateScreen(onClose = ::finish)
                }
            }
        }
    }
}

private sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data object Downloading : UpdateUiState
    data class Error(val message: String) : UpdateUiState
}

@Composable
private fun UpdateScreen(onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val manager = remember { UpdateManager(context) }
    val currentVersionCode = BuildConfig.VERSION_CODE
    val currentVersionName = BuildConfig.VERSION_NAME

    var state by remember { mutableStateOf<UpdateUiState>(UpdateUiState.Idle) }
    var downloadProgress by remember { mutableStateOf(0f) }

    fun check() {
        scope.launch {
            state = UpdateUiState.Checking
            state = try {
                val info = manager.fetchLatest()
                when {
                    info == null -> UpdateUiState.UpToDate
                    info.versionCode > currentVersionCode -> UpdateUiState.Available(info)
                    else -> UpdateUiState.UpToDate
                }
            } catch (e: Exception) {
                UpdateUiState.Error(e.message ?: "检查更新失败")
            }
        }
    }

    fun downloadAndInstall(info: UpdateInfo) {
        scope.launch {
            state = UpdateUiState.Downloading
            downloadProgress = 0f
            try {
                val dest = File(manager.downloadDir(), "r2player-v${info.versionName}.apk")
                manager.download(info.apkUrl, dest) { progress -> downloadProgress = progress }
                if (info.sha256.isNotBlank() && manager.sha256(dest) != info.sha256.lowercase()) {
                    dest.delete()
                    throw IllegalStateException("安装包校验失败，请重试")
                }
                manager.install(dest)
            } catch (e: Exception) {
                state = UpdateUiState.Error(e.message ?: "下载失败")
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .statusBarsPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.ArrowBack, contentDescription = "返回")
            }
            Text(
                text = "检查更新",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
            )
        }

        Text(
            text = "当前版本 $currentVersionName (build $currentVersionCode)",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        when (val s = state) {
            UpdateUiState.Idle -> {
                Button(onClick = ::check, modifier = Modifier.fillMaxWidth()) {
                    Text("检查更新")
                }
            }
            UpdateUiState.Checking -> {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    CircularProgressIndicator(modifier = Modifier.width(20.dp).height(20.dp), strokeWidth = 2.5.dp)
                    Text("正在检查更新...")
                }
            }
            UpdateUiState.UpToDate -> {
                Text("已是最新版本", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                OutlinedButton(onClick = ::check, modifier = Modifier.fillMaxWidth()) {
                    Text("重新检查")
                }
            }
            is UpdateUiState.Available -> {
                Text(
                    text = "发现新版本 ${s.info.versionName}",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                )
                if (s.info.changelog.isNotBlank()) {
                    Text(
                        text = "更新内容：\n${s.info.changelog}",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                if (s.info.size > 0) {
                    Text(
                        text = "大小 ${formatBytes(s.info.size)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Button(
                    onClick = { downloadAndInstall(s.info) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("立即更新")
                }
            }
            UpdateUiState.Downloading -> {
                Text("正在下载更新...", fontWeight = FontWeight.SemiBold)
                LinearProgressIndicator(
                    progress = { downloadProgress },
                    modifier = Modifier.fillMaxWidth(),
                )
                Text(
                    text = "${(downloadProgress * 100).toInt()}%",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            is UpdateUiState.Error -> {
                Text(
                    text = s.message,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodyMedium,
                )
                Button(onClick = ::check, modifier = Modifier.fillMaxWidth()) {
                    Text("重试")
                }
            }
        }

        Spacer(Modifier.height(8.dp))
        Text(
            text = "提示：更新安装包从 files.biatch.party 下载，安装前会校验完整性。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
