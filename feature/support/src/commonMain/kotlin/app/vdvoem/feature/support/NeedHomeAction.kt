package app.vdvoem.feature.support

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.support.resources.*
import app.vdvoem.feature.support.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview
import org.koin.compose.viewmodel.koinViewModel

private val NeedChoice.label get() = when (this) {
    NeedChoice.LISTEN -> R.string.need_listen
    NeedChoice.HUG -> R.string.need_hug
    NeedChoice.HELP -> R.string.need_help
    NeedChoice.DISTRACT -> R.string.need_distract
    NeedChoice.SPACE -> R.string.need_space
    NeedChoice.STAY -> R.string.need_stay
}

private val NeedChoice.icon get() = when (this) {
    NeedChoice.LISTEN -> Icons.Filled.Hearing
    NeedChoice.HUG -> Icons.Filled.Favorite
    NeedChoice.HELP -> Icons.Filled.VolunteerActivism
    NeedChoice.DISTRACT -> Icons.Filled.Casino
    NeedChoice.SPACE -> Icons.Filled.NightsStay
    NeedChoice.STAY -> Icons.Filled.People
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NeedHomeAction() {
    val model: NeedViewModel = koinViewModel()
    val state by model.state.collectAsStateWithLifecycle()
    var open by rememberSaveable { mutableStateOf(false) }
    NeedSummary(state) { open = true }
    if (open) {
        VdvoemModalBottomSheet(
            onDismissRequest = { open = false },
            sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ) {
            NeedPanel(state, model::load, model::change) { open = false }
        }
    }
}

@Composable
private fun NeedSummary(state: NeedState, open: () -> Unit) {
    val partner = state.needs?.partner
    val mine = state.needs?.mine
    val request = partner ?: mine
    VdvoemCard(onClick = open) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
            Icon(request?.payload?.choice?.icon ?: Icons.Filled.VolunteerActivism, null)
            Column(Modifier.weight(1f)) {
                Text(stringResource(if (partner != null) R.string.need_partner else R.string.need_title),
                    style = MaterialTheme.typography.titleMedium)
                if (request != null) Text(stringResource(request.payload.choice.label))
                if (state.loadingFailed || state.saveFailed) NeedError(state.loadingFailed)
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
        }
    }
}

@Composable
private fun NeedPanel(state: NeedState, retry: () -> Unit, change: (Needs, NeedChange) -> Unit, close: () -> Unit) {
    val needs = state.needs
    Column(
        Modifier.fillMaxWidth().imePadding().verticalScroll(rememberScrollState())
            .padding(horizontal = VdvoemSpacing.screenHorizontal).padding(bottom = VdvoemSpacing.xxl),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        when {
            state.loadingFailed -> {
                NeedError(true)
                VdvoemButton(onClick = retry) { Text(stringResource(R.string.need_retry)) }
            }
            needs == null -> CircularProgressIndicator()
            !needs.connected -> {
                SectionHeader(stringResource(R.string.need_title))
                Text(stringResource(R.string.need_connect))
            }
            else -> {
                if (state.saving) Text(stringResource(R.string.support_saving))
                if (state.saveFailed) NeedError(false)
                needs.partner?.let { partner ->
                    VdvoemCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
                        Text(stringResource(R.string.need_partner), style = MaterialTheme.typography.labelLarge)
                        RequestText(partner)
                        Spacer(Modifier.height(VdvoemSpacing.sm))
                        if (partner.noticed) Text(stringResource(R.string.need_ack_saved))
                        else {
                            Text(stringResource(R.string.need_gentle), style = MaterialTheme.typography.bodyMedium)
                            VdvoemButton(onClick = { change(needs, NeedChange.Notice) }, enabled = !state.saving) {
                                Text(stringResource(R.string.need_ack))
                            }
                        }
                    }
                }
                key(needs.access.pairId, needs.access.ownerDeviceId, needs.mine?.id, needs.mine?.version) {
                    OwnNeed(needs.mine, state.saving) { change(needs, it) }
                }
            }
        }
        VdvoemTextButton(onClick = close) { Text(stringResource(R.string.need_done)) }
    }
}

