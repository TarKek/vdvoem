package app.vdvoem.feature.quizzes

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import org.jetbrains.compose.resources.pluralStringResource
import org.jetbrains.compose.resources.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import org.jetbrains.compose.ui.tooling.preview.Preview
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemButton as Button
import app.vdvoem.core.ui.components.VdvoemOutlinedButton as OutlinedButton
import app.vdvoem.core.ui.components.VdvoemRadioButton as RadioButton
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.controlStyle
import app.vdvoem.core.ui.platform.rememberPlatformActions
import app.vdvoem.core.ui.platform.PlatformBackHandler
import app.vdvoem.core.domain.time.Dates
import app.vdvoem.core.domain.platform.currentTimeMillis
import app.vdvoem.feature.quizzes.guess.GuessEntry
import app.vdvoem.feature.quizzes.guess.GuessGame
import app.vdvoem.feature.quizzes.guess.GuessScreen
import app.vdvoem.feature.quizzes.guess.GuessViewModel
import app.vdvoem.feature.quizzes.resources.*
import app.vdvoem.feature.quizzes.resources.Res as R
import org.koin.compose.viewmodel.koinViewModel

/**
 * Общая точка входа в игру для двоих и обычные тесты.
 */
@Composable
fun QuizzesScreen(
    state: QuizzesUiState,
    onStart: (String) -> Unit,
    onSelectOption: (Int) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    onPrevious: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val quiz = state.activeQuiz
    val outcome = state.outcome
    var guessing by rememberSaveable { mutableStateOf(false) }
    val pages = rememberSaveableStateHolder()
    PlatformBackHandler(enabled = quiz != null) {
        if (!state.saving) {
            if (state.waiting || outcome != null || state.questionIndex == 0) onClose() else onBack()
        }
    }
    when {
        quiz == null -> {
            val guessViewModel: GuessViewModel = koinViewModel()
            val guessState by guessViewModel.state.collectAsStateWithLifecycle()
            pages.SaveableStateProvider(if (guessing) "guess" else "list") {
                if (guessing) {
                    GuessScreen(
                        state = guessState,
                        onSelect = guessViewModel::select,
                        onStart = guessViewModel::start,
                        onAnswer = guessViewModel::answer,
                        onRetry = guessViewModel::load,
                        onExit = { guessing = false },
                        modifier = modifier
                    )
                } else {
                    QuizList(
                        state = state,
                        onStart = onStart,
                        onPrevious = onPrevious,
                        guessGame = guessState.game,
                        onGuess = {
                            guessViewModel.select(guessState.game?.pending?.singleOrNull()?.id)
                            guessing = true
                        },
                        modifier = modifier
                    )
                }
            }
        }

        outcome != null -> QuizResultView(
            outcome = outcome,
            state = state,
            onRetry = onRetry,
            onClose = onClose,
            modifier = modifier
        )

        state.waiting -> QuizWaitingView(quiz, onClose, modifier)

        else -> QuizQuestionView(
            quiz = quiz,
            state = state,
            onSelectOption = onSelectOption,
            onBack = onBack,
            onNext = onNext,
            onExit = onClose,
            modifier = modifier
        )
    }
}

@Composable
private fun QuizList(
    state: QuizzesUiState,
    onStart: (String) -> Unit,
    onPrevious: (String) -> Unit = {},
    guessGame: GuessGame? = null,
    onGuess: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var lastQuizId by rememberSaveable { mutableStateOf<String?>(null) }
    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = VdvoemSpacing.screenHorizontal,
            end = VdvoemSpacing.screenHorizontal,
            top = VdvoemSpacing.sm,
            bottom = VdvoemSpacing.listBottom
        ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
    ) {
        item(key = "guess") {
            GuessEntry(game = guessGame, onOpen = onGuess)
        }

        item(key = "hero") {
            QuizzesHero(state)
        }

        item(key = "header") {
            SectionHeader(
                title = stringResource(R.string.quizzes_section_list),
                modifier = Modifier.padding(top = VdvoemSpacing.sm)
            )
        }

        items(
            count = QuizCatalog.quizzes.size,
            key = { index -> QuizCatalog.quizzes[index].id }
        ) { index ->
            val quiz = QuizCatalog.quizzes[index]
            val start = {
                lastQuizId = quiz.id
                onStart(quiz.id)
            }
            QuizCard(quiz, state, start)
            if (quiz.id in state.previousResults) {
                TextButton(onClick = { onPrevious(quiz.id) }, enabled = !state.saving) {
                    Text(stringResource(R.string.quizzes_previous_result))
                }
            }
            if (lastQuizId == quiz.id) {
                SaveFeedback(state, start)
            }
        }
    }
}

