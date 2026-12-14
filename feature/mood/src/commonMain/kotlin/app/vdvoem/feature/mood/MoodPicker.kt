package app.vdvoem.feature.mood

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.SentimentDissatisfied
import androidx.compose.material.icons.filled.SentimentNeutral
import androidx.compose.material.icons.filled.SentimentSatisfied
import androidx.compose.material.icons.filled.SentimentVeryDissatisfied
import androidx.compose.material.icons.filled.SentimentVerySatisfied
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import app.vdvoem.core.ui.components.VdvoemSurface
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.mood.resources.*
import app.vdvoem.feature.mood.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

internal val Mood.icon get() = when (this) {
    Mood.VERY_LOW -> Icons.Filled.SentimentVeryDissatisfied
    Mood.LOW -> Icons.Filled.SentimentDissatisfied
    Mood.NEUTRAL -> Icons.Filled.SentimentNeutral
    Mood.GOOD -> Icons.Filled.SentimentSatisfied
    Mood.GREAT -> Icons.Filled.SentimentVerySatisfied
}

internal val Mood.label get() = when (this) {
    Mood.VERY_LOW -> R.string.mood_very_low
    Mood.LOW -> R.string.mood_low
    Mood.NEUTRAL -> R.string.mood_neutral
    Mood.GOOD -> R.string.mood_good
    Mood.GREAT -> R.string.mood_great
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MoodPicker(selected: Mood?, enabled: Boolean, onPick: (Mood) -> Unit) {
    val target = maxOf(VdvoemSizes.minimumTouchTarget, VdvoemSizes.touchTarget)
    val gap = VdvoemSpacing.sm
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val count = Mood.entries.size
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            horizontalArrangement = Arrangement.spacedBy(gap, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(gap),
            maxItemsInEachRow = if (maxWidth >= target * count + gap * (count - 1)) count else 3
        ) {
            Mood.entries.forEach { mood ->
                val active = mood == selected
                val colors = MaterialTheme.colorScheme
                VdvoemSurface(
                    shape = CircleShape,
                    color = if (active) colors.primaryContainer else colors.surfaceContainerHighest,
                    border = if (active) BorderStroke(VdvoemSizes.borderThin, LocalContentColor.current) else null
                ) {
                    Box(
                        modifier = Modifier.size(target).selectable(
                            selected = active, enabled = enabled, role = Role.RadioButton, onClick = { onPick(mood) }
                        ),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(mood.icon, stringResource(mood.label), Modifier.size(VdvoemSizes.avatarSm))
                    }
                }
            }
        }
    }
}

@Preview
@Composable
private fun MoodPickerPreview() {
    VdvoemTheme { MoodPicker(Mood.GOOD, true) {} }
}
