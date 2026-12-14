package app.vdvoem.core.data.repository

import app.vdvoem.core.data.db.PairEntryEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PreferenceAccess
import kotlinx.coroutines.flow.first

/** Все вызовы выполняются в общей транзакции копии вместе с профилем и остальными таблицами. */
class RoomBackupEntries(database: VdvoemDatabase) {
    private val dao = database.pairEntryDao()

    suspend fun active(kinds: Set<String>) = dao.observe(kinds.toList()).first()

    /** find включает удаления и отложенные при выходе правки. Для каждого родителя читаем детей один раз. */
    suspend fun related(incoming: List<PairEntry>, target: String): Map<String, PairEntryEntity>? {
        val rows = mutableMapOf<String, PairEntryEntity>()
        val parents = incoming.mapNotNullTo(mutableSetOf()) { it.parentId.takeIf(String::isNotEmpty) }
        for (id in parents + incoming.map { it.id }) {
            val row = dao.find(id) ?: continue
            if (row.pairId != target) return null
            rows[id] = row
        }
        for (id in parents) dao.children(id).filter { it.pairId == target }.associateByTo(rows) { it.id }
        if (incoming.any { it.kind == "quizStart" }) {
            active(setOf("quizStart")).filter { it.pairId == target }.associateByTo(rows) { it.id }
        }
        return rows
    }

    suspend fun apply(entries: List<PairEntryEntity>, target: String, access: PreferenceAccess) {
        for (row in entries) {
            check(row.pairId == target && (!row.attached || access.connected && access.pairId == target))
            check(!row.pending || row.attached && row.shared && row.ownerDeviceId == access.ownerDeviceId)
            if (row.kind == "quizSheet") {
                dao.children(row.parentId).filter { it.kind == "quizDraft" }.forEach {
                    check(it.pairId == target && it.ownerDeviceId == access.ownerDeviceId)
                }
                dao.clearDraft(row.parentId)
            }
            dao.put(row)
        }
    }
}
