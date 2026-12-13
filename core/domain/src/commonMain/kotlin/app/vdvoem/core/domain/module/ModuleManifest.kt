package app.vdvoem.core.domain.module

import org.jetbrains.compose.resources.StringResource

/** Группа, в которой модуль показывается в магазине дополнений. */
enum class ModuleCategory {
    CORE,
    TOGETHER,
    PERSONAL,
    FUN
}

/**
 * Область жизни данных модуля.
 *
 * - [SHARED] — данные принадлежат паре и синхронизируются с партнёром (календарь, желания,
 *   подарки, викторины). Ценность модуля именно в обмене.
 * - [LOCAL] — данные живут только на этом устройстве и никогда не уезжают на сервер
 *   (например, личные заметки или таймеры). Синхронизация их игнорирует.
 *
 * Область — свойство модуля, а не пользовательская настройка: пользователь выбирает
 * лишь видимость модуля в навигации (см. [app.vdvoem.core.domain.repository.ModuleSettingsRepository]).
 */
enum class ModuleScope {
    SHARED,
    LOCAL,
    /** Единый экран с данными, у которых разные правила приватности и синхронизации. */
    MIXED
}

/**
 * Описание модуля для реестра и магазина дополнений.
 *
 * Все тексты — ресурсы, чтобы модуль оставался переводимым.
 *
 * Модули больше не включаются и не выключаются: всё, что собрано в приложение, доступно всегда.
 * Пользователь может только скрыть модуль из навигации — данные при этом сохраняются.
 */
data class ModuleManifest(
    val id: String,
    val titleRes: StringResource,
    val descriptionRes: StringResource,
    val category: ModuleCategory,
    val order: Int,
    /**
     * Оставлено для совместимости исходников: раньше означало «включён по умолчанию».
     * Сейчас на фильтрацию не влияет — модуль доступен, пока его не скрыли.
     */
    val defaultEnabled: Boolean = false,
    val requiresNetwork: Boolean = false,
    val comingSoon: Boolean = false,
    /** Короткое имя для нижней навигации; null — использовать [titleRes]. */
    val shortTitleRes: StringResource? = null,
    /**
     * Область данных модуля: [ModuleScope.SHARED] — синхронизируется с партнёром,
     * [ModuleScope.LOCAL] — живёт только на этом устройстве, [ModuleScope.MIXED] — экран
     * объединяет функции с разными областями данных. По умолчанию — общая.
     */
    val scope: ModuleScope = ModuleScope.SHARED
)
