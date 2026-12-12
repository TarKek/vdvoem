package app.vdvoem.feature.settings

import app.vdvoem.core.ui.platform.PlatformBackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import app.vdvoem.core.ui.components.VdvoemAlertDialog as AlertDialog
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBarItem
import app.vdvoem.core.ui.components.VdvoemSurface as Surface
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.resources.StringResource
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import org.jetbrains.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import kotlin.math.abs
import kotlin.math.PI
import kotlin.math.roundToInt
import app.vdvoem.core.domain.settings.AppearanceSettings
import app.vdvoem.core.domain.settings.ColorRole
import app.vdvoem.core.domain.settings.CornerRole
import app.vdvoem.core.domain.settings.ElevationRole
import app.vdvoem.core.domain.settings.SizeRole
import app.vdvoem.core.domain.settings.SpacingRole
import app.vdvoem.core.domain.settings.TypeRole
import app.vdvoem.core.ui.components.InfoPill
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemNavigationBar
import app.vdvoem.core.ui.components.vdvoemNavigationBarItemColors
import app.vdvoem.core.ui.components.VdvoemButton as Button
import app.vdvoem.core.ui.components.VdvoemSlider as Slider
import app.vdvoem.core.ui.components.VdvoemSwitch as Switch
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.ElevationTokens
import app.vdvoem.core.ui.theme.SizeTokens
import app.vdvoem.core.ui.theme.SpacingTokens
import app.vdvoem.core.ui.theme.ThemeChoiceColors
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.adaptiveContentColor
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.controlStyle
import app.vdvoem.core.ui.theme.bottomNavigationContainerColor
import app.vdvoem.feature.settings.resources.*
import app.vdvoem.feature.settings.resources.Res as R

