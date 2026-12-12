package app.vdvoem.feature.notes.data

import androidx.room.Room
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.databasePath
import app.vdvoem.core.data.platform.unwrapPlatformContext

actual fun createNotesDatabase(context: PlatformContext): NotesDatabase =
    Room.databaseBuilder<NotesDatabase>(
        context = unwrapPlatformContext(context),
        name = databasePath(context, NotesDatabase.NAME),
        factory = { NotesDatabaseConstructor.initialize() }
    ).configureNotesDatabase().build()
