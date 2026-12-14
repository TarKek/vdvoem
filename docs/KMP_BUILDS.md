# Сборки KMP и CI

Документ фиксирует выбранные цели и границы доказательств. Локальный Android прогон
2026-12-08 выполнен. Исходники и workflow опубликованы в открытом репозитории
[karpik-dudu/vdvoem-kmp](https://github.com/karpik-dudu/vdvoem-kmp).
Фактические результаты удалённых запусков фиксируются отдельно от состава workflow.

## Зафиксированный набор

| Слой | Версия/цель | Статус выбора |
|---|---|---|
| Kotlin + Compose compiler | 2.2.21 | root migration baseline |
| Compose Multiplatform | 1.9.3 | stable release with iOS fixes |
| Gradle / AGP | 8.9 / 8.7.3 | current wrapper and Android baseline |
| KSP | 2.2.21-2.0.4 | Kotlin-matched processor |
| Room / SQLite | 2.7.2 / 2.5.2 | KMP Room + one driver policy |
| DataStore | 1.1.7 | preserves preferences format |
| Lifecycle / Navigation | 2.9.4 / 2.9.0 | selected common APIs; CMP 1.9.3 publishes newer compatibility metadata around them |
| Koin | 4.1.1 | Согласован с Lifecycle 2.9.x после Native ABI-ошибки Koin 4.0.0; фактическая Xcode-проверка отмечается отдельно в KMP_ACCEPTANCE.md |
| Ktor | 2.3.12 | existing wire protocol and Darwin/OkHttp split |
| Coroutines / datetime | 1.10.2 / 0.7.1 | общий граф CMP; Instant/Clock из kotlin.time |

The version table is not a successful-build claim. All current core/feature modules
declare `iosArm64`, `iosSimulatorArm64`, and `iosX64`; the iOS workflow still has to
prove that the complete Kotlin/Native dependency graph and Xcode host compile.

## Apple runner decision

### Required path: arm64

```yaml
runs-on: macos-15
DEVELOPER_DIR: /Applications/Xcode_26.0.1.app/Contents/Developer
```

- Current GitHub standard label: `macos-15` (Apple M1, arm64, 3 CPU, 7 GB RAM).
- Pinned installed Xcode: **26.0.1**, build 17A400.
- Pinned SDK/runtime: iOS **26.0**, `iphonesimulator26.0`.
- Kotlin target/task: `iosSimulatorArm64`, for example
  `:composeApp:linkDebugFrameworkIosSimulatorArm64`.
- Simulator device: iPhone 16, created ephemerally with `simctl`, deleted on exit.

`macos-15-arm64` is **not** a current standard public GitHub-hosted label. Do not
use it as a fallback. The official runner labels and hardware are listed in
[GitHub-hosted runners](https://docs.github.com/en/actions/reference/runners/github-hosted-runners);
the installed Xcode and simulator SDK are listed in the
[macOS 15 arm64 image manifest](https://github.com/actions/runner-images/blob/main/images/macos/macos-15-arm64-Readme.md).

### Optional path: Intel/x64

```yaml
runs-on: macos-15-intel
DEVELOPER_DIR: /Applications/Xcode_26.0.1.app/Contents/Developer
```

- Kotlin target/task: `iosX64`, for example `:composeApp:linkDebugFrameworkIosX64`.
- It is manual-only because all common modules in the dependency graph must declare
  `iosX64`; `composeApp` alone declaring it is insufficient.
- This job is a compatibility check, not a reason to make x64 the primary runner.

`macos-26` is not used for this baseline: its manifest no longer lists Xcode 26.0.
The old `macos-14` family is retired for GitHub Actions, so it is not a stable pin.

## Workflow map

### Android (`.github/workflows/android.yml`)

1. Ubuntu 24.04 + JDK 21.
2. `testDebugUnitTest`, app lint, debug/release APKs.
3. Missing signing secrets do not fail a fork PR: debug is built and release is
   uploaded as `*-unsigned.apk`. A complete secret set uses the existing keystore.
4. A tag publishes a release only when signing was actually configured.
5. Separate KVM emulator job runs real `connectedKmpQaDebugAndroidTest -PkmpQa=true`, exercises pair
   editing, keyboard, light/dark, large text, rotation and force-stop persistence.

Runner, UI Automator dependencies and instrumentation runner are present in
`app/build.gradle.kts` and `app/src/androidTest/java/app/vdvoem/ci/AppSmokeTest.kt`;
the local isolated physical-device smoke passed on Samsung SM-A226B.

Для физического устройства QA APK собираются отдельно:
`./gradlew :app:assembleKmpQaDebug :app:assembleKmpQaDebugAndroidTest -PkmpQa=true`.
Пакеты — `app.vdvoem.kmpqa` и `app.vdvoem.kmpqa.test`; запуск этой проверки не
требует установки production-пакета. Без `-PkmpQa=true` остаются обычные debug/release
варианты. Suite включает открытие независимой legacy v13 fixture с identity и без него.

### iOS Simulator (`.github/workflows/ios.yml`)

The workflow checks the pinned Xcode path and CPU before invoking Gradle. It never
downloads an SDK or simulator runtime. It runs Kotlin Native framework/tests, builds
the checked-in `iosApp/Vdvoem.xcodeproj` without signing, then runs XCTest on light,
dark and large-text states. Evidence is uploaded as xcresult/log/screenshot artifacts.

The Xcode host is UIKit-only: `AppDelegate.swift` calls the shared
`MainViewControllerKt.MainViewController()`. No SwiftUI screens are introduced.

Xcode build phase запускает `:composeApp:embedAndSignAppleFrameworkForXcode`:
в Compose 1.9.3 эта задача также копирует ресурсы в `.app/compose-resources`.
Одна `link…Framework…` этого не делает. CI проверяет наличие каталога до UI-тестов.
Unsigned simulator build сохраняет `CODE_SIGNING_ALLOWED=NO`.

### IPA для SideStore и AltStore Classic (`.github/workflows/ios-sideload.yml`)

После публикации APK для тега `vX.Y.Z` задание `sideload` добавляет к тому же релизу
`vdvoem-X.Y.Z-sideload.ipa`. Для существующего релиза запустите **iOS sideload IPA**
в Actions из `main` и введите его тег. Скрипты упаковки берутся из выбранной ветки,
исходники приложения — из тега. Повторная публикация заменяет одноимённый IPA.

Xcode собирает Release для iPhoneOS arm64 без сертификата Apple. CI проверяет платформу
исполняемых файлов, ресурсы Compose, идентификатор и версию приложения. В копии
`Payload/Vdvoem.app` исключается расширение WidgetKit, которому нужна общая App Group.
Пользователь подписывает IPA при установке через SideStore или AltStore Classic.

### iOS device archive (`.github/workflows/ios-device-archive.yml`)

Manual `workflow_dispatch` only. It requires these repository/environment secrets:

- `IOS_CERTIFICATE_P12_BASE64`
- `IOS_CERTIFICATE_PASSWORD`
- `IOS_PROVISION_PROFILE_BASE64`
- `IOS_PROVISIONING_PROFILE_NAME`
- `IOS_TEAM_ID`

It creates a temporary keychain, archives the app, exports an IPA artifact, and
deletes the keychain/profile material. It does **not** publish to TestFlight or App
Store and does not require an Apple ID login in CI. The archive is a physical-device
signing artifact, not proof of installation on a physical iPhone.

### Ephemeral backend (`.github/workflows/backend.yml`)

Ubuntu starts PostgreSQL 16 as a per-job service and runs the real `server` Ktor
distribution against loopback only. The contract script verifies authentication,
pair invitation, `serverTime` as an opaque cursor, LWW, tombstones, surprise
visibility and revocation. No production URL, production database, admin token or
external server is used.

This is deliberately not fake Android↔iOS E2E: it tests the actual backend HTTP
contract. Two-app sync on Android/iOS remains a separate, currently unverified item.

## Evidence categories

| Category | Covered by these files | Not claimed |
|---|---|---|
| Unit/integration | Android Gradle tests; server JVM tests; disposable PostgreSQL still required | PostgreSQL integration locally |
| Android emulator | workflow with real app instrumentation and screenshots | local emulator unavailable; physical Android device is reported separately |
| iOS simulator | real UIKit host/XCTest and screenshots | physical iPhone, push/background |
| Signing | manual IPA archive path with supplied credentials | TestFlight/App Store publication |
| Sync | server contract with two server identities | two installed apps syncing end-to-end |

## Official compatibility evidence

- [Kotlin Multiplatform compatibility guide](https://www.jetbrains.com/help/kotlin-multiplatform-dev/multiplatform-compatibility-guide.html)
- [Compose Multiplatform compatibility and versions](https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-compatibility-and-versioning.html)
- [Compose Multiplatform 1.9.3 release](https://github.com/JetBrains/compose-multiplatform/releases/tag/v1.9.3)
- [Room 2.7.2 release notes](https://developer.android.com/jetpack/androidx/releases/room#2.7.2)
- [Room KMP setup](https://developer.android.com/kotlin/multiplatform/room)
- [DataStore release notes](https://developer.android.com/jetpack/androidx/releases/datastore)
- [Kotlin KSP Multiplatform](https://kotlinlang.org/docs/ksp-multiplatform.html)
- [Kotlin direct iOS integration](https://kotlinlang.org/docs/multiplatform/multiplatform-direct-integration.html)
