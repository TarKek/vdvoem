# Независимый fixture Android Room v13

Этот fixture проверяет открытие прежней Android SQLite v13 через реальный KMP
`createDatabase`, с сохранением данных после закрытия и повторного открытия. Это
замороженная схема старой реализации; не обновлять её из KMP entities, нового
generated Kotlin или `core/data/schemas/**/13.json`.

Текущая конечная версия — v17. `CurrentMigrationSchema` сохраняет frozen v13 как oracle
всех legacy-таблиц. Exported v14 предоставляет только две новые локальные таблицы
цикла, exported v17 — только `partner_preferences` и текущий identity. Новая таблица
после миграции должна быть пустой. Её десять строковых полей, sync metadata и
уникальный индекс `(pairId, ownerDeviceId)` проверяются отдельным явным контрактом.

## Происхождение

Исследован `HEAD` **faad86bcdd9037402434ef407d6106c76bdf9ba1**. В нём
`core/data/build.gradle.kts` задаёт `room-runtime`, `room-ktx`, `room-compiler`
версии **2.6.1**, старая `VdvoemDatabase` — `version = 13`, `exportSchema = false`.
Номер компилятора взят из Gradle-конфигурации этого коммита: сама аннотация
`@Generated("androidx.room.RoomProcessor")` версию не содержит.

Источником SQL служит локальный Android-only generated Java:

```text
core/data/build/generated/ksp/debug/java/app/vdvoem/core/data/db/VdvoemDatabase_Impl.java
SHA256: 8555b7864fddfc2f7b4aaa34234d6f39c77137efc0e7a5fdeef1c4b9cb027b02
```

Его резервная копия имеет тот же SHA256 и побайтно то же содержимое:

```text
core/data/build/kspCaches/debug/backups/java/byRounds/1/app/vdvoem/core/data/db/VdvoemDatabase_Impl.java
```

Признаки старой Android-генерации: `SupportSQLiteOpenHelper`,
`SupportSQLiteDatabase`, `RoomOpenHelper.Delegate(13)`. Новый KMP-файл находится
отдельно, в `build/generated/ksp/android/androidDebug/kotlin/.../VdvoemDatabase_Impl.kt`,
и использует `RoomOpenDelegate` / `SQLiteConnection`.

Локальные артефакты `build/` не являются сохранённым релизом и могут исчезнуть после
clean. Поэтому рядом сохранён `VdvoemDatabase_Impl.excerpt.txt`: точные строки 54–75
и 364–369 старого Java, включая DDL, версию и оба hash. Указанный SHA256 относится
ко всему исходному Java-файлу, а не к сокращённому excerpt.

`schema.sql` получен из всех 15 строковых аргументов `db.execSQL` в старом
`createAllTables`, строки 60–74: 12 таблиц приложения, индекс `index_tasks_pairId`,
`room_master_table` и запись identity. К каждой команде добавлен завершающий `;`;
содержимое SQL не менялось. Перед завершением работы последовательности SQL
сопоставлены: полное совпадение со старым Java. Совпадение с новым KMP generated
Kotlin проверено отдельно; новый файл не использовался для построения fixture.

Зафиксированные hash старого `RoomOpenHelper`:

| Назначение | Значение |
| --- | --- |
| Основной identity, записываемый старой v13 в строку `id = 42` | `ab0243e28a937749eb35604244e40d4a` |
| Дополнительный `legacyHash` аргумента `RoomOpenHelper` | `42d53ade2014b0f484cc4dadf3e18aa8` |

Тест принятия hash использует основной identity, который действительно записывал
старый `createAllTables`. Отдельный сценарий для дополнительного `legacyHash`
не включён.

## Сверка с HEAD

Проверены исходные файлы через `git show` указанного коммита. Удалённые из
рабочего дерева legacy-пути не восстанавливались:

| Файл в HEAD | Git blob |
| --- | --- |
| `core/data/src/main/java/app/vdvoem/core/data/db/Entities.kt` | `64219529db75721f0a5c84be6bec3279aa4f67b8` |
| `core/data/src/main/java/app/vdvoem/core/data/db/VdvoemDatabase.kt` | `3f39bf9f5b5f664509d0784f81fe09b908a9edd1` |
| `core/data/build.gradle.kts` | `bd3e9bcf6418d7a6c514bd25cbdd9fa89edc14c6` |

Имена, типы, nullable/default, primary key и индекс соответствуют HEAD entities.
Нынешний common `Entities.kt` имеет тот же Git blob, что и прежний Android-файл.
Дополнительно сопоставлены изменения схемы со старой цепочкой миграций:

