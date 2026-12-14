package app.vdvoem.feature.wishes.experience

import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishExperience

/** При смене типа скрытые поля остаются только в черновике до закрытия диалога. */
internal data class ExperienceDraft(
    val isExperience: Boolean,
    val details: WishExperience
) {
    constructor(initial: WishExperience?) : this(initial != null, initial ?: WishExperience())

    fun toExperience(): WishExperience? = if (isExperience) {
        WishExperience(details.place.trim(), details.period.trim(), details.category.trim())
    } else {
        null
    }
}

/** Применяется к видимым желаниям независимо от фильтра статуса. */
internal fun Wish.matchesExperienceFilter(onlyExperiences: Boolean): Boolean =
    !onlyExperiences || experience != null

internal fun WishExperience?.matchesExperienceQuery(needle: String): Boolean {
    if (this == null || needle.isBlank()) return false
    return place.contains(needle, ignoreCase = true) ||
        period.contains(needle, ignoreCase = true) ||
        category.contains(needle, ignoreCase = true)
}
