package app.vdvoem.core.domain.cycle

import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.time.plusDays
import kotlinx.datetime.LocalDate

/**
 * Действующая история одной пары, от старых записей к новым, без будущих начал.
 * Legacy-цепочка сохраняет UUID первого дня; её окончание остаётся неизвестным.
 *
 * Явная запись или tombstone с тем же UUID либо началом заменяет всю legacy-цепочку.
 * Другая активная закрытая запись также заменяет всю пересекающуюся legacy-цепочку.
 * Соседство без общего дня допустимо: записи не объединяются и границы не сдвигаются.
 * Будущие исходные записи не изменяются и не удаляются.
 */
fun periodRecords(
    days: List<CycleDay>,
    periods: List<CyclePeriod> = emptyList(),
    today: LocalDate = Dates.today()
): List<CyclePeriod> = effectivePeriodFacts(days, periods, today).let { facts ->
    (facts.explicit + facts.legacy.map { it.period })
        .sortedWith(compareBy<CyclePeriod> { it.start }.thenBy { it.id })
}

/**
 * Только подтверждённые дни: legacy-отметки и явно заданные закрытые диапазоны.
 * Неизвестный (либо ошибочно будущий) конец подтверждает только начало.
 * Следующее начало никогда не дорисовывает дни предыдущей открытой записи.
 */
fun actualPeriodDates(
    days: List<CycleDay>,
    periods: List<CyclePeriod> = emptyList(),
    today: LocalDate = Dates.today()
): Set<LocalDate> {
    val facts = effectivePeriodFacts(days, periods, today)
    return buildSet {
        facts.legacy.forEach { addAll(it.dates) }
        facts.explicit.forEach { period ->
            val end = period.endInclusive?.takeIf { it <= today } ?: period.start
            var date = period.start
            while (true) {
                add(date)
                if (date == end) break
                date = date.plusDays(1)
            }
        }
    }
}

/**
 * У последней записи ещё не указано окончание. Это статус записи, а не подтверждение
 * месячных на всех днях до сегодня. Более позднее известное начало снимает этот статус.
 * [periods] — действующая история из [periodRecords].
 */
fun isPeriodOngoing(
    period: CyclePeriod,
    periods: List<CyclePeriod>,
    today: LocalDate = Dates.today()
): Boolean = period.deletedAt == null && period.endInclusive == null && period.start <= today &&
    periods.none {
        it.pairId == period.pairId && it.deletedAt == null &&
            it.start > period.start && it.start <= today
    }

enum class CyclePeriodValidationError {
    START_IN_FUTURE,
    END_IN_FUTURE,
    END_BEFORE_START,
    OVERLAP
}

/**
 * Проверка ввода для одной пары. Открытая запись занимает только свой старт;
 * legacy-цепочка — все реально отмеченные дни, хотя её длительность неизвестна.
 * Общий день запрещён, соседние даты разрешены и не объединяются автоматически.
 * При редактировании передаётся прежний UUID, в том числе UUID первого legacy-дня.
 */
fun validatePeriod(
    start: LocalDate,
    endInclusive: LocalDate?,
    days: List<CycleDay> = emptyList(),
    periods: List<CyclePeriod> = emptyList(),
    today: LocalDate = Dates.today(),
    editingId: String? = null
): Set<CyclePeriodValidationError> = buildSet {
    if (start > today) add(CyclePeriodValidationError.START_IN_FUTURE)
    if (endInclusive != null && endInclusive > today) add(CyclePeriodValidationError.END_IN_FUTURE)
    if (endInclusive != null && endInclusive < start) {
        add(CyclePeriodValidationError.END_BEFORE_START)
    }

    if (endInclusive == null || endInclusive >= start) {
        val facts = effectivePeriodFacts(days, periods, today)
        val end = endInclusive ?: start
        val overlapsExplicit = facts.explicit.any {
            it.id != editingId && rangesOverlap(start, end, it.start, it.endInclusive ?: it.start)
        }
        val overlapsLegacy = facts.legacy.any {
            it.period.id != editingId && rangesOverlap(start, end, it.period.start, it.dates.last())
        }
        if (overlapsExplicit || overlapsLegacy) add(CyclePeriodValidationError.OVERLAP)
    }
}

private data class LegacyPeriodRun(val period: CyclePeriod, val dates: List<LocalDate>)

private data class PeriodFacts(
    val explicit: List<CyclePeriod>,
    val legacy: List<LegacyPeriodRun>
)

private fun effectivePeriodFacts(
    days: List<CycleDay>,
    periods: List<CyclePeriod>,
    today: LocalDate
): PeriodFacts {
    // Не отбрасываем tombstone до разрешения версий и подавления legacy.
    val latestPeriods = periods.groupBy { it.id }.values.map { versions ->
        versions.maxWith(compareBy<CyclePeriod> { it.updatedAt }.thenBy { it.deletedAt != null })
    }
    val explicit = latestPeriods.filter {
        it.deletedAt == null && it.start <= today &&
            (it.endInclusive == null || it.endInclusive >= it.start)
    }
    val legacy = legacyPeriodRuns(days, today).filter { run ->
        latestPeriods.none { period ->
            period.pairId == run.period.pairId && (
                period.id == run.period.id || period.start == run.period.start ||
                    (period.deletedAt == null && period.start <= today &&
                        period.endInclusive != null && period.endInclusive >= period.start &&
                        rangesOverlap(run.period.start, run.dates.last(), period.start, period.endInclusive))
                )
        }
    }
    return PeriodFacts(explicit, legacy)
}

private fun legacyPeriodRuns(days: List<CycleDay>, today: LocalDate): List<LegacyPeriodRun> {
    val activeDays = days.groupBy { it.id }.values.map { versions ->
        versions.maxWith(compareBy<CycleDay> { it.updatedAt }.thenBy { it.deletedAt != null })
    }.filter { it.deletedAt == null && it.period && Dates.toLocalDate(it.dateMillis) <= today }

    return activeDays.groupBy { it.pairId }.values.flatMap { pairDays ->
        val datedDays = pairDays.groupBy { Dates.toLocalDate(it.dateMillis) }
            .map { (date, sameDay) ->
                date to sameDay.maxWith(compareBy<CycleDay> { it.updatedAt }.thenBy { it.id })
            }.sortedBy { it.first }
        val runs = mutableListOf<LegacyPeriodRun>()
        var run = mutableListOf<Pair<LocalDate, CycleDay>>()

        fun finishRun() {
            if (run.isEmpty()) return
            val (start, firstDay) = run.first()
            runs += LegacyPeriodRun(
                period = CyclePeriod(
                    id = firstDay.id,
                    pairId = firstDay.pairId,
                    start = start,
                    updatedAt = run.maxOf { it.second.updatedAt }
                ),
                dates = run.map { it.first }
            )
        }

        datedDays.forEach { datedDay ->
            if (run.isNotEmpty() && datedDay.first != run.last().first.plusDays(1)) {
                finishRun()
                run = mutableListOf()
            }
            run += datedDay
        }
        finishRun()
        runs
    }
}

private fun rangesOverlap(
    firstStart: LocalDate,
    firstEnd: LocalDate,
    secondStart: LocalDate,
    secondEnd: LocalDate
): Boolean = firstStart <= secondEnd && secondStart <= firstEnd
