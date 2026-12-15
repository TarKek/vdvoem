package app.vdvoem.ui.pair

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Share
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import app.vdvoem.core.ui.components.VdvoemDatePickerDialog as DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.vdvoem.platform.rememberAppPlatform
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.resources.*
import app.vdvoem.resources.Res as R
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemAlertDialog
import app.vdvoem.core.ui.components.VdvoemButton as Button
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemOutlinedButton as OutlinedButton
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import kotlinx.coroutines.delay

/**
 * Онбординг синхронизации: один общий сервер и код приглашения на двоих.
 *
 * Экран не ходит в сеть сам — адрес и код меняются через колбэки, а результат
 * приходит в [ConnectState]. В режиме [ConnectState.Created] показываем код,
 * который партнёр введёт у себя.
 *
 * @param onCancel закрывает экран на любом шаге (в том числе после создания пары).
 */
@Composable
fun ConnectPairScreen(
    state: ConnectState,
    onServerChange: (String) -> Unit,
    onInviteCodeChange: (String) -> Unit,
    onNamesChange: (String, String) -> Unit,
    onSinceChange: (Long) -> Unit,
    onCreatePair: () -> Unit,
    onJoin: (String) -> Unit,
    onSyncNow: () -> Unit = {},
    onEnableSync: () -> Unit = {},
    onLeavePair: () -> Unit = {},
    onCancel: () -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    val scroll = rememberScrollState()
    val warning = when (state) {
        is ConnectState.Form -> state.leaveFailure
        is ConnectState.Connected -> state.leaveFailure
        is ConnectState.Created -> null
    }
    LaunchedEffect(warning) {
        if (warning != null) scroll.scrollTo(0)
    }
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scroll)
            .pointerInput(focusManager) {
                detectTapGestures(onTap = { focusManager.clearFocus() })
            }
            .padding(
                start = VdvoemSpacing.screenHorizontal,
                end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.sm,
                bottom = VdvoemSpacing.listBottom
            ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        warning?.let { LeaveWarning(it) }
        if (state !is ConnectState.Connected) HeroCard()

        when (state) {
            is ConnectState.Form -> FormContent(
                state = state,
                onServerChange = onServerChange,
                onInviteCodeChange = onInviteCodeChange,
                onNamesChange = onNamesChange,
                onSinceChange = onSinceChange,
                onCreatePair = onCreatePair,
                onJoin = onJoin,
                onCancel = onCancel
            )

            is ConnectState.Created -> CreatedContent(
                state = state,
                onCancel = onCancel
            )

            is ConnectState.Connected -> ConnectedContent(
                state = state,
                onSyncNow = onSyncNow,
                onEnableSync = onEnableSync,
                onLeavePair = onLeavePair,
                onCancel = onCancel
            )
        }
    }
}

