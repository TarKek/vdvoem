package app.vdvoem.core.sync

/**
 * Persistent outbox rule shared by Android and iOS.
 * Room owns the latest local row; DataStore owns the acknowledged version.
 */
internal fun isPendingVersion(
    acknowledged: Map<String, Long>,
    pairId: String,
    type: String,
    id: String,
    updatedAt: Long
): Boolean = acknowledged[syncAckKey(pairId, type, id)] != updatedAt
