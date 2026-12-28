package com.jk.nomark.data

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

internal data class MediaStreamCandidate(
    val url: String,
    val width: Int = 0,
    val height: Int = 0,
    val bitrate: Long = 0L,
    val size: Long = 0L,
    val codec: String = "",
    val watermarked: Boolean = false
)

private data class RawStreamEntry(val codec: String, val item: JSONObject)

/**
 * Known watermarked preview streams must never outrank a clean stream, even if
 * they are larger. Unknown streams are not assumed to be originals, only ranked
 * above streams explicitly flagged as watermarked.
 */
internal fun rankStreamCandidates(candidates: List<MediaStreamCandidate>): List<MediaStreamCandidate> =
    candidates
        .filter { it.url.isNotBlank() }
        .distinctBy { it.url }
        .sortedWith(
            compareBy<MediaStreamCandidate> { it.watermarked }
                .thenByDescending { it.width.toLong() * it.height.toLong() }
                .thenByDescending { it.bitrate }
                .thenByDescending { it.size }
        )

/** Build the direct CDN address for the key supplied in the note state. */
internal fun xhsOriginVideoUrl(rawKey: String): String? {
    val key = rawKey.trim().trimStart('/')
    if (key.isBlank()) return null
    val url = if (key.startsWith("http://", true) || key.startsWith("https://", true)) {
        key
    } else {
        "https://sns-video-bd.xhscdn.com/$key"
    }
    return url
}

internal fun resolutionOptionLabel(width: Int, height: Int): String =
    if (width > 0 && height > 0) "${minOf(width, height)}p" else "可用画质"

/**
 * Built-in Xiaohongshu parser, ported from short_videos.
 *
 * Upstream reads window.__INITIAL_STATE__ from the public note page. Current
 * pages contain JavaScript expressions such as `new Set([])` which are not
 * valid JSON, so the state is sanitised before parsing. Image URLs are rebuilt
 * from fileId to get the original-sized image.
 */
object XhsParser {
    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/122.0.0.0 Safari/537.36 Edg/122.0.0.0"
    private const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/143.0.0.0 Mobile Safari/537.36 EdgA/143.0.0.0"

    private val baseHeaders = mapOf(
        "User-Agent" to UA_DESKTOP,
        "Accept" to "text/html,application/xhtml+xml,application/xml;q=0.9,image/webp,image/apng,*/*;q=0.8",
        "Accept-Language" to "zh-CN,zh;q=0.9,en;q=0.8"
    )
    private val STATE_REGEX = Regex(
        "<script>\\s*window\\.__INITIAL_STATE__\\s*=\\s*(\\{[\\s\\S]*?\\})\\s*</script>",
        RegexOption.IGNORE_CASE
    )
    private val ID_PATTERNS = listOf(
        Regex("/explore/([A-Za-z0-9]+)"),
        Regex("/discovery/item/([A-Za-z0-9]+)"),
        Regex("/item/([A-Za-z0-9]+)"),
        Regex("/note/([A-Za-z0-9]+)")
    )
    private val UNDEFINED_REGEX = Regex("(?<![A-Za-z0-9_$])undefined(?![A-Za-z0-9_$])")
    private val NEW_SET_REGEX = Regex("new\\s+Set\\(\\s*\\[([^\\]]*)]\\s*\\)")
    private val NEW_MAP_REGEX = Regex("new\\s+Map\\(\\s*\\{([^}]*)\\}\\s*\\)")

    fun parse(input: String): ParsedContent {
        var link = input.trim()
        if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) {
            link = "https://$link"
        }
        var host = link.toHttpUrlOrNull()?.host?.lowercase() ?: ""
        // Upstream normalises the old xhs.com short domain to xhslink.com.
        if (host == "xhs.com" || host.endsWith(".xhs.com")) {
            val parsed = link.toHttpUrlOrNull()!!
            link = parsed.newBuilder().host("xhslink.com").build().toString()
            host = "xhslink.com"
        }

