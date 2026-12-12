package app.vdvoem.ui.productivity

import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.minusDays
import app.vdvoem.core.domain.time.plusDays
import app.vdvoem.feature.notes.data.Note
import app.vdvoem.ui.dashboard.latestNotesForToday
import app.vdvoem.ui.dashboard.tasksForToday
import org.junit.Assert.assertEquals
import org.junit.Test
import kotlinx.datetime.LocalDate
import java.util.TimeZone

class ProductivityMergeTest {

    private val today = LocalDate(2026, 12, 3)

    @Test
    fun `legacy routes open the corresponding tab in the unified section`() {
        assertEquals(ProductivityTab.NOTES, productivityTabForRoute("notes"))
        assertEquals(ProductivityTab.TASKS, productivityTabForRoute("tasks"))
        assertEquals(ProductivityTab.TASKS, productivityTabForRoute(ProductivityModule.ROUTE))
        assertEquals(ProductivityModule.ROUTE, canonicalProductivityRoute("notes"))
        assertEquals(ProductivityModule.ROUTE, canonicalProductivityRoute("tasks"))
        assertEquals("calendar", canonicalProductivityRoute("calendar"))
    }

    @Test
    fun `removed diary route opens productivity tasks and keeps the canonical route stable`() {
        assertEquals(ProductivityTab.TASKS, productivityTabForRoute("diary"))
        assertEquals(ProductivityModule.ROUTE, canonicalProductivityRoute("diary"))
        assertEquals(ProductivityModule.ROUTE, canonicalProductivityRoute(ProductivityModule.ROUTE))
        assertEquals(listOf(ProductivityModule.ROUTE), canonicalizeProductivityRoutes(listOf("diary")))
        assertEquals(listOf(ProductivityModule.ID), canonicalizeProductivityIds(listOf("core.diary")))
    }

    @Test
    fun `today list contains active due today overdue and undated tasks`() {
        val tasks = listOf(
            task("future", dueAt = today.plusDays(1)),
            task("no-date"),
            task("today", dueAt = today),
            task("overdue", dueAt = today.minusDays(1)),
            task("completed", dueAt = today, completed = true),
            task("deleted", dueAt = today, deleted = true)
        )

        assertEquals(
            listOf("overdue", "today", "no-date"),
            tasksForToday(tasks, today).map { it.id }
        )
    }

    @Test
    fun `today tasks use UTC calendar dates rather than device timezone offsets`() {
        val task = task("today", dueAt = today)
        val originalZone = TimeZone.getDefault()
        try {
            listOf("America/Los_Angeles", "Asia/Vladivostok").forEach { zone ->
                TimeZone.setDefault(TimeZone.getTimeZone(zone))
                assertEquals(listOf("today"), tasksForToday(listOf(task), today).map { it.id })
                assertEquals(emptyList<String>(), tasksForToday(listOf(task), today.minusDays(1)).map { it.id })
            }
        } finally {
            TimeZone.setDefault(originalZone)
        }
    }

    @Test
    fun `today notes are most recently updated and capped at three`() {
        val notes = (1..5).map { index ->
            Note(
                id = "note-$index",
                title = "Заметка $index",
                body = "",
                createdAt = index.toLong(),
                updatedAt = index.toLong()
            )
        }

        assertEquals(listOf("note-5", "note-4", "note-3"), latestNotesForToday(notes).map { it.id })
    }

    @Test
    fun `legacy note and task routes merge into one while other duplicates remain`() {
        val routes = listOf("presents", "notes", "timetable", "tasks", "presents")

        assertEquals(
            listOf("presents", ProductivityModule.ROUTE, "timetable", "presents"),
            canonicalizeProductivityRoutes(routes)
        )
    }

    @Test
    fun `repeated legacy aliases preserve the former module slot count`() {
        val routes = listOf("notes", "notes", "tasks")

        assertEquals(
            listOf(ProductivityModule.ROUTE, ProductivityModule.ROUTE),
            canonicalizeProductivityRoutes(routes)
        )
    }

    @Test
    fun `notes tasks and diary routes collapse at the first slot preserving other repeats`() {
        val routes = listOf("presents", "diary", "timetable", "notes", "presents", "tasks", "timetable")
        val expected = listOf("presents", ProductivityModule.ROUTE, "timetable", "presents", "timetable")

        assertEquals(expected, canonicalizeProductivityRoutes(routes))
        assertEquals(expected, canonicalizeProductivityRoutes(canonicalizeProductivityRoutes(routes)))
    }

    @Test
    fun `legacy module ids collapse together preserving other module repeats`() {
        val ids = listOf("core.calendar", "core.notes", "core.diary", "core.calendar", "core.tasks")

        assertEquals(
            listOf("core.calendar", ProductivityModule.ID, "core.calendar"),
            canonicalizeProductivityIds(ids)
        )
    }

    @Test
    fun `canonical productivity and each legacy alias share one slot`() {
        listOf("notes", "tasks", "diary").forEach { route ->
            assertEquals(
                listOf(ProductivityModule.ROUTE),
                canonicalizeProductivityRoutes(listOf(route, ProductivityModule.ROUTE))
            )
            assertEquals(
                listOf(ProductivityModule.ROUTE),
                canonicalizeProductivityRoutes(listOf(ProductivityModule.ROUTE, route))
            )
        }
        listOf("core.notes", "core.tasks", "core.diary").forEach { id ->
            assertEquals(
                listOf(ProductivityModule.ID),
                canonicalizeProductivityIds(listOf(id, ProductivityModule.ID))
            )
        }
    }

    @Test
    fun `mixed old and canonical entries preserve the largest user slot count`() {
        val routes = listOf("diary", "notes", "tasks", "presents", "diary", ProductivityModule.ROUTE, "presents")
        val expected = listOf(ProductivityModule.ROUTE, ProductivityModule.ROUTE, "presents", "presents")

        assertEquals(expected, canonicalizeProductivityRoutes(routes))
        assertEquals(expected, canonicalizeProductivityRoutes(expected))
        assertEquals(
            listOf(ProductivityModule.ID, ProductivityModule.ID, "core.calendar", "core.calendar"),
            canonicalizeProductivityIds(
                listOf("core.diary", "core.notes", "core.tasks", "core.calendar", "core.diary", ProductivityModule.ID, "core.calendar")
            )
        )
    }

    private fun task(
        id: String,
        dueAt: LocalDate? = null,
        completed: Boolean = false,
        deleted: Boolean = false
    ) = SharedTask(
        id = id,
        pairId = "pair",
        title = id,
        dueAt = dueAt?.let(Dates::startOfDay),
        isCompleted = completed,
        createdAt = 0L,
        deletedAt = if (deleted) 1L else null
    )
}