@Composable
private fun NeedError(read: Boolean) {
    Text(stringResource(if (read) R.string.need_load_error else R.string.need_save_error),
        Modifier.semantics { liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.bodyMedium)
}

@Composable
private fun RequestText(request: NeedRequest) {
    val payload = request.payload
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        Icon(payload.choice.icon, null)
        Text(stringResource(payload.choice.label), style = MaterialTheme.typography.titleMedium)
    }
    if (payload.note.isNotBlank()) Text(payload.note, style = MaterialTheme.typography.bodyLarge)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun OwnNeed(mine: NeedRequest?, saving: Boolean, change: (NeedChange) -> Unit) {
    var editing by rememberSaveable { mutableStateOf(false) }
    var cancel by rememberSaveable { mutableStateOf(false) }
    SectionHeader(stringResource(R.string.need_title))
    if (mine != null && !editing) {
        RequestText(mine)
        if (mine.noticed) Text(stringResource(R.string.need_noticed))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            VdvoemOutlinedButton(onClick = { editing = true }, enabled = !saving) {
                Text(stringResource(R.string.need_edit))
            }
            VdvoemTextButton(onClick = { change(NeedChange.Close) }, enabled = !saving) {
                Text(stringResource(R.string.need_finish))
            }
            VdvoemTextButton(onClick = { cancel = true }, enabled = !saving) {
                Text(stringResource(R.string.need_cancel))
            }
        }
        if (cancel) VdvoemAlertDialog(
            onDismissRequest = { cancel = false },
            text = { Text(stringResource(R.string.need_confirm)) },
            dismissButton = {
                VdvoemTextButton(onClick = { cancel = false }) { Text(stringResource(R.string.need_keep)) }
            },
            confirmButton = {
                VdvoemTextButton(onClick = { cancel = false; change(NeedChange.Close) }, enabled = !saving) {
                    Text(stringResource(R.string.need_cancel))
                }
            }
        )
    } else {
        var note by rememberSaveable { mutableStateOf(mine?.payload?.note.orEmpty()) }
        Text(stringResource(R.string.need_hint), style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            value = note, onValueChange = { note = it }, modifier = Modifier.fillMaxWidth(), enabled = !saving,
            label = { Text(stringResource(R.string.need_note)) }, maxLines = 4,
            isError = note.length > NEED_NOTE_LIMIT,
            supportingText = { Text(stringResource(R.string.need_count, note.length, NEED_NOTE_LIMIT)) }
        )
        Column {
            NeedChoice.entries.forEach { choice ->
                val payload = NeedPayload(choice, note.trim())
                val active = !saving && note.length <= NEED_NOTE_LIMIT && payload != mine?.payload
                Row(
                    Modifier.fillMaxWidth().heightIn(min = VdvoemSizes.minimumTouchTarget)
                        .clickable(enabled = active, role = Role.Button, onClickLabel = stringResource(R.string.need_share)) {
                            change(NeedChange.Share(payload))
                        }.padding(vertical = VdvoemSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
                ) {
                    Icon(choice.icon, null)
                    Text(stringResource(choice.label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (mine?.payload?.choice == choice) Icon(Icons.Filled.Check, stringResource(R.string.need_current))
                }
            }
        }
        if (editing) VdvoemTextButton(onClick = { editing = false }, enabled = !saving) {
            Text(stringResource(R.string.support_cancel))
        }
    }
}

@Preview(name = "Просьба", widthDp = 360, locale = "ru")
@Composable
private fun NeedPickerPreview() {
    VdvoemTheme(darkTheme = false) {
        val state = NeedState(Needs(PreferenceAccess("me", "pair", true)))
        VdvoemSurface { Column { NeedSummary(state) {}; NeedPanel(state, {}, { _, _ -> }) {} } }
    }
}

@Preview(name = "Вдвоём · крупный текст", widthDp = 320, locale = "en")
@Composable
private fun NeedPartnerPreview() {
    VdvoemTheme(darkTheme = true, appearance = AppearanceSettings(fontScale = 1.5f)) {
        val needs = Needs(PreferenceAccess("me", "pair", true),
            NeedRequest("a", 1, NeedPayload(NeedChoice.STAY, ""), noticed = true),
            NeedRequest("b", 1, NeedPayload(NeedChoice.LISTEN, "")))
        VdvoemSurface { NeedPanel(NeedState(needs), {}, { _, _ -> }) {} }
    }
}
