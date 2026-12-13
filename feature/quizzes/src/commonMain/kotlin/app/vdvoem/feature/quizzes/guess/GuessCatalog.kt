package app.vdvoem.feature.quizzes.guess

import app.vdvoem.feature.quizzes.resources.*
import app.vdvoem.feature.quizzes.resources.Res as R
import org.jetbrains.compose.resources.StringResource

/** Индексы вопроса и четырёх вариантов входят в протокол. Новые вопросы добавляем в конец. */
internal val guessQuestions = listOf(
    R.array.guess_q00, R.array.guess_q01, R.array.guess_q02, R.array.guess_q03, R.array.guess_q04,
    R.array.guess_q05, R.array.guess_q06, R.array.guess_q07, R.array.guess_q08, R.array.guess_q09,
    R.array.guess_q10, R.array.guess_q11, R.array.guess_q12, R.array.guess_q13, R.array.guess_q14,
    R.array.guess_q15, R.array.guess_q16, R.array.guess_q17, R.array.guess_q18, R.array.guess_q19,
    R.array.guess_q20, R.array.guess_q21, R.array.guess_q22, R.array.guess_q23, R.array.guess_q24,
    R.array.guess_q25, R.array.guess_q26, R.array.guess_q27, R.array.guess_q28, R.array.guess_q29,
    R.array.guess_q30, R.array.guess_q31, R.array.guess_q32, R.array.guess_q33, R.array.guess_q34,
    R.array.guess_q35, R.array.guess_q36, R.array.guess_q37, R.array.guess_q38, R.array.guess_q39,
    R.array.guess_q40, R.array.guess_q41, R.array.guess_q42, R.array.guess_q43, R.array.guess_q44,
    R.array.guess_q45, R.array.guess_q46, R.array.guess_q47, R.array.guess_q48, R.array.guess_q49
)

internal enum class GuessCategory(val title: StringResource, val ids: IntRange) {
    DATES(R.string.guess_dates, 0..9),
    TASTES(R.string.guess_tastes, 10..19),
    TRAVEL(R.string.guess_travel, 20..29),
    CARE(R.string.guess_care, 30..39),
    FANTASY(R.string.guess_fantasy, 40..49)
}
