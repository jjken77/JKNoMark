package com.jk.nomark.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

enum class DownloadPhase {
    RUNNING,
    SUCCESS,
    PARTIAL,
    FAILED,
    CANCELLED
}

data class DownloadSnapshot(
    val id: String,
    val title: String,
    val phase: DownloadPhase,
    val totalFiles: Int,
    val doneFiles: Int,
    val progress: Float,
    val downloadedBytes: Long,
    val currentName: String?,
    val message: String?,
    val dirName: String,
    val savedFiles: List<String> = emptyList()
)

/** In-process bridge between DownloadService and the Compose UI. */
object DownloadBus {
    private val _state = MutableStateFlow<DownloadSnapshot?>(null)
    val state = _state.asStateFlow()

    fun update(snapshot: DownloadSnapshot) {
        _state.value = snapshot
    }

    fun clear() {
        _state.value = null
    }
}
