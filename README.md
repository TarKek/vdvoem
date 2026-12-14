# Вдвоём · Tandem

Приложение для пары на Android и iOS: общий календарь, желания, подарки и магазин
модулей, где каждая пара включает только нужные функции. Исходники открыты;
общие экраны и логика перенесены в Kotlin Multiplatform + Compose Multiplatform.

**Статус миграции:** Android собирается; 245 unit-тестов и smoke на физическом
Android прошли. iOS, эмулятор и PostgreSQL проверяются отдельными заданиями
GitHub Actions. Полный Android↔iOS обмен ещё не подтверждён.

Сборки и отчёты доступны на вкладке **Actions**. Workflow `Android build and smoke`
публикует APK в артефакте `vdvoem-android-apks`; `iOS Simulator` собирает приложение
для симулятора без Apple-аккаунта.

**Установка на iPhone с iOS 16 или новее.** Скачайте `vdvoem-…-sideload.ipa`
из [последнего релиза](https://github.com/TarKek/vdvoem/releases/latest) и сохраните
в «Файлы». В настроенном SideStore или AltStore Classic откройте **My Apps**,
нажмите **+** и выберите IPA. Приложение подпишется при установке. В эту сборку
не входят системные виджеты.

На главной в приложении — встроенный виджет «Заметки и дела» с быстрым переходом к последним заметкам и общим делам. Раздел «Дневник пары» снят с пользовательского интерфейса; сохранённые ранее записи остаются в резервной копии и синхронизации для совместимости.

## Документация

| Файл | Что внутри |
|---|---|
| [ROADMAP.md](ROADMAP.md) | Продукт, MVP, архитектура, каталог модулей, фазы 0–6, бэклог идей |
| [docs/PAIRING.md](docs/PAIRING.md) | Гайд тестеру: установка, создание пары, проверка синхронизации, сброс |
| [docs/PLUGIN_SDK.md](docs/PLUGIN_SDK.md) | Контракт плагинов, общие и личные модули, как предложить свой через GitHub |
| [docs/KMP_MIGRATION.md](docs/KMP_MIGRATION.md) | Архитектура миграции и фактические результаты |
| [docs/KMP_BUILDS.md](docs/KMP_BUILDS.md) | GitHub Actions, артефакты и сборки iOS |
| [docs/KMP_ACCEPTANCE.md](docs/KMP_ACCEPTANCE.md) | Проверки данных и обмена между платформами |

## Что делаем первым (MVP v0.1)

- Календарь пары: события, повторения, напоминания
- Желания: приоритет, ссылка, режим «сюрприз»
- Подарки: идея → куплено → подарено, бюджет
- Магазин дополнений: включение/выключение модулей и их настройки
- Material 3, светлая/тёмная тема, динамические цвета
- Local-first: всё работает без сети
- Синхронизация пары — через существующий Ktor/PostgreSQL сервер; CI использует отдельную временную БД

## Стек (зафиксирован)

- Kotlin 2.2.21, AGP 8.7.3, Gradle 8.9, JDK 21
- Compose Multiplatform 1.9.3, Material 3 — без Expressive
- compileSdk 35, minSdk 26, targetSdk 35
- Room Multiplatform 2.7.2, KSP, DataStore, Navigation Compose, Ktor, Koin
- Пакет: `app.vdvoem`

## Структура

```
:app            тонкий Android host
:composeApp     общие экраны, навигация, DI и iOS framework
:core:ui        тема, токены, обёртки компонентов
:core:domain    модели и use cases, контракт модулей
:core:data      Room, DataStore, репозитории
:core:sync      общий протокол синхронизации и офлайн-очередь
:feature:calendar
:feature:wishes
:feature:gifts
:feature:store
iosApp/         UIKit host и Xcode project
iosWidgets/     WidgetKit extension
server/         Ktor/PostgreSQL backend
```

## Сборка Android

```powershell
# Укажите JAVA_HOME на установленный JDK 21 и sdk.dir в local.properties.
.\gradlew.bat :app:assembleDebug
adb install -r app\build\outputs\apk\debug\app-debug.apk
adb shell am start -W -n app.vdvoem/.MainActivity
```

Подробности сборки и CI — в [docs/KMP_BUILDS.md](docs/KMP_BUILDS.md).
