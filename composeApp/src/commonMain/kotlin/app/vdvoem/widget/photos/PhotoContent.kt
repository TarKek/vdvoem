@file:OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)

package app.vdvoem.widget.photos

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import app.vdvoem.core.ui.components.SectionHeader
import app.vdvoem.core.ui.components.VdvoemAlertDialog
import app.vdvoem.core.ui.components.VdvoemButton
import app.vdvoem.core.ui.components.VdvoemCard
import app.vdvoem.core.ui.components.VdvoemFilterChip
import app.vdvoem.core.ui.components.VdvoemOutlinedButton
import app.vdvoem.core.ui.components.VdvoemTextButton
import app.vdvoem.core.ui.theme.VdvoemSizes
import app.vdvoem.core.ui.theme.VdvoemSpacing
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.resources.*
import org.jetbrains.compose.resources.stringResource
import org.jetbrains.compose.ui.tooling.preview.Preview

@Composable
internal fun PhotoContent(
    state: PhotoState,
    viewer: Boolean,
    settings: () -> Unit,
    open: (Int, String?) -> Unit,
    retry: () -> Unit,
    edit: (PhotoEdit) -> Unit,
    pick: (String?) -> Unit,
    modifier: Modifier = Modifier
) {
    val spacing = VdvoemSpacing
    val selection = state.selection
    val enabled = !state.busy
    var confirm by remember(selection?.id, selection?.key) { mutableStateOf<PhotoEdit?>(null) }
    confirm?.let { change ->
        VdvoemAlertDialog(
            onDismissRequest = { confirm = null },
            title = { Text(stringResource(if (change == PhotoEdit.Reset) Res.string.photos_reset_title else Res.string.photos_remove_title)) },
            text = { Text(stringResource(Res.string.photos_original)) },
            confirmButton = {
                VdvoemTextButton(onClick = { confirm = null; edit(change) }) {
                    Text(stringResource(if (change == PhotoEdit.Reset) Res.string.photos_reset else Res.string.photos_remove))
                }
            },
            dismissButton = { VdvoemTextButton(onClick = { confirm = null }) { Text(stringResource(Res.string.photos_cancel)) } }
        )
    }
    key(viewer) {
        Column(
            modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = spacing.screenHorizontal).padding(top = spacing.lg, bottom = spacing.listBottom),
            verticalArrangement = Arrangement.spacedBy(spacing.md)
        ) {
            if (state.busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            state.error?.let { problem ->
                Text(stringResource(when (problem) {
                    PhotoError.IMPORT -> Res.string.photos_failed
                    PhotoError.PICKER -> Res.string.photos_picker_error
                    PhotoError.STORAGE -> Res.string.photos_storage_error
                }), Modifier.semantics { liveRegion = LiveRegionMode.Polite }, color = MaterialTheme.colorScheme.error)
                VdvoemOutlinedButton(onClick = retry) { Text(stringResource(Res.string.photos_reload)) }
            }
            if (selection == null) return@Column
            val album = selection.album
            val photos = album.photos
            val id = selection.id
            val current = selection.key
            val position = photos.indexOfFirst { it == current }
            if (!viewer) {
                SectionHeader(stringResource(Res.string.photos_target))
                Choices {
                    (listOf(0) + selection.ids).forEach { item ->
                        Choice(if (item == 0) stringResource(Res.string.photos_default) else
                            stringResource(Res.string.photos_widget, item), id == item, enabled) { open(item, null) }
                    }
                }
                if (id == 0 || !selection.customized) Text(
                    stringResource(if (id == 0) Res.string.photos_default_hint else Res.string.photos_inherited),
                    style = MaterialTheme.typography.bodyMedium
                )
            }
            if (current != null) {
                val label = stringResource(Res.string.photos_position, position + 1, photos.size)
                SectionHeader(label)
                val image = selection.image
                if (image == null) {
                    Text(stringResource(Res.string.photos_missing), color = MaterialTheme.colorScheme.error)
                } else {
                    val ratio = if (viewer) image.width.toFloat() / image.height else
                        VdvoemSizes.widgetWidth / VdvoemSizes.widgetHeight
                    Image(image, label, Modifier.fillMaxWidth().heightIn(max = VdvoemSizes.sheetMax)
                        .aspectRatio(ratio.coerceIn(0.6f, 3f)).clip(MaterialTheme.shapes.large),
                        contentScale = if (viewer || !album.crop) ContentScale.Fit else ContentScale.Crop)
                }
            } else if (viewer && photos.isNotEmpty()) {
                Text(stringResource(Res.string.photos_missing), color = MaterialTheme.colorScheme.error)
            } else {
                VdvoemCard(Modifier.fillMaxWidth()) { Text(stringResource(Res.string.photos_empty)) }
            }
            if (viewer) {
                VdvoemButton(onClick = settings, enabled = enabled) { Text(stringResource(Res.string.photos_settings)) }
                return@Column
            }
            if (photos.size > 1) {
                Choices {
                    VdvoemOutlinedButton(onClick = { open(id, photos[(position + photos.size - 1) % photos.size]) }, enabled = enabled) {
                        Text(stringResource(Res.string.photos_previous))
                    }
                    VdvoemOutlinedButton(onClick = { open(id, photos[(position + 1) % photos.size]) }, enabled = enabled) {
                        Text(stringResource(Res.string.photos_next))
                    }
                }
                if (current != null) VdvoemButton(onClick = { edit(PhotoEdit.Show(current)) }, enabled = enabled && selection.image != null) {
                    Text(stringResource(Res.string.photos_show))
                }
            }
            Choices {
                if (photos.size < PHOTO_LIMIT) VdvoemButton(onClick = { pick(null) }, enabled = enabled) {
                    Text(stringResource(Res.string.photos_add))
                }
                if (current != null) {
                    VdvoemOutlinedButton(onClick = { pick(current) }, enabled = enabled) { Text(stringResource(Res.string.photos_replace)) }
                    VdvoemTextButton(onClick = { confirm = PhotoEdit.Remove(current) }, enabled = enabled) {
                        Text(stringResource(Res.string.photos_remove))
                    }
                }
            }
            Text(stringResource(Res.string.photos_privacy, PHOTO_LIMIT), style = MaterialTheme.typography.bodyMedium)
            if (photos.isNotEmpty()) {
                SectionHeader(stringResource(Res.string.photos_scale))
                Choices {
                    Choice(stringResource(Res.string.photos_fit), !album.crop, enabled) { edit(PhotoEdit.Scale(false)) }
                    Choice(stringResource(Res.string.photos_crop), album.crop, enabled) { edit(PhotoEdit.Scale(true)) }
                }
            }
            if (photos.size > 1) {
                SectionHeader(stringResource(Res.string.photos_interval))
                Choices {
                    intervals.forEach { minutes ->
                        val label = when (minutes) {
                            0 -> stringResource(Res.string.photos_manual)
                            30 -> stringResource(Res.string.photos_half_hour)
                            else -> stringResource(Res.string.photos_hours, minutes / 60)
                        }
                        Choice(label, minutes == album.minutes, enabled) { edit(PhotoEdit.Interval(minutes, current)) }
                    }
                }
                if (album.minutes > 0) {
                    Choices {
                        Choice(stringResource(Res.string.photos_order), !album.shuffled, enabled) { edit(PhotoEdit.Order(false, current)) }
                        Choice(stringResource(Res.string.photos_random), album.shuffled, enabled) { edit(PhotoEdit.Order(true, current)) }
                    }
                    Text(stringResource(Res.string.photos_delay), style = MaterialTheme.typography.bodyMedium)
                }
            }
            if (id > 0 && selection.customized) VdvoemTextButton(onClick = { confirm = PhotoEdit.Reset }, enabled = enabled) {
                Text(stringResource(Res.string.photos_reset))
            }
        }
    }
}

@Composable
private fun Choices(content: @Composable FlowRowScope.() -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(VdvoemSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(VdvoemSpacing.xs), content = content)
}

@Composable
private fun Choice(text: String, selected: Boolean, enabled: Boolean, click: () -> Unit) {
    VdvoemFilterChip(selected, { if (!selected) click() }, { Text(text) },
        modifier = Modifier.heightIn(min = VdvoemSizes.minimumTouchTarget), enabled = enabled)
}

@Preview
@Composable
private fun PhotosPreview() = VdvoemTheme {
    val selection = Selection(0, listOf(12, 17), Album(), false, null, null)
    PhotoContent(PhotoState(selection), false, {}, { _, _ -> }, {}, {}, {})
}

@Preview
@Composable
private fun MissingPhotoPreview() = VdvoemTheme(darkTheme = true) {
    val selection = Selection(12, listOf(12), Album(listOf("a", "b")), true, "a", null)
    PhotoContent(PhotoState(selection), false, {}, { _, _ -> }, {}, {}, {})
}
