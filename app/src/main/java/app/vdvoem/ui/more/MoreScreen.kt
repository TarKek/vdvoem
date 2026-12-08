package app.vdvoem.ui.more

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import app.vdvoem.core.ui.components.VdvoemModalBottomSheet as ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import app.vdvoem.R
import app.vdvoem.core.domain.module.AppModule
import app.vdvoem.data.HomePreferences
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemScreenHeading
import app.vdvoem.core.ui.components.VdvoemCheckbox as Checkbox
import app.vdvoem.core.ui.components.VdvoemTextButton as TextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.automaticContainerContent
import app.vdvoem.core.ui.theme.containerBackgroundColor

/**
 * Вкладка «Ещё»: сюда попадают всё, что не влезло в нижнюю панель
 * (в навигации по гайдлайнам Material 3 — не больше пяти пунктов).
 */
@Composable
fun MoreScreen(
    overflowModules: List<AppModule>,
    onOpenModule: (AppModule) -> Unit,
    onOpenStore: () -> Unit,
    onOpenConnect: () -> Unit,
    pairLabel: String? = null,
    bottomModules: List<AppModule> = emptyList(),
    navModules: List<AppModule> = emptyList(),
    onNavRoutesChange: (List<String>) -> Unit = {},
    onExport: () -> Unit,
    onImport: () -> Unit,
    updateVersion: String? = null,
    updateChecking: Boolean = false,
    updateDownloading: Boolean = false,
    updateFailed: Boolean = false,
    appVersion: String = "",
    onUpdateClick: () -> Unit = {},
    onOpenAppearanceEditor: () -> Unit = {},
    pendingCount: Int = 0,
    onSyncNow: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    var navSheetOpen by rememberSaveable { mutableStateOf(false) }
    var modulesSheetOpen by rememberSaveable { mutableStateOf(false) }

    if (navSheetOpen) {
        NavTabsSheet(
            selected = bottomModules.map { it.route },
            available = navModules,
            onChange = onNavRoutesChange,
            onDismiss = { navSheetOpen = false }
        )
    }
    if (modulesSheetOpen) {
        AllModulesSheet(
            modules = overflowModules,
            onOpen = { module ->
                modulesSheetOpen = false
                onOpenModule(module)
            },
            onDismiss = { modulesSheetOpen = false }
        )
    }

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
        item(key = "more_heading") {
            VdvoemScreenHeading(title = stringResource(R.string.more_title))
        }

        item(key = "more_store_header") {
            SectionHeader(
                title = stringResource(R.string.more_addons_title),
                modifier = Modifier.padding(top = VdvoemSpacing.sm)
            )
        }

        item(key = "more_store") {
            VdvoemCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    if (overflowModules.isNotEmpty()) {
                        MoreRow(
                            title = stringResource(R.string.more_all_modules),
                            description = pluralStringResource(
                                R.plurals.more_modules_count,
                                overflowModules.size,
                                overflowModules.size
                            ),
                            onClick = { modulesSheetOpen = true },
                            icon = Icons.AutoMirrored.Filled.List
                        )
                    }
                    MoreRow(
                        title = stringResource(R.string.more_store_title),
                        description = stringResource(R.string.more_store_summary),
                        onClick = onOpenStore,
                        icon = Icons.Filled.Star
                    )
                }
            }
        }

        item(key = "more_sync_header") {
            SectionHeader(
                title = stringResource(R.string.more_sync_section),
                modifier = Modifier.padding(top = VdvoemSpacing.sm)
            )
        }
        item(key = "more_sync") {
            VdvoemCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    MoreRow(
                        title = pairLabel ?: stringResource(R.string.more_sync_title),
                        description = stringResource(R.string.more_pair_connection_summary),
                        onClick = onOpenConnect,
                        icon = Icons.Filled.Favorite
                    )
                    if (pendingCount > 0) {
                        MoreRow(
                            title = stringResource(R.string.more_sync_now),
                            description = stringResource(R.string.more_sync_pending, pendingCount),
                            onClick = onSyncNow,
                            icon = Icons.Filled.Refresh
                        )
                    }
                }
            }
        }

        item(key = "more_data_header") {
            SectionHeader(
                title = stringResource(R.string.more_data_title),
                modifier = Modifier.padding(top = VdvoemSpacing.sm)
            )
        }

        item(key = "more_data") {
            VdvoemCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    MoreRow(
                        title = stringResource(R.string.backup_export),
                        description = stringResource(R.string.more_export_text),
                        onClick = onExport,
                        icon = Icons.Filled.KeyboardArrowUp
                    )
                    MoreRow(
                        title = stringResource(R.string.backup_import),
                        description = stringResource(R.string.more_import_text),
                        onClick = onImport,
                        icon = Icons.Filled.KeyboardArrowDown
                    )
                }
            }
        }

        item(key = "more_application_header") {
            SectionHeader(
                title = stringResource(R.string.more_application_section),
                modifier = Modifier.padding(top = VdvoemSpacing.sm)
            )
        }

        item(key = "more_application") {
            val current = bottomModules.map { stringResource(it.manifest.titleRes) }.joinToString(", ")
            val updateDescription = when {
                updateDownloading -> stringResource(R.string.more_update_downloading)
                updateChecking -> stringResource(R.string.more_update_checking)
                updateFailed -> stringResource(R.string.more_update_error)
                updateVersion != null -> stringResource(R.string.more_update_available, updateVersion)
                else -> stringResource(R.string.more_update_installed_version, appVersion)
            }
            VdvoemCard(modifier = Modifier.fillMaxWidth()) {
                Column(verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm)) {
                    MoreRow(
                        title = stringResource(R.string.more_nav_title),
                        description = current.ifBlank { stringResource(R.string.more_nav_summary) },
                        onClick = { navSheetOpen = true },
                        icon = Icons.AutoMirrored.Filled.List
                    )
                    MoreRow(
                        title = stringResource(R.string.more_appearance_title),
                        onClick = onOpenAppearanceEditor,
                        icon = Icons.Filled.Settings
                    )
                    MoreRow(
                        title = stringResource(R.string.more_update_title),
                        description = updateDescription,
                        onClick = onUpdateClick,
                        icon = Icons.Filled.Refresh
                    )
                }
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun AllModulesSheet(
    modules: List<AppModule>,
    onOpen: (AppModule) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(bottom = VdvoemSpacing.xl)
        ) {
            Text(
                text = stringResource(R.string.more_all_modules),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.padding(horizontal = VdvoemSpacing.screenHorizontal)
            )
            modules.forEach { module ->
                MoreRow(
                    title = stringResource(module.manifest.titleRes),
                    description = stringResource(module.manifest.descriptionRes),
                    onClick = { onOpen(module) },
                    icon = module.icon,
                    modifier = Modifier.padding(horizontal = VdvoemSpacing.screenHorizontal)
                )
            }
        }
    }
}

