package app.vdvoem.core.sync

import app.vdvoem.core.data.platform.PlatformContext
import app.vdvoem.core.data.platform.preferencesDataStore
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import app.vdvoem.core.domain.platform.randomUuid
import androidx.datastore.core.IOException

/**
 * Локальные настройки синхронизации.
 *
 * [lastServerTime] — непрозрачный курсор последнего успешного ответа сервера.
 */
data class SyncSettings(
    val serverUrl: String = "",
    val deviceToken: String = "",
    val pairId: String = "",
    val inviteCode: String = "",
    val lastServerTime: Long = 0L,
    /** Наибольший локальный `updatedAt`, который уже успешно уехал на сервер. */
    val lastPushedAt: Long = 0L,
    val enabled: Boolean = false,
    /** Стабильный id установки: отличает свои «сюрпризы» от чужих. */
    val localDeviceId: String = ""
) {
    /** Есть сервер и токен — можно ходить в сеть. */
    val isConfigured: Boolean
        get() = serverUrl.isNotBlank() && deviceToken.isNotBlank()

    /** Базовый URL без слэша в конце, как его ждёт [SyncApi]. */
    val baseUrl: String
        get() = serverUrl.trim().trimEnd('/')
}

private fun migrateProductionUrl(url: String): String = when (url.trim().trimEnd('/')) {
    "http://185.213.240.43:18090" -> "https://185.213.240.43.sslip.io:18443"
    else -> url
}

/** Хранит секреты вне Preferences; Android/iOS реализуют vault платформенно. */
interface TokenVault {
    fun read(): String
    fun write(token: String)
    fun clear()
    fun readStaged(): String
    fun writeStaged(token: String)
    fun clearStaged()
    fun readPreferenceKey(): String = ""
    fun writePreferenceKey(key: String) { error("Preference identity storage is unavailable") }
    fun clearPreferenceKey() = Unit
}

/** Только для JVM/common тестов; production DI обязан дать Keystore/Keychain vault. */
class InMemoryTokenVault(initial: String = "") : TokenVault {
    private var value = initial
    private var staged = ""
    private var preferenceKey = ""
    override fun read(): String = value
    override fun write(token: String) { value = token }
    override fun clear() { value = "" }
    override fun readStaged(): String = staged
    override fun writeStaged(token: String) { staged = token }
    override fun clearStaged() { staged = "" }
    override fun readPreferenceKey(): String = preferenceKey
    override fun writePreferenceKey(key: String) { preferenceKey = key }
    override fun clearPreferenceKey() { preferenceKey = "" }
}

/** Журнал перехода между Room и DataStore: незавершённое создание повторяется до первого pull. */
@Serializable
internal data class PendingPairCreation(
    val sourceId: String,
    val replacement: PairDto,
    val credentials: PairCredentialsDto
)

