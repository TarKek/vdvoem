package app.vdvoem.server

import com.zaxxer.hikari.HikariDataSource
import java.sql.Connection
import java.util.UUID
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue
import kotlinx.serialization.json.Json
import org.junit.jupiter.api.Assumptions.assumeTrue

/**
 * Black-box repository contracts which need PostgreSQL semantics (revision
 * triggers, UUIDs, arrays, and ON CONFLICT).  These tests deliberately never
 * use Db's localhost defaults: run them only with an explicitly provisioned
 * disposable database and `VDVOEM_TEST_DATABASE=1`.
 *
 * Example (PowerShell):
 *   $env:VDVOEM_TEST_DATABASE = "1"
 *   $env:JDBC_URL = "jdbc:postgresql://127.0.0.1:5433/vdvoem_test"
 *   $env:DB_USER = "vdvoem_test"
 *   $env:DB_PASSWORD = "..."
 *   .\gradlew.bat -p server test --tests '*ProtocolContractTest'
 */
class ProtocolContractTest {
    @Test
    fun `cursor is monotonic, retry is idempotent, and LWW tombstone wins`(): Unit = withTemporaryDatabase { dataSource ->
        val repository = Repository(dataSource)
        val owner = repository.createPair(
            CreatePairRequest("A", "B", sinceMillis = 0L, deviceName = "qa-owner")
        )
        val pairId = owner.first
        val deviceId = UUID.randomUUID().toString()
        val eventId = UUID.randomUUID().toString()

        val initialCursor = repository.currentCursor(pairId)
        val first = event(eventId, "first", updatedAt = 1_000L)
        assertEquals(1, repository.push(pairId, deviceId, ChangesDto(events = listOf(first))))
        val afterFirst = repository.currentCursor(pairId)
        assertTrue(afterFirst > initialCursor, "serverTime must be an opaque monotonic cursor")

        // A network retry must not overwrite the row or create a duplicate.
        assertEquals(0, repository.push(pairId, deviceId, ChangesDto(events = listOf(first))))
        assertEquals("first", eventTitle(dataSource.connection, eventId))

        // A stale update cannot win against the existing LWW version.
        assertEquals(0, repository.push(pairId, deviceId, ChangesDto(events = listOf(event(eventId, "stale", 999L)))))
        assertEquals("first", eventTitle(dataSource.connection, eventId))

        val tombstone = event(eventId, "deleted", updatedAt = 1_001L, deletedAt = 1_001L)
        assertEquals(1, repository.push(pairId, deviceId, ChangesDto(events = listOf(tombstone))))
        assertEquals(1_001L, eventUpdatedAt(dataSource.connection, eventId))
        assertNotNull(eventDeletedAt(dataSource.connection, eventId))

        // An old offline copy must not resurrect the tombstone.
        assertEquals(0, repository.push(pairId, deviceId, ChangesDto(events = listOf(event(eventId, "resurrect", 1_000L)))))
        assertEquals("deleted", eventTitle(dataSource.connection, eventId))
        assertNotNull(eventDeletedAt(dataSource.connection, eventId))
    }

    @Test
    fun `pull is isolated by token pair and revoked token stops authentication`() = withTemporaryDatabase { dataSource ->
        val repository = Repository(dataSource)
        val first = repository.createPair(CreatePairRequest("A", "B", 0L, deviceName = "first"))
        val second = repository.createPair(CreatePairRequest("C", "D", 0L, deviceName = "second"))
        val eventId = UUID.randomUUID().toString()

        repository.push(first.first, UUID.randomUUID().toString(), ChangesDto(events = listOf(event(eventId, "private", 2_000L))))
        assertEquals(1, repository.pull(first.first, 0L, "").events.size)
        assertTrue(repository.pull(second.first, 0L, "").events.isEmpty(), "a pair must never see another pair's rows")

        assertEquals(first.first, repository.authenticate(first.second))
        assertTrue(repository.revokeDevice(first.second))
        assertNull(repository.authenticate(first.second))
        assertNull(repository.authenticateSyncDevice(first.second, ""))
        assertFalse(repository.revokeDevice(first.second), "revocation is not repeatable success")
    }