/**
 * Редактор тонкой настройки оформления — «каждый пиксель».
 * Черновик сразу виден в живом предпросмотре; отпускание слайдера и
 * подтверждение диалога сохраняют настройку и применяют её ко всему приложению.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AppearanceEditorScreen(
    appearance: AppearanceSettings,
    colorClipboard: List<Long> = emptyList(),
    onSaveColorToClipboard: (Long) -> Unit = {},
    onChange: (AppearanceSettings) -> Unit,
    onBack: () -> Unit,
    dynamicColor: Boolean = false,
    colorsOnly: Boolean = false,
    initialDarkTheme: Boolean? = null,
    selectedDarkPalette: Boolean? = null,
    onSelectedDarkPaletteChange: (Boolean) -> Unit = {},
    appearanceRollbackVersion: Long = 0L,
    modifier: Modifier = Modifier
) {
    PlatformBackHandler(onBack = onBack)

    // DataStore may emit after the destination first composes; key the draft to the
    // persisted value so the initial placeholder state cannot overwrite saved colors.
    var draft by remember(appearance, appearanceRollbackVersion) { mutableStateOf(appearance) }
    val activeDark = initialDarkTheme ?: (MaterialTheme.colorScheme.background.luminance() < 0.5f)
    var editDark by rememberSaveable(activeDark, selectedDarkPalette) {
        mutableStateOf(selectedDarkPalette ?: activeDark)
    }
    var colorDialogRole by rememberSaveable { mutableStateOf<String?>(null) }
    var colorDialogDark by rememberSaveable { mutableStateOf(false) }
    var confirmResetAll by rememberSaveable { mutableStateOf(false) }

    fun commit(next: AppearanceSettings) {
        draft = next
        onChange(next)
    }

    // The editor background follows the selected light/dark base palette. Color overrides are
    // applied only to the preview and the color panels below, so an edited background cannot
    // make the controls unreadable while it is being edited.
    val editorAppearance = remember(draft) {
        draft.copy(lightColors = emptyMap(), darkColors = emptyMap())
    }
    val panelAppearance = remember(draft, colorsOnly) {
        draft.copy(
            lightColors = draft.lightColors.filterKeys { role ->
                role != ColorRole.BACKGROUND && role != ColorRole.SURFACE &&
                    (!colorsOnly || role in quickPanelColorRoles)
            },
            darkColors = draft.darkColors.filterKeys { role ->
                role != ColorRole.BACKGROUND && role != ColorRole.SURFACE &&
                    (!colorsOnly || role in quickPanelColorRoles)
            }
        )
    }

    val baseSpacing = remember { SpacingTokens() }
    val baseSizes = remember { SizeTokens() }
    val baseType = remember { Typography() }
    val baseElevation = remember { ElevationTokens() }

    VdvoemTheme(
        darkTheme = if (colorsOnly) editDark else activeDark,
        dynamicColor = dynamicColor,
        appearance = if (colorsOnly) editorAppearance else draft
    ) {
        Surface(
            modifier = modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = VdvoemSpacing.screenHorizontal, vertical = VdvoemSpacing.sm),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Row(
                modifier = Modifier.align(Alignment.CenterVertically),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onBack) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = stringResource(R.string.appearance_back)
                    )
                }
                Text(
                    text = stringResource(
                        if (colorsOnly) R.string.appearance_colors_title else R.string.appearance_editor_title
                    ),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .padding(start = VdvoemSpacing.xs)
                )
            }
            TextButton(
                onClick = { confirmResetAll = true },
                contentPadding = PaddingValues(horizontal = VdvoemSpacing.sm)
            ) {
                Text(
                    stringResource(
                        if (colorsOnly) R.string.appearance_reset_section else R.string.appearance_reset_all
                    )
                )
            }
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = VdvoemSpacing.screenHorizontal,
                end = VdvoemSpacing.screenHorizontal,
                top = VdvoemSpacing.sm,
                bottom = VdvoemSpacing.listBottom
            ),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
        ) {
            if (colorsOnly) {
                item(key = "colors_hint") {
                    Text(
                        text = stringResource(R.string.appearance_colors_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            item(key = "preview") {
                if (colorsOnly) {
                    ColorOnlyPreview(
                        appearance = draft,
                        dark = editDark,
                        dynamicColor = dynamicColor
                    )
                } else {
                    AppearancePreview(appearance = draft, dark = editDark, dynamicColor = dynamicColor)
                }
            }

            // --- Цвета: все роли Material 3, отдельно для светлой и тёмной темы ---
            if (!colorsOnly) item(key = "colors_header") {
                SectionWithReset(
                    title = stringResource(R.string.appearance_section_colors),
                    onReset = { commit(draft.copy(lightColors = emptyMap(), darkColors = emptyMap())) }
                )
            }
            item(key = "colors") {
                VdvoemTheme(
                    darkTheme = editDark,
                    dynamicColor = dynamicColor,
                    appearance = panelAppearance
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)) {
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                        ) {
                                FilterChip(
                                    selected = !editDark,
                                    onClick = {
                                        editDark = false
                                        onSelectedDarkPaletteChange(false)
                                    },
                                    label = { Text(stringResource(R.string.appearance_light)) },
                                    leadingIcon = if (!editDark) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(VdvoemSizes.iconSm)
                                            )
                                        }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = ThemeChoiceColors.lightContainer,
                                        labelColor = ThemeChoiceColors.onLightContainer,
                                        iconColor = ThemeChoiceColors.onLightContainer,
                                        selectedContainerColor = ThemeChoiceColors.lightContainer,
                                        selectedLabelColor = ThemeChoiceColors.onLightContainer,
                                        selectedLeadingIconColor = ThemeChoiceColors.onLightContainer
                                    ),
                                    border = BorderStroke(VdvoemSizes.borderThin, ThemeChoiceColors.onLightContainer)
                                )
                                FilterChip(
                                    selected = editDark,
                                    onClick = {
                                        editDark = true
                                        onSelectedDarkPaletteChange(true)
                                    },
                                    label = { Text(stringResource(R.string.appearance_dark)) },
                                    leadingIcon = if (editDark) {
                                        {
                                            Icon(
                                                imageVector = Icons.Default.Check,
                                                contentDescription = null,
                                                modifier = Modifier.size(VdvoemSizes.iconSm)
                                            )
                                        }
                                    } else null,
                                    colors = FilterChipDefaults.filterChipColors(
                                        containerColor = ThemeChoiceColors.darkContainer,
                                        labelColor = ThemeChoiceColors.onDarkContainer,
                                        iconColor = ThemeChoiceColors.onDarkContainer,
                                        selectedContainerColor = ThemeChoiceColors.darkContainer,
                                        selectedLabelColor = ThemeChoiceColors.onDarkContainer,
                                        selectedLeadingIconColor = ThemeChoiceColors.onDarkContainer
                                    ),
                                    border = BorderStroke(VdvoemSizes.borderThin, ThemeChoiceColors.onDarkContainer)
                                )
                        }
                        VdvoemCard {
                            MonochromeControlsCard(
                                checked = draft.monochromeControls,
                                onCheckedChange = { commit(draft.copy(monochromeControls = it)) }
                            )
                            Spacer(modifier = Modifier.height(VdvoemSpacing.md))
                            RoundedBottomNavigationCard(
                                checked = draft.roundedBottomNavigation,
                                onCheckedChange = { commit(draft.copy(roundedBottomNavigation = it)) }
                            )
                            Spacer(modifier = Modifier.height(VdvoemSpacing.md))
                            ModernDesignCard(
                                checked = draft.modernDesign,
                                onCheckedChange = { commit(draft.copy(modernDesign = it)) }
                            )
                        }
                        if (colorsOnly) {
                            VdvoemCard {
                                quickColorGroups.flatMap { it.roles }.forEach { role ->
                                    ColorRoleRow(
                                        role = role,
                                        draft = draft,
                                        dark = editDark,
                                        quickLabel = true,
                                        onClick = {
                                            colorDialogRole = role.name
                                            colorDialogDark = editDark
                                        }
                                    )
                                }
                            }
                        } else {
                            VdvoemCard {
                                ColorRole.entries.forEach { role ->
                                    ColorRoleRow(
                                        role = role,
                                        draft = draft,
                                        dark = editDark,
                                        onClick = {
                                            colorDialogRole = role.name
                                            colorDialogDark = editDark
                                        }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            if (!colorsOnly) {
                // --- Скругления ---
                item(key = "corners_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_corners),
                        onReset = { commit(draft.copy(corners = emptyMap())) }
                    )
                }
                item(key = "corners") {
                    VdvoemCard {
                        CornerRole.entries.forEach { role ->
                            val base = cornerDefault(role)
                            val override = draft.corners[role]
                            val value = override ?: base
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = 0f..48f,
                                valueText = stringResource(R.string.appearance_value_dp, value.toInt()),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(corners = draft.corners + (role to it)) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(corners = draft.corners - role)) }
                            )
                        }
                    }
                }

                // --- Отступы: общий масштаб + каждый токен ---
                item(key = "spacing_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_spacing),
                        onReset = { commit(draft.copy(spacingScale = 1f, spacing = emptyMap())) }
                    )
                }
                item(key = "spacing") {
                    VdvoemCard {
                        ScaleSliderRow(
                            label = stringResource(R.string.appearance_scale_spacing),
                            scale = draft.spacingScale,
                            rangePercent = 50f..200f,
                            onScaleChange = { draft = draft.copy(spacingScale = it) },
                            onFinished = { onChange(draft) },
                            onReset = { commit(draft.copy(spacingScale = 1f)) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = VdvoemSpacing.xs))
                        SpacingRole.entries.forEach { role ->
                            val base = baseSpacing.baseOf(role)
                            val override = draft.spacing[role]
                            val value = override ?: base.value
                            val effective = value * draft.spacingScale
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = if (role == SpacingRole.LIST_BOTTOM) 0f..160f else 0f..64f,
                                valueText = stringResource(R.string.appearance_value_dp, effective.toInt()),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(spacing = draft.spacing + (role to it)) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(spacing = draft.spacing - role)) }
                            )
                        }
                    }
                }

                // --- Размеры: каждый токен ---
                item(key = "sizes_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_sizes),
                        onReset = { commit(draft.copy(sizes = emptyMap())) }
                    )
                }
                item(key = "sizes") {
                    VdvoemCard {
                        SizeRole.entries.forEach { role ->
                            val base = baseSizes.baseOf(role)
                            val override = draft.sizes[role]
                            val value = override ?: base.value
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = if (role == SizeRole.SHEET_MAX) 0f..800f else 0f..128f,
                                valueText = stringResource(R.string.appearance_value_dp, value.toInt()),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(sizes = draft.sizes + (role to it)) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(sizes = draft.sizes - role)) }
                            )
                        }
                    }
                }

                // --- Шрифты: общий масштаб + размер каждого стиля ---
                item(key = "type_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_type),
                        onReset = { commit(draft.copy(fontScale = 1f, typeSizes = emptyMap())) }
                    )
                }
                item(key = "type") {
                    VdvoemCard {
                        ScaleSliderRow(
                            label = stringResource(R.string.appearance_scale_type),
                            scale = draft.fontScale,
                            rangePercent = 75f..150f,
                            onScaleChange = { draft = draft.copy(fontScale = it) },
                            onFinished = { onChange(draft) },
                            onReset = { commit(draft.copy(fontScale = 1f)) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = VdvoemSpacing.xs))
                        TypeRole.entries.forEach { role ->
                            val base = baseType.baseOf(role).fontSize.value
                            val override = draft.typeSizes[role]
                            val value = override ?: base
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = 8f..64f,
                                valueText = stringResource(R.string.appearance_value_sp, value.toInt()),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(typeSizes = draft.typeSizes + (role to it)) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(typeSizes = draft.typeSizes - role)) }
                            )
                        }
                    }
                }

                // --- Насыщенность шрифтов по стилям ---
                item(key = "type_weight_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_type_weight),
                        onReset = { commit(draft.copy(typeWeights = emptyMap())) }
                    )
                }
                item(key = "type_weight") {
                    VdvoemCard {
                        TypeRole.entries.forEach { role ->
                            val base = baseType.baseOf(role).fontWeight?.weight ?: 400
                            val override = draft.typeWeights[role]
                            val value = (override ?: base).toFloat()
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = 100f..900f,
                                step = 100f,
                                valueText = value.toInt().toString(),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(typeWeights = draft.typeWeights + (role to it.toInt())) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(typeWeights = draft.typeWeights - role)) }
                            )
                        }
                    }
                }

                // --- Межбуквенный интервал по стилям ---
                item(key = "type_spacing_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_type_spacing),
                        onReset = { commit(draft.copy(typeLetterSpacing = emptyMap())) }
                    )
                }
                item(key = "type_spacing") {
                    VdvoemCard {
                        TypeRole.entries.forEach { role ->
                            val baseStyle = baseType.baseOf(role)
                            val base = if (baseStyle.letterSpacing.isSp) baseStyle.letterSpacing.value else 0f
                            val override = draft.typeLetterSpacing[role]
                            val value = override ?: base
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = -2f..4f,
                                step = 0.1f,
                                valueText = stringResource(R.string.appearance_value_sp_decimal, formatOneDecimal(value)),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(typeLetterSpacing = draft.typeLetterSpacing + (role to it)) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(typeLetterSpacing = draft.typeLetterSpacing - role)) }
                            )
                        }
                    }
                }

                // --- Высоты (тени): общий множитель + каждый токен ---
                item(key = "elevation_header") {
                    SectionWithReset(
                        title = stringResource(R.string.appearance_section_elevation),
                        onReset = { commit(draft.copy(elevationScale = 1f, elevation = emptyMap())) }
                    )
                }
                item(key = "elevation") {
                    VdvoemCard {
                        ScaleSliderRow(
                            label = stringResource(R.string.appearance_scale_elevation),
                            scale = draft.elevationScale,
                            rangePercent = 0f..200f,
                            onScaleChange = { draft = draft.copy(elevationScale = it) },
                            onFinished = { onChange(draft) },
                            onReset = { commit(draft.copy(elevationScale = 1f)) }
                        )
                        HorizontalDivider(modifier = Modifier.padding(vertical = VdvoemSpacing.xs))
                        ElevationRole.entries.forEach { role ->
                            val base = baseElevation.baseOf(role)
                            val override = draft.elevation[role]
                            val value = override ?: base.value
                            val effective = value * draft.elevationScale
                            EditorSliderRow(
                                label = stringResource(role.labelRes()),
                                value = value,
                                valueRange = 0f..24f,
                                valueText = stringResource(R.string.appearance_value_dp, effective.toInt()),
                                overridden = override != null,
                                onValueChange = { draft = draft.copy(elevation = draft.elevation + (role to it)) },
                                onFinished = { onChange(draft) },
                                onReset = { commit(draft.copy(elevation = draft.elevation - role)) }
                            )
                        }
                    }
                }
            }
        }
            }
        }
    }

    colorDialogRole?.let { roleName ->
        val state = ColorDialogState(role = ColorRole.valueOf(roleName), dark = colorDialogDark)
        VdvoemTheme(
            darkTheme = state.dark,
            dynamicColor = dynamicColor,
            appearance = editorAppearance
        ) {
            val overrides = if (state.dark) draft.darkColors else draft.lightColors
            val initial = overrides[state.role]?.let { Color(it) }
                ?: MaterialTheme.colorScheme.colorOf(state.role)
            ColorPickerDialog(
                role = state.role,
                dark = state.dark,
                quickLabel = colorsOnly,
                initial = initial,
                colorClipboard = colorClipboard,
                colorOverrides = overrides,
                hasOverride = overrides.containsKey(state.role),
                onDismiss = { colorDialogRole = null },
                onReset = {
                    val next = if (state.dark) {
                        draft.copy(darkColors = draft.darkColors - state.role)
                    } else {
                        draft.copy(lightColors = draft.lightColors - state.role)
                    }
                    commit(next)
                    colorDialogRole = null
                },
                onConfirm = { color ->
                    val argb = color.toArgb().toLong() and 0xFFFFFFFFL
                    onSaveColorToClipboard(argb)
                    val next = if (state.dark) {
                        draft.copy(darkColors = draft.darkColors + (state.role to argb))
                    } else {
                        draft.copy(lightColors = draft.lightColors + (state.role to argb))
                    }
                    commit(next)
                    colorDialogRole = null
                }
            )
        }
    }

    if (confirmResetAll) {
        AlertDialog(
            onDismissRequest = { confirmResetAll = false },
            title = {
                Text(
                    stringResource(
                        if (colorsOnly) R.string.appearance_confirm_reset_colors_title
                        else R.string.appearance_confirm_reset_title
                    )
                )
            },
            text = {
                Text(
                    stringResource(
                        if (colorsOnly) R.string.appearance_confirm_reset_colors_text
                        else R.string.appearance_confirm_reset_text
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    commit(
                        if (colorsOnly) {
                            val visibleRoles = quickColorGroups.flatMap { it.roles }.toSet()
                            draft.copy(
                                lightColors = draft.lightColors - visibleRoles,
                                darkColors = draft.darkColors - visibleRoles
                            )
                        } else {
                            AppearanceSettings()
                        }
                    )
                    confirmResetAll = false
                }) {
                    Text(
                        stringResource(
                            if (colorsOnly) R.string.appearance_reset_colors else R.string.appearance_reset_all
                        )
                    )
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmResetAll = false }) {
                    Text(stringResource(R.string.appearance_cancel))
                }
            }
        )
    }
}

/** Одна доступная область переключения; пояснение занимает всю ширину группы. */
@Composable
private fun MonochromeControlsCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    AppearanceToggleCard(
        title = stringResource(R.string.appearance_monochrome_controls_title),
        summary = stringResource(R.string.appearance_monochrome_controls_summary),
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

@Composable
private fun RoundedBottomNavigationCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    AppearanceToggleCard(
        title = stringResource(R.string.appearance_rounded_navigation_title),
        summary = stringResource(R.string.appearance_rounded_navigation_summary),
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

@Composable
private fun ModernDesignCard(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    AppearanceToggleCard(
        title = stringResource(R.string.appearance_modern_design_title),
        summary = stringResource(R.string.appearance_modern_design_summary),
        checked = checked,
        onCheckedChange = onCheckedChange
    )
}

@Composable
private fun AppearanceToggleCard(
    title: String,
    summary: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .clip(MaterialTheme.shapes.small)
            .toggleable(
                value = checked,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = VdvoemSpacing.xs),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget)),
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.weight(1f)
            )
            Switch(checked = checked, onCheckedChange = null)
        }
        Text(
            text = summary,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Живой предпросмотр: карточка, кнопка, пилюля и типографика в черновой теме. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AppearancePreview(appearance: AppearanceSettings, dark: Boolean, dynamicColor: Boolean) {
    VdvoemTheme(darkTheme = dark, dynamicColor = dynamicColor, appearance = appearance) {
        Surface(
            color = MaterialTheme.colorScheme.background,
            shape = MaterialTheme.shapes.large
        ) {
            VdvoemCard(modifier = Modifier.padding(VdvoemSpacing.xs)) {
                Text(
                    text = stringResource(R.string.appearance_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
                Text(
                    text = stringResource(R.string.appearance_preview_body),
                    style = MaterialTheme.typography.bodyMedium
                )
                Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    Button(onClick = {}) {
                        Text(stringResource(R.string.appearance_preview_button))
                    }
                    InfoPill(
                        text = stringResource(R.string.appearance_preview_pill),
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                }
                Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
                Text(
                    text = stringResource(R.string.appearance_preview_label),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                BottomNavigationPreview()
            }
        }
    }
}

/** Предпросмотр фона, нейтральных карточек и двух акцентов главного экрана. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorOnlyPreview(
    appearance: AppearanceSettings,
    dark: Boolean,
    dynamicColor: Boolean
) {
    VdvoemTheme(darkTheme = dark, dynamicColor = dynamicColor, appearance = appearance) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.background,
            shape = MaterialTheme.shapes.large
        ) {
            Column(
                modifier = Modifier.padding(VdvoemSpacing.lg),
                verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
            ) {
                Text(
                    text = stringResource(R.string.appearance_colors_preview_title),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                    maxItemsInEachRow = if (LocalDensity.current.fontScale * appearance.fontScale >= 1.3f) 1 else 2
                ) {
                    VdvoemCard(
                        modifier = Modifier.weight(1f),
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        Text(
                            text = stringResource(R.string.appearance_colors_preview_card),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(VdvoemSpacing.xxs))
                        Text(
                            text = stringResource(R.string.appearance_colors_preview_text),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.appearance_colors_preview_secondary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    VdvoemCard(
                        modifier = Modifier.weight(1f),
                        containerColor = MaterialTheme.colorScheme.surfaceContainer
                    ) {
                        Text(
                            text = stringResource(R.string.appearance_colors_preview_widget),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(modifier = Modifier.height(VdvoemSpacing.xxs))
                        Text(
                            text = stringResource(R.string.appearance_colors_preview_secondary),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    VdvoemCard(
                        modifier = Modifier.weight(1f),
                        containerColor = MaterialTheme.colorScheme.primaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.appearance_quick_pair),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    VdvoemCard(
                        modifier = Modifier.weight(1f),
                        containerColor = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Text(
                            text = stringResource(R.string.appearance_quick_accent_widgets),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
                BottomNavigationPreview()
            }
        }
    }
}

@Composable
private fun BottomNavigationPreview() {
    // Образец внутри карточки не резервирует место под системную навигацию телефона.
    VdvoemNavigationBar(windowInsets = WindowInsets(0, 0, 0, 0)) {
        NavigationBarItem(
            selected = true,
            onClick = {},
            icon = { Icon(Icons.Default.Home, contentDescription = null) },
            label = { Text(stringResource(R.string.appearance_preview_home)) },
            colors = vdvoemNavigationBarItemColors()
        )
        NavigationBarItem(
            selected = false,
            onClick = {},
            icon = { Icon(Icons.Default.Menu, contentDescription = null) },
            label = { Text(stringResource(R.string.appearance_preview_more)) },
            colors = vdvoemNavigationBarItemColors()
        )
    }
}

@Composable
private fun SectionWithReset(title: String, onReset: () -> Unit) {
    SectionHeader(
        title = title,
        modifier = Modifier.padding(top = VdvoemSpacing.sm),
        trailing = {
            TextButton(onClick = onReset) {
                Text(stringResource(R.string.appearance_reset_section))
            }
        }
    )
}

/** Строка цветовой роли: свотч эффективного цвета, название и маркер перекрытия. */
@Composable
private fun ColorRoleRow(
    role: ColorRole,
    draft: AppearanceSettings,
    dark: Boolean,
    quickLabel: Boolean = false,
    onClick: () -> Unit
) {
    val overrides = if (dark) draft.darkColors else draft.lightColors
    val effective = overrides[role]?.let { Color(it) } ?: MaterialTheme.colorScheme.colorOf(role)
    val hsv = colorToHsv(effective.toArgb())
    val roleLabel = stringResource(if (quickLabel) role.quickLabelRes() else role.labelRes())
    val overrideState = stringResource(
        if (overrides.containsKey(role)) R.string.appearance_color_override_custom
        else R.string.appearance_color_override_theme
    )
    val accessibleDescription = stringResource(
        R.string.appearance_color_row_accessibility,
        roleLabel,
        hsv[0].roundToInt(),
        (hsv[1] * 100f).roundToInt(),
        (hsv[2] * 100f).roundToInt(),
        overrideState
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .clip(MaterialTheme.shapes.small)
            .semantics(mergeDescendants = true) { contentDescription = accessibleDescription }
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = VdvoemSpacing.xs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(VdvoemSizes.avatarSm)
                .clip(CircleShape)
                .border(VdvoemSizes.borderThin * 2, MaterialTheme.colorScheme.onSurface, CircleShape)
                .padding(VdvoemSizes.borderThin * 2)
                .border(VdvoemSizes.borderThin, MaterialTheme.colorScheme.inverseOnSurface, CircleShape)
                .padding(VdvoemSizes.borderThin)
                .background(effective, CircleShape)
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = VdvoemSpacing.sm)
        ) {
            Text(
                text = roleLabel,
                style = MaterialTheme.typography.bodyLarge
            )
        }
        if (overrides.containsKey(role)) {
            Icon(
                imageVector = Icons.Filled.Check,
                contentDescription = null,
                tint = if (controlStyle().monochrome) controlStyle().content else adaptiveContentColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier.size(VdvoemSizes.iconSm)
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

private const val MIN_TEXT_CONTRAST = 4.5f

private fun contrastRatio(foreground: Color, background: Color): Float {
    val foregroundLuminance = foreground.luminance()
    val backgroundLuminance = background.luminance()
    val lighter = maxOf(foregroundLuminance, backgroundLuminance)
    val darker = minOf(foregroundLuminance, backgroundLuminance)
    return (lighter + 0.05f) / (darker + 0.05f)
}

private data class ColorDialogState(val role: ColorRole, val dark: Boolean)

private data class QuickColorGroup(
    val titleRes: StringResource,
    val roles: List<ColorRole>,
    val hintRes: StringResource? = null
)

/** Понятные настройки цвета для быстрого входа из «Ещё». */
private val quickColorGroups = listOf(
    QuickColorGroup(
        R.string.appearance_color_group_background,
        listOf(ColorRole.BACKGROUND)
    ),
    QuickColorGroup(
        R.string.appearance_color_group_cards,
        listOf(
            ColorRole.SURFACE_CONTAINER_LOW,
            ColorRole.SURFACE_CONTAINER
        )
    ),
    QuickColorGroup(
        R.string.appearance_color_group_accents,
        listOf(ColorRole.PRIMARY_CONTAINER, ColorRole.TERTIARY_CONTAINER),
        hintRes = R.string.appearance_color_group_accents_hint
    ),
    QuickColorGroup(
        R.string.appearance_quick_navigation_bar,
        listOf(ColorRole.BOTTOM_NAVIGATION_BACKGROUND)
    ),
)

/** Only neutral panel roles belong in the quick editor; semantic accent roles affect unrelated UI. */
private val quickPanelColorRoles = setOf(
    ColorRole.SURFACE_CONTAINER_LOW,
    ColorRole.SURFACE_CONTAINER
)

private fun ColorRole.quickLabelRes(): StringResource = when (this) {
    ColorRole.BACKGROUND -> R.string.appearance_quick_background
    ColorRole.SURFACE_CONTAINER_LOW -> R.string.appearance_quick_cards
    ColorRole.SURFACE_CONTAINER -> R.string.appearance_quick_widgets
    ColorRole.PRIMARY_CONTAINER -> R.string.appearance_quick_pair
    ColorRole.TERTIARY_CONTAINER -> R.string.appearance_quick_accent_widgets
    ColorRole.BOTTOM_NAVIGATION_BACKGROUND -> R.string.appearance_quick_navigation_bar
    else -> labelRes()
}

/** Диалог выбора цвета: недавние образцы, круг оттенков и палитра насыщенности/яркости. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ColorPickerDialog(
    role: ColorRole,
    dark: Boolean = false,
    quickLabel: Boolean = false,
    initial: Color,
    colorClipboard: List<Long>,
    colorOverrides: Map<ColorRole, Long>,
    hasOverride: Boolean,
    onDismiss: () -> Unit,
    onReset: () -> Unit,
    onConfirm: (Color) -> Unit
) {
    val initialArgb = initial.toArgb()
    val hsv = remember(initialArgb) {
        colorToHsv(initialArgb)
    }
    var hue by rememberSaveable(role.name, dark, initialArgb) { mutableStateOf(hsv[0]) }
    var saturation by rememberSaveable(role.name, dark, initialArgb) { mutableStateOf(hsv[1] * 100f) }
    var brightness by rememberSaveable(role.name, dark, initialArgb) { mutableStateOf(hsv[2] * 100f) }
    var alpha by rememberSaveable(role.name, dark, initialArgb) { mutableStateOf(initial.alpha) }

    val hsvColor = remember(hue, saturation, brightness) {
        colorFromHsv(hue, saturation / 100f, brightness / 100f)
    }
    val current = hsvColor.copy(alpha = alpha)
    val contrastRoles = when (role) {
        ColorRole.PRIMARY -> listOf(ColorRole.ON_PRIMARY)
        ColorRole.ON_PRIMARY -> listOf(ColorRole.PRIMARY)
        ColorRole.PRIMARY_CONTAINER -> listOf(ColorRole.ON_PRIMARY_CONTAINER)
        ColorRole.ON_PRIMARY_CONTAINER -> listOf(ColorRole.PRIMARY_CONTAINER)
        ColorRole.SECONDARY -> listOf(ColorRole.ON_SECONDARY)
        ColorRole.ON_SECONDARY -> listOf(ColorRole.SECONDARY)
        ColorRole.SECONDARY_CONTAINER -> listOf(ColorRole.ON_SECONDARY_CONTAINER)
        ColorRole.ON_SECONDARY_CONTAINER -> listOf(ColorRole.SECONDARY_CONTAINER)
        ColorRole.TERTIARY -> listOf(ColorRole.ON_TERTIARY)
        ColorRole.ON_TERTIARY -> listOf(ColorRole.TERTIARY)
        ColorRole.TERTIARY_CONTAINER -> listOf(ColorRole.ON_TERTIARY_CONTAINER)
        ColorRole.ON_TERTIARY_CONTAINER -> listOf(ColorRole.TERTIARY_CONTAINER)
        ColorRole.BACKGROUND -> listOf(
            ColorRole.ON_BACKGROUND,
            ColorRole.ON_SURFACE,
            ColorRole.ON_SURFACE_VARIANT
        )
        ColorRole.ON_BACKGROUND -> listOf(ColorRole.BACKGROUND)
        ColorRole.SURFACE, ColorRole.SURFACE_CONTAINER_LOW, ColorRole.SURFACE_CONTAINER,
        ColorRole.SURFACE_CONTAINER_LOWEST, ColorRole.SURFACE_CONTAINER_HIGH,
        ColorRole.SURFACE_CONTAINER_HIGHEST, ColorRole.SURFACE_BRIGHT, ColorRole.SURFACE_DIM -> listOf(
            ColorRole.ON_SURFACE,
            ColorRole.ON_SURFACE_VARIANT
        )
        ColorRole.ON_SURFACE -> listOf(ColorRole.SURFACE, ColorRole.SURFACE_CONTAINER_LOW, ColorRole.SURFACE_CONTAINER)
        ColorRole.SURFACE_VARIANT -> listOf(ColorRole.ON_SURFACE_VARIANT)
        ColorRole.ON_SURFACE_VARIANT -> listOf(ColorRole.SURFACE_VARIANT, ColorRole.SURFACE_CONTAINER_LOW, ColorRole.SURFACE_CONTAINER)
        ColorRole.INVERSE_SURFACE -> listOf(ColorRole.INVERSE_ON_SURFACE)
        ColorRole.INVERSE_ON_SURFACE, ColorRole.INVERSE_PRIMARY -> listOf(ColorRole.INVERSE_SURFACE)
        ColorRole.ERROR -> listOf(ColorRole.ON_ERROR)
        ColorRole.ON_ERROR -> listOf(ColorRole.ERROR)
        ColorRole.ERROR_CONTAINER -> listOf(ColorRole.ON_ERROR_CONTAINER)
        ColorRole.ON_ERROR_CONTAINER -> listOf(ColorRole.ERROR_CONTAINER)
        ColorRole.BOTTOM_NAVIGATION_BACKGROUND -> listOf(ColorRole.ON_SURFACE, ColorRole.ON_SURFACE_VARIANT)
        else -> emptyList()
    }
    val contrastIsLow = contrastRoles.any { partnerRole ->
        val originalPartner = colorOverrides[partnerRole]?.let(::Color)
            ?: MaterialTheme.colorScheme.colorOf(partnerRole)
        val automaticContent = role == ColorRole.BOTTOM_NAVIGATION_BACKGROUND ||
            (role in setOf(ColorRole.PRIMARY_CONTAINER, ColorRole.TERTIARY_CONTAINER) &&
                partnerRole !in colorOverrides)
        if (automaticContent) {
            val background = colorOverrides[ColorRole.BACKGROUND]?.let(::Color)
                ?: MaterialTheme.colorScheme.background
            val visibleContainer = current.compositeOver(background)
            contrastRatio(automaticContainerContent(visibleContainer, originalPartner), visibleContainer) < MIN_TEXT_CONTRAST
        } else {
            contrastRatio(originalPartner, current) < MIN_TEXT_CONTRAST
        }
    }
    val windowSize = LocalWindowInfo.current.containerSize
    val windowHeight = with(LocalDensity.current) { windowSize.height.toDp() }
    val maxContentHeight = minOf(
        VdvoemSizes.sheetMax,
        (windowHeight - VdvoemSizes.colorDialogFixedVerticalSpace)
            .coerceAtLeast(VdvoemSizes.colorDialogMinContentHeight)
    )
    val landscape = windowSize.width > windowSize.height &&
        LocalDensity.current.fontScale < 1.3f

    fun applyHsv(h: Float, s: Float, v: Float) {
        hue = h
        saturation = s
        brightness = v
    }

    fun applyColor(color: Color) {
        val selectedHsv = colorToHsv(color.toArgb())
        alpha = color.alpha
        applyHsv(selectedHsv[0], selectedHsv[1] * 100f, selectedHsv[2] * 100f)
    }

    val comparison: @Composable (Modifier) -> Unit = { comparisonModifier ->
                FlowRow(
                    modifier = comparisonModifier,
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
                ) {
                    ColorSwatchWithCaption(color = initial, caption = stringResource(R.string.appearance_before))
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.align(Alignment.CenterVertically)
                    )
                    ColorSwatchWithCaption(color = current, caption = stringResource(R.string.appearance_after))
                }
    }
    val tools: @Composable (Modifier) -> Unit = { toolsModifier ->
                BoxWithConstraints(modifier = toolsModifier) {
                    // Leave a gesture area outside the palette in short windows.
                    val paletteHeight = minOf(
                        VdvoemSizes.colorPaletteHeight,
                        (maxHeight - VdvoemSizes.minimumTouchTarget)
                            .coerceAtLeast(VdvoemSizes.minimumTouchTarget)
                    )
                    Column(
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = VdvoemSpacing.sm),
                        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                    ) {
                        HueWheelPicker(hue = hue, saturation = saturation, brightness = brightness) { newHue ->
                            applyHsv(newHue, saturation, brightness)
                        }
                        SaturationBrightnessPalette(
                            hue = hue,
                            saturation = saturation,
                            brightness = brightness,
                            paletteHeight = paletteHeight,
                            onSelectionChange = { newSaturation, newBrightness ->
                                applyHsv(hue, newSaturation, newBrightness)
                            }
                        )
                        if (colorClipboard.isNotEmpty()) {
                            SavedColorClipboard(
                                currentColor = current,
                                colors = colorClipboard,
                                onColorSelected = ::applyColor
                            )
                        }
                        if (contrastIsLow) {
                            Text(
                                text = stringResource(R.string.appearance_low_contrast_warning),
                                style = MaterialTheme.typography.bodySmall,
                                color = adaptiveContentColor(MaterialTheme.colorScheme.error)
                            )
                        }
                    }
                }
    }
    AlertDialog(
        modifier = Modifier
            .padding(horizontal = VdvoemSpacing.lg)
            .widthIn(max = VdvoemSizes.sheetMax)
            .fillMaxWidth(),
        properties = DialogProperties(usePlatformDefaultWidth = false),
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (quickLabel) role.quickLabelRes() else role.labelRes())) },
        text = {
            if (landscape) {
                Row(
                    modifier = Modifier.fillMaxWidth().height(maxContentHeight),
                    horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                ) {
                    comparison(Modifier.weight(1f))
                    tools(Modifier.weight(1.5f).fillMaxHeight())
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth().height(maxContentHeight),
                    verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)
                ) {
                    comparison(Modifier)
                    tools(Modifier.weight(1f))
                }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onConfirm(
                    colorFromHsv(hue, saturation / 100f, brightness / 100f)
                        .copy(alpha = alpha)
                )
            }) {
                Text(stringResource(R.string.appearance_ok))
            }
        },
        dismissButton = {
            FlowRow(horizontalArrangement = Arrangement.End) {
                if (hasOverride) {
                    TextButton(onClick = onReset) {
                        Text(stringResource(R.string.appearance_reset_role))
                    }
                }
                TextButton(onClick = onDismiss) {
                    Text(stringResource(R.string.appearance_cancel))
                }
            }
        }
    )
}

@Composable
private fun SavedColorClipboard(
    currentColor: Color,
    colors: List<Long>,
    onColorSelected: (Color) -> Unit,
    modifier: Modifier = Modifier
) {
    LazyRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs),
        verticalAlignment = Alignment.CenterVertically
    ) {
        itemsIndexed(colors, key = { index, color -> "$index-$color" }) { index, argb ->
                    val color = Color(argb.toInt())
                    val selected = color.toArgb() == currentColor.toArgb()
                    val hsv = colorToHsv(color.toArgb())
                    val onSurface = MaterialTheme.colorScheme.onSurface
                    val style = controlStyle()
                    val checkColors = if (style.monochrome) listOf(style.content, style.container)
                        else listOf(onSurface, MaterialTheme.colorScheme.inverseOnSurface)
                    val checkTint = checkColors
                        .maxBy { contrastRatio(it, color) }
                    val sampleDescription = stringResource(
                        R.string.appearance_color_clipboard_sample,
                        index + 1,
                        hsv[0].roundToInt(),
                        (hsv[1] * 100f).roundToInt(),
                        (hsv[2] * 100f).roundToInt()
                    )
                    Box(
                        modifier = Modifier
                            .size(maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
                            .semantics { contentDescription = sampleDescription }
                            .selectable(
                                selected = selected,
                                role = Role.RadioButton,
                                onClick = { onColorSelected(color) }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Box(
                            modifier = Modifier
                                .size(VdvoemSizes.avatarSm)
                                .clip(CircleShape)
                                .background(color)
                                .border(
                                    width = VdvoemSizes.borderThin,
                                    color = if (selected && style.monochrome) style.content
                                    else if (selected) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.outlineVariant,
                                    shape = CircleShape
                                ),
                            contentAlignment = Alignment.Center
                        ) {
                            if (selected) {
                                Icon(
                                    imageVector = Icons.Filled.Check,
                                    contentDescription = null,
                                    tint = checkTint,
                                    modifier = Modifier.size(VdvoemSizes.iconSm)
                                )
                            }
                        }
                    }
        }
    }
}

@Composable
private fun ColorSwatchWithCaption(color: Color, caption: String) {
    val hsv = colorToHsv(color.toArgb())
    val colorState = stringResource(
        R.string.appearance_picker_state,
        hsv[0].roundToInt(),
        (hsv[1] * 100f).roundToInt(),
        (hsv[2] * 100f).roundToInt()
    )
    Column(
        modifier = Modifier.semantics(mergeDescendants = true) { stateDescription = colorState },
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(VdvoemSizes.avatarMd)
                .clip(CircleShape)
                .background(color)
                .border(VdvoemSizes.borderThin, MaterialTheme.colorScheme.outlineVariant, CircleShape)
        )
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun HueWheelPicker(
    hue: Float,
    saturation: Float,
    brightness: Float,
    onHueChange: (Float) -> Unit
) {
    val label = stringResource(R.string.appearance_picker_wheel)
    val state = stringResource(
        R.string.appearance_picker_state,
        hue.toInt(),
        saturation.toInt(),
        brightness.toInt()
    )
    val decreaseLabel = stringResource(R.string.appearance_picker_hue_down)
    val increaseLabel = stringResource(R.string.appearance_picker_hue_up)
    val onHueChangeState = rememberUpdatedState(onHueChange)
    val wheelColors = remember {
        (0..12).map { step ->
            colorFromHsv(step * 30f, 1f, 1f)
        }
    }
    val ringColor = MaterialTheme.colorScheme.surface
    val outlineColor = MaterialTheme.colorScheme.outline
    val ringWidth = VdvoemSizes.iconLg
    val borderWidth = VdvoemSizes.borderThin
    val density = LocalDensity.current
    val ringWidthPx = with(density) { ringWidth.toPx() }
    val ringTouchRadiusPx = with(density) {
        maxOf(ringWidth, VdvoemSizes.minimumTouchTarget).toPx() / 2f
    }

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .size(VdvoemSizes.colorWheel)
                .pointerColorSelection(captureDragAt = { position, inputSize ->
                    val center = Offset(inputSize.width / 2f, inputSize.height / 2f)
                    val radius = minOf(inputSize.width, inputSize.height) / 2f - ringWidthPx / 2f
                    abs((position - center).getDistance() - radius) <= ringTouchRadiusPx
                }) { position, inputSize ->
                    val dx = position.x - inputSize.width / 2f
                    val dy = position.y - inputSize.height / 2f
                    val degrees = (kotlin.math.atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI).toFloat()
                    onHueChangeState.value(((degrees + 90f) % 360f + 360f) % 360f)
                }
                .semantics {
                    contentDescription = label
                    stateDescription = state
                    customActions = listOf(
                        CustomAccessibilityAction(decreaseLabel) {
                            onHueChangeState.value((hue - 1f + 360f) % 360f)
                            true
                        },
                        CustomAccessibilityAction(increaseLabel) {
                            onHueChangeState.value((hue + 1f) % 360f)
                            true
                        }
                    )
                }
        ) {
            val strokeWidth = ringWidth.toPx()
            val radius = size.minDimension / 2f - strokeWidth / 2f
            rotate(degrees = -90f, pivot = center) {
                drawArc(
                    brush = Brush.sweepGradient(wheelColors, center = center),
                    startAngle = 0f,
                    sweepAngle = 360f,
                    useCenter = false,
                    topLeft = Offset(strokeWidth / 2f, strokeWidth / 2f),
                    size = Size(
                        width = size.width - strokeWidth,
                        height = size.height - strokeWidth
                    ),
                    style = Stroke(width = strokeWidth)
                )
            }
            val angle = (hue.toDouble() - 90.0) * PI / 180.0
            val selector = Offset(
                x = center.x + radius * kotlin.math.cos(angle).toFloat(),
                y = center.y + radius * kotlin.math.sin(angle).toFloat()
            )
            // Маркер занимает всю толщину кольца и точно совпадает с его внешними границами.
            val selectorStrokeWidth = borderWidth.toPx().coerceIn(0f, strokeWidth)
            val selectorRadius = ((strokeWidth - selectorStrokeWidth) / 2f).coerceAtLeast(0f)
            drawCircle(color = ringColor, radius = selectorRadius, center = selector)
            drawCircle(
                color = outlineColor,
                radius = selectorRadius,
                center = selector,
                style = Stroke(width = selectorStrokeWidth)
            )
        }
    }
}

@Composable
private fun SaturationBrightnessPalette(
    hue: Float,
    saturation: Float,
    brightness: Float,
    paletteHeight: Dp = VdvoemSizes.colorPaletteHeight,
    onSelectionChange: (Float, Float) -> Unit
) {
    val label = stringResource(R.string.appearance_picker_palette)
    val state = stringResource(
        R.string.appearance_picker_state,
        hue.toInt(),
        saturation.toInt(),
        brightness.toInt()
    )
    val saturationDownLabel = stringResource(R.string.appearance_picker_saturation_down)
    val saturationUpLabel = stringResource(R.string.appearance_picker_saturation_up)
    val brightnessDownLabel = stringResource(R.string.appearance_picker_brightness_down)
    val brightnessUpLabel = stringResource(R.string.appearance_picker_brightness_up)
    val onSelectionChangeState = rememberUpdatedState(onSelectionChange)
    val hueColor = remember(hue) {
        colorFromHsv(hue, 1f, 1f)
    }
    val outlineColor = MaterialTheme.colorScheme.outline
    val paletteShape = MaterialTheme.shapes.small
    val borderWidth = VdvoemSizes.borderThin
    val selectorRadius = VdvoemSizes.iconSm / 2f

    Column(
        modifier = Modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
    ) {
        androidx.compose.foundation.Canvas(
            modifier = Modifier
                .fillMaxWidth()
                .height(paletteHeight)
                .clip(paletteShape)
                .pointerColorSelection(captureVerticalDrags = true) { position, inputSize ->
                    onSelectionChangeState.value(
                        (position.x / inputSize.width * 100f).coerceIn(0f, 100f),
                        (100f - position.y / inputSize.height * 100f).coerceIn(0f, 100f)
                    )
                }
                .semantics {
                    contentDescription = label
                    stateDescription = state
                    customActions = listOf(
                        CustomAccessibilityAction(saturationDownLabel) {
                            onSelectionChangeState.value((saturation - 1f).coerceAtLeast(0f), brightness)
                            true
                        },
                        CustomAccessibilityAction(saturationUpLabel) {
                            onSelectionChangeState.value((saturation + 1f).coerceAtMost(100f), brightness)
                            true
                        },
                        CustomAccessibilityAction(brightnessDownLabel) {
                            onSelectionChangeState.value(saturation, (brightness - 1f).coerceAtLeast(0f))
                            true
                        },
                        CustomAccessibilityAction(brightnessUpLabel) {
                            onSelectionChangeState.value(saturation, (brightness + 1f).coerceAtMost(100f))
                            true
                        }
                    )
                }
        ) {
            drawRect(brush = Brush.horizontalGradient(listOf(Color.White, hueColor)))
            drawRect(brush = Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
            drawRect(
                color = outlineColor,
                style = Stroke(width = borderWidth.toPx())
            )
            val radius = selectorRadius.toPx()
            val inset = (radius + borderWidth.toPx()).coerceAtMost(size.minDimension / 2f)
            val selector = Offset(
                x = (size.width * saturation / 100f).coerceIn(inset, size.width - inset),
                y = (size.height * (1f - brightness / 100f)).coerceIn(inset, size.height - inset)
            )
            drawCircle(color = Color.Black, radius = radius + borderWidth.toPx(), center = selector)
            drawCircle(
                color = Color.White,
                radius = radius,
                center = selector,
                style = Stroke(width = borderWidth.toPx() * 2f)
            )
        }
    }
}

@Composable
private fun Modifier.pointerColorSelection(
    captureVerticalDrags: Boolean = false,
    captureDragAt: (Offset, IntSize) -> Boolean = { _, _ -> false },
    onPosition: (Offset, IntSize) -> Unit
): Modifier {
    val currentOnPosition = rememberUpdatedState(onPosition)
    val currentCaptureDragAt = rememberUpdatedState(captureDragAt)
    return pointerInput(captureVerticalDrags) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            if (captureVerticalDrags || currentCaptureDragAt.value(down.position, size)) {
                // Жест, начатый на кольце или палитре, принадлежит контролу до отпускания.
                // Пустая середина круга по-прежнему доступна для прокрутки диалога.
                down.consume()
                currentOnPosition.value(down.position, size)
                while (true) {
                    val change = awaitPointerEvent().changes.firstOrNull { it.id == down.id } ?: break
                    if (!change.pressed) {
                        change.consume()
                        break
                    }
                    currentOnPosition.value(change.position, size)
                    change.consume()
                }
                return@awaitEachGesture
            }
            var selectingColor = false
            var yieldedToVerticalScroll = false
            while (true) {
                val event = awaitPointerEvent()
                val change = event.changes.firstOrNull { it.id == down.id } ?: break

                // За пределами кольца вертикальный жест прокручивает диалог;
                // нажатия и горизонтальные жесты по-прежнему выбирают цвет.
                if (change.isConsumed) {
                    yieldedToVerticalScroll = true
                    break
                }
                if (!change.pressed) {
                    if (!selectingColor && !yieldedToVerticalScroll) {
                        currentOnPosition.value(change.position, size)
                    }
                    break
                }

                val delta = change.position - down.position
                val horizontalDistance = abs(delta.x)
                val verticalDistance = abs(delta.y)
                if (
                    !selectingColor &&
                    verticalDistance > viewConfiguration.touchSlop &&
                    verticalDistance > horizontalDistance
                ) {
                    yieldedToVerticalScroll = true
                    break
                }

                if (
                    !selectingColor &&
                    maxOf(horizontalDistance, verticalDistance) > viewConfiguration.touchSlop
                ) {
                    selectingColor = true
                }
                if (selectingColor) {
                    currentOnPosition.value(change.position, size)
                    change.consume()
                }
            }
        }
    }
}

/** Слайдер общего масштаба секции: хранится долей (1f = 100%), показывается в процентах. */
@Composable
private fun ScaleSliderRow(
    label: String,
    scale: Float,
    rangePercent: ClosedFloatingPointRange<Float>,
    onScaleChange: (Float) -> Unit,
    onFinished: () -> Unit,
    onReset: () -> Unit
) {
    EditorSliderRow(
        label = label,
        value = scale * 100f,
        valueRange = rangePercent,
        valueText = stringResource(R.string.appearance_value_percent, (scale * 100f).toInt()),
        overridden = scale != 1f,
        onValueChange = { onScaleChange(it / 100f) },
        onFinished = onFinished,
        onReset = onReset
    )
}

/** Строка токена: название и значение сверху, дорожка со стабильным местом для сброса. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun EditorSliderRow(
    label: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    valueText: String,
    overridden: Boolean,
    onValueChange: (Float) -> Unit,
    onFinished: () -> Unit,
    onReset: (() -> Unit)? = null,
    step: Float = 1f
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VdvoemSpacing.xxs)
    ) {
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.bodyMedium,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
            Text(
                text = valueText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.align(Alignment.CenterVertically)
            )
        }
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs)
        ) {
            Slider(
                value = value.coerceIn(valueRange),
                onValueChange = onValueChange,
                valueRange = valueRange,
                steps = (((valueRange.endInclusive - valueRange.start) / step).roundToInt() - 1).coerceAtLeast(0),
                onValueChangeFinished = onFinished,
                modifier = Modifier.weight(1f).semantics {
                    contentDescription = label
                    stateDescription = valueText
                }
            )
            if (onReset != null) {
                IconButton(
                    onClick = onReset,
                    enabled = overridden,
                    modifier = Modifier.size(maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
                ) {
                    Icon(
                        imageVector = Icons.Filled.Refresh,
                        contentDescription = stringResource(R.string.appearance_reset_named, label),
                        modifier = Modifier.size(VdvoemSizes.iconSm)
                    )
                }
            }
        }
    }
}

// --- Базовые значения токенов (дефолты бренда и Material 3) ---

private fun cornerDefault(role: CornerRole): Float = when (role) {
    CornerRole.EXTRA_SMALL -> 8f
    CornerRole.SMALL -> 12f
    CornerRole.MEDIUM -> 14f
    CornerRole.LARGE -> 20f
    CornerRole.EXTRA_LARGE -> 28f
}

private fun SpacingTokens.baseOf(role: SpacingRole): Dp = when (role) {
    SpacingRole.XXS -> xxs
    SpacingRole.XS -> xs
    SpacingRole.SM -> sm
    SpacingRole.MD -> md
    SpacingRole.LG -> lg
    SpacingRole.XL -> xl
    SpacingRole.XXL -> xxl
    SpacingRole.XXXL -> xxxl
    SpacingRole.HUGE -> huge
    SpacingRole.SCREEN_HORIZONTAL -> screenHorizontal
    SpacingRole.LIST_BOTTOM -> listBottom
}

private fun SizeTokens.baseOf(role: SizeRole): Dp = when (role) {
    SizeRole.ICON_SM -> iconSm
    SizeRole.ICON_MD -> iconMd
    SizeRole.ICON_LG -> iconLg
    SizeRole.AVATAR_SM -> avatarSm
    SizeRole.AVATAR_MD -> avatarMd
    SizeRole.AVATAR_LG -> avatarLg
    SizeRole.AVATAR_XL -> avatarXl
    SizeRole.TOUCH_TARGET -> touchTarget
    SizeRole.ROUND_BUTTON -> roundButton
    SizeRole.DOT -> dot
    SizeRole.TIME_COLUMN -> timeColumn
    SizeRole.SHEET_MAX -> sheetMax
    SizeRole.AVATAR_ACCOUNT -> avatarAccount
    SizeRole.BORDER_THIN -> borderThin
    SizeRole.WIDGET_WIDTH -> widgetWidth
    SizeRole.WIDGET_HEIGHT -> widgetHeight
    SizeRole.HERO_BADGE -> heroBadge
}

private fun Typography.baseOf(role: TypeRole): TextStyle = when (role) {
    TypeRole.DISPLAY_LARGE -> displayLarge
    TypeRole.DISPLAY_MEDIUM -> displayMedium
    TypeRole.DISPLAY_SMALL -> displaySmall
    TypeRole.HEADLINE_LARGE -> headlineLarge
    TypeRole.HEADLINE_MEDIUM -> headlineMedium
    TypeRole.HEADLINE_SMALL -> headlineSmall
    TypeRole.TITLE_LARGE -> titleLarge
    TypeRole.TITLE_MEDIUM -> titleMedium
    TypeRole.TITLE_SMALL -> titleSmall
    TypeRole.BODY_LARGE -> bodyLarge
    TypeRole.BODY_MEDIUM -> bodyMedium
    TypeRole.BODY_SMALL -> bodySmall
    TypeRole.LABEL_LARGE -> labelLarge
    TypeRole.LABEL_MEDIUM -> labelMedium
    TypeRole.LABEL_SMALL -> labelSmall
}

private fun ElevationTokens.baseOf(role: ElevationRole): Dp = when (role) {
    ElevationRole.CARD -> card
    ElevationRole.FAB -> fab
    ElevationRole.DIALOG -> dialog
    ElevationRole.SHEET -> sheet
}

@Composable
private fun ColorScheme.colorOf(role: ColorRole): Color = when (role) {
    ColorRole.PRIMARY -> primary
    ColorRole.ON_PRIMARY -> onPrimary
    ColorRole.PRIMARY_CONTAINER -> primaryContainer
    ColorRole.ON_PRIMARY_CONTAINER -> onPrimaryContainer
    ColorRole.INVERSE_PRIMARY -> inversePrimary
    ColorRole.SECONDARY -> secondary
    ColorRole.ON_SECONDARY -> onSecondary
    ColorRole.SECONDARY_CONTAINER -> secondaryContainer
    ColorRole.ON_SECONDARY_CONTAINER -> onSecondaryContainer
    ColorRole.TERTIARY -> tertiary
    ColorRole.ON_TERTIARY -> onTertiary
    ColorRole.TERTIARY_CONTAINER -> tertiaryContainer
    ColorRole.ON_TERTIARY_CONTAINER -> onTertiaryContainer
    ColorRole.BACKGROUND -> background
    ColorRole.ON_BACKGROUND -> onBackground
    ColorRole.SURFACE -> surface
    ColorRole.ON_SURFACE -> onSurface
    ColorRole.SURFACE_VARIANT -> surfaceVariant
    ColorRole.ON_SURFACE_VARIANT -> onSurfaceVariant
    ColorRole.SURFACE_TINT -> surfaceTint
    ColorRole.INVERSE_SURFACE -> inverseSurface
    ColorRole.INVERSE_ON_SURFACE -> inverseOnSurface
    ColorRole.ERROR -> error
    ColorRole.ON_ERROR -> onError
    ColorRole.ERROR_CONTAINER -> errorContainer
    ColorRole.ON_ERROR_CONTAINER -> onErrorContainer
    ColorRole.OUTLINE -> outline
    ColorRole.OUTLINE_VARIANT -> outlineVariant
    ColorRole.SCRIM -> scrim
    ColorRole.SURFACE_BRIGHT -> surfaceBright
    ColorRole.SURFACE_DIM -> surfaceDim
    ColorRole.SURFACE_CONTAINER -> surfaceContainer
    ColorRole.SURFACE_CONTAINER_HIGH -> surfaceContainerHigh
    ColorRole.SURFACE_CONTAINER_HIGHEST -> surfaceContainerHighest
    ColorRole.SURFACE_CONTAINER_LOW -> surfaceContainerLow
    ColorRole.SURFACE_CONTAINER_LOWEST -> surfaceContainerLowest
    ColorRole.BOTTOM_NAVIGATION_BACKGROUND -> bottomNavigationContainerColor()
}

// --- Названия ролей (строковые ресурсы ru/en) ---

private fun ColorRole.labelRes(): StringResource = when (this) {
    ColorRole.PRIMARY -> R.string.appearance_color_primary
    ColorRole.ON_PRIMARY -> R.string.appearance_color_on_primary
    ColorRole.PRIMARY_CONTAINER -> R.string.appearance_color_primary_container
    ColorRole.ON_PRIMARY_CONTAINER -> R.string.appearance_color_on_primary_container
    ColorRole.INVERSE_PRIMARY -> R.string.appearance_color_inverse_primary
    ColorRole.SECONDARY -> R.string.appearance_color_secondary
    ColorRole.ON_SECONDARY -> R.string.appearance_color_on_secondary
    ColorRole.SECONDARY_CONTAINER -> R.string.appearance_color_secondary_container
    ColorRole.ON_SECONDARY_CONTAINER -> R.string.appearance_color_on_secondary_container
    ColorRole.TERTIARY -> R.string.appearance_color_tertiary
    ColorRole.ON_TERTIARY -> R.string.appearance_color_on_tertiary
    ColorRole.TERTIARY_CONTAINER -> R.string.appearance_color_tertiary_container
    ColorRole.ON_TERTIARY_CONTAINER -> R.string.appearance_color_on_tertiary_container
    ColorRole.BACKGROUND -> R.string.appearance_color_background
    ColorRole.ON_BACKGROUND -> R.string.appearance_color_on_background
    ColorRole.SURFACE -> R.string.appearance_color_surface
    ColorRole.ON_SURFACE -> R.string.appearance_color_on_surface
    ColorRole.SURFACE_VARIANT -> R.string.appearance_color_surface_variant
    ColorRole.ON_SURFACE_VARIANT -> R.string.appearance_color_on_surface_variant
    ColorRole.SURFACE_TINT -> R.string.appearance_color_surface_tint
    ColorRole.INVERSE_SURFACE -> R.string.appearance_color_inverse_surface
    ColorRole.INVERSE_ON_SURFACE -> R.string.appearance_color_inverse_on_surface
    ColorRole.ERROR -> R.string.appearance_color_error
    ColorRole.ON_ERROR -> R.string.appearance_color_on_error
    ColorRole.ERROR_CONTAINER -> R.string.appearance_color_error_container
    ColorRole.ON_ERROR_CONTAINER -> R.string.appearance_color_on_error_container
    ColorRole.OUTLINE -> R.string.appearance_color_outline
    ColorRole.OUTLINE_VARIANT -> R.string.appearance_color_outline_variant
    ColorRole.SCRIM -> R.string.appearance_color_scrim
    ColorRole.SURFACE_BRIGHT -> R.string.appearance_color_surface_bright
    ColorRole.SURFACE_DIM -> R.string.appearance_color_surface_dim
    ColorRole.SURFACE_CONTAINER -> R.string.appearance_color_surface_container
    ColorRole.SURFACE_CONTAINER_HIGH -> R.string.appearance_color_surface_container_high
    ColorRole.SURFACE_CONTAINER_HIGHEST -> R.string.appearance_color_surface_container_highest
    ColorRole.SURFACE_CONTAINER_LOW -> R.string.appearance_color_surface_container_low
    ColorRole.SURFACE_CONTAINER_LOWEST -> R.string.appearance_color_surface_container_lowest
    ColorRole.BOTTOM_NAVIGATION_BACKGROUND -> R.string.appearance_color_navigation_bar
}

private fun CornerRole.labelRes(): StringResource = when (this) {
    CornerRole.EXTRA_SMALL -> R.string.appearance_corner_extra_small
    CornerRole.SMALL -> R.string.appearance_corner_small
    CornerRole.MEDIUM -> R.string.appearance_corner_medium
    CornerRole.LARGE -> R.string.appearance_corner_large
    CornerRole.EXTRA_LARGE -> R.string.appearance_corner_extra_large
}

private fun SpacingRole.labelRes(): StringResource = when (this) {
    SpacingRole.XXS -> R.string.appearance_spacing_xxs
    SpacingRole.XS -> R.string.appearance_spacing_xs
    SpacingRole.SM -> R.string.appearance_spacing_sm
    SpacingRole.MD -> R.string.appearance_spacing_md
    SpacingRole.LG -> R.string.appearance_spacing_lg
    SpacingRole.XL -> R.string.appearance_spacing_xl
    SpacingRole.XXL -> R.string.appearance_spacing_xxl
    SpacingRole.XXXL -> R.string.appearance_spacing_xxxl
    SpacingRole.HUGE -> R.string.appearance_spacing_huge
    SpacingRole.SCREEN_HORIZONTAL -> R.string.appearance_spacing_screen_horizontal
    SpacingRole.LIST_BOTTOM -> R.string.appearance_spacing_list_bottom
}

private fun SizeRole.labelRes(): StringResource = when (this) {
    SizeRole.ICON_SM -> R.string.appearance_size_icon_sm
    SizeRole.ICON_MD -> R.string.appearance_size_icon_md
    SizeRole.ICON_LG -> R.string.appearance_size_icon_lg
    SizeRole.AVATAR_SM -> R.string.appearance_size_avatar_sm
    SizeRole.AVATAR_MD -> R.string.appearance_size_avatar_md
    SizeRole.AVATAR_LG -> R.string.appearance_size_avatar_lg
    SizeRole.AVATAR_XL -> R.string.appearance_size_avatar_xl
    SizeRole.TOUCH_TARGET -> R.string.appearance_size_touch_target
    SizeRole.ROUND_BUTTON -> R.string.appearance_size_round_button
    SizeRole.DOT -> R.string.appearance_size_dot
    SizeRole.TIME_COLUMN -> R.string.appearance_size_time_column
    SizeRole.SHEET_MAX -> R.string.appearance_size_sheet_max
    SizeRole.AVATAR_ACCOUNT -> R.string.appearance_size_avatar_account
    SizeRole.BORDER_THIN -> R.string.appearance_size_border_thin
    SizeRole.WIDGET_WIDTH -> R.string.appearance_size_widget_width
    SizeRole.WIDGET_HEIGHT -> R.string.appearance_size_widget_height
    SizeRole.HERO_BADGE -> R.string.appearance_size_hero_badge
}

private fun TypeRole.labelRes(): StringResource = when (this) {
    TypeRole.DISPLAY_LARGE -> R.string.appearance_type_display_large
    TypeRole.DISPLAY_MEDIUM -> R.string.appearance_type_display_medium
    TypeRole.DISPLAY_SMALL -> R.string.appearance_type_display_small
    TypeRole.HEADLINE_LARGE -> R.string.appearance_type_headline_large
    TypeRole.HEADLINE_MEDIUM -> R.string.appearance_type_headline_medium
    TypeRole.HEADLINE_SMALL -> R.string.appearance_type_headline_small
    TypeRole.TITLE_LARGE -> R.string.appearance_type_title_large
    TypeRole.TITLE_MEDIUM -> R.string.appearance_type_title_medium
    TypeRole.TITLE_SMALL -> R.string.appearance_type_title_small
    TypeRole.BODY_LARGE -> R.string.appearance_type_body_large
    TypeRole.BODY_MEDIUM -> R.string.appearance_type_body_medium
    TypeRole.BODY_SMALL -> R.string.appearance_type_body_small
    TypeRole.LABEL_LARGE -> R.string.appearance_type_label_large
    TypeRole.LABEL_MEDIUM -> R.string.appearance_type_label_medium
    TypeRole.LABEL_SMALL -> R.string.appearance_type_label_small
}

private fun ElevationRole.labelRes(): StringResource = when (this) {
    ElevationRole.CARD -> R.string.appearance_elevation_card
    ElevationRole.FAB -> R.string.appearance_elevation_fab
    ElevationRole.DIALOG -> R.string.appearance_elevation_dialog
    ElevationRole.SHEET -> R.string.appearance_elevation_sheet
}

@Preview(name = "Чёрно-белые элементы · светлая", showBackground = true, widthDp = 360, locale = "ru")
@Preview(name = "Чёрно-белые элементы · шрифт 2×", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun MonochromeControlsCardPreview() {
    VdvoemTheme(darkTheme = false) {
        MonochromeControlsCard(checked = true, onCheckedChange = {})
    }
}

@Preview(name = "Чёрно-белые элементы · тёмная", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun MonochromeControlsCardDarkPreview() {
    VdvoemTheme(darkTheme = true) {
        MonochromeControlsCard(checked = true, onCheckedChange = {})
    }
}

@Preview(name = "Скругление панели · светлая", showBackground = true, widthDp = 360, locale = "ru")
@Preview(name = "Скругление панели · шрифт 2×", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun RoundedBottomNavigationCardPreview() {
    VdvoemTheme(darkTheme = false) {
        RoundedBottomNavigationCard(checked = true, onCheckedChange = {})
    }
}

@Preview(name = "Скругление панели · тёмная", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun RoundedBottomNavigationCardDarkPreview() {
    VdvoemTheme(darkTheme = true) {
        RoundedBottomNavigationCard(checked = false, onCheckedChange = {})
    }
}

@Preview(name = "Редактор · светлая", showBackground = true, locale = "ru")
@Preview(name = "Редактор · шрифт 2×", showBackground = true, widthDp = 360, locale = "ru")
@Preview(name = "Редактор · тёмная", showBackground = true, locale = "ru")
@Composable
private fun AppearanceEditorScreenPreview() {
    VdvoemTheme {
        AppearanceEditorScreen(
            appearance = AppearanceSettings(),
            onChange = {},
            onBack = {}
        )
    }
}

@Preview(showBackground = true, backgroundColor = 0xFF1A1113)
@Composable
private fun AppearanceEditorScreenDarkPreview() {
    VdvoemTheme(darkTheme = true) {
        AppearanceEditorScreen(
            appearance = AppearanceSettings(),
            onChange = {},
            onBack = {}
        )
    }
}

@Preview(name = "Цвета · светлая", showBackground = true, backgroundColor = 0xFFFFF8F8, locale = "ru")
@Composable
private fun ColorsOnlyLightPreview() {
    VdvoemTheme {
        AppearanceEditorScreen(
            appearance = AppearanceSettings(),
            onChange = {},
            onBack = {},
            colorsOnly = true
        )
    }
}

@Preview(name = "Цвета · тёмная", showBackground = true, backgroundColor = 0xFF1A1113, locale = "ru")
@Composable
private fun ColorsOnlyDarkPreview() {
    VdvoemTheme(darkTheme = true) {
        AppearanceEditorScreen(
            appearance = AppearanceSettings(),
            onChange = {},
            onBack = {},
            colorsOnly = true
        )
    }
}

@Preview(name = "Цвета · шрифт 2×", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun ColorsOnlyLargeFontPreview() {
    VdvoemTheme {
        AppearanceEditorScreen(
            appearance = AppearanceSettings(),
            onChange = {},
            onBack = {},
            colorsOnly = true
        )
    }
}

@Preview(name = "Образец на фоне карточки · светлая", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun ColorRoleRowLightPreview() {
    VdvoemTheme(darkTheme = false, dynamicColor = false) {
        VdvoemCard {
            ColorRoleRow(
                role = ColorRole.SURFACE_CONTAINER_LOW,
                draft = AppearanceSettings(),
                dark = false,
                quickLabel = true,
                onClick = {}
            )
        }
    }
}

@Preview(name = "Образец на фоне карточки · тёмная", showBackground = true, widthDp = 360, locale = "ru")
@Composable
private fun ColorRoleRowDarkPreview() {
    VdvoemTheme(darkTheme = true, dynamicColor = false) {
        VdvoemCard {
            ColorRoleRow(
                role = ColorRole.SURFACE_CONTAINER_LOW,
                draft = AppearanceSettings(),
                dark = true,
                quickLabel = true,
                onClick = {}
            )
        }
    }
}

@Preview(showBackground = true)
@Composable
private fun HueWheelPickerPreview() {
    VdvoemTheme {
        HueWheelPicker(hue = 330f, saturation = 72f, brightness = 86f, onHueChange = {})
    }
}

@Preview(showBackground = true)
@Composable
private fun SaturationBrightnessPalettePreview() {
    VdvoemTheme {
        SaturationBrightnessPalette(
            hue = 330f,
            saturation = 72f,
            brightness = 86f,
            onSelectionChange = { _, _ -> }
        )
    }
}

@Preview(showBackground = true)
@Composable
private fun ColorPickerDialogPreview() {
    VdvoemTheme {
        ColorPickerDialog(
            role = ColorRole.PRIMARY,
            initial = Color(0xFF8E4A5F),
            colorClipboard = listOf(0xFF8E4A5F, 0xFF6EBF1D, 0xFF36618F),
            colorOverrides = emptyMap(),
            hasOverride = true,
            onDismiss = {},
            onReset = {},
            onConfirm = {}
        )
    }
}

@Preview(name = "Выбор цвета · горизонтально · крупный шрифт", widthDp = 800, heightDp = 360)
@Composable
private fun ColorPickerDialogLandscapeLargeFontPreview() {
    VdvoemTheme {
        ColorPickerDialog(
            role = ColorRole.BACKGROUND,
            quickLabel = true,
            initial = Color(0xFFFFF8F8),
            colorClipboard = emptyList(),
            colorOverrides = emptyMap(),
            hasOverride = false,
            onDismiss = {},
            onReset = {},
            onConfirm = {}
        )
    }
}

@Preview(name = "Буфер цветов", showBackground = true)
@Composable
private fun SavedColorClipboardPreview() {
    VdvoemTheme {
        SavedColorClipboard(
            currentColor = Color(0xFF8E4A5F),
            colors = listOf(0xFF8E4A5F, 0xFF6EBF1D, 0xFF36618F),
            onColorSelected = {},
            modifier = Modifier.padding(VdvoemSpacing.lg)
        )
    }
}

@Preview(name = "Выбор цвета · узкий экран · шрифт 2×", widthDp = 360, heightDp = 640, locale = "ru")
@Composable
private fun ColorPickerDialogLargeFontPreview() {
    VdvoemTheme {
        ColorPickerDialog(
            role = ColorRole.SURFACE_CONTAINER_LOW,
            quickLabel = true,
            initial = MaterialTheme.colorScheme.surfaceContainerLow,
            colorClipboard = emptyList(),
            colorOverrides = emptyMap(),
            hasOverride = true,
            onDismiss = {},
            onReset = {},
            onConfirm = {}
        )
    }
}
