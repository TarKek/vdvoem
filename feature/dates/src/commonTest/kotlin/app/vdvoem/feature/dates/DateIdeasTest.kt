package app.vdvoem.feature.dates

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOf
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.random.Random
import kotlin.test.*

class DateIdeasTest {
    @Test
    fun dateLinksAllowInternationalHostsAndRejectMalformedAddresses() {
        assertTrue(validDateLink(""))
        assertTrue(validDateLink("HTTPS://пример.рф:8443/ужин?день=1"))
        assertFalse(validDateLink("https://..."))
        assertFalse(validDateLink("https://example.org:123456"))
        assertFalse(validDateLink("https://example.org/a b"))
    }

    private val details = DateDetails(
        title = "Ужин", description = "Приготовить равиоли", link = "https://example.org/recipe?id=22",
        costRub = 1500, durationMinutes = 75, place = "На кухне", category = DateCategory.FOOD,
        atHome = true, note = "Купить сыр"
    )

    @Test
    fun sharedDateSurvivesReopeningAndPartnerEditsAndDeletesTheSameId() = withStore {
        val first = DateIdeasRepository(this)
        assertTrue(first.save(first.observe().first(), null, details))
        val row = entries.single()
        assertEquals("date", row.kind)
        assertTrue(row.shared)
        assertEquals("", row.parentId)
        assertEquals(36, row.id.length)
        val mine = DateIdeasRepository(this).observe().first().dates.single()
        assertEquals(details, mine.details)
        assertTrue(mine.mine)

        access = PreferenceAccess("partner", "pair", true)
        val partner = DateIdeasRepository(this)
        val shared = partner.observe().first()
        val original = shared.dates.single()
        assertFalse(original.mine)
        val changed = details.copy(title = "Обед", note = "", durationMinutes = 35)
        assertTrue(partner.save(shared, original, changed))
        val after = partner.observe().first()
        assertEquals(row.id, after.dates.single().id)
        assertEquals(changed, after.dates.single().details)
        assertFalse(partner.save(after, original, details))
        assertFalse(partner.remove(after, original))
        assertTrue(partner.remove(after, after.dates.single()))
        val empty = partner.observe().first()
        assertTrue(empty.dates.isEmpty())
        assertFalse(partner.save(empty, original, changed))
        assertTrue(entries.isEmpty())
    }

    @Test
    fun favoritesArePrivateForBothSourcesAndDoNotResurrectDeletedDates() = withStore {
        val repository = DateIdeasRepository(this)
        val user = access
        val picnic = DateIdeas.all.single { it.id == "picnic" }
        assertTrue(repository.save(repository.observe().first(), null, details))
        val date = repository.observe().first().dates.single()
        assertTrue(repository.toggleFavorite(repository.observe().first(), date))
        assertTrue(repository.toggleFavorite(repository.observe().first(), picnic))
        val reopened = DateIdeasRepository(this).observe().first()
        assertEquals(setOf(date.id, picnic.id), reopened.favorites.keys)
        assertEquals(2, entries.count { it.kind == "favorite" && !it.shared && it.parentId.isEmpty() })
        assertEquals(2, DatesUiState(reopened, DateFilters(favoritesOnly = true)).ideas.size)

        access = user.copy(ownerDeviceId = "partner")
        assertTrue(repository.observe().first().favorites.isEmpty())
        access = user
        assertTrue(repository.toggleFavorite(reopened, picnic))
        assertEquals(setOf(date.id), repository.observe().first().favorites.keys)
        entries.removeAll { it.id == date.id }
        assertTrue(repository.observe().first().favorites.isEmpty())
    }

    @Test
    fun invalidOrUnrelatedRowsCannotBreakTheFeedOrLeakPrivateFavorites() = withStore {
        val repository = DateIdeasRepository(this)
        val empty = repository.observe().first()
        for (invalid in listOf(
            details.copy(title = "  "), details.copy(link = "file:///tmp/test"), details.copy(link = "https://"),
            details.copy(costRub = -1), details.copy(durationMinutes = 0)
        )) assertFalse(repository.save(empty, null, invalid))
        assertTrue(entries.isEmpty())
        assertTrue(repository.save(empty, null, DateDetails("Кино")))
        val valid = entries.single()
        entries += valid.copy(id = "broken", payload = "[")
        entries += valid.copy(id = "private", shared = false)
        entries += valid.copy(id = "other", kind = "favorite", payload = """{"dateId":"picnic"}""")
        entries += valid.copy(id = "unknown", kind = "favorite", shared = false, payload = """{"bookId":"id"}""")
        val collection = repository.observe().first()
        assertEquals(valid.id, collection.dates.single().id)
        assertTrue(collection.favorites.isEmpty())
        rejectWrites = true
        assertFalse(repository.save(collection, collection.dates.single(), details))
        assertFalse(repository.toggleFavorite(collection, DateIdeas.all.first()))
        assertFalse(repository.remove(collection, collection.dates.single()))
        assertEquals(collection, repository.observe().first())
    }