    @Test
    fun `surprise owner is server authenticated identity, not a client claim`() = withTemporaryDatabase { dataSource ->
        val repository = Repository(dataSource)
        val owner = repository.createPair(CreatePairRequest("A", "B", 0L, deviceName = "owner"))
        val partner = repository.join(owner.third)
        assertNotNull(partner)
        val ownerDevice = repository.authenticateSyncDevice(owner.second, "device-owner")
        val partnerDevice = repository.authenticateSyncDevice(partner.second, "device-partner")
        assertNotNull(ownerDevice)
        assertNotNull(partnerDevice)

        val wishId = UUID.randomUUID().toString()
        repository.push(
            owner.first,
            ownerDevice.deviceId,
            ChangesDto(
                wishes = listOf(
                    WishDto(
                        id = wishId,
                        title = "hidden",
                        status = "WANTED",
                        updatedAt = 3_000L,
                        surprise = true,
                        ownerDeviceId = "forged-client-owner"
                    )
                )
            )
        )

        assertEquals("device-owner", wishOwner(dataSource.connection, wishId))
        assertTrue(repository.pull(owner.first, 0L, partnerDevice.deviceId).wishes.isEmpty())
        assertEquals(1, repository.pull(owner.first, 0L, ownerDevice.deviceId).wishes.size)
    }

    @Test
    fun `unknown fields are forward compatible and client pair claims are rejected`() {
        val parsed = parsePushRequest(
            """
            {"baseTime":0,"futureTop":true,"changes":{"events":[],"futureEntity":{"x":1}}}
            """.trimIndent()
        )
        assertNotNull(parsed)
        assertTrue(parsed.changes.events.isEmpty())

        val actualPair = UUID.randomUUID().toString()
        val claimedPair = UUID.randomUUID().toString()
        assertEquals(
            "pair id mismatch",
            validateSyncRequest(actualPair, UUID.randomUUID().toString(), ChangesDto(pair = PairDto(
                id = claimedPair, nameA = "A", nameB = "B", sinceMillis = 0L
            )))
        )
        assertEquals(
            "device identity required for surprises",
            validateSyncRequest(
                actualPair,
                "",
                ChangesDto(wishes = listOf(WishDto(
                    UUID.randomUUID().toString(), "secret", status = "WANTED", updatedAt = 1L, surprise = true
                )))
            )
        )

        val wire = Json { encodeDefaults = true }.encodeToString(
            DiaryReminderDto.serializer(),
            DiaryReminderDto(UUID.randomUUID().toString(), text = "shared", remindAt = 4_000L, updatedAt = 4_000L)
        )
        assertFalse(wire.contains("isPrivate"), "private reminder state must not exist in the wire DTO")
    }

    private fun event(id: String, title: String, updatedAt: Long, deletedAt: Long? = null) =
        EventDto(id = id, title = title, dateMillis = 1_700_000_000_000L, annual = false, updatedAt = updatedAt, deletedAt = deletedAt)

    private fun eventTitle(connection: Connection, id: String): String? = connection.use {
        it.prepareStatement("SELECT title FROM events WHERE id = ?").use { statement ->
            statement.setObject(1, UUID.fromString(id))
            statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
        }
    }

    private fun eventUpdatedAt(connection: Connection, id: String): Long = connection.use {
        it.prepareStatement("SELECT updated_at FROM events WHERE id = ?").use { statement ->
            statement.setObject(1, UUID.fromString(id))
            statement.executeQuery().use { rows -> check(rows.next()); rows.getLong(1) }
        }
    }

    private fun eventDeletedAt(connection: Connection, id: String): Long? = connection.use {
        it.prepareStatement("SELECT deleted_at FROM events WHERE id = ?").use { statement ->
            statement.setObject(1, UUID.fromString(id))
            statement.executeQuery().use { rows ->
                if (!rows.next()) null else rows.getLong(1).takeUnless { rows.wasNull() }
            }
        }
    }

    private fun wishOwner(connection: Connection, id: String): String? = connection.use {
        it.prepareStatement("SELECT owner_device_id FROM wishes WHERE id = ?").use { statement ->
            statement.setObject(1, UUID.fromString(id))
            statement.executeQuery().use { rows -> if (rows.next()) rows.getString(1) else null }
        }
    }

    private fun <T> withTemporaryDatabase(block: (HikariDataSource) -> T): T {
        assumeTrue(System.getenv("VDVOEM_TEST_DATABASE") == "1", "requires an explicitly provisioned disposable PostgreSQL")
        assumeTrue(!System.getenv("JDBC_URL").isNullOrBlank(), "JDBC_URL must point to the disposable PostgreSQL")
        val dataSource = Db.connect() as HikariDataSource
        return try {
            block(dataSource)
        } finally {
            dataSource.close()
        }
    }
}
