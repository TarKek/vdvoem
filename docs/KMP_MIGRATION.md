# Миграция «Вдвоём» на Android и iOS

## Исходная точка и правила

Миграция начата 2026-12-07 поверх текущей рабочей копии, включая локальные изменения
оформления и откат стекла. Это перенос продукта: существующие Android-данные, JSON,
идентификаторы, приватность и серверный протокол имеют приоритет перед удобством переноса.
Исходники опубликованы в открытом репозитории
[karpik-dudu/vdvoem-kmp](https://github.com/karpik-dudu/vdvoem-kmp);
production-сервер не используется для проверок.

Источники аудита: AGENTS.md, ROADMAP.md, актуальные NOTES.md, DESIGN.md,
docs/SYNC_API.md, docs/PAIRING.md, docs/PLUGIN_SDK.md, docs/CYCLE_SPEC.md;
исходники и тесты app, core/*, feature/*, server, .github/workflows.
Статус ниже описывает исходный код, а не успешный запуск на iOS.

## Карта исходной архитектуры

Android single-activity → VdvoemRoot → ModuleRegistry → AppModule.Screen.
Точка сборки приложения регистрирует Koin и объединяет желания/подарки и заметки/дела.
В ядре нет импортов feature; фичи не импортируют друг друга.

- core/domain: модели, контракты репозиториев, прогноз цикла, календарные расчёты,
  настройки и реестр. Несмотря на имя, сейчас зависит от Android Compose/ресурсных ID,
  java.time, System и UUID; перенос требует устранить эти зависимости.
- core/data: Room v13, DAO, репозитории, DataStore, сигнал локальных изменений.
- core/sync: Ktor/OkHttp, DTO/мапперы, LWW, persistent подтверждения отдельных версий,
  переход локальной пары в серверную, realtime и WorkManager.
- core/ui: Material 3, общие обёртки, автоконтраст, роли цветов и редактируемые токены.
- feature/*: экраны, ViewModel и функциональные настройки. Личные заметки имеют свою БД;
  голосовые записи имеют локальные файлы и отдельные настройки.
- app: композиция модулей, главная, профиль пары, подключение синхронизации, бэкап,
  общая навигация, Android Application/Activity, уведомления, Glance, обновление APK.
- server: отдельная сборка Ktor/PostgreSQL с токенами устройств, приглашениями,
  ревизиями, realtime, вложениями и совместимостью legacy-сущностей.

Local-first: UI → репозиторий → Room → Flow → UI; сигнал изменений запускает sync.
Синк: pull по непрозрачному serverTime → LWW → push неподтверждённых версий →
сохранение подтверждений. Данные остаются локальными до подтверждения сервером.

## Фактически имеющиеся функции

| Область | Исходная реализация |
|---|---|
| Пара и профиль | Локальная пара, имена, дата отношений, дни рождения; изображения профиля представлены текущими UI-значками, наличие загрузки фото не следует из слова «аватар» |
| Главная | Отсчёты, вместе, ближайшее, желания, подарки, цикл, расписание, заметки/дела, сердечки; конфигурация и порядок виджетов |
| Календарь | Месяц/список, события, ежегодное повторение, фильтры/сортировка, локальные напоминания и ранние уведомления |
| Желания и подарки | Статусы, ссылки, приоритет, цены/бюджет, сюрприз и автор устройства, преобразование желания в подарок, даты покупки/вручения |
| Каталог | Встроенные модули, скрытие, порядок и настройки; отключение видимости не удаляет данные |
| Заметки и дела | Личные заметки в отдельной БД; общие дела со сроками, завершением, tombstone и версией |
| Тесты | Каталог вопросов, прохождение, локальное состояние и общие результаты партнёров |
| Расписание | Дни недели, время, предмет, кабинет, преподаватель и ответственный за учебник |
| Цикл | Дни, интенсивность, симптомы, настроение, вес, заметка, прогноз, история, график и советы |
| Свидания | Локальный каталог идей и выбор по бюджету |
| Голос | Локальные запись, воспроизведение, список и удаление аудио |
| Оформление | RU/EN, системная/светлая/тёмная тема, dynamic color Android, палитры, автоконтраст, размеры, формы, отступы, современный/классический режим |
| Бэкап | JSON v1 общих данных, включая legacy-дневник и его личные напоминания; это не бэкап всех локальных файлов и настроек |
| Синхронизация | Создание/вступление/выход, токены устройств, офлайн-правки, LWW/tombstone, смена пары, realtime; личные заметки и аудио не передаются |
| Android-интеграции | WorkManager, локальные уведомления, foreground realtime, Glance, системные диалоги, экспорт в календарь, установка обновления APK |
| Legacy | Дневник исключён из текущей навигации; Room, sync и backup продолжают его читать |

Музыка, Steam, новые типы повторов и новые функции не входят в перенос.
Стекло было отменено непосредственно перед миграцией: старое JSON-поле читается как
неизвестное без сброса остальных настроек, удалённый renderer не восстанавливается.

## Модуль → общий код → платформенные зависимости

| Существующий модуль | commonMain | androidMain / iosMain |
|---|---|---|
| core/domain | Все модели, правила, контракты, расчёты дат/цикла | Источники времени/UUID/локали при необходимости |
| core/data | Room entities/DAO/репозитории/миграции; настройки и LocalChangeSignal | Пути БД и DataStore, SQLite driver, файловые операции |
| core/sync | Весь протокол/DTO, Ktor client configuration, sync engine, outbox/acks, realtime | OkHttp/Darwin, защищённое хранилище токенов, запуск фоновой работы |
| core/ui | Тема/токены/контраст/компоненты Material 3 | Dynamic color, системные адаптеры и платформенные preview |
| feature/calendar | Экран/VM/редактор/расчёты напоминаний/настройки | Разрешения, планировщик и показ уведомлений, системный календарь |
| feature/wishes | Весь экран, состояние, действия и валидация | Открытие ссылки |
| feature/gifts | Весь экран/VM, бюджет/настройки | Пути DataStore |
| feature/store | Каталог, скрытие и порядок | Нет установки APK на iOS |
| feature/settings | Экраны/VM, редакторы, RU/EN | Доступность dynamic color, обработка возврата |
| feature/notes | Экран/VM, собственная Room-база и репозиторий | Путь отдельной БД |
| feature/tasks | Экран/VM, сохранение черновика и действия | Нет специфичной бизнес-логики |
| feature/quizzes | Вопросы, экран/VM, состояние и результаты | Путь DataStore и системное «Поделиться» |
| feature/timetable | Экран/VM и календарные расчёты | Нет специфичной бизнес-логики |
| feature/cycle | Экран/VM, график, редактор, локализация | Системный виджет реализуется отдельно |
| feature/dates | Каталог, фильтр, экран/VM | Нет специфичной бизнес-логики |
| feature/voice | Экран/VM, модели, хранение метаданных и действия | AVFoundation / MediaRecorder/MediaPlayer, микрофон, файлы |
| app → composeApp | Главная, профиль/подключение, backup, registry/Koin, навигация | Android Activity/Application, UIKit entry point, share/files, виджеты, уведомления |
| server | Существующий backend без замены | Временный изолированный экземпляр для тестов |

Каждый KMP-модуль получает commonMain, androidMain, iosMain, commonTest;
старые JVM-тесты сохраняются в androidUnitTest, пока зависят от JVM.
composeApp объединяет модули, но не содержит реализаций всех фич.
iosApp — тонкий UIKit host общего ComposeUIViewController; отдельных SwiftUI-экранов нет.

## Найденные расхождения документации

- ROADMAP §0/§2/риски говорят об отсутствии backend; исходники server и core/sync
  уже реализуют рабочий протокол. Это не проект нового сервера.
- docs/CYCLE_SPEC.md описывает Room v8 и pull по updated_at. Фактически основная
  база v13, серверная выборка использует ревизии; serverTime нельзя вычислять по часам.
- docs/SYNC_API.md называет контракт черновиком/v2, но пути остаются /v1; поддерживаются
  обёртка {serverTime, changes} и старый плоский ответ. Список сущностей в примере неполон.
- APK-плагины из старого SYNC_API не соответствуют текущему встроенному каталогу
  PLUGIN_SDK. На iOS установка APK отсутствует.
- PLUGIN_SDK содержит старый enabled/defaultEnabled пример; фактическая видимость
  определяется hiddenIds, доступны все поставленные модули.
- docs/PAIRING.md содержит устаревшие указания «без https» рядом с HTTPS URL и совет
  удалить приложение при проблеме подписи. Для миграции удаление недопустимо:
  сохраняются applicationId и ключ подписи, установка выполняется поверх существующей.
- Старые пункты roadmap не подтверждают готовность UI; diary не возвращается,
  музыка/Steam остаются отложенными. Push, локальные уведомления и WebSocket различаются.
- Не у всех моделей есть числовая version: фактический основной LWW — updatedAt,
  отдельная version присутствует у дел. Новые колонки ради единообразия не вводятся.

## Последовательность реализации

1. Завершить аудит зависимостей, закрепить совместимые версии и причины обновлений.
2. Подготовить CI: Android, общий тестовый код, macOS/iOS compile/simulator, артефакты;
   отдельно ручной workflow подписанной сборки без автоматической публикации.
3. Перенести core/domain, Room и настройки, затем весь sync; сохранить БД/ключи/формат
   и перенести токены с повторяемой миграцией в Keystore/Keychain.
4. Перенести дизайн-систему и ресурсы RU/EN, общий реестр и навигацию.
5. Перенести все существующие feature и app-экраны/VM в commonMain.
6. Реализовать узкие системные адаптеры Android/iOS, жизненный цикл и фоновые ограничения.
7. Запустить локальные регрессии Android/общей логики, проверки контрактов/миграций;
   выполнить iOS CI после разрешённой публикации и документировать фактическое покрытие.

### Аудит и план `core/domain` (2026-12-07)

Аудит исходного `core/domain` выявил следующие JVM/Android-связи, которые должны быть
удалены из общей логики:

- `java.time` в `Dates`, прогнозе цикла и моделях дней рождения;
- `System.currentTimeMillis()` в дефолтных timestamp-полях моделей и `UUID.randomUUID()`
  в локальном создании пары;
- `java.util.Locale` в форматировании дат;
- `androidx.annotation.StringRes` и integer resource IDs в `ModuleManifest`;
- Compose Android API в контракте `AppModule` и Android-only Gradle source layout;
- JUnit/JVM date tests, которые должны стать `commonTest`.

План переноса:

1. Оставить все модели, репозитории, настройки, реестр, цикл и date-only правила в
   `commonMain`; перенести тесты чистой логики в `commonTest`.
2. Использовать `kotlinx.datetime.LocalDate` и `kotlinx.datetime.TimeZone` с сохранением
   существующего протокола: `Long`-даты хранят UTC-полночь, `startOfDay` не зависит от
   системного пояса, а `today` использует локальный системный пояс.
3. Добавить в `app.vdvoem.core.domain.time` совместимые helpers `plusDays`, `minusDays`,
   `plusMonths`, `minusMonths`, `withYear` (29 февраля → 28 февраля в невисокосном году),
   `withDayOfMonth`, `isBefore`, `isAfter`, `lengthOfMonth`, `yearMonth`, а также общий
   `YearMonth` и ограниченный `ChronoUnit.DAYS` для упрощения перехода feature-кода.
4. Ввести узкие `expect/actual` функции `currentTimeMillis`, `randomUuid` и
   `platformLocaleLanguage` в `core.domain.platform`; Android использует Java API,
   iOS — Foundation. Ручное форматирование дат оставляет русский/английский результат
   без JVM `Locale`.
5. Заменить resource IDs манифеста на `StringResource`; `shortTitleRes` сделать nullable,
   `null` означает использование `titleRes`. Ресурсы остаются в приложениях/фичах,
   domain не получает XML resource catalog.
6. Собирать модуль как KMP Android + `iosArm64`, `iosSimulatorArm64`, `iosX64`, без JVM
   target; Compose Resources добавляются только как общий контракт ресурса.

Риски перед сборкой основной сессии: все callers, создающие `ModuleManifest`, должны
перейти с `Int` на generated `StringResource`; feature-код, использующий `java.time`,
должен импортировать `kotlinx.datetime` и helpers из `core.domain.time`. iOS-реализация
не проверена на Windows.

Этапы нельзя объявлять готовыми по одному наличию файлов. До запуска на macOS
компиляция и UI iOS считаются непроверенными. Simulator artifact не устанавливается
на физический iPhone. Постоянная фоновая синхронизация на iOS не обещается.

## Проверки и готовность

Исходная Android-сборка до миграции: APK 692FE668…FECC, domain 52/ui 25/settings 8
тестов, assembleDebug/lintDebug — PASS; focused device QA отката стекла — PASS.
Эти результаты не доказывают работоспособность будущего KMP-кода.

### Локальные результаты 2026-12-08

Все core/feature-модули и composeApp перенесены;
общая реализация подключена к Android host и UIKit host. Android-дубликаты экранов
удалены после переноса. Сохранены Room v13, цепочка 1→13, имена DataStore, JSON
backup v1, legacy-дневник, RU/EN и режимы оформления без стекла.

| Уровень | Результат | Доказательство / ограничение |
|---|---|---|
| Common-аудит | PASS | `build/kmp/common-report-final.json`: импорты, границы модулей, ресурсы, SQL-миграции, отсутствие дубликатов |
| Android APK | PASS | `build/kmp/android-final-validation.log`, `:app:assembleDebug` |
| Android lint | PASS | 0 Error/Fatal, 258 Warning; lint 8.8.2 через официальный override |
| Unit/common на Android JVM | PASS | `ae11713`, CI `48133448122`: скачанные XML 248/248, 0 failures/errors/skipped; lint и APK также PASS |
| Android instrumentation APK | PASS | QA `:app:assembleKmpQaDebugAndroidTest -PkmpQa=true`; smoke запущен на физическом Samsung SM-A226B, Android 13/API 33 |
| Backend JVM | PASS частично | 16 passed, 3 PostgreSQL tests skipped; `build/kmp/server-tests-final.log` |
| PostgreSQL integration | PASS в CI | `93e0939`, run `48129580062`: 19/19 JVM tests без пропусков; настоящий disposable Ktor/PostgreSQL contract, не app↔app E2E |
| Android Emulator | PASS в CI | `ae11713`, run `48133448122`: 4/4 instrumentation, 0 failures/errors/skipped, темы/крупный текст/IME/landscape/cold relaunch, обязательная crash-проверка; transient ADB read учитывается ограниченными повторами |
| iOS Intel Kotlin/Native | PASS | CI run `48102496634`, `e895735`: framework слинкован, XML подтверждает 105/105 Native-тестов, без ошибок и пропусков в test cases |
| iOS Intel Xcode / Native | PASS сборки | `48128877445`, `37bf0ed`: скачанные XML 105/105 Native tests без ошибок/пропусков, Xcode `TEST BUILD SUCCEEDED`; прежний Lifecycle linker failure устранён согласованием Koin 4.1.1. Simulator boot завершён |
| iOS Intel Simulator UI / Native | PASS | `48177959751` / `ecf8692`: скачанные XML105/105 Native без ошибок/пропусков, четыре XCTest-сценария PASS. Редактор пары с клавиатурой, сохранение имён после process relaunch, landscape, light/dark и крупный текст. Вложения XCTest просмотрены: редактор доступен над клавиатурой, карточки читаются; подписи нижних вкладок при максимальном тексте имеют неудачные переносы. Полный accessibility-аудит не выполнялся |
| Windows Android full unit + APK | PASS | 2026-12-09, JDK21/Gradle8.9 offline: `testDebugUnitTest :app:assembleDebug` — XML248/248, 0 failures/errors/skipped across composeApp, core data/domain/sync/ui and active feature modules; debug APK BUILD SUCCESSFUL (42,439,396 bytes). Legacy Dashboard and two obsolete test copies excluded from compile roots; retained on disk. `core:domain` and `feature:settings` were also force-rerun independently |
| Android Room 1→13 runtime | PASS | Дополнительный `MigrationChainTest`, Samsung SM-A226B/API33:1/1, штатная Room-фабрика мигрирует независимый файл v1, проверяет schema/данные/UUID/tombstone/defaults/date normalization и reopen. Изолированный cache fixture, не замена основной БД |
| Android install поверх штатной v13 | PASS | Samsung QA: независимая v13 установлена в normal `databases/vdvoem.db` до `install -r`; baseline после установки и после двух cold launch MainActivity совпал по всем столбцам/17 строкам/12 таблицам, 5 tombstone сохранены. `build/kmp/installed-legacy-v13-evidence.json`; PRIVATE backup не публикуется |
| iOS arm64 compile | PASS | [runs `48199610739`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48199610739), [`48203657497`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48203657497), and [`48229638316`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48229638316): unsigned generic iPhoneOS arm64 host + WidgetKit compile/link, Compose resource and Mach-O platform checks; all success. Signing, runtime, sync and physical device не подтверждены |
| Физический Android | PASS | Samsung SM-A226B, Android 13/API 33, `app.vdvoem.kmpqa`: 3/3 теста, темы, крупный текст, IME, поворот, relaunch, legacy Room v13 с/без identity и сохранение synthetic pair; production-пакет не затронут |
| Физический iPhone / TestFlight | Не проверено | Нужны Apple Team/provisioning и отдельный запуск; публикация не выполнялась |
| Android↔iOS exchange | Частичные проверки PASS, полный сценарий BLOCKED | iOS `48392891211` подтвердил join, A/D/R/T, отсутствие P/W/G, создание B и manual sync; упал на relaunch. Handoff опубликован в `00f14e8`, локальные Python 10/10 и parser PASS. Android publish `kmp-20261210-b` PASS 1/1; iOS `48626952219` не получил `macos-15-intel` runner (`runner_id=0`), шагов/артефактов нет. Backend `48626525436` остановлен вручную. Backend `48716134183` завершился Cloudflare HTTP 429 до URL. Alternative backend `48718229382` с `localhost_run` позволил createPair/initial sync, но post-fixture sync `kmp-20261211-c` получил `HttpRequestTimeoutException`; затем provider rotated address и guard остановил endpoint. Локальная Room evidence сохранена, reverse receive и обе offline-фазы не подтверждены. Нужны стабильный disposable endpoint и доступный runner. Подробности: KMP_ACCEPTANCE.md |
| iOS pair-form keyboard dismissal | PASS: Native105/105, XCTest5/5 | `48286942997`, commit `c1939c1`, workflow SUCCESS: XML105/105 и пять XCTest PASS, снимки формы, обеих тем и крупного текста просмотрены. Common clearFocus по tap вне полей закрывает keyboard, invite reachable. Это проверка формы без фактического join; E2E `48297106736` затем упал на втором закрытии клавиатуры перед Join. Повтор `48303122977` проверяет helper без `isHittable` guard |

Debug APK: `app/build/outputs/apk/debug/app-debug.apk`, SHA-256
`8D204DA7F4843ED003E6549D4BD753BCC39F56B56E3FE16450B1F657CD535881`.
APK не заменял установленное пользовательское приложение.
После DI-фикса повторно упакован APK, поскольку инкрементальная упаковка оставила
старый файл. Регистрация SettingsViewModel в dex проверена apkanalyzer;
`build/kmp/debug-repackage.log` — BUILD SUCCESSFUL.

Для iOS добавлен `VdvoemWidgets` target с App Group, embed extension и timeline
reload. Проверка plist/PBX и сверка native API выполнены статически; эти проверки
не доказывают компиляцию Kotlin/Native, Xcode, работу Keychain и provisioning.

macOS compile и Simulator smoke подтверждены приведёнными выше runs. Остаются
полный двусторонний sync на disposable backend, offline cold launch iOS,
runtime-приёмка LWW/timeout и leave→401, физический iPhone и его фоновые сценарии.
Открытие существующей Android v13 базы через Room KMP подтверждено на физическом
Samsung отдельным QA applicationId; это не заменяет оставшуюся iOS-приёмку.
