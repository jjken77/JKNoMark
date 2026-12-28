package com.jk.nomark.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray

object AppPrefs {
    private const val NAME = "jk_nomark_prefs"
    private const val KEY_AUTO_CLIPBOARD = "auto_clipboard"
    private const val KEY_DIR_URI = "save_dir_uri"
    private const val KEY_DIR_NAME = "save_dir_name"
    private const val KEY_DIR_SCHEMA = "save_dir_schema"
    private const val DIR_SCHEMA_DEFAULT_DOWNLOAD = 2
    private const val KEY_HISTORY = "history"

    private lateinit var sp: SharedPreferences
    private val lock = Any()
    private val _history = MutableStateFlow<List<DownloadRecord>>(emptyList())
    val history = _history.asStateFlow()

    fun init(context: Context) {
        if (::sp.isInitialized) return
        sp = context.applicationContext.getSharedPreferences(NAME, Context.MODE_PRIVATE)
        // v1.0.2: switch existing installs to the default Download/JK无水印 directory.
        // The MediaStore-backed default needs no SAF grant; users can still pick a custom folder later.
        if (sp.getInt(KEY_DIR_SCHEMA, 0) < DIR_SCHEMA_DEFAULT_DOWNLOAD) {
            sp.edit()
                .remove(KEY_DIR_URI)
                .remove(KEY_DIR_NAME)
                .putInt(KEY_DIR_SCHEMA, DIR_SCHEMA_DEFAULT_DOWNLOAD)
                .apply()
        }
        // v1.0.8: online mode/endpoint settings were removed.
        if (sp.contains("parse_mode") || sp.contains("endpoint_template")) {
            sp.edit().remove("parse_mode").remove("endpoint_template").apply()
        }
        _history.value = readHistory()
    }

    fun settings(): AppSettings = AppSettings(
        autoClipboard = sp.getBoolean(KEY_AUTO_CLIPBOARD, true),
        saveDirUri = sp.getString(KEY_DIR_URI, null),
        saveDirName = sp.getString(KEY_DIR_NAME, null)
    )

    fun saveAutoClipboard(enabled: Boolean) {
        sp.edit().putBoolean(KEY_AUTO_CLIPBOARD, enabled).apply()
    }

    fun saveDir(uri: String?, name: String?) {
        sp.edit().putString(KEY_DIR_URI, uri).putString(KEY_DIR_NAME, name).apply()
    }

    private fun readHistory(): List<DownloadRecord> {
        val raw = sp.getString(KEY_HISTORY, null) ?: return emptyList()
        return try {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let { DownloadRecord.fromJson(it) }?.let { add(it) }
                }
            }
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun persistHistory() {
        val arr = JSONArray()
        _history.value.forEach { arr.put(it.toJson()) }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    fun addRecord(record: DownloadRecord) {
        synchronized(lock) {
            _history.value = (listOf(record) + _history.value).take(200)
            persistHistory()
        }
    }

    fun removeRecord(id: String) {
        synchronized(lock) {
            _history.value = _history.value.filterNot { it.id == id }
            persistHistory()
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            _history.value = emptyList()
            persistHistory()
        }
    }
}
