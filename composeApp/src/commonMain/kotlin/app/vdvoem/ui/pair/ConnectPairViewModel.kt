package app.vdvoem.ui.pair

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.vdvoem.core.domain.model.Pair
import app.vdvoem.core.domain.repository.PairRepository
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncException
import app.vdvoem.core.sync.SyncResult
import app.vdvoem.core.sync.SyncSettings
import app.vdvoem.core.sync.SyncStatus
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

internal suspend fun MutableStateFlow<ConnectState>.leaveConnectedPair(leave: suspend () -> Unit) {
    val connected = value as? ConnectState.Connected ?: return
    if (connected.leaving || !compareAndSet(connected, connected.copy(leaving = true, leaveFailure = null))) return
    val failure = try {
        leave()
        null
    } catch (cancelled: CancellationException) {
        update { current ->
            when (current) {
                is ConnectState.Connected -> current.copy(leaving = false)
                is ConnectState.Form -> current.copy(busy = false)
                is ConnectState.Created -> current
            }
        }
        throw cancelled
    } catch (_: SyncException) {
        LeaveFailure.Server
    } catch (_: Exception) {
        LeaveFailure.Local
    }
    update { current ->
        when {
            current is ConnectState.Created -> current
            current is ConnectState.Connected && current.pairId != connected.pairId -> current
            current is ConnectState.Connected && failure == LeaveFailure.Local ->
                current.copy(leaving = false, leaveFailure = failure)
            current is ConnectState.Form -> current.copy(busy = false, leaveFailure = failure)
            else -> connected.disconnected(failure)
        }
    }
}

private fun ConnectState.Connected.disconnected(failure: LeaveFailure?) = ConnectState.Form(
    serverUrl = serverUrl, nameA = nameA, nameB = nameB,
    sinceMillis = sinceMillis.takeIf { it > 0 } ?: Dates.startOfDay(Dates.today()),
    leaveFailure = failure
)

internal class PairConnection(
    val settings: Flow<SyncSettings>,
    val status: Flow<SyncStatus>,
    val currentSettings: suspend () -> SyncSettings,
    val setServerUrl: suspend (String) -> Unit,
    val createPair: suspend (String, String, Long, Long?, Long?) -> SyncResult,
    val joinPair: suspend (String) -> SyncResult,
    val syncNow: suspend () -> SyncResult,
    val leavePair: suspend () -> Unit
)

