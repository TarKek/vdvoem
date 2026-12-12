package app.vdvoem.feature.cycle

import app.vdvoem.core.domain.time.Dates
import kotlinx.datetime.LocalDate

/** Месяц календаря без JVM YearMonth; все даты остаются date-only. */
data class CycleMonth(val year: Int, val monthNumber: Int) {
    init {
        LocalDate(year, monthNumber, 1)
    }

    fun atDay(day: Int): LocalDate = LocalDate(year, monthNumber, day)

    fun plusMonths(months: Int): CycleMonth {
        val absolute = year * 12 + monthNumber - 1 + months
        return CycleMonth(absolute / 12, absolute % 12 + 1)
    }

    fun minusMonths(months: Int): CycleMonth = plusMonths(-months)

    fun lengthOfMonth(): Int =
        (plusMonths(1).atDay(1).toEpochDays() - atDay(1).toEpochDays()).toInt()

    companion object {
        fun now(): CycleMonth = Dates.today().let { CycleMonth(it.year, it.monthNumber) }
    }
}