    @Test
    fun builtInsAndBudgetBoundsArePreservedIndependentlyOfLocation() {
        assertEquals(30, DateIdeas.all.map { it.id }.toSet().size)
        assertTrue(DateIdeas.all.none { it.category == DateCategory.OTHER })
        for (budget in Budget.entries) {
            val filtered = DatesUiState(filters = DateFilters(source = DateSource.BUILT_IN, budget = budget))
            assertEquals(DateIdeas.byBudget(budget).map { it.id }, filtered.ideas.map { it.id })
        }
        val boundaries = mapOf(0 to Budget.HOME, 1 to Budget.CHEAP, 1500 to Budget.CHEAP,
            1501 to Budget.MEDIUM, 5000 to Budget.MEDIUM, 5001 to Budget.SPLURGE)
        for ((cost, expected) in boundaries) {
            val date = SharedDate("id", details.copy(costRub = cost), mine = true, version = 1)
            assertEquals(expected, date.budget)
            assertTrue(date.atHome)
        }
        val home = DatesUiState(filters = DateFilters(atHome = true))
        assertTrue(home.ideas.any { it.id == "sushi_home" })
        assertFalse(home.ideas.any { it.id == "evening_walk" })
    }

    @Test
    fun pickUsesCombinedFiltersAvoidsRepeatsAndReflectsLiveChanges() {
        val date = SharedDate("id", details, mine = false, version = 1)
        val second = date.copy(id = "id2", details = details.copy(title = "Завтрак"))
        val collection = DateCollection(PreferenceAccess("me"), listOf(date, second), mapOf(date.id to "favorite"))
        val filters = DateFilters(source = DateSource.OURS, budget = Budget.CHEAP, category = DateCategory.FOOD, atHome = true)
        val state = DatesUiState(collection, filters)
        val random = Random(21)
        val first = state.pick(random)
        val next = first.pick(random)
        assertEquals(setOf(date.id, second.id), setOf(first.pickedId, next.pickedId).filterNotNull().toSet())
        val favorites = state.copy(filters = filters.copy(favoritesOnly = true)).pick(random)
        assertEquals(date, favorites.randomIdea)
        assertEquals(date, favorites.pick(random).randomIdea)
        val edited = date.copy(details = details.copy(title = "Поздний ужин"))
        assertEquals(edited, favorites.copy(collection = collection.copy(dates = listOf(edited))).randomIdea)
        val gone = favorites.copy(collection = collection.copy(dates = emptyList()))
        assertNull(gone.randomIdea)
        assertSame(gone, gone.pick(random))
        assertTrue(state.copy(filters = filters.copy(category = DateCategory.TRAVEL)).ideas.isEmpty())
    }
}

/** Хранилище специально отдаёт и чужие отметки, чтобы проверить границы чтения фичи. */
private class MemoryDates : PairEntryRepository {
    var access = PreferenceAccess("me", "pair", true)
    val entries = mutableListOf<PairEntry>()
    var rejectWrites = false

    override fun observe(vararg kinds: String): Flow<PairFeed> = flowOf(PairFeed(access, entries.filter { it.kind in kinds }))

    override suspend fun save(
        kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String
    ): Boolean {
        if (rejectWrites || access != this.access) return false
        val prior = entries.singleOrNull { it.id == id }
        val version = (prior?.version ?: 0L) + 1
        entries.removeAll { it.id == id }
        entries += PairEntry(id, kind, payload, prior?.ownerDeviceId ?: access.ownerDeviceId,
            access.pairId, shared, version, version, parentId)
        return true
    }

    override suspend fun remove(id: String, access: PreferenceAccess): Boolean =
        !rejectWrites && access == this.access && entries.removeAll { it.id == id }
}

/** Fake и flowOf завершаются синхронно на обеих платформах. */
private fun withStore(block: suspend MemoryDates.() -> Unit) {
    var completed: Result<Unit>? = null
    block.startCoroutine(MemoryDates(), object : Continuation<Unit> {
        override val context = EmptyCoroutineContext
        override fun resumeWith(result: Result<Unit>) { completed = result }
    })
    checkNotNull(completed).getOrThrow()
}
