package app.vdvoem.ui.pair

import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.sync.SyncResult
import app.vdvoem.core.sync.SyncSettings
import app.vdvoem.core.sync.SyncStatus
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlin.test.*

@OptIn(ExperimentalCoroutinesApi::class)
class ConnectPairViewModelTest {
    private val dispatcher = StandardTestDispatcher()
    private val local = CompletableDeferred<Pair?>()
    private val profile = MutableStateFlow<Pair?>(null)
    private val settings = MutableStateFlow(SyncSettings())
    private val configured = SyncSettings("https://example.org", "test", "pair", "SERVER01")
    private val reply = CompletableDeferred<SyncResult>()
    private val requests = mutableListOf<String>()
    private lateinit var model: ConnectPairViewModel

    @BeforeTest fun setUp() {
        Dispatchers.setMain(dispatcher)
        val repository = object : PairRepository {
            override fun observe() = profile
            override suspend fun current() = local.await()
            override suspend fun save(pair: Pair) { profile.value = pair }
        }
        model = ConnectPairViewModel(PairConnection(
            settings = settings,
            status = MutableStateFlow(SyncStatus.Idle),
            currentSettings = { settings.value },
            setServerUrl = { settings.value = settings.value.copy(serverUrl = it) },
            createPair = { _, _, _, _, _ -> requests += "create"; reply.await() },
            joinPair = { requests += it; reply.await() },
            syncNow = { error("Unexpected sync") },
            leavePair = { error("Unexpected leave") }
        ), repository)
        model.onServerChange(configured.serverUrl)
    }

    @AfterTest fun tearDown() {
        model.viewModelScope.cancel()
        Dispatchers.resetMain()
    }

    @Test fun delayedProfileOnlyFillsUntouchedFields() = runTest(dispatcher) {
        runCurrent()
        model.onNamesChange("Анна", "")
        model.onSinceChange(123L)
        local.complete(Pair("local", "Аня", "Виктор", 456L))
        runCurrent()
        val form = assertIs<ConnectState.Form>(model.state.value)
        assertEquals("Анна", form.nameA)
        assertEquals("Виктор", form.nameB)
        assertEquals(123L, form.sinceMillis)
    }

    @Test fun clearedNameStaysEmptyWhenProfileArrives() = runTest(dispatcher) {
        model.onNamesChange("", "Виктор")
        model.onNamesChange("", "")
        local.complete(Pair("local", "Аня", "Виктор", 456L))
        runCurrent()
        val form = assertIs<ConnectState.Form>(model.state.value)
        assertEquals("", form.nameB)
        assertEquals(456L, form.sinceMillis)
    }

    @Test fun explicitJoinCodeSurvivesSuccessAndDismissUsesLatestProfile() = runTest(dispatcher) {
        model.onInviteCodeChange("OLD00000")
        model.join(" ab-12 cd34 ")
        model.join("OTHER123")
        model.createPair()
        local.complete(null)
        runCurrent()
        assertEquals(listOf("AB12CD34"), requests)
        settings.value = configured
        reply.complete(SyncResult.Success(1, 1, 1L))
        runCurrent()
        profile.value = Pair("pair", "Анна", "Виктор", 123L)
        runCurrent()
        assertEquals(ConnectState.Created("pair", "AB12CD34"), model.state.value)
        model.dismissCreated()
        runCurrent()
        val connected = assertIs<ConnectState.Connected>(model.state.value)
        assertEquals("AB12CD34", connected.inviteCode)
        assertEquals("Анна", connected.nameA)
        assertEquals("Виктор", connected.nameB)
        assertEquals(123L, connected.sinceMillis)
    }

    @Test fun failedJoinKeepsExplicitCodeForRetry() = runTest(dispatcher) {
        model.onInviteCodeChange("OLD00000")
        model.join("ab-12 cd34")
        reply.complete(SyncResult.Error("offline"))
        runCurrent()
        val form = assertIs<ConnectState.Form>(model.state.value)
        assertEquals("AB12CD34", form.inviteCode)
        assertEquals("offline", form.error)
        assertFalse(form.busy)
        model.join()
        runCurrent()
        assertEquals(listOf("AB12CD34", "AB12CD34"), requests)
    }

    @Test fun createBlocksRepeatedCreateAndJoinUntilReply() = runTest(dispatcher) {
        local.complete(null)
        model.createPair()
        runCurrent()
        model.createPair()
        model.join("AB12CD34")
        runCurrent()
        assertEquals(listOf("create"), requests)
        settings.value = configured
        reply.complete(SyncResult.Success(0, 0, 1L))
        runCurrent()
        assertEquals(ConnectState.Created("pair", "SERVER01"), model.state.value)
    }
}
