# Зависимости миграции

Сочетание выбрано для переноса существующего кода, а не для обновления всех библиотек.

| Зависимость | Было | Выбор | Причина |
|---|---|---|---|
| Kotlin и Compose compiler | 2.0.21 | 2.2.21 | Совместимость KMP с текущим AGP и Xcode 26.0 |
| Compose Multiplatform | Нет | 1.9.3 | Общий Material 3 UI, ресурсы и стабильная поддержка iOS |
| AGP | 8.7.3 | 8.7.3 | Поддерживается Kotlin 2.2.21, менять не требуется |
| Android Lint | 8.7.3 из AGP | 8.8.2 | Override `android.experimental.lint.version`: Compose 1.9 требует lint ≥8.8.2; штатный анализатор AGP 8.7 падает на Kotlin Analysis API |
| Gradle | 8.9 | 8.9 | Поддерживается выбранными Kotlin/AGP |
| KSP | 2.0.21-1.0.28 | 2.2.21-2.0.4 | Процессор для выбранного Kotlin и Room KMP |
| Room | 2.6.1 | 2.7.2 | Stable KMP; исправления native KSP и возврата iOS из фона |
| SQLite bundled | Нет | 2.5.2 | Один SQLite driver для Android/iOS, без смены схемы |
| DataStore preferences | 1.1.1 | 1.1.7 | Исправления KMP при сохранении формата preferences_pb |
| Ktor | 2.3.12 | 2.3.12 | Уже поддерживает OkHttp и Darwin, протокол остаётся прежним |
| Koin | 4.0.0 | 4.1.1 | Согласование inline Compose ViewModel API с Lifecycle 2.9.x: 4.0.0 оставляет ссылку на отсутствующий Native stableprop getter; 4.1.1 собран с Lifecycle 2.9.3. Android и общий Koin согласованы, результат Xcode проверяется отдельно |
| Coroutines / Serialization | 1.8.1 / 1.7.3 | 1.10.2 / 1.7.3 | Транзитивный граф Lifecycle/CMP и агенты миграции используют Coroutines 1.10.2; JSON-контракт не меняется |
| kotlinx-datetime | Нет | 0.7.1 | Согласована с фактическим графом CMP Material 3; общая логика использует `kotlin.time.Instant/Clock` и kotlinx-datetime для календарных типов, сохраняя epoch millis |
| Navigation CMP | Android 2.8.4 | 2.9.0 | Общий NavHost и история навигации |
| Lifecycle CMP | Android 2.8.7 | 2.9.4 | Общие ViewModel, SavedStateHandle, жизненный цикл |

Не используются Material Expressive-компоненты. Версия библиотеки Material 3 может
отличаться от прежней Android 1.3.1; сохраняются роли, токены, компоненты и настройки.

Официальные основания:

- https://github.com/InsertKoinIO/koin/blob/4.1.1/projects/gradle/libs.versions.toml
  — Lifecycle 2.9.3 и Compose 1.8.2 в сборке Koin 4.1.1.
- https://github.com/InsertKoinIO/koin/blob/4.0.0/projects/compose/koin-compose-viewmodel/src/commonMain/kotlin/org/koin/compose/viewmodel/ViewModel.kt
  — inline `koinViewModel` читает `LocalViewModelStoreOwner` в значении аргумента.
- https://youtrack.jetbrains.com/issue/CMP-9241
  — тот же Native stableprop getter с CMP 1.9.3; upstream рекомендует Koin 4.1.x.

- https://www.jetbrains.com/help/kotlin-multiplatform-dev/multiplatform-compatibility-guide.html
  — Kotlin 2.2.21: Gradle 7.6.3–8.14, AGP 7.3.1–8.11.1, Xcode 26.0.
- https://www.jetbrains.com/help/kotlin-multiplatform-dev/compose-compatibility-and-versioning.html
  — соответствие Compose Multiplatform и Jetpack Compose, K2 и Compose compiler.
- https://developer.android.com/jetpack/androidx/releases/room#2.7.2
  — Room 2.7 stable KMP и native-исправления 2.7.2.
- https://developer.android.com/kotlin/multiplatform/room
  — общие DAO/entities, платформенный database builder, SQLite driver и транзакции.
- https://developer.android.com/develop/ui/compose/tooling/lint
  — минимальная версия анализатора Compose 1.9 и официальный override для старого AGP.
- https://github.com/Kotlin/kotlinx-datetime/blob/v0.7.1/README.md#deprecation-of-instant
  — в 0.7.x Instant/Clock предоставляются Kotlin stdlib как `kotlin.time`; календарные типы остаются в kotlinx-datetime.

Локально 2026-12-08 подтверждены Android APK, unit-тесты и lint с этим сочетанием.
На Windows с кириллицей в путях Gradle 8.9 записывает UTF-8 argfile, который Java
launcher читает в native encoding. Для JVM-тестов использован параметр
`'-Dorg.gradle.jvmargs=-Xmx3072m -Dfile.encoding=COMPAT'`; исходники остаются UTF-8,
в CI Linux/macOS этот Windows workaround не нужен.

2026-12-12: на текущем ПК прежнего JDK-пути из AGENTS нет. Для локальных проверок
используется установленный Temurin **21.0.13** в `$env:LOCALAPPDATA\Programs\jdk-21`,
`GRADLE_USER_HOME=C:\Users\Public\gradle-home` и уже скачанный Gradle8.9. Путь JDK
передаётся окружением, не закрепляется абсолютным Windows-путём для Linux/macOS CI.
Версии зависимостей календаря не менялись. `LocalDate.toEpochDays()` в datetime0.7.1
возвращает Long; новое хранилище проверяет диапазон перед преобразованием в Int.

Наличие версии в таблице не заменяет сборку. Фактические результаты локальных и CI
проверок фиксируются отдельно; iOS нельзя объявить проверенным на Windows.

Koin 4.1.1: `b0e028c`, Android `:app:assembleDebug testDebugUnitTest` — PASS,
248 тестов, 0 failures/errors/skipped. Intel Xcode проверяется run `48117433199`;
результат предыдущего Native-прогона на Koin 4.0.0 не заменяет эту проверку.