class ConnectPairViewModel internal constructor(
    private val connection: PairConnection,
    private val pairRepository: PairRepository
) : ViewModel() {
    constructor(controller: SyncController, pairRepository: PairRepository) : this(
        PairConnection(controller.settings, controller.status, controller::currentSettings,
            controller::setServerUrl, controller::createPair, controller::joinPair,
            controller::syncNow, controller::leavePair), pairRepository
    )

    private val _state = MutableStateFlow<ConnectState>(ConnectState.Form())
    val state: StateFlow<ConnectState> = _state.asStateFlow()
    private var editedNameA = false
    private var editedNameB = false
    private var editedSince = false
    private var latestPair: Pair? = null

    init {
        // Уже настроенная локально пара — подсказка для полей создания.
        viewModelScope.launch {
            val local = runCatching { pairRepository.current() }.getOrNull() ?: return@launch
            _state.update { current ->
                if (current !is ConnectState.Form || current.busy) return@update current
                current.copy(
                    nameA = if (editedNameA) current.nameA else local.nameA.takeUnless { it == DEFAULT_NAME_A }.orEmpty(),
                    nameB = if (editedNameB) current.nameB else local.nameB.takeUnless { it == DEFAULT_NAME_B }.orEmpty(),
                    sinceMillis = local.sinceMillis.takeIf { !editedSince && it > 0 } ?: current.sinceMillis
                )
            }
        }
        // Пара уже подключена — сразу показываем её, а не форму создания.
        viewModelScope.launch {
            combine(connection.settings, pairRepository.observe(), connection.status) { settings, pair, status ->
                Triple(settings, pair, status)
            }.collect { (settings, pair, status) ->
                latestPair = pair
                val current = _state.value
                if (current is ConnectState.Created) return@collect
                if (!settings.isConfigured) {
                    if (current is ConnectState.Connected) {
                        _state.value = current.disconnected(current.leaveFailure).copy(busy = current.leaving)
                    }
                    return@collect
                }
                val base = (current as? ConnectState.Connected)?.takeIf { it.pairId == settings.pairId }
                _state.value = ConnectState.Connected(
                    serverUrl = settings.serverUrl,
                    pairId = settings.pairId,
                    inviteCode = settings.inviteCode.ifBlank { base?.inviteCode.orEmpty() },
                    syncEnabled = settings.enabled,
                    syncing = status is SyncStatus.Running,
                    lastSyncMillis = base?.lastSyncMillis ?: 0L,
                    error = (status as? SyncStatus.Error)?.message,
                    leaveFailure = base?.leaveFailure,
                    leaving = base?.leaving == true
                ).withProfile(pair)
            }
        }
    }

    fun onServerChange(value: String) {
        _state.update { current ->
            if (current is ConnectState.Form) current.copy(serverUrl = value, error = null) else current
        }
    }

    fun onInviteCodeChange(value: String) {
        _state.update { current ->
            if (current is ConnectState.Form) {
                current.copy(inviteCode = ConnectState.normalizeInviteCode(value), error = null)
            } else {
                current
            }
        }
    }

    fun onNamesChange(nameA: String, nameB: String) {
        val form = _state.value as? ConnectState.Form ?: return
        if (form.nameA != nameA) editedNameA = true
        if (form.nameB != nameB) editedNameB = true
        _state.update { current ->
            if (current is ConnectState.Form) current.copy(nameA = nameA, nameB = nameB, error = null) else current
        }
    }

    fun onSinceChange(value: Long) {
        editedSince = true
        _state.update { current ->
            if (current is ConnectState.Form) current.copy(sinceMillis = value, error = null) else current
        }
    }

    fun createPair() {
        val form = _state.value as? ConnectState.Form ?: return
        if (form.busy) return
        if (form.serverUrl.isBlank()) {
            _state.value = form.copy(error = "Укажите адрес сервера")
            return
        }
        if (!_state.compareAndSet(form, form.copy(busy = true, error = null))) return
        viewModelScope.launch {
            connection.setServerUrl(form.serverUrl)
            val localPair = runCatching { pairRepository.current() }.getOrNull()
            val res = connection.createPair(
                form.nameA.trim().ifBlank { localPair?.nameA ?: DEFAULT_NAME_A },
                form.nameB.trim().ifBlank { localPair?.nameB ?: DEFAULT_NAME_B },
                validSince(form, localPair),
                localPair?.birthdayA,
                localPair?.birthdayB
            )
            when (val result = res) {
                is SyncResult.Success -> {
                    val settings = connection.currentSettings()
                    _state.value = ConnectState.Created(
                        pairId = settings.pairId,
                        inviteCode = settings.inviteCode
                    )
                }
                is SyncResult.Error -> _state.value =
                    form.copy(busy = false, error = result.message)
                SyncResult.NotConfigured -> _state.value =
                    form.copy(busy = false, error = "Проверьте адрес сервера")
            }
        }
    }

    fun join(code: String? = null) {
        val initial = _state.value as? ConnectState.Form ?: return
        if (initial.busy) return
        val inviteCode = ConnectState.normalizeInviteCode(code ?: initial.inviteCode)
        val form = initial.copy(inviteCode = inviteCode)
        if (form.serverUrl.isBlank()) {
            _state.value = form.copy(error = "Укажите адрес сервера")
            return
        }
        if (inviteCode.length < ConnectState.INVITE_CODE_LENGTH) return
        if (!_state.compareAndSet(initial, form.copy(busy = true, error = null))) return
        viewModelScope.launch {
            connection.setServerUrl(form.serverUrl)
            when (val result = connection.joinPair(inviteCode)) {
                is SyncResult.Success -> {
                    val settings = connection.currentSettings()
                    _state.value = ConnectState.Created(
                        pairId = settings.pairId,
                        inviteCode = inviteCode
                    )
                }
                is SyncResult.Error -> _state.value =
                    form.copy(busy = false, error = result.message)
                SyncResult.NotConfigured -> _state.value =
                    form.copy(busy = false, error = "Проверьте адрес сервера")
            }
        }
    }

    /** Ручной проход: тот самый «потянуть, чтобы обновить» с этого экрана. */
    fun syncNow() {
        val current = _state.value as? ConnectState.Connected ?: return
        _state.value = current.copy(syncing = true, error = null)
        viewModelScope.launch {
            val result = connection.syncNow()
            val latest = _state.value as? ConnectState.Connected ?: return@launch
            _state.value = when (result) {
                is SyncResult.Success ->
                    latest.copy(syncing = false, error = null, lastSyncMillis = currentTimeMillis())
                is SyncResult.Error -> latest.copy(syncing = false, error = result.message)
                SyncResult.NotConfigured -> latest.copy(syncing = false, error = "Синхронизация не настроена")
            }
        }
    }

    fun leavePair() {
        viewModelScope.launch {
            _state.leaveConnectedPair { connection.leavePair() }
        }
    }

    /** Экран «Пара создана» → карточка подключённой пары. */
    fun dismissCreated() {
        val current = _state.value as? ConnectState.Created ?: return
        viewModelScope.launch {
            val settings = connection.currentSettings()
            _state.compareAndSet(current, ConnectState.Connected(
                serverUrl = settings.serverUrl,
                pairId = current.pairId,
                syncEnabled = settings.enabled,
                inviteCode = current.inviteCode
            ).withProfile(latestPair))
        }
    }

    private fun ConnectState.Connected.withProfile(pair: Pair?): ConnectState.Connected {
        if (pair == null || pair.id != pairId) return this
        return copy(
            nameA = pair.nameA.takeUnless { it == DEFAULT_NAME_A }.orEmpty(),
            nameB = pair.nameB.takeUnless { it == DEFAULT_NAME_B }.orEmpty(),
            sinceMillis = pair.sinceMillis
        )
    }

    /**
     * Дата начала никогда не должна остаться нулём: сервер отдал бы её как
     * «1 января 1970» и отсчёт в 20 000 дней. Если своей даты нет — берём сегодня.
     */
    private fun validSince(form: ConnectState.Form, local: Pair?): Long = when {
        form.sinceMillis > 0 -> form.sinceMillis
        (local?.sinceMillis ?: 0L) > 0 -> local!!.sinceMillis
        else -> Dates.startOfDay(Dates.today())
    }

    private companion object {
        const val DEFAULT_NAME_A = "Я"
        const val DEFAULT_NAME_B = "Партнёр"
    }
}
