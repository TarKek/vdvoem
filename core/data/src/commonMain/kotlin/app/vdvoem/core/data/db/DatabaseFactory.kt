package app.vdvoem.core.data.db

import androidx.room.RoomDatabase
import androidx.room.immediateTransaction
import androidx.room.useWriterConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import app.vdvoem.core.data.platform.PlatformContext

/** Открывает прежнюю vdvoem.db со всеми миграциями, без destructive fallback. */
expect fun createDatabase(context: PlatformContext): VdvoemDatabase

internal fun RoomDatabase.Builder<VdvoemDatabase>.configureDatabase(): RoomDatabase.Builder<VdvoemDatabase> =
    addMigrations(
        VdvoemDatabase.MIGRATION_1_2,
        VdvoemDatabase.MIGRATION_2_3,
        VdvoemDatabase.MIGRATION_3_4,
        VdvoemDatabase.MIGRATION_4_5,
        VdvoemDatabase.MIGRATION_5_6,
        VdvoemDatabase.MIGRATION_6_7,
        VdvoemDatabase.MIGRATION_7_8,
        VdvoemDatabase.MIGRATION_8_9,
        VdvoemDatabase.MIGRATION_9_10,
        VdvoemDatabase.MIGRATION_10_11,
        VdvoemDatabase.MIGRATION_11_12,
        VdvoemDatabase.MIGRATION_12_13,
        VdvoemDatabase.MIGRATION_13_14,
        VdvoemDatabase.MIGRATION_14_15,
        VdvoemDatabase.MIGRATION_15_16,
        VdvoemDatabase.MIGRATION_16_17,
        VdvoemDatabase.MIGRATION_17_18,
        VdvoemDatabase.MIGRATION_18_19
    )
        .setDriver(BundledSQLiteDriver())

/** Общая транзакция для репозиториев и восстановления резервной копии. */
suspend fun <R> VdvoemDatabase.withTransaction(block: suspend () -> R): R =
    useWriterConnection { connection ->
        connection.immediateTransaction { block() }
    }
