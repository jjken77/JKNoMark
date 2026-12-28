package com.jk.nomark.data

import java.net.URLEncoder
import kotlin.math.roundToInt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.runBlocking
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import org.json.JSONObject

/**
 * Built-in Douyin parser, ported from the upstream short_videos PHP parser:
 *  1. resolve short links to an aweme_id
 *  2. GET api.amemv.com/aweme/v1/aweme/detail/ without cookies/signatures
 *  3. pick the highest bitrate play address, then resolve the 302 "original"
 *     address from aweme.snssdk.com/aweme/v1/play/
 */
object DouyinParser {
    private const val DETAIL_ENDPOINT = "https://api.amemv.com/aweme/v1/aweme/detail/"
    private const val PLAY_ENDPOINT = "https://aweme.snssdk.com/aweme/v1/play/"
    private const val UA_MOBILE =
        "Mozilla/5.0 (Linux; Android 13; 2210132C Build/TKQ1.220829.002) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Mobile Safari/537.36"
    private const val UA_DESKTOP =
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36"
    private val AWEME_ID = Regex("^[1-9][0-9]{15,19}$")
    private const val SHORT_LINK_TIMEOUT_SECONDS = 4
    private const val SHORT_LINK_FALLBACK_TIMEOUT_SECONDS = 6
    private const val DETAIL_TIMEOUT_SECONDS = 6
    private const val REDIRECT_TIMEOUT_SECONDS = 3

