# Приёмка миграции KMP

Этот документ разделяет проверяемые уровни. Наличие файлов или успешный unit-тест
не считается доказательством работы на другой платформе. В отчёте у каждого уровня
должен быть `PASS`, `FAIL` или `BLOCKED` с датой, commit и командой.

## Матрица уровней

| Уровень | Что проверяется | Команда/условие | Какой результат разрешено объявить |
|---|---|---|---|
| Статический common-аудит | Запрет `android.*`, `java.*`, `javax.*`, `platform.*` в `commonMain`; границы `core`/`feature`; RU/EN keys; версия 13, имя `vdvoem.db`, таблицы и реальные SQL миграций | `python scripts/kmp/verify_common.py --report scripts/kmp/report.json` | `PASS` только если JSON имеет `status: pass`; `FAIL` не скрывать и не заменять ручным исключением |
| JVM/common unit | Домен, DTO, LWW, мапперы, обработка неизвестных JSON-полей | Gradle task конкретного модуля, без изменения тестового набора | Не доказывает компиляцию iOS и работу Room driver |
| Backend protocol | PostgreSQL revision/cursor, LWW+tombstone, pair isolation, token revocation, unknown fields, retries, surprise owner | См. ниже; `VDVOEM_TEST_DATABASE=1` и явный `JDBC_URL` | `PASS` только для disposable PostgreSQL; без БД — `BLOCKED`, не PASS |
| Android emulator | APK, миграция существующей базы, перезапуск процесса, темы, large text, offline→online | Разрешённый Android CI/emulator; install поверх базы, не чистая установка | Подтверждает только Android-сценарий |
| iOS Simulator | Сборка общего кода и host, миграция/открытие базы, локальное создание и чтение данных, темы и large text | macOS/Xcode CI; Windows результат не заменяет этот уровень | Не подтверждает push, фоновые ограничения или физический iPhone |
| Физические устройства | Android и iPhone на поддерживаемых версиях, secure token storage, сеть, фоновые ограничения, accessibility | Отдельная ручная запись с моделями/OS | Simulator/emulator не засчитывается как physical-device PASS |
| Полный cross-platform сценарий | Реальный Android↔iOS обмен через временный backend и сохранение после перезапуска | Сценарий ниже, с двумя чистыми профилями и одной старой Android-базой | Только полный протокол от создания пары до взаимной проверки данных |

## Текущая незакрытая приёмка 2026-12-11

- Опубликованный snapshot `00f14e8` содержит исправления XCTest и handoff
  online→offline на том же hosted runner/Simulator. Локальные проверки handoff:
  Python 10/10, py_compile и PowerShell parser PASS; runtime handoff не подтверждён.
- В iOS run `48392891211` (`0ba53cd`) подтверждены join, получение Android A/D/R/T,
  отсутствие P/W/G, создание B и manual sync; сбой на relaunch не позволяет
  засчитать сохранение после перезапуска или завершённый iOS leg.
- Android publish `kmp-20261210-a` прошёл 1/1; последующий iOS `48410488168`
  на `8b9a354` завершился ошибкой XCTest после сохранения B. Android receive
  и offline persisted этой попытки не выполнены.
- Android publish `kmp-20261210-b`: PASS 1/1 на Samsung QA, backend
  `48626525436`, snapshot `00f14e8`. iOS `48626952219` не получил runner:
  `macos-15-intel`, `runner_id=0`, job отменён после 15 минут очереди,
  шагов/артефактов нет. Это инфраструктурный BLOCKED, не падение XCTest.
  Финишер остановился до Android receive и teardown. Backend затем вручную
  остановлен: conclusion `cancelled`, endpoint недоступен. Пару не переиспользовать.
- Последняя разрешённая попытка backend `48716134183` на `00f14e8`:
  local health PASS, Cloudflare `HTTP 429 rate_limited` до выдачи URL.
  Endpoint artifact отсутствует; QA не очищался, Android/iOS не запускались.
  Быстрые повторы после этого результата запрещены.
- Альтернативная попытка backend `48718229382` с `localhost_run` прошла server
  tests, регистрацию, public health и публикацию endpoint. Android
  `kmp-20261211-c` успешно завершил `createPair()`/первичный sync, затем штатный
  `SyncEngine` получил `HttpRequestTimeoutException` на post-fixture sync.
  Публичный E2E report не создан; локальная Room DB после остановки процесса
  имеет integrity `ok`, schema v13, пару и A/D/R/P/T/W/G fixtures, включая
  tombstone задачи (evidence `build/kmp/sync-e2e-kmp-20261211-c/`). Windows
  `/health` и ручной `/v1/pairs` отвечали `200`, Android DNS/TCP 443 были доступны.
  Примерно через 14 минут workflow зафиксировал `localhost.run tunnel address
  rotated`, guard остановил сервер и туннель; после этого endpoint отвечал
  `502`. Это инфраструктурный BLOCKED, не полный app E2E PASS; iOS leg,
  Android receive и persisted не запускались.
