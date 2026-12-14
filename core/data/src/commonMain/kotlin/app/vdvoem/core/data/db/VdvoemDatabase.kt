package app.vdvoem.core.data.db

import androidx.room.ConstructedBy
import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.RoomDatabaseConstructor
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

@Database(
    entities = [
        PairEntity::class,
        EventEntity::class,
        WishEntity::class,
        GiftEntity::class,
        PokeEntity::class,
        QuizScoreEntity::class,
        LessonEntity::class,
        TaskEntity::class,
        CycleDayEntity::class,
        CyclePeriodEntity::class,
        CycleSettingsEntity::class,
        CycleForecastSettingsEntity::class,
        DiaryEntryEntity::class,
        DiaryReminderEntity::class,
        PartnerPreferencesEntity::class,
        PairEntryEntity::class
    ],
    version = 19,
    exportSchema = true
)
@ConstructedBy(VdvoemDatabaseConstructor::class)
@TypeConverters(CycleConverters::class)
abstract class VdvoemDatabase : RoomDatabase() {
    abstract fun pairDao(): PairDao
    abstract fun eventDao(): EventDao
    abstract fun wishDao(): WishDao
    abstract fun giftDao(): GiftDao
    abstract fun pokeDao(): PokeDao
    abstract fun quizScoreDao(): QuizScoreDao
    abstract fun lessonDao(): LessonDao
    abstract fun taskDao(): TaskDao
    abstract fun cycleDayDao(): CycleDayDao
    abstract fun cyclePeriodDao(): CyclePeriodDao
    abstract fun cycleSettingsDao(): CycleSettingsDao
    abstract fun cycleForecastSettingsDao(): CycleForecastSettingsDao
    abstract fun diaryDao(): DiaryDao
    abstract fun diaryReminderDao(): DiaryReminderDao
    abstract fun partnerPreferencesDao(): PartnerPreferencesDao
    abstract fun pairEntryDao(): PairEntryDao

