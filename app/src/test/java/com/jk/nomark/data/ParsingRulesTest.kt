package com.jk.nomark.data

import java.net.URLEncoder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ParsingRulesTest {
    @Test
    fun extractsLinkFromDouyinShareText() {
        val text = "7.79 复制打开抖音，看看【某人的作品】 https://v.douyin.com/AbCd123/ 看看这个"
        assertEquals("https://v.douyin.com/AbCd123/", LinkParser.extractLink(text))
        assertEquals(Platform.DOUYIN, LinkParser.detectPlatform(text))
    }

    @Test
    fun extractsLinkWithoutScheme() {
        val text = "xhslink.com/a/AbCdEf123 复制本条信息，打开小红书"
        assertEquals("https://xhslink.com/a/AbCdEf123", LinkParser.extractLink(text))
        assertEquals(Platform.XHS, LinkParser.detectPlatform(text))
    }

    @Test
    fun rejectsUnsupportedHost() {
        assertNull(LinkParser.extractLink("https://example.com/video/123"))
        assertNull(LinkParser.detectPlatform("https://example.com/video/123"))
        assertEquals(Platform.XHS, LinkParser.detectPlatform("https://www.xiaohongshu.com/explore/abc"))
    }

    @Test
    fun sanitisesStateJavascriptExpressions() {
        val raw = "{\"pendingNoteIds\":new Set([]),\"x\":undefined,\"map\":new Map({\"a\":1})}"
        assertEquals(
            "{\"pendingNoteIds\":[],\"x\":null,\"map\":{\"a\":1}}",
            XhsParser.sanitizeState(raw)
        )
    }

    @Test
    fun recoversNoteUrlFromLoginRedirect() {
        val target = "http://www.xiaohongshu.com/discovery/item/6ac2b2a5000000001c01c76c" +
            "?app_platform=android&xsec_token=abc%3D&track_code=3Bu5b9P51Jw"
        val login = "https://www.xiaohongshu.com/login?redirectPath=" +
            URLEncoder.encode(target, "UTF-8")
        val recovered = XhsParser.recoverOriginalUrl(login)
        assertTrue(recovered != null)
        assertTrue(recovered!!.startsWith("https://www.xiaohongshu.com/discovery/item/6ac2b2a5000000001c01c76c"))
        assertTrue(recovered.contains("xsec_token=abc%3D"))
        assertNull(XhsParser.recoverOriginalUrl("https://www.xiaohongshu.com/explore/abc"))
    }

    @Test
    fun usesDefaultDownloadDirectoryWhenNoCustomDirectoryIsSet() {
        assertEquals("Download/JK无水印", DownloadStorage.displayName(null, null))
        assertEquals("Download/JK无水印", DownloadStorage.displayName("", "旧目录"))
        assertEquals("我的目录", DownloadStorage.displayName("content://custom/tree", "我的目录"))
        assertTrue(DownloadStorage.isDefault(null))
        assertTrue(DownloadStorage.isDefault(""))
        assertTrue(!DownloadStorage.isDefault("content://custom/tree"))
    }

    @Test
    fun sanitisesFileNamesAndKeepsExtensions() {
        assertEquals("a b c", sanitizeBaseName("a/b:c"))
        assertEquals("jpg", imageExtension("https://x.com/a/b.jpg?x=1"))
        assertEquals("webp", imageExtension("https://x.com/a/b.webp"))
        assertEquals("jpg", imageExtension("https://x.com/a/b"))
        assertTrue(sanitizeBaseName("a".repeat(100)).length <= 40)
    }

    @Test
    fun buildsVideoAndImageTasks() {
        val video = ParsedContent(
            platform = Platform.DOUYIN,
            type = ContentType.VIDEO,
            title = "标题",
            desc = "",
            author = Author(),
            cover = "",
            videoUrl = "https://cdn.example/v.mp4",
            videoBackups = listOf("https://cdn.example/v.mp4", "https://cdn.example/b.mp4"),
            id = "7706732036270132480"
        )
        val vt = buildDownloadTasks(video)
        assertEquals(1, vt.size)
        assertEquals("标题_132480.mp4", vt[0].name)
        assertEquals(2, vt[0].urls.size)

        val images = ParsedContent(
            platform = Platform.XHS,
            type = ContentType.IMAGE,
            title = "图集",
            desc = "",
            author = Author(),
            cover = "",
            images = listOf("https://cdn.example/a.jpg", "https://cdn.example/b.webp"),
            id = "6af3dfcc0000000023011976"
        )
        val it = buildDownloadTasks(images)
        assertEquals(listOf("图集_011976_01.jpg", "图集_011976_02.webp"), it.map { task -> task.name })
        assertEquals("image/webp", it[1].mimeType)
    }

    @Test
    fun unknownOnlineQualityIsNeverLabeledAsOriginal() {
        val unknown = ParsedContent(
            platform = Platform.XHS,
            type = ContentType.VIDEO,
            title = "t",
            desc = "",
            author = Author(),
            cover = "",
            quality = ""
        )
        assertEquals("画质未标注", unknown.qualityLabel)
        assertEquals("最高可用画质", unknown.copy(quality = "original").qualityLabel)
        assertEquals("最高可用画质", unknown.copy(quality = "highest_available").qualityLabel)
        assertEquals("最高可用画质", unknown.copy(quality = "highest_available", isOriginal = true).qualityLabel)
    }

    @Test
    fun originalVideoNeverFallsBackToLowerQualityBackup() {
        val original = ParsedContent(
            platform = Platform.XHS,
            type = ContentType.VIDEO,
            title = "视频",
            desc = "",
            author = Author(),
            cover = "",
            videoUrl = "https://cdn.example/original.mp4",
            videoBackups = listOf("https://cdn.example/720p.mp4"),
            quality = "original",
            isOriginal = true
        )
        val originalTask = buildDownloadTasks(original).single()
        assertEquals(listOf("https://cdn.example/original.mp4"), originalTask.urls)

        val fallback = original.copy(quality = "highest_available", isOriginal = false)
        val fallbackTask = buildDownloadTasks(fallback).single()
        assertEquals(
            listOf("https://cdn.example/original.mp4", "https://cdn.example/720p.mp4"),
            fallbackTask.urls
        )
    }

    @Test
    fun liveRankingKeepsWatermarkedPreviewLast() {
        val ranked = rankStreamCandidates(
            listOf(
                MediaStreamCandidate(
                    url = "https://cdn.example/wm.mp4",
                    width = 2160,
                    height = 3840,
                    bitrate = 9_000_000,
                    size = 99_000_000,
                    watermarked = true
                ),
                MediaStreamCandidate(
                    url = "https://cdn.example/low.mp4",
                    width = 720,
                    height = 1280,
                    bitrate = 1_500_000
                ),
                MediaStreamCandidate(
                    url = "https://cdn.example/best-clean.mp4",
                    width = 1080,
                    height = 1920,
                    bitrate = 4_000_000
                ),
                MediaStreamCandidate(
                    url = "https://cdn.example/low.mp4",
                    width = 720,
                    height = 1280,
                    bitrate = 1_500_000
                )
            )
        )
        assertEquals(
            listOf(
                "https://cdn.example/best-clean.mp4",
                "https://cdn.example/low.mp4",
                "https://cdn.example/wm.mp4"
            ),
            ranked.map { it.url }
        )
    }

    @Test
    fun selectedVideoOptionCarriesSizeChecksumAndNoOtherTier() {
        val original = VideoOption(
            url = "https://cdn.example/original.mp4",
            label = "4320p",
            width = 4320,
            height = 7680,
            size = 114_483_896L,
            bitrate = 101_763_464L,
            md5 = "15e370b2c3355916df935da31e1c4942",
            isOriginal = true
        )
        val lower = VideoOption(
            url = "https://cdn.example/720p.mp4",
            label = "720p",
            width = 720,
            height = 1280,
            size = 2_470_846L,
            bitrate = 2_091_500L,
            codec = "h265",
            watermarked = true
        )
        val content = ParsedContent(
            platform = Platform.XHS,
            type = ContentType.VIDEO,
            title = "多档",
            desc = "",
            author = Author(),
            cover = "",
            videoUrl = original.url,
            videoBackups = listOf(lower.url),
            videoOptions = listOf(original, lower),
            videoSize = original.size,
            quality = "original",
            isOriginal = true
        )
        val originalTask = buildDownloadTasks(content, original).single()
        assertEquals(listOf(original.url), originalTask.urls)
        assertEquals(original.md5, originalTask.md5)

        val lowerTask = buildDownloadTasks(content, lower).single()
        assertEquals(listOf(lower.url), lowerTask.urls)
        assertEquals("720p · 带水印", lower.displayLabel)
        assertEquals("720 × 1280", lower.resolutionLabel)
        assertEquals("H.265", lower.codecLabel)
        assertEquals("4320 × 7680", original.resolutionLabel)
    }

    @Test
    fun buildsOriginalVideoUrlOnlyFromSuppliedKey() {
        assertEquals(
            "https://sns-video-bd.xhscdn.com/spectrum/abc",
            xhsOriginVideoUrl("/spectrum/abc")
        )
        assertEquals("http://cdn.example/original.mp4", xhsOriginVideoUrl("http://cdn.example/original.mp4"))
        assertNull(xhsOriginVideoUrl("   "))
    }

    @Test
    fun normalisesCodecNamesAndKeepsSourceProvenance() {
        assertEquals("h264", canonicalCodecName("avc1"))
        assertEquals("h265", canonicalCodecName("hevc"))
        assertEquals("h265", canonicalCodecName("bytevc1"))
        assertEquals("av1", canonicalCodecName("av01"))
        val option = VideoOption(
            url = "https://cdn.example/v.mp4",
            label = "720p",
            codec = "hevc",
            watermarked = true,
            source = "抖音带水印"
        )
        assertEquals("H.265", option.codecLabel)
        assertEquals("720p · 带水印", option.displayLabel)
        assertEquals("抖音带水印", option.source)
    }

    @Test
    fun imageExtensionOverrideUsesOriginalTypeAndKeepsOrder() {
        val content = ParsedContent(
            platform = Platform.XHS,
            type = ContentType.IMAGE,
            title = "4K壁纸",
            desc = "",
            author = Author(),
            cover = "",
            images = listOf(
                "https://sns-img-hw.xhscdn.com/spectrum/abc",
                "https://sns-img-hw.xhscdn.com/def"
            ),
            imagePreviews = listOf(
                "https://sns-img-hw.xhscdn.com/spectrum/abc?imageView2/2/w/720/format/jpg",
                "https://sns-img-hw.xhscdn.com/def?imageView2/2/w/720/format/jpg"
            ),
            imageExtensions = listOf("png", "jpg"),
            id = "6960de92000000001a02d9e8"
        )
        val tasks = buildDownloadTasks(content)
        assertEquals(2, tasks.size)
        assertEquals("4K壁纸_02d9e8_01.png", tasks[0].name)
        assertEquals("image/png", tasks[0].mimeType)
        assertEquals("https://sns-img-hw.xhscdn.com/spectrum/abc", tasks[0].urls.single())
        assertEquals("4K壁纸_02d9e8_02.jpg", tasks[1].name)
        assertEquals("image/jpeg", tasks[1].mimeType)
    }

    @Test
    fun videoOptionsSortByResolutionThenSizeAndHideLegacyOriginalLabels() {
        val low = VideoOption(
            url = "https://cdn.example/720.mp4",
            label = "720p",
            width = 720,
            height = 1280,
            size = 3_325_518L
        )
        val highSmall = VideoOption(
            url = "https://cdn.example/1080-small.mp4",
            label = "原画",
            width = 1080,
            height = 1920,
            size = 3_325_518L
        )
        val highLarge = VideoOption(
            url = "https://cdn.example/1080-large.mp4",
            label = "原画",
            width = 1080,
            height = 1920,
            size = 3_994_240L
        )
        val sorted = listOf(low, highSmall, highLarge).sortedWith(videoOptionOrder)
        assertEquals(
            listOf("https://cdn.example/1080-large.mp4", "https://cdn.example/1080-small.mp4", "https://cdn.example/720.mp4"),
            sorted.map { it.url }
        )
        assertEquals("1080p", highLarge.displayLabel)
        assertEquals("1080p", highSmall.displayLabel)
        assertTrue(sorted.none { it.displayLabel.contains("原画") || it.displayLabel.contains("原图") })
    }
}