@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun NavTabsSheet(
    selected: List<String>,
    available: List<AppModule>,
    onChange: (List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(
                    start = VdvoemSpacing.screenHorizontal,
                    end = VdvoemSpacing.screenHorizontal,
                    bottom = VdvoemSpacing.xl
                )
        ) {
            Text(
                text = stringResource(R.string.nav_sheet_title),
                style = MaterialTheme.typography.titleLarge
            )
            Text(
                text = stringResource(R.string.nav_sheet_text),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = VdvoemSpacing.xs)
            )

            available.forEach { module ->
                val route = module.route
                val checked = route in selected
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
                        .toggleable(value = checked, role = Role.Checkbox) {
                            // При заполнении панели новый раздел вытесняет самый старый выбор.
                            val next = if (checked) {
                                selected - route
                            } else {
                                (selected + route).takeLast(HomePreferences.NAV_SLOTS)
                            }
                            onChange(next)
                        }
                        .padding(vertical = VdvoemSpacing.sm),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = module.icon,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(VdvoemSizes.iconMd)
                    )
                    Spacer(modifier = Modifier.size(VdvoemSpacing.md))
                    Text(
                        text = stringResource(module.manifest.titleRes),
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.weight(1f)
                    )
                    Checkbox(
                        checked = checked,
                        onCheckedChange = null
                    )
                }
            }

            TextButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.End)
                    .padding(top = VdvoemSpacing.sm)
            ) {
                Text(stringResource(R.string.nav_sheet_done))
            }
        }
    }
}

@Composable
private fun MoreRow(
    title: String,
    onClick: () -> Unit,
    icon: ImageVector,
    description: String? = null,
    modifier: Modifier = Modifier
) {
    val readableSupporting = automaticContainerContent(
        containerBackgroundColor(),
        MaterialTheme.colorScheme.onSurfaceVariant
    )
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = maxOf(VdvoemSizes.touchTarget, VdvoemSizes.minimumTouchTarget))
            .clip(MaterialTheme.shapes.small)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = VdvoemSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.md)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = readableSupporting,
            modifier = Modifier.size(VdvoemSizes.iconLg)
        )
        Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xxs)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                fontWeight = FontWeight.Medium
            )
            if (!description.isNullOrBlank()) {
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodySmall,
                    color = readableSupporting
                )
            }
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = readableSupporting,
            modifier = Modifier.size(VdvoemSizes.iconSm)
        )
    }
}

@Preview(showBackground = true, locale = "ru")
@Preview(showBackground = true, locale = "ru", uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(showBackground = true, locale = "ru", widthDp = 400, fontScale = 2f)
@Preview(showBackground = true, locale = "ru", widthDp = 400, fontScale = 2f, uiMode = android.content.res.Configuration.UI_MODE_NIGHT_YES)
@Preview(showBackground = true, locale = "ru", widthDp = 800, heightDp = 360, fontScale = 2f)
@Composable
private fun MoreScreenPreview() {
    VdvoemTheme {
        MoreScreen(
            overflowModules = emptyList(),
            onOpenModule = {},
            onOpenStore = {},
            onOpenConnect = {},
            onExport = {},
            onImport = {},
            updateVersion = "0.20.0",
            pendingCount = 2,
            modifier = Modifier.fillMaxSize()
        )
    }
}
