package app.vdvoem.feature.quizzes.guess

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.serialization.json.Json
import kotlin.coroutines.Continuation
import kotlin.coroutines.EmptyCoroutineContext
import kotlin.coroutines.startCoroutine
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GuessRepositoryTest {
    private val me = PreferenceAccess("alice", "pair", connected = true)
    private val partner = me.copy(ownerDeviceId = "bob")

    @Test
    fun bothPhonesSeeTheSameQuestionAndOnlyRevealAfterBothTurns() = withStore(me) {
        val repo = GuessRepository(this)
        val id = assertNotNull(repo.start(me, GuessCategory.TRAVEL))
        val question = repo.observe().first().pending.single().question
        assertTrue(question in 20..29)
        assertTrue(repo.submit(me, id, GuessAnswer(0, 3)))
        val (round, answer) = feed.value.entries
        assertTrue(round.shared && answer.shared)
        assertEquals("round", round.kind)
        assertEquals("", round.parentId)
        assertEquals("answer", answer.kind)
        assertEquals(id, answer.parentId)
        assertEquals(Json.parseToJsonElement("""{"question":$question}"""), Json.parseToJsonElement(round.payload))
        assertEquals(Json.parseToJsonElement("""{"answer":0,"guess":3}"""), Json.parseToJsonElement(answer.payload))

        val waiting = GuessRepository(this).observe().first()
        assertTrue(waiting.history.isEmpty())
        assertEquals(GuessAnswer(0, 3), waiting.pending.single().mine)
        // Даже если транспорт прислал чужой ход рано, состояние ничем его не выдаёт.
        feed.value = feed.value.copy(access = partner)
        val before = repo.observe().first()
        assertEquals(question, before.pending.single().question)
        assertEquals(PairFeed(partner, listOf(round)).toGuessGame().pending, before.pending)
        assertTrue(repo.submit(partner, id, GuessAnswer(3, 2)))
        val asBob = repo.observe().first()
        assertTrue(asBob.pending.isEmpty())
        assertEquals(0, asBob.matches)
        assertEquals(0, asBob.myHits)
        assertEquals(1, asBob.partnerHits)
        feed.value = feed.value.copy(access = me)
        val asAlice = repo.observe().first()
        assertEquals(1, asAlice.myHits)
        assertEquals(0, asAlice.partnerHits)
        assertEquals(GuessAnswer(3, 2), asAlice.history.single().result?.partner)
        assertFalse(repo.start(me, GuessCategory.TRAVEL) == id)
        assertTrue(repo.observe().first().pending.single().question != question)
    }

    @Test
    fun simultaneousStartsRemainPlayableEvenWithSameQuestionAndTime() {
        val a = round("a", 27)
        val b = round("b", 27).copy(ownerDeviceId = "bob")
        val partial = listOf(a, b, answer("a", me, 0, 1), answer("b", partner, 3, 2))
        val alice = PairFeed(me, partial).toGuessGame()
        val bob = PairFeed(partner, partial.reversed()).toGuessGame()
        assertEquals(listOf("b", "a"), alice.pending.map { it.id })
        assertEquals(listOf("a", "b"), bob.pending.map { it.id })
        assertTrue(alice.history.isEmpty() && bob.history.isEmpty())
        val full = partial + answer("b", me, 2, 3) + answer("a", partner, 0, 0)
        val complete = PairFeed(me, full.reversed()).toGuessGame()
        assertTrue(complete.pending.isEmpty())
        assertEquals(2, complete.history.size)
        assertEquals(1, complete.matches)
        assertEquals(1, complete.myHits)
        assertEquals(2, complete.partnerHits)
        assertEquals(0, complete.round("a")?.result?.partner?.answer)
        assertEquals(3, complete.round("b")?.result?.partner?.answer)
        assertEquals(complete.history, PairFeed(me, full).toGuessGame().history)
    }

    @Test
    fun repeatedSyncOrDuplicateAnswersNeverAwardExtraPoints() {
        val own = answer("r", me, 1, 1)
        val rows = listOf(round("r", 0), own, answer("r", partner, 1, 1))
        val second = own.copy(id = "late", updatedAt = 8L, payload = """{"answer":0,"guess":2}""")
        val replay = PairFeed(me, listOf(second) + rows + rows).toGuessGame()
        assertEquals(1, replay.history.size)
        assertEquals(1, replay.matches)
        assertEquals(1, replay.myHits)
        assertEquals(1, replay.partnerHits)
        assertEquals(PairFeed(me, rows).toGuessGame().history, replay.history)
        assertTrue(PairFeed(me, rows.dropLast(1) + second).toGuessGame().history.isEmpty())
    }

    @Test
    fun ignoresMissingParentsPrivateOtherPairsAndMalformedPayloads() {
        val valid = answer("r", partner, 1, 1)
        val garbage = listOf(
            round("negative", -1), round("future", 50), round("invalid", 0).copy(payload = "{"),
            round("private", 1).copy(shared = false), round("child", 2).copy(parentId = "r"),
            valid.copy(parentId = "orphan"), valid.copy(shared = false), valid.copy(pairId = "other"),
            valid.copy(payload = """{"guess":0}"""), answer("r", partner, 4, 0), answer("r", partner, 0, -1)
        )
        for (invalid in garbage) {
            val game = PairFeed(me, listOf(round("r", 49), answer("r", me, 0, 1), invalid)).toGuessGame()
            assertTrue(game.history.isEmpty(), invalid.toString())
            assertEquals(49, game.pending.single().question)
        }
    }

    @Test
    fun allTopicsCoverTheWireIndicesAndExhaustionRotatesOldestFirst() {
        assertEquals((0..49).toList(), GuessCategory.entries.flatMap { it.ids })
        assertEquals(50, guessQuestions.distinct().size)
        val records = (0..49).flatMap { index ->
            val id = "r$index"
            listOf(round(id, index).copy(updatedAt = 100L + index), answer(id, me, 1, 1), answer(id, partner, 2, 2))
        }
        val game = PairFeed(me, records).toGuessGame()
        assertEquals(0, game.nextQuestion(null))
        assertEquals(30, game.nextQuestion(GuessCategory.CARE))
        val oneMissing = PairFeed(me, records.filterNot { it.id == "r46" }).toGuessGame()
        assertEquals(46, oneMissing.nextQuestion(null))
        assertEquals(46, oneMissing.nextQuestion(GuessCategory.FANTASY))
    }

    @Test
    fun startResumesPendingRoundAndRejectsStaleOrRepeatedTurns() = withStore(me) {
        val repo = GuessRepository(this)
        val id = assertNotNull(repo.start(me, null))
        assertEquals(id, repo.start(me, GuessCategory.FANTASY))
        assertFalse(repo.submit(me, "missing", GuessAnswer(0, 0)))
        assertFalse(repo.submit(me, id, GuessAnswer(-1, 0)))
        assertFalse(repo.submit(me, id, GuessAnswer(0, 4)))
        assertTrue(repo.submit(me, id, GuessAnswer(1, 2)))
        assertFalse(repo.submit(me, id, GuessAnswer(2, 1)))
        assertEquals(id, repo.start(me, null))
        feed.value = PairFeed(partner, feed.value.entries)
        assertNull(repo.start(me, null))
        assertFalse(repo.submit(me, id, GuessAnswer(0, 1)))
        assertEquals(2, feed.value.entries.size)
    }

    @Test
    fun offlineRoundSurvivesReopeningAndFirstConnection() = withStore(PreferenceAccess("alice")) {
        val local = feed.value.access
        val id = assertNotNull(GuessRepository(this).start(local, null))
        assertTrue(GuessRepository(this).submit(local, id, GuessAnswer(0, 2)))
        feed.value = feed.value.copy(access = me)
        assertEquals(GuessAnswer(0, 2), GuessRepository(this).observe().first().pending.single().mine)
        feed.value = PairFeed(me, feed.value.entries.map { it.copy(pairId = "pair") } + answer(id, partner, 2, 0))
        assertTrue(GuessRepository(this).observe().first().history.single().result!!.partnerGuessed)
    }

    private fun round(id: String, question: Int) = PairEntry(
        id, "round", """{"question":$question}""", me.ownerDeviceId, me.pairId, true, 1L, 1L
    )

    private fun answer(parent: String, user: PreferenceAccess, answer: Int, guess: Int) = PairEntry(
        "$parent-${user.ownerDeviceId}", "answer", """{"answer":$answer,"guess":$guess}""",
        user.ownerDeviceId, user.pairId, true, 2L, 1L, parent
    )
}

