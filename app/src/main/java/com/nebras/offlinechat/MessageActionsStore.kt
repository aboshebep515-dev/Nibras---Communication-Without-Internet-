package com.nebras.offlinechat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

data class NebrasMessage(
    val id: String,
    val text: String,
    val createdAt: Long,
    val favorite: Boolean = false,
    val pinned: Boolean = false,
    val hidden: Boolean = false,
    val deleteAt: Long? = null
)

class MessageActionsStore(context: Context) {
    private val prefs = context.getSharedPreferences("nebras_message_actions", Context.MODE_PRIVATE)

    @Synchronized fun load(): List<NebrasMessage> {
        val raw = prefs.getString(KEY, null) ?: return emptyList()
        val now = System.currentTimeMillis()
        val result = mutableListOf<NebrasMessage>()
        try {
            val array = JSONArray(raw)
            for (i in 0 until array.length()) {
                val item = array.getJSONObject(i)
                val deleteAt = if (item.isNull("deleteAt")) null else item.optLong("deleteAt")
                if (deleteAt != null && deleteAt <= now) continue
                result.add(
                    NebrasMessage(
                        id = item.optString("id"),
                        text = item.optString("text"),
                        createdAt = item.optLong("createdAt"),
                        favorite = item.optBoolean("favorite"),
                        pinned = item.optBoolean("pinned"),
                        hidden = item.optBoolean("hidden"),
                        deleteAt = deleteAt
                    )
                )
            }
        } catch (_: Exception) { }
        save(result)
        return result
    }

    @Synchronized fun add(text: String): NebrasMessage {
        val item = NebrasMessage(
            id = "${System.currentTimeMillis()}-${(0..999999).random()}",
            text = text,
            createdAt = System.currentTimeMillis()
        )
        save((load() + item).takeLast(MAX_ITEMS))
        return item
    }

    @Synchronized fun update(id: String, transform: (NebrasMessage) -> NebrasMessage) {
        save(load().map { if (it.id == id) transform(it) else it })
    }

    @Synchronized fun delete(id: String) {
        save(load().filterNot { it.id == id })
    }

    @Synchronized fun clear() {
        prefs.edit().remove(KEY).apply()
    }

    private fun save(items: List<NebrasMessage>) {
        val array = JSONArray()
        items.forEach { item ->
            array.put(JSONObject().apply {
                put("id", item.id)
                put("text", item.text)
                put("createdAt", item.createdAt)
                put("favorite", item.favorite)
                put("pinned", item.pinned)
                put("hidden", item.hidden)
                if (item.deleteAt == null) put("deleteAt", JSONObject.NULL)
                else put("deleteAt", item.deleteAt)
            })
        }
        prefs.edit().putString(KEY, array.toString()).apply()
    }

    companion object {
        private const val KEY = "messages_v1"
        private const val MAX_ITEMS = 500
    }
}
