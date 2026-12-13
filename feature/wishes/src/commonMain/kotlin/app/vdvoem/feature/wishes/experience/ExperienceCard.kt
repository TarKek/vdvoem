package app.vdvoem.feature.wishes.experience

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Category
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ConfirmationNumber
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.VdvoemFilterChip
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.feature.wishes.resources.*
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringResource

@Composable
internal fun ExperienceFilterChip(
    selected: Boolean,
    onSelectedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    VdvoemFilterChip(
        selected = selected,
        onClick = { onSelectedChange(!selected) },
        label = { Text(stringResource(Res.string.experience_filter)) },
        modifier = modifier.heightIn(min = VdvoemSizes.touchTarget.coerceAtLeast(VdvoemSizes.minimumTouchTarget)),
        leadingIcon = {
            Icon(
                imageVector = if (selected) Icons.Filled.Check else Icons.Filled.ConfirmationNumber,
                contentDescription = null,
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
        }
    )
}

/** Дополнение под названием в обычной WishCard. Метка видна и без заполненных деталей. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExperienceCardDetails(experience: WishExperience?, modifier: Modifier = Modifier) {
    if (experience == null) return
    FlowRow(
        modifier = modifier.fillMaxWidth().padding(top = VdvoemSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        val aligned = Modifier.align(Alignment.CenterVertically)
        InfoPill(
            text = stringResource(Res.string.experience_label),
            icon = Icons.Filled.ConfirmationNumber,
            modifier = aligned
        )
        ExperienceDetail(experience.category, Res.string.experience_category, Icons.Filled.Category, aligned)
        ExperienceDetail(experience.place, Res.string.experience_place, Icons.Filled.LocationOn, aligned)
        ExperienceDetail(experience.period, Res.string.experience_period, Icons.Filled.DateRange, aligned)
    }
}

@Composable
private fun ExperienceDetail(value: String, label: StringResource, icon: ImageVector, modifier: Modifier) {
    if (value.isBlank()) return
    val content = adaptiveContentColor(MaterialTheme.colorScheme.onSurfaceVariant)
    val description = stringResource(Res.string.experience_detail, stringResource(label), value)
    Row(
        modifier = modifier.clearAndSetSemantics { contentDescription = description },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(VdvoemSizes.iconSm),
            tint = content
        )
        Text(text = value, style = MaterialTheme.typography.bodySmall, color = content)
    }
}
