package app.vdvoem.core.sync

import app.vdvoem.core.data.platform.PlatformContext
import io.ktor.client.engine.HttpClientEngine

/** HTTP engine is the only transport detail visible to common sync code. */
expect fun createHttpEngine(): HttpClientEngine

/** Secure storage for credentials; implementations never persist tokens in DataStore. */
expect fun createTokenVault(context: PlatformContext): TokenVault

/** Scheduling is platform policy; common controller only knows this narrow contract. */
interface SyncScheduling {
    fun schedulePeriodic()
    fun cancelPeriodic()
    fun syncNow()
}

/** Platform entry point for WorkManager/iOS foreground-resume scheduling. */
expect fun createSyncScheduling(
    context: PlatformContext,
    engine: SyncEngine
): SyncScheduling
