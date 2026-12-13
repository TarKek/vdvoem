package app.vdvoem.core.domain.model

import app.vdvoem.core.domain.platform.currentTimeMillis

/**
 * Результат прохождения теста, которым делятся партнёры.
 *
 * Одно прохождение = одна запись: так видно и лучший результат, и динамику.
 * Как и остальные сущности, синхронизируется по `updatedAt`, удаление — `deletedAt`.
 */
data class QuizScore(
    val id: String,
    val pairId: String = "",
    val quizId: String,
    val percent: Int,
    val passedAt: Long = currentTimeMillis(),
    val updatedAt: Long = passedAt,
    val deletedAt: Long? = null
)
