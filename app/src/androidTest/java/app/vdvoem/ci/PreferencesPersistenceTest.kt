package app.vdvoem.ci

import android.content.ContentValues
import android.content.Context
import android.content.ContextWrapper
import android.database.sqlite.SQLiteDatabase
import androidx.room.useReaderConnection
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import app.vdvoem.core.data.repository.RoomPartnerPreferencesRepository
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import app.vdvoem.core.domain.repository.PreferenceSession
import java.io.File
import java.util.UUID
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Real production Room/repository; every write is confined to a new UUID cache directory. */
@RunWith(AndroidJUnit4::class)
class PreferencesPersistenceTest {
    @Test
    fun allTenOwnFieldsSurviveReopenAndCanBeClearedAndRefilled() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val session = FakePreferenceSession(PreferenceAccess(OWNER))
                val saved = withDatabase(context) { database ->
                    val repository = RoomPartnerPreferencesRepository(database, session)
                    assertEquals(PreferenceCards(access = session.current()), repository.observe().first())
                    assertTrue(repository.observeAllIncludingDeleted().first().isEmpty())
                    assertNull("Viewing empty cards must not create a pair", database.pairDao().observe().first())
                    val first = repository.saveOwn(FULL_FIELDS, OWNER)
                    assertUuid(first.id)
                    assertUuid(first.pairId)
                    assertEquals(OWNER, first.ownerDeviceId)
                    assertEquals(FULL_FIELDS, first.fields)
                    assertEquals(1L, first.version)
                    assertNull(first.deletedAt)
                    assertEquals(first.pairId, database.pairDao().observe().first()!!.id)
                    val edited = repository.saveOwn(FULL_FIELDS.copy(note = "Обновлено; O'Reilly ♥\n"), OWNER)
                    assertEquals(first.id, edited.id)
                    assertEquals(first.pairId, edited.pairId)
                    assertEquals(2L, edited.version)
                    assertTrue(edited.updatedAt > first.updatedAt)
                    assertEquals(edited, repository.observe().first().own)
                    assertEquals(listOf(edited), repository.observeAllIncludingDeleted().first())
                    edited
                }
                assertEquals("Android SQLite must read the exact saved payload after Room closes",
                    listOf(saved), readPersistedPreferences(context))

