package com.xiuzai.r2player

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {
    // 从更新页回来时刷新「有新版本」的红点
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
                    SettingsScreen(resumeTick = resumeTick.intValue, onClose = ::finish)
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick.intValue += 1
    }
}

private sealed interface ConnectionTest {
    data object Running : ConnectionTest
    data class Success(val message: String) : ConnectionTest
    data class Failure(val message: String) : ConnectionTest
}

@Composable
private fun SettingsScreen(resumeTick: Int, onClose: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val initial = remember { AppSettings.load(context) }

    var appTitle by rememberSaveable { mutableStateOf(initial.appTitle) }
    var alistBaseUrl by rememberSaveable { mutableStateOf(initial.alistBaseUrl) }
    var alistToken by rememberSaveable { mutableStateOf(initial.alistToken) }
    var alistUsername by rememberSaveable { mutableStateOf(initial.alistUsername) }
    var alistPassword by rememberSaveable { mutableStateOf(initial.alistPassword) }
    var rootPaths by rememberSaveable { mutableStateOf(initial.rootPaths.joinToString(",")) }
    var autoPlayNext by rememberSaveable { mutableStateOf(initial.autoPlayNext) }
    var showToken by rememberSaveable { mutableStateOf(false) }
    var showPassword by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var connectionTest by remember { mutableStateOf<ConnectionTest?>(null) }
    val updateAvailable = remember(resumeTick) { UpdatePrefs.hasUpdate(context) }

    fun buildConfig() = R2Config(
        appTitle = appTitle.trim().ifBlank { "R2 Player" },
        alistBaseUrl = AppSettings.normalizeBaseUrl(alistBaseUrl),
        alistToken = alistToken.trim(),
        alistUsername = alistUsername.trim(),
        alistPassword = alistPassword,
        rootPaths = AppSettings.parseRootPaths(rootPaths),
        autoPlayNext = autoPlayNext,
    )

    // 自动连播一拨就保存，不算「未保存的改动」
    val dirty = buildConfig().copy(autoPlayNext = initial.autoPlayNext) != initial

    fun saveAndClose() {
        AppSettings.save(context, buildConfig())
        Toast.makeText(context, "设置已保存", Toast.LENGTH_SHORT).show()
        onClose()
    }

    fun testConnection() {
        val config = buildConfig()
        if (config.alistBaseUrl.isBlank()) {
            connectionTest = ConnectionTest.Failure("先填 AList 地址")
            return
        }
        scope.launch {
            connectionTest = ConnectionTest.Running
            connectionTest = try {
                val root = config.rootPaths.first()
                val state = AListRepository(config).list(root, forceRefresh = false)
                val videos = state.entries.count { !it.isDirectory }
                val folders = state.entries.size - videos
                ConnectionTest.Success("连接成功：「${rootName(root)}」里有 $videos 个视频、$folders 个文件夹")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                ConnectionTest.Failure(e.message ?: "连接失败")
            }
        }
    }

    BackHandler(enabled = dirty) { confirmDiscard = true }

    if (confirmDiscard) {
        AlertDialog(
            onDismissRequest = { confirmDiscard = false },
            title = { Text("还有改动没保存") },
            text = { Text("要保存这些修改吗？") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    saveAndClose()
                }) { Text("保存") }
            },
            dismissButton = {
                TextButton(onClick = {
                    confirmDiscard = false
                    onClose()
                }) { Text("不保存") }
            },
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .safeDrawingPadding(),
    ) {
        ScreenTopBar(
            title = "设置",
            onBack = { if (dirty) confirmDiscard = true else onClose() },
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            SectionTitle("连接")
            OutlinedTextField(
                value = alistBaseUrl,
                onValueChange = {
                    alistBaseUrl = it
                    connectionTest = null
                },
                label = { Text("AList 地址") },
                placeholder = { Text("https://alist.example.com") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = rootPaths,
                onValueChange = {
                    rootPaths = it
                    connectionTest = null
                },
                label = { Text("根目录") },
                supportingText = { Text("多个用英文逗号分隔，比如 /电影,/剧集") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            SecretField(
                value = alistToken,
                onValueChange = {
                    alistToken = it
                    connectionTest = null
                },
                label = "AList Token",
                supportingText = "留空时用下面的账号密码登录",
                visible = showToken,
                onToggleVisible = { showToken = !showToken },
            )
            OutlinedTextField(
                value = alistUsername,
                onValueChange = {
                    alistUsername = it
                    connectionTest = null
                },
                label = { Text("AList 用户名") },
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                modifier = Modifier.fillMaxWidth(),
            )
            SecretField(
                value = alistPassword,
                onValueChange = {
                    alistPassword = it
                    connectionTest = null
                },
                label = "AList 密码",
                supportingText = null,
                visible = showPassword,
                onToggleVisible = { showPassword = !showPassword },
            )
            ConnectionTestRow(state = connectionTest, onTest = ::testConnection)

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionTitle("显示")
            OutlinedTextField(
                value = appTitle,
                onValueChange = { appTitle = it },
                label = { Text("首页标题") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionTitle("播放")
            SwitchRow(
                title = "自动连播",
                description = "播完自动播放同一文件夹的下一个视频",
                checked = autoPlayNext,
                onCheckedChange = {
                    autoPlayNext = it
                    AppSettings.setAutoPlayNext(context, it)
                },
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            SectionTitle("关于")
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { context.startActivity(Intent(context, UpdateActivity::class.java)) }
                    .padding(vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("检查更新", style = MaterialTheme.typography.bodyLarge)
                        if (updateAvailable) {
                            Spacer(Modifier.width(8.dp))
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .background(MaterialTheme.colorScheme.error, CircleShape),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "有新版本",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                    }
                    Text(
                        text = "当前版本 ${BuildConfig.VERSION_NAME}（build ${BuildConfig.VERSION_CODE}）",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(16.dp))
        }

        // 底部固定的保存按钮：没有改动时不可点
        Surface(color = MaterialTheme.colorScheme.background) {
            Button(
                onClick = ::saveAndClose,
                enabled = dirty,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
            ) {
                Text(if (dirty) "保存并返回" else "没有改动")
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp),
    )
}

@Composable
private fun SecretField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    supportingText: String?,
    visible: Boolean,
    onToggleVisible: () -> Unit,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label) },
        supportingText = if (supportingText != null) {
            { Text(supportingText) }
        } else {
            null
        },
        singleLine = true,
        visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password, imeAction = ImeAction.Next),
        trailingIcon = {
            IconButton(onClick = onToggleVisible) {
                Icon(
                    imageVector = if (visible) PlayerIcons.VisibilityOff else PlayerIcons.Visibility,
                    contentDescription = if (visible) "隐藏" else "显示",
                )
            }
        },
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun ConnectionTestRow(state: ConnectionTest?, onTest: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onTest,
            enabled = state != ConnectionTest.Running,
            modifier = Modifier.fillMaxWidth(),
        ) {
            if (state == ConnectionTest.Running) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                Spacer(Modifier.width(8.dp))
                Text("正在测试…")
            } else {
                Text("测试连接")
            }
        }
        when (state) {
            is ConnectionTest.Success -> Text(
                text = state.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
            )
            is ConnectionTest.Failure -> Text(
                text = state.message,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
            else -> Unit
        }
    }
}

@Composable
private fun SwitchRow(
    title: String,
    description: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!checked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
