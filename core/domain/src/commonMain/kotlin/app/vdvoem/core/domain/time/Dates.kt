@file:OptIn(kotlin.time.ExperimentalTime::class)

package app.vdvoem.core.domain.time

import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.platform.platformLocaleLanguage
import kotlin.time.Instant
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.toLocalDateTime

/**
 * Работа с датами в одном месте: экраны не должны знать про UTC-полуночи DatePicker
 * и пересчёт годовщин. Дата без времени хранится как UTC-полночь и не зависит от пояса.
 */
object Dates {

    fun toLocalDate(epochMillis: Long): LocalDate =
        Instant.fromEpochMilliseconds(epochMillis).toLocalDateTime(TimeZone.UTC).date

    /** Историческое имя: всегда UTC-полночь, а не начало дня в системном поясе. */
    fun startOfDay(date: LocalDate): Long =
        date.atStartOfDayIn(TimeZone.UTC).toEpochMilliseconds()

    /** Сегодня определяется системным поясом; сохранённые date-only значения — UTC. */
    fun today(timeZone: TimeZone = TimeZone.currentSystemDefault()): LocalDate =
        Instant.fromEpochMilliseconds(currentTimeMillis()).toLocalDateTime(timeZone).date

    /** Ближайшее наступление события: для годовщин — этот год или следующий. */
    fun nextOccurrence(epochMillis: Long, annual: Boolean, today: LocalDate = today()): LocalDate {
        val date = toLocalDate(epochMillis)
        if (!annual) return date
        val thisYear = date.withYear(today.year)
        return if (thisYear.isBefore(today)) date.withYear(today.year + 1) else thisYear
    }

    /** Прошедшее наступление события: для годовщин — этот год или предыдущий. */
    fun previousOccurrence(epochMillis: Long, annual: Boolean, today: LocalDate = today()): LocalDate {
        val date = toLocalDate(epochMillis)
        if (!annual) return date
        val thisYear = date.withYear(today.year)
        return if (thisYear.isAfter(today)) date.withYear(today.year - 1) else thisYear
    }

    fun daysUntil(target: LocalDate, from: LocalDate = today()): Long =
        ChronoUnit.DAYS.between(from, target)

    /** Поддерживаемые языки интерфейса: русский и английский. */
    fun format(date: LocalDate, language: String = platformLocaleLanguage()): String =
        "${date.dayOfMonth} ${monthName(date, language)} ${date.year}"

    /** «Пятница, 21 ноября» — день недели с заглавной буквы, как в заголовках. */
    fun formatWeekday(date: LocalDate, language: String = platformLocaleLanguage()): String {
        val weekdays = if (language.isRussian()) russianWeekdays else englishWeekdays
        return "${weekdays[date.dayOfWeek.ordinal]}, ${date.dayOfMonth} ${monthName(date, language)}"
    }

    /** DatePicker и хранилище используют одну UTC-дату, независимо от системного пояса. */
    fun fromPickerMillis(utcMillis: Long): Long = startOfDay(toLocalDate(utcMillis))

    fun toPickerMillis(epochMillis: Long): Long = startOfDay(toLocalDate(epochMillis))

    private fun monthName(date: LocalDate, language: String): String =
        (if (language.isRussian()) russianMonths else englishMonths)[date.monthNumber - 1]

    private fun String.isRussian(): Boolean =
        substringBefore('-').substringBefore('_').equals("ru", ignoreCase = true)

    private val russianMonths = listOf(
        "января", "февраля", "марта", "апреля", "мая", "июня",
        "июля", "августа", "сентября", "октября", "ноября", "декабря"
    )
    private val englishMonths = listOf(
        "January", "February", "March", "April", "May", "June",
        "July", "August", "September", "October", "November", "December"
    )
    private val russianWeekdays = listOf(
        "Понедельник", "Вторник", "Среда", "Четверг", "Пятница", "Суббота", "Воскресенье"
    )
    private val englishWeekdays = listOf(
        "Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"
    )
}
