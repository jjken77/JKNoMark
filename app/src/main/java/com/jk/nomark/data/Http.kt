package com.jk.nomark.data

import java.io.IOException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLException
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

class ParseException(message: String) : Exception(message)

object Http {
    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(70, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    val noRedirectClient: OkHttpClient = client.newBuilder()
        .followRedirects(false)
        .followSslRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    val downloadClient: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(45, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .retryOnConnectionFailure(true)
        .build()

    private val probeClient: OkHttpClient = client.newBuilder()
        .callTimeout(7, TimeUnit.SECONDS)
        .build()

    /** Shorter probe client for Douyin's parallel size probes. */
    internal val fastProbeClient: OkHttpClient = client.newBuilder()
        .callTimeout(5, TimeUnit.SECONDS)
        .build()

    fun networkMessage(e: Throwable): String = when (e) {
        is SocketTimeoutException -> "请求超时，请检查网络后重试"
        is UnknownHostException -> "网络不可用或域名无法解析"
        is SSLException -> "安全连接失败"
        is java.net.ConnectException -> "无法连接服务器，请检查网络"
        else -> "网络请求失败：${e.message ?: e.javaClass.simpleName}"
    }

    fun request(url: String, headers: Map<String, String> = emptyMap()): Request =
        Request.Builder().url(url).apply {
            headers.forEach { (k, v) -> header(k, v) }
        }.get().build()

    /**
     * GET a text body. Throws ParseException with a concise Chinese message.
     * OkHttp transparently decompresses gzip responses.
     */
    fun getString(
        url: String,
        headers: Map<String, String> = emptyMap(),
        maxBytes: Int = 6_000_000,
        timeoutSeconds: Int? = null
    ): String {
        try {
            val call = client.newCall(request(url, headers))
            if (timeoutSeconds != null) {
                call.timeout().timeout(timeoutSeconds * 1000L, TimeUnit.MILLISECONDS)
            }
            call.execute().use { resp ->
                if (!resp.isSuccessful) throw ParseException("服务器返回 HTTP ${resp.code}")
                val body = resp.body ?: throw ParseException("服务器返回空响应")
                if (body.contentLength() > maxBytes) throw ParseException("服务器返回内容过大")
                val text = body.string()
                if (text.length > maxBytes) throw ParseException("服务器返回内容过大")
                return text
            }
        } catch (e: ParseException) {
            throw e
        } catch (e: IOException) {
            throw ParseException(networkMessage(e))
        }
    }

    /** Follow redirects of a share short link and return the final URL. */
    fun resolveFinalUrl(
        url: String,
        headers: Map<String, String> = emptyMap(),
        timeoutSeconds: Int? = null
    ): String {
        try {
            val call = client.newCall(request(url, headers))
            if (timeoutSeconds != null) {
                call.timeout().timeout(timeoutSeconds * 1000L, TimeUnit.MILLISECONDS)
            }
            call.execute().use { resp ->
                if (resp.code >= 400) {
                    throw ParseException("链接无法访问（HTTP ${resp.code}），可能已过期")
                }
                return resp.request.url.toString()
            }
        } catch (e: ParseException) {
            throw e
        } catch (e: IOException) {
            throw ParseException(networkMessage(e))
        }
    }

    /**
     * Best-effort media size probe. Some CDNs intermittently reject HEAD; fall
     * back to a one-byte ranged GET and read the total from Content-Range.
     * Never throws.
     */
    fun probeContentLength(
        url: String,
        headers: Map<String, String> = emptyMap(),
        probe: OkHttpClient = probeClient
    ): Long {
        fun fromHead(): Long = try {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.head().build()
            probe.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) 0L
                else resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 } ?: 0L
            }
        } catch (_: Throwable) {
            0L
        }

        val head = fromHead()
        if (head > 0) return head

        return try {
            val req = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
                if (headers.keys.none { it.equals("Accept-Encoding", ignoreCase = true) }) {
                    header("Accept-Encoding", "identity")
                }
                header("Range", "bytes=0-0")
            }.get().build()
            probe.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return 0L
                val total = resp.header("Content-Range")
                    ?.substringAfterLast('/', "")
                    ?.trim()
                    ?.toLongOrNull()
                total?.takeIf { it > 0 }
                    ?: resp.header("Content-Length")?.toLongOrNull()?.takeIf { it > 0 }
                    ?: 0L
            }
        } catch (_: Throwable) {
            0L
        }
    }

    /**
     * Detect the original image type from Content-Type using a tiny probe.
     * Used for XHS fileId URLs, whose raw originals can be PNG or JPEG and have
     * no extension in the path. Never throws.
     */
    fun probeImageExtension(url: String, headers: Map<String, String> = emptyMap()): String? {
        fun fromType(value: String?): String? = when {
            value == null -> null
            value.startsWith("image/png", ignoreCase = true) -> "png"
            value.startsWith("image/jpeg", ignoreCase = true) -> "jpg"
            value.startsWith("image/webp", ignoreCase = true) -> "webp"
            value.startsWith("image/gif", ignoreCase = true) -> "gif"
            value.startsWith("image/heic", ignoreCase = true) ||
                value.startsWith("image/heif", ignoreCase = true) -> "heic"
            value.startsWith("image/avif", ignoreCase = true) -> "avif"
            else -> null
        }
        try {
            val headReq = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.head().build()
            probeClient.newCall(headReq).execute().use { resp ->
                if (resp.isSuccessful) fromType(resp.header("Content-Type"))?.let { return it }
            }
        } catch (_: Throwable) {
        }
        return try {
            val rangeReq = Request.Builder().url(url).apply {
                headers.forEach { (k, v) -> header(k, v) }
                header("Accept-Encoding", "identity")
                header("Range", "bytes=0-0")
            }.get().build()
            probeClient.newCall(rangeReq).execute().use { resp ->
                if (resp.isSuccessful) fromType(resp.header("Content-Type")) else null
            }
        } catch (_: Throwable) {
            null
        }
    }

    /** Follow up to [max] redirects without auto-following. Returns final URL or null. */
    fun followLocation(
        startUrl: String,
        max: Int = 3,
        headers: Map<String, String> = emptyMap(),
        timeoutSeconds: Int? = null
    ): String? {
        var current = startUrl
        var redirected = false
        for (i in 0 until max) {
            val req = Request.Builder().url(current).apply {
                headers.forEach { (k, v) -> header(k, v) }
            }.get().build()
            val call = noRedirectClient.newCall(req)
            if (timeoutSeconds != null) {
                call.timeout().timeout(timeoutSeconds * 1000L, TimeUnit.MILLISECONDS)
            }
            val resp: Response = try {
                call.execute()
            } catch (_: IOException) {
                break
            }
            resp.use {
                val code = it.code
                if (code !in 300..399) break
                val location = it.header("Location") ?: break
                val base = current.toHttpUrlOrNull() ?: break
                current = base.resolve(location)?.toString() ?: break
                redirected = true
            }
        }
        return if (redirected) current else null
    }
}

/** In-memory cache for lazy preview size probes (only successful sizes). */
object ImageSizeCache {
    private val sizes = ConcurrentHashMap<String, Long>()

    fun get(url: String): Long? = sizes[url]

    fun put(url: String, bytes: Long) {
        if (bytes > 0) sizes[url] = bytes
    }
}
