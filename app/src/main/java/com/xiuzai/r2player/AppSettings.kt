package com.xiuzai.r2player

import android.content.Context

object AppSettings {
    private const val PREFS = "r2_player_settings"
    private const val KEY_APP_TITLE = "app_title"
    private const val KEY_ALIST_BASE_URL = "alist_base_url"
    private const val KEY_ALIST_TOKEN = "alist_token"
    private const val KEY_ALIST_USERNAME = "alist_username"
    private const val KEY_ALIST_PASSWORD = "alist_password"
    private const val KEY_ALIST_ROOT_PATHS = "alist_root_paths"
    private const val KEY_AUTO_PLAY_NEXT = "auto_play_next"
    private const val KEY_SORT_MODE = "sort_mode"
    private const val KEY_GESTURE_HINT_SHOWN = "gesture_hint_shown"

    fun load(context: Context): R2Config {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return R2Config(
            appTitle = prefs.getString(KEY_APP_TITLE, null)?.takeIf { it.isNotBlank() }
                ?: BuildConfig.R2_APP_TITLE,
            alistBaseUrl = normalizeBaseUrl(
                prefs.getString(KEY_ALIST_BASE_URL, null)?.takeIf { it.isNotBlank() }
                    ?: BuildConfig.ALIST_BASE_URL,
            ),
            alistToken = prefs.getString(KEY_ALIST_TOKEN, null) ?: BuildConfig.ALIST_TOKEN,
            alistUsername = prefs.getString(KEY_ALIST_USERNAME, null) ?: BuildConfig.ALIST_USERNAME,
            alistPassword = prefs.getString(KEY_ALIST_PASSWORD, null) ?: BuildConfig.ALIST_PASSWORD,
            rootPaths = parseRootPaths(
                prefs.getString(KEY_ALIST_ROOT_PATHS, null)?.takeIf { it.isNotBlank() }
                    ?: BuildConfig.ALIST_ROOT_PATHS,
            ),
            autoPlayNext = prefs.getBoolean(KEY_AUTO_PLAY_NEXT, true),
        )
    }

    fun save(context: Context, config: R2Config) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_APP_TITLE, config.appTitle)
            .putString(KEY_ALIST_BASE_URL, normalizeBaseUrl(config.alistBaseUrl))
            .putString(KEY_ALIST_TOKEN, config.alistToken)
            .putString(KEY_ALIST_USERNAME, config.alistUsername)
            .putString(KEY_ALIST_PASSWORD, config.alistPassword)
            .putString(KEY_ALIST_ROOT_PATHS, config.rootPaths.joinToString(","))
            .putBoolean(KEY_AUTO_PLAY_NEXT, config.autoPlayNext)
            .apply()
    }

    /** 开关类设置一拨就生效，不走「保存」按钮。 */
    fun setAutoPlayNext(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_PLAY_NEXT, enabled).apply()
    }

    fun loadSortMode(context: Context): SortMode =
        prefs(context).getString(KEY_SORT_MODE, null)
            ?.let { name -> SortMode.entries.firstOrNull { it.name == name } }
            ?: SortMode.Name

    fun saveSortMode(context: Context, mode: SortMode) {
        prefs(context).edit().putString(KEY_SORT_MODE, mode.name).apply()
    }

    fun isGestureHintShown(context: Context): Boolean =
        prefs(context).getBoolean(KEY_GESTURE_HINT_SHOWN, false)

    fun markGestureHintShown(context: Context) {
        prefs(context).edit().putBoolean(KEY_GESTURE_HINT_SHOWN, true).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun isWakeLockEnabled(context: Context): Boolean = true

    fun normalizeBaseUrl(value: String): String {
        val trimmed = value.trim().trimEnd('/')
        if (trimmed.isBlank()) return ""
        return if (trimmed.contains("://")) trimmed else "https://$trimmed"
    }

    fun parseRootPaths(value: String): List<String> {
        val roots = value.split(",")
            .map { normalizePath(it) }
            .filter { it.isNotBlank() }
            .distinct()
        return roots.ifEmpty { listOf("/") }
    }

    fun normalizePath(value: String): String {
        val trimmed = value.trim()
        if (trimmed.isBlank() || trimmed == "/") return "/"
        return "/${trimmed.trim('/')}"
    }
}

data class R2Config(
    val appTitle: String,
    val alistBaseUrl: String,
    val alistToken: String,
    val alistUsername: String,
    val alistPassword: String,
    val rootPaths: List<String>,
    val autoPlayNext: Boolean = true,
) {
    /** 只有这些字段变了才需要重建 AList 连接；改标题、改连播开关不打断播放。 */
    val connectionKey: List<Any>
        get() = listOf(alistBaseUrl, alistToken, alistUsername, alistPassword, rootPaths)
}
