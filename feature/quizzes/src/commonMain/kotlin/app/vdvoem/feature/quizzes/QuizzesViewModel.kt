package app.vdvoem.feature.quizzes

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.QuizScore
import app.vdvoem.core.domain.repository.QuizScoreRepository
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import org.jetbrains.compose.resources.StringResource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** Итог прохождения: процент, баллы и трактовка. */
data class QuizOutcome(
    val quiz: Quiz,
    val score: Int,
    val maxScore: Int,
    val percent: Int,
    val interpretationRes: StringResource,
    val passedAt: Long,
    /** Лучший результат за всё время, включая текущее прохождение. */
    val bestPercent: Int = percent,
    /** Текущее прохождение стало личным рекордом. */
    val isNewRecord: Boolean = false,
    val partnerAnswers: List<Int> = emptyList()
)

data class QuizzesUiState(
    val results: Map<String, QuizResult> = emptyMap(),
    val partnerScores: Map<String, QuizScore> = emptyMap(),
    val activeQuiz: Quiz? = null,
    val questionIndex: Int = 0,
    val answers: List<Int> = emptyList(),
    val outcome: QuizOutcome? = null,
    val connected: Boolean = false,
    val ready: Boolean = false,
    val saving: Boolean = false,
    val failed: Boolean = false,
    val waiting: Boolean = false,
    val statuses: Map<String, QuizStatus> = emptyMap(),
    val previousResults: Set<String> = emptySet()
)

/** Для пары держим только ссылку на попытку. Выборы и позиция восстанавливаются из Room. */
private data class QuizSession(
    val quiz: Quiz? = null,
    val questionIndex: Int = 0,
    val answers: List<Int> = emptyList(),
    val outcome: QuizOutcome? = null,
    val access: PreferenceAccess? = null,
    val startId: String? = null,
    val saving: Boolean = false,
    val failed: Boolean = false
)

