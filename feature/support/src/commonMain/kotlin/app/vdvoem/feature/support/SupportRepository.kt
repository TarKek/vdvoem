package app.vdvoem.feature.support

import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable
internal enum class SupportField {
    SAD, ANGRY, TIRED, WORRIED, ANXIOUS, ALONE, CALM, WORDS, AVOID, WISHES
}

@Serializable
internal data class Situation(val id: String, val title: String, val answer: String)

@Serializable
internal data class SupportGuide(
    val answers: Map<SupportField, String> = emptyMap(),
    val situations: List<Situation> = emptyList()
) {
    val isEmpty get() = answers.isEmpty() && situations.isEmpty()

    fun edit(draft: SupportDraft): SupportGuide {
        val answer = draft.answer.trim()
        draft.field?.let { field ->
            return copy(answers = if (answer.isEmpty()) answers - field else answers + (field to answer))
        }
        if (answer.isEmpty()) return copy(situations = situations.filterNot { it.id == draft.id })
        val item = Situation(draft.id, draft.title.trim(), answer)
        require(item.title.isNotEmpty())
        val updated = situations.toMutableList()
        val index = updated.indexOfFirst { it.id == item.id }
        if (index < 0) updated.add(item) else updated[index] = item
        return copy(situations = updated)
    }
}

internal data class SupportDraft(
    val field: SupportField? = null,
    val id: String = field?.name ?: randomUuid(),
    val title: String = "",
    val answer: String = ""
) {
    val canSave get() = answer.isNotBlank() && (this.field != null || title.isNotBlank())
}

internal data class SupportCards(
    val access: PreferenceAccess,
    val own: PairEntry? = null,
    val guide: SupportGuide = SupportGuide(),
    // Для чтения достаточно ответов, идентификатор чужой записи редактору не передаём.
    val partner: SupportGuide? = null
) {
    val isLegacyPrivate get() = own?.shared == false
}

private const val KIND = "support"
// Лимит JSON-объекта в PairEntryRepository для обычных записей, включая UTF-8 и экранирование.
private const val MAX_PAYLOAD_BYTES = 128_000
private val json = Json { ignoreUnknownKeys = true }
internal class GuideTooLong : IllegalArgumentException()

private fun PairEntry.decode(): SupportGuide? = try {
    val guide = json.decodeFromString<SupportGuide>(payload)
    guide.takeIf {
        !it.isEmpty && it.answers.values.none(String::isBlank) &&
            it.situations.all { s -> s.id.isNotBlank() && s.title.isNotBlank() && s.answer.isNotBlank() } &&
            it.situations.distinctBy(Situation::id).size == it.situations.size
    }
} catch (_: IllegalArgumentException) {
    null
}

class SupportRepository(private val entries: PairEntryRepository) {
    internal fun observe(): Flow<SupportCards> = entries.observe(KIND).map { feed ->
        val access = feed.access
        require(access.ownerDeviceId.isNotBlank())
        val rows = feed.entries.filter { it.kind == KIND && it.parentId.isEmpty() }
        val own = rows.filter { it.ownerDeviceId == access.ownerDeviceId }.maxByOrNull { it.updatedAt }
        val partner = if (access.connected && access.pairId.isNotBlank()) {
            rows.filter {
                it.shared && it.pairId == access.pairId && it.ownerDeviceId.isNotBlank() &&
                    it.ownerDeviceId != access.ownerDeviceId
            }.maxByOrNull { it.updatedAt }?.decode()
        } else null
        // Не подменяем нечитаемый оригинал пустой памяткой при обновлении формата.
        SupportCards(access, own, if (own == null) SupportGuide() else checkNotNull(own.decode()), partner)
    }.distinctUntilChanged()

    internal suspend fun save(cards: SupportCards, guide: SupportGuide): Boolean =
        persist(cards, guide, shared = true)

    // Удаление ответа не означает согласия показать остальные ответы новой паре.
    internal suspend fun removeAnswer(cards: SupportCards, draft: SupportDraft): Boolean {
        val own = cards.own ?: return false
        val remaining = cards.guide.edit(draft.copy(answer = ""))
        if (remaining == cards.guide) return false
        return persist(cards, remaining, shared = own.shared)
    }

    private suspend fun persist(cards: SupportCards, guide: SupportGuide, shared: Boolean): Boolean {
        val own = cards.own
        if (cards.access.ownerDeviceId.isBlank()) return false
        if (own != null && (own.ownerDeviceId != cards.access.ownerDeviceId || own.kind != KIND || own.parentId.isNotEmpty())) return false
        if (guide.isEmpty) return own != null && entries.remove(own.id, cards.access)
        // При сохранении без правок оставляем и поля более новой версии.
        val payload = if (own != null && guide == cards.guide) own.payload else json.encodeToString(guide)
        if (payload.encodeToByteArray().size > MAX_PAYLOAD_BYTES) throw GuideTooLong()
        return entries.save(KIND, own?.id ?: randomUuid(), payload, shared, cards.access)
    }
}