    fun parse(input: String): ParsedContent {
        var link = input.trim()
        if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) {
            link = "https://$link"
        }
        var host = link.toHttpUrlOrNull()?.host?.lowercase() ?: ""
        if (host == "v.douyin.com" || !host.contains("douyin") || extractAwemeId(link) == null) {
            val headers = mapOf("User-Agent" to UA_DESKTOP, "Accept-Language" to "zh-CN,zh;q=0.9")
            // Read only the first redirect: its Location already carries the
            // aweme id. Waiting for the final share page caused occasional
            // 35-70 s TLS/response stalls.
            val firstHop = Http.followLocation(
                link,
                max = 1,
                headers = headers,
                timeoutSeconds = SHORT_LINK_TIMEOUT_SECONDS
            )
            link = if (firstHop != null && extractAwemeId(firstHop) != null) {
                firstHop
            } else {
                Http.resolveFinalUrl(link, headers, timeoutSeconds = SHORT_LINK_FALLBACK_TIMEOUT_SECONDS)
            }
        }
        val id = extractAwemeId(link)
            ?: throw ParseException("链接格式错误，无法提取抖音作品 ID")
        if (!AWEME_ID.matches(id)) {
            throw ParseException("这不是一条有效的抖音单个作品链接")
        }
        val details = fetchDetails(id)
        return formatData(details.primary, id, details.qualityDetail)
    }

    private data class DouyinDetails(
        val primary: JSONObject,
        /** aid=6383 normally returns the full 10+ tier bit_rate list. */
        val qualityDetail: JSONObject?
    )

    private fun fetchDetails(id: String): DouyinDetails {
        var lastError = "未获取到作品详情，作品可能已删除、设为私密或暂时受限"
        val primary = requestDetail(id, "392139") { lastError = it }
        if (primary != null) {
            val hasImages = (primary.optJSONArray("images")?.length() ?: 0) > 0 ||
                (primary.optJSONArray("image_list")?.length() ?: 0) > 0
            if (!hasImages && hasVideoInfo(primary)) {
                // Keep 392139 as the main detail (statistics/title) but also ask
                // 6383 for its complete bit_rate ladder. Failure is non-fatal.
                val qualityDetail = requestDetail(id, "6383") { }
                return DouyinDetails(primary, qualityDetail)
            }
        }
        val fallback = requestDetail(id, "6383") { lastError = it }
        val chosen = fallback ?: primary ?: throw ParseException(lastError)
        return DouyinDetails(chosen, if (primary != null && primary !== chosen) primary else null)
    }

    private fun requestDetail(id: String, aid: String, onError: (String) -> Unit): JSONObject? {
        val url = DETAIL_ENDPOINT + "?" +
            "aweme_id=$id&aid=$aid&device_platform=web&version_code=190500&version_name=19.5.0"
        val raw = try {
            Http.getString(
                url,
                mapOf("User-Agent" to UA_MOBILE, "Accept" to "application/json, text/plain, */*"),
                timeoutSeconds = DETAIL_TIMEOUT_SECONDS
            )
        } catch (e: ParseException) {
            onError(e.message ?: "详情请求失败")
            return null
        }
        val json = try {
            JSONObject(raw)
        } catch (_: Exception) {
            onError("详情接口返回了无法解析的内容")
            return null
        }
        val code = json.optInt("status_code", -1)
        if (code != 0) {
            onError("详情接口返回错误（status_code=$code）")
            return null
        }
        val detail = json.optJSONObject("aweme_detail")
        if (detail == null) {
            val reason = json.optJSONObject("filter_detail")?.text("filter_reason") ?: ""
            onError(
                when {
                    reason == "core_dep" -> "作品当前不可用（平台限制）"
                    reason.isNotBlank() -> "作品当前不可用（$reason）"
                    else -> "作品不存在、已删除或已设为私密"
                }
            )
            return null
        }
        if (detail.text("aweme_id") != id) {
            onError("详情接口返回的作品 ID 不匹配")
            return null
        }
        return detail
    }

    private fun hasVideoInfo(detail: JSONObject): Boolean {
        val video = detail.optJSONObject("video") ?: return false
        return video.optJSONObject("play_addr") != null ||
            video.optJSONArray("bit_rate") != null ||
            video.optJSONArray("bitRateList") != null ||
            video.optJSONObject("play_addr_h264") != null
    }

    private fun extractAwemeId(url: String): String? {
        val parsed = url.toHttpUrlOrNull() ?: return null
        for (key in listOf("vid", "id", "modal_id", "v", "s", "pid")) {
            val value = parsed.queryParameter(key)
            if (!value.isNullOrBlank() && value.all { it.isDigit() }) {
                return value
            }
        }
        val segments = parsed.pathSegments.filter { it.isNotBlank() }
        var last = segments.lastOrNull() ?: return null
        if (last.endsWith(".html")) last = last.dropLast(5)
        return last.ifBlank { null }
    }

    private fun formatData(
        detail: JSONObject,
        fallbackId: String,
        qualityDetail: JSONObject? = null
    ): ParsedContent {
        val title = detail.text("desc")
        val authorNode = detail.optJSONObject("author")
        val author = Author(
            name = authorNode?.text("nickname").orEmpty(),
            id = authorNode?.text("uid").orEmpty(),
            avatar = authorNode?.optJSONObject("avatar_thumb")?.optJSONArray("url_list")?.strings()?.firstOrNull().orEmpty()
        )
        val videoNode = detail.optJSONObject("video")
        val imageArray = detail.optJSONArray("images") ?: detail.optJSONArray("image_list")
        val images = imageArray.objects()

        val outImages = mutableListOf<String>()
        val outImagePreviews = mutableListOf<String>()
        val outImageFullPreviews = mutableListOf<String>()
        val outImageExtensions = mutableListOf<String>()
        val outImageWidths = mutableListOf<Int>()
        val outImageHeights = mutableListOf<Int>()
        val livePhotos = mutableListOf<LiveItem>()
        val liveOriginalFlags = mutableListOf<Boolean>()

        for (img in images) {
            val imgUrl = pickImageUrl(img) ?: continue
            val httpsImage = toHttps(imgUrl)
            outImages.add(httpsImage)
            val preview = pickImagePreviewUrl(img)?.let(::toHttps) ?: httpsImage
            outImagePreviews.add(preview)
            outImageFullPreviews.add(preview)
            outImageExtensions.add(imageExtension(httpsImage))
            outImageWidths.add(img.optInt("width", 0))
            outImageHeights.add(img.optInt("height", 0))
            val liveVideoNode = img.optJSONObject("video") ?: continue
            val vid = extractVidFromVideoInfo(liveVideoNode)
            val fallback = extractLiveVideoUrl(liveVideoNode)
            var liveUrl = if (!vid.isNullOrBlank()) resolveOriginalVideoUrl(vid) else null
            val liveIsOriginal = !liveUrl.isNullOrBlank()
            if (liveUrl.isNullOrBlank()) liveUrl = fallback
            if (!liveUrl.isNullOrBlank()) {
                liveUrl = ensureVideoMimeUrl(toHttps(liveUrl.replace("playwm", "play")))
                livePhotos.add(LiveItem(image = httpsImage, video = liveUrl))
                liveOriginalFlags.add(liveIsOriginal)
            }
        }

        val cover = pickCover(detail, images, videoNode)
        val id = detail.text("aweme_id").ifBlank { fallbackId }

        if (images.isNotEmpty()) {
            val type = if (livePhotos.isNotEmpty()) ContentType.LIVE else ContentType.IMAGE
            val liveAllOriginal = livePhotos.isNotEmpty() && liveOriginalFlags.all { it }
            return ParsedContent(
                platform = Platform.DOUYIN,
                type = type,
                title = title,
                desc = title,
                author = author,
                cover = cover,
                images = outImages,
                imagePreviews = outImagePreviews,
                imageFullPreviews = outImageFullPreviews,
                imageExtensions = outImageExtensions,
                imageWidths = outImageWidths,
                imageHeights = outImageHeights,
                livePhotos = livePhotos,
                id = id,
                engine = "内置直连",
                quality = if (livePhotos.isEmpty()) "" else if (liveAllOriginal) "original" else "highest_available",
                isOriginal = liveAllOriginal
            )
        }

        val videoNodeSafe = videoNode ?: JSONObject()
        val durationRaw = videoNodeSafe.numeric("duration", 0.0)
        val duration = if (durationRaw >= 1000.0) durationRaw / 1000.0 else durationRaw
        val vid = extractVidFromVideoInfo(videoNodeSafe)
        val originalSource = if (!vid.isNullOrBlank()) resolveOriginalSource(vid) else null
        val resolved = originalSource?.finalUrl
        val videoNodes = listOfNotNull(videoNodeSafe, qualityDetail?.optJSONObject("video"))
        val probeHeaders = mapOf("User-Agent" to UA_DESKTOP, "Referer" to "https://www.douyin.com/")
        val detailOptions = collectDouyinQualityOptions(videoNodes, duration)
        val ratioOptions = if (!vid.isNullOrBlank()) {
            collectPlayRatioOptions(vid, videoNodeSafe, duration, probeHeaders)
        } else {
            emptyList()
        }
        val videoOptions = mutableListOf<VideoOption>()
        if (resolved != null) {
            val originalUrl = ensureVideoMimeUrl(toHttps(resolved))
            var originalSize = Http.probeContentLength(
                originalUrl,
                probeHeaders,
                probe = Http.fastProbeClient
            )
            if (originalSize <= 0) {
                // The signed CDN URL can occasionally reject probing while the
                // play endpoint still resolves to a working size. Try it and
                // both lines before giving up.
                val playCandidates = listOfNotNull(
                    originalSource?.playUrl,
                    vid?.let { buildOriginalPlayUrl(it, 0) },
                    vid?.let { buildOriginalPlayUrl(it, 1) }
                ).distinct()
                for (candidate in playCandidates) {
                    originalSize = Http.probeContentLength(
                        toHttps(candidate),
                        probeHeaders,
                        probe = Http.fastProbeClient
                    )
                    if (originalSize > 0) break
                }
            }
            val hevc = videoNodeSafe.optInt("is_h265", 0) == 1 ||
                videoNodeSafe.optInt("is_bytevc1", 0) == 1
            val codec = if (hevc) "h265" else "h264"
            // ratio=default is not guaranteed to be the top bitrate. When its
            // size matches a known detail tier, use that tier's real dimensions
            // instead of the top-level video width/height.
            val matchedTier = (ratioOptions + detailOptions).firstOrNull {
                !it.watermarked && it.size > 0L && it.size == originalSize &&
                    it.codec.equals(codec, ignoreCase = true)
            }
            val optionWidth = matchedTier?.width ?: videoNodeSafe.optInt("width", 0)
            val optionHeight = matchedTier?.height ?: videoNodeSafe.optInt("height", 0)
            videoOptions += VideoOption(
                url = originalUrl,
                label = resolutionOptionLabel(optionWidth, optionHeight),
                width = optionWidth,
                height = optionHeight,
                size = originalSize,
                bitrate = if (duration > 0.0 && originalSize > 0) (originalSize * 8.0 / duration).toLong() else 0L,
                codec = codec,
                isOriginal = true,
                source = "抖音详情"
            )
        }
        val distinctFallback = (ratioOptions + detailOptions)
            .filter { candidate ->
                videoOptions.none { original ->
                    original.url == candidate.url ||
                        (original.width > 0 && original.width == candidate.width &&
                            original.height == candidate.height &&
                            original.size > 0L && original.size == candidate.size &&
                            original.codec.equals(candidate.codec, ignoreCase = true))
                }
            }
            .distinctBy {
                "${it.width}x${it.height}:${it.size}:${canonicalCodecName(it.codec)}:${it.watermarked}"
            }
        videoOptions += distinctFallback
        if (videoOptions.isEmpty()) {
            val legacy = extractHighestQualityVideo(videoNodeSafe).url
                ?.let { ensureVideoMimeUrl(toHttps(it.replace("playwm", "play"))) }
            if (!legacy.isNullOrBlank()) {
                videoOptions += VideoOption(
                    url = legacy,
                    label = "可用画质",
                    size = 0L,
                    source = "抖音详情"
                )
            }
        }
        videoOptions.sortWith(videoOptionOrder)
        val primary = videoOptions.firstOrNull()
        val main = primary?.url
        val size = primary?.size ?: 0L
        val quality = if (primary?.isOriginal == true) "original" else "highest_available"
        val isOriginal = primary?.isOriginal == true

        return ParsedContent(
            platform = Platform.DOUYIN,
            type = ContentType.VIDEO,
            title = title,
            desc = title,
            author = author,
            cover = cover,
            videoUrl = main,
            videoBackups = emptyList(),
            videoOptions = videoOptions,
            videoSize = size,
            quality = quality,
            duration = duration,
            images = outImages,
            livePhotos = livePhotos,
            id = id,
            engine = "内置直连",
            isOriginal = isOriginal
        )
    }

    private data class VideoPick(
        var url: String? = null,
        val backups: MutableList<String> = mutableListOf(),
        var gearName: String = ""
    )

    /**
     * Build one explicit option per distinct Douyin quality tier. The IDs/sizes
     * shown to the user come from the detail payload, not from a generic label.
     */
    private fun collectDouyinQualityOptions(videos: List<JSONObject>, duration: Double): List<VideoOption> {
        val out = mutableListOf<VideoOption>()
        for (video in videos) {
            val rates = (video.optJSONArray("bit_rate") ?: video.optJSONArray("bitRateList")).objects()
            for (rate in rates) {
                val candidates = collectPlayUrlCandidates(rate)
                if (candidates.isEmpty()) continue
                val raw = candidates.firstOrNull { it.contains("v3-web") }
                    ?: candidates.firstOrNull { it.contains("v26-web") }?.let(::replacePlayHost)
                    ?: candidates.firstOrNull()
                    ?: continue
                val url = ensureVideoMimeUrl(toHttps(raw.replace("playwm", "play")))
                val addr = rate.optJSONObject("play_addr")
                    ?: rate.optJSONArray("playAddr")?.objects()?.firstOrNull()
                val width = addr?.optInt("width", 0) ?: 0
                val height = addr?.optInt("height", 0) ?: 0
                val size = addr?.optLong("data_size", 0L) ?: 0L
                var bitrate = rate.numeric("bit_rate", rate.numeric("bitRate", 0.0)).toLong()
                if (bitrate <= 0L && size > 0L && duration > 0.0) {
                    bitrate = (size * 8.0 / duration).toLong()
                }
                val hevc = rate.optInt("is_h265", 0) == 1 ||
                    rate.optInt("is_bytevc1", 0) == 1 ||
                    rate.optBoolean("is_bytevc1", false) ||
                    addr?.text("url_key").orEmpty().contains("bytevc1", ignoreCase = true)
                out += VideoOption(
                    url = url,
                    label = resolutionOptionLabel(width, height),
                    width = width,
                    height = height,
                    size = size,
                    bitrate = bitrate,
                    codec = if (hevc) "h265" else "h264",
                    source = "抖音详情"
                )
            }
            for (key in listOf("play_addr", "play_addr_h264", "play_addr_265")) {
                val addr = video.optJSONObject(key) ?: continue
                val urls = addr.optJSONArray("url_list")?.strings().orEmpty()
                val raw = urls.firstOrNull { it.contains("v3-web") } ?: urls.firstOrNull() ?: continue
                val url = ensureVideoMimeUrl(toHttps(raw.replace("playwm", "play")))
                val width = addr.optInt("width", 0)
                val height = addr.optInt("height", 0)
                val size = addr.optLong("data_size", 0L)
                val codec = when (key) {
                    "play_addr_265" -> "h265"
                    "play_addr_h264" -> "h264"
                    else -> if (video.optInt("is_h265", 0) == 1 || video.optInt("is_bytevc1", 0) == 1) {
                        "h265"
                    } else "h264"
                }
                out += VideoOption(
                    url = url,
                    label = resolutionOptionLabel(width, height),
                    width = width,
                    height = height,
                    size = size,
                    bitrate = if (size > 0L && duration > 0.0) (size * 8.0 / duration).toLong() else 0L,
                    codec = codec,
                    source = "抖音详情"
                )
            }
            // download_addr is a known watermarked variant. Keep it visible so
            // "all sources" really means all, but mark it clearly and sort it last.
            val download = video.optJSONObject("download_addr")
            if (download != null) {
                val raw = download.optJSONArray("url_list")?.strings()
                    ?.firstOrNull { it.startsWith("http", true) }
                if (!raw.isNullOrBlank()) {
                    val width = download.optInt("width", 0)
                    val height = download.optInt("height", 0)
                    val size = download.optLong("data_size", 0L)
                    val hevc = video.optInt("is_h265", 0) == 1 || video.optInt("is_bytevc1", 0) == 1
                    out += VideoOption(
                        url = ensureVideoMimeUrl(toHttps(raw)),
                        label = resolutionOptionLabel(width, height),
                        width = width,
                        height = height,
                        size = size,
                        bitrate = if (size > 0L && duration > 0.0) (size * 8.0 / duration).toLong() else 0L,
                        codec = if (hevc) "h265" else "h264",
                        watermarked = true,
                        source = "抖音带水印"
                    )
                }
            }
        }
        return out
            .filter { it.url.startsWith("http", true) }
            .distinctBy { it.url }
            .distinctBy {
                "${it.width}x${it.height}:${it.size}:${canonicalCodecName(it.codec)}:${it.watermarked}"
            }
            .sortedWith(
                compareBy<VideoOption> { it.watermarked }
                    .thenByDescending { it.width.toLong() * it.height.toLong() }
                    .thenByDescending { it.bitrate }
                    .thenByDescending { it.size }
            )
    }

    private fun extractHighestQualityVideo(video: JSONObject): VideoPick {
        val result = VideoPick()
        val rateArray = video.optJSONArray("bit_rate") ?: video.optJSONArray("bitRateList")
        val rates = rateArray.objects().sortedByDescending {
            it.numeric("bitRate", it.numeric("bit_rate", 0.0))
        }
        for (rate in rates) {
            val candidates = collectPlayUrlCandidates(rate)
            if (candidates.isEmpty()) continue
            val v3 = candidates.firstOrNull { it.contains("v3-web") }
            val v26 = candidates.firstOrNull { it.contains("v26-web") }
            val best = v3 ?: v26?.let(::replacePlayHost) ?: candidates.firstOrNull() ?: continue
            if (result.url == null) {
                result.url = best
                result.gearName = rate.text("gearName").ifBlank { rate.text("gear_name") }
            }
            for (candidate in candidates) {
                val normalized = if (candidate.contains("v26-web")) replacePlayHost(candidate) else candidate
                if (normalized != result.url && normalized !in result.backups) result.backups.add(normalized)
            }
        }

        if (result.url == null) {
            val uri = video.text("uri").ifBlank { video.optJSONObject("play_addr")?.text("uri").orEmpty() }
            val playApi = video.text("playApi").ifBlank {
                video.optJSONObject("play_addr")?.optJSONArray("url_list")?.strings()?.firstOrNull().orEmpty()
            }
            result.url = when {
                playApi.isNotBlank() -> playApi.replace("playwm", "play")
                uri.isNotBlank() -> buildOriginalPlayUrl(uri, 0)
                else -> null
            }
            val extra = video.optJSONObject("play_addr")?.optJSONArray("url_list")?.strings().orEmpty()
            for (candidate in extra.drop(1)) {
                val converted = candidate.replace("playwm", "play")
                if (converted != result.url && converted !in result.backups) result.backups.add(converted)
            }
        }
        return result
    }

    private fun collectPlayUrlCandidates(rate: JSONObject): List<String> {
        val out = mutableListOf<String>()
        rate.optJSONArray("playAddr")?.objects()?.forEach { item ->
            val src = item.text("src")
            if (src.isNotBlank()) out.add(src)
        }
        if (out.isEmpty()) {
            out.addAll(rate.optJSONObject("play_addr")?.optJSONArray("url_list")?.strings().orEmpty())
        }
        return out
    }

    private fun pickImageUrl(img: JSONObject): String? {
        val candidates = (
            img.optJSONArray("urlList")?.strings().orEmpty() +
                img.optJSONArray("url_list")?.strings().orEmpty()
            ).map(::toHttps)
            .filter { it.startsWith("http", true) }
            .distinct()
        if (candidates.isEmpty()) return null
        return candidates.maxWithOrNull(compareBy<String> { imageUrlRank(it) })
    }

    /** Small CDN preview URL (the first url_list entry is the compressed WebP). */
    private fun pickImagePreviewUrl(img: JSONObject): String? {
        val list = img.optJSONArray("urlList")?.strings().orEmpty() +
            img.optJSONArray("url_list")?.strings().orEmpty()
        return list.map(::toHttps).firstOrNull { it.startsWith("http", true) }
    }

    /**
     * Prefer a real original (~noop) if the API gives one, then PNG, JPEG and
     * finally WebP. q75.jpeg (743 KB) is higher quality than q75.webp (330 KB)
     * for the same Douyin 4K image, even though WebP comes first in url_list.
     */
    private fun imageUrlRank(url: String): Int {
        val path = url.substringBefore('?').lowercase()
        val noop = if (path.contains("noop")) 1000 else 0
        val format = when {
            path.endsWith(".png") -> 400
            path.endsWith(".jpeg") || path.endsWith(".jpg") -> 300
            path.endsWith(".webp") -> 200
            else -> 100
        }
        val quality = Regex("q(\\d+)").find(path)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val water = if (path.contains("water")) -10000 else 0
        return noop + format + quality + water
    }

    private fun extractVidFromVideoInfo(videoInfo: JSONObject): String? {
        videoInfo.optJSONObject("play_addr")?.text("uri")?.takeIf { it.isNotBlank() }?.let { return it }
        videoInfo.optJSONArray("playAddr")?.objects()?.firstOrNull()?.text("uri")
            ?.takeIf { it.isNotBlank() }?.let { return it }
        return videoInfo.text("uri").takeIf { it.isNotBlank() }
    }

    private fun extractLiveVideoUrl(videoInfo: JSONObject): String? {
        fun pickFrom(items: List<JSONObject>): String? {
            var v26: String? = null
            for (item in items) {
                val src = item.text("src")
                if (src.isBlank()) continue
                if (src.contains("v3-web")) return src
                if (v26 == null && src.contains("v26-web")) v26 = src
            }
            if (v26 != null) return replacePlayHost(v26)
            return items.map { it.text("src") }.firstOrNull { it.isNotBlank() }
        }

        videoInfo.optJSONArray("playAddr")?.objects()?.let { arr ->
            pickFrom(arr)?.let { return it }
        }
        val list = videoInfo.optJSONObject("play_addr")?.optJSONArray("url_list")?.strings().orEmpty()
        if (list.isNotEmpty()) {
            val v3 = list.firstOrNull { it.contains("v3-web") }
            val v26 = list.firstOrNull { it.contains("v26-web") }
            if (v3 != null) return v3
            if (v26 != null) return replacePlayHost(v26)
            return list.first()
        }
        return videoInfo.text("playApi").takeIf { it.isNotBlank() }
    }

    /**
     * The detail API's bit_rate list can fluctuate (e.g. 11 tiers at one time,
     * 7 at another), while the play ratio still returns the missing tier.
     * Probe real play sizes for each ratio up to the source's short side.
     */
    private fun collectPlayRatioOptions(
        vid: String,
        video: JSONObject,
        duration: Double,
        headers: Map<String, String>
    ): List<VideoOption> {
        val topWidth = video.optInt("width", 0)
        val topHeight = video.optInt("height", 0)
        if (topWidth <= 0 || topHeight <= 0) return emptyList()
        val shortSide = minOf(topWidth, topHeight)
        val hevc = video.optInt("is_h265", 0) == 1 ||
            video.optInt("is_bytevc1", 0) == 1
        val codec = if (hevc) "h265" else "h264"
        val targets = listOf(480, 540, 720, 1080, 1440, 2160).filter { it <= shortSide }
        if (targets.isEmpty()) return emptyList()
        // Probe all ratios concurrently. Serially this could wait 4-6 x (HEAD
        // timeout + Range timeout) and was the main cause of 1-2 minute parses.
        val out = runBlocking {
            targets.map { target ->
                async(Dispatchers.IO) {
                    val url = buildOriginalPlayUrl(vid, 0, "${target}p")
                    val size = Http.probeContentLength(
                        toHttps(url),
                        headers,
                        probe = Http.fastProbeClient
                    )
                    if (size <= 0L) return@async null
                    val width: Int
                    val height: Int
                    if (topWidth <= topHeight) {
                        width = target
                        height = (topHeight.toDouble() * target / topWidth).roundToInt()
                    } else {
                        height = target
                        width = (topWidth.toDouble() * target / topHeight).roundToInt()
                    }
                    VideoOption(
                        url = url,
                        label = resolutionOptionLabel(width, height),
                        width = width,
                        height = height,
                        size = size,
                        bitrate = if (duration > 0.0) (size * 8.0 / duration).toLong() else 0L,
                        codec = codec,
                        source = "抖音详情"
                    )
                }
            }.awaitAll().filterNotNull()
        }
        // Ascending target order: if a low ratio falls back to the same bytes as
        // a higher ratio, the higher target is the actual resolution. associateBy
        // replaces the value while keeping a stable map; sort happens later.
        return out.associateBy { it.size }.values.toList()
    }

    private fun buildOriginalPlayUrl(vid: String, line: Int, ratio: String = "default"): String =
        "$PLAY_ENDPOINT?video_id=${URLEncoder.encode(vid, "UTF-8")}&ratio=$ratio&line=$line"

    /**
     * Resolve the 302 target of the original-play endpoint. A valid redirect is
     * required: returning the play endpoint itself would let a later download
     * take any quality while the result is still falsely labelled original.
     */
    private data class OriginalSource(val finalUrl: String, val playUrl: String)

    private fun resolveOriginalVideoUrl(vid: String): String? = resolveOriginalSource(vid)?.finalUrl

    private fun resolveOriginalSource(vid: String): OriginalSource? {
        for (line in listOf(0, 1)) {
            val fallback = buildOriginalPlayUrl(vid, line)
            val resolved = Http.followLocation(
                fallback,
                max = 3,
                headers = mapOf("User-Agent" to UA_DESKTOP),
                timeoutSeconds = REDIRECT_TIMEOUT_SECONDS
            )
            if (!resolved.isNullOrBlank()) return OriginalSource(resolved, fallback)
        }
        return null
    }

    private fun ensureVideoMimeUrl(url: String): String {
        if (url.isBlank()) return ""
        val parsed = url.toHttpUrlOrNull() ?: return url
        if (parsed.queryParameter("mime_type") != null) return parsed.toString()
        return parsed.newBuilder().addQueryParameter("mime_type", "video_mp4").build().toString()
    }

    private fun replacePlayHost(url: String): String =
        Regex("://([^/]+)").replaceFirst(url, "://v26-luna.douyinvod.com")

    private fun pickCover(detail: JSONObject, images: List<JSONObject>, video: JSONObject?): String {
        if (video != null) {
            video.optJSONObject("originCover")?.optJSONArray("urlList")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
            video.optJSONObject("origin_cover")?.optJSONArray("url_list")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
            video.text("originCover").takeIf { it.startsWith("http") }?.let { return toHttps(it) }
            video.optJSONArray("originCoverUrlList")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
            video.optJSONObject("cover")?.optJSONArray("urlList")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
            video.optJSONObject("cover")?.optJSONArray("url_list")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
            video.text("cover").takeIf { it.startsWith("http") }?.let { return toHttps(it) }
        }
        detail.optJSONObject("cover")?.optJSONArray("url_list")?.strings()?.firstOrNull()
            ?.let { return toHttps(it) }
        if (video != null) {
            video.optJSONObject("dynamicCover")?.optJSONArray("urlList")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
            video.optJSONObject("dynamic_cover")?.optJSONArray("url_list")?.strings()?.firstOrNull()
                ?.let { return toHttps(it) }
        }
        images.firstOrNull()?.let { img ->
            pickImagePreviewUrl(img)?.let { return it }
        }
        return ""
    }

    private fun toHttps(url: String): String =
        if (url.startsWith("http://")) "https://" + url.substring(7) else url
}
