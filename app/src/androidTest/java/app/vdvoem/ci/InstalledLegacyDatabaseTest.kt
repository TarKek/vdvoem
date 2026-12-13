package app.vdvoem.ci

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.sync.SyncSettingsStore
import java.io.File
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Opt-in acceptance of the v13 file migrated on the QA application's first launch. */
@RunWith(AndroidJUnit4::class)
class InstalledLegacyDatabaseTest {
    @Test(timeout = 60_000L)
    fun installedLegacyV13SurvivesNormalAppOpen() = runBlocking {
        assumeTrue(
            "Requires explicit installed legacy E2E invocation",
            InstrumentationRegistry.getArguments().getString("e2eLegacyInstalled") == "1"
        )
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        assertEquals("Installed legacy E2E requires the QA package", "app.vdvoem.kmpqa", context.packageName)
        assertTrue("Frozen assets must come from the test APK", instrumentation.context.packageName != context.packageName)

        withTimeout(60_000L) {
            val report = File(context.filesDir, "ci/installed-legacy-v13.json")
            check(!report.exists() || report.delete()) { "Could not clear previous installed legacy evidence" }
            val mainFile = context.getDatabasePath("vdvoem.db").canonicalFile
            assertTrue("The installed database must already exist", mainFile.isFile)
            val koin = GlobalContext.get()
            assertFalse("Installed legacy E2E requires unconfigured sync", koin.get<SyncSettingsStore>().settings.first().isConfigured)
            // The Application already owns this singleton. Never rebuild, wrap or close it here.
            val database = koin.get<VdvoemDatabase>()
            val expectedIdentity = CurrentMigrationSchema.identity(instrumentation.context)
            val expectedSchema = CurrentMigrationSchema.expected(instrumentation.context)
            val root = File(context.cacheDir, "installed-legacy-v13-${UUID.randomUUID()}")
            check(root.mkdir()) { "Could not create the frozen baseline directory" }
            val expected = try {
                val baseline = createFrozenBaseline(instrumentation.context, File(root, "baseline.db"))
                assertEquals(12, baseline.size)
                assertTrue("Every frozen table must contain fixtures", baseline.values.all { it.rows.isNotEmpty() })
                assertEquals("Frozen fixture must include all five tombstones", 5, baseline.values.sumOf { it.tombstoneCount })
                assertInstalledRows(database, mainFile, baseline, expectedIdentity)
                assertEquals("Installed columns, SQL defaults and indexes", expectedSchema, CurrentMigrationSchema.read(database))
                assertDaoValues(database)
                baseline
            } finally {
                // Only this invocation's fresh UUID cache directory belongs to the test.
                check(root.deleteRecursively()) { "Could not remove the frozen baseline directory" }
            }
            writeEvidence(report, expected, expectedIdentity)
        }
    }

    private data class TableSnapshot(val columns: List<String>, val rows: List<List<String>>) {
        val tombstoneCount: Int
            get() = rows.count { it[columns.indexOf("deletedAt")] != "NULL" }
    }

