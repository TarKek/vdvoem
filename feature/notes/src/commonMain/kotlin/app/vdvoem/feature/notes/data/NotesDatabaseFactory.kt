package app.vdvoem.feature.notes.data

import androidx.room.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.databasePath
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.IO

expect fun createNotesDatabase(context: PlatformContext): NotesDatabase

internal fun RoomDatabase.Builder<NotesDatabase>.configureNotesDatabase() =
    setDriver(BundledSQLiteDriver()).setQueryCoroutineContext(Dispatchers.IO)