        val mobileHeaders = baseHeaders + ("User-Agent" to UA_MOBILE)
        var pageUrl = link
        var id = extractId(link)
        var preferMobile = false
        if (host != "www.xiaohongshu.com" || id == null) {
            // Short share links: a mobile UA follows redirects straight to the
            // mobile note page (no desktop login bounce) in 1-2 hops.
            try {
                val mobileResolved = Http.resolveFinalUrl(link, mobileHeaders)
                val mobileId = extractId(mobileResolved)
                if (mobileId != null) {
                    pageUrl = mobileResolved
                    id = mobileId
                    preferMobile = true
                }
            } catch (_: ParseException) {
            }
            if (id == null) {
                // Legacy fallback: desktop redirect or its /login?redirectPath=…
                var resolved = Http.resolveFinalUrl(link, baseHeaders)
                var resolvedId = extractId(resolved)
                if (resolvedId == null) {
                    recoverOriginalUrl(resolved)?.let { recovered ->
                        resolved = recovered
                        resolvedId = extractId(recovered)
                    }
                }
                if (resolvedId == null) {
                    resolved = Http.resolveFinalUrl(link, mobileHeaders)
                    resolvedId = extractId(resolved)
                }
                if (resolvedId != null) {
                    pageUrl = resolved
                    id = resolvedId
                } else {
                    id = extractId(link)
                }
            }
        }
        if (id == null) {
            throw ParseException("链接格式错误，无法提取小红书笔记 ID，请确认分享的是单篇笔记")
        }

