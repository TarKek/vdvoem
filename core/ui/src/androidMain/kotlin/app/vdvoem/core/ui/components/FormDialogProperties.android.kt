package app.vdvoem.core.ui.components

import androidx.compose.ui.window.DialogProperties

internal actual fun formDialogProperties(): DialogProperties =
    DialogProperties(decorFitsSystemWindows = false)
