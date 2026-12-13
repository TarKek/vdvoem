package app.vdvoem.feature.quizzes.guess

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.People
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Density
import app.vdvoem.core.domain.repository.PreferenceAccess
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.ui.components.*
import app.vdvoem.core.ui.platform.PlatformBackHandler
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.feature.quizzes.QuizOptionRow
import app.vdvoem.feature.quizzes.resources.*
import app.vdvoem.feature.quizzes.resources.Res as R
import org.jetbrains.compose.resources.StringResource
import org.jetbrains.compose.resources.stringArrayResource
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun GuessEntry(game: GuessGame?, onOpen: () -> Unit) {
    val status = when {
        game == null -> R.string.guess_play
        game.pending.any { it.mine == null } -> R.string.guess_turn
        game.pending.isNotEmpty() -> R.string.guess_waiting
        game.history.isNotEmpty() -> R.string.guess_results
        else -> R.string.guess_play
    }
    VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer, onClick = onOpen) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
            Icon(Icons.Filled.People, contentDescription = null, modifier = Modifier.size(VdvoemSizes.iconLg))
            Text(stringResource(R.string.guess_title), Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null)
        }
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(stringResource(R.string.guess_intro), style = MaterialTheme.typography.bodyMedium)
        Spacer(Modifier.height(VdvoemSpacing.sm))
        InfoPill(stringResource(status))
    }
}

