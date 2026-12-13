package app.vdvoem.core.ui.components

import androidx.compose.ui.window.DialogProperties

/** Платформенная настройка окна формы для корректного размещения над клавиатурой. */
internal expect fun formDialogProperties(): DialogProperties
