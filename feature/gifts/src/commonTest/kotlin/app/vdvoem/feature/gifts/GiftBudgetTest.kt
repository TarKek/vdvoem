package app.vdvoem.feature.gifts

import app.vdvoem.core.domain.model.Gift
import app.vdvoem.core.domain.model.GiftStatus
import app.vdvoem.core.domain.time.Dates
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class GiftBudgetTest {
    private val january = Dates.startOfDay(LocalDate(2030, 1, 1))
    private val december = january - 1

    @Test
    fun purchaseAndHandoverInDifferentYears() {
        val idea = Gift("g", "p", "Книга", updatedAt = january + 50)
        val bought = idea.withStatus(GiftStatus.BOUGHT, december)
        val given = bought.withStatus(GiftStatus.GIVEN, january)
        assertEquals(january + 52, given.updatedAt)
        assertEquals(december, given.boughtAt)
        assertTrue(given.isSpentThisYear(december, TimeZone.UTC))
        assertFalse(given.isSpentThisYear(january, TimeZone.UTC))
        assertFalse(given.withStatus(GiftStatus.IDEA, january).isSpentThisYear(january, TimeZone.UTC))
    }

    @Test
    fun oldPurchaseWithoutTimestampKeepsOriginalYear() {
        val old = Gift("g", "p", "Книга", status = GiftStatus.BOUGHT, updatedAt = december)
        assertFalse(old.withStatus(GiftStatus.GIVEN, january).isSpentThisYear(january, TimeZone.UTC))
    }
}
