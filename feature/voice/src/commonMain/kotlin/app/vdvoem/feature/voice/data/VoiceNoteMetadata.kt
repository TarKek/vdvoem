package app.vdvoem.feature.voice.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put

/** Формат прежнего Android-хранилища: имена полей и строки путей не меняются. */
internal object VoiceNoteMetadata {
    fun parse(raw: String?): List<VoiceNote> {
        if (raw.isNullOrBlank()) return emptyList()
        val array = runCatching { Json.parseToJsonElement(raw) as? JsonArray }.getOrNull()
            ?: return emptyList()
        return array.mapNotNull { element ->
            val item = element as? JsonObject ?: return@mapNotNull null
            val id = item.string("id")
            val path = item.string("path")
            if (id.isBlank() || path.isBlank()) return@mapNotNull null
            VoiceNote(
                id = id,
                title = item.string("title"),
                filePath = path,
                durationMs = item.long("duration"),
                createdAt = item.long("createdAt")
            )
        }
    }

    fun serialize(notes: List<VoiceNote>): String = buildJsonArray {
        notes.forEach { note ->
            add(buildJsonObject {
                put("id", note.id)
                put("title", note.title)
                put("path", note.filePath)
                put("duration", note.durationMs)
                put("createdAt", note.createdAt)
            })
        }
    }.toString()

    private fun JsonObject.string(key: String): String =
        (get(key) as? JsonPrimitive)?.contentOrNull.orEmpty()

    private fun JsonObject.long(key: String): Long {
        val raw = string(key)
        return raw.toLongOrNull() ?: raw.toDoubleOrNull()?.toLong() ?: 0L
    }
}
