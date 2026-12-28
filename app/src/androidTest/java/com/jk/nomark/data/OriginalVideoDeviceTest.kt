package com.jk.nomark.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Device probes for original-video and explicit-quality selection. The first
 * two cases are offline fixtures; the last two use the phone's network and the
 * two public sample works referenced in README.md.
 */
@RunWith(AndroidJUnit4::class)
class OriginalVideoDeviceTest {
    @Test
    fun liveOriginalKeyWinsOverWatermarkedPreviewStream() {
        val preview = JSONObject()
            .put("masterUrl", "https://cdn.example/preview.mp4")
            .put("width", 2160)
            .put("height", 3840)
            .put("streamType", 259)
            .put("streamDesc", "WEB_LIVEPHOTO_19")
        val image = JSONObject()
            .put("urlDefault", "https://example.com/still.jpg")
            .put("consumer", JSONObject().put("originVideoKey", "/spectrum/live-original"))
            .put("stream", JSONObject().put("h264", JSONArray().put(preview)))
        val note = JSONObject()
            .put("type", "normal")
            .put("noteId", "live-original")
            .put("desc", "live")
            .put("imageList", JSONArray().put(image))

        val result = XhsParser.formatNote(note, "live-original")
        assertEquals(ContentType.LIVE, result.type)
        assertTrue(result.isOriginal)
        assertEquals("original", result.quality)
        assertEquals("最高可用画质", result.qualityLabel)
        assertEquals(
            "https://sns-video-bd.xhscdn.com/spectrum/live-original",
            result.livePhotos.single().video
        )
    }

    @Test
    fun liveWithoutOriginalKeyUsesCleanStreamButIsNotCalledOriginal() {
        val preview = JSONObject()
            .put("masterUrl", "https://cdn.example/watermarked.mp4")
            .put("width", 2160)
            .put("height", 3840)
            .put("videoBitrate", 9_000_000)
            .put("size", 99_000_000)
            .put("streamDesc", "WEB_LIVEPHOTO_19")
        val clean = JSONObject()
            .put("masterUrl", "https://cdn.example/clean.mp4")
            .put("width", 1080)
            .put("height", 1920)
            .put("videoBitrate", 4_000_000)
            .put("size", 8_000_000)
        val image = JSONObject()
            .put("urlDefault", "https://example.com/still.jpg")
            .put("stream", JSONObject().put("h264", JSONArray().put(preview).put(clean)))
        val note = JSONObject()
            .put("type", "normal")
            .put("noteId", "live-fallback")
            .put("desc", "live")
            .put("imageList", JSONArray().put(image))

        val result = XhsParser.formatNote(note, "live-fallback")
        assertEquals(ContentType.LIVE, result.type)
        assertFalse(result.isOriginal)
        assertEquals("highest_available", result.quality)
        assertEquals("最高可用画质", result.qualityLabel)
        assertEquals("https://cdn.example/clean.mp4", result.livePhotos.single().video)
    }

    @Test
    fun xhsOriginVideoKeyWinsAndHasNoLowQualityFallback() {
        val result = XhsParser.parse("https://xhslink.com/o/1NCmcwVcxYi")
        assertEquals(Platform.XHS, result.platform)
        assertEquals("video", result.type.name.lowercase())
        assertTrue(result.isOriginal)
        assertEquals("original", result.quality)
        assertEquals("最高可用画质", result.qualityLabel)
        assertTrue(result.videoUrl.orEmpty().startsWith("https://sns-video-bd.xhscdn.com/"))
        assertEquals(114_483_896L, result.videoSize)
        assertTrue("original result must not carry 720p backups", result.videoBackups.isEmpty())
        val original = result.videoOptions.first()
        assertTrue(original.isOriginal)
        assertEquals("4320p", original.label)
        assertEquals(4320, original.width)
        assertEquals(7680, original.height)
        assertEquals(114_483_896L, original.size)
        assertTrue("page md5 must not be attached as a mandatory download check", original.md5.isEmpty())
        assertEquals("小红书笔记", original.source)
        assertTrue(
            "the detail page's 720p stream must also be an explicit option",
            result.videoOptions.any {
                it.width == 720 && it.height == 1280 &&
                    it.size == 2_470_846L && it.codecLabel == "H.265" &&
                    it.source == "小红书流"
            }
        )
        assertEquals(
            "media.stream and mediaV2.stream duplicates must be collapsed",
            result.videoOptions.size,
            result.videoOptions.map {
                "${it.width}x${it.height}:${it.size}:${canonicalCodecName(it.codec)}:${it.bitrate}"
            }.distinct().size
        )
    }