@Composable
private fun QuizzesHero(state: QuizzesUiState) {
    VdvoemCard(containerColor = MaterialTheme.colorScheme.tertiaryContainer) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                imageVector = Icons.Filled.Star,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.size(VdvoemSizes.iconLg)
            )
            Spacer(modifier = Modifier.size(VdvoemSpacing.sm))
            Text(
                text = stringResource(R.string.quizzes_hero_title),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onTertiaryContainer,
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
        Text(
            text = stringResource(when {
                !state.ready -> R.string.quizzes_loading
                state.connected -> R.string.quizzes_pair_intro
                else -> R.string.quizzes_hero_text
            }),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onTertiaryContainer
        )
    }
}

@Composable
private fun QuizCard(
    quiz: Quiz,
    state: QuizzesUiState,
    onStart: () -> Unit
) {
    val minutes = quiz.estimatedMinutes()
    val enabled = state.ready && !state.saving
    val result = state.results[quiz.id]
    VdvoemCard(onClick = if (enabled) onStart else null) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = stringResource(quiz.titleRes),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
                Text(
                    text = stringResource(quiz.descriptionRes),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
                Text(
                    text = stringResource(
                        R.string.quizzes_quiz_meta,
                        pluralStringResource(
                            R.plurals.quizzes_questions_count,
                            quiz.questions.size,
                            quiz.questions.size
                        ),
                        pluralStringResource(R.plurals.quizzes_minutes, minutes, minutes)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (enabled) {
                Spacer(modifier = Modifier.size(VdvoemSpacing.md))
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = adaptiveContentColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier.size(VdvoemSizes.iconLg)
                )
            }
        }
        if (!state.ready) return@VdvoemCard
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        if (state.connected) {
            Text(
                text = stringResource(when (state.statuses[quiz.id]) {
                    null -> R.string.quizzes_start
                    QuizStatus.PARTNER_STARTED -> R.string.quizzes_partner_started
                    QuizStatus.IN_PROGRESS -> R.string.quizzes_continue
                    QuizStatus.WAITING -> R.string.quizzes_waiting
                    QuizStatus.COMPLETE -> R.string.quizzes_compare
                }),
                style = MaterialTheme.typography.titleSmall,
                color = adaptiveContentColor(MaterialTheme.colorScheme.primary)
            )
        } else if (result != null && result.hasAttempts) {
            InfoPill(text = stringResource(
                R.string.quizzes_best_and_last, result.bestPercent, formatPassedAt(result.passedAt)
            ))
        } else {
            InfoPill(text = stringResource(R.string.quizzes_not_passed))
        }
        if (state.connected && state.statuses[quiz.id] == QuizStatus.COMPLETE) {
            state.partnerScores[quiz.id]?.let { partner ->
                Spacer(Modifier.height(VdvoemSpacing.xs))
                Text(stringResource(R.string.quizzes_partner_best, partner.percent, formatPassedAt(partner.passedAt)),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun QuizQuestionView(
    quiz: Quiz,
    state: QuizzesUiState,
    onSelectOption: (Int) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onExit: () -> Unit,
    modifier: Modifier = Modifier
) {
    val questionIndex = state.questionIndex
    val question = quiz.questions.getOrNull(questionIndex) ?: return
    val selected = state.answers.getOrNull(questionIndex) ?: -1
    var retryOption by rememberSaveable(quiz.id, questionIndex) { mutableStateOf<Int?>(null) }
    var retryBack by rememberSaveable(quiz.id, questionIndex) { mutableStateOf(false) }
    val isLast = questionIndex == quiz.questions.lastIndex
    val isFirst = questionIndex == 0
    // Новый вопрос начинается сверху; поворот сохраняет позицию текущего вопроса.
    val scrollState = rememberSaveable(quiz.id, questionIndex, saver = ScrollState.Saver) {
        ScrollState(0)
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .padding(
                start = VdvoemSpacing.screenHorizontal,
                end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.lg,
                bottom = VdvoemSpacing.listBottom
            ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Text(
                text = stringResource(quiz.titleRes),
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            TextButton(onClick = onExit, enabled = !state.saving) {
                Icon(
                    imageVector = Icons.Filled.Close,
                    contentDescription = null,
                    modifier = Modifier.size(VdvoemSizes.iconMd)
                )
                Spacer(modifier = Modifier.size(VdvoemSpacing.xs))
                Text(stringResource(R.string.quizzes_action_exit))
            }
        }
        Text(
            text = stringResource(
                R.string.quizzes_question_progress,
                questionIndex + 1,
                quiz.questions.size
            ),
            style = MaterialTheme.typography.labelLarge
        )
        LinearProgressIndicator(
            progress = { (questionIndex + 1).toFloat() / quiz.questions.size },
            modifier = Modifier.fillMaxWidth()
        )

        Text(
            text = stringResource(question.textRes),
            style = MaterialTheme.typography.titleLarge,
            modifier = Modifier.padding(top = VdvoemSpacing.sm).semantics { heading() }
        )
        Text(
            text = stringResource(R.string.quizzes_question_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
            question.options.forEachIndexed { index, option ->
                QuizOptionRow(
                    text = stringResource(option.textRes),
                    selected = index == selected,
                    enabled = !state.saving,
                    onClick = {
                        retryOption = index
                        onSelectOption(index)
                    }
                )
            }
        }

        SaveFeedback(state) {
            val option = retryOption
            when {
                option != null -> onSelectOption(option)
                retryBack -> onBack()
                else -> onNext()
            }
        }
        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val minActionWidth = VdvoemSizes.touchTarget * 2 + VdvoemSpacing.xxl
            val columns = if (
                maxWidth / LocalDensity.current.fontScale >= minActionWidth * 2 + VdvoemSpacing.sm
            ) 2 else 1
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                maxItemsInEachRow = columns
            ) {
                OutlinedButton(
                    onClick = {
                        retryOption = null
                        retryBack = true
                        if (isFirst) onExit() else onBack()
                    },
                    enabled = !state.saving,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        stringResource(
                            if (isFirst) R.string.quizzes_action_back_to_list else R.string.quizzes_action_prev
                        )
                    )
                }
                Button(
                    onClick = {
                        retryOption = null
                        retryBack = false
                        onNext()
                    },
                    enabled = selected in question.options.indices && !state.saving,
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = stringResource(
                            when {
                                !isLast -> R.string.quizzes_action_next
                                state.connected -> R.string.quizzes_finish_pair
                                else -> R.string.quizzes_action_finish
                            }
                        )
                    )
                }
            }
        }
    }
}

@Composable
internal fun QuizOptionRow(
    text: String,
    selected: Boolean,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val style = controlStyle()
    VdvoemCard(
        modifier = Modifier.selectable(
            selected = selected,
            role = Role.RadioButton,
            enabled = enabled,
            onClick = onClick
        ).heightIn(min = VdvoemSizes.touchTarget).then(
            if (style.monochrome && selected) {
                Modifier.border(
                    width = VdvoemSizes.borderThin,
                    color = style.content,
                    shape = MaterialTheme.shapes.large
                )
            } else {
                Modifier
            }
        ),
        containerColor = when {
            style.monochrome && selected -> style.container
            selected -> MaterialTheme.colorScheme.secondaryContainer
            else -> MaterialTheme.colorScheme.surfaceContainerLow
        }
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(
                selected = selected,
                enabled = enabled,
                onClick = null
            )
            Spacer(modifier = Modifier.size(VdvoemSpacing.sm))
            Text(
                text = text,
                style = MaterialTheme.typography.bodyLarge,
                color = when {
                    style.monochrome && selected -> style.content
                    selected -> MaterialTheme.colorScheme.onSecondaryContainer
                    else -> MaterialTheme.colorScheme.onSurface
                },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SaveFeedback(state: QuizzesUiState, retry: () -> Unit) {
    if (!state.saving && !state.failed) return
    Column(
        modifier = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite },
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        if (state.saving) {
            Text(stringResource(R.string.quizzes_saving), style = MaterialTheme.typography.bodyMedium)
        } else {
            Text(stringResource(R.string.quizzes_save_failed), color = MaterialTheme.colorScheme.error)
            OutlinedButton(onClick = retry, enabled = state.ready, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.quizzes_repeat_action))
            }
        }
    }
}

@Composable
private fun QuizWaitingView(quiz: Quiz, onClose: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(horizontal = VdvoemSpacing.screenHorizontal)
            .padding(top = VdvoemSpacing.lg, bottom = VdvoemSpacing.listBottom),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        Text(stringResource(quiz.titleRes), style = MaterialTheme.typography.titleMedium)
        VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Text(
                stringResource(R.string.quizzes_waiting),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(stringResource(R.string.quizzes_waiting_text), style = MaterialTheme.typography.bodyLarge)
        }
        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.quizzes_action_back_to_list))
        }
    }
}