class QuizzesViewModel(
    private val resultsStore: QuizResultStore,
    scoreRepository: QuizScoreRepository,
    entries: PairEntryRepository
) : ViewModel() {

    private val session = MutableStateFlow(QuizSession())
    private val paired = PairedQuizzes(entries)
    private val books = paired.books.stateIn(viewModelScope, SharingStarted.Eagerly, null)
    private fun QuizBook.active(current: QuizSession) = attempts.singleOrNull {
        current.access == access && current.startId != null && it.ownStart == current.startId
    }

    val state: StateFlow<QuizzesUiState> =
        combine(
            resultsStore.results,
            resultsStore.ownScoreIds,
            scoreRepository.observe(),
            session.asStateFlow(), books.filterNotNull()
        ) { results, ownIds, scores, current, book ->
            val partner = (scores.filter { it.id !in ownIds && book.access.connected && it.pairId == book.access.pairId } +
                book.attempts.mapNotNull { it.partnerScore })
                .groupBy { it.quizId }
                .mapValues { (_, list) -> list.maxByOrNull { it.percent }!! }
            val attempt = book.active(current)
            val quiz = current.quiz?.takeIf { current.access == book.access && (!book.access.connected || attempt != null) }
            val outcome = if (quiz == null) null else if (attempt?.mine != null && attempt.partner != null) {
                val percent = quiz.percent(attempt.mine)
                QuizOutcome(quiz, quiz.score(attempt.mine), quiz.maxScore, percent, quiz.interpretationRes(percent),
                    attempt.finishedAt, maxOf(percent, results[quiz.id]?.bestPercent ?: 0), partnerAnswers = attempt.partner)
            } else current.outcome
            QuizzesUiState(
                results = results,
                partnerScores = partner,
                activeQuiz = quiz,
                questionIndex = attempt?.draft?.index ?: current.questionIndex,
                answers = attempt?.mine ?: attempt?.draft?.answers ?: current.answers,
                outcome = outcome,
                connected = book.access.connected,
                ready = true,
                saving = current.saving,
                failed = current.failed,
                waiting = attempt?.status == QuizStatus.WAITING,
                statuses = book.latest.mapValues { it.value.status },
                previousResults = book.lastCompleted.keys.filterTo(mutableSetOf()) {
                    book.latest[it]?.status != QuizStatus.COMPLETE
                }
            )
        }.stateIn(
            scope = viewModelScope,
            started = SharingStarted.WhileSubscribed(5_000),
            initialValue = QuizzesUiState()
        )

    fun start(quizId: String) = open(quizId, null)

    fun previous(quizId: String) {
        if (session.value.saving) return
        val book = books.value ?: return
        val start = book.lastCompleted[quizId]?.ownStart ?: return
        session.value = QuizSession(QuizCatalog.byId(quizId), access = book.access, startId = start)
    }

    private fun open(quizId: String, retry: QuizKey?) {
        val quiz = QuizCatalog.byId(quizId) ?: return
        val access = books.value?.access ?: return
        if (session.value.saving || !state.value.ready) return
        if (access.connected) {
            write {
                val attempt = paired.open(access, quiz, retry)
                val opened = QuizSession(quiz, access = access, startId = attempt.ownStart)
                books.filterNotNull().first { it.access != access || it.active(opened) != null }
                opened
            }
            return
        }
        session.value = QuizSession(
            quiz = quiz,
            access = access,
            questionIndex = 0,
            answers = List(quiz.questions.size) { UNSELECTED }
        )
    }

    fun selectOption(optionIndex: Int) {
        val current = editable() ?: return
        val index = current.questionIndex
        if (optionIndex < 0 || optionIndex >= (current.quiz?.questions?.getOrNull(index)?.options?.size ?: 0)) return
        val answers = current.answers.toMutableList()
        answers[index] = optionIndex
        update(current.copy(answers = answers))
    }

    fun back() {
        val current = editable() ?: return
        if (current.questionIndex == 0) {
            close()
            return
        }
        update(current.copy(questionIndex = current.questionIndex - 1))
    }

    fun next() {
        val current = editable() ?: return
        val quiz = current.quiz ?: return
        val answered = current.answers.getOrNull(current.questionIndex) ?: UNSELECTED
        if (answered == UNSELECTED) return
        if (current.questionIndex < quiz.questions.lastIndex) {
            update(current.copy(questionIndex = current.questionIndex + 1))
        } else if (current.startId != null) {
            update(current, finish = true)
        } else {
            finish(quiz, current.answers)
        }
    }

    fun retry() {
        val current = session.value
        val quiz = current.quiz ?: return
        val book = books.value ?: return
        if (current.access != book.access || state.value.outcome == null) return
        open(quiz.id, book.active(current)?.key)
    }

    fun close() {
        if (!session.value.saving) session.value = QuizSession()
    }

    private fun editable(): QuizSession? {
        val current = session.value
        val book = books.value ?: return null
        if (current.saving || current.outcome != null || current.access != book.access) return null
        if (!book.access.connected) return current
        val attempt = book.active(current) ?: return null
        if (attempt.mine != null) return null
        return current.copy(questionIndex = attempt.draft.index, answers = attempt.draft.answers)
    }

    private fun update(current: QuizSession, finish: Boolean = false) {
        if (current.startId == null) {
            session.value = current
            return
        }
        val attempt = books.value?.active(current) ?: return
        val draft = QuizDraft(current.questionIndex, current.answers)
        write {
            paired.save(checkNotNull(current.access), attempt, draft, finish)
            val book = books.filterNotNull().first {
                val saved = it.active(current)
                saved == null || if (finish) saved.mine != null else saved.draft == draft
            }
            val saved = book.active(current)
            if (finish && saved?.mine != null) {
                val quiz = checkNotNull(current.quiz)
                resultsStore.save(quiz.id, quiz.percent(saved.mine), saved.finishedAt)
            }
            current.copy(answers = emptyList(), questionIndex = 0, failed = false)
        }
    }

    private fun write(action: suspend () -> QuizSession) {
        val old = session.value
        if (old.saving) return
        session.value = old.copy(saving = true, failed = false)
        viewModelScope.launch {
            session.value = try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                old.copy(failed = true)
            }
        }
    }

    private fun finish(quiz: Quiz, answers: List<Int>) {
        val percent = quiz.percent(answers)
        val passedAt = currentTimeMillis()
        val previousBest = state.value.results[quiz.id]?.bestPercent ?: 0
        session.value = session.value.copy(
            outcome = QuizOutcome(
                quiz = quiz,
                score = quiz.score(answers),
                maxScore = quiz.maxScore,
                percent = percent,
                interpretationRes = quiz.interpretationRes(percent),
                passedAt = passedAt,
                bestPercent = maxOf(previousBest, percent),
                isNewRecord = previousBest > 0 && percent > previousBest
            )
        )
        viewModelScope.launch {
            resultsStore.save(quizId = quiz.id, percent = percent, passedAt = passedAt)
        }
    }

    private companion object {
        const val UNSELECTED = -1
    }
}