- Ограничение диагностики: timeout post-fixture sync произошёл около 05:11 UTC,
  ротация адреса — в 05:21:54 UTC. Поздняя ротация не доказывает причину раннего
  timeout; TLS/HTTP-этап сбойного Android-запроса не локализован. Отсутствие
  self-hosted runners в REST API не доказывает недоступность hosted macOS;
  подтверждено только отсутствие runner у предыдущего конкретного iOS job.
- Backend `48493861865` остановился на Cloudflare HTTP429 до endpoint;
  `48494427048` прошёл readiness localhost.run, но адрес сменился через12min,
  guard остановил сервер. Эти инфраструктурные попытки не подтверждают обмен.
- Полный E2E сейчас BLOCKED: нужен стабильный disposable endpoint, который не
  меняет адрес во время сценария, с запасом не менее 65 минут, и выделенный
  `macos-15-intel` runner.
  Повторная сборка приложения эту инфраструктурную блокировку не устраняет.
- Offline cold launch iOS в том же Simulator после остановки реального backend,
  runtime-приёмка LWW/timeout, HTTP leave→401 и физический iPhone пока NOT RUN.
  Уже пройденные backend/unit-тесты не подменяют эти уровни.

## Фактический локальный прогон 2026-12-08

Локальные результаты получены до публикации снимка исходников `942ff8c` в открытом
репозитории `karpik-dudu/vdvoem-kmp`. Команды запускались на Windows с JDK 21 и параметром
`-Dfile.encoding=COMPAT`, необходимым Gradle worker из-за кириллического пути.

| Уровень | Результат | Свидетельство |
|---|---|---|
| Статический common-аудит | PASS | `build/kmp/final-audit.json` и publication audit: импорты, границы модулей, 26 resource-файлов, SQL-миграции; `publication_files_checked=26` |
| JVM/common unit | PASS | Ранее полный `testDebugUnitTest`: 245 тестов; после Native/resource-фиксов targeted `core:sync`, `core:domain`, `feature:cycle`: 106/106, 0 пропусков и падений |
| Android APK и lint | PASS | `:app:assembleDebug` и ранее `:app:lintDebug`; 0 Error/Fatal, warnings не блокируют сборку |
| Сборка Android instrumentation APK | PASS | QA-варианты `:app:assembleKmpQaDebug :app:assembleKmpQaDebugAndroidTest -PkmpQa=true` |
| Физический Android | PASS | Samsung SM-A226B, Android 13/API 33, только `app.vdvoem.kmpqa`: 3/3 теста — UI smoke, legacy Room v13 с identity и без него; темы, large text, Samsung IME, поворот, relaunch и сохранение synthetic pair |
| Android Emulator | BLOCKED | локальный SDK не содержит emulator; CI workflow подготовлен |
| Открытие старой Android БД v13 в Room KMP | PASS | QA instrumentation на Samsung: 2/2 сценария, независимый Room 2.6.1 v13 fixture, проверены исходный identity hash, вариант без `room_master_table`, DAO-значения и reopen |
| Полная цепочка Room 1→13 | PASS | Дополнительный `MigrationChainTest` на Samsung: 1/1, независимые DDL/seed v1 → штатная фабрика Room KMP, schema validation, данные/UUID/tombstone/defaults и нормализация дат, close/reopen. `build/kmp/migration-chain-device.txt`. Это отдельная isolated fixture, не установка старого APK поверх основной базы |
| Backend JVM | PASS частично | 16 passed, 3 PostgreSQL сценария skipped без disposable БД; `build/kmp/server-tests-final.log` |
| PostgreSQL integration | BLOCKED | локальная disposable БД отсутствует; production не использовался |
| iOS compile / Simulator | BLOCKED | Windows; запуск требует macOS CI |
| Physical iPhone / cross-platform sync | Не проверено | не запускалось, production backend не использовался |

Device smoke запускался только с пакетом `app.vdvoem.kmpqa`; системные настройки
устройства восстановлены, пользовательский пакет `app.vdvoem` не устанавливался и
его данные не изменялись. Последний прогон: `build/kmp/qa-physical-smoke.log`,
`build/kmp/qa-physical-relaunch.xml`, `build/kmp/qa-physical-logcat.txt`; XML после
force-stop содержит `CI Anna` и `CI Victor`, FATAL/ANR не обнаружены.

## GitHub Actions 2026-12-08

