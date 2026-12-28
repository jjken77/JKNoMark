package com.jk.nomark.ui

import android.app.Application
import android.content.Intent
import android.net.Uri
import androidx.documentfile.provider.DocumentFile
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.jk.nomark.data.AppPrefs
import com.jk.nomark.data.AppSettings
import com.jk.nomark.data.ContentType
import com.jk.nomark.data.DownloadBus
import com.jk.nomark.data.DownloadPhase
import com.jk.nomark.data.DownloadRecord
import com.jk.nomark.data.DownloadService
import com.jk.nomark.data.DownloadStorage
import com.jk.nomark.data.DownloadTask
import com.jk.nomark.data.LinkParser
import com.jk.nomark.data.ParseRepository
import com.jk.nomark.data.ParsedContent
import com.jk.nomark.data.Platform
import com.jk.nomark.data.buildDownloadTasks
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class DuplicatePrompt(
    val total: Int,
    val conflictingCount: Int,
    val existingNames: Set<String>,
    val tasks: List<DownloadTask>
) {
    val existingCount: Int get() = conflictingCount
}

data class HomeUiState(
    val input: String = "",
    val platform: Platform? = null,
    val parsing: Boolean = false,
    val result: ParsedContent? = null,
    val selectedVideoIndex: Int = 0,
    val error: String? = null,
    val clipboardHint: String? = null,
    val pendingDownload: Boolean = false,
    val checkingDuplicates: Boolean = false,
    val duplicatePrompt: DuplicatePrompt? = null,
    val downloadId: String? = null
)

class AppViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application

    private val _settings = MutableStateFlow(AppPrefs.settings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _home = MutableStateFlow(HomeUiState())
    val home: StateFlow<HomeUiState> = _home.asStateFlow()

    private val _messages = MutableSharedFlow<String>(extraBufferCapacity = 16)
    val messages = _messages.asSharedFlow()

    val history: StateFlow<List<DownloadRecord>> = AppPrefs.history

    private var parseJob: Job? = null
    private var lastClipboardAuto: String? = null

    fun onInputChange(value: String) {
        val v = value.take(4000)
        _home.update { old ->
            old.copy(
                input = v,
                platform = LinkParser.detectPlatform(v),
                error = if (old.error != null) null else old.error,
                clipboardHint = if (old.clipboardHint != null && v != old.input) null else old.clipboardHint
            )
        }
    }

    /** Called when a share text is discovered on the clipboard while resuming. */
    fun onClipboardAuto(raw: String) {
        if (!_settings.value.autoClipboard) return
        if (_home.value.parsing) return
        val text = raw.trim().take(4000)
        if (text.isEmpty() || text == lastClipboardAuto) return
        val link = LinkParser.extractLink(text) ?: return
        val currentLink = LinkParser.extractLink(_home.value.input)
        if (link == currentLink) {
            lastClipboardAuto = text
            return
        }
        lastClipboardAuto = text
        val platform = LinkParser.detectPlatform(link)
        _home.update {
            it.copy(
                input = text,
                platform = platform,
                clipboardHint = "已从剪贴板识别到${platform?.label ?: ""}链接，点“解析”即可",
                error = null,
                result = null,
                selectedVideoIndex = 0,
                downloadId = null,
                duplicatePrompt = null,
                pendingDownload = false,
                checkingDuplicates = false
            )
        }
    }

    fun onManualPaste(raw: String?) {
        val text = raw?.trim().orEmpty()
        if (text.isEmpty()) {
            _home.update { it.copy(clipboardHint = "剪贴板为空") }
            return
        }
        val v = text.take(4000)
        lastClipboardAuto = v
        val link = LinkParser.extractLink(v)
        val platform = link?.let { LinkParser.detectPlatform(it) }
        val hint = if (link != null) {
            "已粘贴剪贴板内容，识别到${platform?.label ?: ""}链接"
        } else {
            "剪贴板里没有识别到抖音或小红书链接"
        }
        _home.update {
            it.copy(
                input = v,
                platform = platform,
                clipboardHint = hint,
                error = null,
                result = null,
                selectedVideoIndex = 0,
                downloadId = null,
                duplicatePrompt = null,
                pendingDownload = false,
                checkingDuplicates = false
            )
        }
    }

    fun dismissClipboardHint() {
        _home.update { it.copy(clipboardHint = null) }
    }

    fun clearInput() {
        parseJob?.cancel()
        _home.update { HomeUiState() }
    }

    fun parse() {
        val text = _home.value.input
        if (text.isBlank()) {
            _home.update { it.copy(error = "请先粘贴抖音或小红书的分享链接") }
            return
        }
        if (LinkParser.extractLink(text) == null) {
            _home.update { it.copy(error = "没有识别到支持的链接，请检查后重试") }
            return
        }
        parseJob?.cancel()
        _home.update {
            it.copy(
                parsing = true,
                error = null,
                result = null,
                selectedVideoIndex = 0,
                downloadId = null,
                duplicatePrompt = null,
                pendingDownload = false,
                checkingDuplicates = false,
                clipboardHint = null
            )
        }
        parseJob = viewModelScope.launch {
            try {
                val content = ParseRepository.parse(text)
                _home.update {
                    it.copy(
                        parsing = false,
                        result = content,
                        selectedVideoIndex = 0,
                        platform = content.platform,
                        error = null
                    )
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _home.update {
                    it.copy(parsing = false, error = e.message ?: "解析失败，请稍后重试")
                }
            }
        }
    }

    // ---------------------------------------------------------------- settings

    fun setAutoClipboard(enabled: Boolean) {
        AppPrefs.saveAutoClipboard(enabled)
        _settings.update { it.copy(autoClipboard = enabled) }
    }

    fun markPendingDownload() {
        _home.update { it.copy(pendingDownload = true) }
    }

    fun cancelPendingDownload() {
        _home.update { it.copy(pendingDownload = false) }
    }

    fun notifyMessage(message: String) {
        _messages.tryEmit(message)
    }

    fun onDirectoryPicked(uri: Uri) {
        try {
            app.contentResolver.takePersistableUriPermission(
                uri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            )
        } catch (_: SecurityException) {
        }
        val name = DocumentFile.fromTreeUri(app, uri)?.name?.takeIf { it.isNotBlank() }
            ?: uri.lastPathSegment?.substringAfterLast('/')?.substringAfterLast(':')
            ?: "已选目录"
        AppPrefs.saveDir(uri.toString(), name)
        _settings.update { it.copy(saveDirUri = uri.toString(), saveDirName = name) }
        val pending = _home.value.pendingDownload
        if (pending) {
            _home.update { it.copy(pendingDownload = false) }
            prepareDownload()
        }
    }

    fun resetSaveDir() {
        AppPrefs.saveDir(null, null)
        _settings.update { it.copy(saveDirUri = null, saveDirName = null) }
        _messages.tryEmit("已恢复默认目录 ${DownloadStorage.DEFAULT_DIR_TITLE}")
    }

    // --------------------------------------------------------------- downloads

    fun selectVideo(index: Int) {
        val options = _home.value.result?.videoOptions.orEmpty()
        if (index !in options.indices) return
        _home.update { it.copy(selectedVideoIndex = index) }
    }

    fun prepareDownload() {
        val content = _home.value.result ?: return
        val selected = content.videoOptions.getOrNull(_home.value.selectedVideoIndex)
        prepareTasks(buildDownloadTasks(content, selected), content)
    }

    /** Download just one image of an image set / live post. */
    fun prepareImageDownload(index: Int) {
        val content = _home.value.result ?: return
        if (content.type == ContentType.VIDEO) return
        val task = buildDownloadTasks(content).getOrNull(index) ?: return
        prepareTasks(listOf(task), content)
    }

    private fun prepareTasks(tasks: List<DownloadTask>, content: ParsedContent) {
        if (DownloadBus.state.value?.phase == DownloadPhase.RUNNING) {
            _messages.tryEmit("已有下载任务在进行，请等待完成或取消后再试")
            return
        }
        if (_home.value.checkingDuplicates) return
        if (tasks.isEmpty()) {
            _messages.tryEmit("没有可下载的媒体地址，请重新解析")
            return
        }
        val dirUri = _settings.value.saveDirUri
        _home.update { it.copy(checkingDuplicates = true, duplicatePrompt = null) }
        viewModelScope.launch {
            val existing: Set<String>? = withContext(Dispatchers.IO) {
                DownloadStorage.listNames(app, dirUri)
            }
            if (_home.value.result?.key != content.key) return@launch
            if (existing == null) {
                _home.update { it.copy(checkingDuplicates = false) }
                _messages.tryEmit("保存目录不可访问，请到设置中重新选择目录")
                return@launch
            }
            val duplicates = tasks.map { it.name }.filter { it in existing }.toSet()
            if (duplicates.isNotEmpty()) {
                _home.update {
                    it.copy(
                        checkingDuplicates = false,
                        duplicatePrompt = DuplicatePrompt(
                            total = tasks.size,
                            conflictingCount = duplicates.size,
                            existingNames = existing,
                            tasks = tasks
                        )
                    )
                }
            } else {
                _home.update { it.copy(checkingDuplicates = false) }
                launchDownload(tasks, content)
            }
        }
    }

    fun resolveDuplicate(skipExisting: Boolean) {
        val prompt = _home.value.duplicatePrompt ?: return
        val content = _home.value.result ?: return
        val tasks = prompt.tasks
        if (skipExisting) {
            val remaining = tasks.filter { it.name !in prompt.existingNames }
            _home.update { it.copy(duplicatePrompt = null) }
            if (remaining.isEmpty()) {
                _messages.tryEmit("文件已存在，无需重复下载")
                return
            }
            launchDownload(remaining, content)
        } else {
            val used = (tasks.map { it.name } + prompt.existingNames).toMutableSet()
            val renamed = tasks.map { task ->
                if (task.name in prompt.existingNames) {
                    val newName = nextCopyName(task.name, used)
                    used.add(newName)
                    task.copy(name = newName)
                } else task
            }
            _home.update { it.copy(duplicatePrompt = null) }
            launchDownload(renamed, content)
        }
    }

    fun dismissDuplicatePrompt() {
        _home.update { it.copy(duplicatePrompt = null) }
    }

    private fun nextCopyName(name: String, used: Set<String>): String {
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var n = 2
        while (true) {
            val candidate = "$base ($n)$ext"
            if (candidate !in used) return candidate
            n++
        }
    }

    private fun launchDownload(tasks: List<DownloadTask>, content: ParsedContent) {
        val s = _settings.value
        if (DownloadBus.state.value?.phase == DownloadPhase.RUNNING) {
            _messages.tryEmit("已有下载任务在进行，请等待完成或取消后再试")
            return
        }
        val id = UUID.randomUUID().toString()
        _home.update { it.copy(downloadId = id, duplicatePrompt = null, checkingDuplicates = false) }
        DownloadService.start(
            context = app,
            id = id,
            title = content.title.ifBlank { "JK无水印" },
            tasks = tasks,
            dirUri = s.saveDirUri.orEmpty(),
            dirName = DownloadStorage.displayName(s.saveDirUri, s.saveDirName),
            platform = content.platform,
            type = content.type,
            engine = content.engine
        )
    }

    fun cancelDownload() {
        DownloadService.cancel(app)
    }

    fun dismissDownloadResult() {
        val bus = DownloadBus.state.value
        if (bus == null || bus.phase != DownloadPhase.RUNNING) {
            _home.update { it.copy(downloadId = null) }
            DownloadBus.clear()
        }
    }

    // ---------------------------------------------------------------- history

    fun removeHistory(id: String) {
        AppPrefs.removeRecord(id)
    }

    fun clearHistory() {
        AppPrefs.clearHistory()
    }
}