    private fun createFrozenBaseline(context: Context, file: File): Map<String, TableSnapshot> {
        check(!file.exists()) { "The independent baseline must be new" }
        return SQLiteDatabase.openOrCreateDatabase(file, null).use { frozen ->
            frozen.beginTransaction()
            try {
                listOf("schema.sql", "seed.sql").forEach { name ->
                    context.assets.open("legacy-v13/$name").bufferedReader(Charsets.UTF_8).use { reader ->
                        // One statement per line; splitting on ';' would corrupt seeded text.
                        reader.forEachLine { line ->
                            val sql = line.trim()
                            if (sql.isNotEmpty() && !sql.startsWith("--")) {
                                check(sql.endsWith(';')) { "Incomplete frozen fixture statement" }
                                frozen.execSQL(sql.dropLast(1))
                            }
                        }
                    }
                }
                frozen.version = 13
                frozen.setTransactionSuccessful()
            } finally {
                frozen.endTransaction()
            }
            TABLES.associateWith { table ->
                val columns = frozen.rawQuery("PRAGMA table_info(`$table`)", null).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(cursor.getString(cursor.getColumnIndexOrThrow("name"))) }
                }
                check(columns.containsAll(listOf("id", "deletedAt"))) { "Missing frozen fixture columns in $table" }
                val rows = frozen.rawQuery(quotedRowsSql(table, columns), null).use { cursor ->
                    buildList { while (cursor.moveToNext()) add(columns.indices.map { cursor.getString(it) }) }
                }
                TableSnapshot(columns, rows)
            }
        }
    }

    private suspend fun assertInstalledRows(
        database: VdvoemDatabase,
        mainFile: File,
        expected: Map<String, TableSnapshot>,
        expectedIdentity: String
    ) {
        database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA database_list") { statement ->
                var mainCount = 0
                while (statement.step()) {
                    if (statement.getText(1) == "main") {
                        assertEquals("Koin must use the normal installed database", mainFile.canonicalPath,
                            File(statement.getText(2)).canonicalPath)
                        mainCount++
                    }
                }
                assertEquals("The real Room main connection must be open", 1, mainCount)
            }
            connection.usePrepared("PRAGMA user_version") { statement ->
                assertTrue(statement.step())
                assertEquals(CurrentMigrationSchema.VERSION.toLong(), statement.getLong(0))
                assertFalse(statement.step())
            }
            connection.usePrepared("SELECT identity_hash FROM room_master_table WHERE id = 42") { statement ->
                assertTrue(statement.step())
                assertEquals("Installed database must have the current generated identity", expectedIdentity, statement.getText(0))
                assertFalse(statement.step())
            }
            expected.forEach { (table, snapshot) ->
                val columns = connection.usePrepared("PRAGMA table_info(`$table`)") { statement ->
                    buildList { while (statement.step()) add(statement.getText(1)) }
                }
                val added = if (table == "wishes") listOf("experience", "steps") else emptyList()
                assertEquals("All installed $table columns must survive", snapshot.columns + added, columns)
                connection.usePrepared(quotedRowsSql(table, snapshot.columns)) { statement ->
                    val rows = buildList {
                        while (statement.step()) add(snapshot.columns.indices.map { statement.getText(it) })
                    }
                    // Never include arbitrary installed row contents in instrumentation failures.
                    assertTrue("All installed $table rows must match the frozen baseline", snapshot.rows == rows)
                }
            }
            CurrentMigrationSchema.newTables.forEach { table ->
                connection.usePrepared("SELECT COUNT(*) FROM `$table`") { rows ->
                    assertTrue(rows.step())
                    assertEquals("Installed migration must not invent records in $table", 0L, rows.getLong(0))
                }
            }
        }
    }

    private fun quotedRowsSql(table: String, columns: List<String>): String =
        "SELECT ${columns.joinToString { "quote(`$it`)" }} FROM `$table` ORDER BY `id`"

    private suspend fun assertDaoValues(database: VdvoemDatabase) {
        assertTrue("The seeded pair must remain available through its DAO", database.pairDao().observe().first()?.id == PAIR_ID)
        val tasks = database.taskDao().observeAllIncludingDeleted().first().associateBy { it.id }
        assertEquals(setOf(TASK_ID, DELETED_TASK_ID), tasks.keys)
        val task = tasks.getValue(TASK_ID)
        val deletedTask = tasks.getValue(DELETED_TASK_ID)
        assertEquals(7L, task.version)
        assertEquals(11L, deletedTask.version)
        assertTrue("Completed task mapping must survive", task.isCompleted && task.deletedAt == null && task.pairId == PAIR_ID)
        assertTrue("Task tombstone must survive", deletedTask.deletedAt == 1700000000072L && deletedTask.pairId == PAIR_ID)

        val diary = database.diaryDao().observeAllIncludingDeleted().first().associateBy { it.id }
        assertEquals(setOf(DIARY_ID, DELETED_DIARY_ID), diary.keys)
        assertTrue("Legacy diary content must survive the DAO mapping", diary.getValue(DIARY_ID).let {
            it.pairId == PAIR_ID && it.deletedAt == null && it.body == "Текст legacy-дневника; O'Reilly ♥"
        })
        assertTrue("Legacy diary tombstone must survive", diary.getValue(DELETED_DIARY_ID).let {
            it.deletedAt == 1700000000092L && it.body == "Тело tombstone тоже сохраняется"
        })

        val reminders = database.diaryReminderDao().observeAllIncludingDeleted().first().associateBy { it.id }
        assertEquals(setOf(PRIVATE_REMINDER_ID, DELETED_REMINDER_ID), reminders.keys)
        assertTrue("Private legacy reminder must remain private and intact", reminders.getValue(PRIVATE_REMINDER_ID).let {
            it.isPrivate && it.pairId == PAIR_ID && it.doneAt == null && it.deletedAt == null &&
                it.text == "Личное legacy-напоминание" && it.remindAt == 1700086400100L
        })
        assertTrue("Completed reminder tombstone must survive", reminders.getValue(DELETED_REMINDER_ID).let {
            !it.isPrivate && it.doneAt == 1700000000102L && it.deletedAt == 1700000000103L
        })
    }

    private fun writeEvidence(file: File, verified: Map<String, TableSnapshot>, expectedIdentity: String) {
        val counts = JSONObject()
        val ids = JSONObject()
        val tombstones = JSONObject()
        verified.forEach { (table, snapshot) ->
            counts.put(table, snapshot.rows.size)
            // These are the independent synthetic baseline's IDs, after full installed-row equality.
            val idColumn = snapshot.columns.indexOf("id")
            ids.put(table, JSONArray(snapshot.rows.map { it[idColumn].removeSurrounding("'") }))
            tombstones.put(table, snapshot.tombstoneCount)
        }
        val evidence = JSONObject()
            .put("passed", true)
            .put("normalDb", true)
            .put("sourceRoomVersion", 13)
            .put("roomVersion", CurrentMigrationSchema.VERSION)
            .put("identityHash", expectedIdentity)
            .put("newCycleTablesEmpty", true)
            .put("tableCount", verified.size)
            .put("rowCounts", counts)
            .put("rowIds", ids)
            .put("tombstoneCounts", tombstones)
        check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs()) { "Could not create the evidence directory" }
        file.writeText(evidence.toString(2) + "\n", Charsets.UTF_8)
    }

    private companion object {
        const val PAIR_ID = "00000000-0000-4000-8000-000000000001"
        const val TASK_ID = "00000000-0000-4000-8000-000000000070"
        const val DELETED_TASK_ID = "00000000-0000-4000-8000-000000000071"
        const val DIARY_ID = "00000000-0000-4000-8000-000000000090"
        const val DELETED_DIARY_ID = "00000000-0000-4000-8000-000000000091"
        const val PRIVATE_REMINDER_ID = "00000000-0000-4000-8000-000000000100"
        const val DELETED_REMINDER_ID = "00000000-0000-4000-8000-000000000101"
        val TABLES = listOf(
            "pair", "events", "wishes", "gifts", "pokes", "quiz_scores", "lessons", "tasks",
            "cycle_days", "cycle_settings", "diary_entries", "diary_reminders"
        )
    }
}