Репозиторий открыт: [karpik-dudu/vdvoem-kmp](https://github.com/karpik-dudu/vdvoem-kmp).
Каждая строка содержит свой run/commit; локальные ограничения из таблицы выше
описывают Windows-прогон и не подменяют результаты CI.

| Уровень | Результат | Свидетельство |
|---|---|---|
| Backend / PostgreSQL | PASS | [run 48117432854](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48117432854), `b0e028c`: ephemeral backend integration PASS |
| Android build | PASS | [run 48117432655](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48117432655), `b0e028c`: common audit, 248 unit tests без ошибок/пропусков, lint, debug/release APK; XML скачаны в `build/kmp/android-evidence-b0e028c` |
| Android emulator | PASS | Тот же run `48117432655`: XML подтверждает 3/3 instrumentation, 0 failures/errors/skipped; темы, клавиатура, крупный текст, landscape и relaunch |
| Android `93e0939` build/unit и instrumentation | PASS по XML, job FAIL после тестов | [run 48129580325](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48129580325): build job PASS (lint/APK); скачаны XML 248/248 unit и 4/4 Emulator tests, 0 failures/errors/skipped. Cold relaunch подтвердил имена. Последующий ADB diagnostic collection завершился 255; общий workflow не PASS. Evidence `build/kmp/android-evidence-93e0939`, причина разбирается отдельно |
| Android `ae11713` полный workflow | PASS | [run 48133448122](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48133448122): build/lint/APK, emulator smoke, cold relaunch и обязательная crash-проверка завершены. Скачанные XML: 248 unit + 4 instrumentation, 0 failures/errors/skipped. `build/kmp/android-evidence-ae11713`. Ограниченные повторы logcat устраняют transient transport255 без ослабления crash-проверки |
| Android / Backend `feae789` | PASS | Android [48148889320](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48148889320): workflow success, скачанные XML 248 unit + 4 instrumentation, 0 failures/errors/skipped. Backend [48148889418](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48148889418): 19/19, без ошибок/пропусков. Evidence `build/kmp/android-evidence-feae789`, `build/kmp/backend-evidence-feae789` |
| Backend `93e0939` | PASS | [run 48129580062](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48129580062): скачаны XML, 19/19, 0 failures/errors/skipped; `build/kmp/backend-evidence-93e0939` |
| Android после согласования Koin | PASS | `b0e028c`, publication snapshot: `:app:assembleDebug testDebugUnitTest` — BUILD SUCCESSFUL, 248 tests, 0 failures/errors/skipped. Samsung SM-A226B/API33: Room 2/2 и UI smoke 1/1 PASS после снятия keyguard, cold relaunch сохранил CI Anna / CI Victor, process logcat без FATAL/ANR. Логи `build/kmp/koin411-*`; новый emulator-прогон учитывается отдельно |
| iOS Intel Kotlin/Native | PASS | [run 48102496634](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48102496634), `e895735`: `linkDebugFrameworkIosX64`, общий `iosX64Test` — BUILD SUCCESSFUL; XML artifact `ios-simulator-x86_64`: 105 tests, 0 failures/errors/skipped. Модули без Native-тестов имеют task SKIPPED и не добавляются в число passed |
| iOS Intel Xcode host / Simulator UI | FAIL | Тот же run `48102496634`: Swift host и WidgetKit extension скомпилированы, Xcode linker не нашёл `LocalViewModelStoreOwner$stableprop_getter` из Lifecycle Compose. Приложение не слинковано; XCTest, проверка `.app/compose-resources`, сохранение после перезапуска и темы ещё не выполнены |
| iOS arm64 compile / Simulator | BLOCKED | Runs `48042615192`, `48054376064`, `48060005123`, `48063579338`: hosted `macos-15` runner не выделен до checkout из-за capacity constraints; это не результат компиляции. Ручной `intel_only=true` проверяет доступный Intel runner отдельно |
| iOS Intel Native / Xcode host `37bf0ed` | PASS сборки | [run 48128877445](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48128877445): скачанные XML 105/105 Native tests, 0 failures/errors/skipped; Xcode `TEST BUILD SUCCEEDED`, `.app` сохранён, Simulator загрузился. Evidence: `build/kmp/ios-evidence-48128877445` |
| iOS Intel UI `37bf0ed` | FAIL | Тот же run: Home не появился; stderr приложения содержит `Keychain read failed (OSStatus -34018)` и `NOT_CODESIGNED`. Сборка CI с `CODE_SIGNING_ALLOWED=NO` не годится для запуска настоящего Keychain. Первый XCTest завершился ошибкой, затем timeout 480s; темы/крупный текст/relaunch не проверены |
| iOS Intel Native / Xcode / signing `feae789` | PASS | `48152620826`, artifact скачан 2026-12-09: XML105/105 без failures/errors/skipped; Xcode build PASS, ad-hoc и embedded identities проверены у app/widgets. Boot7m29s PASS, Home виден на screenshot. Evidence `build/kmp/ios-evidence-48152620826` |
| iOS Intel UI `feae789` | FAIL теста, workflow CANCELLED | Light XCTest открыл редактор пары, но искал TextField вместо двух реальных TextView (сохранённая accessibility hierarchy). Общий job timeout70m; до него Gradle30m53s и повторный link18m12s. Темы/крупный текст/profile relaunch не PASS. `5d34226` исправляет selectors, убирает предварительный link, сохраняет обязательные Native tests после UI. Повтор `48167940762` на isolated ветке, результат ожидается |
| Android publish `kmp-20261209-c` | PASS | `5d34226`, disposable backend `48167947764`; установленный QA, repositories + настоящий SyncController, instrumentation1/1 (41.944s). Pair `e4dd19f9-0ca1-4b05-9b2c-d6be2a6a0a71`, A-event `ac9e01fd-233d-40ac-b97f-8945f89a39f3`; evidence `build/kmp/sync-e2e-kmp-20261209-c`. iOS результаты — следующая строка; receive/persisted ещё не PASS |
| iOS E2E `kmp-20261209-c` | FAIL до join | `48168503359` / `5d34226`: build/signing/resources/package/boot PASS, новый selector нашёл TextView и ввёл server URL. Invite остался под клавиатурой,8 application-wide свайпов не переместили поле; обязательная hittable assertion FAIL. Positive DB fixtures отсутствуют; privacy/native/reverse receipt/persisted не PASS. `667e6e9` прокручивает видимую область над keyboard frame; повтор `48174689947` остановлен до XCTest, см. следующую строку |
| iOS smoke / E2E повтор | FAIL, исправления проверяются | Smoke `48167940762`: системный UIContinuousPathIntroductionView перехватил первый ввод, имяA пустое и Save disabled; профиль не сохранён. E2E `48174689947`: build/signing/boot PASS, post-boot simctl timeout20s, XCTest не запускался. `6b8c50d` задаёт logged setup stages и90s; `ecf8692` закрывает системный prompt и проверяет фактический ввод/enabled Save. Smoke `48177959751`, новый backend `48177966415` / marker d; результатов ещё нет |
| Android publish `kmp-20261209-d` | PASS | Instrumentation1/1 (42.168s), backend `48178636693` readiness PASS, expires2026-12-09T00:04:27Z. Pair `cb092c71-8880-45bd-ad4f-e9636b825921`, A-event `8fd81f71-b340-49d5-9372-d354e0fa979e`. Evidence `build/kmp/sync-e2e-kmp-20261209-d` |
| iOS E2E `kmp-20261209-d` | FAIL до join | `48179467627` / `39d9d23`: build/link/signing/resources/package/boot PASS. Восемь жестов над клавиатурой y537→153 не сдвинули invite TextView с y801; XCTest FAIL на обязательной hittable-проверке. Положительных DB fixtures нет, privacy не PASS. Native/reverse receipt/offline persisted не запускались. Evidence `build/kmp/ios-sync-evidence-48179467627` |
| Android publish `kmp-20261209-e` | PASS после resume | Backend `48187567673` readiness PASS, expires2026-12-09T00:57:13Z. После Error первой sync credentials сохранены; явный resume на том же URL без A-marker/report завершился PASS1/1. Новый guard подтверждён в DEX перед установкой test APK. Pair `f1da314e-0640-4c0e-87eb-e95963ce95ba`, A-event `c831d0a4-f131-4f98-b03a-5661e6afbdbe`. iOS `48189254752` / `73379bd` выполняется; reverse receipt/privacy/persisted ещё не PASS |
| Windows Android full unit + APK | PASS | 2026-12-09, JDK21/Gradle8.9 offline: `testDebugUnitTest :app:assembleDebug` — XML248/248, 0 failures/errors/skipped в composeApp, core data/domain/sync/ui и активных feature-модулях; APK BUILD SUCCESSFUL, 42,439,396 bytes. Только legacy `DashboardScreen.kt` и две устаревшие тестовые копии убраны из compile roots; файлы сохранены, KMP/common test suites запущены. Не новый device run |
| iOS Simulator smoke `48177959751` | PASS | `ecf8692`, Intel / iOS26.0 / Xcode26.0.1,1h14m7s. Скачанный artifact: Native105/105 в15 XML,0 failures/errors/skipped; XCTest4/4 PASS. Pair editor с клавиатурой, сохранение и process relaunch, landscape, light/dark, системный крупный текст. XCTest-вложения просмотрены: карточки/редактор читаемы, нижние вкладки при максимальном тексте с неудачными переносами. Не подтверждает полный accessibility-аудит, sync E2E, arm64 и физический iPhone |
| iOS E2E попытка e `48189254752` | FAIL до XCTest | `73379bd`: build/signing/resources/package/boot PASS; last_stage simulator_appearance, simctl timeout90s. Прокрутка не проверялась |
| iOS E2E повтор `48192672725` | FAIL до join | `704f579`: toolchain/build/resources/package/boot и simulator setup PASS; XCTest 1 failure при попытке добраться до invite TextView на y801. Восемь жестов y537→153 не изменили его позицию. Join, database fixtures/privacy и Native tests не выполнены. Следующая отдельная гипотеза проверяет X начала жеста6% ширины вместо3% |
| iOS E2E проверка offset6% `48199438118` | FAIL до XCTest-сценария | [run `48199438118`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48199438118), commit `374686e`: Xcode build/link, resources, package и Simulator boot PASS. XCTest runner затем завершился с `SIGKILL` при bootstrap (`Early unexpected exit; operation never finished bootstrapping`); xcodebuild waited315s. `scope.json`: `last_stage=ui_test`, no local DB snapshot; join, privacy и Android receive не запущены. Изменение drag X=6% не проверено; это runner/bootstrap failure, не результат прокрутки |
| Новый disposable backend `48208222359`, повтор `48225651214` | FAIL при создании туннеля | В обоих runs серверные tests/installDist и local health PASS, Quick Tunnel завершился до выдачи URL с HTTP429/rate-limited. Endpoint artifact не создан; Android publish и новые iOS-пары не запускались. Production backend не использовался |
| iOS arm64 unsigned build | PASS | [run `48199610739`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48199610739), validation branch `752bc7b`: generic iPhoneOS arm64 app + WidgetKit compile/link, Compose resources и Mach-O checks прошли за21m16s. [Повтор `48203657497`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48203657497), branch `8fb0718`, success за8m42s; [run `48229638316`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48229638316), commit `5514dfa` с XCTest изменением, success за11m18s. Unsigned build подтверждает compile/link, не подпись, запуск, sync runtime или физический iPhone |
| iOS Simulator диагностический smoke `48228098899` | PARTIAL PASS, workflow FAIL | На старом commit `b40c0d1` XCTest runner стартовал; `testPairKeyboardThemesLargeTextAndRelaunch` PASS (1/1, 173s). `run-bounded` остановил `xcodebuild` по480s пределу во время post-test completion; оставшиеся appearance/Native tests не выполнялись. Это процессный timeout, не XCTest assertion failure |
| iOS pair-form keyboard dismissal regression | FAIL до ввода; повтор подготовлен | `48239632909`: XCTest запущен, но переход из More не открыл форму, assertion line96 FAIL. До keyboard dismissal/invite test не дошёл. В записи остаётся More; AX frame Y442–500 расходится с activation point Y430 после четырёх swipeDown. Для проверки overscroll-гипотезы удалены только эти жесты на свежем More; добавлены screenshot/hierarchy при отсутствии формы. PASS ещё не получен |
| iOS Simulator smoke retry `48232286420` | FAIL до XCTest | [Run `48232286420`](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48232286420), commit `3b31fbb`: Xcode build/signing PASS, но Simulator не завершил data migration за600s; UI tests и regression selector не запускались. Это boot timeout, не тестовый результат |
| iOS Simulator boot bound retry `48239632909` | FAIL в XCTest | Commit `9749d3d`: build/signing/boot PASS, XCTest1/1 FAIL при поиске первого поля после нажатия Data sharing settings. До keyboard/invite assertions не дошёл; остальные UI/Native tests не запускались. Артефакт скачан, видеозапись просмотрена; это новый navigation failure, а не boot timeout |
| iOS Simulator navigation retry `48282695184` | FAIL при keyboard dismissal | Commit `1ad597f`: переход без swipeDown PASS, четыре inputs обнаружены, URL введён. SwipeDown по keyboard не скрывает её, expectation10s FAIL; invite assertions не выполнены. Следующая правка: common clearFocus по tap вне контролов, XCTest нажимает New couple; Android compile PASS, iOS runtime ожидает повтор |
| Disposable backend retry `48239691286` | FAIL, HTTP429 | После паузы более часа local health PASS, Quick Tunnel снова rate_limited/HTTP429 до выдачи URL. Orchestration прерван до Android publish; marker `kmp-20261209-f` и новая пара не созданы. Автоматические повторы создания туннеля остановлены |
| Резервный localhost.run provider `48286396526` | Readiness PASS, workflow FAIL при ротации | Commit `96afd00`: parser13/13, public health HTTP200/status ok и endpoint artifact PASS. Через~13min домен сменился; guard остановил endpoint. Пара не создана: Android initializationError (класс отсутствовал в packaged APK), после исправления упаковки повтор прерван lifetime guard до fixtures. Это не exchange PASS; нужен стабильный disposable endpoint |
| iOS focus-dismiss retry `48286942997` | PASS: Native105/105, XCTest5/5 | Commit `c1939c1`: XML105/105 без failures/errors/skipped; пять XCTest по логам PASS, включая keyboard hidden и invite reachable. Артефакт202MB скачан, снимки формы, обеих тем и крупного текста просмотрены. На максимальном тексте подписи вкладок переносятся неудачно; отдельный accessibility audit не выполнен. Полный обмен этим run не проверяется |
| iOS Android exchange retry `48297106736` | FAIL до join, после ввода приглашения | Trace: после URL tap по заголовку New couple закрыл клавиатуру, invite стал доступен и код введён. Перед Join `reveal()` выбрал неработающий `keyboard.swipeDown()`. Возможны прокрутка заголовка за viewport и ложный `isHittable`; гипотезы ещё проверяются. Commit `9fc60a7` использует наличие заголовка без `isHittable`; повтор `48303122977` запущен на прежних синтетических fixtures. Android publish1/1 PASS, receive ещё не запускался |
| iOS offline phase implementation | Runtime NOT RUN; локальные проверки PASS | Handoff опубликован в `00f14e8`; Python 10/10, py_compile и PowerShell parser PASS. iOS `48626952219` не получил runner, поэтому same-Simulator offline cold launch/DB UUID compare в Actions не выполнены. Никакой offline persistence PASS не заявляется |
| iOS E2E `ae11713` | FAIL до join | [run 48134414418](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48134414418): `scope.json` подтверждает Native, Xcode link, Compose resources, упаковку и boot; XCTest потерял связь с приложением до первого milestone. D/R/T и оба события отсутствуют, `database-checks.json.passed=false`; отсутствие P/W/G в пустой базе не доказывает privacy. Evidence: `build/kmp/ios-sync-evidence-48134414418` |

Для Xcode linker Koin согласован на 4.1.1 (`b0e028c`), как рекомендовано upstream
CMP-9241. В [run 48117433199](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48117433199)
Native Gradle завершился `BUILD SUCCESSFUL in 10m52s`, но `simctl bootstatus -b`
завис на `Waiting on System App` до Xcode. Прогон отменён после диагностики;
это не повторный linker FAIL и не доказательство его исправления. Следующий
скрипт собирает host и сохраняет app до boot, ожидание загрузки ограничено600s.

Android smoke выдаёт разрешение уведомлений до launch, использует фактический
RU/EN-селектор, сохраняет APK до cold relaunch и выгружает штатный additional output.
Для iOS настройка окна формы вынесена в expect/actual: Android сохраняет
`decorFitsSystemWindows=false`, iOS использует общий конструктор. Android-компиляция
исправления Android — PASS. Граф iOS выбирал datetime 0.7.1 через CMP Material 3; зависимости
согласованы с ним, а общее время переведено на `kotlin.time`. В sync вынесена
платформенная короткая блокировка для синхронных lifecycle-вызовов. Эти изменения
прошли Native compile/tests в run `48102496634`, но Xcode host пока не слинкован. Локально QA также подтвердил legacy Room v13 на физическом
Android в изолированном applicationId.

Серверный HTTP contract не доказывает обмен между установленными Android и iOS
клиентами. Физический iPhone и Android↔iOS sync остаются непроверенными независимо
от результата CI.

В `b0e028c` скачанный backend XML дополнительно подтверждает 19/19 JVM-тестов
без ошибок и пропусков. `contract.json` перечисляет 15 проверок настоящего
Ktor/PostgreSQL и явно указывает `android_ios_app_e2e=false`;
артефакты сохранены в `build/kmp/backend-evidence-b0e028c`.

### Подготовка проверки двух приложений (ещё не результат)

Android `SyncE2ETest.exchangeWithIos` вызывается только явно, с `e2ePhase`,
`e2eMarker` и адресом disposable Quick Tunnel; production-адрес отклоняется.
Тест работает через штатный DI, репозитории, `SyncController`, Room и vault
установленного `app.vdvoem.kmpqa`. Контейнер production-пакета не используется.
Пока это проверка компиляции сценария, не PASS сетевого обмена.

Android publish фактически выполнен на Samsung SM-A226B/API33 после install-over-v13:
`kmp-20261208-a`, instrumentation PASS1/1, временный backend `48129024787` attempt2,
серверная пара создана, событие A и D/R/T отправлены через штатные репозитории/
SyncController; P/W/G созданы локально. Evidence: `build/kmp/sync-e2e-kmp-20261208-a`.
Это PASS Android-фазы, получение партнёром ещё не подтверждено.
После force-stop приватная SQLite-копия подтвердила author fixtures и перенос
всех16 прежних entity-строк в server pairId без изменения остальных полей;
`android-after-publish-checks.json`. Это проверка локального сохранения и promotion,
не проверка того, что партнёр получил или не получил записи.
[iOS E2E 48134414418](https://github.com/karpik-dudu/vdvoem-kmp/actions/runs/48134414418)
на `ae11713` завершился FAIL до join: сборка и boot PASS, XCTest потерял приложение,
shared fixtures отсутствуют. Android receive/persisted для этой попытки не запускались:
ответного B-события ещё нет. Для повторения исправляется подпись Simulator и
готовится новый временный backend; прежняя QA-база сохраняется.

Повтор на `feae789`: iOS Simulator `48148889389` проверяет ad-hoc signing и настоящий
Keychain. Backend `48148897864` attempt1 прошёл server tests/installDist и local
health, но public Quick Tunnel health не прошёл30 bounded попыток; endpoint artifact
не публиковался, server/tunnel остановлены. Это FAIL readiness, не app↔app exchange.
Attempt2 повторил public-readiness FAIL. `5122a1b` добавил числовую диагностику
HTTP/curl без публикации тел и секретов, backend `48152549834` запущен.
Intel smoke `48148889389` отменён concurrency после push main, поэтому повтор
`48152620826` вынесен на фиксированную ветку `ci/kmp-signed-validation` / `feae789`.
После попытки выхода QA через штатный экран и force-stop все значения12 таблиц
совпали со snapshot после publish. Однако publish-b guard обнаружил прежние
configured credentials до новых записей: возврат на More не подтвердил выход.
Evidence `android-after-leave-checks.json` уточнён и подтверждает только строки БД.
Backend `48153381900` прошёл readiness, Windows health200; выход повторяется
по точному UI text с проверкой unconnected формы после cold launch.

`scripts/ci/android-sync-e2e.ps1` запускает отдельные процессы для фаз `publish`,
`receive`, `persisted`. Последняя фаза требует предварительно остановленный
временный backend: Application сама планирует sync при старте, и доступный сервер
мог бы скрыть потерю локальной базы повторным скачиванием. JSON evidence содержит
только синтетические IDs и invite, без токена и дампа vault.

Продолжение 2026-12-08: одноразовый backend `48129024787`, attempt 2, прошёл
server tests/installDist и публичный health. Endpoint artifact опубликован до
окончания job; первый attempt остановился до тестов на Maven HTTP 429.

В штатном контейнере Samsung QA подготовлен независимый legacy v13 файл:
`prepare-android-legacy-e2e.py` сохранил PRIVATE backup, заменил только точные
DB/WAL/SHM, установил проверенный `app.vdvoem.kmpqa` через `install -r` и сравнил
SHA-256/строки/версии/tombstone до и после установки. Результат подготовки PASS.
После установки настоящая MainActivity дважды запущена после force-stop:
UI показал legacy-профиль, после каждой остановки копия штатной DB/WAL/SHM
прошла integrity_check и точное сравнение всех столбцов/значений 17 строк
в 12 таблицах, включая 5 tombstone, с независимым baseline — PASS.
Отдельный opt-in тест DI singleton скомпилирован в публикационном снимке
(`:app:compileKmpQaDebugAndroidTestKotlin -PkmpQa=true --offline`, PASS), runtime не выполнен.
Evidence под `build/kmp/android-legacy-e2e/legacy-v13-1dc0f7b3cca046daa6e167c3e8feb20a`;
PRIVATE backup не предназначен для публикации.

Штатная legacy v13 проверяется отдельно от изолированных fixture-тестов:

```powershell
python scripts/ci/prepare-android-legacy-e2e.py --adb <adb.exe> --serial <qa-device> --apk <qa.apk> --output build/kmp/android-legacy-e2e
# После подготовки не запускать UI или сетевой E2E до baseline-проверки.
adb -s <qa-device> shell am instrument -w -r -e class app.vdvoem.ci.InstalledLegacyDatabaseTest -e e2eLegacyInstalled 1 app.vdvoem.kmpqa.test/androidx.test.runner.AndroidJUnitRunner
adb -s <qa-device> shell am force-stop app.vdvoem.kmpqa
# Повторить тот же instrumentation вызов для второго процесса.
```

Требуются установленный тестовый APK с этим opt-in классом и synthetic QA без
настроенных credentials. Скрипт останавливается при непрозрачном vault или
неизвестном sync state. Чтение baseline через Koin/Room и повторный процесс
должны завершиться успешно прежде, чем подготовка считается acceptance PASS.

## Локальные проверки без сборки

```powershell
python scripts/kmp/verify_common.py --report scripts/kmp/report.json
```

Скрипт исполняет SQL, извлечённый из текущего `VdvoemDatabase.kt`, поверх v1
SQLite-схемы и seeded rows. Он проверяет цепочку 1→13, существование всех
исходных таблиц, имя файла и сохранность данных/tombstone. Он не является заменой
Room schema validation и не должен получить PASS, если common-аудит нашёл
platform import.

## Backend protocol tests

Тесты находятся в `server/src/test/kotlin/app/vdvoem/server/ProtocolContractTest.kt`.
Они намеренно не используют значения по умолчанию `localhost` и не подключаются к
production. Перед запуском требуется самостоятельно поднятый disposable PostgreSQL
(например, отдельная временная Compose-схема). Переменные должны быть заданы явно:

```powershell
$env:VDVOEM_TEST_DATABASE = "1"
$env:JDBC_URL = "jdbc:postgresql://127.0.0.1:5433/vdvoem_test"
$env:DB_USER = "vdvoem_test"
$env:DB_PASSWORD = "<temporary-password>"
& ".\gradlew.bat" -p server test --tests '*ProtocolContractTest'
```

Покрытые контракты:

- монотонный непрозрачный cursor (`serverTime`), retry без дубликата и LWW;
- tombstone не оживает от более старой offline-копии;
- pull/push изолированы `pair_id`, отзыв токена прекращает auth;
- неизвестные JSON-поля совместимы вперёд;
- `pair.id` из тела клиента не заменяет authenticated pair;
- owner surprise берётся из authenticated device identity, а не из `ownerDeviceId` клиента;
- partner не получает surprise, владелец получает его.

Без `VDVOEM_TEST_DATABASE=1`, без `JDBC_URL` или при недоступной БД тесты должны
быть `SKIPPED/BLOCKED`; это не доказательство backend PASS. PostgreSQL не следует
поднимать автоматически из теста и нельзя направлять тесты на production URL.

## Полный Android ↔ iOS сценарий

1. Создать временную БД/сервер и зафиксировать URL, commit и время; не использовать
   production. Установить Android build поверх существующей Android-базы v13 с
   именем `vdvoem.db`; до запуска сохранить скриншот/дамп количества строк и
   наличие одной записи с `deletedAt`.
2. На Android A создать пару `А`/`Б`, дождаться первого cursor и записать только
   выданный токен в штатное защищённое хранилище. На iOS B присоединиться по invite
   code; убедиться, что у B другой device token и device identity.
3. Офлайн на A создать событие, желание-сюрприз, подарок-сюрприз, задачу, запись
   дневника и общее напоминание. Создать личное напоминание. Удалить задачу,
   оставив tombstone. Перезапустить A до сети: локальные значения и tombstone
   должны остаться; личное напоминание не должно попасть в JSON push.
4. Подключить A и B к временному серверу. Выполнить pull/push с сохранением
   `serverTime` как `since`, затем повторить последний POST после искусственного
   timeout/повторного нажатия. Проверить на сервере одну строку сущности и отсутствие
   resurrection.
5. На B проверить: обычные данные пришли, задача остаётся удалённой, личного
   напоминания нет, surprise A отсутствует. На A проверить, что собственный
   surprise виден. Создать на B независимое обычное событие и проверить его на A.
6. Остановить сеть, изменить одну и ту же сущность на A и B с разными
   `updatedAt`, вернуть сеть и выполнить оба sync. Старое значение не должно
   перезаписать новое; курсор должен только расти.
7. Перезапустить процесс обоих приложений и повторить pull. Сравнить данные,
   tombstone, cursor и локальные настройки. Проверить RU/EN, светлую/тёмную тему,
   крупный текст и поворот/изменение размера окна там, где платформа это позволяет.
8. Отозвать B (`/v1/pairs/leave`) и доказать новым запросом, что старый token
   получает 401. Старые данные A и её токен должны продолжить работать.
9. Приложить к результату: Android model/OS, iOS model/OS or simulator, backend
   commit, migration evidence, request/response excerpts без токенов, screenshots,
   logcat/Xcode diagnostics и список непроверенных условий.

### Что запрещает ложный PASS

- чистая установка вместо обновления существующей базы не закрывает migration QA;
- Android emulator не закрывает iOS, а iOS simulator не закрывает push/background
  и физическое устройство;
- `serverTime` нельзя подменять `System.currentTimeMillis()` или объявлять по одному
  успешному POST;
- успешный ответ сервера без проверки тела партнёра не закрывает privacy;
- пропущенные/assumption-skipped backend tests нельзя считать passed;
- локальный common audit с `FAIL` не становится PASS из-за того, что Android
  компилируется.
