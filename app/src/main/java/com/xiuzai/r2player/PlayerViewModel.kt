package com.xiuzai.r2player

import androidx.annotation.OptIn
import android.app.Application
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.VideoSize
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** 播放器面板上短暂显示的提示（id 保证同样的文字也能再次触发）。 */
data class PlayerHint(
    val text: String,
    val durationMs: Long = 2000L,
    val id: Long = System.nanoTime(),
)

/**
 * 主界面的全部状态和播放器都放在这里：转屏、改深色模式等配置变化时不会丢，
 * 播放器跟着 ViewModel 走，只在真正退出时释放。
 */
@OptIn(UnstableApi::class)
class PlayerViewModel(application: Application) : AndroidViewModel(application) {
    private val app: Application get() = getApplication()

    var config by mutableStateOf(AppSettings.load(application))
        private set
    private var repository = AListRepository(config)
    var thumbnailStore by mutableStateOf(ThumbnailStore(application, repository))
        private set

    val player: ExoPlayer = ExoPlayer.Builder(application)
        // 来电、其他 App 出声时让出音频焦点；拔耳机时暂停，不突然外放
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true,
        )
        .setHandleAudioBecomingNoisy(true)
        .build()

    // ---- 目录 ----
    var library by mutableStateOf<LibraryState?>(null)
        private set
    var libraryError by mutableStateOf<String?>(null)
        private set
    var isLoadingLibrary by mutableStateOf(false)
        private set
    var isRefreshing by mutableStateOf(false)
        private set
    var sortMode by mutableStateOf(AppSettings.loadSortMode(application))
        private set
    var isSearchOpen by mutableStateOf(false)
        private set
    var searchQuery by mutableStateOf("")
        private set

    val needsSetup: Boolean get() = config.alistBaseUrl.isBlank()

    /** 列表实际显示的条目：按当前排序，搜索时按名字过滤。 */
    val visibleEntries: List<LibraryEntry> by derivedStateOf {
        val query = searchQuery.trim()
        val entries = library?.entries.orEmpty()
        val filtered = if (query.isEmpty()) entries else entries.filter { it.name.contains(query, ignoreCase = true) }
        sortEntries(filtered, sortMode)
    }

    /** 还没开始播放时，播放器面板上「播放」按钮对应的视频。 */
    val suggestedEntry: LibraryEntry? get() = visibleEntries.firstOrNull { !it.isDirectory }

    /** 每个目录的列表滚动位置，返回上级时恢复。 */
    val scrollMemory = mutableMapOf<String, Pair<Int, Int>>()

    // ---- 播放 ----
    /** 开始播放时把同目录的视频快照下来，之后去别的目录逛也不影响上一集/下一集。 */
    var playlist by mutableStateOf<List<LibraryEntry>>(emptyList())
        private set
    var currentEntry by mutableStateOf<LibraryEntry?>(null)
        private set
    var target by mutableStateOf<PlayableTarget?>(null)
        private set
    var isResolving by mutableStateOf(false)
        private set
    var playbackError by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var showPlayButton by mutableStateOf(true)
        private set
    var playbackState by mutableIntStateOf(Player.STATE_IDLE)
        private set
    /** 视频宽高比，0 表示还不知道。 */
    var videoAspectRatio by mutableFloatStateOf(0f)
        private set
    var hint by mutableStateOf<PlayerHint?>(null)
        private set

    var isFullscreen by mutableStateOf(false)
        private set
    var isLocked by mutableStateOf(false)
        private set

    var updateAvailable by mutableStateOf(UpdatePrefs.hasUpdate(application))
        private set

    val hasNext: Boolean get() = currentIndex().let { it >= 0 && it < playlist.lastIndex }
    val hasPrevious: Boolean get() = currentIndex() > 0

    private var libraryJob: Job? = null
    private var libraryGeneration = 0
    /** 最近一次要打开的目录：进子目录失败时，「重试」要重试的是它，而不是当前显示的目录。 */
    private var lastRequestedPath: String? = null
    private var resolveJob: Job? = null
    private var resolveGeneration = 0
    private var autoRetriedPath: String? = null
    private var audioHintPath: String? = null
    private var lastErrorPosition = 0L

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            isPlaying = player.isPlaying
            playbackState = player.playbackState
            showPlayButton = Util.shouldShowPlayButton(player)
        }

        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_READY -> autoRetriedPath = null
                Player.STATE_ENDED -> if (config.autoPlayNext && hasNext) playNext()
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            handlePlayerError(error)
        }

        override fun onVideoSizeChanged(videoSize: VideoSize) {
            if (videoSize.width > 0 && videoSize.height > 0) {
                videoAspectRatio = videoSize.width * videoSize.pixelWidthHeightRatio / videoSize.height
            }
        }

        override fun onTracksChanged(tracks: Tracks) {
            val path = currentEntry?.path ?: return
            val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
            if (audioGroups.isNotEmpty() && audioGroups.none { it.isSupported } && audioHintPath != path) {
                audioHintPath = path
                showHint("这台设备解不了这个视频的音轨（常见于 DTS / AC3），只能无声播放", 4000L)
            }
        }
    }

    init {
        player.addListener(listener)
        if (!needsSetup) openPath(defaultRoot())
        silentUpdateCheck()
    }

    // ---------------- 目录 ----------------

    fun openPath(path: String, forceRefresh: Boolean = false) {
        if (needsSetup) return
        libraryJob?.cancel()
        lastRequestedPath = path
        val generation = ++libraryGeneration
        libraryJob = viewModelScope.launch {
            isLoadingLibrary = true
            isRefreshing = forceRefresh
            libraryError = null
            try {
                val next = repository.list(path, forceRefresh)
                if (library?.currentPath != next.currentPath) closeSearch()
                library = next
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                libraryError = e.message ?: "加载失败"
            } finally {
                // 被新请求取消的旧请求不能把加载状态清掉
                if (generation == libraryGeneration) {
                    isLoadingLibrary = false
                    isRefreshing = false
                }
            }
        }
    }

    /** 刷新当前目录：跳过缓存重新向 AList 要列表。 */
    fun refresh() {
        openPath(library?.currentPath ?: defaultRoot(), forceRefresh = true)
    }

    fun retryLibrary() {
        openPath(lastRequestedPath ?: library?.currentPath ?: defaultRoot())
    }

    /** 返回上级目录；已经在根目录时返回 false。 */
    fun navigateUp(): Boolean {
        val parent = library?.parentPath ?: return false
        openPath(parent)
        return true
    }

    fun updateSortMode(mode: SortMode) {
        sortMode = mode
        AppSettings.saveSortMode(app, mode)
    }

    fun openSearch() {
        isSearchOpen = true
    }

    fun closeSearch() {
        isSearchOpen = false
        searchQuery = ""
    }

    fun updateSearch(query: String) {
        searchQuery = query
    }

    private fun defaultRoot(): String = config.rootPaths.firstOrNull() ?: "/"

    // ---------------- 播放 ----------------

    /** 列表里点了一项：目录就进入，视频就播放（播放列表按当前目录的显示顺序快照）。 */
    fun onEntryClick(entry: LibraryEntry) {
        if (entry.isDirectory) {
            openPath(entry.path)
            return
        }
        if (entry.path == currentEntry?.path && target != null && playbackError == null && !isResolving) {
            // 点的就是当前这集：接着播，不重新加载
            if (player.playbackState == Player.STATE_ENDED) player.seekToDefaultPosition()
            player.play()
            return
        }
        playlist = sortEntries(library?.entries.orEmpty(), sortMode).filter { !it.isDirectory }
        startEntry(entry, startPositionMs = 0L, forceResolve = false)
    }

    fun playSuggested() {
        suggestedEntry?.let(::onEntryClick)
    }

    fun playNext() {
        val index = currentIndex()
        if (index >= 0 && index < playlist.lastIndex) startEntry(playlist[index + 1], 0L, false)
    }

    fun playPrevious() {
        val index = currentIndex()
        if (index > 0) startEntry(playlist[index - 1], 0L, false)
    }

    /** 播放/暂停；缓冲中也能暂停，播完了会从头播，出错时重试。 */
    fun togglePlayPause() {
        if (playbackError != null) {
            retryPlayback()
            return
        }
        Util.handlePlayPauseButtonAction(player)
    }

    /** 重新向 AList 要播放地址，从出错的位置接着播。 */
    fun retryPlayback() {
        val entry = currentEntry ?: return
        startEntry(entry, lastErrorPosition, forceResolve = true)
    }

    fun enterFullscreen() {
        isFullscreen = true
    }

    fun exitFullscreen() {
        isFullscreen = false
        isLocked = false
    }

    fun toggleLock() {
        isLocked = !isLocked
    }

    fun showHint(text: String, durationMs: Long = 2000L) {
        hint = PlayerHint(text, durationMs)
    }

    /** 手势说明只在第一次播放时出现。 */
    fun consumeGestureHint(): Boolean {
        if (AppSettings.isGestureHintShown(app)) return false
        AppSettings.markGestureHintShown(app)
        return true
    }

    /** 切到后台就暂停：没有前台服务，后台播放随时会被系统杀掉。 */
    fun onBackground() {
        player.pause()
    }

    /** 从设置页回来：只有连接相关的配置变了才重建连接、重新加载。 */
    fun reloadSettings() {
        val next = AppSettings.load(app)
        val connectionChanged = next.connectionKey != config.connectionKey
        config = next
        updateAvailable = UpdatePrefs.hasUpdate(app)
        if (!connectionChanged) return

        libraryJob?.cancel()
        resolveJob?.cancel()
        libraryGeneration++
        resolveGeneration++
        player.stop()
        player.clearMediaItems()
        repository = AListRepository(next)
        thumbnailStore = ThumbnailStore(app, repository)
        library = null
        libraryError = null
        isLoadingLibrary = false
        isRefreshing = false
        closeSearch()
        scrollMemory.clear()
        lastRequestedPath = null
        playlist = emptyList()
        currentEntry = null
        target = null
        isResolving = false
        playbackError = null
        videoAspectRatio = 0f
        exitFullscreen()
        if (!needsSetup) openPath(defaultRoot())
    }

    private fun currentIndex(): Int {
        val path = currentEntry?.path ?: return -1
        return playlist.indexOfFirst { it.path == path }
    }

    private fun startEntry(entry: LibraryEntry, startPositionMs: Long, forceResolve: Boolean) {
        resolveJob?.cancel()
        val generation = ++resolveGeneration
        val sameEntry = entry.path == currentEntry?.path
        currentEntry = entry
        playbackError = null
        if (!sameEntry) {
            // 换集：先停掉上一集，别让旧声音在准备新视频时继续响
            player.stop()
            player.clearMediaItems()
            target = null
            videoAspectRatio = 0f
            autoRetriedPath = null
        }
        resolveJob = viewModelScope.launch {
            isResolving = true
            try {
                val resolved = repository.resolvePlayable(entry, forceResolve)
                startPlayback(resolved, startPositionMs)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastErrorPosition = startPositionMs
                playbackError = e.message ?: "无法获取播放地址"
            } finally {
                if (generation == resolveGeneration) isResolving = false
            }
        }
    }

    private fun startPlayback(resolved: PlayableTarget, startPositionMs: Long) {
        target = resolved
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setDefaultRequestProperties(resolved.headers)
        val mediaItem = MediaItem.Builder()
            .setUri(resolved.url)
            .apply { mimeTypeForExtension(resolved.entry.extension)?.let { setMimeType(it) } }
            .build()
        val mediaSource = DefaultMediaSourceFactory(DefaultDataSource.Factory(app, httpFactory))
            .createMediaSource(mediaItem)
        player.setMediaSource(mediaSource, startPositionMs)
        player.prepare()
        player.play()
    }

    private fun handlePlayerError(error: PlaybackException) {
        val entry = currentEntry ?: return
        val position = player.currentPosition.coerceAtLeast(0L)
        val httpCode = error.findHttpCode()
        if (httpCode in EXPIRED_LINK_CODES && autoRetriedPath != entry.path) {
            // 预签名链接过期（暂停太久再继续常见）：自动换新地址，从原位置接着播，只试一次
            autoRetriedPath = entry.path
            startEntry(entry, position, forceResolve = true)
            return
        }
        lastErrorPosition = position
        playbackError = describePlaybackError(error, httpCode, entry)
    }

    private fun silentUpdateCheck() {
        if (!UpdatePrefs.shouldSilentCheck(app)) return
        viewModelScope.launch {
            runCatching { UpdateManager(app).fetchLatest() }
            updateAvailable = UpdatePrefs.hasUpdate(app)
        }
    }

    override fun onCleared() {
        player.removeListener(listener)
        player.release()
        super.onCleared()
    }

    private companion object {
        val EXPIRED_LINK_CODES = setOf(401, 403, 404, 410)

        fun PlaybackException.findHttpCode(): Int? {
            var cause: Throwable? = this
            while (cause != null) {
                if (cause is HttpDataSource.InvalidResponseCodeException) return cause.responseCode
                cause = cause.cause
            }
            return null
        }

        fun describePlaybackError(error: PlaybackException, httpCode: Int?, entry: LibraryEntry): String =
            when (error.errorCode) {
                PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                    "服务器拒绝访问（HTTP ${httpCode ?: "?"}），播放链接可能已失效"
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED,
                PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT,
                -> "网络连接失败，检查网络后重试"
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED,
                PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
                -> "不支持这个视频格式（${entry.extension.uppercase().ifBlank { "未知" }}）"
                PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
                PlaybackException.ERROR_CODE_DECODER_QUERY_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FAILED,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_EXCEEDS_CAPABILITIES,
                PlaybackException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED,
                -> "这台设备解不了这个视频的编码"
                else -> "播放失败：${error.errorCodeName}"
            }
    }
}
