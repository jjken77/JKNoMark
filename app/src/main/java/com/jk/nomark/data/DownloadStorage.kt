package com.jk.nomark.data

import android.content.Context
import android.net.Uri
import android.provider.MediaStore
import androidx.documentfile.provider.DocumentFile

/**
 * Destination-directory helpers.
 *
 * The default directory is Download/JK无水印. On Android 10+ it is written
 * through MediaStore.Downloads (RELATIVE_PATH), which creates the folder
 * automatically without any storage permission. A user-selected SAF tree is
 * still supported as a custom location.
 */
object DownloadStorage {
    const val DEFAULT_DIR_TITLE = "Download/JK无水印"
    const val DEFAULT_RELATIVE_PATH = "Download/JK无水印/"
    const val DEFAULT_DIR_URI = ""

    fun isDefault(dirUri: String?): Boolean = dirUri.isNullOrBlank()

    fun displayName(dirUri: String?, savedName: String?): String =
        if (isDefault(dirUri)) DEFAULT_DIR_TITLE
        else savedName?.takeIf { it.isNotBlank() } ?: "已选目录"

    /**
     * File names already present in the destination, for duplicate checking.
     * null means a custom SAF directory cannot be accessed.
     */
    fun listNames(context: Context, dirUri: String?): Set<String>? {
        if (isDefault(dirUri)) {
            return try {
                queryDefaultNames(context)
            } catch (_: Exception) {
                emptySet()
            }
        }
        return try {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(dirUri))
            if (tree == null || !tree.isDirectory) null
            else tree.listFiles().mapNotNull { it.name }.toSet()
        } catch (_: Exception) {
            null
        }
    }

    private fun queryDefaultNames(context: Context): Set<String> {
        val names = mutableSetOf<String>()
        context.contentResolver.query(
            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
            arrayOf(MediaStore.Downloads.DISPLAY_NAME),
            "${MediaStore.Downloads.RELATIVE_PATH} = ?",
            arrayOf(DEFAULT_RELATIVE_PATH),
            null
        )?.use { cursor ->
            val idx = cursor.getColumnIndex(MediaStore.Downloads.DISPLAY_NAME)
            if (idx >= 0) {
                while (cursor.moveToNext()) {
                    cursor.getString(idx)?.takeIf { it.isNotBlank() }?.let { names.add(it) }
                }
            }
        }
        return names
    }
}