/** DataStore-хранилище настроек синка (файл `sync_prefs`). */
class SyncSettingsStore internal constructor(
    private val dataStore: DataStore<Preferences>,
    private val tokenVault: TokenVault = InMemoryTokenVault()
) {
    private val preferenceKeyLock = Mutex()

    constructor(context: PlatformContext, tokenVault: TokenVault) : this(
        preferencesDataStore(context, "sync_prefs"), tokenVault
    )

    val settings: Flow<SyncSettings> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            SyncSettings(
                serverUrl = migrateProductionUrl(prefs[KEY_SERVER_URL].orEmpty()),
                deviceToken = if (prefs[KEY_PENDING_PAIR_JOIN] != null ||
                    prefs[KEY_PENDING_PAIR_CREATION] != null || prefs[KEY_PENDING_PREFERENCE_DETACH] == true) ""
                    else tokenVault.read().ifBlank { prefs[KEY_DEVICE_TOKEN].orEmpty() },
                pairId = prefs[KEY_PAIR_ID].orEmpty(),
                inviteCode = prefs[KEY_INVITE_CODE].orEmpty(),
                lastServerTime = prefs[KEY_LAST_SERVER_TIME] ?: 0L,
                lastPushedAt = prefs[KEY_LAST_PUSHED_AT] ?: 0L,
                enabled = prefs[KEY_ENABLED] ?: false,
                localDeviceId = prefs[KEY_LOCAL_DEVICE_ID].orEmpty()
            )
        }

    /** Текущие настройки одним значением (для suspend-кода воркера и движка). */
    suspend fun current(): SyncSettings {
        migrateLegacyToken()
        return settings.first()
    }

    /** One-way, repeat-safe migration of the legacy plaintext token. */
    private suspend fun migrateLegacyToken() {
        val legacy = dataStore.data.first()[KEY_DEVICE_TOKEN].orEmpty()
        if (legacy.isNotBlank() && tokenVault.read().isBlank()) tokenVault.write(legacy)
        if (legacy.isNotBlank()) dataStore.edit { it.remove(KEY_DEVICE_TOKEN) }
    }

    suspend fun setServerUrl(url: String) {
        dataStore.edit { it[KEY_SERVER_URL] = url.trim().trimEnd('/') }
    }

    suspend fun setDeviceToken(token: String) {
        tokenVault.write(token)
        dataStore.edit { it.remove(KEY_DEVICE_TOKEN) }
    }

    suspend fun setPairId(pairId: String) {
        dataStore.edit { it[KEY_PAIR_ID] = pairId }
    }

    suspend fun setInviteCode(code: String) {
        dataStore.edit { it[KEY_INVITE_CODE] = code }
    }

    suspend fun setLastServerTime(time: Long) {
        dataStore.edit {
            it[KEY_LAST_SERVER_TIME] = time
            it[KEY_UTC_DATES_RECONCILED] = true
        }
    }

    // Старый курсор мог пропустить строки, исправленные локально миграцией Room 9→10.
    internal suspend fun needsDateReconciliation() = dataStore.data.first()[KEY_UTC_DATES_RECONCILED] != true

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { it[KEY_ENABLED] = enabled }
    }

    suspend fun setLastPushedAt(time: Long) {
        dataStore.edit { it[KEY_LAST_PUSHED_AT] = time }
    }

    /** Подтверждённые сервером версии записей; обратная сторона persistent outbox. */
    suspend fun acknowledgements(pairId: String): Map<String, Long> {
        val prefix = "$pairId/"
        return decodeAcknowledgements(dataStore.data.first()[KEY_ACKNOWLEDGED].orEmpty())
            .filterKeys { it.startsWith(prefix) }
    }

    /** Отмечает только фактически отправленные/полученные версии, не глобальный timestamp. */
    suspend fun markPushed(pairId: String, changes: ChangesDto) {
        val stamps = versionStamps(pairId, changes)
        if (stamps.isEmpty()) return
        dataStore.edit { prefs ->
            val current = decodeAcknowledgements(prefs[KEY_ACKNOWLEDGED].orEmpty())
            prefs[KEY_ACKNOWLEDGED] = encodeAcknowledgements(current + stamps)
        }
    }

    internal fun versionStamps(pairId: String, changes: ChangesDto): Map<String, Long> =
        buildMap {
            changes.pair?.let { put(syncAckKey(pairId, "pair", it.id), it.updatedAt) }
            changes.events.forEach { put(syncAckKey(pairId, "event", it.id), it.updatedAt) }
            changes.wishes.forEach { put(syncAckKey(pairId, "wish", it.id), it.updatedAt) }
            changes.gifts.forEach { put(syncAckKey(pairId, "gift", it.id), it.updatedAt) }
            changes.pokes.forEach { put(syncAckKey(pairId, "poke", it.id), it.updatedAt) }
            changes.quizScores.forEach { put(syncAckKey(pairId, "quiz", it.id), it.updatedAt) }
            changes.lessons.forEach { put(syncAckKey(pairId, "lesson", it.id), it.updatedAt) }
            changes.tasks.forEach { put(syncAckKey(pairId, "task", it.id), it.updatedAt) }
            changes.partnerPreferences.forEach {
                if (it.hasAllPreferenceFields) put(syncAckKey(pairId, "preferences", it.id), it.updatedAt)
            }
            changes.cycleDays.forEach { put(syncAckKey(pairId, "cycleDay", it.id), it.updatedAt) }
            changes.cycleSettings.forEach { put(syncAckKey(pairId, "cycleSettings", it.id), it.updatedAt) }
            changes.diaryEntries.forEach { put(syncAckKey(pairId, "diary", it.id), it.updatedAt) }
            changes.diaryReminders.forEach {
                put(syncAckKey(pairId, "diaryReminder", it.id), it.updatedAt)
            }
        }

    private fun decodeAcknowledgements(raw: String): Map<String, Long> = buildMap {
        raw.lineSequence().forEach { line ->
            val separator = line.lastIndexOf('\t')
            if (separator <= 0) return@forEach
            val timestamp = line.substring(separator + 1).toLongOrNull() ?: return@forEach
            put(line.substring(0, separator), timestamp)
        }
    }

    private fun encodeAcknowledgements(stamps: Map<String, Long>): String =
        stamps.entries.joinToString("\n") { "${it.key}\t${it.value}" }

    /**
     * Id установки: генерируется один раз при первом обращении и дальше не меняется.
     * Нужен, чтобы «сюрприз» автора оставался видимым только на его устройстве.
     */
    suspend fun deviceId(): String {
        val saved = current().localDeviceId
        if (saved.isNotBlank()) return saved
        val generated = randomUuid()
        dataStore.edit { prefs ->
            if (prefs[KEY_LOCAL_DEVICE_ID].isNullOrBlank()) prefs[KEY_LOCAL_DEVICE_ID] = generated
        }
        return current().localDeviceId.ifBlank { generated }
    }

    /** Сохранить всё, что вернул сервер при создании/вступлении в пару. */
    suspend fun saveCredentials(pairId: String, deviceToken: String, inviteCode: String) {
        stagePairJoin(PairCredentialsDto(pairId, deviceToken, inviteCode))
        finishPairJoin(checkNotNull(pendingPairJoin()))
    }

    /** Секрет доказывает владение ID установки при повторном входе с новым токеном. */
    suspend fun preferenceKey(): String = preferenceKeyLock.withLock {
        tokenVault.readPreferenceKey().ifBlank {
            (randomUuid() + randomUuid()).replace("-", "").also(tokenVault::writePreferenceKey)
        }
    }

    /** Положительное доказательство серверного происхождения; формат UUID его не содержит. */
    internal suspend fun wasServerPair(pairId: String): Boolean {
        if (pairId.isBlank()) return false
        val prefs = dataStore.data.first()
        return pairId == prefs[KEY_PAIR_ID] || pairId in prefs[KEY_RETIRED_PAIR_IDS].orEmpty() ||
            // Старые leave не сохраняли retired IDs, но оставляли подтверждения версий.
            decodeAcknowledgements(prefs[KEY_ACKNOWLEDGED].orEmpty()).keys.any { it.startsWith("$pairId/") }
    }

    internal suspend fun pendingPairCreation(): PendingPairCreation? =
        dataStore.data.first()[KEY_PENDING_PAIR_CREATION]?.let {
            val pending = Json.decodeFromString(PendingPairCreation.serializer(), it)
            pending.copy(credentials = pending.credentials.copy(
                deviceToken = tokenVault.readStaged().ifBlank { pending.credentials.deviceToken }
            ))
        }

    internal suspend fun stagePairCreation(creation: PendingPairCreation) {
        dataStore.data.first().checkNoPendingPairTransition()
        tokenVault.writeStaged(creation.credentials.deviceToken)
        dataStore.edit { prefs ->
            prefs.checkNoPendingPairTransition()
            prefs[KEY_PENDING_PAIR_CREATION] = Json.encodeToString(
                PendingPairCreation.serializer(), creation.copy(
                    credentials = creation.credentials.copy(deviceToken = "")
                )
            )
        }
    }

    /** Credentials и удаление журнала фиксируются одной записью после транзакции Room. */
    internal suspend fun finishPairCreation(creation: PendingPairCreation) {
        tokenVault.write(creation.credentials.deviceToken)
        dataStore.edit { prefs ->
            check(prefs[KEY_PENDING_PREFERENCE_DETACH] != true) { "Сначала завершите выход из пары" }
            val credentials = creation.credentials
            prefs[KEY_PAIR_ID] = credentials.pairId
            prefs.remove(KEY_DEVICE_TOKEN)
            prefs[KEY_INVITE_CODE] = credentials.inviteCode
            prefs[KEY_ENABLED] = true
            prefs.remove(KEY_LAST_SERVER_TIME)
            prefs.remove(KEY_LAST_PUSHED_AT)
            prefs.remove(KEY_PENDING_PAIR_CREATION)
        }
        tokenVault.clearStaged()
    }

    internal suspend fun pendingPairJoin(): PairCredentialsDto? =
        dataStore.data.first()[KEY_PENDING_PAIR_JOIN]?.let {
            Json.decodeFromString(PairCredentialsDto.serializer(), it)
                .copy(deviceToken = tokenVault.readStaged())
        }

    /** Журнал хранит только область; секрет остаётся в vault, sync ждёт завершения. */
    internal suspend fun stagePairJoin(credentials: PairCredentialsDto) {
        dataStore.data.first().checkNoPendingPairTransition()
        tokenVault.writeStaged(credentials.deviceToken)
        dataStore.edit { prefs ->
            prefs.checkNoPendingPairTransition()
            prefs[KEY_PENDING_PAIR_JOIN] = Json.encodeToString(
                PairCredentialsDto.serializer(), credentials.copy(deviceToken = "")
            )
        }
    }

    internal suspend fun finishPairJoin(credentials: PairCredentialsDto) {
        check(credentials.deviceToken.isNotBlank()) { "Не найден токен подключения пары" }
        tokenVault.write(credentials.deviceToken)
        dataStore.edit { prefs ->
            check(prefs[KEY_PENDING_PREFERENCE_DETACH] != true) { "Сначала завершите выход из пары" }
            prefs[KEY_PAIR_ID] = credentials.pairId
            prefs.remove(KEY_DEVICE_TOKEN)
            prefs[KEY_INVITE_CODE] = credentials.inviteCode
            prefs[KEY_ENABLED] = true
            prefs.remove(KEY_LAST_SERVER_TIME)
            prefs.remove(KEY_LAST_PUSHED_AT)
            prefs.remove(KEY_PENDING_PAIR_JOIN)
        }
        tokenVault.clearStaged()
    }

    private fun Preferences.checkNoPendingPairTransition() {
        check(this[KEY_PENDING_PREFERENCE_DETACH] != true) { "Сначала завершите выход из пары" }
        check(this[KEY_PENDING_PAIR_CREATION] == null && this[KEY_PENDING_PAIR_JOIN] == null) {
            "Сначала завершите текущее подключение пары"
        }
    }

    /** Сохраняется до HTTP leave: незавершённый detach закрывает доступ и переживает сбой процесса. */
    internal suspend fun stagePreferenceDetach() {
        dataStore.edit { it[KEY_PENDING_PREFERENCE_DETACH] = true }
    }

    internal suspend fun pendingPreferenceDetach(): Boolean =
        dataStore.data.first()[KEY_PENDING_PREFERENCE_DETACH] == true

    /** Удалять только после очистки credentials и успешного detach в Room. */
    internal suspend fun finishPreferenceDetach() {
        dataStore.edit { it.remove(KEY_PENDING_PREFERENCE_DETACH) }
    }

    /**
     * Выход из пары: забываем устройство и пару, но адрес сервера оставляем —
     * иначе после «Выйти из пары» поле адреса пустое и войти по коду нельзя.
     */
    suspend fun clearCredentials() {
        dataStore.edit { prefs ->
            // В одной durable-записи с очисткой credentials: после leave происхождение
            // Room-профиля нельзя потерять даже при сбое перед очисткой secure vault.
            prefs[KEY_PAIR_ID]?.takeIf { it.isNotBlank() }?.let { pairId ->
                prefs[KEY_RETIRED_PAIR_IDS] = prefs[KEY_RETIRED_PAIR_IDS].orEmpty() + pairId
            }
            prefs.remove(KEY_DEVICE_TOKEN)
            prefs.remove(KEY_PAIR_ID)
            prefs.remove(KEY_INVITE_CODE)
            prefs.remove(KEY_LAST_SERVER_TIME)
            prefs.remove(KEY_LAST_PUSHED_AT)
            prefs.remove(KEY_PENDING_PAIR_CREATION)
            prefs.remove(KEY_PENDING_PAIR_JOIN)
            // KEY_PENDING_PREFERENCE_DETACH остаётся до успешной очистки Room.
            prefs[KEY_ENABLED] = false
        }
        tokenVault.clear()
        tokenVault.clearStaged()
    }

    /** Полный сброс: выход из пары, смена сервера, «забыть устройство». */
    suspend fun clear() {
        dataStore.edit { prefs ->
            // Room-история остаётся на устройстве и после сброса настроек синка.
            val acknowledgedPairIds = decodeAcknowledgements(prefs[KEY_ACKNOWLEDGED].orEmpty()).keys
                .mapNotNull { key ->
                    // syncAckKey: pairId/type/id; UUID сущности не является ID пары.
                    val parts = key.split('/', limit = 3)
                    if (parts.size == 3 && parts.all { it.isNotBlank() }) parts[0] else null
                }
            val retired = prefs[KEY_RETIRED_PAIR_IDS].orEmpty() +
                listOfNotNull(prefs[KEY_PAIR_ID]?.takeIf { it.isNotBlank() }) + acknowledgedPairIds
            prefs.clear()
            if (retired.isNotEmpty()) prefs[KEY_RETIRED_PAIR_IDS] = retired
        }
        tokenVault.clear()
        tokenVault.clearStaged()
        tokenVault.clearPreferenceKey()
    }

    private companion object {
        val KEY_RETIRED_PAIR_IDS = stringSetPreferencesKey("retired_pair_ids")
        val KEY_SERVER_URL = stringPreferencesKey("server_url")
        val KEY_DEVICE_TOKEN = stringPreferencesKey("device_token")
        val KEY_PAIR_ID = stringPreferencesKey("pair_id")
        val KEY_INVITE_CODE = stringPreferencesKey("invite_code")
        val KEY_LAST_SERVER_TIME = longPreferencesKey("last_server_time")
        val KEY_UTC_DATES_RECONCILED = booleanPreferencesKey("utc_dates_reconciled")
        val KEY_LAST_PUSHED_AT = longPreferencesKey("last_pushed_at")
        val KEY_ACKNOWLEDGED = stringPreferencesKey("acknowledged_sync_versions")
        val KEY_ENABLED = booleanPreferencesKey("enabled")
        val KEY_LOCAL_DEVICE_ID = stringPreferencesKey("local_device_id")
        val KEY_PENDING_PAIR_CREATION = stringPreferencesKey("pending_pair_creation")
        val KEY_PENDING_PAIR_JOIN = stringPreferencesKey("pending_pair_join")
        val KEY_PENDING_PREFERENCE_DETACH = booleanPreferencesKey("pending_preference_detach")
    }
}

internal fun syncAckKey(pairId: String, type: String, id: String): String = "$pairId/$type/$id"
