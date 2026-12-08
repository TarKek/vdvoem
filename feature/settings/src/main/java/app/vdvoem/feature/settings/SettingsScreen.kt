package app.vdvoem.feature.settings

import android.content.Context
import android.os.Build
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import app.vdvoem.core.domain.settings.AppSettings
import app.vdvoem.core.domain.settings.ThemeMode
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemRadioButton as RadioButton
import app.vdvoem.core.ui.components.VdvoemSwitch as Switch
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme

/**
 * Настройки: каждая строка — заголовок и пояснение простыми словами.
 * Заголовок экрана даёт верхняя панель, поэтому hero-карточку не дублируем.
 */
@Composable
fun SettingsScreen(
    state: AppSettings,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onOpenAppearanceEditor: () -> Unit,
    modifier: Modifier = Modifier
) {
    val dynamicColorSupported = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(
            start = VdvoemSpacing.screenHorizontal,
            end = VdvoemSpacing.screenHorizontal,
            top = VdvoemSpacing.lg,
            bottom = VdvoemSpacing.listBottom
        ),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        item(key = "appearance_header") {
            SettingsSectionHeader(
                title = stringResource(R.string.settings_section_appearance),
                caption = stringResource(R.string.settings_section_appearance_hint)
            )
        }

        item(key = "appearance") {
            VdvoemCard {
                Column(modifier = Modifier.selectableGroup()) {
                    ThemeMode.entries.forEach { mode ->
                        ThemeOptionRow(
                            mode = mode,
                            selected = state.themeMode == mode,
                            onClick = { onThemeModeChange(mode) }
                        )
                    }
                }
                RowDivider()
                DynamicColorRow(
                    checked = state.dynamicColor && dynamicColorSupported,
                    enabled = dynamicColorSupported,
                    onCheckedChange = onDynamicColorChange
                )
                RowDivider()
                AppearanceEntryRow(onClick = onOpenAppearanceEditor)
            }
        }

        item(key = "data_header") {
            SectionHeader(
                title = stringResource(R.string.settings_section_data),
                modifier = Modifier.padding(top = VdvoemSpacing.lg)
            )
        }

        item(key = "data") {
            VdvoemCard {
                InfoRow(
                    title = stringResource(R.string.settings_data_backup_title),
                    text = stringResource(R.string.settings_data_backup_text)
                )
                InfoRow(
                    title = stringResource(R.string.settings_data_restore_title),
                    text = stringResource(R.string.settings_data_restore_text)
                )
                InfoRow(
                    title = stringResource(R.string.settings_data_storage_title),
                    text = stringResource(R.string.settings_data_storage_text)
                )
            }
        }

        item(key = "about_header") {
            SectionHeader(
                title = stringResource(R.string.settings_section_about),
                modifier = Modifier.padding(top = VdvoemSpacing.lg)
            )
        }

        item(key = "about") {
            AboutCard()
        }
    }
}

@Composable
private fun SettingsSectionHeader(title: String, caption: String) {
    Column(
        modifier = Modifier.padding(top = VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
    ) {
        SectionHeader(title = title)
        Text(
            text = caption,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Строка выбора темы: название и что именно она делает. */
@Composable
private fun ThemeOptionRow(
    mode: ThemeMode,
    selected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .clip(MaterialTheme.shapes.small)
            .selectable(
                selected = selected,
                role = Role.RadioButton,
                onClick = onClick
            )
            .padding(vertical = VdvoemSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
        ) {
            Text(
                text = stringResource(mode.labelRes()),
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal
            )
            if (mode == ThemeMode.SYSTEM) {
                Text(
                    text = stringResource(mode.hintRes()),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        RadioButton(selected = selected, onClick = null)
    }
}

/** Material You: переключатель с объяснением, что он делает и когда доступен. */
@Composable
private fun DynamicColorRow(
    checked: Boolean,
    enabled: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .clip(MaterialTheme.shapes.small)
            .toggleable(
                value = checked,
                enabled = enabled,
                role = Role.Switch,
                onValueChange = onCheckedChange
            )
            .padding(vertical = VdvoemSpacing.sm),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(end = VdvoemSpacing.sm)
        ) {
            Text(
                text = stringResource(R.string.settings_dynamic_title),
                style = MaterialTheme.typography.bodyLarge,
                color = if (enabled) {
                    MaterialTheme.colorScheme.onSurface
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            Text(
                text = stringResource(
                    if (enabled) {
                        R.string.settings_dynamic_subtitle
                    } else {
                        R.string.settings_dynamic_subtitle_unavailable
                    }
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = null,
            enabled = enabled
        )
    }
}

/** Вход в редактор тонкой настройки: цвета, скругления, отступы, размеры и шрифты вручную. */
@Composable
private fun AppearanceEntryRow(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = VdvoemSpacing.sm),
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
        ) {
            Text(
                text = stringResource(R.string.appearance_entry_title),
                style = MaterialTheme.typography.bodyLarge
            )
            Text(
                text = stringResource(R.string.appearance_entry_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** Информационная строка блока «Данные»: что за действие и зачем оно нужно. */
@Composable
private fun InfoRow(title: String, text: String) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun RowDivider() {
    HorizontalDivider(modifier = Modifier.padding(vertical = VdvoemSpacing.xs))
}

@Composable
private fun AboutCard() {
    val version = rememberAppVersion()
    Column(modifier = Modifier.fillMaxWidth()) {
        Text(
            text = stringResource(R.string.settings_app_name),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.xs))
        Text(
            text = stringResource(R.string.settings_version, version),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.sm))
        Text(
            text = stringResource(R.string.settings_about_text),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(modifier = Modifier.height(VdvoemSpacing.md))
        Text(
            text = stringResource(R.string.settings_copyright),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun rememberAppVersion(): String {
    val context = LocalContext.current
    return remember(context) { appVersion(context) }
}

@Suppress("DEPRECATION")
private fun appVersion(context: Context): String = runCatching {
    context.packageManager.getPackageInfo(context.packageName, 0).versionName
}.getOrNull().orEmpty()

private fun ThemeMode.labelRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system
    ThemeMode.LIGHT -> R.string.settings_theme_light
    ThemeMode.DARK -> R.string.settings_theme_dark
}

private fun ThemeMode.hintRes(): Int = when (this) {
    ThemeMode.SYSTEM -> R.string.settings_theme_system_hint
    ThemeMode.LIGHT -> R.string.settings_theme_light_hint
    ThemeMode.DARK -> R.string.settings_theme_dark_hint
}

@Preview(name = "Settings Light", showBackground = true)
@Preview(name = "Settings Dark", showBackground = true, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(name = "Settings Large text", showBackground = true, fontScale = 2f)
@Composable
private fun SettingsScreenPreview() {
    VdvoemTheme {
        SettingsScreen(
            state = AppSettings(),
            onThemeModeChange = {},
            onDynamicColorChange = {},
            onOpenAppearanceEditor = {}
        )
    }
}