                var previous = saved
                for (fields in listOf(
                    saved.fields.copy(shoeSize = ""), saved.fields,
                    saved.fields.copy(clothingSize = ""),
                    saved.fields.copy(dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = ""),
                    saved.fields.copy(dislikedTreats = "Мёд", dislikedFlowers = "Ирисы", dislikedFragrances = "Мята"),
                    PreferenceFields()
                )) {
                    previous = withDatabase(context) { reopened ->
                        val repository = RoomPartnerPreferencesRepository(reopened, session)
                        assertEquals(previous, repository.observe().first().own)
                        val edited = repository.saveOwn(fields, OWNER)
                        assertEquals(saved.id, edited.id)
                        assertEquals(saved.pairId, edited.pairId)
                        assertEquals(fields, edited.fields)
                        assertEquals(previous.version + 1, edited.version)
                        assertTrue(edited.updatedAt > previous.updatedAt)
                        assertNull(edited.deletedAt)
                        edited
                    }
                    assertEquals(listOf(previous), readPersistedPreferences(context))
                }
                withDatabase(context) { reopened ->
                    val repository = RoomPartnerPreferencesRepository(reopened, session)
                    assertEquals(previous, repository.observe().first().own)
                    assertEquals(listOf(previous), repository.observeAllIncludingDeleted().first())
                }
            }
        }
    }

    @Test
    fun v15FreeTextSurvivesMigrationAndReopenWithEmptyShoeSize() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val session = FakePreferenceSession(PreferenceAccess(OWNER, PAIR_A, connected = true))
                val legacy = PartnerPreferences(
                    id = OTHER_CARD, pairId = PAIR_A, ownerDeviceId = OWNER,
                    fields = V16_FIELDS.copy(clothingSize = "  M / 38 (EU)\nОбувь 39½ — O'Reilly 👟  ", shoeSize = ""),
                    updatedAt = 1234L, version = 9L
                )
                createLegacyFixture(context, 15, legacy)
                repeat(2) {
                    withDatabase(context) { database ->
                        val repository = RoomPartnerPreferencesRepository(database, session)
                        assertEquals(legacy, repository.observe().first().own)
                    }
                    assertEquals(listOf(legacy), readPersistedPreferences(context))
                }
            }
        }
    }

    @Test
    fun populatedV16PreservesEveryFieldAndTombstoneAndAddsOnlyEmptyDislikes() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val access = PreferenceAccess(OWNER, PAIR_A, connected = true)
                val session = FakePreferenceSession(access)
                val own = PartnerPreferences(
                    id = OTHER_CARD, pairId = PAIR_A, ownerDeviceId = OWNER,
                    fields = V16_FIELDS, updatedAt = 1234L, version = 9L
                )
                val tombstone = remote(PARTNER_CARD, PARTNER, PAIR_A).copy(
                    fields = V16_FIELDS.copy(treats = "Ж".repeat(4000), avoid = "  Без мёда\nСирень  ", shoeSize = "43 EU"),
                    deletedAt = 43L
                )
                val expected = listOf(own, tombstone).sortedBy { it.id }
                createLegacyFixture(context, 16, own, tombstone)
                repeat(2) {
                    withDatabase(context) { database ->
                        val repository = RoomPartnerPreferencesRepository(database, session)
                        assertEquals(PreferenceCards(own = own, access = access), repository.observe().first())
                        assertEquals(expected, repository.observeAllIncludingDeleted().first().sortedBy { it.id })
                    }
                    assertEquals(expected, readPersistedPreferences(context))
                }
                val updated = withDatabase(context) { database ->
                    val repository = RoomPartnerPreferencesRepository(database, session)
                    repository.saveOwn(FULL_FIELDS, OWNER)
                }
                assertEquals(own.id, updated.id)
                assertEquals(own.version + 1, updated.version)
                assertEquals(FULL_FIELDS, updated.fields)
                assertEquals(listOf(updated, tombstone).sortedBy { it.id }, readPersistedPreferences(context))
            }
        }
    }

    @Test
    fun partnerOwnerCannotBeEditedAndOwnClearDoesNotChangePartner() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val access = PreferenceAccess(OWNER, PAIR_A, connected = true)
                val session = FakePreferenceSession(access)
                val partner = remote(PARTNER_CARD, PARTNER, PAIR_A)
                val expected = withDatabase(context) { database ->
                    val repository = RoomPartnerPreferencesRepository(database, session)
                    repository.mergeRemote(listOf(partner), access)
                    val own = repository.saveOwn(FULL_FIELDS, OWNER)
                    val before = database.partnerPreferencesDao().allPreferencesIncludingDeleted()
                    expectOwnerRejected { repository.saveOwn(FULL_FIELDS.copy(note = "forged"), PARTNER) }
                    assertEquals("Rejected foreign-owner writes must leave every row unchanged",
                        before, database.partnerPreferencesDao().allPreferencesIncludingDeleted())
                    val cleared = repository.saveOwn(PreferenceFields(), OWNER)
                    val cards = repository.observe().first()
                    assertEquals(own.id, cleared.id)
                    assertEquals(cleared, cards.own)
                    assertEquals(partner, cards.partner)
                    listOf(cleared, partner).sortedBy { it.id }
                }
                assertEquals(expected, readPersistedPreferences(context))
                withDatabase(context) { reopened ->
                    val cards = RoomPartnerPreferencesRepository(reopened, session).observe().first()
                    assertEquals(PreferenceFields(), cards.own!!.fields)
                    assertEquals(partner, cards.partner)
                }
            }
        }
    }

    @Test
    fun remotePartnerIsHiddenImmediatelyOnDisconnectAndIdentityChange() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val access = PreferenceAccess(OWNER, PAIR_A, connected = true)
                val session = FakePreferenceSession(access)
                val partner = remote(PARTNER_CARD, PARTNER, PAIR_A)
                val own = withDatabase(context) { database ->
                    val repository = RoomPartnerPreferencesRepository(database, session)
                    val saved = repository.saveOwn(FULL_FIELDS, OWNER)
                    repository.mergeRemote(listOf(partner, remote(OTHER_CARD, OTHER_OWNER, PAIR_B)), access)
                    assertEquals(PreferenceCards(saved, partner, access), repository.observe().first())
                    assertNull("Remote records outside the active pair must never be cached",
                        database.partnerPreferencesDao().preferenceById(OTHER_CARD))
                    val rowsBefore = database.partnerPreferencesDao().allPreferencesIncludingDeleted()

                    // Keep the old pair UUID to prove connected=false is sufficient to hide it.
                    val disconnected = access.copy(connected = false)
                    changeSessionAndAwait(repository, session, disconnected) { cards ->
                        cards.own == saved && cards.partner == null
                    }
                    assertEquals(listOf(saved), repository.observeAllIncludingDeleted().first())
                    repository.mergeRemote(listOf(partner.copy(fields = PreferenceFields(note = "stale"), version = 99)), access)
                    assertEquals("An old sync snapshot cannot write after disconnect", rowsBefore,
                        database.partnerPreferencesDao().allPreferencesIncludingDeleted())

                    session.change(access)
                    assertEquals(partner, repository.observe().first().partner)
                    val changedIdentity = PreferenceAccess(OTHER_OWNER)
                    changeSessionAndAwait(repository, session, changedIdentity) { cards ->
                        cards.own == null && cards.partner == null
                    }
                    assertTrue(repository.observeAllIncludingDeleted().first().isEmpty())
                    expectOwnerRejected { repository.saveOwn(FULL_FIELDS, OWNER) }
                    assertEquals("An editor from the previous identity cannot mutate either card", rowsBefore,
                        database.partnerPreferencesDao().allPreferencesIncludingDeleted())
                    saved
                }
                assertEquals(listOf(own, partner).sortedBy { it.id }, readPersistedPreferences(context))
                withDatabase(context) { reopened ->
                    val repository = RoomPartnerPreferencesRepository(reopened, session)
                    assertEquals(PreferenceCards(access = session.current()), repository.observe().first())
                    session.change(access.copy(connected = false))
                    assertEquals(own, repository.observe().first().own)
                    assertNull(repository.observe().first().partner)
                    assertEquals(listOf(own), repository.observeAllIncludingDeleted().first())
                }
            }
        }
    }

    @Test
    fun attachToAnotherPairCreatesNewOwnUuidAndNeverCopiesForeignCard() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val accessA = PreferenceAccess(OWNER, PAIR_A, connected = true)
                val accessB = accessA.copy(pairId = PAIR_B)
                val session = FakePreferenceSession(accessA)
                val partnerA = remote(PARTNER_CARD, PARTNER, PAIR_A)
                val partnerB = remote(OTHER_CARD, OTHER_OWNER, PAIR_B)
                val moved = withDatabase(context) { database ->
                    val repository = RoomPartnerPreferencesRepository(database, session)
                    val own = repository.saveOwn(FULL_FIELDS, OWNER)
                    repository.mergeRemote(listOf(partnerA), accessA)
                    session.change(accessB)
                    assertNull("A previous partner is hidden before any cleanup", repository.observe().first().partner)
                    repository.attachOwn(PAIR_B)
                    val attached = repository.observe().first().own!!
                    assertUuid(attached.id)
                    assertNotEquals("Cross-pair writes must use a new global primary key", own.id, attached.id)
                    assertEquals(PAIR_B, attached.pairId)
                    assertEquals(OWNER, attached.ownerDeviceId)
                    assertEquals(FULL_FIELDS, attached.fields)
                    assertEquals(own.version + 1, attached.version)
                    assertTrue(attached.updatedAt > own.updatedAt)
                    assertEquals(listOf(attached.id), database.partnerPreferencesDao().allPreferencesIncludingDeleted().map { it.id })
                    repository.attachOwn(PAIR_B)
                    assertEquals("Attaching twice to the same pair must preserve the card", attached, repository.observe().first().own)
                    repository.mergeRemote(listOf(partnerB), accessB)
                    val beforeStalePull = database.partnerPreferencesDao().allPreferencesIncludingDeleted()
                    repository.mergeRemote(listOf(partnerA.copy(version = 99)), accessA)
                    assertEquals(beforeStalePull, database.partnerPreferencesDao().allPreferencesIncludingDeleted())
                    assertEquals(PreferenceCards(attached, partnerB, accessB), repository.observe().first())
                    attached
                }
                assertEquals(listOf(moved, partnerB).sortedBy { it.id }, readPersistedPreferences(context))
                withDatabase(context) { reopened ->
                    val repository = RoomPartnerPreferencesRepository(reopened, session)
                    assertEquals(PreferenceCards(moved, partnerB, accessB), repository.observe().first())
                    // A foreign-only cache cannot become the current installation's own card.
                    session.change(PreferenceAccess(UNSEEN_OWNER, PAIR_B, connected = true))
                    val before = reopened.partnerPreferencesDao().allPreferencesIncludingDeleted()
                    repository.attachOwn(PAIR_B)
                    assertNull(repository.observe().first().own)
                    assertEquals(before, reopened.partnerPreferencesDao().allPreferencesIncludingDeleted())
                }
            }
        }
    }

    @Test
    fun detachPhysicallyRemovesPartnerAndRetainsOnlyOwnDraftAfterReopen() = runBlocking {
        withTimeout(TIMEOUT) {
            withIsolatedContext { context ->
                val access = PreferenceAccess(OWNER, PAIR_A, connected = true)
                val session = FakePreferenceSession(access)
                val draft = withDatabase(context) { database ->
                    val repository = RoomPartnerPreferencesRepository(database, session)
                    val own = repository.saveOwn(FULL_FIELDS, OWNER)
                    repository.mergeRemote(listOf(remote(PARTNER_CARD, PARTNER, PAIR_A)), access)
                    session.change(PreferenceAccess(OWNER))
                    repository.detachPartner()
                    val detached = repository.observe().first().own!!
                    assertNotEquals(own.id, detached.id)
                    assertNotEquals(PAIR_A, detached.pairId)
                    assertUuid(detached.id)
                    assertUuid(detached.pairId)
                    assertEquals(OWNER, detached.ownerDeviceId)
                    assertEquals(FULL_FIELDS, detached.fields)
                    assertEquals(own.version + 1, detached.version)
                    assertTrue(detached.updatedAt > own.updatedAt)
                    assertNull(repository.observe().first().partner)
                    assertEquals(listOf(detached.id), database.partnerPreferencesDao().allPreferencesIncludingDeleted().map { it.id })
                    detached
                }
                assertEquals("Foreign data must be deleted from disk, not merely filtered", listOf(draft), readPersistedPreferences(context))
                withDatabase(context) { reopened ->
                    val repository = RoomPartnerPreferencesRepository(reopened, session)
                    assertEquals(PreferenceCards(own = draft, access = session.current()), repository.observe().first())
                    assertEquals(listOf(draft), repository.observeAllIncludingDeleted().first())
                }
            }
        }
    }

    private suspend fun changeSessionAndAwait(
        repository: RoomPartnerPreferencesRepository,
        session: FakePreferenceSession,
        access: PreferenceAccess,
        matches: (PreferenceCards) -> Boolean
    ) = coroutineScope {
        // Subscribe before changing access: exercise an existing observer, not only a fresh read.
        val next = async(start = CoroutineStart.UNDISPATCHED) {
            repository.observe().first { it.access == access && matches(it) }
        }
        session.change(access)
        assertTrue(matches(next.await()))
    }

    private suspend fun expectOwnerRejected(block: suspend () -> Unit) {
        var rejected = false
        try {
            block()
        } catch (_: IllegalStateException) {
            rejected = true
        }
        assertTrue("The repository must reject a stale or foreign owner", rejected)
    }

    private fun createLegacyFixture(context: Context, version: Int, vararg cards: PartnerPreferences) {
        require(version == 15 || version == 16)
        val schema = CurrentMigrationSchema.generated(InstrumentationRegistry.getInstrumentation().context, version)
        SQLiteDatabase.openOrCreateDatabase(context.getDatabasePath(VdvoemDatabase.NAME), null).use { legacy ->
            val entities = schema.getJSONArray("entities")
            for (index in 0 until entities.length()) {
                val entity = entities.getJSONObject(index)
                val table = entity.getString("tableName")
                legacy.execSQL(entity.getString("createSql").replace("\${TABLE_NAME}", table))
                val indices = entity.optJSONArray("indices") ?: continue
                for (position in 0 until indices.length()) {
                    legacy.execSQL(indices.getJSONObject(position).getString("createSql").replace("\${TABLE_NAME}", table))
                }
            }
            val setup = schema.getJSONArray("setupQueries")
            for (index in 0 until setup.length()) legacy.execSQL(setup.getString(index))
            for (card in cards) {
                val fields = card.fields
                legacy.insertOrThrow("partner_preferences", null, ContentValues().apply {
                    put("id", card.id)
                    put("pairId", card.pairId)
                    put("ownerDeviceId", card.ownerDeviceId)
                    put("sizes", fields.clothingSize)
                    put("treats", fields.treats)
                    put("flowers", fields.flowers)
                    put("fragrances", fields.fragrances)
                    put("avoid", fields.avoid)
                    put("note", fields.note)
                    put("updatedAt", card.updatedAt)
                    put("deletedAt", card.deletedAt)
                    put("version", card.version)
                    if (version == 16) put("shoeSize", fields.shoeSize)
                })
            }
            legacy.version = version
        }
    }

    private suspend fun <T> withDatabase(context: Context, block: suspend (VdvoemDatabase) -> T): T {
        val database = createDatabase(context)
        try {
            val file = context.getDatabasePath(VdvoemDatabase.NAME)
            val assets = InstrumentationRegistry.getInstrumentation().context
            database.useReaderConnection { connection ->
                connection.usePrepared("PRAGMA database_list") { statement ->
                    var mainCount = 0
                    while (statement.step()) if (statement.getText(1) == "main") {
                        assertEquals("The production factory must open only this test's cache file",
                            file.canonicalPath, File(statement.getText(2)).canonicalPath)
                        mainCount++
                    }
                    assertEquals(1, mainCount)
                }
                connection.usePrepared("PRAGMA user_version") { statement ->
                    assertTrue(statement.step())
                    assertEquals(CurrentMigrationSchema.VERSION.toLong(), statement.getLong(0))
                    assertFalse(statement.step())
                }
                connection.usePrepared("SELECT identity_hash FROM room_master_table WHERE id = 42") { statement ->
                    assertTrue(statement.step())
                    assertEquals(CurrentMigrationSchema.identity(assets), statement.getText(0))
                    assertFalse(statement.step())
                }
            }
            assertEquals(CurrentMigrationSchema.expected(assets), CurrentMigrationSchema.read(database))
            return block(database)
        } finally {
            database.close()
        }
    }

    private fun readPersistedPreferences(context: Context): List<PartnerPreferences> =
        SQLiteDatabase.openDatabase(context.getDatabasePath(VdvoemDatabase.NAME).absolutePath,
            null, SQLiteDatabase.OPEN_READONLY).use { database ->
            assertEquals(CurrentMigrationSchema.VERSION, database.version)
            database.rawQuery(
                "SELECT id, pairId, ownerDeviceId, sizes, treats, flowers, fragrances, avoid, note, " +
                    "updatedAt, deletedAt, version, shoeSize, dislikedTreats, dislikedFlowers, dislikedFragrances " +
                    "FROM partner_preferences ORDER BY id", null
            ).use { rows ->
                buildList {
                    while (rows.moveToNext()) add(PartnerPreferences(
                        id = rows.getString(0), pairId = rows.getString(1), ownerDeviceId = rows.getString(2),
                        fields = PreferenceFields(
                            clothingSize = rows.getString(3), treats = rows.getString(4), flowers = rows.getString(5),
                            fragrances = rows.getString(6), avoid = rows.getString(7), note = rows.getString(8),
                            shoeSize = rows.getString(12), dislikedTreats = rows.getString(13),
                            dislikedFlowers = rows.getString(14), dislikedFragrances = rows.getString(15)
                        ),
                        updatedAt = rows.getLong(9), deletedAt = if (rows.isNull(10)) null else rows.getLong(10),
                        version = rows.getLong(11)
                    ))
                }
            }
        }

    private suspend fun withIsolatedContext(block: suspend (Context) -> Unit) {
        val base = InstrumentationRegistry.getInstrumentation().targetContext
        val root = File(base.cacheDir, "preferences-persistence-${UUID.randomUUID()}")
        check(root.mkdir()) { "Could not create a new isolated fixture directory" }
        try {
            val context = IsolatedDatabaseContext(base, root)
            assertSame(context, context.applicationContext)
            assertNotEquals(base.getDatabasePath(VdvoemDatabase.NAME).canonicalPath,
                context.getDatabasePath(VdvoemDatabase.NAME).canonicalPath)
            // Isolated writes must not wake the normal Application's global autosync listener.
            LocalChangeSignal.muted { block(context) }
        } finally {
            check(root.deleteRecursively()) { "Could not remove this test's own fixture directory" }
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

    private class FakePreferenceSession(initial: PreferenceAccess) : PreferenceSession {
        override val state = MutableStateFlow(initial)
        override suspend fun current(): PreferenceAccess = state.value
        fun change(access: PreferenceAccess) { state.value = access }
    }

    private fun remote(id: String, owner: String, pairId: String) = PartnerPreferences(
        id = id, pairId = pairId, ownerDeviceId = owner,
        fields = PreferenceFields(
            "L / 42", "Какао", "Розы 🌹", "Древесный", "Орехи", "Чужая карточка\n", "43 EU",
            dislikedTreats = "Халва", dislikedFlowers = "Мимоза", dislikedFragrances = "Ваниль"
        ),
        updatedAt = 44L, version = 3L
    )

    private fun assertUuid(value: String) {
        assertEquals(value.lowercase(), UUID.fromString(value).toString())
    }

    private companion object {
        const val TIMEOUT = 60_000L
        const val OWNER = "11111111-1111-4111-8111-111111111111"
        const val PARTNER = "22222222-2222-4222-8222-222222222222"
        const val OTHER_OWNER = "33333333-3333-4333-8333-333333333333"
        const val UNSEEN_OWNER = "44444444-4444-4444-8444-444444444444"
        const val PAIR_A = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
        const val PAIR_B = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
        const val PARTNER_CARD = "55555555-5555-4555-8555-555555555555"
        const val OTHER_CARD = "66666666-6666-4666-8666-666666666666"
        val V16_FIELDS = PreferenceFields(
            clothingSize = "  M (EU) / 38  ", shoeSize = "  39½ EU / 25 см  ", treats = "Шоколад; O'Reilly\nБез орехов",
            flowers = "Пионы 🌸", fragrances = "Цитрус", avoid = "Лилии", note = "  Пробелы и переносы\n♥  "
        )
        val FULL_FIELDS = V16_FIELDS.copy(
            dislikedTreats = "  Изюм; O'Reilly\nОрехи  ", dislikedFlowers = "Гвоздики 🌷", dislikedFragrances = "Мускус"
        )
    }
}
