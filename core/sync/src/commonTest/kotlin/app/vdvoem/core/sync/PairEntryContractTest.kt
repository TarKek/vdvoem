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
import kotlin.test.assertTrue

class PairEntryContractTest {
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
