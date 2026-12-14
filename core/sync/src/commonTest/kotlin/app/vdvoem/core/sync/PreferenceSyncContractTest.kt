package app.vdvoem.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.stringPreferencesKey
import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlin.test.assertTrue

class PreferenceSyncContractTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    @Test
    fun olderPayloadWithoutPreferencesStillDecodesAsEmptyChanges() {
        val changes = json.decodeFromString(
            ChangesDto.serializer(),
            """{"serverTime":71,"applied":1,"conflicts":[]}"""
        )

        assertTrue(changes.partnerPreferences.isEmpty())
        assertTrue(changes.isEmpty)
        assertEquals(71L, changes.serverTime)
    }

    @Test
    fun v15SizesAreKeptVerbatimWithoutGuessingAShoeSizeOrDislikes() {
        val legacy = json.decodeFromString(
            PartnerPreferencesDto.serializer(),
            """{"id":"card","pairId":"pair","ownerDeviceId":"owner","sizes":"  M / 38\nОбувь 39 EU  "}"""
        )
        val original = "  M / 38\nОбувь 39 EU  "
        assertNull(legacy.shoeSize)
        assertNull(legacy.dislikedTreats)
        assertNull(legacy.dislikedFlowers)
        assertNull(legacy.dislikedFragrances)
        val card = legacy.toPreferenceDomain()
        assertEquals(PreferenceFields(clothingSize = original), card.fields)
        val encoded = json.encodeToJsonElement(PartnerPreferencesDto.serializer(), card.toPreferenceDto()).jsonObject
        assertEquals(JsonPrimitive(original), encoded["sizes"])
        for (key in listOf("shoeSize", "dislikedTreats", "dislikedFlowers", "dislikedFragrances")) {
            assertEquals(JsonPrimitive(""), encoded[key])
        }
        assertFalse("clothingSize" in encoded)
    }

    @Test
    fun v16KeepsLikesAndAvoidSeparateAndOnlyMissingKeysUseCachedValues() {
        val v16 = json.decodeFromString(
            PartnerPreferencesDto.serializer(),
            """{
                "id":"card", "pairId":"pair", "ownerDeviceId":"owner", "shoeSize":"41 EU",
                "treats":"Мёд", "flowers":"Ирисы", "fragrances":"Цитрус", "avoid":"Орехи"
            }"""
        )
        val original = PreferenceFields(
            shoeSize = "41 EU", treats = "Мёд", flowers = "Ирисы", fragrances = "Цитрус", avoid = "Орехи"
        )
        assertEquals(original, v16.toPreferenceDomain().fields)
        val cached = PreferenceFields(
            shoeSize = "38", dislikedTreats = "Мята", dislikedFlowers = "Лилии", dislikedFragrances = "Кедр"
        )
        assertEquals(original.copy(dislikedTreats = "Мята", dislikedFlowers = "Лилии", dislikedFragrances = "Кедр"),
            v16.toPreferenceDomain(cached).fields)
        val partial = v16.copy(dislikedTreats = "", dislikedFragrances = "Мускус")
        assertEquals(original.copy(dislikedFlowers = "Лилии", dislikedFragrances = "Мускус"),
            partial.toPreferenceDomain(cached).fields)
    }

    @Test
    fun wireCardPreservesAllFieldsIdentityAndDeletionMetadata() {
        val changes = json.decodeFromString(
            ChangesDto.serializer(),
            """{
                "serverTime":9,
                "partnerPreferences":[{
                    "id":"card", "pairId":"pair", "ownerDeviceId":"owner",
                    "sizes":"  M / 38  ", "shoeSize":"  EU 39½  ", "treats":"Шоколад\nБез орехов",
                    "flowers":"Пионы 🌸", "fragrances":"Цитрус",
                    "dislikedTreats":"  Изюм\nМёд  ", "dislikedFlowers":"Розы 🌹", "dislikedFragrances":"Кедр",
                    "avoid":"Лилии", "note":"Пробелы и переносы\n",
                    "updatedAt":150, "deletedAt":149, "version":7
                }]
            }"""
        )
        val expected = PartnerPreferences(
            id = "card", pairId = "pair", ownerDeviceId = "owner",
            fields = PreferenceFields(
                clothingSize = "  M / 38  ", shoeSize = "  EU 39½  ", treats = "Шоколад\nБез орехов",
                flowers = "Пионы 🌸", fragrances = "Цитрус",
                dislikedTreats = "  Изюм\nМёд  ", dislikedFlowers = "Розы 🌹", dislikedFragrances = "Кедр",
                avoid = "Лилии", note = "Пробелы и переносы\n"
            ),
            updatedAt = 150, deletedAt = 149, version = 7
        )

        assertEquals(expected, changes.partnerPreferences.single().toPreferenceDomain())
        assertEquals(
            PartnerPreferencesDto(
                id = "card", pairId = "pair", ownerDeviceId = "owner",
                sizes = "  M / 38  ", shoeSize = "  EU 39½  ", treats = "Шоколад\nБез орехов",
                flowers = "Пионы 🌸", fragrances = "Цитрус",
                dislikedTreats = "  Изюм\nМёд  ", dislikedFlowers = "Розы 🌹", dislikedFragrances = "Кедр",
                avoid = "Лилии", note = "Пробелы и переносы\n",
                updatedAt = 150, deletedAt = 149, version = 7, extra = emptyMap()
            ),
            expected.toPreferenceDto()
        )
        assertEquals(1, changes.size)
        assertFalse(changes.isEmpty)
        assertEquals(150L, changes.maxUpdatedAt())
        assertEquals(9L, changes.serverTime)
    }

    @Test
    fun clearingOneFieldKeepsOtherValuesInBothDirections() {
        val fields = PreferenceFields(
            clothingSize = "L", shoeSize = "42 EU", note = "Без изменений", avoid = "Орехи",
            treats = "Чай", flowers = "Пионы", fragrances = "Мята",
            dislikedTreats = "Кофе", dislikedFlowers = "Розы", dislikedFragrances = "Ваниль"
        )
        for (edited in listOf(
            fields.copy(clothingSize = ""), fields.copy(shoeSize = ""),
            fields.copy(treats = ""), fields.copy(flowers = ""), fields.copy(fragrances = ""),
            fields.copy(dislikedTreats = ""), fields.copy(dislikedFlowers = ""), fields.copy(dislikedFragrances = "")
        )) {
            val card = PartnerPreferences("card", "pair", "owner", edited, updatedAt = 152)
            val encoded = json.encodeToJsonElement(PartnerPreferencesDto.serializer(), card.toPreferenceDto()).jsonObject
            assertEquals(JsonPrimitive(edited.clothingSize), encoded["sizes"])
            assertEquals(JsonPrimitive(edited.shoeSize), encoded["shoeSize"])
            assertEquals(JsonPrimitive(edited.dislikedTreats), encoded["dislikedTreats"])
            assertEquals(JsonPrimitive(edited.dislikedFlowers), encoded["dislikedFlowers"])
            assertEquals(JsonPrimitive(edited.dislikedFragrances), encoded["dislikedFragrances"])
            val incoming = json.decodeFromJsonElement(PartnerPreferencesDto.serializer(), encoded)
            assertEquals(card, incoming.toPreferenceDomain(cached = fields))
        }
    }

    @Test
    fun clearingEveryFieldIsEncodedExplicitlyAndDecodedAsAFullEmptyCard() {
        val cleared = PartnerPreferences(
            id = "card", pairId = "pair", ownerDeviceId = "owner",
            fields = PreferenceFields(), updatedAt = 151, version = 8
        )
        val encoded = json.encodeToJsonElement(PartnerPreferencesDto.serializer(), cleared.toPreferenceDto()).jsonObject

        for (field in listOf(
            "sizes", "shoeSize", "treats", "flowers", "fragrances", "avoid", "note",
            "dislikedTreats", "dislikedFlowers", "dislikedFragrances"
        )) {
            assertEquals(JsonPrimitive(""), encoded[field], "Explicit clearing must include $field")
        }
        val incoming = json.decodeFromString(
            PartnerPreferencesDto.serializer(),
            """{
                "id":"card", "pairId":"pair", "ownerDeviceId":"owner",
                "sizes":"", "shoeSize":"", "treats":"", "flowers":"", "fragrances":"", "avoid":"", "note":"",
                "dislikedTreats":"", "dislikedFlowers":"", "dislikedFragrances":"",
                "updatedAt":151, "version":8
            }"""
        )
        assertEquals(cleared, incoming.toPreferenceDomain())
    }

    @Test
    fun preferenceAcknowledgementsPersistAndMatchOnlyTheReturnedVersionAndPair() = runTest {
        val preferences = PreferenceContractDataStore()
        val store = SyncSettingsStore(preferences)
        val cleared = PartnerPreferencesDto(
            id = "card", pairId = "pair", ownerDeviceId = "owner", updatedAt = 100, shoeSize = "",
            dislikedTreats = "", dislikedFlowers = "", dislikedFragrances = "", extra = emptyMap()
        )
        store.markPushed("pair", ChangesDto(partnerPreferences = listOf(cleared)))
        for (partial in listOf(
            cleared.copy(extra = null), cleared.copy(shoeSize = null), cleared.copy(dislikedTreats = null),
            cleared.copy(dislikedFlowers = null), cleared.copy(dislikedFragrances = null)
        )) {
            store.markPushed("pair", ChangesDto(partnerPreferences = listOf(partial.copy(updatedAt = 101))))
        }

        val recreated = SyncSettingsStore(preferences)
        val acknowledged = recreated.acknowledgements("pair")

        assertEquals(mapOf("pair/preferences/card" to 100L), acknowledged)
        assertFalse(isPendingVersion(acknowledged, "pair", "preferences", "card", 100))
        assertTrue(isPendingVersion(acknowledged, "pair", "preferences", "card", 101))
        assertTrue(isPendingVersion(acknowledged, "pair", "preferences", "card", 99))
        assertTrue(isPendingVersion(acknowledged, "other-pair", "preferences", "card", 100))
        assertTrue(isPendingVersion(acknowledged, "pair", "wish", "card", 100))
        assertTrue(recreated.acknowledgements("other-pair").isEmpty())
    }

    @Test
    fun firstSessionEmissionAlreadyContainsThePersistedOwner() = runTest {
        val preferences = PreferenceContractDataStore()
        val store = SyncSettingsStore(preferences)
        assertEquals("", store.current().localDeviceId)

        val first = SyncPreferenceSession(store).state.first()

        assertTrue(first.ownerDeviceId.matches(Regex("[0-9a-fA-F-]{36}")))
        assertEquals(store.current().localDeviceId, first.ownerDeviceId)
        assertEquals(PreferenceAccess(first.ownerDeviceId), first)
        val recreated = SyncPreferenceSession(SyncSettingsStore(preferences))
        assertEquals(first, recreated.current())
        assertEquals(first, recreated.state.first())
    }

    @Test
    fun sessionExposesAPairOnlyWithCredentialsAndKeepsItsOwnerAfterLeave() = runTest {
        val store = SyncSettingsStore(PreferenceContractDataStore(), InMemoryTokenVault())
        val owner = store.deviceId()
        val session = SyncPreferenceSession(store)
        store.setServerUrl("https://sync.example.test")
        store.setPairId("pair")
        assertEquals(PreferenceAccess(owner), session.current())

        store.saveCredentials("pair", "device-token", "ABCD")
        assertEquals(PreferenceAccess(owner, "pair", true), session.current())
        assertEquals(PreferenceAccess(owner, "pair", true), session.state.first())

        store.clearCredentials()
        assertEquals(PreferenceAccess(owner), session.current())
        assertEquals(PreferenceAccess(owner), session.state.first())

        store.setDeviceToken("device-token")
        assertEquals(PreferenceAccess(owner), session.current())
    }

    @Test
    fun pendingCreationHidesBothOldAndNewVaultTokensUntilTheCommitRecovers() = runTest {
        val preferences = PreferenceContractDataStore()
        val vault = InMemoryTokenVault()
        val store = SyncSettingsStore(preferences, vault)
        store.setServerUrl("https://sync.example.test")
        store.saveCredentials("old-pair", "old-token", "ABCD")
        val owner = store.deviceId()
        val creation = PendingPairCreation(
            sourceId = "local-pair", replacement = PairDto(id = "new-pair"),
            credentials = PairCredentialsDto("new-pair", "new-token", "EFGH")
        )
        store.stagePairCreation(creation)
        assertEquals("", store.current().deviceToken)
        assertEquals(PreferenceAccess(owner), SyncPreferenceSession(store).current())
        val creationKey = stringPreferencesKey("pending_pair_creation")
        preferences.rejectUpdate = { before, after -> before[creationKey] != null && after[creationKey] == null }

        assertFailsWith<IllegalStateException> { store.finishPairCreation(creation) }

        assertEquals("new-token", vault.read())
        val restored = SyncSettingsStore(preferences, vault)
        assertEquals("old-pair", restored.current().pairId)
        assertEquals("", restored.settings.first().deviceToken)
        assertEquals(PreferenceAccess(owner), SyncPreferenceSession(restored).state.first())
        assertEquals(creation, restored.pendingPairCreation())
        preferences.rejectUpdate = null
        restored.finishPairCreation(assertNotNull(restored.pendingPairCreation()))
        assertNull(restored.pendingPairCreation())
        assertEquals("new-pair", restored.current().pairId)
        assertEquals("new-token", restored.current().deviceToken)
        assertEquals(PreferenceAccess(owner, "new-pair", true), SyncPreferenceSession(restored).current())
    }

    @Test
    fun pendingDetachSurvivesCredentialCleanupAndBlocksNewCredentialsUntilFinished() = runTest {
        val preferences = PreferenceContractDataStore()
        val vault = InMemoryTokenVault()
        val store = SyncSettingsStore(preferences, vault)
        store.setServerUrl("https://sync.example.test")
        store.saveCredentials("pair", "device-token", "ABCD")
        val owner = store.deviceId()

        store.stagePreferenceDetach()

        val restored = SyncSettingsStore(preferences, vault)
        assertTrue(restored.pendingPreferenceDetach())
        assertEquals("device-token", vault.read())
        assertEquals("", restored.current().deviceToken)
        assertEquals(PreferenceAccess(owner), SyncPreferenceSession(restored).current())
        restored.clearCredentials()
        assertTrue(restored.pendingPreferenceDetach())
        assertFailsWith<IllegalStateException> { restored.saveCredentials("next-pair", "next-token", "EFGH") }
        assertEquals("", restored.current().deviceToken)
        restored.finishPreferenceDetach()
        assertFalse(restored.pendingPreferenceDetach())
        restored.saveCredentials("next-pair", "next-token", "EFGH")
        assertEquals(PreferenceAccess(owner, "next-pair", true), SyncPreferenceSession(restored).current())
    }

    @Test
    fun rejectedPairTransitionNeverOverwritesTheExistingJournalToken() = runTest {
        for (pendingCreation in listOf(false, true)) {
            val preferences = PreferenceContractDataStore()
            val vault = InMemoryTokenVault()
            val store = SyncSettingsStore(preferences, vault)
            val credentials = PairCredentialsDto("pair", "staged-token", "ABCD")
            val creation = PendingPairCreation("local-pair", PairDto(id = "pair"), credentials)
            if (pendingCreation) store.stagePairCreation(creation) else store.stagePairJoin(credentials)
            val before = preferences.snapshot

            assertFailsWith<IllegalStateException> {
                store.stagePairCreation(creation.copy(credentials = credentials.copy(deviceToken = "different-token")))
            }
            assertFailsWith<IllegalStateException> { store.stagePairJoin(credentials.copy(deviceToken = "different-token")) }

            assertEquals("staged-token", vault.readStaged())
            assertEquals(before, preferences.snapshot)
            val restored = SyncSettingsStore(preferences, vault)
            if (pendingCreation) assertEquals(creation, restored.pendingPairCreation())
            else assertEquals(credentials, restored.pendingPairJoin())
        }
    }

    @Test
    fun preferenceKeySurvivesLeaveAndReconnectButFullResetCreatesANewIdentity() = runTest {
        val preferences = PreferenceContractDataStore()
        val vault = InMemoryTokenVault()
        val store = SyncSettingsStore(preferences, vault)
        store.setServerUrl("https://sync.example.test")
        store.saveCredentials("pair", "device-token", "ABCD")
        val owner = store.deviceId()
        val original = store.preferenceKey()
        assertTrue(original.matches(Regex("[0-9a-fA-F]{64}")))

        store.clearCredentials()

        assertEquals(original, store.preferenceKey())
        val recreated = SyncSettingsStore(preferences, vault)
        assertEquals(original, recreated.preferenceKey())
        recreated.saveCredentials("other-pair", "replacement-token", "EFGH")
        assertEquals(original, recreated.preferenceKey())
        assertEquals(owner, recreated.deviceId())
        assertFalse(preferences.snapshot.asMap().values.any { it.toString().contains(original) })

        recreated.clear()

        assertEquals("", vault.readPreferenceKey())
        val reset = SyncSettingsStore(preferences, vault)
        val replacement = reset.preferenceKey()
        assertTrue(replacement.matches(Regex("[0-9a-fA-F]{64}")))
        assertNotEquals(original, replacement)
        assertEquals(replacement, SyncSettingsStore(preferences, vault).preferenceKey())
        assertNotEquals(owner, reset.deviceId())
        assertFalse(preferences.snapshot.asMap().values.any {
            it.toString().contains(original) || it.toString().contains(replacement)
        })
    }

    @Test
    fun securePreferenceKeyReadFailureDoesNotGenerateAFallbackIdentity() = runTest {
        val preferences = PreferenceContractDataStore()
        val vault = FailingPreferenceIdentityVault()
        val original = "a".repeat(64)
        vault.writePreferenceKey(original)
        val store = SyncSettingsStore(preferences, vault)
        store.setServerUrl("https://sync.example.test")
        val before = preferences.snapshot
        val failure = IllegalStateException("Secure preference identity read failed")
        vault.readFailure = failure

        repeat(2) {
            assertSame(failure, assertFailsWith<IllegalStateException> { store.preferenceKey() })
            assertSame(failure, assertFailsWith<IllegalStateException> {
                SyncSettingsStore(preferences, vault).preferenceKey()
            })
        }

        assertEquals(before, preferences.snapshot)
        assertEquals(1, vault.successfulKeyWrites)
        vault.readFailure = null
        assertEquals(original, store.preferenceKey())
        assertEquals(1, vault.successfulKeyWrites)
    }

    @Test
    fun securePreferenceKeyWriteFailureDoesNotReturnOrCacheAnUnpersistedIdentity() = runTest {
        val preferences = PreferenceContractDataStore()
        val vault = FailingPreferenceIdentityVault()
        val store = SyncSettingsStore(preferences, vault)
        store.setServerUrl("https://sync.example.test")
        val before = preferences.snapshot
        val failure = IllegalStateException("Secure preference identity write failed")
        vault.writeFailure = failure

        repeat(2) {
            assertSame(failure, assertFailsWith<IllegalStateException> { store.preferenceKey() })
        }
        assertSame(failure, assertFailsWith<IllegalStateException> {
            SyncSettingsStore(preferences, vault).preferenceKey()
        })
        assertEquals("", vault.readPreferenceKey())
        assertEquals(0, vault.successfulKeyWrites)
        assertEquals(before, preferences.snapshot)

        vault.writeFailure = null
        val recovered = store.preferenceKey()
        assertTrue(recovered.matches(Regex("[0-9a-fA-F]{64}")))
        assertEquals(recovered, vault.readPreferenceKey())
        assertEquals(recovered, SyncSettingsStore(preferences, vault).preferenceKey())
        assertEquals(1, vault.successfulKeyWrites)
        assertEquals(before, preferences.snapshot)
    }

    @Test
    fun vaultWithoutPreferenceIdentitySupportFailsClosedWithoutWritingPreferences() = runTest {
        val preferences = PreferenceContractDataStore()
        val tokenOnlyVault = object : TokenVault {
            override fun read() = "device-token"
            override fun write(token: String) = Unit
            override fun clear() = Unit
            override fun readStaged() = ""
            override fun writeStaged(token: String) = Unit
            override fun clearStaged() = Unit
        }
        val store = SyncSettingsStore(preferences, tokenOnlyVault)
        val before = preferences.snapshot

        repeat(2) { assertFailsWith<IllegalStateException> { store.preferenceKey() } }

        assertEquals("", tokenOnlyVault.readPreferenceKey())
        assertEquals(before, preferences.snapshot)
    }
}

private class FailingPreferenceIdentityVault(
    private val delegate: InMemoryTokenVault = InMemoryTokenVault()
) : TokenVault by delegate {
    var readFailure: IllegalStateException? = null
    var writeFailure: IllegalStateException? = null
    var successfulKeyWrites = 0
        private set

    override fun readPreferenceKey(): String {
        readFailure?.let { throw it }
        return delegate.readPreferenceKey()
    }

    override fun writePreferenceKey(key: String) {
        writeFailure?.let { throw it }
        delegate.writePreferenceKey(key)
        successfulKeyWrites++
    }
}

private class PreferenceContractDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val mutex = Mutex()
    override val data: Flow<Preferences> = state
    val snapshot: Preferences get() = state.value
    var rejectUpdate: ((Preferences, Preferences) -> Boolean)? = null

    override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences = mutex.withLock {
        val before = state.value
        val updated = transform(before)
        check(rejectUpdate?.invoke(before, updated) != true) { "DataStore commit failed" }
        updated.also { state.value = it }
    }
}
