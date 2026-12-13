package app.vdvoem.feature.quizzes.guess

import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairFeed
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private const val ROUND = "round"
private const val ANSWER = "answer"

@Serializable
private data class RoundPayload(val question: Int)

@Serializable
internal data class GuessAnswer(val answer: Int, val guess: Int) {
    fun isValid(): Boolean = answer in 0..3 && guess in 0..3
}

internal data class GuessResult(val mine: GuessAnswer, val partner: GuessAnswer) {
    val matched = mine.answer == partner.answer
    val iGuessed = mine.guess == partner.answer
    val partnerGuessed = partner.guess == mine.answer
}

internal data class GuessRound(
    val id: String,
    val question: Int,
    val startedByMe: Boolean,
    val updatedAt: Long,
    val mine: GuessAnswer?,
    val result: GuessResult?
) {
    val category get() = GuessCategory.entries.first { question in it.ids }
}

/** История и все три счётчика вычисляются из текущего снимка, без начисления очков при чтении. */
internal class GuessGame(val access: PreferenceAccess, rounds: List<GuessRound>) {
    val pending = rounds.filter { it.result == null }
        .sortedWith(compareBy({ it.mine != null }, { it.updatedAt }, { it.id }))
    val history = rounds.filter { it.result != null }
        .sortedWith(compareByDescending<GuessRound> { it.updatedAt }.thenBy { it.id })
    val matches = history.count { it.result?.matched == true }
    val myHits = history.count { it.result?.iGuessed == true }
    val partnerHits = history.count { it.result?.partnerGuessed == true }

    fun round(id: String?): GuessRound? =
        pending.firstOrNull { it.id == id } ?: history.firstOrNull { it.id == id }

    /** Сначала все новые вопросы выбранной темы, затем тот, в который дольше всего не играли. */
    fun nextQuestion(category: GuessCategory?): Int {
        val pool = category?.ids ?: guessQuestions.indices
        val played = history.mapTo(linkedSetOf()) { it.question }
        return pool.filterNot { it in played }.randomOrNull() ?: played.last { it in pool }
    }
}

private inline fun <reified T> PairEntry.decode(): T? = try {
    Json.decodeFromString<T>(payload)
} catch (_: IllegalArgumentException) {
    null
}

/** Обе стороны могут открыть раунд офлайн. Сохраняем все UUID и связываем ответы только по parentId. */
internal fun PairFeed.toGuessGame(): GuessGame {
    val me = access.ownerDeviceId
    val records = entries.filter { entry ->
        entry.shared && entry.id.isNotBlank() && entry.ownerDeviceId.isNotBlank() &&
            (entry.ownerDeviceId == me ||
                (access.connected && access.pairId.isNotBlank() && entry.pairId == access.pairId))
    }
    val answers = records.filter { it.kind == ANSWER && it.parentId.isNotEmpty() }
        .groupBy { it.parentId }
    val rounds = records.filter { it.kind == ROUND && it.parentId.isEmpty() }
        .distinctBy { it.id }
        .mapNotNull { round ->
            val question = round.decode<RoundPayload>()?.question ?: return@mapNotNull null
            if (question !in guessQuestions.indices) return@mapNotNull null
            val startedByMe = round.ownerDeviceId == me
            val replies = answers[round.id].orEmpty().sortedWith(compareBy({ it.updatedAt }, { it.id }))
            val ownEntry = replies.firstOrNull { it.ownerDeviceId == me }
            val mine = ownEntry?.decode<GuessAnswer>()?.takeIf { it.isValid() }
            // Даже при преждевременной доставке не раскрываем чужую догадку и факт ответа.
            val partnerEntry = if (mine == null) null else replies.firstOrNull {
                it.ownerDeviceId != me && (startedByMe || it.ownerDeviceId == round.ownerDeviceId)
            }
            val partner = partnerEntry?.decode<GuessAnswer>()?.takeIf { it.isValid() }
            val result = if (mine != null && partner != null) GuessResult(mine, partner) else null
            GuessRound(
                id = round.id,
                question = question,
                startedByMe = startedByMe,
                updatedAt = if (result == null) round.updatedAt else maxOf(
                    round.updatedAt, ownEntry?.updatedAt ?: 0L, partnerEntry?.updatedAt ?: 0L
                ),
                mine = mine,
                result = result
            )
        }
    return GuessGame(access, rounds)
}

internal class GuessRepository(private val entries: PairEntryRepository) {
    private val writes = Mutex()

    fun observe(): Flow<GuessGame> = entries.observe(ROUND, ANSWER).map { it.toGuessGame() }

    suspend fun start(access: PreferenceAccess, category: GuessCategory?): String? = writes.withLock {
        val game = observe().first()
        if (game.access != access) return@withLock null
        // За время выбора темы партнёр мог уже начать игру.
        game.pending.firstOrNull()?.let { return@withLock it.id }
        val id = randomUuid()
        val saved = entries.save(
            kind = ROUND,
            id = id,
            payload = Json.encodeToString(RoundPayload(game.nextQuestion(category))),
            shared = true,
            access = access
        )
        id.takeIf { saved }
    }

    suspend fun submit(access: PreferenceAccess, roundId: String, choice: GuessAnswer): Boolean = writes.withLock {
        if (!choice.isValid()) return@withLock false
        val game = observe().first()
        if (game.access != access || game.pending.none { it.id == roundId && it.mine == null }) {
            return@withLock false
        }
        entries.save(
            kind = ANSWER,
            id = randomUuid(),
            payload = Json.encodeToString(choice),
            shared = true,
            access = access,
            parentId = roundId
        )
    }
}
