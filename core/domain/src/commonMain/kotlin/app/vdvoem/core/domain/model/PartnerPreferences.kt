package app.vdvoem.core.domain.model

const val MAX_PREFERENCE_FIELD_LENGTH = 4000

/** Стабильные ключи общего снимка и черновика, независимые от локали и имён Kotlin. */
enum class ExtraPreference(val key: String) {
    RingSize("ringSize"), OtherSizes("otherSizes"), SizeNotes("sizeNotes"),
    Sweets("sweets"), Dishes("dishes"), Drinks("drinks"),
    BouquetColors("bouquetColors"), Perfumes("perfumes"),
    FavoriteColors("favoriteColors"), Brands("brands"), Interests("interests"), LittleJoys("littleJoys"),
    Restrictions("restrictions"), AdditionalDetails("additionalDetails")
}

val PREFERENCE_EXTRA_KEYS: Set<String> = ExtraPreference.entries.map { it.key }.toSet()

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
    val dislikedFragrances: String = "",
    val extra: Map<String, String> = emptyMap()
) {
    fun withExtra(field: ExtraPreference, value: String): PreferenceFields =
        copy(extra = if (value.isEmpty()) extra - field.key else extra + (field.key to value))

    fun hasValidLengths(): Boolean =
        listOf(
            clothingSize, shoeSize, treats, dislikedTreats, flowers, dislikedFlowers,
            fragrances, dislikedFragrances, avoid, note
        ).all { it.length <= MAX_PREFERENCE_FIELD_LENGTH } &&
            extra.all { (key, value) -> key in PREFERENCE_EXTRA_KEYS && value.length <= MAX_PREFERENCE_FIELD_LENGTH }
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
