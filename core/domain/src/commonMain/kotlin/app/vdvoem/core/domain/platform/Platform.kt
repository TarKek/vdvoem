package app.vdvoem.core.domain.platform

/** Текущее время Unix в миллисекундах; date-only значения преобразует только Dates. */
expect fun currentTimeMillis(): Long

/** UUID в каноническом нижнем регистре, одинаковом для БД и протокола обеих платформ. */
expect fun randomUuid(): String

/** ISO-код языка системной локали, например «ru» или «en». */
expect fun platformLocaleLanguage(): String
