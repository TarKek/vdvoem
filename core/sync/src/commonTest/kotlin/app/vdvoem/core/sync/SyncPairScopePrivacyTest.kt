package app.vdvoem.core.sync

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class SyncPairScopePrivacyTest {
    @Test
    fun leaveKeepsServerProvenanceAfterCredentialsAndStoreAreRecreatedWithoutAnyAcknowledgement() = runTest {
        val preferences = MemoryPairScopePreferences()
        val vault = InMemoryTokenVault()
        val settings = SyncSettingsStore(preferences, vault)
        settings.setServerUrl("https://sync.example.test")
        settings.saveCredentials(OLD_PAIR, "old-device-token", "ABCD")
        assertTrue(settings.acknowledgements(OLD_PAIR).isEmpty())

        settings.clearCredentials()
        val recreated = SyncSettingsStore(preferences, vault)

        assertTrue(recreated.wasServerPair(OLD_PAIR))
        assertFalse(recreated.wasServerPair(LOCAL_PAIR))
        assertEquals("", recreated.current().pairId)
        assertEquals("", recreated.current().deviceToken)
        assertFalse(recreated.current().enabled)
        assertEquals("https://sync.example.test", recreated.current().serverUrl)
    }

    @Test
    fun everyRetiredPairRemainsKnownAcrossAnotherConnectionAndSettingsReset() = runTest {
        val preferences = MemoryPairScopePreferences()
        val settings = SyncSettingsStore(preferences)
        settings.saveCredentials(OLD_PAIR, "first-device-token", "ABCD")
        settings.clearCredentials()
        settings.saveCredentials(NEXT_PAIR, "second-device-token", "EFGH")

        settings.clear()
        val recreated = SyncSettingsStore(preferences)

        assertTrue(recreated.wasServerPair(OLD_PAIR))
        assertTrue(recreated.wasServerPair(NEXT_PAIR))
        assertFalse(recreated.wasServerPair(LOCAL_PAIR))
        assertFalse(recreated.wasServerPair(""))
        assertEquals(SyncSettings(), recreated.current())
    }

    @Test
    fun acknowledgedLegacyServerPairIsRecognizedAfterAnOldLeaveWithoutRetiredMarker() = runTest {
        val preferences = MemoryPairScopePreferences()
        val settings = SyncSettingsStore(preferences)
        settings.markPushed(OLD_PAIR, ChangesDto(pair = PairDto(id = OLD_PAIR, updatedAt = 17L)))

        val recreated = SyncSettingsStore(preferences)

        assertTrue(recreated.wasServerPair(OLD_PAIR))
        assertFalse(recreated.wasServerPair(LOCAL_PAIR))
    }

    @Test
    fun legacyLeaveThenClearPreservesAcknowledgedServerPairsWithoutRetiringEntityIds() = runTest {
        val preferences = MemoryPairScopePreferences()
        val settings = SyncSettingsStore(preferences)
        // Состояние после старого leave: нет credentials/retired IDs, остались только acks.
        // UUID сущности намеренно совпадает с ID другой, никогда не подключённой пары.
        settings.markPushed(OLD_PAIR, ChangesDto(
            cycleDays = listOf(CycleDayDto(id = LOCAL_PAIR, updatedAt = 17L)),
            cycleSettings = listOf(CycleSettingsDto(id = OLD_PAIR, updatedAt = 18L))
        ))
        settings.markPushed(NEXT_PAIR, ChangesDto(
            cycleDays = listOf(CycleDayDto(id = LOCAL_PAIR, updatedAt = 19L))
        ))
        assertEquals(SyncSettings(), settings.current())

        settings.clear()
        val recreated = SyncSettingsStore(preferences)

        assertTrue(recreated.wasServerPair(OLD_PAIR))
        assertTrue(recreated.wasServerPair(NEXT_PAIR))
        assertFalse(recreated.wasServerPair(LOCAL_PAIR))
        assertTrue(recreated.acknowledgements(OLD_PAIR).isEmpty())
        assertTrue(recreated.acknowledgements(NEXT_PAIR).isEmpty())
        assertEquals(SyncSettings(), recreated.current())

        recreated.clear()
        assertTrue(SyncSettingsStore(preferences).wasServerPair(OLD_PAIR))
        assertTrue(SyncSettingsStore(preferences).wasServerPair(NEXT_PAIR))
    }

    @Test
    fun neverConnectedLocalPairAndUnconfiguredLeaveDoNotInventServerProvenance() = runTest {
        val preferences = MemoryPairScopePreferences()
        val settings = SyncSettingsStore(preferences)

        settings.clearCredentials()

        assertFalse(SyncSettingsStore(preferences).wasServerPair(LOCAL_PAIR))
    }

    private class MemoryPairScopePreferences : DataStore<Preferences> {
        private val state = MutableStateFlow(emptyPreferences())
        private val mutex = Mutex()
        override val data: Flow<Preferences> = state
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            mutex.withLock { transform(state.value).also { state.value = it } }
    }

    private companion object {
        const val OLD_PAIR = "00000000-0000-4000-8000-000000000001"
        const val NEXT_PAIR = "00000000-0000-4000-8000-000000000002"
        const val LOCAL_PAIR = "00000000-0000-4000-8000-000000000003"
    }
}
