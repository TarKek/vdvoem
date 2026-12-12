package app.vdvoem.feature.voice.data

import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

interface VoiceNotesRepository {
    val notes: Flow<List<VoiceNote>>
    suspend fun save(note: VoiceNote)
    suspend fun delete(note: VoiceNote)
}

/** Только локальные метаданные; имя DataStore и ключ совместимы с Android до KMP. */
class VoiceNoteStore(context: PlatformContext, private val files: VoiceFiles) : VoiceNotesRepository {
    private val preferences = preferencesDataStore(context, STORE_NAME)

    override val notes: Flow<List<VoiceNote>> = preferences.data
        .map { VoiceNoteMetadata.parse(it[notesKey]) }

    override suspend fun save(note: VoiceNote) {
        preferences.edit { values ->
            val updated = (VoiceNoteMetadata.parse(values[notesKey]).filterNot { it.id == note.id } + note)
                .sortedByDescending { it.createdAt }
            values[notesKey] = VoiceNoteMetadata.serialize(updated)
        }
    }

    override suspend fun delete(note: VoiceNote) {
        // При ошибке удаления файла метаданные остаются, чтобы действие можно было повторить.
        files.delete(note.filePath)
        preferences.edit { values ->
            values[notesKey] = VoiceNoteMetadata.serialize(
                VoiceNoteMetadata.parse(values[notesKey]).filterNot { it.id == note.id }
            )
        }
    }

    companion object {
        const val STORE_NAME = "voice_notes"
        const val DIR_NAME = "voice"
        private val notesKey = stringPreferencesKey("notes_json")
    }
}
