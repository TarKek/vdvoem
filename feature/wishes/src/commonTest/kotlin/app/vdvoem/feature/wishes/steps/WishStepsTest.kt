package app.vdvoem.feature.wishes.steps

import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.domain.model.WishStatus
import app.vdvoem.core.domain.model.WishStep
import app.vdvoem.core.domain.model.WishStepAssignee
import app.vdvoem.core.domain.model.WishStepsCodec
import app.vdvoem.core.domain.time.Dates
import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class WishStepsTest {
    private val deadline = Dates.startOfDay(LocalDate(2028, 2, 29))
    private val first = WishStep("a", "Выбрать даты", WishStepAssignee.AUTHOR, deadline, done = true)
    private val second = WishStep("b", "Забронировать дом", WishStepAssignee.PARTNER)
    private val plan = listOf(first, second)
    private val wish = Wish("trip", "pair", "Поездка", updatedAt = 123L)

    @Test
    fun createsDistinctStepsWithTheSameNameAndRejectsBlankNames() {
        val draft = WishStep("", "  Билеты  ")
        val created = emptyList<WishStep>().saveStep(draft).saveStep(draft)
        assertEquals(listOf("Билеты", "Билеты"), created.map { it.title })
        assertTrue(created.all { it.id.isNotBlank() })
        assertNotEquals(created.first().id, created.last().id)
        assertEquals(created, created.saveStep(draft.copy(title = " \t")))
        assertEquals(plan, plan.saveStep(first.copy(title = "\n")))
    }

    @Test
    fun editsInPlaceClearsDateAndPreservesCompletionEvenWithStaleDraft() {
        val edited = first.copy(title = "  Купить билеты ", assignee = WishStepAssignee.BOTH, dueAt = null, done = false)
        val saved = plan.saveStep(edited)
        assertEquals(listOf(WishStep("a", "Купить билеты", done = true), second), saved)
        assertEquals(listOf(second), saved.removeStep("a").saveStep(edited))
        assertEquals(listOf(first, second), plan)
    }

    @Test
    fun orderAndAssignmentsSurviveRoundTripIncludingEscapedTitles() {
        val last = WishStep("c", "Купить билеты на \"Ласточку\"\nтуда и обратно")
        val moved = (plan + last).moveStep("c", 0).moveStep("a", 2)
        val restored = WishStepsCodec.decode(WishStepsCodec.encode(moved))
        assertEquals(listOf(last, second, first), restored)
        assertEquals(restored, restored.moveStep("c", -1))
        assertEquals(restored, restored.moveStep("a", restored.size))
        assertEquals(restored, restored.moveStep("missing", 1))
    }

    @Test
    fun unfinishedPlanKeepsReservationAndCannotBeMarkedDoneEarly() {
        val reserved = wish.copy(status = WishStatus.RESERVED).withSteps(plan)
        assertEquals(WishStatus.RESERVED, reserved.status)
        assertFalse(reserved.steps.canCompleteWish())
        assertEquals(StepsProgress(1, 2), reserved.steps.progress())
        assertEquals(0.5f, reserved.steps.progress().fraction)
        assertEquals(WishStatus.DONE, reserved.withSteps(plan.removeStep(second.id)).status)
    }

    @Test
    fun closingAndReopeningAnyStepUpdatesWholeWishIncludingSurpriseExperience() {
        val surprise = wish.copy(surprise = true, ownerDeviceId = "author", experience = WishExperience(place = "Ладога"))
        val completed = plan.setStepDone(second.id, true)
        val done = surprise.withSteps(completed)
        assertEquals(surprise.copy(steps = completed, status = WishStatus.DONE), done)
        assertTrue(done.steps.canCompleteWish())
        assertEquals(1f, done.steps.progress().fraction)
        val reopened = done.withSteps(done.steps.setStepDone(first.id, false))
        assertEquals(WishStatus.WANTED, reopened.status)
        assertEquals(listOf(false, true), reopened.steps.map { it.done })
        assertTrue(reopened.surprise)
        assertEquals("author", reopened.ownerDeviceId)
        assertEquals(WishStatus.WANTED, done.withSteps(completed + WishStep("c", "Собрать вещи")).status)
    }

    @Test
    fun emptyPlanRespectsExistingStatusAndDoesNotAutoComplete() {
        for (status in WishStatus.entries) {
            val original = wish.copy(status = status)
            assertEquals(original, original.withSteps(emptyList()))
        }
        val empty = wish.withSteps(listOf(second)).withSteps(emptyList())
        assertEquals(WishStatus.WANTED, empty.status)
        assertTrue(empty.steps.canCompleteWish())
        assertEquals(0f, empty.steps.progress().fraction)
    }

    @Test
    fun oldAndMalformedDataDoesNotPreventReadingOtherSteps() {
        for (raw in listOf(null, "", "  ", "null", "{}", "[", "[]")) {
            assertEquals(emptyList(), WishStepsCodec.decode(raw))
        }
        val raw = """[
            {"id":"a","title":"  Маршрут  ","extra":true,"assignee":"FUTURE"},
            {"id":"a","title":"Повтор"}, null, {"id":"b"}, {"id":"c","title":" "},
            {"id":"","title":"Без идентификатора"},
            {"id":"d","title":"Билеты","dueAt":9223372036854775807},
            {"id":"e","title":"Поезд","dueAt":${deadline + 1_000},"done":true}
        ]"""
        assertEquals(
            listOf(
                WishStep("a", "Маршрут"),
                WishStep("d", "Билеты"),
                WishStep("e", "Поезд", dueAt = deadline, done = true)
            ),
            WishStepsCodec.decode(raw)
        )
    }
}
