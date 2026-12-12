package app.vdvoem.feature.settings

import androidx.compose.runtime.Composable

/** Версия установленного приложения из PackageManager / главного NSBundle. */
@Composable
internal expect fun rememberAppVersion(): String
