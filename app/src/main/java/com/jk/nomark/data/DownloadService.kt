package com.jk.nomark.data

import com.jk.nomark.MainActivity
import com.jk.nomark.R
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.IBinder
import android.os.SystemClock
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import androidx.documentfile.provider.DocumentFile
import java.io.IOException
import java.security.MessageDigest
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Request
import org.json.JSONArray
import kotlin.coroutines.coroutineContext

/**
 * Foreground downloader. Streams the original CDN bytes directly into the
 * user-selected SAF directory without re-encoding. Handles progress
 * notification, cancellation, backup URL failover and completion history.
 */
class DownloadService : Service() {
    companion object {
        const val ACTION_START = "com.jk.nomark.action.DOWNLOAD_START"
        const val ACTION_CANCEL = "com.jk.nomark.action.DOWNLOAD_CANCEL"
        private const val EXTRA_ID = "id"
        private const val EXTRA_TITLE = "title"
        private const val EXTRA_TASKS = "tasks"
        private const val EXTRA_DIR_URI = "dir_uri"
        private const val EXTRA_DIR_NAME = "dir_name"
        private const val EXTRA_PLATFORM = "platform"
        private const val EXTRA_TYPE = "content_type"
        private const val EXTRA_ENGINE = "engine"

        private const val CHANNEL_PROGRESS = "download_progress"
        private const val CHANNEL_DONE = "download_done"
        private const val NOTIF_PROGRESS = 1001
        private const val NOTIF_DONE = 1002

        fun start(
            context: Context,
            id: String,
            title: String,
            tasks: List<DownloadTask>,
            dirUri: String,
            dirName: String,
            platform: Platform,
            type: ContentType,
            engine: String
        ) {
            val arr = JSONArray()
            tasks.forEach { arr.put(it.toJson()) }
            val intent = Intent(context, DownloadService::class.java).apply {
                action = ACTION_START
                putExtra(EXTRA_ID, id)
                putExtra(EXTRA_TITLE, title)
                putExtra(EXTRA_TASKS, arr.toString())
                putExtra(EXTRA_DIR_URI, dirUri)
                putExtra(EXTRA_DIR_NAME, dirName)
                putExtra(EXTRA_PLATFORM, platform.name)
                putExtra(EXTRA_TYPE, type.name)
                putExtra(EXTRA_ENGINE, engine)
            }
            ContextCompat.startForegroundService(context, intent)
        }

        fun cancel(context: Context) {
            val intent = Intent(context, DownloadService::class.java).setAction(ACTION_CANCEL)
            context.startService(intent)
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var job: Job? = null
    private lateinit var nm: NotificationManager
    @Volatile
    private var activeCall: Call? = null

    override fun onCreate() {
        super.onCreate()
        AppPrefs.init(applicationContext)
        nm = getSystemService(NotificationManager::class.java)
        createChannels()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            job?.cancel()
            activeCall?.cancel()
            if (job == null) stopSelf()
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job?.isActive == true) return START_NOT_STICKY

        val id = intent.getStringExtra(EXTRA_ID).orEmpty()
        val title = intent.getStringExtra(EXTRA_TITLE).orEmpty().ifBlank { "JK无水印" }
        val tasks = parseDownloadTasks(intent.getStringExtra(EXTRA_TASKS).orEmpty())
        val dirUri = intent.getStringExtra(EXTRA_DIR_URI).orEmpty()
        val dirName = intent.getStringExtra(EXTRA_DIR_NAME).orEmpty()
            .ifBlank { DownloadStorage.DEFAULT_DIR_TITLE }
        val platform = runCatching { Platform.valueOf(intent.getStringExtra(EXTRA_PLATFORM).orEmpty()) }
            .getOrDefault(Platform.DOUYIN)
        val contentType = runCatching { ContentType.valueOf(intent.getStringExtra(EXTRA_TYPE).orEmpty()) }
            .getOrDefault(ContentType.VIDEO)
        val engine = intent.getStringExtra(EXTRA_ENGINE).orEmpty()

        if (id.isBlank() || tasks.isEmpty()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val initial = DownloadSnapshot(
            id = id,
            title = title,
            phase = DownloadPhase.RUNNING,
            totalFiles = tasks.size,
            doneFiles = 0,
            progress = 0f,
            downloadedBytes = 0L,
            currentName = null,
            message = "准备下载…",
            dirName = dirName
        )
        DownloadBus.update(initial)
        startForegroundWithProgress(initial)

        job = scope.launch {
            runDownload(id, title, tasks, dirUri, dirName, platform, contentType, engine)
        }
        return START_NOT_STICKY
    }

    private fun createChannels() {
        val progress = NotificationChannel(
            CHANNEL_PROGRESS, "下载进度", NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "显示正在进行的下载"
            setShowBadge(false)
        }
        val done = NotificationChannel(
            CHANNEL_DONE, "下载完成", NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "下载完成或失败时通知"
        }
        nm.createNotificationChannel(progress)
        nm.createNotificationChannel(done)
    }

    private fun contentIntent(): PendingIntent {
        val intent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        return PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun cancelIntent(): PendingIntent {
        val intent = Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL)
        return PendingIntent.getService(
            this, 1, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun progressNotification(s: DownloadSnapshot): android.app.Notification {
        val pct = (s.progress * 100f).toInt().coerceIn(0, 100)
        val text = when {
            s.currentName != null -> "${s.doneFiles}/${s.totalFiles} · ${s.currentName}"
            else -> "正在准备下载…"
        }
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle("$pct% · ${s.title}")
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setProgress(100, pct, s.progress <= 0f && s.doneFiles == 0)
            .setContentIntent(contentIntent())
            .addAction(0, "取消", cancelIntent())
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    private fun startForegroundWithProgress(s: DownloadSnapshot) {
        ServiceCompat.startForeground(
            this,
            NOTIF_PROGRESS,
            progressNotification(s),
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q)
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        )
    }

    private fun notifier(s: DownloadSnapshot) {
        NotificationManagerCompat.from(this).notify(NOTIF_PROGRESS, progressNotification(s))
    }

    private fun finishWithNotification(s: DownloadSnapshot, record: DownloadRecord) {
        if (s.phase != DownloadPhase.SUCCESS && s.phase != DownloadPhase.PARTIAL) {
            // Still keep a record of failures/cancellations for the history screen.
        }
        AppPrefs.addRecord(record)
        DownloadBus.update(s)
        val titleText = when (s.phase) {
            DownloadPhase.SUCCESS -> "下载完成"
            DownloadPhase.PARTIAL -> "下载部分完成"
            DownloadPhase.CANCELLED -> "下载已取消"
            else -> "下载失败"
        }
        val text = s.message ?: s.title
        val done = NotificationCompat.Builder(this, CHANNEL_DONE)
            .setSmallIcon(R.drawable.ic_stat_download)
            .setContentTitle(titleText)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$titleText · ${s.title}\n$text"))
            .setAutoCancel(true)
            .setContentIntent(contentIntent())
            .setOnlyAlertOnce(false)
            .build()
        NotificationManagerCompat.from(this).notify(NOTIF_DONE, done)
        ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private suspend fun runDownload(
        id: String,
        title: String,
        tasks: List<DownloadTask>,
        dirUri: String,
        dirName: String,
        platform: Platform,
        contentType: ContentType,
        engine: String
    ) {
        val started = System.currentTimeMillis()
        val useDefaultDir = DownloadStorage.isDefault(dirUri)
        val tree = if (useDefaultDir) null else DocumentFile.fromTreeUri(this, Uri.parse(dirUri))
        if (!useDefaultDir && (tree == null || !tree.isDirectory)) {
            failAndFinish(id, title, platform, contentType, dirName, engine, "保存目录不可访问，请重新选择目录")
            return
        }

        var doneFiles = 0
        var failedFiles = 0
        var skippedFiles = 0
        var downloadedBytes = 0L
        val savedNames = mutableListOf<String>()
        val errors = mutableListOf<String>()
        var currentDoc: DocumentFile? = null
        var currentMediaUri: Uri? = null
        var lastNotifyAt = 0L
        var lastPct = -1
        val total = tasks.size

        fun cleanupPartial() {
            try {
                currentDoc?.delete()
            } catch (_: Exception) {
            }
            try {
                currentMediaUri?.let { contentResolver.delete(it, null, null) }
            } catch (_: Exception) {
            }
            currentDoc = null
            currentMediaUri = null
        }

        fun snapshot(
            phase: DownloadPhase = DownloadPhase.RUNNING,
            progress: Float = 0f,
            currentName: String? = null,
            message: String? = null
        ) = DownloadSnapshot(
            id = id,
            title = title,
            phase = phase,
            totalFiles = total,
            doneFiles = doneFiles,
            progress = progress.coerceIn(0f, 1f),
            downloadedBytes = downloadedBytes,
            currentName = currentName,
            message = message,
            dirName = dirName,
            savedFiles = savedNames.toList()
        )

        try {
            for ((index, task) in tasks.withIndex()) {
                coroutineContext.ensureActive()
                if (!useDefaultDir) {
                    val existing = tree?.findFile(task.name)
                    if (existing != null && existing.isFile) {
                        skippedFiles++
                        doneFiles++
                        continue
                    }
                }
                var taskDone = false
                var lastError = "下载失败"
                for (url in task.urls) {
                    coroutineContext.ensureActive()
                    val s0 = snapshot(
                        progress = (doneFiles.toFloat() / total).coerceIn(0f, 1f),
                        currentName = task.name,
                        message = "正在下载…"
                    )
                    DownloadBus.update(s0)
                    notifier(s0)
                    val req = Request.Builder().url(url).apply {
                        header("User-Agent", UA_DOWNLOAD)
                        header("Accept", "*/*")
                        // Byte-for-byte raw download: never let OkHttp negotiate a
                        // compressed transfer whose length differs from the source.
                        header("Accept-Encoding", "identity")
                        if (task.referer.isNotBlank()) header("Referer", task.referer)
                    }.get().build()
                    var created: DocumentFile? = null
                    var createdMediaUri: Uri? = null
                    try {
                        val call = Http.downloadClient.newCall(req)
                        activeCall = call
                        call.execute().use { resp ->
                            if (!resp.isSuccessful) throw IOException("HTTP ${resp.code}")
                            val body = resp.body ?: throw IOException("空响应")
                            val ct = resp.header("Content-Type")?.lowercase(Locale.US).orEmpty()
                            if (ct.startsWith("text/") || ct.contains("json") || ct.contains("html")) {
                                throw IOException("服务器返回的不是媒体文件")
                            }
                            val expected = body.contentLength()
                            val expectedMd5 = task.md5.trim().lowercase(Locale.US)
                                .takeIf { it.matches(Regex("[0-9a-f]{32}")) }
                            val md5 = if (expectedMd5 != null) MessageDigest.getInstance("MD5") else null
                            val targetUri: Uri
                            if (useDefaultDir) {
                                val values = ContentValues().apply {
                                    put(MediaStore.Downloads.DISPLAY_NAME, task.name)
                                    put(MediaStore.Downloads.MIME_TYPE, task.mimeType)
                                    put(MediaStore.Downloads.RELATIVE_PATH, DownloadStorage.DEFAULT_RELATIVE_PATH)
                                    put(MediaStore.Downloads.IS_PENDING, 1)
                                }
                                val uri = contentResolver.insert(
                                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                                    values
                                ) ?: throw IOException("无法在 Download/JK无水印 创建文件")
                                createdMediaUri = uri
                                currentMediaUri = uri
                                targetUri = uri
                            } else {
                                val doc = tree!!.createFile(task.mimeType, task.name)
                                    ?: throw IOException("无法在所选目录创建文件")
                                created = doc
                                currentDoc = doc
                                targetUri = doc.uri
                            }
                            val out = contentResolver.openOutputStream(targetUri, "w")
                                ?: throw IOException("无法打开保存文件的写入流")
                            var bytesThisFile = 0L
                            out.use { os ->
                                body.byteStream().use { input ->
                                    val buf = ByteArray(128 * 1024)
                                    while (true) {
                                        coroutineContext.ensureActive()
                                        val n = input.read(buf)
                                        if (n < 0) break
                                        os.write(buf, 0, n)
                                        md5?.update(buf, 0, n)
                                        bytesThisFile += n
                                        val now = SystemClock.elapsedRealtime()
                                        if (now - lastNotifyAt >= 250) {
                                            lastNotifyAt = now
                                            val fracInFile = if (expected > 0)
                                                (bytesThisFile.toFloat() / expected).coerceIn(0f, 1f) else 0f
                                            val overall = (doneFiles + fracInFile) / total
                                            val s = DownloadSnapshot(
                                                id = id, title = title, phase = DownloadPhase.RUNNING,
                                                totalFiles = total, doneFiles = doneFiles,
                                                progress = overall.coerceIn(0f, 1f),
                                                downloadedBytes = downloadedBytes + bytesThisFile,
                                                currentName = task.name,
                                                message = "正在下载…", dirName = dirName,
                                                savedFiles = savedNames.toList()
                                            )
                                            DownloadBus.update(s)
                                            val pct = (overall * 100).toInt()
                                            if (pct != lastPct) {
                                                lastPct = pct
                                                notifier(s)
                                            }
                                        }
                                    }
                                    os.flush()
                                }
                            }
                            // OkHttp does not throw on every truncated HTTP/1 body.
                            // Refuse to publish a short file: for original tasks this
                            // makes the failure visible instead of accepting a partial
                            // or silently different download.
                            if (expected == 0L) {
                                throw IOException("服务器返回空文件")
                            }
                            if (expected > 0L && bytesThisFile != expected) {
                                throw IOException("文件不完整：预期 $expected 字节，实际 $bytesThisFile 字节")
                            }
                            if (md5 != null) {
                                val actualMd5 = md5.digest().joinToString("") {
                                    "%02x".format(it.toInt() and 0xff)
                                }
                                if (!actualMd5.equals(expectedMd5, ignoreCase = true)) {
                                    throw IOException("MD5 校验失败：下载内容与平台记录不符")
                                }
                            }
                            if (useDefaultDir) {
                                val uri = createdMediaUri ?: throw IOException("下载文件写入失败")
                                contentResolver.update(
                                    uri,
                                    ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) },
                                    null,
                                    null
                                )
                                createdMediaUri = null
                                currentMediaUri = null
                            } else {
                                currentDoc = null
                                created = null
                            }
                            downloadedBytes += bytesThisFile
                            savedNames.add(task.name)
                            doneFiles++
                            taskDone = true
                        }
                        activeCall = null
                        if (taskDone) break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e.message ?: "下载失败"
                        try {
                            created?.delete()
                        } catch (_: Exception) {
                        }
                        try {
                            createdMediaUri?.let { contentResolver.delete(it, null, null) }
                        } catch (_: Exception) {
                        }
                        currentDoc = null
                        currentMediaUri = null
                        activeCall = null
                    }
                }
                if (!taskDone) {
                    failedFiles++
                    doneFiles++
                    errors.add("${task.name}：$lastError")
                }
                val s = snapshot(
                    progress = doneFiles.toFloat() / total,
                    currentName = null,
                    message = "已处理 $doneFiles/$total"
                )
                DownloadBus.update(s)
                notifier(s)
            }
            coroutineContext.ensureActive()

            val recordStatus = when {
                failedFiles > 0 && savedNames.isEmpty() && skippedFiles == 0 -> RecordStatus.FAILED
                failedFiles > 0 -> RecordStatus.PARTIAL
                savedNames.isEmpty() && skippedFiles > 0 -> RecordStatus.EXISTS
                else -> RecordStatus.SUCCESS
            }
            val phase = when (recordStatus) {
                RecordStatus.SUCCESS, RecordStatus.EXISTS -> DownloadPhase.SUCCESS
                RecordStatus.PARTIAL -> DownloadPhase.PARTIAL
                else -> DownloadPhase.FAILED
            }
            val message = when (recordStatus) {
                RecordStatus.SUCCESS ->
                    "已保存到 $dirName · ${savedNames.size} 个文件（${formatBytes(downloadedBytes)}）"
                RecordStatus.EXISTS -> "文件已存在，未重复下载"
                RecordStatus.PARTIAL -> "${savedNames.size} 个成功，${failedFiles} 个失败"
                else -> errors.firstOrNull() ?: "下载失败"
            }
            val snap = DownloadSnapshot(
                id = id, title = title, phase = phase, totalFiles = total,
                doneFiles = doneFiles, progress = 1f, downloadedBytes = downloadedBytes,
                currentName = null, message = message, dirName = dirName,
                savedFiles = savedNames.toList()
            )
            val record = DownloadRecord(
                id = id, title = title, platform = platform, contentType = contentType,
                files = savedNames.toList(), dirName = dirName, time = started,
                totalBytes = downloadedBytes, status = recordStatus, engine = engine
            )
            finishWithNotification(snap, record)
        } catch (e: CancellationException) {
            cleanupPartial()
            val snap = snapshot(
                phase = DownloadPhase.CANCELLED,
                progress = if (total > 0) doneFiles.toFloat() / total else 0f,
                message = "已取消，未完成的临时文件已删除"
            )
            val record = DownloadRecord(
                id = id, title = title, platform = platform, contentType = contentType,
                files = savedNames.toList(), dirName = dirName, time = started,
                totalBytes = downloadedBytes, status = RecordStatus.CANCELLED, engine = engine
            )
            finishWithNotification(snap, record)
        } catch (e: Exception) {
            cleanupPartial()
            val snap = DownloadSnapshot(
                id = id, title = title, phase = DownloadPhase.FAILED, totalFiles = total,
                doneFiles = doneFiles, progress = if (total > 0) doneFiles.toFloat() / total else 0f,
                downloadedBytes = downloadedBytes, currentName = null,
                message = e.message ?: "下载失败", dirName = dirName,
                savedFiles = savedNames.toList()
            )
            val record = DownloadRecord(
                id = id, title = title, platform = platform, contentType = contentType,
                files = savedNames.toList(), dirName = dirName, time = started,
                totalBytes = downloadedBytes, status = RecordStatus.FAILED, engine = engine
            )
            finishWithNotification(snap, record)
        }
    }

    private fun failAndFinish(
        id: String,
        title: String,
        platform: Platform,
        contentType: ContentType,
        dirName: String,
        engine: String,
        message: String
    ) {
        val snap = DownloadSnapshot(
            id = id, title = title, phase = DownloadPhase.FAILED, totalFiles = 0, doneFiles = 0,
            progress = 0f, downloadedBytes = 0, currentName = null, message = message, dirName = dirName
        )
        val record = DownloadRecord(
            id = id, title = title, platform = platform, contentType = contentType,
            files = emptyList(), dirName = dirName, time = System.currentTimeMillis(),
            totalBytes = 0, status = RecordStatus.FAILED, engine = engine
        )
        finishWithNotification(snap, record)
    }

    override fun onDestroy() {
        job?.cancel()
        scope.cancel()
        super.onDestroy()
    }
}

private const val UA_DOWNLOAD =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36"
