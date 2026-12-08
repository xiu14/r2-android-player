package com.xiuzai.r2player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Build
import android.util.LruCache
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * 列表缩略图：内存 LRU → 磁盘缓存 → AList 缩略图 → 远程截帧。
 * 列表格子只有 112×63dp，图片统一缩到 THUMB_WIDTH×THUMB_HEIGHT 左右，避免原分辨率位图撑爆内存。
 */
class ThumbnailStore(
    context: Context,
    private val repository: AListRepository,
    private val client: OkHttpClient = defaultClient,
) {
    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.cacheDir, CACHE_DIR_NAME)
    private val memory = object : LruCache<String, Bitmap>(memoryCacheKb()) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount / 1024
    }
    private val failedAt = ConcurrentHashMap<String, Long>()
    // 截帧要走网络读视频头，限制并发，别和正在播放的视频抢带宽
    private val networkPermits = Semaphore(2)
    private val legacyCleaned = AtomicBoolean(false)

    /** 只查内存，给列表首帧用，滚回来时不闪占位图。 */
    fun cached(entry: LibraryEntry): Bitmap? = memory.get(entry.path)

    suspend fun load(entry: LibraryEntry): Bitmap? {
        if (entry.isDirectory) return null
        memory.get(entry.path)?.let { return it }
        failedAt[entry.path]?.let { if (System.currentTimeMillis() - it < FAILURE_TTL_MS) return null }

        return withContext(Dispatchers.IO) {
            cleanLegacyCache()
            cacheDir.mkdirs()
            val cacheFile = File(cacheDir, "${sha256(entry.path)}.jpg")
            if (cacheFile.exists()) {
                decodeSampled(cacheFile)?.let {
                    memory.put(entry.path, it)
                    return@withContext it
                }
            }

            val bitmap = networkPermits.withPermit {
                val fromAList = entry.thumbnailUrl?.let { fetchImage(it, repository.authorizationHeaderFor(it)) }
                fromAList ?: captureVideoFrame(entry)
            }?.let { scaleToCover(it) }

            if (bitmap == null) {
                failedAt[entry.path] = System.currentTimeMillis()
                return@withContext null
            }
            failedAt.remove(entry.path)
            memory.put(entry.path, bitmap)
            runCatching {
                val tmp = File(cacheDir, "${cacheFile.name}.tmp")
                tmp.outputStream().use { out -> bitmap.compress(Bitmap.CompressFormat.JPEG, 85, out) }
                tmp.renameTo(cacheFile)
            }
            bitmap
        }
    }

    private suspend fun fetchImage(url: String, headers: Map<String, String>): Bitmap? {
        val request = Request.Builder().url(url).apply {
            headers.forEach { (name, value) -> header(name, value) }
        }.build()

        return runCatching {
            client.newCall(request).await().use { response ->
                if (!response.isSuccessful) return null
                val bytes = response.body?.bytes() ?: return null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                val options = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
                }
                BitmapFactory.decodeByteArray(bytes, 0, bytes.size, options)
            }
        }.getOrNull()
    }

    private suspend fun captureVideoFrame(entry: LibraryEntry): Bitmap? {
        val target = runCatching { repository.resolvePlayable(entry) }.getOrNull() ?: return null
        return runCatching {
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(target.url, target.headers)
                val durationMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)
                    ?.toLongOrNull()
                    ?: 0L
                val frameAtUs = when {
                    durationMs <= 0L -> 0L
                    durationMs < 10_000L -> 1_000_000L
                    else -> (durationMs * 100L).coerceAtMost(10_000_000L)
                }
                val option = MediaMetadataRetriever.OPTION_CLOSEST_SYNC
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
                    // 直接让解码器出小图，不先生成原分辨率位图
                    retriever.getScaledFrameAtTime(frameAtUs, option, FRAME_MAX_SIDE, FRAME_MAX_SIDE)
                } else {
                    retriever.getFrameAtTime(frameAtUs, option)
                }
            } finally {
                retriever.release()
            }
        }.getOrNull()
    }

    private fun decodeSampled(file: File): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        val options = BitmapFactory.Options().apply {
            inSampleSize = sampleSize(bounds.outWidth, bounds.outHeight)
        }
        return BitmapFactory.decodeFile(file.absolutePath, options)?.let { scaleToCover(it) }
    }

    /** 旧版缓存存的是原分辨率大图，换目录后删掉。 */
    private fun cleanLegacyCache() {
        if (!legacyCleaned.compareAndSet(false, true)) return
        runCatching { File(appContext.cacheDir, LEGACY_CACHE_DIR_NAME).deleteRecursively() }
    }

    private fun sha256(value: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(value.toByteArray())
        return digest.joinToString("") { "%02x".format(it) }
    }

    companion object {
        private const val CACHE_DIR_NAME = "thumbs-v2"
        private const val LEGACY_CACHE_DIR_NAME = "video-thumbnails"
        private const val THUMB_WIDTH = 336
        private const val THUMB_HEIGHT = 189
        private const val FRAME_MAX_SIDE = 480
        private const val FAILURE_TTL_MS = 10 * 60 * 1000L

        private val defaultClient = OkHttpClient.Builder()
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()

        private fun memoryCacheKb(): Int =
            (Runtime.getRuntime().maxMemory() / 1024 / 16).toInt().coerceIn(4 * 1024, 32 * 1024)

        /** 解码时按 2 的幂缩小，保证结果仍不小于目标尺寸。 */
        private fun sampleSize(width: Int, height: Int): Int {
            var sample = 1
            while (width / (sample * 2) >= THUMB_WIDTH && height / (sample * 2) >= THUMB_HEIGHT) {
                sample *= 2
            }
            return sample
        }

        /** 缩到刚好盖住目标框（列表里再居中裁剪），已经够小就原样返回。 */
        private fun scaleToCover(source: Bitmap): Bitmap {
            if (source.width <= 0 || source.height <= 0) return source
            val scale = max(THUMB_WIDTH.toFloat() / source.width, THUMB_HEIGHT.toFloat() / source.height)
            if (scale >= 1f) return source
            val width = (source.width * scale).roundToInt().coerceAtLeast(1)
            val height = (source.height * scale).roundToInt().coerceAtLeast(1)
            val scaled = Bitmap.createScaledBitmap(source, width, height, true)
            if (scaled !== source) source.recycle()
            return scaled
        }
    }
}
