package app.vdvoem.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SyncTokenMigrationTest {
    @Test
    fun `failed secure write keeps legacy token and all preferences for retry`() = runTest {
        val preferences = MemoryTokenPreferences(legacyPreferences())
        val before = preferences.snapshot
        val vault = FailingTokenVault().apply { failWrites = true }
        val settings = SyncSettingsStore(preferences, vault)

        assertFailsWith<IllegalStateException> { settings.current() }

        assertEquals(before, preferences.snapshot)
        assertEquals(LEGACY_TOKEN, preferences.snapshot[stringPreferencesKey("device_token")])
        assertEquals("", vault.read())
        assertEquals(0, preferences.successfulWrites)

        vault.failWrites = false
        val recovered = SyncSettingsStore(preferences, vault).current()

        assertEquals(LEGACY_TOKEN, recovered.deviceToken)
        assertEquals(LOCAL_DEVICE_ID, recovered.localDeviceId)
        assertEquals(LEGACY_TOKEN, vault.read())
        assertNull(preferences.snapshot[stringPreferencesKey("device_token")])
    }

    @Test
    fun `failed secure write preserves staged credentials and journal for recovery`() = runTest {
        val preferences = MemoryTokenPreferences(legacyPreferences())
        val vault = FailingTokenVault()
        val settings = SyncSettingsStore(preferences, vault)
        settings.current()
        val creation = PendingPairCreation(
            sourceId = "local-pair",
            replacement = PairDto(id = "server-pair", nameA = "Анна", nameB = "Борис"),
            credentials = PairCredentialsDto(
                pairId = "server-pair",
                deviceToken = "staged-server-token",
                inviteCode = "ABCD"
            )
        )
        settings.stagePairCreation(creation)
        val before = preferences.snapshot
        val journal = assertNotNull(before[stringPreferencesKey("pending_pair_creation")])
        assertFalse(journal.contains(creation.credentials.deviceToken))
        vault.failWrites = true

        assertFailsWith<IllegalStateException> { settings.finishPairCreation(creation) }

        assertEquals(before, preferences.snapshot)
        assertEquals(LEGACY_TOKEN, vault.read())
        assertEquals(creation.credentials.deviceToken, vault.readStaged())
        val recreated = SyncSettingsStore(preferences, vault)
        val recovered = assertNotNull(recreated.pendingPairCreation())
        assertEquals(creation, recovered)
        assertEquals("legacy-pair", recreated.current().pairId)

        vault.failWrites = false
        recreated.finishPairCreation(recovered)

        val connected = recreated.current()
        assertEquals("server-pair", connected.pairId)
        assertEquals(creation.credentials.deviceToken, connected.deviceToken)
        assertEquals(LOCAL_DEVICE_ID, connected.localDeviceId)
        assertEquals("ABCD", connected.inviteCode)
        assertTrue(connected.enabled)
        assertEquals(0L, connected.lastServerTime)
        assertEquals(0L, connected.lastPushedAt)
        assertNull(preferences.snapshot[stringPreferencesKey("pending_pair_creation")])
        assertEquals("", vault.readStaged())
    }

    @Test
    fun `successful migration preserves token installation id and every other settings key`() = runTest {
        val initial = legacyPreferences()
        val preferences = MemoryTokenPreferences(initial)
        val vault = InMemoryTokenVault()
        val settings = SyncSettingsStore(preferences, vault)

        val migrated = settings.current()

        assertEquals(
            SyncSettings(
                serverUrl = "https://sync.example.test",
                deviceToken = LEGACY_TOKEN,
                pairId = "legacy-pair",
                inviteCode = "WXYZ",
                lastServerTime = 91L,
                lastPushedAt = 42L,
                enabled = true,
                localDeviceId = LOCAL_DEVICE_ID
            ),
            migrated
        )
        assertEquals(LEGACY_TOKEN, vault.read())
        assertEquals(LOCAL_DEVICE_ID, settings.deviceId())
        val expectedPreferences = initial.toMutablePreferences().apply {
            remove(stringPreferencesKey("device_token"))
        }.toPreferences()
        assertEquals(expectedPreferences, preferences.snapshot)
        val writesAfterMigration = preferences.successfulWrites

        assertEquals(migrated, SyncSettingsStore(preferences, vault).current())
        assertEquals(writesAfterMigration, preferences.successfulWrites)
        assertEquals(expectedPreferences, preferences.snapshot)
    }

    private fun legacyPreferences(): Preferences = preferencesOf(
        stringPreferencesKey("server_url") to "https://sync.example.test",
        stringPreferencesKey("device_token") to LEGACY_TOKEN,
        stringPreferencesKey("pair_id") to "legacy-pair",
        stringPreferencesKey("invite_code") to "WXYZ",
        longPreferencesKey("last_server_time") to 91L,
        longPreferencesKey("last_pushed_at") to 42L,
        stringPreferencesKey("acknowledged_sync_versions") to """{"legacy-pair/event/event-1":42}""",
        booleanPreferencesKey("enabled") to true,
        stringPreferencesKey("local_device_id") to LOCAL_DEVICE_ID,
        stringPreferencesKey("future_setting") to "preserve-unknown-key"
    )

    private class MemoryTokenPreferences(initial: Preferences) : DataStore<Preferences> {
        private val state = MutableStateFlow(initial)
        private val mutex = Mutex()
        var successfulWrites = 0
            private set
        val snapshot: Preferences get() = state.value
        override val data: Flow<Preferences> = state

        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock {
                transform(state.value).also {
                    state.value = it
                    successfulWrites++
                }
            }
    }

    private class FailingTokenVault : TokenVault {
        private val delegate = InMemoryTokenVault()
        var failWrites = false

        override fun read(): String = delegate.read()
        override fun write(token: String) {
            check(!failWrites) { "Не удалось сохранить токен в защищённом хранилище" }
            delegate.write(token)
        }
        override fun clear() = delegate.clear()
        override fun readStaged(): String = delegate.readStaged()
        override fun writeStaged(token: String) = delegate.writeStaged(token)
        override fun clearStaged() = delegate.clearStaged()
    }

    private companion object {
        const val LEGACY_TOKEN = "legacy-device-token"
        const val LOCAL_DEVICE_ID = "existing-installation-id"
    }
}
