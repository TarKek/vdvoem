package app.vdvoem.core.data.repository

import app.vdvoem.core.data.db.PairEntity
import app.vdvoem.core.data.db.PartnerPreferencesDao
import app.vdvoem.core.data.db.PartnerPreferencesEntity
import app.vdvoem.core.domain.model.MAX_PREFERENCE_FIELD_LENGTH
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceCards
import app.vdvoem.core.domain.repository.PreferenceSession
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Production-репозиторий; fake откатывает writer-транзакцию. SQL/переоткрытие — отдельный host test. */
@OptIn(ExperimentalCoroutinesApi::class)
class PartnerPreferencesRepositoryTest {
    private val owner = "11111111-1111-4111-8111-111111111111"
    private val partner = "22222222-2222-4222-8222-222222222222"
    private val otherOwner = "33333333-3333-4333-8333-333333333333"
    private val pairA = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val pairB = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val firstId = "44444444-4444-4444-8444-444444444444"
    private val secondId = "55555555-5555-4555-8555-555555555555"
    private val thirdId = "66666666-6666-4666-8666-666666666666"
    private val fullFields = PreferenceFields(
        clothingSize = "  M / 38  ",
        shoeSize = "  EU 39½  ",
        treats = "Шоколад\nБез орехов",
        flowers = "Пионы 🌸",
        fragrances = "Цитрус",
        avoid = "Лилии",
        note = "Оставить пробелы и переносы\n",
        dislikedTreats = "  Халва\nИзюм  ",
        dislikedFlowers = "Гвоздики 🌺",
        dislikedFragrances = "Мускус"
    )

    @Test
    fun readingEmptyCardsDoesNotCreateAPair() = runTest {
        val fixture = fixture()

        assertEquals(PreferenceCards(access = fixture.session.value), fixture.repo.observe().first())
        assertTrue(fixture.repo.observeAllIncludingDeleted().first().isEmpty())
        assertNull(fixture.dao.profile)
        assertEquals(0, fixture.dao.writes)
    }

    @Test
    fun firstOfflineSaveUsesStablePairOwnerUuidAndPreservesEveryField() = runTest {
        val fixture = fixture()

        val saved = fixture.repo.saveOwn(fullFields, owner)
        val edited = fixture.repo.saveOwn(fullFields.copy(note = "Новая заметка"), owner)

        assertEquals(fixture.dao.profile!!.id, saved.pairId)
        assertEquals(owner, saved.ownerDeviceId)
        assertTrue(saved.id.matches(Regex("[0-9a-f-]{36}")))
        assertEquals(fullFields, saved.fields)
        assertEquals(1L, saved.version)
        assertEquals(saved.id, edited.id)
        assertEquals(saved.pairId, edited.pairId)
        assertEquals(2L, edited.version)
        assertTrue(edited.updatedAt > saved.updatedAt)
        assertEquals(edited, fixture.repo.observe().first().own)
        assertEquals(1, fixture.dao.rows.size)
    }

    @Test
    fun sizesLikesAndDislikesCanBeClearedAndRefilledIndependentlyOnSaveAndMerge() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val other = remote(record(secondId, partner, fields = fullFields))
        val own = fixture.repo.saveOwn(fullFields, owner)
        fixture.repo.mergeRemote(listOf(other), access)