@Composable
internal fun GuessScreen(
    state: GuessUiState,
    onSelect: (String?) -> Unit,
    onStart: (GuessCategory?) -> Unit,
    onAnswer: (String, GuessAnswer) -> Unit,
    onRetry: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val game = state.game
    val round = game?.round(state.selectedId)
    val pages = rememberSaveableStateHolder()
    var categoryName by rememberSaveable { mutableStateOf<String?>(null) }
    val category = GuessCategory.entries.find { it.name == categoryName }
    val back = { if (round != null) onSelect(null) else onExit() }
    PlatformBackHandler(onBack = back)
    val padding = PaddingValues(
        start = VdvoemSpacing.screenHorizontal, end = VdvoemSpacing.screenHorizontal,
        top = VdvoemSpacing.sm, bottom = VdvoemSpacing.listBottom
    )
    val layout = modifier.fillMaxSize().imePadding()
    if (game != null && round != null) {
        val page = when {
            round.result != null -> "result"
            round.mine != null -> "wait"
            else -> "play:${round.id}"
        }
        // Храним черновики раздельно, даже если при синхронизации появился ещё один вопрос.
        if (round.mine != null) LaunchedEffect(round.id) { pages.removeState("play:${round.id}") }
        pages.SaveableStateProvider(page) {
            key(round.id) {
                RoundView(
                    round = round, game = game, state = state,
                    onAnswer = { onAnswer(round.id, it) }, onBack = back,
                    onNext = {
                        val pending = game.pending.firstOrNull { it.id != round.id }
                        if (pending != null) onSelect(pending.id) else onStart(category)
                    },
                    padding = padding, modifier = layout
                )
            }
        }
        return
    }
    pages.SaveableStateProvider("lobby") {
        LazyColumn(
            modifier = layout,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            item { BackButton(stringResource(R.string.quizzes_action_back_to_list), onExit) }
            item {
                SectionHeader(stringResource(R.string.guess_title)) {
                    val last = game?.history?.firstOrNull()
                    if (last != null) {
                        VdvoemTextButton(onClick = { onSelect(last.id) }) {
                            Text(stringResource(R.string.guess_latest))
                        }
                    }
                }
            }
            if (game == null) {
                item {
                    if (state.loadFailed) {
                        EmptyState(
                            icon = Icons.Filled.People, title = stringResource(R.string.guess_load_error),
                            message = stringResource(R.string.guess_retry_hint),
                            actionLabel = stringResource(R.string.guess_retry), onAction = onRetry
                        )
                    } else LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                return@LazyColumn
            }
            if (!game.access.connected) item { Text(stringResource(R.string.guess_offline)) }
            if (game.pending.isEmpty()) {
                if (game.history.isEmpty()) item {
                    Text(stringResource(R.string.guess_rules), style = MaterialTheme.typography.bodyLarge)
                }
                item {
                    CategoryPicker(category, !state.saving) { categoryName = it?.name }
                }
                item {
                    SaveAction(state, if (game.history.isEmpty()) R.string.guess_start else R.string.guess_next) {
                        onStart(category)
                    }
                }
            } else {
                if (game.pending.size > 1) item { Text(stringResource(R.string.guess_several)) }
                items(game.pending, key = { "open:${it.id}" }) { pending ->
                    RoundLink(pending) { onSelect(pending.id) }
                }
            }
            if (game.history.isNotEmpty()) {
                item { SectionHeader(stringResource(R.string.guess_stats, game.history.size)) }
                item { GuessStats(game) }
                item { SectionHeader(stringResource(R.string.guess_history)) }
                items(game.history, key = { it.id }) { completed ->
                    RoundLink(completed) { onSelect(completed.id) }
                }
            }
        }
    }
}

@Composable
private fun BackButton(label: String, onClick: () -> Unit) {
    VdvoemTextButton(onClick = onClick, modifier = Modifier.heightIn(min = VdvoemSizes.touchTarget)) {
        Text(label)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun CategoryPicker(selected: GuessCategory?, enabled: Boolean, onPick: (GuessCategory?) -> Unit) {
    SectionHeader(stringResource(R.string.guess_topic))
    FlowRow(
        modifier = Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        (listOf(null) + GuessCategory.entries).forEach { topic ->
            VdvoemFilterChip(
                selected = selected == topic,
                onClick = { onPick(topic) },
                label = { Text(stringResource(topic?.title ?: R.string.guess_all)) },
                leadingIcon = if (selected == topic) {
                    { Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(VdvoemSizes.iconSm)) }
                } else null,
                enabled = enabled, modifier = Modifier.heightIn(min = VdvoemSizes.touchTarget)
            )
        }
    }
}

@Composable
private fun RoundLink(round: GuessRound, onOpen: () -> Unit) {
    val prompt = stringArrayResource(guessQuestions[round.question]).firstOrNull() ?: return
    val status = when {
        round.result != null -> R.string.guess_show_result
        round.mine != null -> R.string.guess_waiting
        else -> R.string.guess_turn
    }
    VdvoemCard(onClick = onOpen) {
        Text(
            stringResource(
                R.string.guess_round_meta, stringResource(round.category.title),
                if (round.result != null) Dates.format(Dates.toLocalDate(round.updatedAt))
                else stringResource(if (round.startedByMe) R.string.guess_by_me else R.string.guess_by_partner)
            ), style = MaterialTheme.typography.labelLarge
        )
        Spacer(Modifier.height(VdvoemSpacing.xs))
        Text(prompt, style = MaterialTheme.typography.titleMedium)
        Spacer(Modifier.height(VdvoemSpacing.sm))
        InfoPill(stringResource(status), icon = Icons.AutoMirrored.Filled.KeyboardArrowRight)
    }
}

@Composable
private fun GuessStats(game: GuessGame) {
    VdvoemCard {
        val total = game.history.size
        Text(stringResource(R.string.guess_matches, game.matches, total))
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(stringResource(R.string.guess_hits, game.myHits, total))
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(stringResource(R.string.guess_partner_hits, game.partnerHits, total))
    }
}

@Composable
private fun SaveAction(
    state: GuessUiState,
    label: StringResource,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
        if (state.saveFailed) {
            Text(stringResource(R.string.guess_save_error), Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        }
        VdvoemButton(onClick = onClick, enabled = enabled && !state.saving, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(if (state.saving) R.string.guess_saving else label))
        }
    }
}

@Composable
private fun RoundView(
    round: GuessRound,
    game: GuessGame,
    state: GuessUiState,
    onAnswer: (GuessAnswer) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    padding: PaddingValues,
    modifier: Modifier
) {
    val content = stringArrayResource(guessQuestions[round.question])
    if (content.size != 5) {
        Column(modifier = modifier.padding(padding)) {
            BackButton(stringResource(R.string.guess_lobby), onBack)
            LinearProgressIndicator(Modifier.fillMaxWidth())
        }
        return
    }
    val options = content.drop(1)
    var answer by rememberSaveable { mutableIntStateOf(-1) }
    var guess by rememberSaveable { mutableIntStateOf(-1) }
    var predicting by rememberSaveable { mutableStateOf(false) }
    val secondStep = predicting && round.mine == null
    val goBack = { if (secondStep) predicting = false else onBack() }
    PlatformBackHandler(enabled = secondStep, onBack = goBack)
    val other = game.pending.firstOrNull { it.id != round.id }
    key(secondStep) {
        LazyColumn(
            modifier = modifier,
            contentPadding = padding,
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            item {
                BackButton(stringResource(if (secondStep) R.string.guess_change else R.string.guess_lobby), goBack)
            }
            item {
                InfoPill(stringResource(round.category.title))
                Spacer(Modifier.height(VdvoemSpacing.sm))
                Text(content.first(), Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge)
            }
            when {
                round.result != null -> {
                    item { Reveal(round.result, options) }
                    item {
                        SaveAction(state, if (other == null) R.string.guess_next else R.string.guess_continue, onClick = onNext)
                    }
                    item { BackButton(stringResource(R.string.guess_history_action), onBack) }
                }
                round.mine != null -> {
                    item {
                        VdvoemCard(containerColor = MaterialTheme.colorScheme.secondaryContainer) {
                            Text(stringResource(R.string.guess_waiting), Modifier.semantics {
                                heading()
                                liveRegion = LiveRegionMode.Polite
                            }, style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(VdvoemSpacing.sm))
                            Text(stringResource(if (game.access.connected) R.string.guess_return else R.string.guess_offline))
                        }
                    }
                    item {
                        VdvoemCard {
                            Text(stringResource(R.string.guess_own, options[round.mine.answer]))
                            Spacer(Modifier.height(VdvoemSpacing.sm))
                            Text(stringResource(R.string.guess_prediction, options[round.mine.guess]))
                        }
                    }
                    if (other != null && other.mine == null) item {
                        VdvoemButton(onClick = onNext, modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.guess_continue))
                        }
                    }
                    item { BackButton(stringResource(R.string.guess_later), onBack) }
                }
                else -> {
                    item {
                        SectionHeader(stringResource(if (secondStep) R.string.guess_step_two else R.string.guess_step_one))
                        if (secondStep) {
                            Spacer(Modifier.height(VdvoemSpacing.xs))
                            Text(stringResource(R.string.guess_own, options[answer]))
                        }
                    }
                    item {
                        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                            options.forEachIndexed { index, option ->
                                QuizOptionRow(
                                    text = option, selected = index == (if (secondStep) guess else answer),
                                    enabled = !state.saving
                                ) {
                                    if (secondStep) guess = index else answer = index
                                }
                            }
                        }
                    }
                    if (secondStep) {
                        item { Text(stringResource(R.string.guess_lock), style = MaterialTheme.typography.bodyMedium) }
                        item {
                            SaveAction(state, R.string.guess_submit, enabled = guess in options.indices) {
                                onAnswer(GuessAnswer(answer, guess))
                            }
                        }
                    } else item {
                        VdvoemButton(onClick = { predicting = true }, enabled = answer in options.indices,
                            modifier = Modifier.fillMaxWidth()) {
                            Text(stringResource(R.string.guess_predict))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Reveal(result: GuessResult, options: List<String>) {
    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
        VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                stringResource(if (result.matched) R.string.guess_same else R.string.guess_different),
                Modifier.semantics { heading(); liveRegion = LiveRegionMode.Polite }, style = MaterialTheme.typography.titleMedium
            )
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(stringResource(R.string.guess_own, options[result.mine.answer]))
            Text(stringResource(R.string.guess_theirs, options[result.partner.answer]))
        }
        VdvoemCard {
            InfoPill(stringResource(if (result.iGuessed) R.string.guess_hit else R.string.guess_miss))
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(stringResource(R.string.guess_prediction, options[result.mine.guess]))
        }
        VdvoemCard {
            InfoPill(stringResource(if (result.partnerGuessed) R.string.guess_partner_hit else R.string.guess_partner_miss))
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(stringResource(R.string.guess_partner_prediction, options[result.partner.guess]))
        }
        Text(stringResource(if (result.matched) R.string.guess_discuss_same else R.string.guess_discuss_different))
    }
}

@Composable
private fun GuessPreview(roundId: String?) {
    val a = GuessAnswer(1, 2)
    val game = GuessGame(PreferenceAccess("me", "pair", true), listOf(
        GuessRound("first", 9, false, 2L, null, null),
        GuessRound("second", 12, true, 3L, a, null),
        GuessRound("third", 45, true, 1L, a, GuessResult(a, GuessAnswer(2, 3)))
    ))
    GuessScreen(GuessUiState(game, roundId), {}, {}, { _, _ -> }, {}, {})
}

@Preview(name = "Темы и старт")
@Composable
private fun GuessStartPreview() = VdvoemTheme {
    GuessScreen(GuessUiState(GuessGame(PreferenceAccess("me"), emptyList())), {}, {}, { _, _ -> }, {}, {})
}

@Preview(name = "Параллельные раунды", widthDp = 375, heightDp = 800)
@Composable
private fun GuessLobbyPreview() = VdvoemTheme { GuessPreview(null) }

@Preview(name = "Вопрос · шрифт 2×", widthDp = 320, heightDp = 680)
@Composable
private fun GuessQuestionPreview() {
    CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, fontScale = 2f)) {
        VdvoemTheme { GuessPreview("first") }
    }
}

@Preview(name = "Ожидание", widthDp = 740, heightDp = 360, locale = "en")
@Composable
private fun GuessWaitingPreview() = VdvoemTheme(darkTheme = true) { GuessPreview("second") }

@Preview(name = "Итоги")
@Composable
private fun GuessResultPreview() = VdvoemTheme(darkTheme = true) { GuessPreview("third") }
