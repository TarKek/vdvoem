package app.vdvoem.core.domain.repository

import kotlinx.coroutines.flow.Flow
import kotlinx.serialization.Serializable

data class PairEntry(
    val id: String,
    val kind: String,
    val payload: String,
    val ownerDeviceId: String,
    val pairId: String,
    val shared: Boolean,
    val updatedAt: Long,
    val version: Long,
    val parentId: String = ""
)

data class PairFeed(val access: PreferenceAccess, val entries: List<PairEntry>)

interface PairEntryRepository {
    fun observe(vararg kinds: String): Flow<PairFeed>
    suspend fun save(
        kind: String, id: String, payload: String, shared: Boolean, access: PreferenceAccess, parentId: String = ""
    ): Boolean
    suspend fun remove(id: String, access: PreferenceAccess): Boolean
}

/** Только опубликованное состояние. При отзыве доступа payload всегда пустой. */
@Serializable
data class PublishedEntry(
    val id: String,
    val kind: String,
    val payload: String,
    val ownerDeviceId: String,
    val pairId: String,
    val updatedAt: Long,
    val version: Long,
    val parentId: String = "",
    val deletedAt: Long? = null
)

data class EntryMerge(
    val applied: Int,
    val newQuizStarts: List<PublishedEntry>,
    val changedNeeds: List<PublishedEntry> = emptyList()
)

interface PairEntryExchange {
    suspend fun pending(access: PreferenceAccess): List<PublishedEntry>
    suspend fun merge(entries: List<PublishedEntry>, access: PreferenceAccess): EntryMerge
    suspend fun detach()
    fun pendingCount(): Flow<Int>
}
