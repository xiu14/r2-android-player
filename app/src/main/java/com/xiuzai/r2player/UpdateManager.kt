package com.xiuzai.r2player

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/**
 * 应用内更新：查询版本 → 下载 → 校验 sha256 → 引导安装。
 * 版本信息由 GitHub Actions 发布时生成（.github/workflows/r2player-build.yml 的 publish 模式）。
 */
object UpdateConfig {
    const val REPO = "xiu14/r2-android-player"
    const val VERSION_URL = "https://github.com/$REPO/releases/latest/download/version.json"

    /** 主界面静默检查的最小间隔。 */
    const val SILENT_CHECK_INTERVAL_MS = 6 * 60 * 60 * 1000L
}

data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val size: Long,
    val sha256: String,
    val changelog: String,
)

/** 记住线上最新版本，主界面设置图标的小红点据此显示，离线也能保持。 */
object UpdatePrefs {
    private const val PREFS = "r2_player_update"
    private const val KEY_CHECKED_AT = "checked_at"
    private const val KEY_LATEST_CODE = "latest_code"

    fun record(context: Context, info: UpdateInfo?) {
        prefs(context).edit()
            .putLong(KEY_CHECKED_AT, System.currentTimeMillis())
            .putInt(KEY_LATEST_CODE, info?.versionCode ?: 0)
            .apply()
    }

    fun hasUpdate(context: Context): Boolean =
        prefs(context).getInt(KEY_LATEST_CODE, 0) > BuildConfig.VERSION_CODE

    fun shouldSilentCheck(context: Context): Boolean =
        System.currentTimeMillis() - prefs(context).getLong(KEY_CHECKED_AT, 0L) >
            UpdateConfig.SILENT_CHECK_INTERVAL_MS

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
}

class UpdateManager(context: Context) {
    private val context = context.applicationContext
    private val client = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    /** 查询最新版本；还没发布过（404）返回 null，其他失败抛异常。结果会记进 UpdatePrefs。 */
    suspend fun fetchLatest(): UpdateInfo? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("${UpdateConfig.VERSION_URL}?t=${System.currentTimeMillis()}")
            .header("Accept", "application/json")
            .build()
        val info = client.newCall(request).await().use { response ->
            when {
                response.code == 404 -> null
                !response.isSuccessful -> throw IllegalStateException("检查更新失败: HTTP ${response.code}")
                else -> {
                    val json = runCatching { JSONObject(response.body?.string().orEmpty()) }
                        .getOrElse { throw IllegalStateException("更新信息格式不对") }
                    UpdateInfo(
                        versionCode = json.optInt("versionCode"),
                        versionName = json.optString("versionName"),
                        apkUrl = json.optString("apkUrl"),
                        size = json.optLong("size"),
                        sha256 = json.optString("sha256"),
                        changelog = json.optString("changelog"),
                    ).also {
                        if (it.versionCode <= 0 || it.apkUrl.isBlank()) {
                            throw IllegalStateException("更新信息不完整")
                        }
                    }
                }
            }
        }
        UpdatePrefs.record(context, info)
        info
    }

    fun downloadDir(): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.cacheDir, "").apply { mkdirs() }

    fun apkFileFor(info: UpdateInfo): File = File(downloadDir(), "r2player-v${info.versionName}.apk")

    /** 之前已经下载并校验通过的安装包（比如去开权限后回来），可以直接安装。 */
    suspend fun findDownloaded(info: UpdateInfo): File? = withContext(Dispatchers.IO) {
        val file = apkFileFor(info)
        when {
            !file.isFile -> null
            info.sha256.isNotBlank() && sha256(file) != info.sha256.lowercase() -> null
            info.sha256.isBlank() && info.size > 0 && file.length() != info.size -> null
            else -> file
        }
    }

    /** 流式下载，回调进度（0f..1f）；成功后清理旧版本的安装包。 */
    suspend fun download(info: UpdateInfo, onProgress: (Float) -> Unit): File =
        withContext(Dispatchers.IO) {
            val dest = apkFileFor(info)
            val request = Request.Builder().url(info.apkUrl).build()
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) throw IllegalStateException("下载失败: HTTP ${response.code}")
                val body = response.body ?: throw IllegalStateException("下载失败：无响应体")
                val contentLength = body.contentLength().takeIf { it > 0 } ?: info.size
                val tmp = File(dest.parentFile, dest.name + ".part")
                var downloaded = 0L
                var lastReported = -1
                body.byteStream().use { input ->
                    FileOutputStream(tmp).use { output ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = input.read(buffer)
                            if (read == -1) break
                            output.write(buffer, 0, read)
                            downloaded += read
                            if (contentLength > 0) {
                                val percent = (downloaded * 100 / contentLength).toInt()
                                if (percent != lastReported) {
                                    lastReported = percent
                                    onProgress((percent / 100f).coerceIn(0f, 1f))
                                }
                            }
                        }
                    }
                }
                if (info.sha256.isNotBlank() && sha256(tmp) != info.sha256.lowercase()) {
                    tmp.delete()
                    throw IllegalStateException("安装包校验失败，请重试")
                }
                if (dest.exists()) dest.delete()
                if (!tmp.renameTo(dest)) throw IllegalStateException("保存安装包失败")
                downloadDir().listFiles()
                    ?.filter { it != dest && (it.name.endsWith(".apk") || it.name.endsWith(".part")) }
                    ?.forEach { it.delete() }
                dest
            }
        }

    fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read == -1) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it.toInt() and 0xff) }
    }

    fun canInstall(): Boolean = context.packageManager.canRequestPackageInstalls()

    /**
     * 有安装权限时拉起系统安装器并返回 true；
     * 没有时跳到「安装未知应用」授权页并返回 false，回来后由界面再次调用。
     */
    fun install(apk: File): Boolean {
        if (!canInstall()) {
            val intent = Intent(
                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.parse("package:${context.packageName}"),
            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(intent)
            return false
        }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", apk)
        val intent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(uri, "application/vnd.android.package-archive")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        context.startActivity(intent)
        return true
    }
}
