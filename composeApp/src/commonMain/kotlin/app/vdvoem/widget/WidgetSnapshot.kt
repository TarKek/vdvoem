package app.vdvoem.widget

import kotlinx.serialization.Serializable

const val CURRENT_WIDGET_SNAPSHOT_SCHEMA: Int = 1

/**
 * Минимальный снимок данных для системных виджетов.
 *
 * Снимок намеренно не содержит моделей Room и личных полей сущностей. Он является
 * версионированным контрактом между общим кодом приложения и WidgetKit: Swift-код
 * только декодирует эти значения и форматирует их для текущей локали.
 *
 * Даты — ISO-строки `yyyy-MM-dd` в календаре UTC. [generatedAt] — Unix time в
 * миллисекундах и нужен только для диагностики/времени записи снимка.
 */
@Serializable
data class WidgetSnapshot(
    val schemaVersion: Int = CURRENT_WIDGET_SNAPSHOT_SCHEMA,
    val generatedAt: Long,
    val nextCalendarEvent: String? = null,
    val remainingDays: Long? = null,
    val cyclePhase: String? = null,
    val cycleDay: Int? = null,
    val nextPeriod: String? = null,
    val wishOfDayTitle: String? = null
)
