@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.widget

import app.vdvoem.core.domain.cycle.buildForecast
import app.vdvoem.core.domain.device.DeviceIdentity
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.CycleDay
import app.vdvoem.core.domain.model.CycleSettings
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.birthdays
import app.vdvoem.core.domain.model.upcomingDate
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.CycleRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.repository.WishRepository
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.domain.settings.AppSettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.datetime.LocalDate
import org.koin.mp.KoinPlatform
import platform.Foundation.NSNotificationCenter
import platform.Foundation.NSFileManager
import platform.Foundation.NSUserDefaults

private const val WIDGET_APP_GROUP = "group.app.vdvoem.shared"
private const val WIDGET_SNAPSHOT_KEY = "vdvoem.widget.snapshot.v1"
/** Notification consumed by the iOS host to call WidgetCenter.reloadAllTimelines(). */
const val IOS_WIDGET_SNAPSHOT_DID_CHANGE = "app.vdvoem.widget.snapshotDidChange"
private val widgetJson = Json {
    encodeDefaults = true
    explicitNulls = true
}

/**
 * Collects the same repository streams as the app and publishes one App Group snapshot.
 *
 * Repositories are supplied by Koin, not recreated here. The collector is intentionally
 * process-scoped and starts after the iOS host has initialized Koin. The WidgetKit
 * extension does not run this collector: it reads the last snapshot from App Group.
 */
class IosWidgetRefresher(
    private val calendarRepository: CalendarRepository,
    private val cycleRepository: CycleRepository,
    private val pairRepository: PairRepository,
    private val wishRepository: WishRepository,
    private val deviceIdentity: DeviceIdentity,
    private val appSettingsRepository: AppSettingsRepository
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var collectionJob: Job? = null

    /** Idempotently begin collecting local-first repository updates. */
    fun start() {
        if (collectionJob?.isActive == true) return

        val job = scope.launch {
            val deviceId = runCatching { deviceIdentity.deviceId() }.getOrDefault("")
            val repositories = combine(
                calendarRepository.observeEvents(),
                cycleRepository.observeDays(),
                cycleRepository.observeSettings(),
                wishRepository.observeWishes(),
                pairRepository.observe()
            ) { events, cycleDays, cycleSettings, wishes, pair ->
                SnapshotInput(events, cycleDays, cycleSettings, wishes, pair)
            }
            // Appearance/settings changes also refresh the persisted snapshot and
            // wake the host's WidgetCenter reload path, even though no appearance
            // value is copied into the privacy-minimal widget payload.
            combine(repositories, appSettingsRepository.settings) { input, _ -> input }
                .collect { input ->
                    writeSnapshot(buildSnapshot(input, deviceId))
                }
        }
        collectionJob = job
    }

    /** Stop collection when the host tears down the shared app process. */
    fun stop() {
        collectionJob?.cancel()
        collectionJob = null
    }

    private fun writeSnapshot(snapshot: WidgetSnapshot) {
        // Never fall back to standard defaults: widgets must not silently read a
        // container with a different privacy boundary when the App Group is misconfigured.
        if (NSFileManager.defaultManager
                .containerURLForSecurityApplicationGroupIdentifier(WIDGET_APP_GROUP) == null
        ) return
        val defaults = NSUserDefaults(suiteName = WIDGET_APP_GROUP) ?: return
        defaults.setObject(widgetJson.encodeToString(snapshot), forKey = WIDGET_SNAPSHOT_KEY)
        NSNotificationCenter.defaultCenter.postNotificationName(
            IOS_WIDGET_SNAPSHOT_DID_CHANGE,
            null
        )
    }

    private fun buildSnapshot(input: SnapshotInput, myDeviceId: String): WidgetSnapshot {
        val today = Dates.today()
        val event = upcomingEvents(
            events = input.events,
            today = today,
            extra = birthdayEvents(input.pair, today)
        ).firstOrNull()
        val stats = buildForecast(input.cycleDays, input.cycleSettings, today)
        val hasCycle = stats.lastPeriodStart != null
        val wish = wishOfDay(input.wishes, today, myDeviceId)

        return WidgetSnapshot(
            generatedAt = currentTimeMillis(),
            nextCalendarEvent = event?.title,
            remainingDays = event?.daysUntil,
            cyclePhase = stats.phase.name.takeIf { hasCycle },
            cycleDay = stats.currentDay.takeIf { hasCycle },
            nextPeriod = stats.nextPeriodStart?.toString().takeIf { hasCycle },
            wishOfDayTitle = wish?.title
        )
    }

    private fun birthdayEvents(pair: Pair?, today: LocalDate): List<UpcomingEvent> =
        pair?.birthdays().orEmpty().map { birthday ->
            val date = birthday.upcomingDate(today)
            UpcomingEvent(
                title = birthdayTitle(birthday.name),
                date = date,
                daysUntil = Dates.daysUntil(date, today)
            )
        }

    private fun birthdayTitle(name: String): String =
        if (app.vdvoem.core.domain.platform.platformLocaleLanguage()
                .substringBefore('-').substringBefore('_').equals("ru", ignoreCase = true)
        ) {
            "День рождения: $name"
        } else {
            "Birthday: $name"
        }

    private data class SnapshotInput(
        val events: List<CalendarEvent>,
        val cycleDays: List<CycleDay>,
        val cycleSettings: CycleSettings?,
        val wishes: List<Wish>,
        val pair: Pair?
    )

    companion object {
        /** Construct the collector from the already initialized common Koin graph. */
        fun fromKoin(): IosWidgetRefresher {
            val koin = KoinPlatform.getKoin()
            return IosWidgetRefresher(
                calendarRepository = koin.get(),
                cycleRepository = koin.get(),
                pairRepository = koin.get(),
                wishRepository = koin.get(),
                deviceIdentity = koin.get(),
                appSettingsRepository = koin.get()
            )
        }
    }
}

/**
 * Swift-friendly factory for the already initialized common Koin graph.
 * The generated framework exposes this as `IosWidgetRefresherKt.createIosWidgetRefresher()`.
 */
fun createIosWidgetRefresher(): IosWidgetRefresher = IosWidgetRefresher.fromKoin()