@Composable
private fun PairSummary(outcome: QuizOutcome, answers: List<Int>) {
    val questions = outcome.quiz.questions
    val matches = questions.indices.count { outcome.quiz.matches(answers[it], outcome.partnerAnswers[it]) }
    VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
        Text(
            stringResource(R.string.quizzes_matches, matches, questions.size),
            style = MaterialTheme.typography.headlineSmall,
            modifier = Modifier.semantics { heading() }
        )
        Spacer(Modifier.height(VdvoemSpacing.md))
        Text(
            stringResource(R.string.quizzes_you, stringResource(R.string.quizzes_result_percent, outcome.percent)),
            style = MaterialTheme.typography.titleMedium
        )
        val partnerPercent = outcome.quiz.percent(outcome.partnerAnswers)
        Text(
            stringResource(R.string.quizzes_partner, stringResource(R.string.quizzes_result_percent, partnerPercent)),
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(Modifier.height(VdvoemSpacing.sm))
        Text(stringResource(R.string.quizzes_pair_explainer), style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
private fun AnswerComparison(outcome: QuizOutcome, answers: List<Int>) {
    outcome.quiz.questions.forEachIndexed { index, question ->
        val mine = answers[index]
        val partner = outcome.partnerAnswers[index]
        VdvoemCard {
            Text(
                stringResource(if (outcome.quiz.matches(mine, partner)) R.string.quizzes_same else R.string.quizzes_different, index + 1),
                style = MaterialTheme.typography.labelLarge,
                color = adaptiveContentColor(MaterialTheme.colorScheme.primary)
            )
            Spacer(Modifier.height(VdvoemSpacing.xs))
            Text(
                stringResource(question.textRes),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() }
            )
            Spacer(Modifier.height(VdvoemSpacing.sm))
            Text(stringResource(R.string.quizzes_you, stringResource(question.options[mine].textRes)))
            Spacer(Modifier.height(VdvoemSpacing.xs))
            Text(stringResource(R.string.quizzes_partner, stringResource(question.options[partner].textRes)))
        }
    }
}

@Composable
private fun QuizResultView(
    outcome: QuizOutcome,
    state: QuizzesUiState,
    onRetry: () -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val platformActions = rememberPlatformActions()
    val paired = state.connected && outcome.quiz.questions.indices.all { i ->
        val options = outcome.quiz.questions[i].options.indices
        (state.answers.getOrNull(i) ?: -1) in options && (outcome.partnerAnswers.getOrNull(i) ?: -1) in options
    }
    val shareText = stringResource(
        if (paired) R.string.quizzes_share_personal else R.string.quizzes_share_text,
        stringResource(outcome.quiz.titleRes),
        outcome.percent
    )
    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = VdvoemSpacing.screenHorizontal,
                end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.lg,
                bottom = VdvoemSpacing.listBottom
            ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(outcome.quiz.titleRes),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        if (paired) {
            PairSummary(outcome, state.answers)
        } else VdvoemCard(containerColor = MaterialTheme.colorScheme.primaryContainer) {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = stringResource(R.string.quizzes_result_title),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
                Text(
                    text = stringResource(R.string.quizzes_result_percent, outcome.percent),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Text(
                    text = stringResource(
                        R.string.quizzes_result_score,
                        outcome.score,
                        outcome.maxScore
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
                Text(
                    text = stringResource(R.string.quizzes_result_best, outcome.bestPercent),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
                if (outcome.isNewRecord) {
                    Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
                    InfoPill(text = stringResource(R.string.quizzes_result_record))
                }
                Spacer(modifier = Modifier.height(VdvoemSpacing.md))
                Text(
                    text = stringResource(R.string.quizzes_result_explainer),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                    textAlign = TextAlign.Center
                )
            }
        }

        VdvoemCard {
            Text(
                text = stringResource(if (paired) R.string.quizzes_your_meaning else R.string.quizzes_result_meaning),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
            Text(
                text = stringResource(outcome.interpretationRes),
                style = MaterialTheme.typography.bodyLarge
            )
        }

        if (paired) {
            OutlinedButton(onClick = onClose, enabled = !state.saving, modifier = Modifier.fillMaxWidth()) {
                Text(stringResource(R.string.quizzes_action_back_to_list))
            }
            AnswerComparison(outcome, state.answers)
        } else {
            Text(
                text = stringResource(R.string.quizzes_result_saved),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
        }

        OutlinedButton(
            onClick = { platformActions.shareText(shareText) },
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                imageVector = Icons.Filled.Share,
                contentDescription = null,
                modifier = Modifier.size(VdvoemSizes.iconMd)
            )
            Spacer(modifier = Modifier.size(VdvoemSpacing.sm))
            Text(stringResource(R.string.quizzes_action_share))
        }

        if (state.failed || state.saving) {
            SaveFeedback(state, onRetry)
        } else {
            Button(
                onClick = onRetry,
                enabled = state.ready,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(if (outcome.quiz.id in state.previousResults) R.string.quizzes_continue
                    else R.string.quizzes_action_restart))
            }
        }
        OutlinedButton(
            onClick = onClose,
            enabled = !state.saving,
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.quizzes_action_back_to_list))
        }
    }
}

/** Около 30 секунд на вопрос — так подпись «~4 минуты» не обманывает. */
private fun Quiz.estimatedMinutes(): Int =
    ((questions.size + 1) / 2).coerceAtLeast(1)

private fun formatPassedAt(epochMillis: Long): String =
    Dates.format(Dates.toLocalDate(epochMillis)).removeSuffix(" ${Dates.toLocalDate(epochMillis).year}")

@Preview(showBackground = true, backgroundColor = 0xFFFFF8F8)
@Composable
private fun QuizListPreview() {
    VdvoemTheme {
        QuizList(
            state = QuizzesUiState(ready = true, results = mapOf(
                QuizCatalog.COMPATIBILITY_ID to QuizResult(
                    quizId = QuizCatalog.COMPATIBILITY_ID,
                    attempts = listOf(
                        QuizAttempt(percent = 64, passedAt = currentTimeMillis() - 6_000_000),
                        QuizAttempt(percent = 78, passedAt = currentTimeMillis())
                    )
                )
            )),
            onStart = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFFF8F8)
@Preview(name = "Вопрос — горизонтально", showBackground = true, widthDp = 740, heightDp = 360, locale = "ru")
@Composable
private fun QuizQuestionPreview() {
    VdvoemTheme {
        val quiz = QuizCatalog.quizzes[1]
        QuizQuestionView(
            quiz = quiz,
            state = QuizzesUiState(ready = true, connected = true, questionIndex = 2, answers = listOf(0, 1)),
            onSelectOption = {},
            onBack = {},
            onNext = {},
            onExit = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFFFFF8F8)
@Composable
private fun QuizResultPreview() {
    VdvoemTheme {
        val quiz = QuizCatalog.quizzes.first()
        val percent = 78
        QuizResultView(
            state = QuizzesUiState(ready = true),
            outcome = QuizOutcome(
                quiz = quiz,
                score = quiz.maxScore * percent / 100,
                maxScore = quiz.maxScore,
                percent = percent,
                interpretationRes = quiz.interpretationRes(percent),
                passedAt = currentTimeMillis(),
                bestPercent = percent + 8,
                isNewRecord = false
            ),
            onRetry = {},
            onClose = {}
        )
    }
}

@Preview(name = "Ожидание партнёра")
@Composable
private fun QuizWaitingPreview() {
    VdvoemTheme { QuizWaitingView(QuizCatalog.quizzes.first(), {}) }
}

@Preview(name = "Сравнение ответов")
@Composable
private fun QuizComparisonPreview() {
    VdvoemTheme {
        val quiz = QuizCatalog.quizzes.first()
        val answers = quiz.questions.indices.map { it % 2 }
        val percent = quiz.percent(answers)
        QuizResultView(
            state = QuizzesUiState(ready = true, connected = true, answers = answers),
            outcome = QuizOutcome(
                quiz = quiz,
                score = quiz.score(answers),
                maxScore = quiz.maxScore,
                percent = percent,
                interpretationRes = quiz.interpretationRes(percent),
                passedAt = currentTimeMillis(),
                partnerAnswers = List(answers.size) { 0 }
            ),
            onRetry = {},
            onClose = {}
        )
    }
}
