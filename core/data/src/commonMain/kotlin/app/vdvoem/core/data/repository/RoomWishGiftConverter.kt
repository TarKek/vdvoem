package app.vdvoem.core.data.repository

import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.GiftEntity
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.WishEntity
import app.vdvoem.core.data.db.withTransaction
import app.vdvoem.core.domain.model.GiftStatus
import app.vdvoem.core.domain.model.WishStatus
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.repository.WishGiftConverter
import okio.Buffer
import okio.ByteString.Companion.decodeHex
import okio.ByteString.Companion.toByteString

class RoomWishGiftConverter(private val database: VdvoemDatabase) : WishGiftConverter {
    override suspend fun convert(wishId: String) {
        val changed = database.withTransaction {
            val wishes = database.wishDao()
            val gifts = database.giftDao()
            val current = wishes.activeWish(wishId) ?: return@withTransaction false
            if (current.status == WishStatus.DONE.name) return@withTransaction false
            val pairId = wishes.normalizeLocalPairId(current.pairId)
            val conversion = planConversion(
                current.copy(pairId = pairId),
                gifts.linkedGifts(wishId, pairId),
                currentTimeMillis()
            )
            conversion.gift?.let { gifts.upsert(it) }
            conversion.wish?.let { wishes.upsert(it) }
            conversion.gift != null || conversion.wish != null
        }
        if (changed) LocalChangeSignal.notifyLocalWrite()
    }
}

internal data class WishGiftChanges(val gift: GiftEntity? = null, val wish: WishEntity? = null)

internal fun planConversion(wish: WishEntity, linked: List<GiftEntity>, now: Long): WishGiftChanges {
    if (wish.deletedAt != null || wish.status == WishStatus.DONE.name) return WishGiftChanges()
    // Старые подарки со случайным UUID остаются на месте. Повтор после удаления
    // переиспользует общий UUID с версией новее tombstone на обоих устройствах.
    val timestamp = maxOf(now, wish.updatedAt + 1, (linked.maxOfOrNull { it.updatedAt } ?: 0L) + 1)
    val gift = if (linked.any { it.deletedAt == null }) null else GiftEntity(
        id = giftIdForWish(wish.id),
        pairId = wish.pairId,
        title = wish.title,
        note = "Из желаний",
        budget = wish.priceEstimate,
        status = GiftStatus.IDEA.name,
        updatedAt = timestamp,
        wishId = wish.id,
        surprise = wish.surprise,
        ownerDeviceId = wish.ownerDeviceId
    )
    val reserved = if (wish.status == WishStatus.RESERVED.name && gift == null) null else
        wish.copy(status = WishStatus.RESERVED.name, updatedAt = timestamp)
    return WishGiftChanges(gift, reserved)
}

/** UUIDv5 в пространстве URL. При подключении пары меняется pairId, но не id желания. */
internal fun giftIdForWish(wishId: String): String {
    val bytes = Buffer()
        .write("6ba7b8119dad11d180b400c04fd430c8".decodeHex())
        .writeUtf8("app.vdvoem/gift/$wishId")
        .sha1().toByteArray()
    bytes[6] = ((bytes[6].toInt() and 0x0f) or 0x50).toByte()
    bytes[8] = ((bytes[8].toInt() and 0x3f) or 0x80).toByte()
    val hex = bytes.toByteString(0, 16).hex()
    return "${hex.take(8)}-${hex.substring(8, 12)}-${hex.substring(12, 16)}-${hex.substring(16, 20)}-${hex.drop(20)}"
}
