package app.vdvoem.di

import app.vdvoem.core.domain.module.ModuleRegistry
import app.vdvoem.core.data.di.dataModule
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.sync.di.syncModule
import app.vdvoem.feature.calendar.CalendarModule
import app.vdvoem.feature.calendar.calendarFeatureModule
import app.vdvoem.feature.gifts.giftsFeatureModule
import app.vdvoem.feature.quizzes.QuizzesModule
import app.vdvoem.feature.quizzes.quizzesFeatureModule
import app.vdvoem.feature.settings.SettingsModule
import app.vdvoem.feature.settings.settingsFeatureModule
import app.vdvoem.feature.store.StoreModule
import app.vdvoem.feature.store.storeFeatureModule
import app.vdvoem.feature.timetable.TimetableModule
import app.vdvoem.feature.timetable.timetableFeatureModule
import app.vdvoem.feature.cycle.CycleModule
import app.vdvoem.feature.cycle.cycleFeatureModule
import app.vdvoem.feature.dates.DatesModule
import app.vdvoem.feature.support.SupportModule
import app.vdvoem.feature.mood.MoodModule
import app.vdvoem.feature.mood.MoodRepository
import app.vdvoem.feature.mood.MoodViewModel
import app.vdvoem.feature.support.SupportRepository
import app.vdvoem.feature.support.SupportViewModel
import app.vdvoem.feature.dates.datesFeatureModule
import app.vdvoem.feature.voice.VoiceModule
import app.vdvoem.feature.voice.voiceFeatureModule
import app.vdvoem.feature.wishes.wishesFeatureModule
import app.vdvoem.feature.notes.notesFeatureModule
import app.vdvoem.feature.tasks.tasksFeatureModule
import app.vdvoem.data.HomePreferences
import app.vdvoem.ui.ModulesViewModel
import app.vdvoem.ui.dashboard.DashboardViewModel
import app.vdvoem.ui.presents.PresentsModule
import app.vdvoem.ui.presents.PresentsTabController
import app.vdvoem.ui.presents.PreferencesViewModel
import app.vdvoem.ui.productivity.ProductivityModule
import app.vdvoem.ui.pair.ConnectPairViewModel
import app.vdvoem.ui.sync.BackupViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

/**
 * Полный общий граф приложения. Платформенный host регистрирует только
 * [PlatformContext] и платформенные реализации контрактов, после чего подключает
 * этот модуль одинаково на Android и iOS.
 */
val appKoinModule = module {
    single { app.vdvoem.widget.WidgetLaunches() }
    includes(
        dataModule,
        syncModule,
        calendarFeatureModule,
        wishesFeatureModule,
        giftsFeatureModule,
        settingsFeatureModule,
        quizzesFeatureModule,
        timetableFeatureModule,
        notesFeatureModule,
        cycleFeatureModule,
        datesFeatureModule,
        voiceFeatureModule,
        tasksFeatureModule,
        storeFeatureModule
    )
    single { PresentsModule() }
    single { SupportModule() }
    single { MoodModule() }
    single { MoodRepository(get()) }
    viewModel { MoodViewModel(get()) }
    single { SupportRepository(get()) }
    viewModel { SupportViewModel(get()) }
    viewModel { app.vdvoem.feature.support.NeedViewModel(get()) }
    single { PresentsTabController() }
    viewModel { PreferencesViewModel(repository = get(), savedStateHandle = get()) }
    single { ProductivityModule() }
    single {
        ModuleRegistry(
            modules = listOf(
                get<CalendarModule>(),
                get<PresentsModule>(),
                get<SettingsModule>(),
                get<QuizzesModule>(),
                get<TimetableModule>(),
                get<ProductivityModule>(),
                get<CycleModule>(),
                get<DatesModule>(),
                get<SupportModule>(),
                get<MoodModule>(),
                get<VoiceModule>(),
                get<StoreModule>()
            ) + getAll<app.vdvoem.core.domain.module.AppModule>()
        )
    }
    viewModel { ModulesViewModel(registry = get(), repository = get()) }
    viewModel {
        DashboardViewModel(
            pairRepository = get(),
            calendarRepository = get(),
            wishRepository = get(),
            giftRepository = get(),
            pokeRepository = get(),
            cycleRepository = get(),
            lessonRepository = get(),
            taskRepository = get(),
            notesRepository = get(),
            reminderLeadSettings = get(),
            deviceIdentity = get()
        )
    }
    single { HomePreferences(context = get<PlatformContext>()) }
    viewModel { ConnectPairViewModel(controller = get(), pairRepository = get()) }
    viewModel {
        BackupViewModel(
            pairRepository = get(),
            calendarRepository = get(),
            wishRepository = get(),
            giftRepository = get(),
            pokeRepository = get(),
            quizScoreRepository = get(),
            lessonRepository = get(),
            taskRepository = get(),
            cycleRepository = get(),
            deviceIdentity = get(),
            database = get()
        )
    }
}
