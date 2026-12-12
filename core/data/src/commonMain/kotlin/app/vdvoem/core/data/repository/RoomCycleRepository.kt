package app.vdvoem.core.data.repository

import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.data.db.CycleDayDao
import app.vdvoem.core.data.db.CycleDayEntity
import app.vdvoem.core.data.db.CycleForecastSettingsDao
import app.vdvoem.core.data.db.CycleForecastSettingsEntity
import app.vdvoem.core.data.db.CyclePeriodDao
import app.vdvoem.core.data.db.CyclePeriodEntity
import app.vdvoem.core.data.db.CycleSettingsDao
import app.vdvoem.core.data.db.CycleSettingsEntity
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CyclePeriod
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.Flow as FlowIntensity
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.time.Dates
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.datetime.LocalDate

class RoomCycleRepository(
    private val dayDao: CycleDayDao,
    private val settingsDao: CycleSettingsDao,
    private val periodDao: CyclePeriodDao,
    private val forecastSettingsDao: CycleForecastSettingsDao
) : CycleRepository {

    private val periodWriteMutex = Mutex()

    override fun observeDays(): Flow<List<CycleDay>> =
        dayDao.observeAll().map { days -> days.map { it.toDomain() } }

    override fun observeDaysIncludingDeleted(): Flow<List<CycleDay>> =
        dayDao.observeAllIncludingDeleted().map { days -> days.map { it.toDomain() } }

    override fun observePeriods(): Flow<List<CyclePeriod>> =
        periodDao.observePeriods().map { periods -> periods.map { it.toDomain() } }

    override fun observeSettings(): Flow<CycleSettings?> =
        settingsDao.observe().map { settings -> settings?.toDomain() }

    override fun observeForecastSettings(): Flow<CycleSettings?> = combine(
        forecastSettingsDao.observeForecastSettings(),
        settingsDao.observe()
    ) { local, legacy -> local?.toDomain() ?: legacy?.toDomain() }

    override fun observeSettingsIncludingDeleted(): Flow<List<CycleSettings>> =
        settingsDao.observeAllIncludingDeleted().map { list -> list.map { it.toDomain() } }

    override suspend fun saveDay(day: CycleDay) {
        val normalized = day.copy(dateMillis = Dates.startOfDay(Dates.toLocalDate(day.dateMillis)))
        dayDao.upsertLocal(normalized.toEntity())
        LocalChangeSignal.notifyLocalWrite()
    }

    override suspend fun savePeriod(period: CyclePeriod) {
        periodWriteMutex.withLock {
            periodDao.saveLocalPeriod(period.toEntity(), Dates.today().epochDayInt())
        }
    }

    override suspend fun saveSettings(settings: CycleSettings) {
        settingsDao.upsertLocal(settings.toEntity())
        LocalChangeSignal.notifyLocalWrite()
    }

    override suspend fun saveForecastSettings(settings: CycleSettings) {
        forecastSettingsDao.saveLocalForecastSettings(settings.toForecastEntity())
    }
}

private fun CyclePeriodEntity.toDomain() = CyclePeriod(
    id = id,
    pairId = pairId,
    start = LocalDate.fromEpochDays(startEpochDay),
    endInclusive = endEpochDay?.let { LocalDate.fromEpochDays(it) },
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun CyclePeriod.toEntity() = CyclePeriodEntity(
    id = id,
    pairId = pairId,
    startEpochDay = start.epochDayInt(),
    endEpochDay = endInclusive?.epochDayInt(),
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun LocalDate.epochDayInt(): Int {
    val day = toEpochDays()
    require(day in Int.MIN_VALUE.toLong()..Int.MAX_VALUE.toLong()) { "Date is outside the supported storage range" }
    return day.toInt()
}

private fun CycleDayEntity.toDomain() = CycleDay(
    id = id,
    pairId = pairId,
    dateMillis = dateMillis,
    period = period,
    flow = runCatching { FlowIntensity.valueOf(flow) }.getOrDefault(FlowIntensity.NONE),
    symptoms = symptoms,
    mood = mood,
    weight = weight,
    note = note,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun CycleDay.toEntity() = CycleDayEntity(
    id = id,
    pairId = pairId,
    dateMillis = dateMillis,
    period = period,
    flow = flow.name,
    symptoms = symptoms,
    mood = mood,
    weight = weight,
    note = note,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun CycleSettingsEntity.toDomain() = CycleSettings(
    id = id,
    pairId = pairId,
    cycleLength = cycleLength,
    periodLength = periodLength,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun CycleSettings.toEntity() = CycleSettingsEntity(
    id = id,
    pairId = pairId,
    cycleLength = cycleLength,
    periodLength = periodLength,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun CycleForecastSettingsEntity.toDomain() = CycleSettings(
    id = id,
    pairId = pairId,
    cycleLength = cycleLength,
    periodLength = periodLength,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)

private fun CycleSettings.toForecastEntity() = CycleForecastSettingsEntity(
    id = id,
    pairId = pairId,
    cycleLength = cycleLength,
    periodLength = periodLength,
    updatedAt = updatedAt,
    deletedAt = deletedAt
)
