package com.jk.nomark.data

import org.json.JSONArray
import org.json.JSONObject

enum class Platform(val label: String) {
    DOUYIN("抖音"),
    XHS("小红书")
}

enum class ContentType(val label: String) {
    VIDEO("视频"),
    IMAGE("图集"),
    LIVE("实况")
}

data class Author(
    val name: String = "",
    val id: String = "",
    val avatar: String = ""
)

data class LiveItem(
    val image: String = "",
    val video: String = ""
)

internal fun canonicalCodecName(raw: String): String =
    when (raw.lowercase().replace(".", "").replace("-", "")) {
        "h264", "avc", "avc1" -> "h264"
        "h265", "hevc", "hev1", "hvc1", "bytevc1" -> "h265"
        "av1", "av01" -> "av1"
        else -> raw.lowercase()
    }

data class VideoOption(
    val url: String,
    val label: String,
    val width: Int = 0,
    val height: Int = 0,
    val size: Long = 0L,
    val bitrate: Long = 0L,
    val codec: String = "",
    val md5: String = "",
    val watermarked: Boolean = false,
    val isOriginal: Boolean = false,
    /** Human-readable provenance shown in the source list. */
    val source: String = ""
) {
    val resolutionLabel: String
        get() = if (width > 0 && height > 0) "${width} × ${height}" else "分辨率未知"

    val displayLabel: String
        get() {
            val clean = label.trim()
            val legacyOriginalLabel = clean.contains("原画") || clean.contains("原图") || clean.contains("原片")
            val base = if (clean.isBlank() || legacyOriginalLabel) {
                if (width > 0 && height > 0) "${minOf(width, height)}p" else "可用画质"
            } else {
                clean
            }
            return if (watermarked) "$base · 带水印" else base
        }

    val codecLabel: String
        get() = when (canonicalCodecName(codec)) {
            "h264" -> "H.264"
            "h265" -> "H.265"
            "av1" -> "AV1"
            "" -> ""
            else -> codec.uppercase()
        }
}

/** Resolution first (pixel area), then file size; unknown values naturally sort last. */
internal val videoOptionOrder: Comparator<VideoOption> =
    compareByDescending<VideoOption> { it.width.toLong() * it.height.toLong() }
        .thenByDescending { it.size }

data class ParsedContent(
    val platform: Platform,
    val type: ContentType,
    val title: String,
    val desc: String,
    val author: Author,
    val cover: String,
    val videoUrl: String? = null,
    val videoBackups: List<String> = emptyList(),
    val videoOptions: List<VideoOption> = emptyList(),
    val videoSize: Long = 0L,
    val quality: String = "",
    val duration: Double = 0.0,
    val images: List<String> = emptyList(),
    /** Compressed thumbnail URLs used only for on-screen previews. */
    val imagePreviews: List<String> = emptyList(),
    /** Medium-size previews for the full-screen image viewer. */
    val imageFullPreviews: List<String> = emptyList(),
    /** Original file extension per image (png/jpg/webp...), aligned with [images]. */
    val imageExtensions: List<String> = emptyList(),
    /** Original image pixel dimensions, aligned with [images]. */
    val imageWidths: List<Int> = emptyList(),
    val imageHeights: List<Int> = emptyList(),
    val livePhotos: List<LiveItem> = emptyList(),
    val id: String = "",
    val engine: String = "",
    /** True only when the built-in parser selected an original source, not a transcoded fallback. */
    val isOriginal: Boolean = false,
    val parsedAt: Long = System.currentTimeMillis()
) {
    val key: String get() = "$platform:$id:$parsedAt"

    val qualityLabel: String
        get() = when {
            quality.isBlank() -> "画质未标注"
            isOriginal ||
                quality.equals("original", ignoreCase = true) ||
                quality.equals("highest_available", ignoreCase = true) -> "最高可用画质"
            else -> quality
        }
}

data class DownloadTask(
    val name: String,
    val urls: List<String>,
    val mimeType: String,
    val referer: String = "",
    val md5: String = ""
)

