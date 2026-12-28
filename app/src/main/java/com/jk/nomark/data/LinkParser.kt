package com.jk.nomark.data

object LinkParser {
    private val SUPPORTED_URL = Regex(
        "(?i)(?<![A-Za-z0-9.\\-])(?:https?://)?(?:[a-z0-9-]+\\.)*(?:douyin\\.com|iesdouyin\\.com|xiaohongshu\\.com|xhslink\\.com|xhs\\.com)/[A-Za-z0-9\\-._~:/?#\\[\\]@!$&'()*+,;=%]+"
    )
    private val DOUYIN_HOST = Regex("(?i)(douyin\\.com|iesdouyin\\.com)")
    private val XHS_HOST = Regex("(?i)(xiaohongshu\\.com|xhslink\\.com|xhs\\.com)")

    /** Extracts the first supported share link from arbitrary share text. */
    fun extractLink(text: String): String? {
        val m = SUPPORTED_URL.find(text.trim()) ?: return null
        var link = m.value.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}', '，', '。', '；', '：', '！', '？', '）', '】', '》', '」', '』', '"', '\'')
        if (link.isBlank()) return null
        if (!link.startsWith("http://", true) && !link.startsWith("https://", true)) {
            link = "https://$link"
        }
        return link
    }

    fun detectPlatform(text: String): Platform? {
        val link = extractLink(text) ?: text
        return when {
            DOUYIN_HOST.containsMatchIn(link) -> Platform.DOUYIN
            XHS_HOST.containsMatchIn(link) -> Platform.XHS
            else -> null
        }
    }
}
