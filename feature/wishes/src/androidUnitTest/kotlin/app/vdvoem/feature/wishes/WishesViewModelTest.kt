package app.vdvoem.feature.wishes

import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishStatus
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.WishGiftConverter
import app.vdvoem.core.domain.repository.WishRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNotEquals

@OptIn(ExperimentalCoroutinesApi::class)
class WishesViewModelTest {
    private val dispatcher = StandardTestDispatcher()

    @Before fun setUp() { Dispatchers.setMain(dispatcher) }
    @After fun tearDown() { Dispatchers.resetMain() }

    @Test
    fun `first wish creates a real local pair and further wishes keep its id`() = runTest(dispatcher) {
        val pairs = FakePairs()
        val wishes = FakeWishes()
        val vm = createViewModel(pairs, wishes)
        vm.add("Первое желание", "", null, 1, "", false)
        runCurrent()
        val pair = assertNotNull(pairs.current(), "Первая запись должна создать локальную пару")
        assertNotEquals("local", pair.id)
        assertEquals(pair.id, wishes.items.value.single().pairId)
        vm.add("Второе желание", "", null, 1, "", false)
        runCurrent()
        assertEquals(listOf(pair.id, pair.id), wishes.items.value.map { it.pairId })
        vm.viewModelScope.cancel()
    }

    @Test
    fun `existing profile is preserved by adding a wish`() = runTest(dispatcher) {
        val original = Pair("existing", "Аня", "Саша", 123L)
        val pairs = FakePairs(original)
        val wishes = FakeWishes()
        val vm = createViewModel(pairs, wishes)
        vm.add("Поездка", "", 100L, 1, "", false)
        runCurrent()
        assertEquals(original, pairs.current())
        assertEquals(original.id, wishes.items.value.single().pairId)
        vm.viewModelScope.cancel()
    }

    @Test
    fun `status advances stored timestamp and ignores deleted wishes`() = runTest(dispatcher) {
        val wishes = FakeWishes()
        val vm = createViewModel(FakePairs(), wishes)
        val wish = Wish("w", "p", "Желание", updatedAt = 9_000_000_000_000L)
        wishes.items.value = listOf(wish)
        vm.setStatus(wish.id, WishStatus.RESERVED)
        runCurrent()
        assertEquals(wish.updatedAt + 1, wishes.items.value.last().updatedAt)
        val deleted = wish.copy(deletedAt = wish.updatedAt + 2)
        wishes.items.value = listOf(deleted)
        vm.setStatus(wish.id, WishStatus.WANTED)
        runCurrent()
        assertEquals(listOf(deleted), wishes.items.value)
        vm.viewModelScope.cancel()
    }

    private fun createViewModel(pairs: FakePairs, wishes: FakeWishes) = WishesViewModel(
        wishRepository = wishes,
        pairRepository = pairs,
        wishGiftConverter = object : WishGiftConverter { override suspend fun convert(wishId: String) = Unit },
        deviceIdentity = object : DeviceIdentity { override suspend fun deviceId() = "device" }
    )

    private class FakePairs(initial: Pair? = null) : PairRepository {
        val item = MutableStateFlow(initial)
        override fun observe(): Flow<Pair?> = item
        override suspend fun current(): Pair? = item.value
        override suspend fun save(pair: Pair) { item.value = pair }
    }

    private class FakeWishes : WishRepository {
        val items = MutableStateFlow<List<Wish>>(emptyList())
        override fun observeWishes(): Flow<List<Wish>> = items
        override fun observeWishesIncludingDeleted(): Flow<List<Wish>> = items
        override suspend fun upsert(wish: Wish) { items.value += wish }
        override suspend fun delete(id: String) = Unit
    }
}
