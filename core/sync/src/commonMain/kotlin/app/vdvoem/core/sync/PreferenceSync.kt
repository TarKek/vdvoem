package app.vdvoem.core.sync

import app.vdvoem.core.domain.model.PartnerPreferences
import app.vdvoem.core.domain.model.PreferenceFields
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.repository.PreferenceSession
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.filter

/** Автор определяется сохранённой идентичностью установки, пара — действующими credentials. */
class SyncPreferenceSession(private val store: SyncSettingsStore) : PreferenceSession {
    override val state: Flow<PreferenceAccess> = store.settings
        .onStart { store.deviceId() }
        .filter { it.localDeviceId.isNotBlank() }
        .map { it.preferenceAccess() }

    override suspend fun current(): PreferenceAccess {
        store.deviceId()
        return store.current().preferenceAccess()
    }
}

internal fun SyncSettings.preferenceAccess() = PreferenceAccess(
    ownerDeviceId = localDeviceId,
    pairId = pairId.takeIf { isConfigured }.orEmpty(),
    connected = isConfigured && pairId.isNotBlank()
)

internal fun PartnerPreferences.toPreferenceDto() = PartnerPreferencesDto(
    id = id, pairId = pairId, ownerDeviceId = ownerDeviceId,
    sizes = fields.clothingSize, shoeSize = fields.shoeSize,
    treats = fields.treats, flowers = fields.flowers, fragrances = fields.fragrances,
    dislikedTreats = fields.dislikedTreats, dislikedFlowers = fields.dislikedFlowers,
    dislikedFragrances = fields.dislikedFragrances,
    extra = fields.extra,
    avoid = fields.avoid, note = fields.note,
    updatedAt = updatedAt, deletedAt = deletedAt, version = version
)

internal val PartnerPreferencesDto.hasAllPreferenceFields: Boolean
    get() = shoeSize != null && dislikedTreats != null && dislikedFlowers != null && dislikedFragrances != null && extra != null

/** При rejoin допустим прежний UUID. Поля v15, владелец и метаданные версии должны совпадать. */
internal fun PartnerPreferencesDto.sameLegacyRevisionAs(other: PartnerPreferencesDto): Boolean = copy(
    id = other.id, shoeSize = other.shoeSize,
    dislikedTreats = other.dislikedTreats, dislikedFlowers = other.dislikedFlowers,
    dislikedFragrances = other.dislikedFragrances, extra = other.extra
) == other

internal fun PartnerPreferencesDto.toPreferenceDomain(cached: PreferenceFields? = null) = PartnerPreferences(
    id = id, pairId = pairId, ownerDeviceId = ownerDeviceId,
    fields = PreferenceFields(
        clothingSize = sizes, shoeSize = shoeSize ?: cached?.shoeSize.orEmpty(),
        dislikedTreats = dislikedTreats ?: cached?.dislikedTreats.orEmpty(),
        dislikedFlowers = dislikedFlowers ?: cached?.dislikedFlowers.orEmpty(),
        dislikedFragrances = dislikedFragrances ?: cached?.dislikedFragrances.orEmpty(),
        extra = extra ?: cached?.extra.orEmpty(),
        treats = treats, flowers = flowers, fragrances = fragrances, avoid = avoid, note = note
    ),
    updatedAt = updatedAt, deletedAt = deletedAt, version = version
)
