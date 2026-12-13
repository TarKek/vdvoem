package app.vdvoem.feature.settings

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import platform.Foundation.NSBundle

@Composable
internal actual fun rememberAppVersion(): String = remember {
    NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleShortVersionString") as? String
        ?: NSBundle.mainBundle.objectForInfoDictionaryKey("CFBundleVersion") as? String
        ?: ""
}
