package app.vdvoem.core.domain.model

const val MAX_PREFERENCE_FIELD_LENGTH = 4000

/** Все поля заменяются целиком: пустая строка означает явную очистку. */
data class PreferenceFields(
    val clothingSize: String = "",
    val treats: String = "",
    val flowers: String = "",
    val fragrances: String = "",
    val avoid: String = "",
    val note: String = "",
    val shoeSize: String = "",
    val dislikedTreats: String = "",
    val dislikedFlowers: String = "",
    val dislikedFragrances: String = ""
) {
    fun hasValidLengths(): Boolean =
        listOf(
            clothingSize, shoeSize, treats, dislikedTreats, flowers, dislikedFlowers,
            fragrances, dislikedFragrances, avoid, note
        ).all { it.length <= MAX_PREFERENCE_FIELD_LENGTH }
}

/** Карточка принадлежит установке; перенос в другую пару создаёт новый [id]. */
data class PartnerPreferences(
    val id: String,
    val pairId: String,
    val ownerDeviceId: String,
    val fields: PreferenceFields,
    val updatedAt: Long,
    val deletedAt: Long? = null,
    val version: Long = 1
)
