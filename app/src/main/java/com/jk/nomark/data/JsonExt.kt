package com.jk.nomark.data

import org.json.JSONArray
import org.json.JSONObject

/** JSONObject.optString returns "null" for JSON null, so use this everywhere. */
fun JSONObject.text(key: String): String {
    if (!has(key) || isNull(key)) return ""
    return optString(key, "")
}

fun JSONObject.numeric(key: String, fallback: Double = 0.0): Double {
    if (!has(key) || isNull(key)) return fallback
    return optDouble(key, fallback)
}

fun JSONArray?.objects(): List<JSONObject> {
    if (this == null) return emptyList()
    val out = ArrayList<JSONObject>(length())
    for (i in 0 until length()) {
        optJSONObject(i)?.let { out.add(it) }
    }
    return out
}

fun JSONArray?.strings(): List<String> {
    if (this == null) return emptyList()
    val out = ArrayList<String>(length())
    for (i in 0 until length()) {
        val s = optString(i, "")
        if (s.isNotBlank()) out.add(s)
    }
    return out
}

fun JSONObject.textList(key: String): List<String> = optJSONArray(key)?.strings().orEmpty()
