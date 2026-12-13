package app.vdvoem.core.domain.model

import app.vdvoem.core.domain.time.Dates
import kotlinx.datetime.LocalDate
import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.decodeFromJsonElement

/** Роли относительно автора желания, одинаковые на обоих устройствах. */
@Serializable
enum class WishStepAssignee { BOTH, AUTHOR, PARTNER }

/** Порядок задаёт список в Wish. Видимость, удаление и синхронизация — вместе с желанием. */
@Serializable
data class WishStep(
    val id: String,
    val title: String,
    val assignee: WishStepAssignee = WishStepAssignee.BOTH,
    /** UTC-полночь календарной даты (как в SharedTask). */
    val dueAt: Long? = null,
    val done: Boolean = false
)

object WishStepsCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }
    private val pickerRange = Dates.startOfDay(LocalDate(1900, 1, 1))..Dates.startOfDay(LocalDate(2100, 12, 31))

    fun encode(steps: List<WishStep>): String = json.encodeToString(steps)

    /** Старые записи пусты. Повреждение одного шага не скрывает остальные. */
    fun decode(raw: String?): List<WishStep> {
        if (raw.isNullOrBlank()) return emptyList()
        val items = try {
            json.parseToJsonElement(raw) as? JsonArray ?: return emptyList()
        } catch (_: SerializationException) {
            return emptyList()
        }
        val seen = mutableSetOf<String>()
        return items.mapNotNull { item ->
            if (item !is JsonObject) return@mapNotNull null
            val step = try {
                json.decodeFromJsonElement<WishStep>(item)
            } catch (_: SerializationException) {
                return@mapNotNull null
            }
            if (step.id.isBlank() || step.title.isBlank() || !seen.add(step.id)) return@mapNotNull null
            step.copy(
                title = step.title.trim(),
                dueAt = step.dueAt?.takeIf { it in pickerRange }?.let(Dates::fromPickerMillis)
            )
        }
    }
}