/** Верхняя карточка с назначением экрана. */
@Composable
private fun HeroCard() {
    VdvoemCard {
        Row(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            Icon(
                imageVector = Icons.Filled.Share,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(VdvoemSizes.iconMd)
            )
            Text(
                text = stringResource(R.string.connect_hero_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
        Text(
            text = stringResource(R.string.connect_hero_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun LeaveWarning(failure: LeaveFailure) {
    Text(
        text = stringResource(when (failure) {
            LeaveFailure.Server -> R.string.connect_leave_unconfirmed
            LeaveFailure.Local -> R.string.connect_leave_failed
        }),
        style = MaterialTheme.typography.bodyMedium,
        color = adaptiveContentColor(MaterialTheme.colorScheme.error)
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FormContent(
    state: ConnectState.Form,
    onServerChange: (String) -> Unit,
    onInviteCodeChange: (String) -> Unit,
    onNamesChange: (String, String) -> Unit,
    onSinceChange: (Long) -> Unit,
    onCreatePair: () -> Unit,
    onJoin: (String) -> Unit,
    onCancel: () -> Unit
) {
    val canJoin = !state.busy &&
        state.inviteCode.length == ConnectState.INVITE_CODE_LENGTH
    var showDatePicker by rememberSaveable { mutableStateOf(false) }

    VdvoemCard {
        Text(
            text = stringResource(R.string.connect_create_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        OutlinedTextField(
            value = state.serverUrl,
            onValueChange = onServerChange,
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            singleLine = true,
            label = { Text(stringResource(R.string.connect_server_label)) },
            placeholder = { Text(stringResource(R.string.connect_server_hint)) },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Uri,
                imeAction = ImeAction.Next
            )
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(R.string.connect_server_text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.md))
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
        ) {
            OutlinedTextField(
                value = state.nameA,
                onValueChange = { onNamesChange(it, state.nameB) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
                singleLine = true,
                label = { Text(stringResource(R.string.pair_field_you)) }
            )
            OutlinedTextField(
                value = state.nameB,
                onValueChange = { onNamesChange(state.nameA, it) },
                modifier = Modifier.fillMaxWidth(),
                enabled = !state.busy,
                singleLine = true,
                label = { Text(stringResource(R.string.pair_field_partner)) }
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        OutlinedButton(
            onClick = { showDatePicker = true },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy
        ) {
            Text(
                text = stringResource(
                    R.string.pair_since_value,
                    Dates.format(Dates.toLocalDate(state.sinceMillis))
                )
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.lg))
        Button(
            onClick = onCreatePair,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm),
            enabled = !state.busy && state.serverUrl.isNotBlank()
        ) {
            Text(stringResource(R.string.connect_create))
        }
    }

    SectionHeader(
        title = stringResource(R.string.connect_join_title),
        modifier = Modifier.padding(top = VdvoemSpacing.sm)
    )

    VdvoemCard {
        Text(
            text = stringResource(R.string.connect_join_text),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        OutlinedTextField(
            value = state.inviteCode,
            onValueChange = { raw -> onInviteCodeChange(ConnectState.normalizeInviteCode(raw)) },
            modifier = Modifier.fillMaxWidth(),
            enabled = !state.busy,
            singleLine = true,
            label = { Text(stringResource(R.string.connect_code_hint)) },
            supportingText = {
                Text(
                    text = stringResource(
                        R.string.connect_code_counter,
                        state.inviteCode.length,
                        ConnectState.INVITE_CODE_LENGTH
                    )
                )
            },
            keyboardOptions = KeyboardOptions(
                keyboardType = KeyboardType.Ascii,
                capitalization = KeyboardCapitalization.Characters,
                imeAction = ImeAction.Done
            )
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.md))
        Button(
            onClick = { onJoin(state.inviteCode) },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm),
            enabled = canJoin
        ) {
            Text(stringResource(R.string.connect_join))
        }
    }

    if (state.busy) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            CircularProgressIndicator(
                modifier = Modifier.size(VdvoemSizes.iconLg),
                strokeWidth = VdvoemSpacing.xxs
            )
            Spacer(modifier = Modifier.width(VdvoemSpacing.sm))
            Text(
                text = stringResource(R.string.connect_busy),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    state.error?.let { message ->
        if (message.isNotBlank()) {
            Text(
                text = message,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = adaptiveContentColor(MaterialTheme.colorScheme.error)
            )
        }
    }

    TextButton(
        onClick = onCancel,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm)
    ) {
        Text(stringResource(R.string.pair_cancel))
    }

    if (showDatePicker) {
        val pickerState = rememberDatePickerState(
            initialSelectedDateMillis = Dates.toPickerMillis(state.sinceMillis)
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        pickerState.selectedDateMillis?.let { picked ->
                            onSinceChange(Dates.fromPickerMillis(picked))
                        }
                        showDatePicker = false
                    }
                ) {
                    Text(stringResource(R.string.pair_ok))
                }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) {
                    Text(stringResource(R.string.pair_cancel))
                }
            }
        ) {
            DatePicker(
                state = pickerState,
                modifier = Modifier.verticalScroll(rememberScrollState())
            )
        }
    }
}

/** Пара создана: крупный код, копирование и пояснение, что делать дальше. */
@Composable
private fun CreatedContent(
    state: ConnectState.Created,
    onCancel: () -> Unit
) {
    val platformActions = rememberPlatformActions()
    var copied by rememberSaveable(state.inviteCode) { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }

    VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            text = stringResource(R.string.connect_created_title),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.md))
        Text(
            text = state.inviteCode.chunked(INVITE_CODE_GROUP).joinToString(" "),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.displaySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(R.string.connect_created_text),
            modifier = Modifier.fillMaxWidth(),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f),
            textAlign = TextAlign.Center
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.lg))
        Button(
            onClick = {
                platformActions.copyText(state.inviteCode)
                copied = true
            },
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm)
        ) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
            Spacer(modifier = Modifier.width(VdvoemSpacing.sm))
            Text(
                stringResource(
                    if (copied) R.string.connect_copied else R.string.connect_copy
                )
            )
        }
    }

    TextButton(
        onClick = onCancel,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm)
    ) {
        Text(stringResource(R.string.connect_done))
    }
}