    companion object {
        const val NAME = "vdvoem.db"

        /** v1 → v2: желания и подарки. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `wishes` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `priceEstimate` INTEGER,
                        `status` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `gifts` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `note` TEXT NOT NULL,
                        `budget` INTEGER,
                        `status` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v2 → v3: дни рождения партнёров. */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `pair` ADD COLUMN `birthdayA` INTEGER")
                db.execSQL("ALTER TABLE `pair` ADD COLUMN `birthdayB` INTEGER")
            }
        }

        /** v3 → v4: сердечки, которые теперь синхронизируются. */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pokes` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v4 → v5: результаты тестов, чтобы партнёр видел их тоже. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `quiz_scores` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `quizId` TEXT NOT NULL,
                        `percent` INTEGER NOT NULL,
                        `passedAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v5 → v6: расписание уроков. */
        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `lessons` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `subject` TEXT NOT NULL,
                        `weekday` INTEGER NOT NULL,
                        `startMinute` INTEGER NOT NULL,
                        `endMinute` INTEGER NOT NULL,
                        `room` TEXT NOT NULL,
                        `teacher` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /**
         * v6 → v7: приоритет, ссылка и «сюрприз» у желаний, ссылка на желание у подарка.
         *
         * Дефолты в ALTER обязаны совпадать с `@ColumnInfo(defaultValue = …)` в сущностях,
         * иначе Room не примет миграцию при проверке схемы.
         */
        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `wishes` ADD COLUMN `priority` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `wishes` ADD COLUMN `url` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `wishes` ADD COLUMN `surprise` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `wishes` ADD COLUMN `owner_device_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `gifts` ADD COLUMN `wish_id` TEXT")
            }
        }

        /**
         * v7 → v8: трекер цикла — дни и настройки пары.
         *
         * Дефолты колонок обязаны совпадать с `@ColumnInfo(defaultValue = …)`
         * в [CycleDayEntity] и [CycleSettingsEntity].
         */
        val MIGRATION_7_8 = object : Migration(7, 8) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cycle_days` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `dateMillis` INTEGER NOT NULL,
                        `period` INTEGER NOT NULL DEFAULT 0,
                        `flow` TEXT NOT NULL DEFAULT 'NONE',
                        `symptoms` TEXT NOT NULL DEFAULT '',
                        `mood` TEXT NOT NULL DEFAULT '',
                        `weight` REAL,
                        `note` TEXT NOT NULL DEFAULT '',
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cycle_settings` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `cycleLength` INTEGER NOT NULL DEFAULT 28,
                        `periodLength` INTEGER NOT NULL DEFAULT 5,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v8 → v9: приватность подарков-сюрпризов и фактические даты покупки/вручения. */
        val MIGRATION_8_9 = object : Migration(8, 9) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `gifts` ADD COLUMN `surprise` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `gifts` ADD COLUMN `owner_device_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `gifts` ADD COLUMN `bought_at` INTEGER")
                db.execSQL("ALTER TABLE `gifts` ADD COLUMN `given_at` INTEGER")
                db.execSQL("UPDATE `gifts` SET `bought_at` = `updatedAt` WHERE `status` IN ('BOUGHT', 'GIVEN')")
                db.execSQL("UPDATE `gifts` SET `given_at` = `updatedAt` WHERE `status` = 'GIVEN'")
            }
        }

        /** v9 → v10: date-only значения переезжают с локальной на UTC-полночь. */
        val MIGRATION_9_10 = object : Migration(9, 10) {
            override fun migrate(db: SQLiteConnection) {
                fun utcMidnight(column: String) =
                    "(CAST(strftime('%s', `$column` / 1000, 'unixepoch', 'localtime', 'start of day') AS INTEGER) * 1000)"
                db.execSQL("UPDATE `pair` SET `sinceMillis` = ${utcMidnight("sinceMillis")}")
                db.execSQL("UPDATE `pair` SET `birthdayA` = ${utcMidnight("birthdayA")} WHERE `birthdayA` IS NOT NULL")
                db.execSQL("UPDATE `pair` SET `birthdayB` = ${utcMidnight("birthdayB")} WHERE `birthdayB` IS NOT NULL")
                db.execSQL("UPDATE `events` SET `dateMillis` = ${utcMidnight("dateMillis")}")
                db.execSQL("UPDATE `cycle_days` SET `dateMillis` = ${utcMidnight("dateMillis")}")
            }
        }

        /** v10 → v11: у урока появилось поле «кто берёт учебник». */
        val MIGRATION_10_11 = object : Migration(10, 11) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `lessons` ADD COLUMN `textbook_by` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v11 → v12: общие дела пары. */
        val MIGRATION_11_12 = object : Migration(11, 12) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `tasks` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `note` TEXT NOT NULL DEFAULT '',
                        `dueAt` INTEGER,
                        `isCompleted` INTEGER NOT NULL DEFAULT 0,
                        `createdBy` TEXT NOT NULL DEFAULT '',
                        `createdAt` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `version` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_tasks_pairId` ON `tasks` (`pairId`)")
            }
        }

        /**
         * v12 → v13: дневник пары и напоминания дневника.
         *
         * Дефолт `isPrivate` обязан совпадать с `@ColumnInfo(defaultValue = "0")`
         * в [DiaryReminderEntity], иначе Room не примет миграцию при проверке схемы.
         */
        val MIGRATION_12_13 = object : Migration(12, 13) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `diary_entries` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `dateMillis` INTEGER NOT NULL,
                        `mood` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `body` TEXT NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `diary_reminders` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `text` TEXT NOT NULL,
                        `remindAt` INTEGER NOT NULL,
                        `isPrivate` INTEGER NOT NULL DEFAULT 0,
                        `doneAt` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        /** v13 → v14: локальные факты и ожидания; прежние общие таблицы не меняются. */
        val MIGRATION_13_14 = object : Migration(13, 14) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cycle_periods` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `startEpochDay` INTEGER NOT NULL,
                        `endEpochDay` INTEGER,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cycle_periods_pairId` ON `cycle_periods` (`pairId`)")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `cycle_forecast_settings` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `cycleLength` INTEGER NOT NULL,
                        `periodLength` INTEGER NOT NULL,
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_cycle_forecast_settings_pairId` ON `cycle_forecast_settings` (`pairId`)")
            }
        }

        /** v14 → v15: отдельная карточка предпочтений каждого владельца в паре. */
        val MIGRATION_14_15 = object : Migration(14, 15) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `partner_preferences` (
                        `id` TEXT NOT NULL,
                        `pairId` TEXT NOT NULL,
                        `ownerDeviceId` TEXT NOT NULL,
                        `sizes` TEXT NOT NULL DEFAULT '',
                        `treats` TEXT NOT NULL DEFAULT '',
                        `flowers` TEXT NOT NULL DEFAULT '',
                        `fragrances` TEXT NOT NULL DEFAULT '',
                        `avoid` TEXT NOT NULL DEFAULT '',
                        `note` TEXT NOT NULL DEFAULT '',
                        `updatedAt` INTEGER NOT NULL,
                        `deletedAt` INTEGER,
                        `version` INTEGER NOT NULL DEFAULT 1,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_partner_preferences_pairId_ownerDeviceId` ON `partner_preferences` (`pairId`, `ownerDeviceId`)")
            }
        }

        /** v15 → v16: отдельный размер обуви, без разбора и перезаписи `sizes`. */
        val MIGRATION_15_16 = object : Migration(15, 16) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `partner_preferences` ADD COLUMN `shoeSize` TEXT NOT NULL DEFAULT ''")
            }
        }

        /** v16 → v17: отдельные поля «Не нравится». Прежние предпочтения и `avoid` сохраняются как есть. */
        val MIGRATION_16_17 = object : Migration(16, 17) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `partner_preferences` ADD COLUMN `dislikedTreats` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `partner_preferences` ADD COLUMN `dislikedFlowers` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `partner_preferences` ADD COLUMN `dislikedFragrances` TEXT NOT NULL DEFAULT ''")
            }
        }

        val MIGRATION_17_18 = object : Migration(17, 18) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `wishes` ADD COLUMN `experience` TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE `wishes` ADD COLUMN `steps` TEXT NOT NULL DEFAULT '[]'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `pair_entries` (
                        `id` TEXT NOT NULL PRIMARY KEY, `kind` TEXT NOT NULL, `payload` TEXT NOT NULL,
                        `ownerDeviceId` TEXT NOT NULL, `pairId` TEXT NOT NULL, `parentId` TEXT NOT NULL,
                        `shared` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, `version` INTEGER NOT NULL,
                        `deletedAt` INTEGER, `pending` INTEGER NOT NULL, `attached` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_pair_entries_kind_pairId` ON `pair_entries` (`kind`, `pairId`)")
            }
        }

        val MIGRATION_18_19 = object : Migration(18, 19) {
            override fun migrate(db: SQLiteConnection) {
                db.execSQL("ALTER TABLE `partner_preferences` ADD COLUMN `extra` TEXT NOT NULL DEFAULT '{}'")
            }
        }
    }
}

/** Реализации для Android и iOS генерирует Room KSP. */
@Suppress("KotlinNoActualForExpect")
expect object VdvoemDatabaseConstructor : RoomDatabaseConstructor<VdvoemDatabase> {
    override fun initialize(): VdvoemDatabase
}
