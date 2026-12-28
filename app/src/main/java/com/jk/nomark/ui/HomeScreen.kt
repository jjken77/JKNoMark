package com.jk.nomark.ui

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Hd
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.jk.nomark.R
import com.jk.nomark.data.ContentType
import com.jk.nomark.data.DownloadBus
import com.jk.nomark.data.DownloadPhase
import com.jk.nomark.data.DownloadSnapshot
import com.jk.nomark.data.Http
import com.jk.nomark.data.ImageSizeCache
import com.jk.nomark.data.ParsedContent
import com.jk.nomark.data.Platform
import com.jk.nomark.data.VideoOption
import com.jk.nomark.data.formatBytes
import com.jk.nomark.data.formatDuration
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    vm: AppViewModel,
    onOpenHistory: () -> Unit,
    onOpenSettings: () -> Unit
) {
    val state by vm.home.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    val snapshot by DownloadBus.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val clipboard = remember(context) { context.getSystemService(ClipboardManager::class.java) }

    // Clipboard auto-detection: runs when the screen is resumed and the setting is on.
    LifecycleResumeEffect(settings.autoClipboard) {
        if (settings.autoClipboard) {
            val text = readClipboardText(context, clipboard)
            if (!text.isNullOrBlank()) vm.onClipboardAuto(text)
        }
        onPauseOrDispose { }
    }

    val activeDownload = snapshot?.takeIf {
        it.phase == DownloadPhase.RUNNING || it.id == state.downloadId
    }
    var previewImageIndex by remember(state.result?.key) { mutableStateOf<Int?>(null) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp)
    ) {
        Spacer(Modifier.height(10.dp))
        HomeHeader(onOpenHistory = onOpenHistory, onOpenSettings = onOpenSettings)
        Spacer(Modifier.height(20.dp))

        LinkInputCard(
            state = state,
            onInputChange = vm::onInputChange,
            onPaste = { vm.onManualPaste(readClipboardText(context, clipboard)) },
            onClear = vm::clearInput,
            onDismissHint = vm::dismissClipboardHint,
            onParse = vm::parse
        )

        Spacer(Modifier.height(16.dp))
        when {
            state.parsing -> ParsingCard()
            state.error != null -> ErrorCard(message = state.error.orEmpty(), onRetry = vm::parse)
            state.result != null -> {
                ResultCard(
                    content = state.result!!,
                    selectedVideoIndex = state.selectedVideoIndex,
                    onSelectVideo = vm::selectVideo,
                    checkingDuplicates = state.checkingDuplicates,
                    onDownload = vm::prepareDownload,
                    onPreviewImage = { previewImageIndex = it },
                    onDownloadImage = vm::prepareImageDownload
                )
            }

            else -> EmptyResultCard()
        }

        if (activeDownload != null) {
            Spacer(Modifier.height(14.dp))
            DownloadPanel(
                snapshot = activeDownload,
                onCancel = vm::cancelDownload,
                onDismiss = vm::dismissDownloadResult
            )
        }

        Spacer(Modifier.height(22.dp))
        Text(
            text = "仅用于个人保存 · 请尊重原作者版权",
            modifier = Modifier.fillMaxWidth(),
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
        )
        Spacer(Modifier.height(26.dp))
    }

    val previewContent = state.result
    val previewIndex = previewImageIndex
    if (previewContent != null && previewIndex != null) {
        ImagePreviewDialog(
            content = previewContent,
            initialIndex = previewIndex,
            onClose = { previewImageIndex = null },
            onSave = { index ->
                previewImageIndex = null
                vm.prepareImageDownload(index)
            }
        )
    }

    state.duplicatePrompt?.let { prompt ->
        AlertDialog(
            onDismissRequest = vm::dismissDuplicatePrompt,
            title = { Text("发现已存在的文件") },
            text = {
                Text(
                    "保存目录里已经有 ${prompt.existingCount} 个同名文件（本次共 ${prompt.total} 个）。" +
                        "可以跳过已有文件，或全部重新下载并自动改名另存。"
                )
            },
            confirmButton = {
                Button(onClick = { vm.resolveDuplicate(skipExisting = false) }) {
                    Text("全部重新下载")
                }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { vm.resolveDuplicate(skipExisting = true) }) {
                        Text("跳过已有")
                    }
                    TextButton(onClick = vm::dismissDuplicatePrompt) {
                        Text("取消")
                    }
                }
            }
        )
    }
}