fun DownloadTask.toJson(): JSONObject = JSONObject()
    .put("name", name)
    .put("urls", JSONArray(urls))
    .put("mimeType", mimeType)
    .put("referer", referer)
    .put("md5", md5)

fun parseDownloadTasks(json: String): List<DownloadTask> {
    val arr = JSONArray(json)
    val out = ArrayList<DownloadTask>(arr.length())
    for (i in 0 until arr.length()) {
        val o = arr.optJSONObject(i) ?: continue
        val urls = o.optJSONArray("urls")?.let { a ->
            (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
        } ?: emptyList()
        out.add(
            DownloadTask(
                name = o.optString("name"),
                urls = urls,
                mimeType = o.optString("mimeType", "application/octet-stream"),
                referer = o.optString("referer"),
                md5 = o.optString("md5")
            )
        )
    }
    return out
}

enum class RecordStatus(val label: String) {
    SUCCESS("已完成"),
    PARTIAL("部分完成"),
    FAILED("失败"),
    CANCELLED("已取消"),
    EXISTS("已存在，未重复下载")
}

data class DownloadRecord(
    val id: String,
    val title: String,
    val platform: Platform,
    val contentType: ContentType,
    val files: List<String>,
    val dirName: String,
    val time: Long,
    val totalBytes: Long,
    val status: RecordStatus,
    val engine: String = ""
) {
    fun toJson(): JSONObject = JSONObject()
        .put("id", id)
        .put("title", title)
        .put("platform", platform.name)
        .put("contentType", contentType.name)
        .put("files", JSONArray(files))
        .put("dirName", dirName)
        .put("time", time)
        .put("totalBytes", totalBytes)
        .put("status", status.name)
        .put("engine", engine)

    companion object {
        fun fromJson(o: JSONObject): DownloadRecord? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val files = o.optJSONArray("files")?.let { a ->
                (0 until a.length()).mapNotNull { a.optString(it).takeIf(String::isNotBlank) }
            } ?: emptyList()
            val platform = runCatching { Platform.valueOf(o.optString("platform")) }.getOrDefault(Platform.DOUYIN)
            val type = runCatching { ContentType.valueOf(o.optString("contentType")) }.getOrDefault(ContentType.VIDEO)
            val status = runCatching { RecordStatus.valueOf(o.optString("status")) }.getOrDefault(RecordStatus.SUCCESS)
            return DownloadRecord(
                id = id,
                title = o.optString("title"),
                platform = platform,
                contentType = type,
                files = files,
                dirName = o.optString("dirName"),
                time = o.optLong("time"),
                totalBytes = o.optLong("totalBytes"),
                status = status,
                engine = o.optString("engine")
            )
        }
    }
}

data class AppSettings(
    val autoClipboard: Boolean = true,
    val saveDirUri: String? = null,
    val saveDirName: String? = null
)

fun formatBytes(bytes: Long): String {
    if (bytes <= 0) return "0 B"
    val units = arrayOf("B", "KB", "MB", "GB", "TB")
    var value = bytes.toDouble()
    var idx = 0
    while (value >= 1024 && idx < units.lastIndex) {
        value /= 1024.0
        idx++
    }
    return if (idx == 0) "${bytes} B" else String.format(java.util.Locale.US, "%.1f %s", value, units[idx])
}

fun formatDuration(seconds: Double): String {
    if (seconds <= 0 || seconds.isNaN() || seconds.isInfinite()) return ""
    val total = Math.round(seconds)
    val m = total / 60
    val s = total % 60
    return if (m > 0) "%d:%02d".format(m, s) else "0:%02d".format(s)
}

/**
 * Build the download task list for a parsed item. File names are derived from
 * the title plus a short id suffix, then sanitised for common file systems.
 */