    @Test
    fun douyinPlayRedirectIsTheOriginalAndHasNoLowQualityFallback() {
        val result = DouyinParser.parse("https://www.douyin.com/video/7706732036270132480")
        assertEquals(Platform.DOUYIN, result.platform)
        assertEquals("video", result.type.name.lowercase())
        assertTrue(result.isOriginal)
        assertEquals("original", result.quality)
        assertEquals("最高可用画质", result.qualityLabel)
        assertTrue(result.videoUrl.orEmpty().startsWith("https://"))
        assertEquals(
            "options=" + result.videoOptions.take(6).joinToString {
                "${it.width}x${it.height}/${it.size}/${it.codec}/${it.source}"
            },
            73_591_144L,
            result.videoSize
        )
        assertTrue("original result must not carry 540p/720p backups", result.videoBackups.isEmpty())
        val original = result.videoOptions.first()
        assertTrue(original.isOriginal)
        assertEquals("1080p", original.label)
        assertEquals(1080, original.width)
        assertEquals(1440, original.height)
        assertEquals(73_591_144L, original.size)
        assertEquals("H.264", original.codecLabel)
        assertEquals("抖音详情", original.source)
        assertTrue(
            "known watermarked source is visible and labelled",
            result.videoOptions.any {
                it.watermarked && it.width == 720 && it.height == 720 &&
                    it.size == 6_227_435L && it.source == "抖音带水印"
            }
        )
        assertTrue(
            "all non-original options must carry the detail provenance",
            result.videoOptions.drop(1).all { it.source == "抖音详情" || it.source == "抖音带水印" }
        )
        assertEquals(
            "options must be unique by URL",
            result.videoOptions.size,
            result.videoOptions.map { it.url }.distinct().size
        )
        assertTrue(
            "options must be sorted by resolution then size",
            result.videoOptions.zipWithNext().all { (a, b) ->
                val areaA = a.width.toLong() * a.height
                val areaB = b.width.toLong() * b.height
                areaA > areaB || (areaA == areaB && a.size >= b.size)
            }
        )
        assertTrue(result.videoOptions.none { it.displayLabel.contains("原画") || it.displayLabel.contains("原图") })
    }

    @Test
    fun xhsSparkOriginDoesNotUseUnreliablePageMd5() {
        val result = XhsParser.parse("https://xhslink.com/o/4u18VGSCtMh")
        assertEquals(Platform.XHS, result.platform)
        assertEquals("video", result.type.name.lowercase())
        assertTrue(result.isOriginal)
        assertEquals(40_007_455L, result.videoSize)
        val original = result.videoOptions.first()
        assertTrue(original.isOriginal)
        assertEquals(1088, original.width)
        assertEquals(1934, original.height)
        assertEquals(40_007_455L, original.size)
        assertEquals("小红书笔记", original.source)
        assertTrue(
            "mediaV2.video.md5 is not the origin file's MD5 for this note",
            original.md5.isEmpty()
        )
        assertTrue(
            "720p H.265 stream is still listed as its own option",
            result.videoOptions.any {
                it.width == 720 && it.height == 1280 &&
                    it.size == 6_504_153L && it.codecLabel == "H.265" &&
                    it.source == "小红书流"
            }
        )
        assertTrue(
            "720p H.264 stream is still listed and marked as watermarked",
            result.videoOptions.any {
                it.width == 720 && it.height == 1280 &&
                    it.size == 9_671_560L && it.codecLabel == "H.264" && it.watermarked
            }
        )
        assertTrue(
            "download task must not carry the unreliable page MD5",
            buildDownloadTasks(result, original).single().md5.isEmpty()
        )
    }

