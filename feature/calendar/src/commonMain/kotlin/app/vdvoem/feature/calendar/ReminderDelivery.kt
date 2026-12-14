package app.vdvoem.feature.calendar

/** Запоздалое предварительное напоминание не должно дублировать уведомление в сам день. */
internal fun shouldDeliverReminder(daysLeft: Long, offsetDays: Int): Boolean =
    if (offsetDays == 0) daysLeft == 0L else daysLeft in 1L..offsetDays.toLong()

/** Завершение доставки: следующий год нельзя ставить раньше напоминания в день события. */
internal suspend fun rescheduleAnnualAfterDelivery(
    offsetDays: Int,
    scheduleNextAnnual: suspend () -> Unit
) {
    if (offsetDays == 0) scheduleNextAnnual()
}
