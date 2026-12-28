package com.jk.nomark.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout

/**
 * Parsing entry point. The app only uses its built-in Douyin / Xiaohongshu
 * parsers; there is no online service or mode selection.
 */
object ParseRepository {
    private const val PARSE_TIMEOUT_MS = 20_000L

    suspend fun parse(text: String): ParsedContent = withContext(Dispatchers.IO) {
        val link = LinkParser.extractLink(text)
            ?: throw ParseException("没有识别到抖音或小红书链接，请粘贴完整的分享文案")
        val platform = LinkParser.detectPlatform(link)
            ?: throw ParseException("只支持抖音和小红书链接")

        try {
            withTimeout(PARSE_TIMEOUT_MS) {
                when (platform) {
                    Platform.DOUYIN -> DouyinParser.parse(link)
                    Platform.XHS -> XhsParser.parse(link)
                }
            }
        } catch (_: TimeoutCancellationException) {
            throw ParseException("解析超时（网络较慢），请重试")
        }
    }
}
