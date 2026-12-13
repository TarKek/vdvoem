package app.vdvoem.core.domain.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json

/** Само наличие объекта означает впечатление. Период допускает и дату, и «на майские». */
@Serializable
data class WishExperience(
    val place: String = "",
    val period: String = "",
    val category: String = ""
)

/** Вещь кодируется как null (в текстовой колонке — пустая строка), впечатление без уточнений — как {}. */
object WishExperienceCodec {
    private val json = Json {
        ignoreUnknownKeys = true
        coerceInputValues = true
    }

    fun encode(value: WishExperience?): String? =
        value?.let { json.encodeToString(WishExperience.serializer(), it) }

    fun decode(raw: String?): WishExperience? {
        if (raw.isNullOrBlank()) return null
        return try {
            json.decodeFromString(WishExperience.serializer(), raw)
        } catch (_: SerializationException) {
            // Повреждённое дополнение не должно мешать загрузке остальных желаний.
            null
        }
    }
}
