package app.vdvoem.feature.wishes.experience

import androidx.compose.runtime.saveable.SaverScope
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.domain.model.WishExperienceCodec
import app.vdvoem.core.domain.model.WishStatus
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class ExperienceTest {
    @Test
    fun storageDistinguishesAnItemFromAnExperienceWithoutDetails() {
        val item = ExperienceDraft(null)
        assertNull(WishExperienceCodec.encode(item.toExperience()))
        assertNull(WishExperienceCodec.decode(""))

        val experience = item.copy(isExperience = true).toExperience()
        val encoded = WishExperienceCodec.encode(experience)
        assertEquals("{}", encoded)
        assertEquals(WishExperience(), WishExperienceCodec.decode(encoded))
    }

    @Test
    fun draftTrimsEdgesOnlyWhenSavingAndKeepsFreeFormPeriod() {
        val input = WishExperience("  Галерея \"Дом\"  ", "  1–7 мая или позже  ", "  Art & design ")
        val draft = ExperienceDraft(input)
        val stored = WishExperienceCodec.encode(draft.toExperience())
        assertEquals(
            WishExperience("Галерея \"Дом\"", "1–7 мая или позже", "Art & design"),
            WishExperienceCodec.decode(stored)
        )
        assertEquals(input, draft.details)
    }

    @Test
    fun partialJsonWithNewFieldsRemainsReadable() {
        val raw = """{"place":"Парк", "period":null, "future":{"seats":2}}"""
        assertEquals(WishExperience(place = "Парк"), WishExperienceCodec.decode(raw))
    }

    @Test
    fun missingOrBrokenExtrasNeverPreventReadingTheWish() {
        for (raw in listOf(null, " ", "null", "[]", "{", """{"period":[]}""")) {
            assertNull(WishExperienceCodec.decode(raw), raw)
        }
    }

    @Test
    fun returningToExperienceAfterRestoringAnItemDraftRecoversHiddenInput() {
        val original = WishExperience("Зал № 2", "12.05.2027", "  Музыка  ")
        val hidden = ExperienceDraft(original).copy(isExperience = false)
        val scope = object : SaverScope {
            override fun canBeSaved(value: Any) = value is Boolean || value is String
        }
        val saved = with(experienceDraftSaver) { scope.save(hidden) }
        val restored = assertNotNull(experienceDraftSaver.restore(assertNotNull(saved)))
        assertNull(restored.toExperience())
        assertEquals(original, restored.details)
        assertEquals(original.copy(category = "Музыка"), restored.copy(isExperience = true).toExperience())
    }

    @Test
    fun experienceFilterCombinesWithStatusAndPreservesOrder() {
        val item = Wish("item", "pair", "Книга", updatedAt = 1L)
        val trip = item.copy(id = "trip", title = "Поездка", experience = WishExperience())
        val concert = trip.copy(id = "concert", title = "Концерт", status = WishStatus.DONE)
        val wishes = listOf(concert, item, trip)
        val experiences = wishes.filter { it.matchesExperienceFilter(onlyExperiences = true) }
        assertEquals(listOf(concert, trip), experiences)
        assertEquals(listOf(trip), experiences.filter { it.status == WishStatus.WANTED })
        assertEquals(wishes, wishes.filter { it.matchesExperienceFilter(onlyExperiences = false) })
    }

    @Test
    fun searchMatchesPartialPlacePeriodAndCategoryIgnoringCase() {
        val experience = WishExperience("Сортавала", "Конец июня", "Travel")
        assertTrue(experience.matchesExperienceQuery("ОРТА"))
        assertTrue(experience.matchesExperienceQuery("Июн"))
        assertTrue(experience.matchesExperienceQuery("travel"))
        assertFalse(experience.matchesExperienceQuery("театр"))
        assertFalse(experience.matchesExperienceQuery("  "))
        assertFalse(null.matchesExperienceQuery("travel"))
    }
}