private fun readClipboardText(context: Context, clipboard: ClipboardManager?): String? {
    if (clipboard == null) return null
    return try {
        val clip = clipboard.primaryClip ?: return null
        if (clip.itemCount == 0) return null
        clip.getItemAt(0).coerceToText(context)?.toString()?.takeIf { it.isNotBlank() }
    } catch (_: Exception) {
        null
    }
}

@Composable
private fun HomeHeader(onOpenHistory: () -> Unit, onOpenSettings: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Image(
            painter = painterResource(R.drawable.logo_jk),
            contentDescription = null,
            contentScale = ContentScale.Fit,
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(15.dp))
        )
        Spacer(Modifier.width(11.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "JK无水印",
                style = MaterialTheme.typography.headlineSmall.copy(fontSize = 22.sp),
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                "无水印视频 · 图片 · 一键保存",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        HeaderIconButton(
            onClick = onOpenHistory,
            icon = Icons.Rounded.History,
            description = "下载记录"
        )
        Spacer(Modifier.width(6.dp))
        HeaderIconButton(
            onClick = onOpenSettings,
            icon = Icons.Rounded.Settings,
            description = "设置"
        )
    }
}

@Composable
private fun HeaderIconButton(onClick: () -> Unit, icon: ImageVector, description: String) {
    FilledTonalIconButton(
        onClick = onClick,
        modifier = Modifier.size(42.dp),
        colors = IconButtonDefaults.filledTonalIconButtonColors(
            containerColor = MaterialTheme.colorScheme.surface,
            contentColor = MaterialTheme.colorScheme.onSurface
        )
    ) {
        Icon(icon, contentDescription = description, modifier = Modifier.size(21.dp))
    }
}

@Composable
private fun LinkInputCard(
    state: HomeUiState,
    onInputChange: (String) -> Unit,
    onPaste: () -> Unit,
    onClear: () -> Unit,
    onDismissHint: () -> Unit,
    onParse: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.8f))
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Rounded.Link,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(7.dp))
                Text(
                    "分享链接",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface,
                    modifier = Modifier.weight(1f)
                )
                val detectedPlatform = state.platform
                if (detectedPlatform != null) {
                    val isDouyin = detectedPlatform == Platform.DOUYIN
                    Surface(
                        shape = RoundedCornerShape(50),
                        color = if (isDouyin) colors.onSurface else XhsRed
                    ) {
                        Text(
                            detectedPlatform.label,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            color = Color.White,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = state.input,
                onValueChange = onInputChange,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 118.dp),
                placeholder = {
                    Text(
                        "粘贴抖音 / 小红书分享链接或整段分享文案",
                        style = MaterialTheme.typography.bodyMedium,
                        color = colors.onSurfaceVariant.copy(alpha = 0.8f)
                    )
                },
                textStyle = MaterialTheme.typography.bodyMedium,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = colors.primary,
                    unfocusedBorderColor = colors.outlineVariant,
                    focusedContainerColor = colors.surfaceVariant.copy(alpha = 0.45f),
                    unfocusedContainerColor = colors.surfaceVariant.copy(alpha = 0.45f),
                    cursorColor = colors.primary,
                    focusedTextColor = colors.onSurface,
                    unfocusedTextColor = colors.onSurface
                ),
                trailingIcon = {
                    if (state.input.isNotEmpty()) {
                        IconButton(onClick = onClear, modifier = Modifier.size(36.dp)) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "清空输入",
                                tint = colors.onSurfaceVariant,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                }
            )

            if (state.clipboardHint != null) {
                Spacer(Modifier.height(8.dp))
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = colors.secondaryContainer.copy(alpha = 0.8f)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.onSecondaryContainer,
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            state.clipboardHint,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSecondaryContainer,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = onDismissHint, modifier = Modifier.size(26.dp)) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "关闭提示",
                                tint = colors.onSecondaryContainer.copy(alpha = 0.7f),
                                modifier = Modifier.size(13.dp)
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(
                    onClick = onPaste,
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        Icons.Rounded.ContentPaste,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(5.dp))
                    Text("粘贴剪贴板", style = MaterialTheme.typography.labelMedium)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    "自动识别整段分享文案",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }

            Spacer(Modifier.height(8.dp))
            Button(
                onClick = onParse,
                enabled = !state.parsing && state.input.isNotBlank(),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(56.dp),
                shape = RoundedCornerShape(18.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.primary,
                    contentColor = colors.onPrimary
                ),
                contentPadding = PaddingValues(horizontal = 18.dp)
            ) {
                if (state.parsing) {
                    CircularProgressIndicator(
                        color = colors.onPrimary,
                        strokeWidth = 2.dp,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(9.dp))
                    Text("正在解析…", style = MaterialTheme.typography.titleMedium)
                } else {
                    Icon(Icons.Rounded.AutoAwesome, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("解析无水印链接", style = MaterialTheme.typography.titleMedium)
                }
            }
        }
    }
}

