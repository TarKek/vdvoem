@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)

package app.vdvoem.core.sync

import app.vdvoem.core.data.platform.PlatformContext
import io.ktor.client.engine.HttpClientEngine
import io.ktor.client.engine.darwin.Darwin
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.koin.mp.KoinPlatform
import kotlinx.cinterop.MemScope
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.alloc
import kotlinx.cinterop.allocArrayOf
import kotlinx.cinterop.memScoped
import kotlinx.cinterop.ptr
import kotlinx.cinterop.reinterpret
import kotlinx.cinterop.usePinned
import kotlinx.cinterop.value
import platform.CoreFoundation.CFDictionaryCreate
import platform.CoreFoundation.CFDictionaryRef
import platform.CoreFoundation.CFRelease
import platform.CoreFoundation.CFStringRef
import platform.CoreFoundation.CFTypeRef
import platform.CoreFoundation.CFTypeRefVar
import platform.CoreFoundation.kCFAllocatorDefault
import platform.CoreFoundation.kCFBooleanTrue
import platform.Foundation.CFBridgingRelease
import platform.Foundation.CFBridgingRetain
import platform.Foundation.NSData
import platform.Foundation.create
import platform.Security.SecItemAdd
import platform.Security.SecItemCopyMatching
import platform.Security.SecItemDelete
import platform.Security.SecItemUpdate
import platform.Security.errSecDuplicateItem
import platform.Security.errSecItemNotFound
import platform.Security.errSecSuccess
import platform.Security.kSecAttrAccount
import platform.Security.kSecAttrService
import platform.Security.kSecClass
import platform.Security.kSecClassGenericPassword
import platform.Security.kSecMatchLimit
import platform.Security.kSecMatchLimitOne
import platform.Security.kSecReturnData
import platform.Security.kSecValueData
import platform.darwin.OSStatus
import platform.posix.memcpy

actual fun createHttpEngine(): HttpClientEngine = Darwin.create()

/** Keychain vault. The staged entry is separate so crash recovery cannot lose credentials. */
private class IosTokenVault : TokenVault {
    override fun read(): String = readValue(CURRENT)
    override fun write(token: String) = writeValue(CURRENT, token)
    override fun clear() = deleteValue(CURRENT)
    override fun readStaged(): String = readValue(STAGED)
    override fun writeStaged(token: String) = writeValue(STAGED, token)
    override fun clearStaged() = deleteValue(STAGED)
    override fun readPreferenceKey(): String = readValue(PREFERENCE_KEY)
    override fun writePreferenceKey(key: String) = writeValue(PREFERENCE_KEY, key)
    override fun clearPreferenceKey() = deleteValue(PREFERENCE_KEY)

    private fun readValue(account: String): String = memScoped {
        val result = alloc<CFTypeRefVar>()
        result.value = null
        val status = withQuery(
            account,
            kSecReturnData to kCFBooleanTrue,
            kSecMatchLimit to kSecMatchLimitOne
        ) { query -> SecItemCopyMatching(query, result.ptr) }
        if (status == errSecItemNotFound) return@memScoped ""
        checkKeychainStatus(status, "read")
        val data = CFBridgingRelease(result.value) as? NSData
            ?: error("Keychain returned an invalid token value")
        data.toByteArray().decodeToString(throwOnInvalidSequence = true)
    }

    private fun writeValue(account: String, value: String) {
        val data = value.encodeToByteArray().toNSData()
        val retainedData = CFBridgingRetain(data)
            ?: error("Could not prepare the Keychain token")
        try {
            val status = withQuery(account, kSecValueData to retainedData) { query ->
                SecItemAdd(query, null)
            }
            if (status == errSecDuplicateItem) {
                withQuery(account) { query ->
                    memScoped {
                        withDictionary(mapOf(kSecValueData to retainedData)) { attributes ->
                            checkKeychainStatus(SecItemUpdate(query, attributes), "update")
                        }
                    }
                }
            } else {
                checkKeychainStatus(status, "add")
            }
            // SyncSettingsStore removes its legacy plaintext only after write returns.
            // A failed or unreadable write must throw before that removal can happen.
            check(readValue(account) == value) { "Keychain token verification failed" }
        } finally {
            CFRelease(retainedData)
        }
    }

    private fun deleteValue(account: String) {
        val status = withQuery(account) { query -> SecItemDelete(query) }
        if (status != errSecItemNotFound) checkKeychainStatus(status, "delete")
    }

    private fun <T> withQuery(
        account: String,
        vararg attributes: Pair<CFStringRef?, CFTypeRef?>,
        operation: (CFDictionaryRef) -> T
    ): T = memScoped {
        val service = CFBridgingRetain(SERVICE) ?: error("Could not prepare Keychain service")
        val key = CFBridgingRetain(account)
        try {
            checkNotNull(key) { "Could not prepare Keychain account" }
            val entries = mapOf<CFStringRef?, CFTypeRef?>(
                kSecClass to kSecClassGenericPassword,
                kSecAttrService to service,
                kSecAttrAccount to key
            ) + attributes
            withDictionary(entries, operation)
        } finally {
            if (key != null) CFRelease(key)
            CFRelease(service)
        }
    }

    private companion object {
        const val SERVICE = "app.vdvoem.sync"
        const val CURRENT = "device_token"
        const val STAGED = "pending_pair_device_token"
        const val PREFERENCE_KEY = "preference_identity_key"
    }
}

private fun checkKeychainStatus(status: OSStatus, operation: String) {
    check(status == errSecSuccess) { "Keychain $operation failed (OSStatus $status)" }
}

/** Callers retain dynamic values until the dictionary and its operation are finished. */
private fun <T> MemScope.withDictionary(
    entries: Map<CFStringRef?, CFTypeRef?>,
    operation: (CFDictionaryRef) -> T
): T {
    val keys = allocArrayOf(*entries.keys.toTypedArray())
    val values = allocArrayOf(*entries.values.toTypedArray())
    val dictionary = CFDictionaryCreate(
        kCFAllocatorDefault,
        keys.reinterpret(),
        values.reinterpret(),
        entries.size.toLong(),
        null,
        null
    ) ?: error("Could not create Keychain query")
    return try {
        operation(dictionary)
    } finally {
        CFRelease(dictionary)
    }
}

actual fun createTokenVault(context: PlatformContext): TokenVault = IosTokenVault()

private class IosSyncScheduling(
    private val engine: SyncEngine,
    private val settingsStore: SyncSettingsStore
) : SyncScheduling {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    override fun schedulePeriodic() = Unit
    override fun cancelPeriodic() = Unit
    override fun syncNow() = scheduleSync()

    /** Автоматические запуски соблюдают выключатель; ручной SyncController.syncNow идёт в engine. */
    private fun scheduleSync() {
        scope.launch {
            val settings = settingsStore.current()
            if (!settings.enabled || !settings.isConfigured) return@launch
            engine.syncOnce()
        }
    }
}

actual fun createSyncScheduling(context: PlatformContext, engine: SyncEngine): SyncScheduling =
    IosSyncScheduling(engine, KoinPlatform.getKoin().get())

private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData.create(bytes = null, length = 0uL)
    else usePinned { pinned -> NSData.create(bytes = pinned.addressOf(0), length = size.toULong()) }

private fun NSData.toByteArray(): ByteArray {
    check(length <= Int.MAX_VALUE.toULong()) { "Keychain token is too large" }
    return ByteArray(length.toInt()).also { output ->
        if (output.isNotEmpty()) output.usePinned { pinned -> memcpy(pinned.addressOf(0), bytes, length) }
    }
}
