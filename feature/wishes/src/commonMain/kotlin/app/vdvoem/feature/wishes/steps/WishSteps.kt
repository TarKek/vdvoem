package app.vdvoem.feature.wishes.steps

import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishStatus
import app.vdvoem.core.domain.model.WishStep
import app.vdvoem.core.domain.platform.randomUuid

/** Пустой список не завершает желание и не ограничивает ручную смену статуса. */
fun List<WishStep>.canCompleteWish(): Boolean = all { it.done }

/** Вызывать на готовом Wish перед upsert при создании или правке формы. */
fun Wish.withSteps(steps: List<WishStep>): Wish {
    val nextStatus = when {
        steps.isEmpty() -> status
        steps.canCompleteWish() -> WishStatus.DONE
        status == WishStatus.DONE -> WishStatus.WANTED
        else -> status
    }
    return copy(steps = steps, status = nextStatus)
}

internal data class StepsProgress(val completed: Int, val total: Int) {
    val fraction: Float get() = if (total == 0) 0f else completed.toFloat() / total
}

internal fun List<WishStep>.progress() = StepsProgress(count { it.done }, size)

/** Пустой id — новый черновик. Устаревшая правка не воскрешает удалённую запись. */
internal fun List<WishStep>.saveStep(draft: WishStep): List<WishStep> {
    val title = draft.title.trim()
    if (title.isEmpty()) return this
    if (draft.id.isEmpty()) return this + draft.copy(id = randomUuid(), title = title)
    return map { if (it.id == draft.id) draft.copy(title = title, done = it.done) else it }
}

internal fun List<WishStep>.removeStep(id: String) = filterNot { it.id == id }

internal fun List<WishStep>.setStepDone(id: String, done: Boolean) =
    map { if (it.id == id) it.copy(done = done) else it }

internal fun List<WishStep>.moveStep(id: String, target: Int): List<WishStep> {
    val from = indexOfFirst { it.id == id }
    if (from < 0 || target !in indices || from == target) return this
    return toMutableList().apply { add(target, removeAt(from)) }
}
