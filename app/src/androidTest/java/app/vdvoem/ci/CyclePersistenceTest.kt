package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.db.CycleDayEntity
import app.vdvoem.core.data.db.CycleSettingsEntity
import app.vdvoem.core.data.db.PairEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import app.vdvoem.core.data.repository.RoomCycleRepository
import app.vdvoem.core.domain.cycle.actualPeriodDates
import app.vdvoem.core.domain.cycle.periodRecords
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.domain.time.plusDays
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import kotlinx.datetime.LocalDate
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Production KMP Room, isolated on-disk files, concurrent writes and real close/reopen. */
@RunWith(AndroidJUnit4::class)
class CyclePersistenceTest {
    @Test
    fun explicitPeriodsAndUnknownLocalSettingsPersistWithoutChangingSharedRows() = runBlocking {
        withTimeout(60_000L) {
            withIsolatedContext { context ->
                val today = Dates.today()
                val legacyStart = today.minusDays(60)
                val legacyDays = listOf(
                    day(LEGACY_FIRST_ID, legacyStart),
                    day(LEGACY_SECOND_ID, legacyStart.plusDays(1)),
                    day(LEGACY_THIRD_ID, legacyStart.plusDays(2))
                )
                val sharedSettings = CycleSettingsEntity(PAIR_ID, PAIR_ID, 29, 6, updatedAt = 44L)
                val database = createDatabase(context)
                lateinit var sharedBefore: Map<String, List<List<String>>>
                lateinit var savedPeriod: CyclePeriod
                lateinit var unknownSettings: CycleSettings
                try {
                    assertOpenedCurrentSchema(database, context.getDatabasePath(VdvoemDatabase.NAME))
                    database.pairDao().replace(pair())
                    legacyDays.forEach { database.cycleDayDao().upsert(it) }
                    database.cycleSettingsDao().upsert(sharedSettings)
                    val repository = repository(database)
                    assertEquals(29, repository.observeForecastSettings().first()!!.cycleLength)
                    sharedBefore = sharedRows(database)

                    unknownSettings = CycleSettings(PAIR_ID, PAIR_ID, 0, 0, updatedAt = 50L)
                    repository.saveForecastSettings(unknownSettings)
                    // Even a retry with a different form UUID must keep one local settings row.
                    repository.saveForecastSettings(unknownSettings.copy(id = UUID.randomUUID().toString()))
                    assertEquals(unknownSettings, repository.observeForecastSettings().first())
                    assertEquals(1L, rowCount(database, "cycle_forecast_settings"))

                    val first = CyclePeriod(
                        id = UUID.randomUUID().toString(),
                        pairId = PAIR_ID,
                        start = today.minusDays(20),
                        endInclusive = today.minusDays(16),
                        updatedAt = 60L
                    )
                    val retry = first.copy(id = UUID.randomUUID().toString(), updatedAt = 61L)
                    // Different repositories have different Mutex instances. Room must make
                    // the read-duplicate/write transaction atomic across both callers.
                    val otherRepository = repository(database)
                    coroutineScope {
                        val start = CompletableDeferred<Unit>()
                        val writes = listOf(repository to first, otherRepository to retry).map { (repo, period) ->
                            async(Dispatchers.Default) {
                                start.await()
                                repo.savePeriod(period)
                            }
                        }
                        start.complete(Unit)
                        writes.awaitAll()
                    }
                    savedPeriod = repository.observePeriods().first().single()
                    assertTrue(savedPeriod == first || savedPeriod == retry)
                    repository.savePeriod(first.copy(id = UUID.randomUUID().toString(), updatedAt = 62L))
                    assertEquals(listOf(savedPeriod), repository.observePeriods().first())

                    rejects {
                        repository.savePeriod(first.copy(
                            id = UUID.randomUUID().toString(),
                            start = first.start.plusDays(1),
                            endInclusive = first.endInclusive!!.plusDays(1)
                        ))
                    }
                    rejects {
                        repository.savePeriod(first.copy(
                            id = UUID.randomUUID().toString(), start = today.plusDays(1), endInclusive = null
                        ))
                    }
                    rejects {
                        repository.savePeriod(first.copy(
                            id = UUID.randomUUID().toString(), start = today, endInclusive = today.plusDays(1)
                        ))
                    }
                    rejects {
                        repository.savePeriod(first.copy(
                            id = UUID.randomUUID().toString(), endInclusive = first.start.minusDays(1)
                        ))
                    }
                    rejects {
                        repository.savePeriod(first.copy(
                            id = UUID.randomUUID().toString(), start = legacyStart,
                            endInclusive = legacyStart.plusDays(2)
                        ))
                    }

                    val imported = CyclePeriod(
                        LEGACY_FIRST_ID, PAIR_ID, legacyStart.minusDays(1),
                        legacyStart.plusDays(3), updatedAt = 70L
                    )
                    repository.savePeriod(imported)
                    assertEquals(setOf(imported.id, savedPeriod.id), periodRecords(
                        repository.observeDays().first(), repository.observePeriods().first(), today
                    ).map { it.id }.toSet())

                    // A stale deletion form must retain the edited UUID and persisted bounds.
                    repository.savePeriod(imported.copy(
                        start = legacyStart, endInclusive = null, updatedAt = 71L, deletedAt = 71L
                    ))
                    val periods = repository.observePeriods().first()
                    assertEquals(imported.copy(updatedAt = 71L, deletedAt = 71L),
                        periods.single { it.id == LEGACY_FIRST_ID })
                    val days = repository.observeDays().first()
                    assertEquals(listOf(savedPeriod), periodRecords(days, periods, today))
                    val actual = actualPeriodDates(days, periods, today)
                    assertTrue(legacyDays.none { Dates.toLocalDate(it.dateMillis) in actual })
                    assertEquals(5, actual.size)
                    assertEquals(sharedBefore, sharedRows(database))
                    assertEquals(legacyDays, database.cycleDayDao().observeAllIncludingDeleted().first())
                    assertEquals(sharedSettings, database.cycleSettingsDao().observe().first())
                } finally {
                    database.close()
                }

                val reopened = createDatabase(context)
                try {
                    assertOpenedCurrentSchema(reopened, context.getDatabasePath(VdvoemDatabase.NAME))
                    val repository = repository(reopened)
                    assertEquals(unknownSettings, repository.observeForecastSettings().first())
                    assertEquals(1L, rowCount(reopened, "cycle_forecast_settings"))
                    val periods = repository.observePeriods().first()
                    assertEquals(2, periods.size)
                    assertNotNull(periods.single { it.id == LEGACY_FIRST_ID }.deletedAt)
                    assertEquals(listOf(savedPeriod), periodRecords(repository.observeDays().first(), periods, today))
                    assertEquals(sharedBefore, sharedRows(reopened))
                } finally {
                    reopened.close()
                }
            }
        }
    }