@Composable
private fun BackgroundDeliveryCard(syncEnabled: Boolean, onEnableSync: () -> Unit) {
    val platform = rememberAppPlatform()
    val lifecycleState by LocalLifecycleOwner.current.lifecycle.currentStateFlow.collectAsState()
    var allowed by remember(platform) { mutableStateOf<Boolean?>(null) }
    var exempt by remember(platform) { mutableStateOf(false) }
    LaunchedEffect(platform, lifecycleState) {
        if (lifecycleState == Lifecycle.State.RESUMED) {
            exempt = platform.backgroundNotificationsEnabled()
            allowed = platform.partnerNotificationsAllowed()
        }
    }
    val restricted = platform.backgroundNotificationsSupported() && !exempt
    val message = when {
        !syncEnabled -> R.string.connect_notifications_sync_off
        allowed == false -> R.string.connect_notifications_blocked
        !platform.backgroundNotificationsSupported() -> R.string.connect_notifications_ios
        restricted -> R.string.connect_background_text
        else -> R.string.connect_background_ok
    }

    VdvoemCard {
        SectionHeader(title = stringResource(R.string.connect_background_title))
        Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
        Text(
            text = stringResource(message),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val action = when {
            !syncEnabled -> R.string.connect_enable_sync to onEnableSync
            allowed == false -> R.string.connect_notifications_settings to platform::openNotificationSettings
            allowed == true && restricted -> R.string.connect_background_action to platform::requestBackgroundNotifications
            else -> null
        }
        if (action != null) {
            Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
            OutlinedButton(
                onClick = action.second,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = VdvoemSpacing.huge)
            ) {
                Text(stringResource(action.first))
            }
        }
    }
}


/**
 * Пара уже подключена: показываем состав пары, код для второго телефона,
 * ручную синхронизацию и выход из пары. Раньше здесь снова была форма создания —
 * из-за этого можно было случайно завести вторую пару и потерять данные партнёра.
 */
