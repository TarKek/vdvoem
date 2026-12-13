package app.vdvoem.core.data.di

import app.vdvoem.core.data.db.VdvoemDatabase
import app.vdvoem.core.data.db.createDatabase
import app.vdvoem.core.data.repository.RoomCalendarRepository
import app.vdvoem.core.data.repository.RoomCycleRepository
import app.vdvoem.core.data.repository.RoomDiaryRepository
import app.vdvoem.core.data.repository.RoomDiaryReminderRepository
import app.vdvoem.core.data.repository.RoomGiftRepository
import app.vdvoem.core.data.repository.RoomPairRepository
import app.vdvoem.core.data.repository.RoomPartnerPreferencesRepository
import app.vdvoem.core.data.repository.RoomPairEntryRepository
import app.vdvoem.core.domain.repository.PairEntryRepository
import app.vdvoem.core.domain.repository.PairEntryExchange
import app.vdvoem.core.data.repository.RoomPokeRepository
import app.vdvoem.core.data.repository.RoomQuizScoreRepository
import app.vdvoem.core.data.repository.RoomLessonRepository
import app.vdvoem.core.data.repository.RoomTaskRepository
import app.vdvoem.core.data.repository.RoomWishGiftConverter
import app.vdvoem.core.data.repository.RoomWishRepository
import app.vdvoem.core.data.settings.DataStoreAppSettingsRepository
import app.vdvoem.core.data.settings.DataStoreModuleSettingsRepository
import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.domain.module.ModuleRegistry
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.DiaryRepository
import app.vdvoem.core.domain.repository.DiaryReminderRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.LessonRepository
import app.vdvoem.core.domain.repository.ModuleSettingsRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.PartnerPreferencesRepository
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.repository.QuizScoreRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.WishGiftConverter
import app.vdvoem.core.domain.repository.WishRepository
import app.vdvoem.core.domain.settings.AppSettingsRepository
import org.koin.dsl.module

val dataModule = module {
    single<ModuleSettingsRepository> {
        DataStoreModuleSettingsRepository(
            context = get<PlatformContext>(),
            defaultEnabledIds = get<ModuleRegistry>().defaultEnabledIds
        )
    }

    single { createDatabase(get<PlatformContext>()) }
    single { get<VdvoemDatabase>().pairDao() }
    single { get<VdvoemDatabase>().eventDao() }
    single { get<VdvoemDatabase>().wishDao() }
    single { get<VdvoemDatabase>().giftDao() }
    single { get<VdvoemDatabase>().pokeDao() }
    single { get<VdvoemDatabase>().quizScoreDao() }
    single { get<VdvoemDatabase>().lessonDao() }
    single { get<VdvoemDatabase>().taskDao() }
    single { get<VdvoemDatabase>().cycleDayDao() }
    single { get<VdvoemDatabase>().cyclePeriodDao() }
    single { get<VdvoemDatabase>().cycleSettingsDao() }
    single { get<VdvoemDatabase>().cycleForecastSettingsDao() }
    single { get<VdvoemDatabase>().diaryDao() }
    single { get<VdvoemDatabase>().diaryReminderDao() }
    single { get<VdvoemDatabase>().partnerPreferencesDao() }

    single<PairRepository> { RoomPairRepository(get()) }
    single<PartnerPreferencesRepository> { RoomPartnerPreferencesRepository(get<VdvoemDatabase>(), get()) }
    single { RoomPairEntryRepository(get(), get()) }
    single<PairEntryRepository> { get<RoomPairEntryRepository>() }
    single<PairEntryExchange> { get<RoomPairEntryRepository>() }
    single<CalendarRepository> { RoomCalendarRepository(get()) }
    single<WishRepository> { RoomWishRepository(get()) }
    single<GiftRepository> { RoomGiftRepository(get()) }
    single<WishGiftConverter> { RoomWishGiftConverter(get(), get(), get(), get()) }
    single<PokeRepository> { RoomPokeRepository(get()) }
    single<QuizScoreRepository> { RoomQuizScoreRepository(get()) }
    single<LessonRepository> { RoomLessonRepository(get()) }
    single<TaskRepository> { RoomTaskRepository(get()) }
    single<CycleRepository> { RoomCycleRepository(get(), get(), get(), get()) }
    single<DiaryRepository> { RoomDiaryRepository(get()) }
    single<DiaryReminderRepository> { RoomDiaryReminderRepository(get()) }
    single<AppSettingsRepository> { DataStoreAppSettingsRepository(get()) }
}