    @Test
    fun schemaV13MigrationRetainsCyclePayloadBytes() = runBlocking {
        withTimeout(60_000L) {
            withIsolatedContext { context ->
                val file = context.getDatabasePath(VdvoemDatabase.NAME)
                val legacyDay = day(LEGACY_FIRST_ID, Dates.today().minusDays(60))
                val settings = CycleSettingsEntity(PAIR_ID, PAIR_ID, 31, 7, updatedAt = 44L)
                createV13Fixture(file, legacyDay, settings)
                val before = sharedRows(file)
                SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { legacy ->
                    assertEquals(13, legacy.version)
                    legacy.rawQuery("SELECT name FROM sqlite_master WHERE name='room_master_table'", null).use {
                        assertFalse("The fixture cannot bypass migration with a current identity", it.moveToFirst())
                    }
                }

                repeat(2) {
                    val database = createDatabase(context)
                    try {
                        assertOpenedCurrentSchema(database, file)
                        assertEquals(before, sharedRows(database))
                        assertEquals(listOf(legacyDay), database.cycleDayDao().observeAllIncludingDeleted().first())
                        assertEquals(settings, database.cycleSettingsDao().observe().first())
                        assertTrue(database.cyclePeriodDao().observePeriods().first().isEmpty())
                        assertNull(database.cycleForecastSettingsDao().observeForecastSettings().first())
                        assertEquals(31, repository(database).observeForecastSettings().first()!!.cycleLength)
                    } finally {
                        database.close()
                    }
                    assertEquals(before, sharedRows(file))
                    SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { migrated ->
                        assertEquals(CurrentMigrationSchema.VERSION, migrated.version)
                    }
                }
            }
        }
    }