@Composable
private fun ConnectedContent(
    state: ConnectState.Connected,
    onSyncNow: () -> Unit,
    onEnableSync: () -> Unit,
    onLeavePair: () -> Unit,
    onCancel: () -> Unit
) {
    val platformActions = rememberPlatformActions()
    var copied by rememberSaveable(state.inviteCode) { mutableStateOf(false) }
    var confirmLeave by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(copied) {
        if (copied) {
            delay(COPIED_FEEDBACK_MS)
            copied = false
        }
    }

    VdvoemCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = adaptiveContentColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.size(VdvoemSizes.iconMd)
            )
            Spacer(modifier = Modifier.width(VdvoemSpacing.sm))
            Text(
                text = stringResource(R.string.connect_connected_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(
                R.string.connect_connected_names,
                state.nameA.ifBlank { stringResource(R.string.connect_connected_name_a) },
                state.nameB.ifBlank { stringResource(R.string.connect_connected_name_b) }
            ),
            style = MaterialTheme.typography.bodyLarge
        )
        if (state.sinceMillis > 0) {
            Spacer(modifier = Modifier.height(VdvoemSpacing.xxs))
            Text(
                text = stringResource(
                    R.string.connect_connected_since,
                    Dates.format(Dates.toLocalDate(state.sinceMillis))
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.xxs))
        Text(
            text = state.serverUrl,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (state.inviteCode.isNotBlank()) {
        VdvoemCard {
            SectionHeader(title = stringResource(R.string.connect_invite_title))
            Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            Text(
                text = state.inviteCode.chunked(INVITE_CODE_GROUP).joinToString(" "),
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            Text(
                text = stringResource(R.string.connect_invite_text),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
            OutlinedButton(
                onClick = {
                    platformActions.copyText(state.inviteCode)
                    copied = true
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = VdvoemSpacing.huge)
            ) {
                Text(
                    stringResource(if (copied) R.string.connect_copied else R.string.connect_copy)
                )
            }
        }
    }

    VdvoemCard {
        Button(
            onClick = onSyncNow,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm),
            enabled = !state.syncing
        ) {
            if (state.syncing) {
                CircularProgressIndicator(
                    modifier = Modifier.size(VdvoemSizes.iconSm),
                    strokeWidth = VdvoemSpacing.xxs
                )
                Spacer(modifier = Modifier.width(VdvoemSpacing.sm))
            }
            Text(
                stringResource(
                    if (state.syncing) R.string.connect_syncing else R.string.connect_sync_now
                )
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
        Text(
            text = stringResource(R.string.connect_sync_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    BackgroundDeliveryCard(state.syncEnabled, onEnableSync)

    state.error?.let { message ->
        if (message.isNotBlank()) {
            Text(
                text = message,
                modifier = Modifier.fillMaxWidth(),
                style = MaterialTheme.typography.bodySmall,
                color = adaptiveContentColor(MaterialTheme.colorScheme.error)
            )
        }
    }

    TextButton(
        onClick = onCancel,
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = VdvoemSpacing.huge + VdvoemSpacing.sm)
    ) {
        Text(stringResource(R.string.connect_done))
    }

    TextButton(
        onClick = { confirmLeave = true },
        enabled = !state.leaving,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            text = stringResource(R.string.connect_leave),
            color = adaptiveContentColor(MaterialTheme.colorScheme.error)
        )
    }

    if (confirmLeave) {
        VdvoemAlertDialog(
            onDismissRequest = { confirmLeave = false },
            title = { Text(stringResource(R.string.connect_leave_title)) },
            text = { Text(stringResource(R.string.connect_leave_text)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmLeave = false
                        onLeavePair()
                    }
                ) {
                    Text(stringResource(R.string.connect_leave_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmLeave = false }) {
                    Text(stringResource(R.string.pair_cancel))
                }
            }
        )
    }
}

/** Код читаемее группами по 4 символа, копируется всегда без пробелов. */
private const val INVITE_CODE_GROUP = 4

/** Сколько держим подпись «Скопировано». */
private const val COPIED_FEEDBACK_MS = 2_000L

@Preview(showBackground = true, backgroundColor = 0xFFFFF8F8, locale = "ru")
@Preview(showBackground = true, locale = "ru", name = "Dark")
@Preview(showBackground = true, widthDp = 360, locale = "ru", name = "Шрифт 2×")
@Composable
private fun ConnectPairFormPreview() {
    VdvoemTheme {
        ConnectPairScreen(
            state = ConnectState.Form(
                leaveFailure = LeaveFailure.Server,
                serverUrl = "https://sync.example.com",
                inviteCode = "AB12"
            ),
            onServerChange = {},
            onInviteCodeChange = {},
            onNamesChange = { _, _ -> },
            onSinceChange = {},
            onCreatePair = {},
            onJoin = {},
            onCancel = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFFF8F8, locale = "ru")
@Composable
private fun ConnectPairBusyPreview() {
    VdvoemTheme {
        ConnectPairScreen(
            state = ConnectState.Form(
                serverUrl = "https://sync.example.com",
                inviteCode = "AB12CD34",
                busy = true
            ),
            onServerChange = {},
            onInviteCodeChange = {},
            onNamesChange = { _, _ -> },
            onSinceChange = {},
            onCreatePair = {},
            onJoin = {},
            onCancel = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFFF8F8, locale = "ru")
@Composable
private fun ConnectPairCreatedPreview() {
    VdvoemTheme {
        ConnectPairScreen(
            state = ConnectState.Created(
                pairId = "pair-preview",
                inviteCode = "AB12CD34"
            ),
            onServerChange = {},
            onInviteCodeChange = {},
            onNamesChange = { _, _ -> },
            onSinceChange = {},
            onCreatePair = {},
            onJoin = {},
            onCancel = {}
        )
    }
}
