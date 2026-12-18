package com.citigen.reader.data.repository

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

data class GeneralAiNote(
    val id: String,
    val title: String,
    val content: String,
    val engineLabel: String,
    val createdAtMillis: Long,
)

class GeneralAiNotesStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("citigen_general_ai_notes", Context.MODE_PRIVATE)
    private val _notes = MutableStateFlow(load())
    val notes: StateFlow<List<GeneralAiNote>> = _notes.asStateFlow()

    fun add(title: String, content: String, engineLabel: String) {
        val cleanBody = content.trim()
        if (cleanBody.isEmpty()) return
        val note = GeneralAiNote(
            id = UUID.randomUUID().toString(),
            title = title.trim().ifBlank { "AI Note" },
            content = cleanBody,
            engineLabel = engineLabel.ifBlank { "AI Assistant" },
            createdAtMillis = System.currentTimeMillis(),
        )
        val updated = (listOf(note) + _notes.value).take(200)
        persist(updated)
        _notes.value = updated
    }

    fun delete(id: String) {
        val updated = _notes.value.filterNot { it.id == id }
        persist(updated)
        _notes.value = updated
    }

    private fun load(): List<GeneralAiNote> {
        val raw = prefs.getString("notes_json", null) ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val o = arr.optJSONObject(i) ?: continue
                    val body = o.optString("content", "")
                    if (body.isBlank()) continue
                    add(
                        GeneralAiNote(
                            id = o.optString("id", UUID.randomUUID().toString()),
                            title = o.optString("title", "AI Note"),
                            content = body,
                            engineLabel = o.optString("engineLabel", "AI Assistant"),
                            createdAtMillis = o.optLong("createdAtMillis", 0L),
                        ),
                    )
                }
            }
        }.getOrDefault(emptyList())
    }

    private fun persist(list: List<GeneralAiNote>) {
        val arr = JSONArray()
        list.forEach { n ->
            arr.put(
                JSONObject()
                    .put("id", n.id)
                    .put("title", n.title)
                    .put("content", n.content)
                    .put("engineLabel", n.engineLabel)
                    .put("createdAtMillis", n.createdAtMillis),
            )
        }
        prefs.edit().putString("notes_json", arr.toString()).apply()
    }
}
