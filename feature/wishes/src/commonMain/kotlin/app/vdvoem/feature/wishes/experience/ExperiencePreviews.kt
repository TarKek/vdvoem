package app.vdvoem.feature.wishes.experience

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density
import app.vdvoem.core.domain.model.WishExperience
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemSurface
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import org.jetbrains.compose.ui.tooling.preview.Preview

@Preview(name = "Впечатление · светлая", widthDp = 360, locale = "ru")
@Composable
private fun ExperiencePreview() {
    VdvoemTheme(darkTheme = false) {
        ExperienceSample(WishExperience("Сортавала", "В конце июня", "Путешествия"))
    }
}

@Preview(name = "Experience · dark · 2×", widthDp = 320, locale = "en")
@Composable
private fun ExperienceLargeTextPreview() {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
        VdvoemTheme(darkTheme = true) {
            ExperienceSample(WishExperience("Lake Como", "The first weekend in May", "Travel"))
        }
    }
}

@Preview(name = "Вещь · тёмная", widthDp = 320, locale = "ru")
@Composable
private fun ItemPreview() {
    VdvoemTheme(darkTheme = true) { ExperienceSample(null) }
}

@Composable
private fun ExperienceSample(initial: WishExperience?) {
    var draft by remember { mutableStateOf(ExperienceDraft(initial)) }
    var selected by remember { mutableStateOf(initial != null) }
    VdvoemSurface {
        Column(
            modifier = Modifier.verticalScroll(rememberScrollState()).padding(VdvoemSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            ExperienceFilterChip(selected, { selected = it })
            draft.toExperience()?.let { VdvoemCard { ExperienceCardDetails(it) } }
            ExperienceForm(draft, { draft = it })
        }
    }
}
