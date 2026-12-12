package app.vdvoem.core.ui.platform

import androidx.compose.runtime.Composable

/** Действия ОС из UI. Экземпляр следует получать и использовать в живой композиции. */
interface PlatformActions {
    /** Передаёт ссылку системному обработчику ОС. */
    fun openUrl(url: String)

    /** Открывает системный выбор приложения для текстового сообщения. */
    fun shareText(text: String)

    /** Кладёт текст в системный буфер без открытия меню «Поделиться». */
    fun copyText(text: String)

    /** Запрашивает разрешение по действию пользователя; false также означает отказ ОС. */
    suspend fun requestMicrophonePermission(): Boolean

    suspend fun requestNotificationPermission(): Boolean

    /**
     * Событие на весь день. [dateMillis] кодирует дату в UTC, как в domain.time.Dates.
     * Android открывает редактор календаря, iOS — системный экспорт файла iCalendar.
     * Сохранение подтверждает пользователь; этот вызов не сообщает о результате сохранения.
     */
    fun exportCalendarEvent(title: String, dateMillis: Long, annual: Boolean)
}

@Composable
expect fun rememberPlatformActions(): PlatformActions

expect val supportsDynamicColor: Boolean

expect val platformName: String

/** Обрабатывает системный возврат Android и жест возврата Compose на iOS. */
@Composable
expect fun PlatformBackHandler(enabled: Boolean = true, onBack: () -> Unit)
