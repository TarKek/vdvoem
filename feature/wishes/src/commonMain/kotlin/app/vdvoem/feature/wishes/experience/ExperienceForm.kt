package app.vdvoem.feature.wishes.experience

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.ImeAction
import app.vdvoem.core.domain.model.Wish
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.ui.components.VdvoemRadioButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.wishes.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

internal val experienceDraftSaver = listSaver<ExperienceDraft, Any>(
    save = { listOf(it.isExperience, it.details.place, it.details.period, it.details.category) },
    restore = { (enabled, place, period, category) ->
        ExperienceDraft(enabled as Boolean, WishExperience(place as String, period as String, category as String))
    }
)

@Composable
internal fun rememberExperienceDraft(wish: Wish?): MutableState<ExperienceDraft> =
    rememberSaveable(wish?.id, stateSaver = experienceDraftSaver) {
        mutableStateOf(ExperienceDraft(wish?.experience))
    }

/** Встраивается в прокручиваемое содержимое WishDialog. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExperienceForm(
    draft: ExperienceDraft,
    onChange: (ExperienceDraft) -> Unit,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)) {
            Text(
                text = stringResource(Res.string.experience_type),
                style = MaterialTheme.typography.labelLarge,
                color = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
            )
            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                listOf(false, true).forEach { isExperience ->
                    val selected = isExperience == draft.isExperience
                    Row(
                        modifier = Modifier
                            .heightIn(min = VdvoemSizes.touchTarget.coerceAtLeast(VdvoemSizes.minimumTouchTarget))
                            .clip(MaterialTheme.shapes.small)
                            .selectable(selected = selected, role = Role.RadioButton) {
                                focusManager.clearFocus()
                                onChange(draft.copy(isExperience = isExperience))
                            }
                            .padding(horizontal = VdvoemSpacing.xs),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                    ) {
                        VdvoemRadioButton(selected = selected, onClick = null)
                        Text(
                            text = stringResource(
                                if (isExperience) Res.string.experience_label else Res.string.experience_item
                            ),
                            style = MaterialTheme.typography.bodyMedium
                        )
                    }
                }
            }
        }
        if (draft.isExperience) {
            val details = draft.details
            ExperienceField(
                value = details.place,
                label = Res.string.experience_place,
                hint = Res.string.experience_place_hint,
                onChange = { onChange(draft.copy(details = details.copy(place = it))) }
            )
            ExperienceField(
                value = details.period,
                label = Res.string.experience_period,
                hint = Res.string.experience_period_hint,
                onChange = { onChange(draft.copy(details = details.copy(period = it))) }
            )
            ExperienceField(
                value = details.category,
                label = Res.string.experience_category,
                hint = Res.string.experience_category_hint,
                imeAction = ImeAction.Done,
                onChange = { onChange(draft.copy(details = details.copy(category = it))) }
            )
        }
    }
}

@Composable
private fun ExperienceField(
    value: String,
    label: StringResource,
    hint: StringResource,
    imeAction: ImeAction = ImeAction.Next,
    onChange: (String) -> Unit
) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(stringResource(label)) },
        placeholder = { Text(stringResource(hint)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = imeAction),
        keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() })
    )
}
