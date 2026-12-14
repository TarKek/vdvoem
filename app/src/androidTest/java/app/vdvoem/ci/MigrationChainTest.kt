package app.vdvoem.ci

import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.db.EventEntity
import app.vdvoem.core.data.db.PairEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Independent Android SQLite v1 -> real Room migrations/validation -> persisted current schema -> reopen. */
@RunWith(AndroidJUnit4::class)
class MigrationChainTest {
    @Test
    fun v1RowsAndTombstoneSurviveAllMigrationsAndReopen() = runBlocking {
        withTimeout(60_000L) {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val assetsContext = instrumentation.context
            val targetContext = instrumentation.targetContext
            check(assetsContext.packageName != targetContext.packageName)
            val zone = ZoneId.systemDefault()
            val root = File(targetContext.cacheDir, "legacy-v1-${UUID.randomUUID()}")
            check(root.mkdir()) { "Could not create a new fixture directory: $root" }
            try {
                val context = IsolatedDatabaseContext(targetContext, root)
                assertSame(context, context.applicationContext)
                val file = context.getDatabasePath(DATABASE_NAME)
                createLegacyFile(assetsContext, file)
                val before = readPersistedState(file)
                assertEquals(1, before.version)
                assertNull("No current Room identity may bypass migration validation", before.identity)
                assertEquals(setOf("pair", "events"), before.schema.tables.keys)
                assertFalse(before.schema.tables.getValue("pair").columns.containsKey("birthdayA"))
                assertEquals(1, before.rows.getValue("pair").size)
                assertEquals(2, before.rows.getValue("events").size)
                val expectedRows = expectedMigratedRows(before.rows, zone)
                val expectedSchema = readExpectedMigratedSchema(assetsContext)
                val expectedIdentity = CurrentMigrationSchema.identity(assetsContext)
                var migrated: PersistedState? = null

                repeat(2) { opening ->
                    assertEquals("The device time zone must stay stable during migration", zone, ZoneId.systemDefault())
                    // No test builder, manually invoked Migration, copied SQL or destructive fallback:
                    // the production factory receives the existing user_version=1 file on first open.
                    val database = createDatabase(context)
                    try {
                        assertRealRoomOpen(database, file, expectedIdentity)
                        assertDaoValues(database, zone)
                    } finally {
                        database.close()
                    }
                    // Android SQLite reads the closed on-disk file, independently of Room's cache.
                    val persisted = readPersistedState(file)
                    assertEquals("Persisted user_version after opening $opening", CurrentMigrationSchema.VERSION, persisted.version)
                    assertEquals(expectedIdentity, persisted.identity)
                    assertEquals("All migrated columns, SQL defaults and indexes", expectedSchema, persisted.schema)
                    assertEquals("Only date-only values and new birthday columns may change", expectedRows, persisted.rows)
                    if (opening == 0) migrated = persisted
                    else assertEquals("Reopening must not normalize dates again or lose any data", migrated, persisted)
                }
            } finally {
                // Only this invocation's new cache child is removed, never the target's normal DB.
                check(root.deleteRecursively()) { "Could not remove the fixture directory: $root" }
            }
        }
    }

    private fun createLegacyFile(assetsContext: Context, file: File) {
        assertFalse("Room must receive an existing independent fixture", file.exists())
        SQLiteDatabase.openOrCreateDatabase(file, null).use { legacy ->
            legacy.beginTransaction()
            try {
                executeAsset(assetsContext, legacy, "legacy-v1/schema.sql")
                executeAsset(assetsContext, legacy, "legacy-v1/seed.sql")
                legacy.setTransactionSuccessful()
            } finally {
                legacy.endTransaction()
            }
        }
        assertTrue(file.isFile)
    }

    private fun executeAsset(context: Context, database: SQLiteDatabase, path: String) {
        // Statements are complete lines; splitting on ';' would corrupt the live event title.
        context.assets.open(path).bufferedReader(Charsets.UTF_8).use { reader ->
            reader.forEachLine { line ->
                val statement = line.trim()
                if (statement.isNotEmpty() && !statement.startsWith("--")) {
                    check(statement.endsWith(';')) { "Incomplete fixture statement in $path" }
                    database.execSQL(statement.dropLast(1))
                }
            }
        }
    }