    private fun createV13Fixture(file: File, day: CycleDayEntity, settings: CycleSettingsEntity) {
        val assets = InstrumentationRegistry.getInstrumentation().context.assets
        // Parent exposes ../core/data/schemas as androidTest assets: this reads the
        // exported v13 source itself, without deriving old DDL from current entities.
        val schema = assets.open("app.vdvoem.core.data.db.VdvoemDatabase/13.json")
            .bufferedReader(Charsets.UTF_8).use { JSONObject(it.readText()).getJSONObject("database") }
        assertEquals(13, schema.getInt("version"))
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            legacy.beginTransaction()
            try {
                val entities = schema.getJSONArray("entities")
                for (index in 0 until entities.length()) {
                    val entity = entities.getJSONObject(index)
                    val table = entity.getString("tableName")
                    legacy.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                    val indices = entity.optJSONArray("indices") ?: continue
                    for (indexIndex in 0 until indices.length()) {
                        legacy.execSQL(indices.getJSONObject(indexIndex).getString("createSql")
                            .replace("\${TABLE_NAME}", table))
                    }
                }
                legacy.execSQL(
                    "INSERT INTO pair(id,pairId,nameA,nameB,sinceMillis,birthdayA,birthdayB,updatedAt,deletedAt) " +
                        "VALUES(?,?,?,?,?,?,?,?,?)",
                    arrayOf(PAIR_ID, PAIR_ID, "Анна", "Борис", 1L, null, null, 2L, null)
                )
                legacy.execSQL(
                    "INSERT INTO cycle_days(id,pairId,dateMillis,period,flow,symptoms,mood,weight,note,updatedAt,deletedAt) " +
                        "VALUES(?,?,?,?,?,?,?,?,?,?,?)",
                    arrayOf(day.id, day.pairId, day.dateMillis, 1, day.flow, day.symptoms.joinToString("|"),
                        day.mood, day.weight, day.note, day.updatedAt, day.deletedAt)
                )
                legacy.execSQL(
                    "INSERT INTO cycle_settings(id,pairId,cycleLength,periodLength,updatedAt,deletedAt) VALUES(?,?,?,?,?,?)",
                    arrayOf(settings.id, settings.pairId, settings.cycleLength, settings.periodLength,
                        settings.updatedAt, settings.deletedAt)
                )
                legacy.version = 13
                legacy.setTransactionSuccessful()
            } finally {
                legacy.endTransaction()
            }
        }
    }

    private fun repository(database: VdvoemDatabase) = RoomCycleRepository(
        database.cycleDayDao(), database.cycleSettingsDao(), database.cyclePeriodDao(),
        database.cycleForecastSettingsDao()
    )

    private fun pair() = PairEntity(PAIR_ID, PAIR_ID, "Анна", "Борис", 1L, null, null, 2L)

    private fun day(id: String, date: LocalDate) = CycleDayEntity(
        id = id,
        pairId = PAIR_ID,
        dateMillis = Dates.startOfDay(date),
        period = true,
        flow = "MEDIUM",
        symptoms = listOf("cramps", "fatigue"),
        mood = "calm",
        weight = 61.25f,
        note = "Личная; O'Reilly | заметка\nВторая строка 🌿",
        updatedAt = 33L
    )

    private suspend fun rejects(block: suspend () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalArgumentException) {
            rejected = true
        }
        assertTrue("Invalid dates or overlapping records must fail at the repository boundary", rejected)
    }

    private suspend fun assertOpenedCurrentSchema(database: VdvoemDatabase, file: File) {
        database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA database_list") { statement ->
                var found = false
                while (statement.step()) {
                    if (statement.getText(1) == "main") {
                        assertEquals(file.canonicalPath, File(statement.getText(2)).canonicalPath)
                        found = true
                    }
                }
                assertTrue(found)
            }
            connection.usePrepared("PRAGMA user_version") { statement ->
                assertTrue(statement.step())
                assertEquals(CurrentMigrationSchema.VERSION.toLong(), statement.getLong(0))
            }
        }
    }

    private suspend fun rowCount(database: VdvoemDatabase, table: String): Long =
        database.useReaderConnection { connection ->
            connection.usePrepared("SELECT count(*) FROM `$table`") { statement ->
                assertTrue(statement.step())
                statement.getLong(0)
            }
        }

    private suspend fun sharedRows(database: VdvoemDatabase): Map<String, List<List<String>>> =
        database.useReaderConnection { connection ->
            SHARED_COLUMNS.mapValues { (table, columns) ->
                connection.usePrepared(snapshotSql(table, columns)) { statement ->
                    buildList {
                        while (statement.step()) add((0 until snapshotColumnCount(table, columns)).map {
                            statement.getText(it)
                        })
                    }
                }
            }
        }

    private fun sharedRows(file: File): Map<String, List<List<String>>> =
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { database ->
            SHARED_COLUMNS.mapValues { (table, columns) ->
                database.rawQuery(snapshotSql(table, columns), null).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add((0 until snapshotColumnCount(table, columns)).map {
                            cursor.getString(it)
                        })
                    }
                }
            }
        }

    private fun snapshotSql(table: String, columns: List<String>): String =
        "SELECT ${columns.joinToString { "quote(`$it`)" }}" +
            (if (table == "cycle_days") ", hex(CAST(`note` AS BLOB))" else "") +
            " FROM `$table` ORDER BY id"

    private fun snapshotColumnCount(table: String, columns: List<String>): Int =
        columns.size + if (table == "cycle_days") 1 else 0

    private suspend fun withIsolatedContext(block: suspend (Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "cycle-persistence-${UUID.randomUUID()}")
        check(root.mkdir())
        try {
            block(IsolatedDatabaseContext(base, root))
        } finally {
            check(root.deleteRecursively()) { "Could not remove this test's fixture directory" }
        }
    }

    private class IsolatedDatabaseContext(base: Context, root: File) : ContextWrapper(base) {
        private val testRoot = root.canonicalFile
        private val databaseFile = File(directory("databases"), VdvoemDatabase.NAME)
        private val testFiles = directory("files")
        private val testCache = directory("cache")
        private val testNoBackup = directory("no_backup")

        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = testFiles
        override fun getCacheDir(): File = testCache
        override fun getNoBackupFilesDir(): File = testNoBackup
        override fun getDataDir(): File = testRoot

        override fun getDatabasePath(name: String): File {
            check(name == VdvoemDatabase.NAME ||
                (File(name).isAbsolute && File(name).canonicalFile == databaseFile.canonicalFile))
            return databaseFile
        }

        private fun directory(name: String): File = File(testRoot, name).apply { check(mkdir()) }
    }

    private companion object {
        const val PAIR_ID = "00000000-0000-4000-8000-000000000001"
        const val LEGACY_FIRST_ID = "00000000-0000-4000-8000-000000000011"
        const val LEGACY_SECOND_ID = "00000000-0000-4000-8000-000000000012"
        const val LEGACY_THIRD_ID = "00000000-0000-4000-8000-000000000013"
        val SHARED_COLUMNS = linkedMapOf(
            "cycle_days" to listOf("id", "pairId", "dateMillis", "period", "flow", "symptoms", "mood",
                "weight", "note", "updatedAt", "deletedAt"),
            "cycle_settings" to listOf("id", "pairId", "cycleLength", "periodLength", "updatedAt", "deletedAt")
        )
    }
}