        var html = Http.getString(pageUrl, if (preferMobile) mobileHeaders else baseHeaders)
        var note = extractNote(html, id)
        if (note == null) {
            html = Http.getString(pageUrl, if (preferMobile) baseHeaders else mobileHeaders)
            note = extractNote(html, id)
        }
        if (note == null) {
            val token = Regex("\"xsec_token\"\\s*:\\s*\"([^\"]+)\"").find(html)?.groupValues?.get(1)
                ?: Regex("[?&]xsec_token=([^&#]+)").find(pageUrl)?.groupValues?.get(1)
            if (!token.isNullOrBlank()) {
                val apiUrl = "https://www.xiaohongshu.com/discovery/item/$id" +
                    "?app_platform=android&ignoreEngage=true&app_version=8.69.5" +
                    "&share_from_user_hidden=true&xsec_source=app_share&type=video" +
                    "&xsec_token=$token"
                val alt = try {
                    Http.getString(apiUrl, baseHeaders)
                } catch (_: ParseException) {
                    null
                }
                if (alt != null) note = extractNote(alt, id)
            }
        }
        if (note == null) {
            throw ParseException("未找到笔记内容，可能已删除、设为私密或触发了平台验证")
        }
        return formatNote(note, id)
    }

    /**
     * A desktop share-link hop may end at
     * https://www.xiaohongshu.com/login?redirectPath=<encoded note URL>.
     * Pull the note URL back out so the note id and xsec_token are not lost.
     */
    internal fun recoverOriginalUrl(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        var target = parsed.queryParameter("redirectPath") ?: return null
        if (!target.startsWith("http://") && !target.startsWith("https://")) {
            target = try {
                java.net.URLDecoder.decode(target, "UTF-8")
            } catch (_: Exception) {
                target
            }
        }
        if (target.startsWith("http://www.xiaohongshu.com")) {
            target = "https://" + target.substring(7)
        }
        return target.takeIf { extractId(it) != null }
    }

    private fun extractId(url: String): String? {
        for (pattern in ID_PATTERNS) {
            val value = pattern.find(url)?.groupValues?.get(1)
            if (!value.isNullOrBlank()) return value
        }
        return null
    }

    /** Make the page state strict JSON (undefined / new Set / new Map). */
    internal fun sanitizeState(raw: String): String {
        var s = UNDEFINED_REGEX.replace(raw, "null")
        s = NEW_SET_REGEX.replace(s) { "[" + it.groupValues[1] + "]" }
        s = NEW_MAP_REGEX.replace(s) { "{" + it.groupValues[1] + "}" }
        return s
    }

    private fun extractNote(html: String, id: String): JSONObject? {
        val m = STATE_REGEX.find(html) ?: return null
        val state = try {
            JSONObject(sanitizeState(m.groupValues[1]))
        } catch (_: Exception) {
            return null
        }
        val map = state.optJSONObject("note")?.optJSONObject("noteDetailMap")
        var note: JSONObject? = map?.optJSONObject(id)?.optJSONObject("note")
        if (note == null && map != null) {
            val keys = map.keys()
            while (keys.hasNext()) {
                val candidate = map.optJSONObject(keys.next())?.optJSONObject("note")
                if (candidate != null) {
                    note = candidate
                    break
                }
            }
        }
        if (note == null) {
            note = state.optJSONObject("noteData")?.optJSONObject("data")?.optJSONObject("noteData")
        }
        return note
    }

    internal fun formatNote(note: JSONObject, fallbackId: String): ParsedContent {
        val rawType = note.text("type").lowercase()
        val desc = note.text("desc")
        val title = note.text("title").ifBlank { desc.lineSequence().firstOrNull().orEmpty().take(80) }
        val user = note.optJSONObject("user")
        val author = Author(
            name = user?.text("nickname").orEmpty().ifBlank { user?.text("nickName").orEmpty() },
            id = user?.text("userId").orEmpty(),
            avatar = user?.text("avatar").orEmpty()
        )
        val noteId = note.text("noteId").ifBlank { fallbackId }
        val videoNode = note.optJSONObject("video")

        val imageList = (note.optJSONArray("imageList") ?: note.optJSONArray("image_list")).objects()
        val images = mutableListOf<String>()
        val imagePreviews = mutableListOf<String>()
        val imageFullPreviews = mutableListOf<String>()
        val imageExtensions = mutableListOf<String>()
        val imageWidths = mutableListOf<Int>()
        val imageHeights = mutableListOf<Int>()
        val livePhotos = mutableListOf<LiveItem>()
        val liveOriginalFlags = mutableListOf<Boolean>()
        for (img in imageList) {
            val picked = pickImage(img) ?: continue
            val imgUrl = picked.url
            images.add(imgUrl)
            imagePreviews.add(picked.preview)
            imageFullPreviews.add(picked.fullPreview)
            imageExtensions.add(picked.ext)
            imageWidths.add(img.optInt("width", 0))
            imageHeights.add(img.optInt("height", 0))
            // A video note's imageList is only its cover. Streams on that cover
            // must not turn a normal video into a live-photo result.
            if (rawType != "video") {
                val live = pickLiveVideo(img)
                if (live != null) {
                    livePhotos.add(LiveItem(image = imgUrl, video = live.url))
                    liveOriginalFlags.add(live.isOriginal)
                }
            }
        }

        var videoUrl: String? = null
        val videoOptions = mutableListOf<VideoOption>()
        var videoSize = 0L
        var duration = 0.0
        var videoQuality = ""
        var videoIsOriginal = false
        if (rawType == "video") {
            val mediaV2 = videoNode?.optString("mediaV2").orEmpty().takeIf { it.isNotBlank() }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
            // The page exposes two stream maps (media.stream and mediaV2.stream).
            // One may contain a codec/tier the other lacks, so collect both and
            // let the ranking/dedupe step collapse the overlapping signed URLs.
            val rawStreamItems = collectRawStreamItems(videoNode?.optJSONObject("media")?.optJSONObject("stream")) +
                collectRawStreamItems(mediaV2?.optJSONObject("stream"))
            val streamCandidates = collectStreamCandidates(rawStreamItems)
            duration = videoNode?.optJSONObject("capa")?.numeric("duration", 0.0) ?: 0.0
            if (duration <= 0.0) {
                duration = videoNode?.optJSONObject("media")?.optJSONObject("video")?.numeric("duration", 0.0) ?: 0.0
            }
            // The page's stream list is often capped at 720p. The raw upload
            // (usually 4K/8K) is addressable through consumer.originVideoKey.
            val originKey = videoNode?.optJSONObject("consumer")?.text("originVideoKey")
                .orEmpty().trim()
                .ifBlank { videoNode?.text("originVideoKey").orEmpty().trim() }
            val originUrl = xhsOriginVideoUrl(originKey)
            if (originUrl != null) {
                val probedSize = Http.probeContentLength(
                    originUrl,
                    mapOf("User-Agent" to UA_DESKTOP, "Referer" to "https://www.xiaohongshu.com/")
                )
                val v2Video = mediaV2?.optJSONObject("video")
                val m1Video = videoNode?.optJSONObject("media")?.optJSONObject("video")
                val originWidth = v2Video?.optInt("width", 0)?.takeIf { it > 0 }
                    ?: m1Video?.optInt("width", 0) ?: 0
                val originHeight = v2Video?.optInt("height", 0)?.takeIf { it > 0 }
                    ?: m1Video?.optInt("height", 0) ?: 0
                videoOptions += VideoOption(
                    url = originUrl,
                    label = resolutionOptionLabel(originWidth, originHeight),
                    width = originWidth,
                    height = originHeight,
                    size = probedSize,
                    bitrate = if (duration > 0.0 && probedSize > 0) (probedSize * 8.0 / duration).toLong() else 0L,
                    isOriginal = true,
                    source = "小红书笔记"
                )
            }
            for (candidate in streamCandidates) {
                videoOptions += VideoOption(
                    url = candidate.url,
                    label = resolutionOptionLabel(candidate.width, candidate.height),
                    width = candidate.width,
                    height = candidate.height,
                    size = candidate.size,
                    bitrate = candidate.bitrate,
                    codec = candidate.codec,
                    watermarked = candidate.watermarked,
                    isOriginal = false,
                    source = "小红书流"
                )
            }
            videoOptions.sortWith(videoOptionOrder)
            val primary = videoOptions.firstOrNull()
            videoUrl = primary?.url
            videoSize = primary?.size ?: 0L
            videoQuality = when {
                primary == null -> ""
                primary.isOriginal -> "original"
                else -> "highest_available"
            }
            videoIsOriginal = primary?.isOriginal == true
        }

        val liveAllOriginal = livePhotos.isNotEmpty() && liveOriginalFlags.all { it }
        val quality: String
        val isOriginal: Boolean
        if (rawType == "video") {
            quality = videoQuality
            isOriginal = videoIsOriginal
        } else {
            quality = when {
                livePhotos.isEmpty() -> ""
                liveAllOriginal -> "original"
                else -> "highest_available"
            }
            isOriginal = liveAllOriginal
        }
        val type = when {
            rawType == "video" -> ContentType.VIDEO
            livePhotos.isNotEmpty() -> ContentType.LIVE
            else -> ContentType.IMAGE
        }
        if (type == ContentType.VIDEO && videoUrl.isNullOrBlank()) {
            throw ParseException("未找到该笔记的视频地址，可能需要登录验证或作品已失效")
        }
        if (type != ContentType.VIDEO && images.isEmpty()) {
            throw ParseException("未找到该笔记的图片地址，作品可能已失效")
        }

        var cover = imagePreviews.firstOrNull() ?: images.firstOrNull().orEmpty()
        if (cover.isBlank()) {
            val thumb = videoNode?.optJSONObject("image")?.text("thumbnailFileid").orEmpty()
            if (thumb.isNotBlank()) {
                cover = "https://sns-img-hw.xhscdn.com/$thumb?imageView2/2/w/720/format/jpg"
            }
        }
        if (cover.isBlank()) {
            val coverNode = note.optJSONObject("cover")
            cover = coverNode?.text("url").orEmpty()
            if (cover.isBlank()) {
                val fileId = coverNode?.text("fileId").orEmpty()
                if (fileId.isNotBlank()) cover = "https://sns-img-hw.xhscdn.com/$fileId?imageView2/2/w/0/format/jpg"
            }
        }

        return ParsedContent(
            platform = Platform.XHS,
            type = type,
            title = title,
            desc = desc,
            author = author,
            cover = cover,
            videoUrl = videoUrl,
            videoBackups = emptyList(),
            videoOptions = videoOptions,
            videoSize = videoSize,
            quality = quality,
            duration = duration,
            images = images,
            imagePreviews = imagePreviews,
            imageFullPreviews = imageFullPreviews,
            imageExtensions = imageExtensions,
            imageWidths = imageWidths,
            imageHeights = imageHeights,
            livePhotos = livePhotos,
            id = noteId,
            engine = "内置直连",
            isOriginal = isOriginal
        )
    }

    private fun streamUrl(item: JSONObject): String =
        item.text("masterUrl").ifBlank { item.text("master_url") }.ifBlank { item.text("url") }

    private data class LivePick(val url: String, val isOriginal: Boolean)

    private fun pickLiveVideo(item: JSONObject): LivePick? {
        findOriginKey(item)?.let(::xhsOriginVideoUrl)?.let { return LivePick(it, isOriginal = true) }

        val candidates = mutableListOf<MediaStreamCandidate>()
        fun collect(node: JSONObject?) {
            if (node == null) return
            val stream = node.optJSONObject("stream") ?: node.optJSONObject("media")?.optJSONObject("stream")
            candidates += collectStreamCandidates(collectRawStreamItems(stream))
        }
        collect(item)
        collect(item.optJSONObject("livePhoto"))
        val best = rankStreamCandidates(candidates).firstOrNull() ?: return null
        return LivePick(best.url, isOriginal = false)
    }

    /** The live-video original key may sit on imageList[i], livePhoto, or a stream item. */
    private fun findOriginKey(node: Any?, depth: Int = 0): String? {
        if (depth > 6) return null
        return when (node) {
            is JSONObject -> {
                val direct = node.optString("originVideoKey").ifBlank {
                    node.optString("origin_video_key")
                }
                if (direct.isNotBlank()) {
                    direct
                } else {
                    var result: String? = null
                    val keys = node.keys()
                    while (keys.hasNext() && result == null) {
                        val key = keys.next()
                        if (key != "originVideoKey" && key != "origin_video_key") {
                            result = findOriginKey(node.opt(key), depth + 1)
                        }
                    }
                    result
                }
            }

            is org.json.JSONArray -> {
                var result: String? = null
                for (index in 0 until node.length()) {
                    result = findOriginKey(node.opt(index), depth + 1)
                    if (result != null) break
                }
                result
            }

            else -> null
        }
    }

    private fun collectRawStreamItems(stream: JSONObject?): List<RawStreamEntry> {
        if (stream == null) return emptyList()
        val out = mutableListOf<RawStreamEntry>()
        val keys = stream.keys()
        while (keys.hasNext()) {
            val codec = keys.next()
            val array = stream.optJSONArray(codec) ?: continue
            for (index in 0 until array.length()) {
                array.optJSONObject(index)?.let { out.add(RawStreamEntry(codec, it)) }
            }
        }
        return out
    }

    private fun collectStreamCandidates(rawItems: List<RawStreamEntry>): List<MediaStreamCandidate> {
        val candidates = rawItems.mapNotNull { (codecName, item) ->
            val url = streamUrl(item)
            if (url.isBlank()) return@mapNotNull null
            val bitrate = item.numeric(
                "avgBitrate",
                item.numeric(
                    "avg_bitrate",
                    item.numeric("videoBitrate", item.numeric("video_bitrate", 0.0))
                )
            ).toLong()
            val streamType = item.optInt("streamType", item.optInt("stream_type", 0))
            val streamDesc = item.text("streamDesc").ifBlank { item.text("stream_desc") }.uppercase()
            val watermarked = streamType == 259 || streamType == 309 ||
                streamDesc.contains("LIVE_PHOTO") || streamDesc.contains("LIVEPHOTO") ||
                item.optBoolean("hasWatermark", item.optBoolean("has_watermark", false))
            val codec = item.text("videoCodec").ifBlank { item.text("video_codec") }.ifBlank { codecName }
            MediaStreamCandidate(
                url = url,
                width = item.optInt("width", 0),
                height = item.optInt("height", 0),
                bitrate = bitrate,
                size = item.optLong("size", 0L),
                codec = codec,
                watermarked = watermarked
            )
        }
        return rankStreamCandidates(candidates)
            .distinctBy { candidate ->
                "${candidate.width}x${candidate.height}:${candidate.size}:" +
                    "${canonicalCodecName(candidate.codec)}:${candidate.bitrate}"
            }
    }

    private data class XhsImage(
        val url: String,
        val ext: String,
        val preview: String,
        val fullPreview: String
    )

    private fun pickImage(img: JSONObject): XhsImage? {
        val fileId = img.text("fileId").ifBlank { img.text("file_id") }
        if (fileId.isNotBlank()) {
            // No query: imageView2/.../format/jpg makes the CDN transcode the
            // upload to a small JPG. The bare fileId URL returns the original
            // bytes (e.g. a 5.7 MB PNG for a 2160x3840 wallpaper).
            val raw = "https://sns-img-hw.xhscdn.com/$fileId"
            val headers = mapOf(
                "User-Agent" to UA_DESKTOP,
                "Referer" to "https://www.xiaohongshu.com/"
            )
            val ext = Http.probeImageExtension(raw, headers) ?: "jpg"
            val preview = "$raw?imageView2/2/w/720/format/jpg"
            val fullPreview = "$raw?imageView2/2/w/1440/format/jpg"
            return XhsImage(raw, ext, preview, fullPreview)
        }
        var direct = img.text("urlDefault").ifBlank { img.text("url") }.ifBlank { img.text("urlPre") }
        if (direct.isBlank()) {
            val info = img.optJSONArray("infoList")?.objects().orEmpty()
            direct = info.firstOrNull { it.text("imageScene") == "WB_DFT" }?.text("url").orEmpty()
            if (direct.isBlank()) direct = info.lastOrNull()?.text("url").orEmpty()
        }
        if (direct.isBlank()) return null
        val normalized = if (direct.startsWith("http://")) "https://" + direct.substring(7) else direct
        return XhsImage(normalized, imageExtension(normalized), normalized, normalized)
    }
}
