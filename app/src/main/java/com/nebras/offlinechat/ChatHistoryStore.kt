package com.nebras.offlinechat

import android.content.Context
import org.json.JSONArray

/**
 * تخزين سجل المحادثة محلياً على الهاتف باستخدام SharedPreferences.
 * لا تُرسل هذه البيانات إلى أي خادم.
 */
class ChatHistoryStore(context: Context) {
    private val preferences = context.getSharedPreferences(
        "nebras_chat_history",
        Context.MODE_PRIVATE
    )

    fun load(): List<String> {
        val raw = preferences.getString(KEY_MESSAGES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            buildList {
                for (index in 0 until array.length()) {
                    val item = array.optString(index, "")
                    if (item.isNotBlank()) add(item)
                }
            }.takeLast(MAX_MESSAGES)
        } catch (_: Exception) {
            emptyList()
        }
    }

    fun append(message: String): List<String> {
        val updated = (load() + message).takeLast(MAX_MESSAGES)
        val array = JSONArray()
        updated.forEach(array::put)
        preferences.edit().putString(KEY_MESSAGES, array.toString()).apply()
        return updated
    }

    fun clear() {
        preferences.edit().remove(KEY_MESSAGES).remove("conversations").apply()
    }

    companion object {
        private const val KEY_MESSAGES = "messages"
        private const val MAX_MESSAGES = 500
    }
}