| Переход | Соответствие v13 DDL |
| --- | --- |
| 1→2, 2→3, 3→4, 4→5, 5→6 | wishes/gifts, birthdayA/B, pokes, quiz_scores, lessons |
| 6→7 | priority/url/surprise/owner_device_id у wishes, wish_id у gifts |
| 7→8 | cycle_days/cycle_settings, включая все SQL defaults |
| 8→9 | surprise/owner_device_id/bought_at/given_at у gifts |
| 9→10 | преобразование date-only значений; DDL не меняется |
| 10→11 | textbook_by у lessons |
| 11→12 | tasks с version и индексом pairId |
| 12→13 | diary_entries, diary_reminders с default isPrivate = 0 |

`textbook_by` у freshly-created старой v13 не имеет SQL default: default `''`
добавлялся только `ALTER TABLE` в 10→11. Fixture сохраняет именно generated DDL,
не подменяет его миграционным вариантом. Реальные переходы и преобразования данных
1→13 этой suite не выполняются: достоверный отдельный fixture v1 не создавался.

## Сценарии и изоляция

`LegacyDatabaseTest` содержит два сценария:

1. `oldV13IdentityAndDataSurviveKmpOpenAndReopen`: Android `SQLiteDatabase` выполняет
   frozen DDL и synthetic `seed.sql`, выставляет `user_version = 13`. Затем новая
   фабрика Room должна принять прежний identity и сохранить содержимое.
2. `oldV13SchemaWithoutIdentityIsValidatedAndDataSurviveReopen`: тот же fixture,
   но перед передачей Room удалена `room_master_table`. Это отдельно заставляет
   Room проверить фактическую схему таблиц/индекса и записать identity. При
   совпадающем hash Room может пропустить такую полную проверку, поэтому первый
   сценарий сам по себе её не доказывает.

Каждый сценарий читает `schema.sql` и `seed.sql` из assets **instrumentation APK**
(`InstrumentationRegistry.getInstrumentation().context`). Файловый root fixture
создаётся как новый каталог `legacy-v13-<UUID>` внутри
`InstrumentationRegistry.getInstrumentation().targetContext.cacheDir`. Это
не каталог test APK: физический QA запускает instrumentation под UID, который
не имеет записи в test APK `filesDir`.

`ContextWrapper` получает `targetContext` как base и возвращает себя как
`applicationContext`; `getDatabasePath`, `getFilesDir`, cache/no-backup/data dirs
перенаправлены в этот новый UUID-каталог. Обычная target база не используется и
не изменяется: в wrapper разрешены только `vdvoem.db` и абсолютный путь к тому же
fixture-файлу под новым cache child. `PRAGMA database_list` проверяет canonical
path фактически открытой Room базы. В `finally` удаляется только этот новый
UUID-каталог из target cache.

После создания fixture до Room берётся снимок всех колонок и строк всех 12 таблиц.
Каждое поле сравнивается через SQLite `quote()` и устойчивую сортировку по `id`,
чтобы сохранить различия между NULL, пустой строкой, INTEGER, REAL и TEXT. Проверка
идёт через действительное Room-соединение и после `close()` через Android SQLite.
Фабрика вызывается повторно для того же файла, и все проверки повторяются.

Дополнительно проверяются generated DAO mappings с буквальными ожиданиями:
пара, фильтрация tombstone события, желание с priority/url/surprise/owner,
gift↔wish и даты, tasks с version 7/11 и tombstone, List<String> symptoms,
Float weight, textbook_by, legacy diary и его tombstone, приватное напоминание,
выполненное/удалённое напоминание. Seed содержит синтетические UUID и данные;
из пользовательской базы ничего не копировалось. URL `example.invalid` —
только сохранённая строка, сетевых вызовов тест не делает.

## Границы запуска и доказательства

Тест не запускает Activity, Koin, сервисы, sync, уведомления или сеть и не
обращается к target DB. Однако стандартный `AndroidJUnitRunner`, уже заданный
в проекте, создаёт target `VdvoemApplication` **до** тестовых методов. Его
`onCreate()` запускает наблюдатели и sync независимо от этой suite. Поэтому
изоляция fixture не равнозначна изоляции жизненного цикла instrumentation.
Запускать suite следует в чистом тестовом окружении; для полного исключения
target startup нужен отдельно настроенный runner/application. Runner, manifest
и сборки этой задачей не менялись.

При успешном запуске suite подтверждает Android SQLite-файл со старым generated
v13 DDL → реальная KMP Room-фабрика, принятие основного старого identity,
отдельную полную проверку DDL, чтение и сохранность seeded данных после reopen.
Она не доказывает цепочку 1→13, все исторические варианты upgraded v13,
восстановление WAL после аварии, работоспособность UI/sync или iOS.

Проверка выполнена 2026-12-08 в QA-варианте `app.vdvoem.kmpqa` на Samsung SM-A226B,
Android 13/API 33: 2/2 instrumentation-сценария PASS. Подтверждены открытие и
повторное открытие одной legacy v13 базы с исходным identity hash, а также вариант
без `room_master_table`; production-пакет и его база не использовались.