@Composable
private fun EmptyResultCard() {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = colors.surface.copy(alpha = 0.55f),
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.65f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 30.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .size(54.dp)
                    .clip(CircleShape)
                    .background(colors.primaryContainer),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Link,
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(25.dp)
                )
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "解析结果会显示在这里",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.onSurface
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "支持抖音 / 小红书的视频、图集与实况",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }
    }
}

@Composable
private fun ParsingCard() {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.8f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(20.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(26.dp),
                strokeWidth = 3.dp,
                color = colors.primary
            )
            Spacer(Modifier.width(14.dp))
            Column {
                Text(
                    "正在解析…",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.onSurface
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    "正在获取封面与视频地址",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ErrorCard(message: String, onRetry: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = colors.errorContainer.copy(alpha = 0.8f)
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    Icons.Rounded.ErrorOutline,
                    contentDescription = null,
                    tint = colors.onErrorContainer,
                    modifier = Modifier
                        .padding(top = 1.dp)
                        .size(20.dp)
                )
                Spacer(Modifier.width(9.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        "解析失败",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.onErrorContainer
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        message,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onErrorContainer,
                        lineHeight = 19.sp
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End
            ) {
                TextButton(onClick = onRetry) {
                    Icon(
                        Icons.Rounded.Refresh,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = colors.onErrorContainer
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("重试", color = colors.onErrorContainer)
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ResultCard(
    content: ParsedContent,
    selectedVideoIndex: Int,
    onSelectVideo: (Int) -> Unit,
    checkingDuplicates: Boolean,
    onDownload: () -> Unit,
    onPreviewImage: (Int) -> Unit,
    onDownloadImage: (Int) -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    val videoOptions = content.videoOptions
    val selectedVideo = videoOptions.getOrNull(selectedVideoIndex) ?: videoOptions.firstOrNull()
    Surface(
        shape = RoundedCornerShape(26.dp),
        color = colors.surface,
        border = BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.8f))
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(1.6f)
                    .background(colors.surfaceVariant)
            ) {
                if (content.cover.isNotBlank()) {
                    AsyncImage(
                        model = ImageRequest.Builder(context)
                            .data(content.cover)
                            .crossfade(200)
                            .build(),
                        contentDescription = "作品封面",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Icon(
                        Icons.Rounded.PhotoLibrary,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant.copy(alpha = 0.5f),
                        modifier = Modifier
                            .size(42.dp)
                            .align(Alignment.Center)
                    )
                }
                Row(
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    BadgePill(
                        text = content.platform.label,
                        container = if (content.platform == Platform.DOUYIN) DouyinInk else XhsRed,
                        content = Color.White
                    )
                    BadgePill(
                        text = content.type.label,
                        container = Color.White.copy(alpha = 0.93f),
                        content = Color(0xFF17172B)
                    )
                }
            }

            Column(Modifier.padding(start = 17.dp, end = 17.dp, top = 15.dp, bottom = 16.dp)) {
                Text(
                    text = content.title.ifBlank { "未命名作品" },
                    style = MaterialTheme.typography.titleLarge.copy(fontSize = 19.sp, lineHeight = 26.sp),
                    color = colors.onSurface,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis
                )
                val desc = content.desc.trim()
                if (desc.isNotBlank() && desc != content.title.trim()) {
                    Spacer(Modifier.height(5.dp))
                    Text(
                        text = desc,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                Spacer(Modifier.height(11.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        modifier = Modifier
                            .size(25.dp)
                            .clip(CircleShape)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            content.author.name.trim().take(1).ifBlank { "作" },
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onPrimaryContainer,
                            fontWeight = FontWeight.Bold
                        )
                        if (content.author.avatar.isNotBlank()) {
                            AsyncImage(
                                model = content.author.avatar,
                                contentDescription = null,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .matchParentSize()
                                    .clip(CircleShape)
                            )
                        }
                    }
                    Spacer(Modifier.width(7.dp))
                    Text(
                        content.author.name.ifBlank { "未知作者" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        color = colors.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                }

                Spacer(Modifier.height(11.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(13.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    val duration = formatDuration(content.duration)
                    if (duration.isNotBlank()) {
                        MetaItem(Icons.Rounded.Schedule, duration)
                    }
                    MetaItem(
                        Icons.Rounded.Hd,
                        when (content.type) {
                            ContentType.VIDEO -> selectedVideo?.displayLabel ?: content.qualityLabel
                            ContentType.IMAGE -> {
                                val w = content.imageWidths.firstOrNull() ?: 0
                                val h = content.imageHeights.firstOrNull() ?: 0
                                if (w > 0 && h > 0) "$w × $h" else "图片"
                            }
                            ContentType.LIVE -> "实况视频"
                        }
                    )
                    val shownVideoSize = if (content.type == ContentType.VIDEO) {
                        selectedVideo?.size ?: content.videoSize
                    } else {
                        content.videoSize
                    }
                    if (shownVideoSize > 0) {
                        MetaItem(Icons.Rounded.Storage, formatBytes(shownVideoSize))
                    }
                    when (content.type) {
                        ContentType.IMAGE -> MetaItem(
                            Icons.Rounded.PhotoLibrary,
                            "${content.images.size} 张图片"
                        )

                        ContentType.LIVE -> MetaItem(
                            Icons.Rounded.PhotoLibrary,
                            "${content.images.size} 图 · ${content.livePhotos.size} 视频"
                        )

                        ContentType.VIDEO -> Unit
                    }
                    if (content.engine.isNotBlank()) {
                        MetaItem(Icons.Rounded.AutoAwesome, content.engine)
                    }
                }

                if (content.type == ContentType.LIVE && !content.isOriginal) {
                    Spacer(Modifier.height(9.dp))
                    Surface(
                        shape = RoundedCornerShape(11.dp),
                        color = colors.errorContainer.copy(alpha = 0.62f)
                    ) {
                        Text(
                            text = "实况预览流：这里保存的是最高可用的实况预览流，可能带水印。",
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onErrorContainer,
                            lineHeight = 17.sp
                        )
                    }
                }

                if (content.type == ContentType.VIDEO && videoOptions.isNotEmpty()) {
                    Spacer(Modifier.height(13.dp))
                    Row(verticalAlignment = Alignment.Bottom) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "全部片源",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.onSurface
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                "当前能拿到的版本都在这里，按分辨率和大小自己选",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant
                            )
                        }
                        Text(
                            "共 ${videoOptions.size} 档",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        videoOptions.forEachIndexed { index, option ->
                            VideoOptionRow(
                                option = option,
                                selected = selectedVideo?.url == option.url,
                                onClick = { onSelectVideo(index) }
                            )
                        }
                    }
                }

                Spacer(Modifier.height(13.dp))
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(1.dp),
                    color = colors.outlineVariant.copy(alpha = 0.6f)
                ) {}
                Spacer(Modifier.height(14.dp))

                Button(
                    onClick = onDownload,
                    enabled = !checkingDuplicates,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(56.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary
                    ),
                    contentPadding = PaddingValues(horizontal = 16.dp)
                ) {
                    if (checkingDuplicates) {
                        CircularProgressIndicator(
                            color = colors.onPrimary,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(9.dp))
                        Text("检查重复文件…", style = MaterialTheme.typography.titleMedium)
                    } else {
                        Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                        Spacer(Modifier.width(8.dp))
                        Text(downloadButtonLabel(content, selectedVideo), style = MaterialTheme.typography.titleMedium)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    saveHint(content, selectedVideo),
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant.copy(alpha = 0.82f)
                )

                val galleryImages = if (content.images.isNotEmpty()) {
                    content.images.mapIndexed { index, url ->
                        content.imagePreviews.getOrNull(index)?.takeIf { it.isNotBlank() } ?: url
                    }
                } else {
                    content.livePhotos.map { it.image }.filter { it.isNotBlank() }
                }
                if (content.type != ContentType.VIDEO && galleryImages.isNotEmpty()) {
                    Spacer(Modifier.height(16.dp))
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(1.dp),
                        color = colors.outlineVariant.copy(alpha = 0.6f)
                    ) {}
                    Spacer(Modifier.height(13.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            "单张图片",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface
                        )
                        Spacer(Modifier.weight(1f))
                        Text(
                            "点图片看大图 · 右下角图标直接下载",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant
                        )
                    }
                    Spacer(Modifier.height(9.dp))
                    BoxWithConstraints(Modifier.fillMaxWidth()) {
                        val gap = 8.dp
                        val tileSize = (maxWidth - gap * 2) / 3f
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(gap),
                            verticalArrangement = Arrangement.spacedBy(gap),
                            maxItemsInEachRow = 3
                        ) {
                            galleryImages.forEachIndexed { index, imageUrl ->
                                GalleryTile(
                                    url = imageUrl,
                                    index = index,
                                    size = tileSize,
                                    onPreview = { onPreviewImage(index) },
                                    onDownload = { onDownloadImage(index) }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GalleryTile(
    url: String,
    index: Int,
    size: Dp,
    onPreview: () -> Unit,
    onDownload: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val context = LocalContext.current
    Box(
        modifier = Modifier
            .size(size)
            .clip(RoundedCornerShape(14.dp))
            .background(colors.surfaceVariant)
            .clickable(onClick = onPreview)
    ) {
        AsyncImage(
            model = ImageRequest.Builder(context)
                .data(url)
                .crossfade(150)
                .build(),
            contentDescription = "预览第 ${index + 1} 张图片",
            contentScale = ContentScale.Crop,
            modifier = Modifier.matchParentSize()
        )
        Box(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(6.dp)
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.55f))
                .padding(horizontal = 6.dp, vertical = 2.dp)
        ) {
            Text(
                "%02d".format(index + 1),
                color = Color.White,
                fontSize = 10.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(6.dp)
                .size(34.dp)
                .clip(CircleShape)
                .background(Color.White.copy(alpha = 0.94f))
                .clickable(onClick = onDownload),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                Icons.Rounded.Download,
                contentDescription = "下载第 ${index + 1} 张图片",
                tint = Color(0xFF17172B),
                modifier = Modifier.size(19.dp)
            )
        }
    }
}

@Composable
private fun ImagePreviewDialog(
    content: ParsedContent,
    initialIndex: Int,
    onClose: () -> Unit,
    onSave: (Int) -> Unit
) {
    val context = LocalContext.current
    val originals = remember(content) {
        if (content.images.isNotEmpty()) {
            content.images
        } else {
            content.livePhotos.map { it.image }.filter { it.isNotBlank() }
        }
    }
    val urls = remember(content) {
        if (content.images.isNotEmpty()) {
            content.images.indices.map { index ->
                content.imageFullPreviews.getOrNull(index)?.takeIf { it.isNotBlank() }
                    ?: content.imagePreviews.getOrNull(index)?.takeIf { it.isNotBlank() }
                    ?: content.images[index]
            }
        } else {
            content.livePhotos.map { it.image }.filter { it.isNotBlank() }
        }
    }
    if (urls.isEmpty() || originals.isEmpty()) return
    val safeInitial = initialIndex.coerceIn(0, urls.lastIndex)
    val pagerState = rememberPagerState(initialPage = safeInitial) { urls.size }
    val sizeStates = remember(content.key) { mutableStateMapOf<String, ImageSizeState>() }
    val currentPage = pagerState.currentPage
    LaunchedEffect(currentPage, content.key) {
        val originalUrl = originals.getOrNull(currentPage) ?: return@LaunchedEffect
        val cached = ImageSizeCache.get(originalUrl)
        if (cached != null) {
            sizeStates[originalUrl] = ImageSizeState.Ready(cached)
            return@LaunchedEffect
        }
        if (sizeStates[originalUrl] is ImageSizeState.Ready) return@LaunchedEffect
        sizeStates[originalUrl] = ImageSizeState.Loading
        val headers = buildMap {
            put(
                "User-Agent",
                "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/123.0.0.0 Safari/537.36"
            )
            put(
                "Referer",
                if (content.platform == Platform.DOUYIN) "https://www.douyin.com/"
                else "https://www.xiaohongshu.com/"
            )
        }
        val bytes = withContext(Dispatchers.IO) {
            Http.probeContentLength(originalUrl, headers)
        }
        if (bytes > 0) {
            ImageSizeCache.put(originalUrl, bytes)
            sizeStates[originalUrl] = ImageSizeState.Ready(bytes)
        } else {
            sizeStates[originalUrl] = ImageSizeState.Unknown
        }
    }

    Dialog(
        onDismissRequest = onClose,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
        ) {
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(top = 56.dp, bottom = 180.dp),
                beyondViewportPageCount = 1
            ) { page ->
                AsyncImage(
                    model = ImageRequest.Builder(context)
                        .data(urls[page])
                        .crossfade(150)
                        .build(),
                    contentDescription = "第 ${page + 1} 张图片预览",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxSize()
                )
            }
            Row(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onClose) {
                    Icon(
                        Icons.Rounded.Close,
                        contentDescription = "关闭预览",
                        tint = Color.White
                    )
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color.Black.copy(alpha = 0.55f)
                ) {
                    Text(
                        "${pagerState.currentPage + 1} / ${urls.size}",
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        color = Color.White,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.width(6.dp))
            }
            Column(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 22.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    content.title.ifBlank { "未命名作品" },
                    color = Color.White,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))
                val originalUrl = originals.getOrNull(currentPage).orEmpty()
                val width = content.imageWidths.getOrNull(currentPage) ?: 0
                val height = content.imageHeights.getOrNull(currentPage) ?: 0
                val resolutionText = if (width > 0 && height > 0) "$width × $height" else "分辨率未知"
                val sizeText = when (val sizeState = sizeStates[originalUrl]) {
                    is ImageSizeState.Ready -> formatBytes(sizeState.bytes)
                    ImageSizeState.Unknown -> "大小未知"
                    else -> "大小获取中…"
                }
                Text(
                    "$resolutionText · $sizeText",
                    color = Color.White.copy(alpha = 0.86f),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium
                )
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = { onSave(pagerState.currentPage) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White,
                        contentColor = Color(0xFF17172B)
                    )
                ) {
                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "保存图片（第 ${pagerState.currentPage + 1} 张）",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                }
                Spacer(Modifier.height(7.dp))
                Text(
                    "左右滑动切换 · 保存当前图片",
                    color = Color.White.copy(alpha = 0.72f),
                    style = MaterialTheme.typography.labelSmall
                )
            }
        }
    }
}

private sealed interface ImageSizeState {
    data object Loading : ImageSizeState
    data class Ready(val bytes: Long) : ImageSizeState
    data object Unknown : ImageSizeState
}

@Composable
private fun VideoOptionRow(option: VideoOption, selected: Boolean, onClick: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(15.dp),
        color = if (selected) colors.primaryContainer.copy(alpha = 0.44f)
        else colors.surfaceVariant.copy(alpha = 0.38f),
        border = BorderStroke(
            if (selected) 1.5.dp else 1.dp,
            if (selected) colors.primary else colors.outlineVariant.copy(alpha = 0.7f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(15.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.padding(start = 6.dp, end = 12.dp, top = 8.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            RadioButton(selected = selected, onClick = null, modifier = Modifier.size(38.dp))
            Spacer(Modifier.width(2.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    option.displayLabel,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = if (option.watermarked) colors.error else colors.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    videoOptionMetaLine(option),
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    lineHeight = 16.sp
                )
            }
        }
    }
}

private fun videoOptionMetaLine(option: VideoOption): String = buildList {
    add(option.resolutionLabel)
    add(if (option.size > 0) formatBytes(option.size) else "大小未知")
    if (option.codecLabel.isNotBlank()) add(option.codecLabel)
    if (option.bitrate > 0) {
        add(String.format(Locale.US, "%.1f Mbps", option.bitrate / 1_000_000.0))
    }
    if (option.source.isNotBlank()) add(option.source)
}.joinToString(" · ")

private fun downloadButtonLabel(content: ParsedContent, selectedVideo: VideoOption?): String = when (content.type) {
    ContentType.VIDEO -> {
        val label = selectedVideo?.displayLabel ?: content.qualityLabel
        val size = selectedVideo?.size ?: content.videoSize
        if (size > 0) "下载${label}（${formatBytes(size)}）" else "下载${label}"
    }
    ContentType.IMAGE -> "下载全部图片（${content.images.size} 张）"
    ContentType.LIVE -> "下载实况 · ${content.images.size} 图 ${content.livePhotos.size} 视频"
}

private fun saveHint(content: ParsedContent, selectedVideo: VideoOption?): String {
    if (content.type != ContentType.VIDEO) {
        return "直接保存源文件 · 不做二次压缩 · 校验下载字节数"
    }
    if (selectedVideo == null) {
        return "直接保存源文件 · 不做二次压缩 · 校验下载字节数"
    }
    return when {
        selectedVideo.watermarked ->
            "所选片源带水印 · 只下载这一档，不自动改用其他片源"

        else -> "已选 ${selectedVideo.displayLabel} · 不转码不二次压缩 · 只下载这一档"
    }
}

@Composable
private fun BadgePill(text: String, container: Color, content: Color) {
    Surface(shape = RoundedCornerShape(50), color = container) {
        Text(
            text,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            color = content,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold
        )
    }
}

@Composable
private fun MetaItem(icon: ImageVector, text: String) {
    val colors = MaterialTheme.colorScheme
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            icon,
            contentDescription = null,
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(15.dp)
        )
        Spacer(Modifier.width(4.dp))
        Text(
            text,
            style = MaterialTheme.typography.labelMedium,
            color = colors.onSurfaceVariant,
            maxLines = 1
        )
    }
}

@Composable
private fun DownloadPanel(
    snapshot: DownloadSnapshot,
    onCancel: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = MaterialTheme.colorScheme
    val running = snapshot.phase == DownloadPhase.RUNNING
    val (container, content) = when (snapshot.phase) {
        DownloadPhase.SUCCESS -> colors.secondaryContainer to colors.onSecondaryContainer
        DownloadPhase.FAILED -> colors.errorContainer to colors.onErrorContainer
        DownloadPhase.CANCELLED, DownloadPhase.PARTIAL -> colors.surfaceVariant to colors.onSurface
        DownloadPhase.RUNNING -> colors.surface to colors.onSurface
    }
    Surface(
        shape = RoundedCornerShape(24.dp),
        color = container,
        border = if (running) BorderStroke(1.dp, colors.outlineVariant.copy(alpha = 0.8f)) else null
    ) {
        Column(Modifier.padding(start = 16.dp, end = 16.dp, top = 14.dp, bottom = 14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = when (snapshot.phase) {
                        DownloadPhase.RUNNING -> Icons.Rounded.Download
                        DownloadPhase.SUCCESS -> Icons.Rounded.CheckCircle
                        DownloadPhase.FAILED -> Icons.Rounded.ErrorOutline
                        DownloadPhase.CANCELLED -> Icons.Rounded.Close
                        DownloadPhase.PARTIAL -> Icons.Rounded.Info
                    },
                    contentDescription = null,
                    tint = content,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        when (snapshot.phase) {
                            DownloadPhase.RUNNING -> "正在下载"
                            DownloadPhase.SUCCESS -> "下载完成"
                            DownloadPhase.PARTIAL -> "部分文件未下载成功"
                            DownloadPhase.FAILED -> "下载失败"
                            DownloadPhase.CANCELLED -> "已取消下载"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = content
                    )
                    Text(
                        snapshot.title,
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.75f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!running) {
                    IconButton(onClick = onDismiss, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.Close,
                            contentDescription = "关闭下载提示",
                            tint = content.copy(alpha = 0.72f),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
            if (running) {
                Spacer(Modifier.height(12.dp))
                LinearProgressIndicator(
                    progress = { snapshot.progress },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(RoundedCornerShape(4.dp)),
                    color = colors.primary,
                    trackColor = colors.primaryContainer.copy(alpha = 0.7f)
                )
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${(snapshot.progress * 100).toInt()}% · ${formatBytes(snapshot.downloadedBytes)}",
                        style = MaterialTheme.typography.labelMedium,
                        color = content
                    )
                    Spacer(Modifier.weight(1f))
                    Text(
                        "${snapshot.doneFiles}/${snapshot.totalFiles} 个文件",
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.72f)
                    )
                }
                if (!snapshot.currentName.isNullOrBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        snapshot.currentName,
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.72f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        snapshot.message.orEmpty(),
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.72f),
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onCancel) {
                        Text("取消", color = content)
                    }
                }
            } else {
                Spacer(Modifier.height(6.dp))
                Text(
                    snapshot.message.orEmpty(),
                    style = MaterialTheme.typography.bodySmall,
                    color = content
                )
                if (snapshot.phase == DownloadPhase.PARTIAL || snapshot.phase == DownloadPhase.FAILED) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        "可到下载记录查看已保存的文件名",
                        style = MaterialTheme.typography.labelSmall,
                        color = content.copy(alpha = 0.7f)
                    )
                }
            }
        }
    }
}
