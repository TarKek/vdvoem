package app.vdvoem.feature.bingo

import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlin.random.Random
import kotlin.test.*
import kotlinx.datetime.LocalDate
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

class BingoTest {
    private val month = "2026-12"
    private val access = PreferenceAccess("alice", "pair", true)
    private val pool = List(25) { "Idea $it" }
    private val seed = BingoSeed(month, 3, pool.take(9))
    private val root = PairEntry("a", ROOT, Json.encodeToString(seed), "alice", "pair", true, 10, 1)

    private fun change(id: String, index: Int, time: Long, done: Boolean = true, text: String = pool[index]) =
        PairEntry(id, CELL, Json.encodeToString(BingoCell(index, text, done)), "bob", "pair", true, time, 1, root.id)

    @Test fun generationPreservesEveryCustomTaskAndStoresTheActualOrder() {
        for (size in 3..5) {
            val custom = listOf("IDEA 0", "Learn a song")
            val generated = generate(month, size, pool + pool, custom, Random(12))
            assertTrue(generated.tasks.containsAll(custom))
            assertEquals(size * size, generated.tasks.map { it.lowercase() }.toSet().size)
            val entries = listOf(root.copy(payload = Json.encodeToString(generated)))
            assertEquals(generated.tasks, PairFeed(access, entries).boards().getValue(month).cells.map { it.text })
        }
        assertFailsWith<IllegalArgumentException> { generate(month, 5, pool.take(24), emptyList()) }
        assertFailsWith<IllegalArgumentException> { generate(month, 3, pool, listOf("Tea", "tea")) }
    }

    @Test fun unmarkedBoardsHaveNoLinesAtAnySize() {
        for (side in 3..5) {
            val cells = List(side * side) { BingoCell(it, pool[it], false) }
            val board = Board("a", month, side, cells)
            assertEquals(0, board.count)
            assertFalse(board.full)
            assertTrue(board.lines.isEmpty(), "Unexpected lines for $side × $side")
            assertTrue(board.highlighted.isEmpty())
        }
    }

    @Test fun fiveByFiveAcceptsExactlyOnePackWithAnyNumberOfCustomTasks() {
        for (count in 0..25) {
            val custom = List(count) { if (it % 2 == 0) pool[it].uppercase() else "Custom $it" }
            val tasks = generate(month, 5, pool, custom, Random(count)).tasks
            assertEquals(25, tasks.size)
            assertEquals(25, tasks.map { it.lowercase() }.toSet().size)
            assertTrue(tasks.containsAll(custom))
            assertTrue((tasks - custom.toSet()).all { it in pool })
        }
    }

    @Test fun everyDirectionAndUndoAcrossIntersections() {
        val cross = setOf(1, 3, 4, 5, 7)
        val entries = listOf(root) + cross.map { change("x$it", it, 20) }
        val board = PairFeed(access, entries).boards().getValue(month)
        assertEquals(5, board.count)
        assertEquals(setOf(listOf(3, 4, 5), listOf(1, 4, 7)), board.lines.toSet())
        assertEquals(cross, board.highlighted)
        val undo = PairFeed(access, entries + change("undo", 4, 30, false)).boards().getValue(month)
        assertEquals(4, undo.count)
        assertTrue(undo.lines.isEmpty())
        for (size in 3..5) {
            val all = List(size * size) { BingoCell(it, pool[it], true) }
            val full = Board("a", month, size, all)
            assertTrue(full.full)
            assertEquals(2 * size + 2, full.lines.distinct().size)
            val diagonals = all.map { cell ->
                val x = cell.index % size
                val y = cell.index / size
                cell.copy(done = x == y || x + y == size - 1)
            }
            val partial = full.copy(cells = diagonals)
            assertFalse(partial.full)
            assertEquals(2, partial.lines.size)
            assertEquals(diagonals.filter { it.done }.map { it.index }.toSet(), partial.highlighted)
        }
    }

    @Test fun offlineConflictsConvergeRegardlessOfDeliveryOrder() {
        val rival = root.copy(id = "b", ownerDeviceId = "bob", payload = Json.encodeToString(seed.copy(tasks = pool.takeLast(9))))
        val entries = listOf(root, rival, change("ignored", 2, 100).copy(parentId = rival.id),
            change("old", 0, 18), change("z", 0, 19, false, "New idea"), change("y", 0, 19),
            change("other", 1, 17).copy(ownerDeviceId = "alice"), change("foreign", 3, 22).copy(pairId = "other"))
        repeat(20) {
            val board = PairFeed(access, entries.shuffled(Random(it))).boards().getValue(month)
            assertEquals(root.id, board.id)
            assertEquals(BingoCell(0, "New idea", false), board.cells[0])
            assertEquals(listOf(1), board.cells.filter { it.done }.map { it.index })
            assertEquals(pool[2], board.cells[2].text)
        }
    }

    @Test fun removedOrInvalidParentsHideTheirChildren() {
        val child = change("child", 0, 10)
        assertTrue(PairFeed(access, listOf(child)).boards().isEmpty())
        assertTrue(PairFeed(access, listOf(root.copy(payload = "{}"), child)).boards().isEmpty())
        assertTrue(PairFeed(access.copy(connected = false), listOf(root, child)).boards().isEmpty())
        val damaged = listOf(root, child, child.copy(id = "later", updatedAt = 99, payload = "{"))
        assertEquals(1, PairFeed(access, damaged).boards().getValue(month).count)
    }

    @Test fun decemberAndJanuaryStayIndependent() {
        val state = BingoState(today = LocalDate(2026, 12, 31))
        assertEquals("2027-01", state.next)
        val next = root.copy(id = "next", payload = Json.encodeToString(seed.copy(month = state.next)))
        val boards = PairFeed(access, listOf(root, next, change("child", 0, 15))).boards()
        assertEquals(1, boards.getValue(state.current).count)
        assertEquals(0, boards.getValue(state.next).count)
    }
}