        val edits = listOf(
            fullFields.copy(shoeSize = ""), fullFields.copy(clothingSize = ""),
            fullFields.copy(dislikedTreats = ""), fullFields.copy(dislikedFlowers = ""),
            fullFields.copy(dislikedFragrances = ""),
            fullFields.copy(treats = "", flowers = "", fragrances = ""),
            fullFields.copy(dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = ""),
            fullFields.copy(dislikedTreats = "Мёд", dislikedFlowers = "Ромашки", dislikedFragrances = "Роза")
        )
        for ((index, fields) in edits.withIndex()) {
            val saved = fixture.repo.saveOwn(fields, owner)
            assertEquals(own.id, saved.id)
            val received = other.copy(fields = fields, version = other.version + index + 1)
            fixture.repo.mergeRemote(listOf(received), access)

            val cards = fixture.repo.observe().first()
            assertEquals(fields, cards.own?.fields)
            assertEquals(received, cards.partner)
            assertEquals(record(secondId, partner, fields = fields, version = received.version), fixture.dao.rows[secondId])
        }
    }

    @Test
    fun saveOwnCannotWriteAnotherOwnerAndClearsAllFieldsWithoutChangingPartner() = runTest {
        val fixture = fixture(PreferenceAccess(owner, pairA, true))
        val partnerRow = record(secondId, partner, fields = fullFields)
        fixture.dao.upsertPreference(partnerRow)
        val own = fixture.repo.saveOwn(fullFields, owner)

        assertFailsWith<IllegalStateException> { fixture.repo.saveOwn(PreferenceFields(), partner) }
        val cleared = fixture.repo.saveOwn(PreferenceFields(), owner)

        assertEquals(own.id, cleared.id)
        assertEquals(PreferenceFields(), cleared.fields)
        assertEquals(owner, cleared.ownerDeviceId)
        assertEquals(partnerRow, fixture.dao.rows[secondId])
        assertEquals(2, fixture.dao.rows.size)
    }

    @Test
    fun everyOwnFieldAccepts4000CharactersAndRejects4001BeforeCreatingAPair() = runTest {
        for (fields in oversizedFields()) {
            val fixture = fixture()
            assertFailsWith<IllegalArgumentException> { fixture.repo.saveOwn(fields, owner) }
            assertEquals(0, fixture.writerCalls)
            assertTrue(fixture.dao.rows.isEmpty())
            assertNull(fixture.dao.profile)
        }
        val fields = fieldsAtLimit()
        val fixture = fixture()
        assertEquals(fields, fixture.repo.saveOwn(fields, owner).fields)
        assertEquals(fields, fixture.repo.observe().first().own?.fields)
    }

    @Test
    fun staleEditorIsRejectedWhenInstallationIdentityChanges() = runTest {
        val fixture = fixture()
        val original = fixture.repo.saveOwn(fullFields, owner)
        fixture.session.value = PreferenceAccess(otherOwner)

        assertNull(fixture.repo.observe().first().own)
        assertNull(fixture.repo.observe().first().partner)
        assertTrue(fixture.repo.observeAllIncludingDeleted().first().isEmpty())
        assertFailsWith<IllegalStateException> { fixture.repo.saveOwn(PreferenceFields(), owner) }
        assertEquals(listOf(original.id), fixture.dao.rows.keys.toList())
        assertEquals(fullFields.note, fixture.dao.rows.getValue(original.id).note)
    }

    @Test
    fun sessionIsRecheckedAfterWaitingForDatabaseWriter() = runTest {
        val fixture = fixture()
        fixture.beforeWriter = { fixture.session.value = PreferenceAccess(otherOwner) }

        assertFailsWith<IllegalStateException> { fixture.repo.saveOwn(fullFields, owner) }

        assertTrue(fixture.dao.rows.isEmpty())
        assertNull(fixture.dao.profile)
    }

    @Test
    fun identityChangeDuringWriteRollsBackCardAndFirstPair() = runTest {
        val fixture = fixture()
        fixture.dao.afterUpsert = { fixture.session.value = PreferenceAccess(otherOwner) }

        assertFailsWith<IllegalStateException> { fixture.repo.saveOwn(fullFields, owner) }

        assertTrue(fixture.dao.rows.isEmpty())
        assertNull(fixture.dao.profile)
    }

    @Test
    fun liveObservationHidesFormerPartnerImmediatelyWhenActivePairChanges() = runTest {
        val fixture = fixture(PreferenceAccess(owner, pairA, true))
        fixture.dao.upsertPreference(record(firstId, owner))
        fixture.dao.upsertPreference(record(secondId, partner))
        fixture.dao.upsertPreference(record(thirdId, otherOwner, pairId = pairB))
        val emissions = mutableListOf<PreferenceCards>()
        backgroundScope.launch { fixture.repo.observe().collect { emissions += it } }
        runCurrent()
        assertEquals(partner, emissions.last().partner?.ownerDeviceId)

        fixture.session.value = PreferenceAccess(owner, pairB, true)
        runCurrent()

        assertEquals(otherOwner, emissions.last().partner?.ownerDeviceId)
        assertEquals(owner, emissions.last().own?.ownerDeviceId)
        assertEquals(pairB, emissions.last().access.pairId)
        fixture.session.value = PreferenceAccess(owner)
        runCurrent()
        assertNull(emissions.last().partner)
        assertEquals(owner, emissions.last().own?.ownerDeviceId)
        assertEquals(listOf(owner), fixture.repo.observeAllIncludingDeleted().first().map { it.ownerDeviceId })
    }

    @Test
    fun ownActivePairWinsOverAnOldOwnCardButForeignOldPairsAreNeverVisible() = runTest {
        val fixture = fixture(PreferenceAccess(owner, pairB, true))
        fixture.dao.upsertPreference(record(firstId, owner, updatedAt = 900))
        fixture.dao.upsertPreference(record(secondId, owner, pairId = pairB, updatedAt = 100))
        fixture.dao.upsertPreference(record(thirdId, partner, updatedAt = 1000))

        val cards = fixture.repo.observe().first()

        assertEquals(secondId, cards.own?.id)
        assertNull(cards.partner)
        val saved = fixture.repo.saveOwn(fullFields, owner)
        assertEquals(secondId, saved.id)
        assertEquals(listOf(secondId), fixture.dao.rows.keys.toList().filter { it != thirdId })
        assertEquals(thirdId, fixture.dao.rows[thirdId]?.id)
    }

    @Test
    fun attachOwnMovesOnlyDraftWithANewUuidAndDoesNotChangeCommonPairProfile() = runTest {
        val fixture = fixture()
        val draft = fixture.repo.saveOwn(fullFields, owner)
        val localProfile = fixture.dao.profile
        fixture.dao.upsertPreference(record(secondId, partner, pairId = draft.pairId))
        fixture.session.value = PreferenceAccess(owner, pairA, true)

        fixture.repo.attachOwn(pairA)

        val attached = assertNotNull(fixture.repo.observe().first().own)
        assertNotEquals(draft.id, attached.id)
        assertEquals(pairA, attached.pairId)
        assertEquals(fullFields, attached.fields)
        assertEquals(draft.version + 1, attached.version)
        assertTrue(attached.updatedAt > draft.updatedAt)
        assertEquals(listOf(attached.id), fixture.dao.rows.keys.toList())
        assertEquals(localProfile, fixture.dao.profile)
        fixture.repo.attachOwn(pairA)
        assertEquals(attached, fixture.repo.observe().first().own)
    }

    @Test
    fun attachRejectsArbitraryOrStalePairWithoutChangingRows() = runTest {
        val fixture = fixture()
        val draft = fixture.repo.saveOwn(fullFields, owner)

        assertFailsWith<IllegalStateException> { fixture.repo.attachOwn(pairA) }
        fixture.session.value = PreferenceAccess(owner, pairB, true)
        assertFailsWith<IllegalStateException> { fixture.repo.attachOwn(pairA) }

        assertEquals(draft, fixture.repo.observe().first().own)
        assertEquals(listOf(draft.id), fixture.dao.rows.keys.toList())
    }

    @Test
    fun leavingDeletesAllForeignRowsAndRetainsStableOfflineDraftForNextPair() = runTest {
        val fixture = fixture(PreferenceAccess(owner, pairA, true))
        fixture.dao.upsertPreference(record(firstId, owner, fields = fullFields))
        fixture.dao.upsertPreference(record(secondId, partner))
        fixture.dao.upsertPreference(record(thirdId, otherOwner, pairId = pairB, deletedAt = 50))
        val profile = fixture.dao.profile

        assertFailsWith<IllegalStateException> { fixture.repo.detachPartner() }
        fixture.session.value = PreferenceAccess(owner)
        fixture.repo.detachPartner()

        val draft = assertNotNull(fixture.repo.observe().first().own)
        assertEquals(fullFields, draft.fields)
        assertNotEquals(firstId, draft.id)
        assertNotEquals(pairA, draft.pairId)
        assertEquals(listOf(draft.id), fixture.dao.rows.keys.toList())
        assertEquals(profile, fixture.dao.profile)
        val edited = fixture.repo.saveOwn(fullFields.copy(note = "Офлайн"), owner)
        assertEquals(draft.id, edited.id)
        assertEquals(draft.pairId, edited.pairId)
        fixture.session.value = PreferenceAccess(owner, pairB, true)
        fixture.repo.attachOwn(pairB)
        val attached = assertNotNull(fixture.repo.observe().first().own)
        assertNotEquals(draft.id, attached.id)
        assertEquals(pairB, attached.pairId)
        assertEquals(edited.fields, attached.fields)
        assertNull(fixture.repo.observe().first().partner)
        assertEquals(listOf(attached.id), fixture.dao.rows.keys.toList())
    }

    @Test
    fun detachAndRejoinSamePairPreservesOwnContentAboveServerTombstoneAndAcceptsCanonicalUuid() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val original = record(firstId, owner, fields = fullFields, version = 8)
        fixture.dao.upsertPreference(original)
        fixture.dao.upsertPreference(record(secondId, partner))

        fixture.session.value = PreferenceAccess(owner)
        fixture.repo.detachPartner()
        val draft = assertNotNull(fixture.repo.observe().first().own)
        assertEquals(9L, draft.version)
        assertEquals(fullFields, draft.fields)
        fixture.session.value = access
        fixture.repo.attachOwn(pairA)
        val attached = assertNotNull(fixture.repo.observe().first().own)
        assertEquals(10L, attached.version)
        assertNotEquals(firstId, attached.id)
        assertNotEquals(draft.id, attached.id)

        // Выход мог создать server tombstone original.version + 1.
        val tombstone = remote(original.copy(
            sizes = "", shoeSize = "", treats = "", flowers = "", fragrances = "", avoid = "", note = "",
            deletedAt = attached.updatedAt, updatedAt = attached.updatedAt, version = 9
        ))
        fixture.repo.mergeRemote(listOf(tombstone), access)
        assertEquals(attached, fixture.repo.observe().first().own)

        // Сервер сохраняет уникальный slot пары/автора и возвращает прежний canonical PK.
        val canonical = attached.copy(id = firstId)
        fixture.repo.mergeRemote(listOf(canonical), access)
        assertEquals(canonical, fixture.repo.observe().first().own)
        assertEquals(listOf(firstId), fixture.dao.rows.keys.toList())
        val edited = fixture.repo.saveOwn(fullFields.copy(note = "После повторного входа"), owner)
        assertEquals(firstId, edited.id)
        assertEquals(11L, edited.version)
    }

    @Test
    fun directSaveToNewActivePairAlsoIncrementsExistingOwnVersion() = runTest {
        val fixture = fixture(PreferenceAccess(owner, pairA, true))
        fixture.dao.upsertPreference(record(firstId, owner, fields = fullFields, version = 20))
        fixture.session.value = PreferenceAccess(owner, pairB, true)

        val saved = fixture.repo.saveOwn(fullFields, owner)

        assertEquals(21L, saved.version)
        assertEquals(pairB, saved.pairId)
        assertNotEquals(firstId, saved.id)
        assertEquals(listOf(saved.id), fixture.dao.rows.keys.toList())
    }

    @Test
    fun tombstonesAreHiddenInCardsButExportedAndEditingRestoresOnlyOwn() = runTest {
        val fixture = fixture(PreferenceAccess(owner, pairA, true))
        fixture.dao.upsertPreference(record(firstId, owner, deletedAt = 100))
        fixture.dao.upsertPreference(record(secondId, partner, deletedAt = 100))

        assertNull(fixture.repo.observe().first().own)
        assertNull(fixture.repo.observe().first().partner)
        assertEquals(setOf(firstId, secondId), fixture.repo.observeAllIncludingDeleted().first().map { it.id }.toSet())
        val restored = fixture.repo.saveOwn(fullFields, owner)

        assertEquals(firstId, restored.id)
        assertNull(restored.deletedAt)
        assertEquals(2L, restored.version)
        assertEquals(100L, fixture.dao.rows[secondId]?.deletedAt)
    }

    @Test
    fun mergeUsesVersionThenTimestampAndReplacesClearedFieldsAndTombstones() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val original = record(firstId, partner, fields = fullFields, updatedAt = 100, version = 3)
        fixture.dao.upsertPreference(original)

        fixture.repo.mergeRemote(listOf(remote(original.copy(updatedAt = 1000, version = 2))), access)
        fixture.repo.mergeRemote(listOf(remote(original.copy(updatedAt = 99))), access)
        fixture.repo.mergeRemote(listOf(remote(original.copy(note = "Ничья"))), access)
        assertEquals(original, fixture.dao.rows[firstId])

        val empty = remote(original).copy(fields = PreferenceFields(), updatedAt = 50, version = 4)
        fixture.repo.mergeRemote(listOf(empty), access)
        assertEquals(PreferenceFields(), fixture.repo.observe().first().partner?.fields)
        fixture.repo.mergeRemote(listOf(empty.copy(deletedAt = 60, updatedAt = 60)), access)
        assertNull(fixture.repo.observe().first().partner)
        assertEquals(60L, fixture.repo.observeAllIncludingDeleted().first().single().deletedAt)
        fixture.repo.mergeRemote(listOf(empty.copy(fields = fullFields, updatedAt = 59)), access)
        assertNull(fixture.repo.observe().first().partner)
        fixture.repo.mergeRemote(listOf(empty.copy(fields = fullFields, updatedAt = 61)), access)
        assertEquals(fullFields, fixture.repo.observe().first().partner?.fields)
    }

    @Test
    fun canonicalResponseCannotOverwriteInFlightOwnEditAndNextRevisionPreservesClearedFields() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val outgoingRow = record(firstId, owner, fields = fullFields, updatedAt = 100, version = 10)
        fixture.dao.upsertPreference(outgoingRow)
        val outgoing = remote(outgoingRow)

        // Пока запрос с v10 выполняется, пользователь сохраняет правку и очищает поля.
        val editedFields = fullFields.copy(clothingSize = "", flowers = "", note = "Правка во время отправки")
        val edited = fixture.repo.saveOwn(editedFields, owner)
        assertEquals(firstId, edited.id)
        assertEquals(11L, edited.version)
        assertTrue(edited.updatedAt > outgoing.updatedAt)
        val writesBeforeResponse = fixture.dao.writes

        // Сервер назначил canonical PK и v11 старому payload, сохранив его timestamp.
        fixture.repo.mergeRemote(listOf(outgoing.copy(id = secondId, version = 11)), access)

        assertEquals(edited, fixture.repo.observe().first().own)
        assertEquals(listOf(firstId), fixture.dao.rows.keys.toList())
        assertEquals(writesBeforeResponse, fixture.dao.writes)

        // Следующий ответ подтверждает уже отредактированный payload как canonical v12.
        val canonical = edited.copy(id = secondId, version = 12)
        fixture.repo.mergeRemote(listOf(canonical), access)

        val accepted = assertNotNull(fixture.repo.observe().first().own)
        assertEquals(canonical, accepted)
        assertEquals(edited.updatedAt, accepted.updatedAt)
        assertEquals(editedFields, accepted.fields)
        assertEquals("", accepted.fields.clothingSize)
        assertEquals(fullFields.shoeSize, accepted.fields.shoeSize)
        assertEquals("", accepted.fields.flowers)
        assertEquals(listOf(secondId), fixture.dao.rows.keys.toList())
        assertEquals(listOf(canonical), fixture.repo.observeAllIncludingDeleted().first())
    }

    @Test
    fun mergeRejectsDifferentPairInvalidUuidAndInvalidRevisions() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val valid = remote(record(firstId, partner))

        fixture.repo.mergeRemote(
            listOf(
                valid.copy(pairId = pairB), valid.copy(id = "not-a-uuid"),
                valid.copy(ownerDeviceId = "local"), valid.copy(pairId = ""),
                valid.copy(version = 0), valid.copy(version = -1),
                valid.copy(updatedAt = -1), valid.copy(deletedAt = -1),
                valid.copy(deletedAt = valid.updatedAt + 1)
            ),
            access
        )

        assertTrue(fixture.dao.rows.isEmpty())
        fixture.repo.mergeRemote(listOf(valid), access)
        assertEquals(listOf(firstId), fixture.dao.rows.keys.toList())
    }

    @Test
    fun oversizedRemoteFieldsAreRejectedInsteadOfPersistingOrTruncatingThem() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val valid = remote(record(firstId, partner, fields = fieldsAtLimit()))
        for (fields in oversizedFields()) {
            fixture.repo.mergeRemote(listOf(valid.copy(fields = fields)), access)
        }
        assertTrue(fixture.dao.rows.isEmpty())
        fixture.repo.mergeRemote(listOf(valid), access)
        assertEquals(fieldsAtLimit(), fixture.repo.observe().first().partner?.fields)
    }

    @Test
    fun remoteUuidCannotReassignExistingOwnerOrPair() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val otherPair = record(firstId, owner, pairId = pairB)
        val otherAuthor = record(secondId, owner)
        fixture.dao.upsertPreference(otherPair)
        fixture.dao.upsertPreference(otherAuthor)

        fixture.repo.mergeRemote(
            listOf(
                remote(otherPair).copy(pairId = pairA, version = 100),
                remote(otherAuthor).copy(ownerDeviceId = partner, version = 100)
            ),
            access
        )

        assertEquals(otherPair, fixture.dao.rows[firstId])
        assertEquals(otherAuthor, fixture.dao.rows[secondId])
    }

    @Test
    fun newerRemoteUuidReplacesOnlyTheSamePairAndOwnerSlot() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        fixture.dao.upsertPreference(record(firstId, partner))
        val own = fixture.repo.saveOwn(fullFields, owner)

        fixture.repo.mergeRemote(listOf(remote(record(secondId, partner, updatedAt = 101))), access)

        assertFalse(firstId in fixture.dao.rows)
        assertEquals(secondId, fixture.repo.observe().first().partner?.id)
        assertEquals(own, fixture.repo.observe().first().own)
        assertEquals(2, fixture.dao.rows.size)
    }

    @Test
    fun staleRemoteAccessAndDisconnectedSessionNeverReachWriter() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        val row = remote(record(firstId, partner))
        fixture.session.value = PreferenceAccess(owner, pairB, true)

        fixture.repo.mergeRemote(listOf(row), access)
        fixture.session.value = PreferenceAccess(owner)
        fixture.repo.mergeRemote(listOf(row), fixture.session.value)

        assertTrue(fixture.dao.rows.isEmpty())
        assertEquals(0, fixture.writerCalls)
    }

    @Test
    fun pairChangeDuringRemoteWriteRollsBackWholeBatch() = runTest {
        val access = PreferenceAccess(owner, pairA, true)
        val fixture = fixture(access)
        fixture.dao.afterUpsert = { fixture.session.value = PreferenceAccess(owner, pairB, true) }

        assertFailsWith<IllegalStateException> {
            fixture.repo.mergeRemote(listOf(remote(record(firstId, partner))), access)
        }

        assertTrue(fixture.dao.rows.isEmpty())
    }

    @Test
    fun concurrentOwnSavesKeepOneUuidAndMonotonicVersions() = runTest {
        val fixture = fixture()

        val saved = (1..8).map { index ->
            async { fixture.repo.saveOwn(PreferenceFields(note = "$index"), owner) }
        }.awaitAll()

        assertEquals(1, saved.map { it.id }.toSet().size)
        assertEquals((1L..8L).toList(), saved.map { it.version }.sorted())
        assertEquals(8, saved.map { it.updatedAt }.toSet().size)
        assertEquals(1, fixture.dao.rows.size)
    }

    @Test
    fun unknownIdentityCannotReadOrWriteCards() = runTest {
        val fixture = fixture(PreferenceAccess(""))
        fixture.dao.upsertPreference(record(firstId, owner))

        assertNull(fixture.repo.observe().first().own)
        assertNull(fixture.repo.observe().first().partner)
        assertTrue(fixture.repo.observeAllIncludingDeleted().first().isEmpty())
        assertFailsWith<IllegalArgumentException> { fixture.repo.saveOwn(fullFields, "") }
        assertEquals(1, fixture.dao.rows.size)
    }

    private fun fixture(access: PreferenceAccess = PreferenceAccess(owner)) = Fixture(access)

    private fun fieldsAtLimit(): PreferenceFields {
        val limit = "я".repeat(MAX_PREFERENCE_FIELD_LENGTH)
        return PreferenceFields(
            clothingSize = limit, shoeSize = limit, treats = limit, flowers = limit, fragrances = limit,
            avoid = limit, note = limit, dislikedTreats = limit, dislikedFlowers = limit, dislikedFragrances = limit
        )
    }

    private fun oversizedFields(): List<PreferenceFields> {
        val oversized = "я".repeat(MAX_PREFERENCE_FIELD_LENGTH + 1)
        return listOf(
            fullFields.copy(clothingSize = oversized), fullFields.copy(shoeSize = oversized),
            fullFields.copy(treats = oversized), fullFields.copy(flowers = oversized),
            fullFields.copy(fragrances = oversized), fullFields.copy(avoid = oversized),
            fullFields.copy(note = oversized), fullFields.copy(dislikedTreats = oversized),
            fullFields.copy(dislikedFlowers = oversized), fullFields.copy(dislikedFragrances = oversized)
        )
    }

    private fun record(
        id: String,
        ownerId: String,
        pairId: String = pairA,
        fields: PreferenceFields = PreferenceFields(),
        updatedAt: Long = 100,
        deletedAt: Long? = null,
        version: Long = 1
    ) = PartnerPreferencesEntity(
        id, pairId, ownerId, fields.clothingSize, fields.treats, fields.flowers, fields.fragrances,
        fields.avoid, fields.note, updatedAt, deletedAt, version, fields.shoeSize,
        fields.dislikedTreats, fields.dislikedFlowers, fields.dislikedFragrances
    )

    private fun remote(row: PartnerPreferencesEntity) = PartnerPreferences(
        row.id, row.pairId, row.ownerDeviceId,
        PreferenceFields(
            row.sizes, row.treats, row.flowers, row.fragrances, row.avoid, row.note, row.shoeSize,
            row.dislikedTreats, row.dislikedFlowers, row.dislikedFragrances
        ),
        row.updatedAt, row.deletedAt, row.version
    )

    private class Fixture(access: PreferenceAccess) {
        val session = MemorySession(access)
        val dao = MemoryPreferenceDao()
        var beforeWriter: () -> Unit = {}
        var writerCalls = 0
        val repo = RoomPartnerPreferencesRepository(dao, session) { block ->
            writerCalls++
            beforeWriter()
            dao.inTransaction(block)
        }
    }

    private class MemorySession(initial: PreferenceAccess) : PreferenceSession {
        override val state = MutableStateFlow(initial)
        var value: PreferenceAccess
            get() = state.value
            set(value) { state.value = value }
        override suspend fun current(): PreferenceAccess = value
    }

    private class MemoryPreferenceDao : PartnerPreferencesDao {
        val rows = linkedMapOf<String, PartnerPreferencesEntity>()
        var profile: PairEntity? = null
        var writes = 0
        var afterUpsert: () -> Unit = {}
        private val changes = MutableStateFlow<List<PartnerPreferencesEntity>>(emptyList())

        override fun observePreferencesIncludingDeleted(): Flow<List<PartnerPreferencesEntity>> = changes
        override suspend fun allPreferencesIncludingDeleted(): List<PartnerPreferencesEntity> = ordered()
        override suspend fun preferenceById(id: String): PartnerPreferencesEntity? = rows[id]
        override suspend fun preferenceForOwner(pairId: String, ownerDeviceId: String): PartnerPreferencesEntity? =
            rows.values.firstOrNull { it.pairId == pairId && it.ownerDeviceId == ownerDeviceId }

        override suspend fun upsertPreference(preference: PartnerPreferencesEntity) {
            check(rows.values.none {
                it.id != preference.id && it.pairId == preference.pairId && it.ownerDeviceId == preference.ownerDeviceId
            }) { "UNIQUE pairId, ownerDeviceId" }
            rows[preference.id] = preference
            writes++
            publish()
            afterUpsert()
        }

        override suspend fun deletePreference(id: String) {
            rows.remove(id)
            publish()
        }

        override suspend fun deleteForeignPreferences(ownerDeviceId: String) {
            removeWhere { it.ownerDeviceId != ownerDeviceId }
        }

        override suspend fun deleteOwnPreferencesExcept(ownerDeviceId: String, id: String) {
            removeWhere { it.ownerDeviceId == ownerDeviceId && it.id != id }
        }

        override suspend fun deleteForeignPreferencesOutsidePair(ownerDeviceId: String, pairId: String) {
            removeWhere { it.ownerDeviceId != ownerDeviceId && it.pairId != pairId }
        }

        suspend fun inTransaction(block: suspend () -> Unit) {
            val beforeRows = rows.toMap()
            val beforeProfile = profile
            val beforeWrites = writes
            try {
                block()
            } catch (error: Throwable) {
                rows.clear()
                rows.putAll(beforeRows)
                profile = beforeProfile
                writes = beforeWrites
                publish()
                throw error
            }
        }

        private fun removeWhere(predicate: (PartnerPreferencesEntity) -> Boolean) {
            rows.values.filter(predicate).forEach { rows.remove(it.id) }
            publish()
        }

        private fun ordered() = rows.values.sortedWith(
            compareByDescending<PartnerPreferencesEntity> { it.updatedAt }.thenBy { it.id }
        )
        private fun publish() { changes.value = ordered() }

        override suspend fun currentPair(): PairEntity? = profile
        override suspend fun deleteOtherPairs(id: String) {
            if (profile?.id != id) profile = null
        }
        override suspend fun upsertPair(pair: PairEntity) { profile = pair }
        override suspend fun reassignEvents(sourceId: String, targetId: String) = Unit
        override suspend fun reassignWishes(sourceId: String, targetId: String) = Unit
        override suspend fun reassignGifts(sourceId: String, targetId: String) = Unit
        override suspend fun reassignPokes(sourceId: String, targetId: String) = Unit
        override suspend fun reassignQuizScores(sourceId: String, targetId: String) = Unit
        override suspend fun reassignLessons(sourceId: String, targetId: String) = Unit
        override suspend fun reassignTasks(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCycleDays(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCyclePeriods(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCycleSettings(sourceId: String, targetId: String) = Unit
        override suspend fun reassignCycleForecastSettings(sourceId: String, targetId: String) = Unit
        override suspend fun reassignDiaryEntries(sourceId: String, targetId: String) = Unit
        override suspend fun reassignDiaryReminders(sourceId: String, targetId: String) = Unit
    }
}
