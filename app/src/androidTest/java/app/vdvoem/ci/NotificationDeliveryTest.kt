package app.vdvoem.ci

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncScheduler
import app.vdvoem.core.sync.SyncSettingsStore
import app.vdvoem.feature.calendar.ReminderPreferences
import app.vdvoem.feature.calendar.ReminderScheduler
import app.vdvoem.feature.calendar.ReminderWorker
import app.vdvoem.notify.PokeNotifier
import app.vdvoem.push.PushService
import java.io.File
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import java.util.regex.Pattern
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.koin.core.context.GlobalContext

/** Запускать отдельно на чистой kmpQa. Сервер и оба участника вымышленные. */
class NotificationDeliveryTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)
    private val manager = context.getSystemService(NotificationManager::class.java)!!

    private fun prepareDevice() {
        assumeTrue(context.packageName == "app.vdvoem.kmpqa")
        if (Build.VERSION.SDK_INT >= 33) instrumentation.uiAutomation.grantRuntimePermission(
            context.packageName, Manifest.permission.POST_NOTIFICATIONS
        )
    }

    @Test fun dueCalendarReminderSurvivesScheduleRefresh() = runBlocking {
        prepareDevice()
        val koin = GlobalContext.get()
        assumeTrue(!koin.get<SyncSettingsStore>().current().isConfigured)
        val calendar = koin.get<CalendarRepository>()
        val preferences = koin.get<ReminderPreferences>()
        val initial = preferences.settings.first()
        val event = CalendarEvent(UUID.randomUUID().toString(), koin.get<PairRepository>().getOrCreateLocal().id,
            "QA reminder", Dates.startOfDay(Dates.today()))
        val work = WorkManager.getInstance(context)
        val request = OneTimeWorkRequestBuilder<ReminderWorker>()
            .setInputData(workDataOf(
                ReminderWorker.KEY_EVENT_ID to event.id,
                ReminderWorker.KEY_TITLE to event.title,
                ReminderWorker.KEY_DATE_MILLIS to event.dateMillis,
                ReminderWorker.KEY_OFFSET_DAYS to 0
            ))
            .addTag(ReminderScheduler.TAG)
            .build()
        try {
            device.pressHome()
            preferences.setEnabled(true)
            calendar.upsert(event)
            work.enqueue(request).result.get()
            koin.get<ReminderScheduler>().sync(listOf(event), preferences.settings.first())
            waitFor("calendar notification") {
                manager.activeNotifications.any {
                    it.notification.channelId == ReminderWorker.CHANNEL_ID &&
                        it.notification.extras.getString(Notification.EXTRA_TITLE) == event.title
                }
            }
        } finally {
            work.cancelWorkById(request.id)
            preferences.setEnabled(initial.enabled)
            calendar.delete(event.id)
            manager.cancelAll()
        }
    }

    @Test fun backgroundDeliveryAndRecovery() = runBlocking {
        prepareDevice()
        val store = GlobalContext.get().get<SyncSettingsStore>()
        assumeTrue(!store.current().isConfigured)
        val server = MockWebServer()
        val socket = AtomicReference<WebSocket>()
        val pairId = UUID.randomUUID().toString()
        val quizId = UUID.randomUUID().toString()
        val profile = """"pair":{"id":"$pairId","nameA":"QA","nameB":"Partner","updatedAt":1}"""
        val response = AtomicReference("""{"serverTime":1,$profile}""")
        server.dispatcher = object : Dispatcher() {
            override fun dispatch(request: RecordedRequest): MockResponse = when (request.requestUrl?.encodedPath) {
                "/v1/ws" -> MockResponse().withWebSocketUpgrade(object : WebSocketListener() {
                    override fun onOpen(webSocket: WebSocket, response: Response) = socket.set(webSocket)
                    override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                        webSocket.close(1000, null)
                    }
                })
                "/v1/sync" -> MockResponse().setBody(response.get())
                else -> MockResponse().setResponseCode(404)
            }
        }
        server.start(InetAddress.getByName("127.0.0.1"), 0)
        val oldUrl = store.current().serverUrl
        try {
            openApp()
            store.setServerUrl("http://127.0.0.1:${server.port}")
            store.saveCredentials(pairId, UUID.randomUUID().toString(), "QA")
            waitFor("initial connection") { socket.get() != null && channel(PushService.CHANNEL_ID) }
            device.pressHome()
            device.waitForIdle()
            val online = socket.get()
            response.set("""{"serverTime":2,$profile,"pokes":[{"id":"${UUID.randomUUID()}","text":"online","createdAt":2,"updatedAt":2}],"pairEntries":[{"id":"$quizId","kind":"quizStart","ownerDeviceId":"${UUID.randomUUID()}","pairId":"$pairId","payload":"{\"quizId\":\"compatibility\",\"attempt\":1}","version":1,"updatedAt":2}]}""")
            assertTrue(online.send("""{"type":"changed"}"""))
            waitFor("background poke and quiz") { poke("online") && manager.activeNotifications.any { it.tag == quizId } }
            online.close(1000, "offline")
            response.set("""{"serverTime":3,$profile,"pokes":[{"id":"${UUID.randomUUID()}","text":"offline","createdAt":3,"updatedAt":3}]}""")
            waitFor("socket reconnect") { socket.get() !== online }
            val caughtUp = await { poke("offline") }
            PushService.stop(context)
            waitFor("service stopped") { !channel(PushService.CHANNEL_ID) }
            openApp()
            val restarted = await { channel(PushService.CHANNEL_ID) }
            val periodic = WorkManager.getInstance(context).getWorkInfosForUniqueWork(SyncScheduler.PERIODIC_WORK_NAME)
                .get().any { !it.state.isFinished }
            assertTrue("catch-up=$caughtUp restart=$restarted periodic=$periodic", caughtUp && restarted && periodic)
            GlobalContext.get().get<SyncController>().setEnabled(false)
            waitFor("disabled sync stops delivery") { !channel(PushService.CHANNEL_ID) }
            device.pressHome()
            device.waitForIdle()
            openApp()
            assertTrue("disabled service restarted", !channel(PushService.CHANNEL_ID))
            assertTrue("disabled periodic sync restarted", WorkManager.getInstance(context)
                .getWorkInfosForUniqueWork(SyncScheduler.PERIODIC_WORK_NAME).get().none { !it.state.isFinished })
            checkDisabledSyncMessage()
            waitFor("automatic sync resumed from settings") { channel(PushService.CHANNEL_ID) }
            assertTrue(store.current().enabled)
        } finally {
            store.clearCredentials()
            store.setServerUrl(oldUrl)
            PushService.stop(context)
            SyncScheduler(context).cancelPeriodic()
            socket.get()?.close(1000, null)
            manager.cancelAll()
            server.shutdown()
        }
    }

    private fun openApp() {
        context.startActivity(context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        device.waitForIdle()
    }

    private fun checkDisabledSyncMessage() {
        fun click(text: String) {
            val target = device.wait(Until.findObject(By.text(Pattern.compile(text))), 5_000)
            checkNotNull(target) { "Not found: $text" }.click()
            device.waitForIdle()
        }
        click("Ещё|More")
        click(".*(Настройки обмена данными|Data sharing settings).*")
        val message = By.text(Pattern.compile(".*(Автосинхронизация выключена|Automatic sync is off).*"))
        val x = device.displayWidth / 2
        repeat(3) {
            if (!device.hasObject(message)) {
                device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight / 4, 22)
                device.waitForIdle()
            }
        }
        assertTrue("Sync status is shown", device.hasObject(message))
        val output = InstrumentationRegistry.getArguments().getString("additionalTestOutputDir")
        val directory = output?.let(::File) ?: File(context.getExternalFilesDir(null), "ci")
        directory.mkdirs()
        assertTrue(device.takeScreenshot(File(directory, "notification-settings.png")))
        click("Включить автосинхронизацию|Turn on automatic sync")
        assertTrue("Sync status refreshed", device.wait(Until.gone(message), 5_000))
    }

    private fun channel(id: String) = manager.activeNotifications.any { it.notification.channelId == id }
    private fun poke(text: String) = manager.activeNotifications.any {
        it.notification.channelId == PokeNotifier.CHANNEL_ID && it.notification.extras.getString(Notification.EXTRA_TEXT) == text
    }
    private suspend fun await(condition: () -> Boolean): Boolean = withTimeoutOrNull(6_000) {
        while (!condition()) delay(100)
        true
    } ?: false

    private suspend fun waitFor(step: String, condition: () -> Boolean) = assertTrue(step, await(condition))
}
