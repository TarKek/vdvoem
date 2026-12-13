package app.vdvoem.feature.quizzes

import app.vdvoem.core.domain.model.QuizScore
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.feature.quizzes.resources.*
import app.vdvoem.feature.quizzes.resources.Res as R
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.jetbrains.compose.resources.getString

enum class QuizStatus { PARTNER_STARTED, IN_PROGRESS, WAITING, COMPLETE }

/** В «Кто из вас…» моё «я» и ответ «партнёр» на втором телефоне означают одного человека. */
internal fun Quiz.matches(mine: Int, theirs: Int): Boolean =
    if (id == QuizCatalog.WHO_IS_WHO_ID && mine in 1..2) theirs == 3 - mine else mine == theirs

@Serializable
internal data class QuizKey(val quizId: String, val attempt: Int)

@Serializable
internal data class QuizDraft(val index: Int, val answers: List<Int>)

@Serializable
private data class Sheet(val answers: List<Int>)

private inline fun <reified T> String.decode() = runCatching { Json.decodeFromString<T>(this) }.getOrNull()

data class QuizNotification(val title: String, val message: String)

suspend fun quizStartNotification(payload: String): QuizNotification? {
    val quiz = QuizCatalog.byId(payload.decode<QuizKey>()?.quizId ?: return null) ?: return null
    return QuizNotification(getString(R.string.quizzes_module_title),
        getString(R.string.quizzes_started_notification, getString(quiz.titleRes)))
}

internal data class PairedAttempt(
    val key: QuizKey,
    val ownStart: String?,
    val draftId: String?,
    val draft: QuizDraft,
    val mine: List<Int>?,
    val partner: List<Int>?,
    val finishedAt: Long,
    val partnerScore: QuizScore?
) {
    val status get() = when {
        ownStart == null -> QuizStatus.PARTNER_STARTED
        mine == null -> QuizStatus.IN_PROGRESS
        partner == null -> QuizStatus.WAITING
        else -> QuizStatus.COMPLETE
    }
}

internal data class QuizBook(val access: PreferenceAccess, val attempts: List<PairedAttempt>) {
    val latest = attempts.groupBy { it.key.quizId }.mapValues { (_, list) -> list.maxBy { it.key.attempt } }
    val lastCompleted = attempts.filter { it.status == QuizStatus.COMPLETE }
        .groupBy { it.key.quizId }.mapValues { (_, list) -> list.maxBy { it.key.attempt } }
}

private fun Quiz.valid(answers: List<Int>, draft: Boolean = false) = answers.size == questions.size &&
    answers.indices.all { answers[it] in questions[it].options.indices || draft && answers[it] == -1 }

internal fun PairFeed.book(): QuizBook {
    if (!access.connected) return QuizBook(access, emptyList())
    val rows = entries.filter { it.pairId == access.pairId && (it.shared || it.ownerDeviceId == access.ownerDeviceId) }
    val children = rows.groupBy { it.parentId }
    val starts = rows.filter { it.kind == "quizStart" && it.shared }.groupBy { it.payload.decode<QuizKey>() }
    val attempts = starts.mapNotNull { (key, group) ->
        if (key == null || key.attempt < 1) return@mapNotNull null
        val quiz = QuizCatalog.byId(key.quizId) ?: return@mapNotNull null
        val own = group.singleOrNull { it.ownerDeviceId == access.ownerDeviceId }
        val other = group.singleOrNull { it.ownerDeviceId != access.ownerDeviceId }
        fun PairEntry.child(kind: String) = children[id]?.singleOrNull { it.kind == kind && it.ownerDeviceId == ownerDeviceId }
        fun PairEntry.answers() = payload.decode<Sheet>()?.answers?.takeIf { shared && quiz.valid(it) }
        val draft = own?.child("quizDraft")
        val sheet = own?.child("quizSheet")
        val mine = sheet?.answers()
        val reply = if (mine != null) other?.child("quizSheet") else null
        val partner = reply?.answers()
        PairedAttempt(key, own?.id, draft?.id, draft?.payload?.decode<QuizDraft>()?.takeIf {
            it.index in quiz.questions.indices && quiz.valid(it.answers, draft = true)
        } ?: QuizDraft(0, List(quiz.questions.size) { -1 }), mine, partner, sheet?.updatedAt ?: 0,
            if (partner == null) null else QuizScore(reply.id, access.pairId, quiz.id, quiz.percent(partner), reply.updatedAt))
    }
    return QuizBook(access, attempts)
}

internal class PairedQuizzes(private val entries: PairEntryRepository) {
    val books = entries.observe("quizStart", "quizDraft", "quizSheet").map { it.book() }

    suspend fun open(access: PreferenceAccess, quiz: Quiz, retry: QuizKey? = null): PairedAttempt {
        val book = books.first()
        check(access.connected && book.access == access)
        val current = book.latest[quiz.id]
        if (retry != null) check(book.attempts.any { it.key == retry && it.status == QuizStatus.COMPLETE })
        val key = if (retry != null) QuizKey(quiz.id, retry.attempt + 1) else current?.key ?: QuizKey(quiz.id, 1)
        val attempt = book.attempts.singleOrNull { it.key == key }
        if (attempt?.ownStart != null) return attempt
        check(entries.save("quizStart", randomUuid(), Json.encodeToString(key), true, access))
        return books.first().also { check(it.access == access) }.attempts.single { it.key == key && it.ownStart != null }
    }

    suspend fun save(access: PreferenceAccess, attempt: PairedAttempt, draft: QuizDraft, finish: Boolean) {
        val quiz = checkNotNull(QuizCatalog.byId(attempt.key.quizId))
        val start = checkNotNull(attempt.ownStart)
        check(attempt.mine == null && draft.index in quiz.questions.indices && quiz.valid(draft.answers, draft = !finish))
        if (finish) {
            check(entries.save("quizSheet", randomUuid(), Json.encodeToString(Sheet(draft.answers)), true, access, start))
        } else {
            check(entries.save("quizDraft", attempt.draftId ?: randomUuid(), Json.encodeToString(draft), false, access, start))
        }
    }
}
