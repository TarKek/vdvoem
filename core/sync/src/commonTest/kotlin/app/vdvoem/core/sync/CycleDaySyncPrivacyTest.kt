package app.vdvoem.core.sync

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.Flow
import app.vdvoem.core.sync.SyncMappers.toDomain
import app.vdvoem.core.sync.SyncMappers.toDto
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse

class CycleDaySyncPrivacyTest {
    @OptIn(ExperimentalSerializationApi::class)
    private val syncJson = Json {
        encodeDefaults = true
        explicitNulls = false
    }

    @Test
    fun outgoingTombstoneClearsHealthPayloadAndPreservesMetadataAndLocalOriginal() {
        // Любая ненулевая по наличию метка, включая epoch zero, означает удаление.
        for (deletedAt in listOf(0L, 1_700_100_000_100L)) {
            val local = recordedDay().copy(deletedAt = deletedAt)
            val original = local.copy(symptoms = local.symptoms.toList())

            val outgoing = local.toDto()

            assertEquals(
                CycleDayDto(
                    id = local.id,
                    pairId = local.pairId,
                    dateMillis = local.dateMillis,
                    period = false,
                    flow = "NONE",
                    symptoms = emptyList(),
                    mood = "",
                    weight = null,
                    note = "",
                    updatedAt = local.updatedAt,
                    deletedAt = deletedAt
                ),
                outgoing
            )
            assertEquals(original, local)

            // Проверяем тело существующего sync-контракта, включая пропуск nullable weight.
            val raw = syncJson.encodeToString(
                PushRequestDto(baseTime = 37L, changes = ChangesDto(cycleDays = listOf(outgoing)))
            )
            val encodedDay = syncJson.parseToJsonElement(raw).jsonObject
                .getValue("changes").jsonObject.getValue("cycleDays").jsonArray.single().jsonObject
            assertFalse("weight" in encodedDay)
            (local.symptoms + listOf(local.mood, local.note)).forEach { sensitiveValue ->
                assertFalse(raw.contains(sensitiveValue), "Health payload must stay off the wire")
            }
        }
    }

    @Test
    fun activeDayKeepsHealthPayloadAndExistingDtoRoundTrip() {
        val local = recordedDay()

        val outgoing = local.toDto()

        assertEquals(
            CycleDayDto(
                id = local.id,
                pairId = local.pairId,
                dateMillis = local.dateMillis,
                period = true,
                flow = "HEAVY",
                symptoms = listOf("cramps", "headache"),
                mood = "anxious",
                weight = 61.4f,
                note = "Нужен отдых",
                updatedAt = local.updatedAt,
                deletedAt = null
            ),
            outgoing
        )
        assertEquals(local, outgoing.toDomain())
    }

    private fun recordedDay() = CycleDay(
        id = "00000000-0000-4000-8000-000000000001",
        pairId = "00000000-0000-4000-8000-000000000002",
        dateMillis = 1_700_006_400_000L,
        period = true,
        flow = Flow.HEAVY,
        symptoms = listOf("cramps", "headache"),
        mood = "anxious",
        weight = 61.4f,
        note = "Нужен отдых",
        updatedAt = 1_700_100_000_200L
    )
}
