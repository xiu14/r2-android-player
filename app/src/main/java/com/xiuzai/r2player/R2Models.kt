package com.xiuzai.r2player

import java.time.Instant
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

data class LibraryEntry(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: Long,
    val modified: String,
    val thumbnailUrl: String?,
    val rawUrl: String? = null,
    val headers: Map<String, String> = emptyMap(),
) {
    val extension: String = name.substringAfterLast('.', "").lowercase()
    val playable: Boolean = !isDirectory && extension in videoExtensions
    val displaySize: String = formatBytes(size)

    /** 修改时间（毫秒）；AList 没给或解析不了时为 0。 */
    val modifiedAt: Long = parseModified(modified)
}

enum class SortMode(val label: String) {
    Name("名称"),
    Modified("时间"),
}

/** 文件夹在前；名称按自然顺序（第2集 < 第10集），时间按新到旧。 */
fun sortEntries(entries: List<LibraryEntry>, mode: SortMode): List<LibraryEntry> {
    val byName = Comparator<LibraryEntry> { a, b -> naturalCompare(a.name, b.name) }
    val comparator = when (mode) {
        SortMode.Name -> compareByDescending<LibraryEntry> { it.isDirectory }.then(byName)
        SortMode.Modified -> compareByDescending<LibraryEntry> { it.isDirectory }
            .thenByDescending { it.modifiedAt }
            .then(byName)
    }
    return entries.sortedWith(comparator)
}

/**
 * 自然排序：连续数字按数值比较，其余字符忽略大小写比较。
 * 数值相同时前导零少的在前；完全打平时退回普通字符串比较，保证顺序稳定。
 */
fun naturalCompare(a: String, b: String): Int {
    var i = 0
    var j = 0
    var zeroTieBreak = 0
    while (i < a.length && j < b.length) {
        val ca = a[i]
        val cb = b[j]
        if (ca.isAsciiDigit() && cb.isAsciiDigit()) {
            var startA = i
            while (startA < a.length && a[startA] == '0') startA++
            var startB = j
            while (startB < b.length && b[startB] == '0') startB++
            var endA = startA
            while (endA < a.length && a[endA].isAsciiDigit()) endA++
            var endB = startB
            while (endB < b.length && b[endB].isAsciiDigit()) endB++
            val lengthA = endA - startA
            val lengthB = endB - startB
            if (lengthA != lengthB) return lengthA.compareTo(lengthB)
            for (k in 0 until lengthA) {
                val diff = a[startA + k].compareTo(b[startB + k])
                if (diff != 0) return diff
            }
            if (zeroTieBreak == 0) zeroTieBreak = (startA - i).compareTo(startB - j)
            i = endA
            j = endB
        } else {
            val diff = ca.lowercaseChar().compareTo(cb.lowercaseChar())
            if (diff != 0) return diff
            i++
            j++
        }
    }
    val remaining = (a.length - i).compareTo(b.length - j)
    if (remaining != 0) return remaining
    if (zeroTieBreak != 0) return zeroTieBreak
    return a.compareTo(b)
}

private fun Char.isAsciiDigit(): Boolean = this in '0'..'9'

/** 解析 AList 的 ISO 8601 时间；0001-01-01 这类占位值当作未知。 */
fun parseModified(value: String): Long {
    if (value.isBlank()) return 0L
    val millis = runCatching { OffsetDateTime.parse(value.trim()).toInstant().toEpochMilli() }
        .getOrNull() ?: return 0L
    return if (millis < MIN_VALID_MODIFIED) 0L else millis
}

private const val MIN_VALID_MODIFIED = 86_400_000L // 1970-01-02，更早的都是占位值

private val sameYearFormatter = DateTimeFormatter.ofPattern("MM-dd HH:mm")
private val fullDateFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

/** 列表里显示的修改时间：今年的省略年份。 */
fun formatModified(
    millis: Long,
    zone: ZoneId = ZoneId.systemDefault(),
    now: Long = System.currentTimeMillis(),
): String {
    if (millis <= 0L) return ""
    val time = Instant.ofEpochMilli(millis).atZone(zone)
    val currentYear = Instant.ofEpochMilli(now).atZone(zone).year
    return if (time.year == currentYear) sameYearFormatter.format(time) else fullDateFormatter.format(time)
}

/** URL 里不一定带扩展名，HLS 要显式告诉播放器，否则会按普通文件去解析。 */
fun mimeTypeForExtension(extension: String): String? = when (extension) {
    "m3u8" -> "application/x-mpegURL"
    else -> null
}

data class LibraryState(
    val rootPath: String,
    val currentPath: String,
    val title: String,
    val parentPath: String?,
    val breadcrumbs: List<PathCrumb>,
    val roots: List<PathRoot>,
    val entries: List<LibraryEntry>,
)

data class PathCrumb(
    val name: String,
    val path: String,
)

data class PathRoot(
    val name: String,
    val path: String,
)

data class PlayableTarget(
    val entry: LibraryEntry,
    val url: String,
    val headers: Map<String, String>,
)

private val videoExtensions = setOf(
    "mp4",
    "m4v",
    "webm",
    "mov",
    "mkv",
    "avi",
    "ts",
    "m2ts",
    "m3u8",
    "flv",
    // wmv / asf：ExoPlayer 没有对应的解析器，列出来也播不了，不再显示
)

fun normalizePath(value: String): String = AppSettings.normalizePath(value)

fun joinPath(basePath: String, name: String): String {
    val base = normalizePath(basePath)
    return if (base == "/") "/$name" else "$base/$name"
}

fun parentPath(path: String, rootPath: String): String? {
    val normalized = normalizePath(path)
    val root = normalizePath(rootPath)
    if (normalized == root) return null
    val parent = normalized.split("/")
        .filter { it.isNotBlank() }
        .dropLast(1)
        .joinToString(prefix = "/", separator = "/")
        .ifBlank { "/" }
    return if (isInsideRoot(parent, root)) parent else root
}

fun isInsideRoot(targetPath: String, rootPath: String): Boolean {
    val target = normalizePath(targetPath)
    val root = normalizePath(rootPath)
    return root == "/" || target == root || target.startsWith("$root/")
}

fun displayName(path: String, rootPath: String): String {
    val normalized = normalizePath(path)
    val root = normalizePath(rootPath)
    if (normalized == root) return rootName(root)
    val relative = if (root == "/") normalized.trimStart('/') else normalized.removePrefix("$root/")
    return relative.ifBlank { rootName(root) }
}

fun rootName(path: String): String {
    val normalized = normalizePath(path)
    return if (normalized == "/") "全部视频" else normalized.substringAfterLast("/")
}

fun breadcrumbs(path: String, rootPath: String): List<PathCrumb> {
    val normalized = normalizePath(path)
    val root = normalizePath(rootPath)
    val result = mutableListOf(PathCrumb(rootName(root), root))
    if (normalized == root) return result

    val relative = if (root == "/") normalized.trimStart('/') else normalized.removePrefix("$root/")
    var running = if (root == "/") "" else root
    relative.split("/")
        .filter { it.isNotBlank() }
        .forEach { segment ->
            running = "$running/$segment".replace(Regex("/+"), "/")
            result += PathCrumb(segment, running.ifBlank { "/" })
        }
    return result
}

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return ""
    val units = listOf("B", "KB", "MB", "GB", "TB")
    var size = bytes.toDouble()
    var index = 0
    while (size >= 1024 && index < units.lastIndex) {
        size /= 1024
        index += 1
    }
    val rounded = if (size >= 10 || index == 0) "%.0f".format(size) else "%.1f".format(size)
    return "$rounded ${units[index]}"
}
