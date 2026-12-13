package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.db.DiaryEntryEntity
import app.vdvoem.core.data.db.DiaryReminderEntity
import app.vdvoem.core.data.db.PairEntity
import app.vdvoem.core.data.db.TaskEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Independent Android Room 2.6.1 v13 fixture -> current schema through the real KMP factory, then close/reopen.
 * Assets are read from the instrumentation APK; all test-owned database files live under
 * a new UUID directory in the target application's cache, outside its normal databases.
 * The normal runner's target Application startup is outside this test; see fixture README.
 */
@RunWith(AndroidJUnit4::class)
class LegacyDatabaseTest {
    @Test
    fun oldV13IdentityAndDataSurviveKmpOpenAndReopen() {
        runBlocking {
            withTimeout(60_000L) {
                verifyLegacyV13(keepRoomIdentity = true)
            }
        }
    }

    @Test
    fun oldV13SchemaWithoutIdentityIsValidatedAndDataSurviveReopen() {
        runBlocking {
            withTimeout(60_000L) {
                // Without room_master_table, Room must validate the actual legacy DDL.
                verifyLegacyV13(keepRoomIdentity = false)
            }
        }
    }

    private suspend fun verifyLegacyV13(keepRoomIdentity: Boolean) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val assetsContext = instrumentation.context
        val targetContext = instrumentation.targetContext
        check(assetsContext.packageName != targetContext.packageName) {
            "Instrumentation and target contexts must be separate packages"
        }
        // The test APK cannot write to its own filesDir under the physical QA UID. Keep the
        // database under a fresh target cache child; getDatabasePath below still cannot escape it.
        val root = File(targetContext.cacheDir, "legacy-v13-${UUID.randomUUID()}")
        check(root.mkdir()) { "Could not create a new fixture directory: $root" }
        try {
            val context = IsolatedDatabaseContext(targetContext, root)
            assertSame(context, context.applicationContext)
            val file = context.getDatabasePath(LEGACY_DATABASE_NAME)
            createLegacyFile(assetsContext, file, keepRoomIdentity)
            val before = readLegacyTables(file)
            assertTrue("Every legacy table must contain seeded data", before.values.all { it.rows.isNotEmpty() })
            assertRawHeader(file, 13, if (keepRoomIdentity) LEGACY_IDENTITY else null)
            val expectedSchema = CurrentMigrationSchema.expected(assetsContext)
            val expectedIdentity = CurrentMigrationSchema.identity(assetsContext)

            // Each iteration builds a separate Room instance against the SAME existing file.
            repeat(2) { opening ->
                val database = createDatabase(context)
                try {
                    assertRoomFileAndRows(database, file, before, opening, expectedIdentity)
                    assertEquals("All migrated columns, SQL defaults and indexes", expectedSchema, CurrentMigrationSchema.read(database))
                    assertDaoValues(database)
                } finally {
                    database.close()
                }
                assertRawHeader(file, CurrentMigrationSchema.VERSION, expectedIdentity)
                SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { migrated ->
                    assertEquals("Persisted columns, SQL defaults and indexes", expectedSchema, CurrentMigrationSchema.read(migrated))
                    CurrentMigrationSchema.newTables.forEach { table ->
                        migrated.rawQuery("SELECT COUNT(*) FROM `$table`", null).use { rows ->
                            assertTrue(rows.moveToFirst())
                            assertEquals("Migration must not invent records in $table", 0L, rows.getLong(0))
                        }
                    }
                }
                assertEquals("All columns and rows after opening $opening", before, readLegacyTables(file))
            }
        } finally {
            // root is this invocation's freshly created UUID directory, never app storage itself.
            check(root.deleteRecursively()) { "Could not remove the fixture directory: $root" }
        }
    }

    private fun createLegacyFile(assetsContext: Context, file: File, keepRoomIdentity: Boolean) {
        assertFalse("Room must receive an existing independent fixture", file.exists())
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            legacy.beginTransaction()
            try {
                executeAsset(assetsContext, legacy, "schema.sql")
                executeAsset(assetsContext, legacy, "seed.sql")
                if (!keepRoomIdentity) legacy.execSQL("DROP TABLE room_master_table")
                legacy.version = 13 // PRAGMA user_version; no new Room code creates the fixture.
                legacy.setTransactionSuccessful()
            } finally {
                legacy.endTransaction()
            }
        }
        assertTrue(file.isFile)
    }

    private fun executeAsset(context: Context, database: SQLiteDatabase, name: String) {
        // These frozen assets have one SQL statement per non-comment line. Do not split on ';':
        // seeded text deliberately contains semicolons and escaped apostrophes.
        context.assets.open("legacy-v13/$name").bufferedReader(Charsets.UTF_8).use { reader ->
            reader.forEachLine { line ->
                val statement = line.trim()
                if (statement.isNotEmpty() && !statement.startsWith("--")) {
                    check(statement.endsWith(';')) { "Incomplete fixture statement in $name" }
                    database.execSQL(statement.dropLast(1))
                }
            }
        }
    }

    private fun assertRawHeader(file: File, expectedVersion: Int, expectedIdentity: String?) {
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { legacy ->
            assertEquals(expectedVersion, legacy.version)
            val hasIdentityTable = legacy.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'room_master_table'",
                null
            ).use { it.moveToFirst() }
            if (expectedIdentity == null) {
                assertFalse("The schema-validation fixture must have no identity table", hasIdentityTable)
            } else {
                assertTrue("The Room identity table must exist", hasIdentityTable)
                legacy.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null).use { rows ->
                    assertTrue(rows.moveToFirst())
                    assertEquals(expectedIdentity, rows.getString(0))
                    assertFalse(rows.moveToNext())
                }
            }
        }
    }

    private data class TableSnapshot(val columns: List<String>, val rows: List<List<String>>)

    private fun readLegacyTables(file: File): Map<String, TableSnapshot> =
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { legacy ->
            TABLES.associateWith { table ->
                val columns = legacy.rawQuery("PRAGMA table_info(`$table`)", null).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name")))
                    }
                }
                val original = if (table == "wishes") columns - setOf("experience", "steps") else columns
                check(original.isNotEmpty()) { "Missing legacy table: $table" }
                val rows = legacy.rawQuery(quotedRowsSql(table, original), null).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(original.indices.map { cursor.getString(it) })
                    }
                }
                TableSnapshot(original, rows)
            }
        }

    private suspend fun assertRoomFileAndRows(
        database: VdvoemDatabase,
        file: File,
        expected: Map<String, TableSnapshot>,
        opening: Int,
        expectedIdentity: String
    ) {
        // build() is lazy: acquiring a connection and stepping statements forces Room's open checks.
        database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA database_list") { statement ->
                var mainFound = false
                while (statement.step()) {
                    if (statement.getText(1) == "main") {
                        assertEquals("Room must open only the isolated file", file.canonicalPath,
                            File(statement.getText(2)).canonicalPath)
                        mainFound = true
                    }
                }
                assertTrue("The real Room main connection must be open", mainFound)
            }
            connection.usePrepared("PRAGMA user_version") { statement ->
                assertTrue(statement.step())
                assertEquals(CurrentMigrationSchema.VERSION.toLong(), statement.getLong(0))
            }
            connection.usePrepared("SELECT identity_hash FROM room_master_table WHERE id = 42") { statement ->
                assertTrue(statement.step())
                assertEquals(expectedIdentity, statement.getText(0))
                assertFalse(statement.step())
            }
            expected.forEach { (table, snapshot) ->
                connection.usePrepared(quotedRowsSql(table, snapshot.columns)) { statement ->
                    val actual = buildList {
                        while (statement.step()) add(snapshot.columns.indices.map { statement.getText(it) })
                    }
                    assertEquals("All $table values through KMP on opening $opening", snapshot.rows, actual)
                }
            }
        }
    }

    private fun quotedRowsSql(table: String, columns: List<String>): String =
        // quote() distinguishes SQL NULL, empty text, integers and REAL without driver type coercion.
        "SELECT ${columns.joinToString { "quote(`$it`)" }} FROM `$table` ORDER BY `id`"

    private suspend fun assertDaoValues(database: VdvoemDatabase) {
        // Literal expectations supplement the full row snapshots with the generated DAO mappings.
        assertEquals(
            PairEntity(
                id = PAIR_ID, pairId = PAIR_ID, nameA = "Тестовая Анна", nameB = "Test Victor",
                sinceMillis = 1609459200000L, birthdayA = 946684800000L, birthdayB = null,
                updatedAt = 1700000000001L
            ),
            database.pairDao().observe().first()
        )
        assertEquals(listOf("00000000-0000-4000-8000-000000000010"),
            database.eventDao().observeAll().first().map { it.id })
        val wishes = database.wishDao().observeAllIncludingDeleted().first().associateBy { it.id }
        assertEquals(2, wishes.size)
        val wish = wishes.getValue("00000000-0000-4000-8000-000000000020")
        assertEquals("Бумажная; O'Reilly", wish.note)
        assertEquals("WANTED", wish.status)
        assertEquals(4200L, wish.priceEstimate)
        assertEquals(2, wish.priority)
        assertEquals("https://example.invalid/wish", wish.url)
        assertTrue(wish.surprise)
        assertEquals("fixture-device-a", wish.ownerDeviceId)
        val deletedWish = wishes.getValue("00000000-0000-4000-8000-000000000021")
        assertEquals(1700000000021L, deletedWish.deletedAt)
        assertNull(deletedWish.priceEstimate)
        assertEquals(0, deletedWish.priority)
        assertEquals("", deletedWish.url)
        assertFalse(deletedWish.surprise)

        val gift = database.giftDao().observeAllIncludingDeleted().first().single()
        assertEquals(wish.id, gift.wishId)
        assertEquals(1699990000000L, gift.boughtAt)
        assertEquals(1700000000000L, gift.givenAt)
        assertEquals("fixture-device-b", gift.ownerDeviceId)
        assertTrue(gift.surprise)
        assertEquals(
            listOf(
                TaskEntity(
                    id = "00000000-0000-4000-8000-000000000071", pairId = PAIR_ID,
                    title = "Удалённое дело", createdAt = 1699990000071L,
                    updatedAt = 1700000000073L, deletedAt = 1700000000072L, version = 11L
                ),
                TaskEntity(
                    id = "00000000-0000-4000-8000-000000000070", pairId = PAIR_ID,
                    title = "Общее дело", note = "Сохранить версию", dueAt = 1700086400000L,
                    isCompleted = true, createdBy = "fixture-device-a", createdAt = 1699990000070L,
                    updatedAt = 1700000000070L, version = 7L
                )
            ),
            database.taskDao().observeAllIncludingDeleted().first()
        )
        val day = database.cycleDayDao().observeAllIncludingDeleted().first().single()
        assertEquals(listOf("cramps", "headache"), day.symptoms)
        assertEquals(65.25f, day.weight)
        assertTrue(day.period)
        assertEquals("B", database.lessonDao().observeAllIncludingDeleted().first().single().textbookBy)
        assertEquals(
            listOf(
                DiaryEntryEntity(
                    id = "00000000-0000-4000-8000-000000000090", pairId = PAIR_ID,
                    dateMillis = 1700006400000L, mood = "JOY", title = "Старый дневник",
                    body = "Текст legacy-дневника; O'Reilly ♥", updatedAt = 1700000000090L
                ),
                DiaryEntryEntity(
                    id = "00000000-0000-4000-8000-000000000091", pairId = PAIR_ID,
                    dateMillis = 1699920000000L, mood = "NEUTRAL", title = "Удалённая запись",
                    body = "Тело tombstone тоже сохраняется", updatedAt = 1700000000093L,
                    deletedAt = 1700000000092L
                )
            ),
            database.diaryDao().observeAllIncludingDeleted().first()
        )
        assertEquals(
            listOf(
                DiaryReminderEntity(
                    id = "00000000-0000-4000-8000-000000000100", pairId = PAIR_ID,
                    text = "Личное legacy-напоминание", remindAt = 1700086400100L,
                    isPrivate = true, updatedAt = 1700000000100L
                ),
                DiaryReminderEntity(
                    id = "00000000-0000-4000-8000-000000000101", pairId = PAIR_ID,
                    text = "Выполненное и удалённое напоминание", remindAt = 1700086400101L,
                    doneAt = 1700000000102L, updatedAt = 1700000000104L, deletedAt = 1700000000103L
                )
            ),
            database.diaryReminderDao().observeAllIncludingDeleted().first()
        )
    }

    private class IsolatedDatabaseContext(base: Context, root: File) : ContextWrapper(base) {
        private val testRoot = root.canonicalFile
        private val databaseFile = File(directory("databases"), LEGACY_DATABASE_NAME)
        private val testFiles = directory("files")
        private val testCache = directory("cache")
        private val testNoBackup = directory("no_backup")

        // The real factory unwraps applicationContext twice; it must stay within this wrapper.
        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = testFiles
        override fun getCacheDir(): File = testCache
        override fun getNoBackupFilesDir(): File = testNoBackup
        override fun getDataDir(): File = testRoot

        override fun getDatabasePath(name: String): File {
            check(name == LEGACY_DATABASE_NAME ||
                (File(name).isAbsolute && File(name).canonicalFile == databaseFile.canonicalFile)) {
                "Unexpected database outside the isolated legacy fixture: $name"
            }
            return databaseFile
        }

        private fun directory(name: String): File = File(testRoot, name).apply {
            check(mkdir()) { "Could not create isolated directory: $this" }
        }
    }

    private companion object {
        const val LEGACY_DATABASE_NAME = "vdvoem.db"
        const val LEGACY_IDENTITY = "ab0243e28a937749eb35604244e40d4a"
        const val PAIR_ID = "00000000-0000-4000-8000-000000000001"
        val TABLES = listOf(
            "pair", "events", "wishes", "gifts", "pokes", "quiz_scores", "lessons", "tasks",
            "cycle_days", "cycle_settings", "diary_entries", "diary_reminders"
        )
    }
}