    @Test
    fun xhsWallpaperUsesOriginalPngNotCompressedJpg() {
        val result = XhsParser.parse("https://xhslink.com/o/AgB8jvYrKvf")
        assertEquals(Platform.XHS, result.platform)
        assertEquals(ContentType.IMAGE, result.type)
        assertEquals(10, result.images.size)
        val raw = result.images.first()
        assertTrue(raw.startsWith("https://sns-img-hw.xhscdn.com/spectrum/"))
        assertFalse("original image URL must not carry CDN transform query", raw.contains("?"))
        assertEquals("png", result.imageExtensions.first())
        assertEquals(2160, result.imageWidths.first())
        assertEquals(3840, result.imageHeights.first())
        assertTrue(result.imagePreviews.first().contains("imageView2/2/w/720/format/jpg"))
        assertEquals(5_700_331L, Http.probeContentLength(raw))
        val tasks = buildDownloadTasks(result)
        assertEquals(10, tasks.size)
        assertTrue(tasks.first().name.endsWith("_01.png"))
        assertEquals("image/png", tasks.first().mimeType)
        assertEquals(raw, tasks.first().urls.single())
    }

    @Test
    fun douyinWallpaperPrefersJpegOverSmallWebpAndKeepsPreview() {
        val result = DouyinParser.parse("https://www.douyin.com/note/7682391466891479656")
        assertEquals(Platform.DOUYIN, result.platform)
        assertEquals(ContentType.IMAGE, result.type)
        assertEquals(17, result.images.size)
        val best = result.images.first()
        assertTrue("expected JPEG candidate, got $best", best.substringBefore('?').endsWith(".jpeg"))
        assertEquals(743_271L, Http.probeContentLength(best))
        assertEquals("jpg", result.imageExtensions.first())
        assertEquals(3870, result.imageWidths.first())
        assertEquals(2160, result.imageHeights.first())
        assertTrue(result.imagePreviews.first().substringBefore('?').endsWith(".webp"))
        assertEquals(result.imagePreviews.first(), result.imageFullPreviews.first())
        val tasks = buildDownloadTasks(result)
        assertEquals(17, tasks.size)
        assertTrue(tasks.first().name.endsWith("_01.jpg"))
        assertEquals("image/jpeg", tasks.first().mimeType)
        assertEquals(best, tasks.first().urls.single())
    }

    @Test
    fun douyinDefaultPlayMatching720IsSortedBelowReal1080() {
        val result = DouyinParser.parse("https://www.douyin.com/video/7327633418223734055")
        assertEquals(Platform.DOUYIN, result.platform)
        assertEquals(ContentType.VIDEO, result.type)
        val first = result.videoOptions.first()
        assertEquals(1080, first.width)
        assertEquals(1920, first.height)
        assertEquals(
            "options=" + result.videoOptions.take(8).joinToString {
                "${it.width}x${it.height}/${it.size}/${it.codec}/${it.source}"
            },
            3_994_240L,
            first.size
        )
        assertFalse(first.isOriginal)
        assertEquals("抖音详情", first.source)
        assertEquals("1080p", first.displayLabel)
        val defaultStream = result.videoOptions.firstOrNull { it.isOriginal }
            ?: throw AssertionError("default play stream missing")
        assertEquals(720, defaultStream.width)
        assertEquals(1280, defaultStream.height)
        assertEquals(3_325_518L, defaultStream.size)
        assertEquals("720p", defaultStream.label)
        assertTrue(
            result.videoOptions.zipWithNext().all { (a, b) ->
                val areaA = a.width.toLong() * a.height
                val areaB = b.width.toLong() * b.height
                areaA > areaB || (areaA == areaB && a.size >= b.size)
            }
        )
        assertTrue(result.videoOptions.none { it.displayLabel.contains("原画") || it.displayLabel.contains("原图") })
    }

}
