package com.xiuzai.r2player

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import org.json.JSONObject
import java.io.IOException
import java.net.URI
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** AList 返回的业务错误；code 是 AList JSON 里的 code（没有时取 HTTP 状态码）。 */
class AListException(val code: Int, message: String) : IllegalStateException(message)

class AListRepository(
    private val config: R2Config,
    private val client: OkHttpClient = defaultClient,
) {
    // 缩略图会并发调用 resolvePlayable，缓存和 token 都要线程安全
    private val tokenMutex = Mutex()
    @Volatile private var tokenCache: String? = null
    @Volatile private var tokenFetchedAt: Long = 0L
    private val directoryCache = ConcurrentHashMap<String, Pair<Long, List<LibraryEntry>>>()
    private val fileCache = ConcurrentHashMap<String, Pair<Long, PlayableTarget>>()

    val roots: List<PathRoot> = config.rootPaths.map { PathRoot(rootName(it), normalizePath(it)) }

    /** forceRefresh：跳过本地缓存，并尽量让 AList 也重新读存储。 */
    suspend fun list(path: String, forceRefresh: Boolean = false): LibraryState = withContext(Dispatchers.IO) {
        ensureConfigured()
        val root = roots.firstOrNull { isInsideRoot(path, it.path) }?.path
            ?: throw IllegalArgumentException("路径不在配置的根目录中")
        val safePath = normalizePath(path)
        val entries = loadDirectory(safePath, forceRefresh)
        LibraryState(
            rootPath = root,
            currentPath = safePath,
            title = displayName(safePath, root),
            parentPath = parentPath(safePath, root),
            breadcrumbs = breadcrumbs(safePath, root),
            roots = roots,
            entries = entries,
        )
    }

    /** forceRefresh：不用缓存的播放地址（链接过期 403 时重新取）。 */
    suspend fun resolvePlayable(
        entry: LibraryEntry,
        forceRefresh: Boolean = false,
    ): PlayableTarget = withContext(Dispatchers.IO) {
        ensureConfigured()
        if (!forceRefresh) {
            fileCache[entry.path]?.takeIf { isFresh(it.first) }?.second?.let { return@withContext it }
        }
        val payload = request(
            endpoint = "/api/fs/get",
            body = JSONObject()
                .put("path", entry.path)
                .put("password", "")
                .put("page", 1)
                .put("per_page", 0)
                .put("refresh", false),
        )
        val data = payload.getJSONObject("data")
        if (data.optBoolean("is_dir")) {
            throw IllegalArgumentException("这是目录，不是视频文件")
        }
        val url = resolveUrl(data.optString("raw_url"))
        if (url.isBlank()) throw IllegalStateException("AList 没有返回播放地址")
        val target = PlayableTarget(
            entry = entry,
            url = url,
            headers = parseHeaders(data.opt("header")),
        )
        fileCache[entry.path] = System.currentTimeMillis() to target
        target
    }

    fun resolveUrl(url: String): String {
        if (url.isBlank()) return url
        return runCatching { URI(config.alistBaseUrl).resolve(url).toString() }.getOrDefault(url)
    }

    suspend fun authorizationHeaderFor(url: String): Map<String, String> = withContext(Dispatchers.IO) {
        val sameOrigin = runCatching {
            val base = URI(config.alistBaseUrl)
            val target = URI(resolveUrl(url))
            base.scheme == target.scheme && base.host == target.host && base.port == target.port
        }.getOrDefault(false)
        if (sameOrigin) mapOf("Authorization" to getToken()) else emptyMap()
    }

    private suspend fun loadDirectory(path: String, forceRefresh: Boolean): List<LibraryEntry> {
        if (!forceRefresh) {
            directoryCache[path]?.takeIf { isFresh(it.first) }?.second?.let { return it }
        }
        val payload = if (forceRefresh) {
            // AList 自己也缓存目录；refresh=true 需要账号有写权限，没有时退回普通读取
            try {
                requestList(path, refresh = true)
            } catch (error: AListException) {
                if (error.code == 403) requestList(path, refresh = false) else throw error
            }
        } else {
            requestList(path, refresh = false)
        }
        val content = payload.optJSONObject("data")?.optJSONArray("content")
        val entries = buildList {
            if (content == null) return@buildList
            for (index in 0 until content.length()) {
                val item = content.getJSONObject(index)
                val entry = LibraryEntry(
                    name = item.optString("name"),
                    path = joinPath(path, item.optString("name")),
                    isDirectory = item.optBoolean("is_dir"),
                    size = item.optLong("size"),
                    modified = item.optString("modified"),
                    thumbnailUrl = item.optString("thumb").takeIf { it.isNotBlank() }?.let(::resolveUrl),
                )
                if (entry.isDirectory || entry.playable) add(entry)
            }
        }.let { sortEntries(it, SortMode.Name) }
        directoryCache[path] = System.currentTimeMillis() to entries
        return entries
    }

    private suspend fun requestList(path: String, refresh: Boolean): JSONObject = request(
        endpoint = "/api/fs/list",
        body = JSONObject()
            .put("path", path)
            .put("password", "")
            .put("page", 1)
            .put("per_page", 0)
            .put("refresh", refresh),
    )

    private suspend fun request(
        endpoint: String,
        body: JSONObject? = null,
        withAuth: Boolean = true,
        retryOnUnauthorized: Boolean = true,
    ): JSONObject {
        val token = if (withAuth) getToken() else null
        val requestBuilder = Request.Builder()
            .url("${config.alistBaseUrl}$endpoint")
            .header("Accept", "application/json")
        if (token != null) requestBuilder.header("Authorization", token)
        if (body != null) requestBuilder.post(body.toString().toRequestBody(jsonMediaType))

        val (httpCode, text) = client.newCall(requestBuilder.build()).await().use { response ->
            response.code to response.body?.string().orEmpty()
        }
        val payload = runCatching { JSONObject(text) }.getOrElse { JSONObject() }
        val code = payload.optInt("code", httpCode)
        if (httpCode in 200..299 && code < 400) return payload

        // 登录拿到的 token 失效（改了密码、服务端重启换了密钥）：清掉缓存重登一次
        if (code == 401 && token != null && config.alistToken.isBlank() && retryOnUnauthorized) {
            invalidateToken(token)
            return request(endpoint, body, withAuth, retryOnUnauthorized = false)
        }
        val message = payload.optString("message").takeIf { it.isNotBlank() }
        throw AListException(
            code = code,
            message = when {
                code == 401 && config.alistToken.isNotBlank() -> "AList Token 无效或已过期，请到设置里更新"
                message != null -> message
                else -> "AList 请求失败: HTTP $httpCode"
            },
        )
    }

    private suspend fun getToken(): String {
        if (config.alistToken.isNotBlank()) return config.alistToken
        tokenCache?.takeIf { System.currentTimeMillis() - tokenFetchedAt < tokenTtlMs }?.let { return it }

        // 冷启动时列表和一屏缩略图会同时要 token，加锁只登录一次
        return tokenMutex.withLock {
            tokenCache?.takeIf { System.currentTimeMillis() - tokenFetchedAt < tokenTtlMs }?.let { return@withLock it }
            if (config.alistUsername.isBlank() || config.alistPassword.isBlank()) {
                throw IllegalStateException("缺少 AList Token 或账号密码")
            }
            val payload = request(
                endpoint = "/api/auth/login",
                body = JSONObject()
                    .put("username", config.alistUsername)
                    .put("password", config.alistPassword),
                withAuth = false,
            )
            val token = payload.getJSONObject("data").getString("token")
            tokenCache = token
            tokenFetchedAt = System.currentTimeMillis()
            token
        }
    }

    private suspend fun invalidateToken(used: String) {
        tokenMutex.withLock {
            if (tokenCache == used) {
                tokenCache = null
                tokenFetchedAt = 0L
            }
        }
    }

    private fun ensureConfigured() {
        if (config.alistBaseUrl.isBlank()) {
            throw IllegalStateException("还没有配置 AList 地址")
        }
    }

    private fun isFresh(timestamp: Long): Boolean = System.currentTimeMillis() - timestamp < cacheTtlMs

    private fun parseHeaders(value: Any?): Map<String, String> {
        if (value == null) return emptyMap()
        val json = when (value) {
            is JSONObject -> value
            is String -> runCatching { JSONObject(value) }.getOrNull()
            else -> null
        } ?: return emptyMap()

        return buildMap {
            val keys = json.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val headerValue = json.optString(key)
                if (key.isNotBlank() && headerValue.isNotBlank()) put(key, headerValue)
            }
        }
    }

    companion object {
        private const val cacheTtlMs = 30 * 60 * 1000L
        private const val tokenTtlMs = 47 * 60 * 60 * 1000L
        private val jsonMediaType = "application/json; charset=utf-8".toMediaType()
        private val defaultClient = OkHttpClient.Builder()
            .connectTimeout(20, TimeUnit.SECONDS)
            .readTimeout(30, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }
}

/** 协程取消时同时取消 HTTP 请求（execute() 是阻塞的，取消不了）。 */
suspend fun Call.await(): Response = suspendCancellableCoroutine { continuation ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) {
            if (continuation.isActive) continuation.resume(response) else response.close()
        }

        override fun onFailure(call: Call, e: IOException) {
            if (continuation.isActive) continuation.resumeWithException(e)
        }
    })
    continuation.invokeOnCancellation { runCatching { cancel() } }
}
