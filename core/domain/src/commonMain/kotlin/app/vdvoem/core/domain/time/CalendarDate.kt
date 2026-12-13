package app.vdvoem.core.domain.time

import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.DayOfWeek
import kotlinx.datetime.LocalDate
import kotlinx.datetime.Month
import kotlinx.datetime.TimeZone
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/** Календарные операции, общие для Android и iOS. Дата остаётся kotlinx.datetime.LocalDate. */
fun LocalDate.plusDays(days: Long): LocalDate = plus(days, DateTimeUnit.DAY)

fun LocalDate.plusDays(days: Int): LocalDate = plusDays(days.toLong())

fun LocalDate.minusDays(days: Long): LocalDate = minus(days, DateTimeUnit.DAY)

fun LocalDate.minusDays(days: Int): LocalDate = minusDays(days.toLong())

fun LocalDate.plusMonths(months: Long): LocalDate = plus(months, DateTimeUnit.MONTH)

fun LocalDate.plusMonths(months: Int): LocalDate = plusMonths(months.toLong())

fun LocalDate.minusMonths(months: Long): LocalDate = minus(months, DateTimeUnit.MONTH)

fun LocalDate.minusMonths(months: Int): LocalDate = minusMonths(months.toLong())

fun LocalDate.plusYears(years: Long): LocalDate = plus(years, DateTimeUnit.YEAR)

fun LocalDate.plusYears(years: Int): LocalDate = plusYears(years.toLong())

fun LocalDate.minusYears(years: Long): LocalDate = minus(years, DateTimeUnit.YEAR)

fun LocalDate.minusYears(years: Int): LocalDate = minusYears(years.toLong())

/** Совместимое с прежним Android-кодом правило: 29 февраля → 28 февраля в невисокосном году. */
fun LocalDate.withYear(year: Int): LocalDate =
    LocalDate(year, monthNumber, minOf(dayOfMonth, monthLength(year, monthNumber)))

/** Недопустимый день отклоняется, а не переносится в следующий месяц. */
fun LocalDate.withDayOfMonth(dayOfMonth: Int): LocalDate = LocalDate(year, monthNumber, dayOfMonth)

fun LocalDate.isBefore(other: LocalDate): Boolean = this < other

fun LocalDate.isAfter(other: LocalDate): Boolean = this > other

fun LocalDate.lengthOfMonth(): Int = monthLength(year, monthNumber)

val LocalDate.yearMonth: YearMonth get() = YearMonth(year, monthNumber)

/** Имена свойств для постепенного переноса существующих экранов. */
val LocalDate.monthValue: Int get() = monthNumber

val DayOfWeek.value: Int get() = ordinal + 1

val Month.value: Int get() = ordinal + 1

fun LocalDate.Companion.now(): LocalDate = Dates.today()

fun LocalDate.Companion.of(year: Int, month: Int, dayOfMonth: Int): LocalDate =
    LocalDate(year, month, dayOfMonth)

/** Нужный общей логике поднабор ChronoUnit: целые календарные дни, без часового пояса. */
enum class ChronoUnit {
    DAYS;

    fun between(from: LocalDate, to: LocalDate): Long = from.daysUntil(to).toLong()
}

/** Месяц календаря без дня и часового пояса; сериализация дат и БД не меняется. */
data class YearMonth(val year: Int, val monthValue: Int) : Comparable<YearMonth> {
    init {
        // Проверяет также допустимый диапазон года текущей реализации kotlinx-datetime.
        LocalDate(year, monthValue, 1)
    }

    val month: Month get() = Month.entries[monthValue - 1]

    fun atDay(dayOfMonth: Int): LocalDate = LocalDate(year, monthValue, dayOfMonth)

    fun atEndOfMonth(): LocalDate = atDay(lengthOfMonth())

    fun lengthOfMonth(): Int = monthLength(year, monthValue)

    fun plusMonths(months: Long): YearMonth = atDay(1).plusMonths(months).yearMonth

    fun plusMonths(months: Int): YearMonth = plusMonths(months.toLong())

    fun minusMonths(months: Long): YearMonth = atDay(1).minusMonths(months).yearMonth

    fun minusMonths(months: Int): YearMonth = minusMonths(months.toLong())

    override fun compareTo(other: YearMonth): Int =
        compareValuesBy(this, other, YearMonth::year, YearMonth::monthValue)

    override fun toString(): String = atDay(1).toString().removeSuffix("-01")

    companion object {
        fun now(timeZone: TimeZone = TimeZone.currentSystemDefault()): YearMonth =
            from(Dates.today(timeZone))

        fun from(date: LocalDate): YearMonth = date.yearMonth

        fun of(year: Int, month: Int): YearMonth = YearMonth(year, month)
    }
}

private fun monthLength(year: Int, month: Int): Int = when (month) {
    2 -> if (year % 4 == 0 && (year % 100 != 0 || year % 400 == 0)) 29 else 28
    4, 6, 9, 11 -> 30
    else -> 31
}