private class MemoryEntries(access: PreferenceAccess) : PairEntryRepository {
    val feed = MutableStateFlow(PairFeed(access, emptyList()))

    override fun observe(vararg kinds: String): MutableStateFlow<PairFeed> {
        assertEquals(setOf("round", "answer"), kinds.toSet())
        return feed
    }

    override suspend fun save(
        kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String
    ): Boolean {
        assertEquals(feed.value.access, access)
        assertTrue(feed.value.entries.none { it.id == id })
        val saved = PairEntry(id, kind, payload, access.ownerDeviceId, access.pairId.ifEmpty { "local" },
            shared, feed.value.entries.size.toLong(), 1L, parentId)
        feed.value = PairFeed(access, feed.value.entries + saved)
        return true
    }

    override suspend fun remove(id: String, access: PreferenceAccess): Boolean = error("Immutable")
}

// У синхронного fake первое значение StateFlow и результат save доступны сразу.
private fun withStore(access: PreferenceAccess, block: suspend MemoryEntries.() -> Unit) {
    var outcome: Result<Unit>? = null
    block.startCoroutine(MemoryEntries(access), object : Continuation<Unit> {
        override val context = EmptyCoroutineContext
        override fun resumeWith(result: Result<Unit>) { outcome = result }
    })
    checkNotNull(outcome).getOrThrow()
}
