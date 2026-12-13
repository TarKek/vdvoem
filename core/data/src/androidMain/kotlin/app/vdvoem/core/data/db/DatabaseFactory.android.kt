package app.vdvoem.core.data.db

import androidx.room.Room
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.databasePath

actual fun createDatabase(context: PlatformContext): VdvoemDatabase =
    Room.databaseBuilder<VdvoemDatabase>(
        context = context.applicationContext,
        name = databasePath(context, VdvoemDatabase.NAME)
    ).configureDatabase().build()
