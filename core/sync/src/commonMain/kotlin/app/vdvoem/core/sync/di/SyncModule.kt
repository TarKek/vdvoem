package app.vdvoem.core.sync.di

import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.repository.PreferenceSession
import app.vdvoem.core.sync.SyncPreferenceSession
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.withTransaction
import app.vdvoem.core.sync.IncomingPokeHandler
import app.vdvoem.core.sync.PendingChanges
import app.vdvoem.core.sync.RealtimeSync
import app.vdvoem.core.sync.SyncApi
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncDeviceIdentity
import app.vdvoem.core.sync.SyncEngine
import app.vdvoem.core.sync.SyncScheduling
import app.vdvoem.core.sync.SyncSettingsStore
import app.vdvoem.core.sync.SyncStatusHolder
import app.vdvoem.core.sync.createSyncScheduling
import app.vdvoem.core.sync.createTokenVault
import org.koin.core.module.Module
import org.koin.dsl.module

/**
 * DI-модуль синхронизации. Подключается в `app` рядом с `dataModule`:
 * `modules(dataModule, syncModule, ...)`.
 *
 * Worker берёт зависимости через KoinComponent, поэтому `workerFactory` настраивать не нужно.
 */
val syncModule: Module = module {

    single {
        val context = get<PlatformContext>()
        SyncSettingsStore(context, createTokenVault(context))
    }

    single<DeviceIdentity> { SyncDeviceIdentity(settingsStore = get()) }
    single<PreferenceSession> { SyncPreferenceSession(get()) }

    single { SyncApi(settings = get()) }

    single { SyncStatusHolder() }

    single {
        val database = get<VdvoemDatabase>()
        SyncEngine(
            transaction = { block -> database.withTransaction(block) },
            settingsStore = get(),
            api = get(),
            pairRepository = get(),
            calendarRepository = get(),
            wishRepository = get(),
            giftRepository = get(),
            pokeRepository = get(),
            quizScoreRepository = get(),
            lessonRepository = get(),
            taskRepository = get(),
            cycleRepository = get(),
            diaryRepository = get(),
            diaryReminderRepository = get(),
            statusHolder = get(),
            pokeReceiver = { pokes -> get<IncomingPokeHandler>().onIncoming(pokes) },
            quizReceiver = get(),
            preferencesRepository = get(),
            entries = get()
        )
    }

    single<SyncScheduling> { createSyncScheduling(get(), get()) }

    // «Не отправлено N»: считается по lastPushedAt теми же репозиториями, что у движка.
    single {
        PendingChanges(
            settingsStore = get(),
            pairRepository = get(),
            calendarRepository = get(),
            wishRepository = get(),
            giftRepository = get(),
            pokeRepository = get(),
            quizScoreRepository = get(),
            lessonRepository = get(),
            taskRepository = get(),
            cycleRepository = get(),
            diaryRepository = get(),
            diaryReminderRepository = get(),
            statusHolder = get(),
            preferencesRepository = get(),
            entries = get()
        )
    }

    single {
        SyncController(
            settingsStore = get(),
            api = get(),
            engine = get(),
            scheduler = get(),
            statusHolder = get(),
            pendingChanges = get()
        )
    }

    // «Живой» опрос, пока приложение на экране: активити дёргает start()/stop().
    single { RealtimeSync(controller = get()) }
}
