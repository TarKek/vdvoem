package app.vdvoem.feature.quizzes

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlin.test.*

class PairedQuizzesTest {
    private val me = PreferenceAccess("me", "pair", true)

    private fun start(owner: String, number: Int = 1) = PairEntry("$owner-$number", "quizStart",
        """{"quizId":"compatibility","attempt":$number}""", owner, me.pairId, true, 1, 1)

    private fun sheet(owner: String, answers: String = "0,1,2,3,0,1,2", number: Int = 1) =
        start(owner, number).let { it.copy(id = "sheet-${it.id}", parentId = it.id, kind = "quizSheet",
            payload = """{"answers":[$answers]}""") }

    @Test
    fun partnerCannotBeReadUntilAllSevenChoicesAreValid() {
        val rows = listOf(start("me"), start("partner"), sheet("partner"))
        for (answers in listOf("", "0,1,2", "0,3,2,3,0,1,2", "0,1,2,3,0,1,-1")) {
            val attempt = PairFeed(me, rows + sheet("me", answers)).book().attempts.single()
            assertEquals(QuizStatus.IN_PROGRESS, attempt.status)
            assertNull(attempt.partner)
            assertNull(attempt.partnerScore)
        }
    }

    @Test
    fun retryNeverMixesAnswersOrPairsEvenWhenClocksTie() {
        val rows = listOf(start("me", 2), sheet("partner", number = 2), start("partner", 2),
            start("partner"), sheet("me"), sheet("partner"), start("me"))
        val book = PairFeed(me, rows).book()
        assertEquals(QuizStatus.IN_PROGRESS, book.latest.values.single().status)
        assertNull(book.latest.values.single().partner)
        assertEquals(1, book.lastCompleted.values.single().key.attempt)
        assertTrue(PairFeed(me.copy(pairId = "new"), rows).book().attempts.isEmpty())
        assertTrue(PairFeed(me.copy(connected = false), rows).book().attempts.isEmpty())
    }

    @Test
    fun matchesReferToTheSamePersonOnBothPhones() {
        val who = assertNotNull(QuizCatalog.byId(QuizCatalog.WHO_IS_WHO_ID))
        assertTrue(who.matches(1, 2))
        assertTrue(who.matches(2, 1))
        assertFalse(who.matches(1, 1))
        assertTrue(who.matches(0, 0))
        assertTrue(who.matches(3, 3))
        for (quiz in QuizCatalog.quizzes - who) {
            assertTrue(quiz.matches(1, 1))
            assertFalse(quiz.matches(1, 2))
        }
    }
}
