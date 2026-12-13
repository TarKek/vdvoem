package app.vdvoem.core.domain.repository

import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import kotlinx.coroutines.flow.Flow

/** [pairId] — только действующая серверная пара; без подключения он пустой. */
data class PreferenceAccess(
    val ownerDeviceId: String,
    val pairId: String = "",
    val connected: Boolean = false
)

/** Реализацию предоставляет sync; data не зависит от настроек или классов sync. */
interface PreferenceSession {
    val state: Flow<PreferenceAccess>
    suspend fun current(): PreferenceAccess
}

data class PreferenceCards(
    val own: PartnerPreferences? = null,
    val partner: PartnerPreferences? = null,
    val access: PreferenceAccess
)

interface PartnerPreferencesRepository {
    /** Своя карточка текущей установки и карточка партнёра только действующей пары. */
    fun observe(): Flow<PreferenceCards>

    /** Устаревший редактор другой установки отклоняется; автора задаёт только сессия. */
    suspend fun saveOwn(fields: PreferenceFields, expectedOwnerDeviceId: String): PartnerPreferences

    /** Включает tombstones, но сохраняет те же ограничения доступа, что и [observe]. */
    fun observeAllIncludingDeleted(): Flow<List<PartnerPreferences>>

    /** Снимок устаревшей сессии игнорируется; поля победителя LWW заменяются целиком. */
    suspend fun mergeRemote(items: List<PartnerPreferences>, access: PreferenceAccess)

    /** Вызывать после очистки credentials: физически удаляет чужой кэш, сохраняет свой черновик. */
    suspend fun detachPartner()

    /** Вызывать после сохранения credentials, до первого pull/push новой пары. */
    suspend fun attachOwn(pairId: String)
}
