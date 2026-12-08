package app.vdvoem.feature.calendar

/** Завершение доставки: следующий год нельзя ставить раньше напоминания в день события. */
internal suspend fun rescheduleAnnualAfterDelivery(
    offsetDays: Int,
    scheduleNextAnnual: suspend () -> Unit
) {
    if (offsetDays == 0) scheduleNextAnnual()
}
