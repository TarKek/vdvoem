package app.vdvoem.core.sync

import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.domain.model.WishStep
import app.vdvoem.core.domain.repository.PublishedEntry
import app.vdvoem.core.sync.SyncMappers.toDomain
import app.vdvoem.core.sync.SyncMappers.toDto
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PairEntryContractTest {
    @Test
    fun countLimitIncludesPairAndAllTables() {
        val events = List(4998) { EventDto("e$it", "event", 1) }
        val tasks = List(3) { TaskDto("t$it") }
        val changes = ChangesDto(pair = PairDto("pair"), events = events, tasks = tasks)
        val batches = changes.batches().toList()
        assertEquals(listOf(5000, 2), batches.map { it.size })
        assertEquals(listOf(changes.pair), batches.mapNotNull { it.pair })
        assertEquals(events, batches.flatMap { it.events })
        assertEquals(tasks, batches.flatMap { it.tasks })
    }

    @Test
    fun actualUtf8EnvelopeIncludesEscapingAndRejectsOversizedSingleRow() {
        val text = "\"\nя".repeat(170_000)
        val changes = ChangesDto(events = listOf(EventDto("e", text, 1)), tasks = listOf(TaskDto("t", note = text)))
        val batches = changes.batches().toList()
        assertEquals(2, batches.size)
        for (batch in batches) {
            val body = batch.pushBody(Long.MAX_VALUE)
            assertTrue(body.encodeToByteArray().size <= 2_000_000)
            assertEquals(batch, SyncApi.wireJson.decodeFromString(PushRequestDto.serializer(), body).changes)
        }
        assertFailsWith<IllegalArgumentException> {
            ChangesDto(tasks = listOf(TaskDto("t", note = text + text))).batches().toList()
        }
    }

    @Test
    fun largePhotoRequestsRespectWireLimitAndKeepOrder() {
        val task = PublishedEntry("id", "homework", "a".repeat(1_200_000), "me", "pair", 1, 1)
        val changes = listOf(task, task.copy(id = "other"), task.copy(id = "status", payload = "{}", parentId = "id"))
        val batches = changes.entryBatches().toList()
        assertEquals(changes, batches.flatten())
        assertTrue(batches.all { Json.encodeToString(PushRequestDto(1, ChangesDto(pairEntries = it))).length < 2_000_000 })
    }

    @Test
    fun hiddenExperienceKeepsStepsInsideWishAndTombstoneClearsBoth() {
        val wish = Wish("wish", "pair", "Trip", ownerDeviceId = "owner", surprise = true,
            experience = WishExperience("Sea", "Summer", "Travel"), steps = listOf(WishStep("step", "Book")))
        val raw = Json.encodeToString(ChangesDto(wishes = listOf(wish.toDto())))
        val changes = Json.decodeFromString<ChangesDto>(raw)
        assertEquals(1, changes.size)
        assertEquals(wish, changes.wishes.single().toDomain())
        assertEquals(emptyList(), wish.copy(deletedAt = 2).toDto().toDomain().steps)
        assertEquals(null, wish.copy(deletedAt = 2).toDto().toDomain().experience)
    }
}
