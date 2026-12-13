package app.vdvoem.update

/** Android-обновление APK; на iOS распространение выполняется через App Store/TestFlight. */
data class UpdateInfo(val version: String, val apkUrl: String, val notes: String = "")
