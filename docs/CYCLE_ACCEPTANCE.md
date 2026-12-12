# Приёмка календаря цикла — 2026-12-12

Правила расчёта и доступа: [CYCLE_SPEC.md](CYCLE_SPEC.md). Основа KMP/CMP:
[KMP_MIGRATION.md](KMP_MIGRATION.md). Эти результаты не подтверждают iOS для новых изменений.

| Уровень | Результат |
|---|---|
| JVM domain / cycle VM / data / sync | PASS: 97 + 32 + 22 + 51 = 202, без ошибок и пропусков |
| Host SQL | PASS: 5 + 7 |
| QA APK / instrumentation APK / cycle lint | PASS; lint без ошибок |
| Samsung, Room persistence / migrations | PASS: 2 + 1, включая цепочку v1→v14 |
| Samsung, UI CRUD / доступность | PASS: 2/2 |
| Process restart / обновление APK | PASS: UUID и неизвестное окончание сохранены |
| Android Emulator | NOT RUN для изменений цикла |
| iOS Simulator / физический iPhone | NOT RUN для изменений цикла |

UI-проверки используют настоящее приложение `app.vdvoem.kmpqa`: создание двух прошлых
периодов, интервал 28 дней, включительная длительность 5 дней, правка с сохранением UUID,
неизвестное окончание и его последующая запись, удаление с подтверждением, будущие даты,
дубликаты и пересечения, пересоздание Activity, LIGHT/DARK, текст 2×, landscape и IME.

До обновления сохранена приватная локальная копия QA данных. После миграции v13→v14
и UI-очистки: integrity=ok, все строки 12 прежних таблиц идентичны; активных synthetic
периодов и локальных параметров нет. Три прежних файла DataStore совпали побайтно.
Тема, размер шрифта и системный night mode восстановлены. Production-пакет не затрагивался,
данные приложения не очищались. Приватные копии и локальные журналы не входят в репозиторий.

## Повторение проверок

```powershell
.\gradlew.bat :core:domain:testDebugUnitTest :feature:cycle:testDebugUnitTest `
  :core:data:testDebugUnitTest :core:sync:testDebugUnitTest `
  :feature:cycle:lintDebug :app:assembleKmpQaDebug :app:assembleKmpQaDebugAndroidTest -PkmpQa=true
python core/data/src/test/python/cycle_period_sql_test.py
python core/data/src/test/python/local_pair_sql_test.py
```

Два UI-теста намеренно требуют явный instrumentation-аргумент
`-e cycleQaDeviceSerial <serial разрешённого QA-устройства>` и пакет `app.vdvoem.kmpqa`.
CRUD дополнительно отказывается запускаться при непустой активной истории и удаляет
через UI только созданные им записи. Не запускать тесты с очисткой данных.

```text
adb -s <serial> shell am instrument -w -r
  -e cycleQaDeviceSerial <serial>
  -e class app.vdvoem.ci.CycleCrudDeviceTest,app.vdvoem.ci.CycleScreenDeviceTest
  app.vdvoem.kmpqa.test/androidx.test.runner.AndroidJUnitRunner
```

## Границы публикации

Для оригинального репозитория изменения цикла требуют KMP-основу из ранее проверенного
публикационного снимка. В PR сохранена версия main 0.22.0/code34; локальные настройки
редактора, персональные данные и приватные снимки в него не включены.

В подготовленной ветке повторены все Android debug unit-тесты: **333/333 PASS**,
`app:lintDebug` и `app:assembleDebug` PASS. Общий аудит KMP 6/6, SQL 12/12,
handoff helper 10/10 и endpoint helper 13/13 PASS; PowerShell parser PASS.
Release-сборка при `--offline` BLOCKED из-за отсутствующего в локальном cache
`org.jetbrains.compose.ui:ui-backhandler-android:1.9.3` release AAR. Успешный release
не заявляется; macOS/iOS и release проверяются CI отдельно.
