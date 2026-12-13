package app.vdvoem.ci

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import app.vdvoem.core.domain.model.CalendarEvent
import app.vdvoem.core.domain.model.DiaryEntry
import app.vdvoem.core.domain.model.DiaryReminder
import app.vdvoem.core.domain.model.Gift
import app.vdvoem.core.domain.model.SharedTask
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.repository.CalendarRepository
import app.vdvoem.core.domain.repository.DiaryRepository
import app.vdvoem.core.domain.repository.DiaryReminderRepository
import app.vdvoem.core.domain.repository.GiftRepository
import app.vdvoem.core.domain.repository.TaskRepository
import app.vdvoem.core.domain.repository.WishRepository
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncException
import app.vdvoem.core.sync.SyncResult
import java.io.File
import java.net.URI
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.UUID
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.koin.core.context.GlobalContext

/** Opt-in phases against the installed QA app's real repositories, vault and SyncEngine. */
@RunWith(AndroidJUnit4::class)
class SyncE2ETest {
    @Test
    fun exchangeWithIos() = runBlocking {
        val arguments = InstrumentationRegistry.getArguments()
        // Ordinary smoke runs have no disposable endpoint and must not access any server.
        assumeTrue("Requires the explicit disposable E2E invocation", arguments.containsKey("e2ePhase"))
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        check(context.packageName == "app.vdvoem.kmpqa") { "E2E requires the isolated QA package" }
        val marker = requireNotNull(arguments.getString("e2eMarker"))
        require(marker.matches(Regex("[a-zA-Z0-9-]{1,48}")))
        val report = File(context.filesDir, "ci/sync-e2e-$marker.json")
        val koin = GlobalContext.get()
        val sync = koin.get<SyncController>()
        val calendar = koin.get<CalendarRepository>()
        withTimeout(120_000L) {
            when (val phase = arguments.getString("e2ePhase")) {
                "publish" -> {
                    val url = requireNotNull(arguments.getString("e2eUrl"))
                    val uri = URI(url)
                    require(url.matches(Regex("https://(?:[a-z0-9]+(?:-[a-z0-9]+)*\\.trycloudflare\\.com|[a-z0-9]+\\.app\\.lhr\\.life)")) &&
                        uri.scheme == "https" &&
                        uri.rawUserInfo == null && uri.port == -1 && uri.rawQuery == null &&
                        uri.rawFragment == null && uri.path.isNullOrEmpty()) {
                        "Only a disposable Cloudflare or localhost.run root HTTPS URL is allowed"
                    }
                    check(!report.exists()) { "This marker was already used; inspect its evidence before retrying" }
                    if (arguments.getString("e2eResumeCreatedPair") == "true") {
                        val existing = sync.currentSettings()
                        check(existing.isConfigured && existing.baseUrl == url) {
                            "Resume requires the existing pair on this exact disposable backend"
                        }
                        check(calendar.observeEvents().first().none { it.title == "A-$marker" }) {
                            "Resume refused: this marker already has fixtures"
                        }
                        assertSuccess(sync.syncNow())
                    } else {
                        check(!sync.currentSettings().isConfigured) { "Refusing to replace configured credentials" }
                        sync.setServerUrl(url)
                        assertSuccess(sync.createPair("E2E Anna", "E2E Victor"))
                    }
                    val settings = sync.currentSettings()
                    check(settings.inviteCode.isNotBlank())
                    val event = CalendarEvent(
                        id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        title = "A-$marker",
                        dateMillis = LocalDate.now(ZoneOffset.UTC).atStartOfDay().toInstant(ZoneOffset.UTC).toEpochMilli()
                    )
                    calendar.upsert(event)
                    val diary = koin.get<DiaryRepository>()
                    val reminders = koin.get<DiaryReminderRepository>()
                    val tasks = koin.get<TaskRepository>()
                    val wishes = koin.get<WishRepository>()
                    val gifts = koin.get<GiftRepository>()
                    diary.upsert(DiaryEntry(id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        dateMillis = event.dateMillis, title = "D-$marker", body = "Synthetic legacy diary"))
                    reminders.upsert(DiaryReminder(id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        text = "R-$marker", remindAt = event.dateMillis + 12 * 60 * 60 * 1000L))
                    reminders.upsert(DiaryReminder(id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        text = "P-$marker", remindAt = event.dateMillis + 12 * 60 * 60 * 1000L,
                        isPrivate = true))
                    val task = SharedTask(id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        title = "T-$marker", createdBy = settings.localDeviceId)
                    tasks.save(task)
                    tasks.delete(task)
                    wishes.upsert(Wish(id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        title = "W-$marker", surprise = true, ownerDeviceId = settings.localDeviceId))
                    gifts.upsert(Gift(id = UUID.randomUUID().toString(), pairId = settings.pairId,
                        title = "G-$marker", surprise = true, ownerDeviceId = settings.localDeviceId))
                    assertSuccess(sync.syncNow())
                    val saved = calendar.observeEvents().first().single { it.id == event.id }
                    assertEquals(event.title, saved.title)
                    writeReport(report, JSONObject().put("marker", marker).put("backend", url)
                        .put("inviteCode", settings.inviteCode).put("pairId", settings.pairId)
                        .put("androidEventId", event.id).put("androidPublished", true)
                        .put("iosReceived", false).put("androidRelaunchVerified", false))
                }
                "receive" -> {
                    val evidence = JSONObject(report.readText())
                    assertEquals(evidence.getString("backend"), sync.currentSettings().baseUrl)
                    assertSuccess(sync.syncNow())
                    val events = calendar.observeEvents().first()
                    assertTrue("Android's original event survives exchange", events.any {
                        it.id == evidence.getString("androidEventId") && it.title == "A-$marker"
                    })
                    val partner = events.single { it.title == "B-$marker" }
                    assertEquals(evidence.getString("pairId"), partner.pairId)
                    assertTrue("Author still sees own surprise wish", koin.get<WishRepository>()
                        .observeWishes().first().any { it.title == "W-$marker" && it.surprise })
                    assertTrue("Author still sees own surprise gift", koin.get<GiftRepository>()
                        .observeGifts().first().any { it.title == "G-$marker" && it.surprise })
                    assertTrue("Private reminder stays on its author", koin.get<DiaryReminderRepository>()
                        .observeRemindersIncludingDeleted().first().any { it.text == "P-$marker" && it.isPrivate })
                    assertTrue("Deleted task keeps its tombstone", koin.get<TaskRepository>()
                        .observeIncludingDeleted().first().any { it.title == "T-$marker" && it.deletedAt != null })
                    writeReport(report, evidence.put("iosEventId", partner.id).put("iosReceived", true))
                }
                "persisted" -> {
                    // Invoke after am force-stop and a fresh process. No sync call before assertions.
                    val evidence = JSONObject(report.readText())
                    check(evidence.getBoolean("iosReceived"))
                    assertEquals(evidence.getString("pairId"), sync.currentSettings().pairId)
                    assertEquals(evidence.getString("backend"), sync.currentSettings().baseUrl)
                    assertTrue("Vault credentials survived process death", sync.currentSettings().isConfigured)
                    val events = calendar.observeEvents().first()
                    assertEquals("A-$marker", events.single { it.id == evidence.getString("androidEventId") }.title)
                    assertEquals("B-$marker", events.single { it.id == evidence.getString("iosEventId") }.title)
                    assertTrue(koin.get<DiaryRepository>().observeEntries().first().any { it.title == "D-$marker" })
                    val reminders = koin.get<DiaryReminderRepository>().observeRemindersIncludingDeleted().first()
                    assertTrue(reminders.any { it.text == "R-$marker" && !it.isPrivate })
                    assertTrue(reminders.any { it.text == "P-$marker" && it.isPrivate })
                    assertTrue(koin.get<TaskRepository>().observeIncludingDeleted().first()
                        .any { it.title == "T-$marker" && it.deletedAt != null })
                    assertTrue(koin.get<WishRepository>().observeWishes().first()
                        .any { it.title == "W-$marker" && it.surprise })
                    assertTrue(koin.get<GiftRepository>().observeGifts().first()
                        .any { it.title == "G-$marker" && it.surprise })
                    writeReport(report, evidence.put("androidRelaunchVerified", true))
                }
                else -> error("Unknown E2E phase: $phase")
            }
        }
    }

    private fun assertSuccess(result: SyncResult) {
        // Do not print credentials or exception payloads into public instrumentation logs.
        val diagnostics = if (result is SyncResult.Error) {
            generateSequence(result.cause) { it.cause }.take(6).joinToString(" -> ") {
                it::class.simpleName.orEmpty() + if (it is SyncException) "(http=${it.statusCode})" else ""
            }
        } else ""
        assertTrue("Real SyncEngine must complete successfully (${result::class.simpleName}; $diagnostics)",
            result is SyncResult.Success)
    }

    private fun writeReport(file: File, evidence: JSONObject) {
        check(file.parentFile!!.isDirectory || file.parentFile!!.mkdirs())
        file.writeText(evidence.toString(2))
    }
}