    private suspend fun assertRealRoomOpen(database: VdvoemDatabase, file: File, expectedIdentity: String) {
        // build() is lazy. Acquiring this connection forces the full migration path from v1
        // and Room's generated onValidateSchema; no room_master_table exists in the v1 input.
        database.useReaderConnection { connection ->
            connection.usePrepared("PRAGMA database_list") { statement ->
                var mainFound = false
                while (statement.step()) {
                    if (statement.getText(1) == "main") {
                        assertEquals("Room must open the isolated legacy file", file.canonicalPath,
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
        }
    }

    private suspend fun assertDaoValues(database: VdvoemDatabase, zone: ZoneId) {
        assertEquals(
            PairEntity(
                id = PAIR_ID, pairId = PAIR_ID, nameA = "A", nameB = "B",
                sinceMillis = normalizedDate(1700000000000L, zone), birthdayA = null, birthdayB = null,
                updatedAt = 1700000000000L
            ),
            database.pairDao().observe().first()
        )
        val live = EventEntity(
            id = "00000000-0000-4000-8000-000000000011", pairId = PAIR_ID,
            title = "Встреча; O'Reilly ♥", dateMillis = normalizedDate(1609461000123L, zone),
            annual = true, updatedAt = 1700000000002L
        )
        val deleted = EventEntity(
            id = "00000000-0000-4000-8000-000000000010", pairId = PAIR_ID,
            title = "event", dateMillis = normalizedDate(1700000000000L, zone),
            annual = false, updatedAt = 1700000000001L, deletedAt = 1700000000000L
        )
        assertEquals(listOf(live, deleted), database.eventDao().observeAllIncludingDeleted().first())
        assertEquals("The tombstone remains available to sync but hidden from the calendar",
            listOf(live), database.eventDao().observeAll().first())
    }

    private fun normalizedDate(value: Long, zone: ZoneId): Long =
        // Independent Java time oracle: local calendar day represented at UTC midnight.
        // Never re-execute production strftime SQL to compute an expected date.
        Instant.ofEpochMilli(value).atZone(zone).toLocalDate()
            .atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun expectedMigratedRows(
        before: Map<String, List<Map<String, String>>>,
        zone: ZoneId
    ): Map<String, List<Map<String, String>>> = TABLES.associateWith { table ->
        before[table].orEmpty().map { row ->
            when (table) {
                "pair" -> row + mapOf(
                    "sinceMillis" to normalizedDate(row.getValue("sinceMillis").toLong(), zone).toString(),
                    "birthdayA" to "NULL", "birthdayB" to "NULL"
                )
                "events" -> row + ("dateMillis" to normalizedDate(row.getValue("dateMillis").toLong(), zone).toString())
                else -> error("Unexpected table in the v1 fixture: $table")
            }
        }
    }

    private data class PersistedState(
        val version: Int,
        val identity: String?,
        val schema: CurrentMigrationSchema.Schema,
        val rows: Map<String, List<Map<String, String>>>
    )

    private fun readExpectedMigratedSchema(assetsContext: Context): CurrentMigrationSchema.Schema =
        CurrentMigrationSchema.expected(assetsContext).let { schema ->
            val lessons = schema.tables.getValue("lessons")
            val textbook = lessons.columns.getValue("textbook_by")
            assertNull("Frozen freshly-created v13 has no textbook_by SQL default", textbook.defaultValue)
            // Historical 10->11 ALTER adds DEFAULT '', unlike fresh v13 createAllTables.
            // Preserve and explicitly verify this known difference; do not alter production code.
            schema.copy(tables = schema.tables + ("lessons" to lessons.copy(
                columns = lessons.columns + ("textbook_by" to textbook.copy(defaultValue = "''"))
            )))
        }

    private fun readPersistedState(file: File): PersistedState =
        SQLiteDatabase.openDatabase(file.absolutePath, null, SQLiteDatabase.OPEN_READONLY).use { legacy ->
            val schema = CurrentMigrationSchema.read(legacy)
            val hasIdentity = legacy.rawQuery(
                "SELECT 1 FROM sqlite_master WHERE type = 'table' AND name = 'room_master_table'", null
            ).use { it.moveToFirst() }
            val identity = if (hasIdentity) {
                legacy.rawQuery("SELECT identity_hash FROM room_master_table WHERE id = 42", null).use { rows ->
                    assertTrue(rows.moveToFirst())
                    rows.getString(0).also { assertFalse(rows.moveToNext()) }
                }
            } else null
            val contents = schema.tables.mapValues { (table, info) ->
                val columns = info.columns.keys.sorted()
                // quote() preserves SQL NULL, empty text, INTEGER and TEXT without coercion.
                val sql = "SELECT ${columns.joinToString { "quote(`$it`)" }} FROM `$table` ORDER BY `id`"
                legacy.rawQuery(sql, null).use { cursor ->
                    buildList {
                        while (cursor.moveToNext()) add(columns.mapIndexed { index, column ->
                            column to cursor.getString(index)
                        }.toMap())
                    }
                }
            }
            PersistedState(legacy.version, identity, schema, contents)
        }

    private class IsolatedDatabaseContext(base: Context, root: File) : ContextWrapper(base) {
        private val testRoot = root.canonicalFile
        private val databaseFile = File(directory("databases"), DATABASE_NAME)
        private val testFiles = directory("files")
        private val testCache = directory("cache")
        private val testNoBackup = directory("no_backup")

        override fun getApplicationContext(): Context = this
        override fun getFilesDir(): File = testFiles
        override fun getCacheDir(): File = testCache
        override fun getNoBackupFilesDir(): File = testNoBackup
        override fun getDataDir(): File = testRoot

        override fun getDatabasePath(name: String): File {
            check(name == DATABASE_NAME ||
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
        const val DATABASE_NAME = "vdvoem.db"
        const val PAIR_ID = "00000000-0000-4000-8000-000000000001"
        val TABLES = setOf(
            "pair", "events", "wishes", "gifts", "pokes", "quiz_scores", "lessons", "tasks",
            "cycle_days", "cycle_settings", "diary_entries", "diary_reminders",
            "cycle_periods", "cycle_forecast_settings", "partner_preferences", "pair_entries"
        )
    }
}

/** Frozen v13 stays the legacy oracle. Only the cycle (v14) and preferences tables come from exports. */
internal object CurrentMigrationSchema {
    const val VERSION = 19
    private val cycleTables = setOf("cycle_periods", "cycle_forecast_settings")
    val newTables = cycleTables + setOf("partner_preferences", "pair_entries")

    data class ColumnSchema(val type: String, val notNull: Int, val primaryKey: Int, val defaultValue: String?)
    data class TableSchema(val columns: Map<String, ColumnSchema>)
    data class IndexSchema(val table: String, val unique: Int, val partial: Int, val columns: List<String>)
    data class Schema(val tables: Map<String, TableSchema>, val indexes: Map<String, IndexSchema>)

    fun generated(context: Context, version: Int): JSONObject = context.assets
        .open("app.vdvoem.core.data.db.VdvoemDatabase/$version.json").bufferedReader(Charsets.UTF_8).use {
            JSONObject(it.readText()).getJSONObject("database").also { schema ->
                assertEquals("Generated schema must describe v$version", version, schema.getInt("version"))
            }
        }

    fun identity(context: Context): String = generated(context, VERSION).getString("identityHash").also {
        assertTrue("Generated v$VERSION identity must be present", it.isNotBlank())
    }

    fun expected(context: Context): Schema = SQLiteDatabase.create(null).use { oracle ->
        // Input fixtures are never generated from current production code.
        context.assets.open("legacy-v13/schema.sql").bufferedReader(Charsets.UTF_8).use { reader ->
            reader.forEachLine { line ->
                val sql = line.trim()
                if (sql.isNotEmpty() && !sql.startsWith("--")) {
                    check(sql.endsWith(';')) { "Incomplete frozen v13 oracle statement" }
                    oracle.execSQL(sql.dropLast(1))
                }
            }
        }
        val legacyTables = read(oracle).tables.keys
        addTables(oracle, generated(context, 14), legacyTables + cycleTables, cycleTables)
        oracle.execSQL("ALTER TABLE wishes ADD COLUMN experience TEXT NOT NULL DEFAULT ''")
        oracle.execSQL("ALTER TABLE wishes ADD COLUMN steps TEXT NOT NULL DEFAULT '[]'")
        addTables(oracle, generated(context, VERSION), legacyTables + newTables, setOf("partner_preferences", "pair_entries"))
        read(oracle).also { schema ->
            val text = ColumnSchema("TEXT", 1, 0, null)
            val integer = ColumnSchema("INTEGER", 1, 0, null)
            val expectedColumns = linkedMapOf(
                "id" to text.copy(primaryKey = 1),
                "pairId" to text,
                "ownerDeviceId" to text,
                "sizes" to text.copy(defaultValue = "''"),
                "treats" to text.copy(defaultValue = "''"),
                "flowers" to text.copy(defaultValue = "''"),
                "fragrances" to text.copy(defaultValue = "''"),
                "avoid" to text.copy(defaultValue = "''"),
                "note" to text.copy(defaultValue = "''"),
                "updatedAt" to integer,
                "deletedAt" to integer.copy(notNull = 0),
                "version" to integer.copy(defaultValue = "1"),
                "shoeSize" to text.copy(defaultValue = "''"),
                "dislikedTreats" to text.copy(defaultValue = "''"),
                "dislikedFlowers" to text.copy(defaultValue = "''"),
                "dislikedFragrances" to text.copy(defaultValue = "''"),
                "extra" to text.copy(defaultValue = "'{}'")
            )
            assertEquals("Preference fields and sync metadata must match the v$VERSION contract",
                TableSchema(expectedColumns), schema.tables.getValue("partner_preferences"))
            assertEquals("One card per pair and owner must be enforced by a unique index",
                mapOf("index_partner_preferences_pairId_ownerDeviceId" to IndexSchema(
                    table = "partner_preferences", unique = 1, partial = 0,
                    columns = listOf("pairId", "ownerDeviceId")
                )), schema.indexes.filterValues { it.table == "partner_preferences" })
        }
    }

    private fun addTables(
        oracle: SQLiteDatabase,
        schema: JSONObject,
        expectedTables: Set<String>,
        addedTables: Set<String>
    ) {
        val entities = schema.getJSONArray("entities")
        val generatedTables = (0 until entities.length()).map { entities.getJSONObject(it).getString("tableName") }.toSet()
        assertEquals("v${schema.getInt("version")} may only add its documented tables", expectedTables, generatedTables)
        for (index in 0 until entities.length()) {
            val entity = entities.getJSONObject(index)
            val table = entity.getString("tableName")
            if (table !in addedTables) continue
            oracle.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
            val indices = entity.optJSONArray("indices")
            if (indices != null) for (position in 0 until indices.length()) {
                oracle.execSQL(indices.getJSONObject(position).getString("createSql").replace("\${TABLE_NAME}", table))
            }
        }
    }

    fun read(database: SQLiteDatabase): Schema {
        val names = database.rawQuery(TABLE_NAMES_SQL, null).use { rows ->
            buildList { while (rows.moveToNext()) add(rows.getString(0)) }
        }
        val indexes = mutableMapOf<String, IndexSchema>()
        val tables = names.associateWith { table ->
            val columns = database.rawQuery("PRAGMA table_info(`$table`)", null).use { rows ->
                buildMap {
                    while (rows.moveToNext()) put(rows.getString(1), ColumnSchema(
                        type = rows.getString(2), notNull = rows.getInt(3), primaryKey = rows.getInt(5),
                        defaultValue = if (rows.isNull(4)) null else rows.getString(4)
                    ))
                }
            }
            database.rawQuery("PRAGMA foreign_key_list(`$table`)", null).use { rows ->
                assertFalse("Schema must not gain foreign keys in $table", rows.moveToFirst())
            }
            database.rawQuery("PRAGMA index_list(`$table`)", null).use { rows ->
                while (rows.moveToNext()) {
                    if (rows.getString(rows.getColumnIndexOrThrow("origin")) != "c") continue
                    val name = rows.getString(rows.getColumnIndexOrThrow("name"))
                    val columns = database.rawQuery("PRAGMA index_info(`$name`)", null).use { info ->
                        buildList { while (info.moveToNext()) add(info.getString(2)) }
                    }
                    indexes[name] = IndexSchema(table,
                        unique = rows.getInt(rows.getColumnIndexOrThrow("unique")),
                        partial = rows.getInt(rows.getColumnIndexOrThrow("partial")), columns = columns)
                }
            }
            TableSchema(columns)
        }
        return Schema(tables, indexes)
    }

    suspend fun read(database: VdvoemDatabase): Schema = database.useReaderConnection { connection ->
        val names = connection.usePrepared(TABLE_NAMES_SQL) { rows ->
            buildList { while (rows.step()) add(rows.getText(0)) }
        }
        val indexes = mutableMapOf<String, IndexSchema>()
        val tables = names.associateWith { table ->
            val columns = connection.usePrepared("PRAGMA table_info(`$table`)") { rows ->
                buildMap {
                    while (rows.step()) put(rows.getText(1), ColumnSchema(
                        type = rows.getText(2), notNull = rows.getLong(3).toInt(), primaryKey = rows.getLong(5).toInt(),
                        defaultValue = if (rows.isNull(4)) null else rows.getText(4)
                    ))
                }
            }
            connection.usePrepared("PRAGMA foreign_key_list(`$table`)") { rows ->
                assertFalse("Schema must not gain foreign keys in $table", rows.step())
            }
            val entries = connection.usePrepared("PRAGMA index_list(`$table`)") { rows ->
                buildList {
                    while (rows.step()) if (rows.getText(3) == "c") {
                        add(Triple(rows.getText(1), rows.getLong(2).toInt(), rows.getLong(4).toInt()))
                    }
                }
            }
            entries.forEach { (name, unique, partial) ->
                val indexColumns = connection.usePrepared("PRAGMA index_info(`$name`)") { info ->
                    buildList { while (info.step()) add(info.getText(2)) }
                }
                indexes[name] = IndexSchema(table, unique, partial, indexColumns)
            }
            TableSchema(columns)
        }
        Schema(tables, indexes)
    }

    private const val TABLE_NAMES_SQL =
        "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%' " +
            "AND name NOT IN ('android_metadata', 'room_master_table') ORDER BY name"
}
