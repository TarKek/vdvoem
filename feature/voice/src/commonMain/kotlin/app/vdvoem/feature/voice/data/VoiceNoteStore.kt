package app.vdvoem.feature.voice.data

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.preferencesDataStore
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

interface VoiceNotesRepository {
    val notes: Flow<List<VoiceNote>>
    suspend fun save(note: VoiceNote)
    suspend fun delete(note: VoiceNote)
}

/** Только локальные метаданные; имя DataStore и ключ совместимы с Android до KMP. */
class VoiceNoteStore internal constructor(
    private val preferences: DataStore<Preferences>,
    private val files: VoiceFiles
) : VoiceNotesRepository {
    constructor(context: PlatformContext, files: VoiceFiles) : this(preferencesDataStore(context, STORE_NAME), files)

    private val writes = Mutex()

    override val notes: Flow<List<VoiceNote>> = preferences.data
        .map { VoiceNoteMetadata.parse(it[notesKey]) }

    override suspend fun save(note: VoiceNote) {
        val caller = currentCoroutineContext()
        // Дожидаемся результата DataStore даже при отмене: запись могла уже попасть на диск.
        withContext(NonCancellable) {
            writes.withLock {
                try {
                    caller.ensureActive()
                    preferences.edit { values ->
                        caller.ensureActive()
                        val updated = VoiceNoteMetadata.parse(values[notesKey]).filterNot { it.id == note.id } + note
                        values[notesKey] = VoiceNoteMetadata.serialize(updated.sortedByDescending { it.createdAt })
                    }
                } catch (failure: Exception) {
                    try {
                        if (notes.first().none { it.filePath == note.filePath }) files.delete(note.filePath)
                    } catch (cleanup: Exception) {
                        failure.addSuppressed(cleanup)
                    }
                    throw failure
                }
            }
        }
        caller.ensureActive()
    }

    override suspend fun delete(note: VoiceNote) {
        writes.withLock {
            withContext(NonCancellable) {
                val current = notes.first()
                val stored = current.firstOrNull { it.id == note.id && it.filePath == note.filePath }
                    ?: return@withContext
                val remaining = current - stored
                try {
                    preferences.edit { it[notesKey] = VoiceNoteMetadata.serialize(remaining) }
                    if (remaining.none { it.filePath == stored.filePath }) files.delete(stored.filePath)
                } catch (failure: Exception) {
                    // При ошибке возвращаем запись, чтобы удаление можно было повторить.
                    try {
                        if (notes.first() == remaining) {
                            preferences.edit { it[notesKey] = VoiceNoteMetadata.serialize(current) }
                        }
                    } catch (restore: Exception) {
                        failure.addSuppressed(restore)
                    }
                    throw failure
                }
            }
        }
    }

    companion object {
        const val STORE_NAME = "voice_notes"
        const val DIR_NAME = "voice"
        private val notesKey = stringPreferencesKey("notes_json")
    }
}
