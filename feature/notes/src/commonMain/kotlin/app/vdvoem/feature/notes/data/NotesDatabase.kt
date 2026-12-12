package app.vdvoem.feature.notes.data

import androidx.room.Database
import androidx.room.ConstructedBy
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor

/**
 * Отдельная база модуля заметок: один файл, одна таблица, никакой связи с `vdvoem.db`.
 * Так личные записи физически не попадают в общую схему и в бэкап пары.
 */
@Database(
    entities = [NoteEntity::class],
    version = 1,
    exportSchema = false
)
@ConstructedBy(NotesDatabaseConstructor::class)
abstract class NotesDatabase : RoomDatabase() {
    abstract fun noteDao(): NoteDao

    companion object {
        const val NAME = "vdvoem_notes.db"
    }
}

@Suppress("NO_ACTUAL_FOR_EXPECT")
expect object NotesDatabaseConstructor : RoomDatabaseConstructor<NotesDatabase> {
    override fun initialize(): NotesDatabase
}
