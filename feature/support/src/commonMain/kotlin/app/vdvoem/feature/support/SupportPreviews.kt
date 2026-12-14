package app.vdvoem.feature.support

import androidx.compose.runtime.Composable
import app.vdvoem.core.domain.repository.PairEntry
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.ui.components.VdvoemSurface
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.support.resources.*
import app.vdvoem.feature.support.resources.Res as R
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
private fun previewCards(): SupportCards {
    val guide = SupportGuide(
        answers = mapOf(
            SupportField.SAD to stringResource(R.string.support_sad_hint),
            SupportField.WORDS to stringResource(R.string.support_words_hint)
        ),
        situations = listOf(Situation("custom", stringResource(R.string.support_custom), stringResource(R.string.support_custom_hint)))
    )
    return SupportCards(
        PreferenceAccess("me", "pair", true), PairEntry("id", "support", "{}", "me", "pair", true, 1, 1),
        guide = guide, partner = guide
    )
}

@Preview(name = "Моя памятка", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun MyGuidePreview() {
    VdvoemTheme(darkTheme = false) {
        VdvoemSurface { SupportScreen(SupportState(previewCards()), {}) }
    }
}

@Preview(name = "Памятка партнёра · крупный текст", showBackground = true, widthDp = 320, locale = "en")
@Composable
private fun PartnerGuidePreview() {
    VdvoemTheme(darkTheme = true, appearance = AppearanceSettings(fontScale = 1.5f)) {
        VdvoemSurface { SupportScreen(SupportState(previewCards(), partnerPage = true), {}) }
    }
}

@Preview(name = "Первая ситуация", showBackground = true, widthDp = 320, locale = "ru")
@Composable
private fun EmptyGuidePreview() {
    VdvoemTheme(darkTheme = false) {
        VdvoemSurface { SupportScreen(SupportState(SupportCards(PreferenceAccess("me"))), {}) }
    }
}

@Preview(name = "Выбор темы", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun TopicPickerPreview() {
    VdvoemTheme(darkTheme = false) { SupportScreen(SupportState(previewCards(), choosing = true), {}) }
}

@Preview(name = "Своя ситуация · крупный текст", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun EditorPreview() {
    VdvoemTheme(darkTheme = true, appearance = AppearanceSettings(fontScale = 1.5f)) {
        SupportScreen(SupportState(previewCards(), draft = SupportDraft(id = "custom")), {})
    }
}

@Preview(name = "Личная памятка после выхода из пары", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun LegacyGuidePreview() {
    VdvoemTheme(darkTheme = false) {
        val cards = previewCards()
        val legacy = cards.copy(access = PreferenceAccess("me"), partner = null,
            own = cards.own?.copy(shared = false, pairId = "local"))
        VdvoemSurface { SupportScreen(SupportState(legacy), {}) }
    }
}

@Preview(name = "Сохранение в новой паре", showBackground = true, widthDp = 320, locale = "en")
@Composable
private fun LegacyEditorPreview() {
    VdvoemTheme(darkTheme = true, appearance = AppearanceSettings(fontScale = 1.5f)) {
        val cards = previewCards()
        val legacy = cards.copy(own = cards.own?.copy(shared = false, pairId = "local"))
        val draft = SupportDraft(SupportField.SAD, answer = cards.guide.answers.getValue(SupportField.SAD))
        SupportScreen(SupportState(legacy, draft = draft), {})
    }
}