fun buildDownloadTasks(content: ParsedContent, selectedVideo: VideoOption? = null): List<DownloadTask> {
    val referer = if (content.platform == Platform.DOUYIN) "https://www.douyin.com/" else "https://www.xiaohongshu.com/"
    val idSuffix = content.id.takeIf { it.length >= 4 }?.takeLast(6)
        ?: content.parsedAt.toString().takeLast(6)
    val base = sanitizeBaseName(content.title.ifBlank { "JK无水印" }) + "_" + idSuffix
    val tasks = ArrayList<DownloadTask>()

    fun addVideo(name: String, urls: List<String>, md5: String = "") {
        val clean = urls.map { it.trim() }.filter { it.startsWith("http", true) }.distinct()
        if (clean.isNotEmpty()) tasks.add(DownloadTask(name, clean, "video/mp4", referer, md5.lowercase()))
    }

    when (content.type) {
        ContentType.VIDEO -> {
            val option = selectedVideo ?: content.videoOptions.firstOrNull()
            if (option != null) {
                // One explicitly chosen quality. Never append another tier as a
                // transparent fallback: the user chose this exact video version.
                addVideo("$base.mp4", listOf(option.url), option.md5)
            } else {
                // Backwards-compatible path for callers that only provide the
                // primary URL (older data / tests). An original must never
                // silently downgrade to a lower-resolution backup.
                val backups = if (content.isOriginal) emptyList() else content.videoBackups
                val urls = listOfNotNull(content.videoUrl) + backups
                addVideo("$base.mp4", urls)
            }
        }

        ContentType.IMAGE -> {
            content.images.forEachIndexed { index, url ->
                if (url.startsWith("http", true)) {
                    val ext = content.imageExtensions.getOrNull(index)?.takeIf { it.isNotBlank() }
                        ?: imageExtension(url)
                    tasks.add(
                        DownloadTask(
                            name = "${base}_%02d.%s".format(index + 1, ext),
                            urls = listOf(url),
                            mimeType = mimeForImage(ext),
                            referer = referer
                        )
                    )
                }
            }
        }

        ContentType.LIVE -> {
            val images = if (content.images.isNotEmpty()) content.images else content.livePhotos.map { it.image }
            images.forEachIndexed { index, url ->
                if (url.startsWith("http", true)) {
                    val ext = content.imageExtensions.getOrNull(index)?.takeIf { it.isNotBlank() }
                        ?: imageExtension(url)
                    tasks.add(
                        DownloadTask(
                            name = "${base}_%02d.%s".format(index + 1, ext),
                            urls = listOf(url),
                            mimeType = mimeForImage(ext),
                            referer = referer
                        )
                    )
                }
            }
            content.livePhotos.forEachIndexed { index, item ->
                if (item.video.startsWith("http", true)) {
                    tasks.add(
                        DownloadTask(
                            name = "${base}_live_%02d.mp4".format(index + 1),
                            urls = listOf(item.video),
                            mimeType = "video/mp4",
                            referer = referer
                        )
                    )
                }
            }
        }
    }
    return tasks
}

fun sanitizeBaseName(input: String): String {
    var s = input.replace(Regex("[\\\\/:*?\"<>|\\p{Cntrl}]"), " ")
    s = s.replace(Regex("\\s+"), " ").trim().trim('.').trim()
    if (s.isEmpty()) return "JK无水印"
    // Avoid splitting a surrogate pair at the cut.
    if (s.length > 40) {
        s = s.take(40)
        if (s.isNotEmpty() && s.last().isHighSurrogate()) s = s.dropLast(1)
    }
    return s.trim().trim('.')
}

fun imageExtension(url: String): String {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return when (path.substringAfterLast('.', "")) {
        "png" -> "png"
        "webp" -> "webp"
        "gif" -> "gif"
        "heic" -> "heic"
        "avif" -> "avif"
        else -> "jpg"
    }
}

fun mimeForImage(ext: String): String = when (ext) {
    "png" -> "image/png"
    "webp" -> "image/webp"
    "gif" -> "image/gif"
    "heic" -> "image/heic"
    "avif" -> "image/avif"
    else -> "image/jpeg"
}
