# Независимый fixture v1 и реальная цепочка Room 1→17

`MigrationChainTest.v1RowsAndTombstoneSurviveAllMigrationsAndReopen` — один Android
instrumentation-тест. Входной файл создаёт Android `SQLiteDatabase` из этих SQL
assets, без новой Room, её generated-кода или schema JSON. Файл уже имеет
`PRAGMA user_version = 1`, когда попадает в production `createDatabase(context)`.

## Происхождение DDL и seed

`schema.sql` заморожен из `scripts/kmp/verify_common.py::_base_v1_schema()`:
те же две таблицы, имена/типы колонок, nullable и primary key. DDL свернут в одну
команду на строку, как у существующего fixture `legacy-v13`.

Независимость дополнительно проверена по первому коммиту с Room:
`b9ac5c816dbc997bbab72e88835a06a30fc1cebe` (`feat: pair setup, Room storage and real
calendar with countdowns`). Через `git show` прочитаны:

| Исторический файл | Git blob | Подтверждение |
| --- | --- | --- |
| `core/data/src/main/java/app/vdvoem/core/data/db/Entities.kt` | `f31ca379197e0d9ad21ca53243594a002070340e` | Только `PairEntity` и `EventEntity`; поля и аннотации соответствуют DDL |
| `core/data/src/main/java/app/vdvoem/core/data/db/VdvoemDatabase.kt` | `f55f1536d437d8aec75a769789da49e49270aab5` | `version = 1`, `exportSchema = false`, имя `vdvoem.db` |

Это реконструкция исторической схемы по исходникам, а не копия пользовательской
или опубликованной бинарной БД. Старый `exportSchema = false` не оставил schema JSON.
`room_master_table` намеренно отсутствует: старый v1 identity не выдумывается,
полученный из новой Room hash во входной fixture не подставляется. На переходе
версии Room обязана выполнить миграции и generated schema validation.

В `seed.sql` сохранены исходные значения статического аудита:
пара `A/B`, `sinceMillis = updatedAt = 1700000000000`; событие `event`,
`dateMillis = 1700000000000`, `updatedAt = 1700000000001`, tombstone
`deletedAt = 1700000000000`. Идентификаторы `pair-1/event-1` заменены синтетическими
каноническими UUID. Добавлено живое ежегодное событие с другой датой, миллисекундами,
Unicode, апострофом и `;`, чтобы проверить DAO-фильтрацию и целостность строк.

## Что проверяет сценарий

1. До Room: существующий файл v1, только `pair/events`, одна пара, два события,
   без current identity и новых колонок `birthdayA/B`.
2. Реальная Android actual-фабрика и common `configureDatabase()` с
   `BundledSQLiteDriver` открывают этот файл. Первый `useReaderConnection` вынуждает
   lazy Room выполнить зарегистрированные миграции 1→2→…→17 и `onValidateSchema`.
   Тест не вызывает `Migration.migrate` самостоятельно, не извлекает SQL из
   production-кода, не добавляет callbacks или destructive fallback.
3. `PRAGMA database_list` подтверждает canonical path именно изолированного файла;
   `user_version = 17` и v17 identity проверяются через Room.
4. DAO возвращают прежние UUID, pairId, имена, title, annual, updatedAt и tombstone.
   Календарный DAO скрывает tombstone, а sync-выборка его сохраняет. Новые birthdays
   равны NULL. Ожидаемые даты вычислены независимым `java.time`: исходный календарный
   день в часовом поясе устройства представлен UTC-полночью, без production SQL.
5. После `close()` Android SQLite читает файл с диска. Проверяются version, identity,
   все значения и SQL-типы через `quote()`, наличие всех 15 таблиц, отсутствие
   неожиданных строк в новых таблицах и foreign keys, все колонки/nullable/primary
   key/SQL defaults и все явные индексы, включая уникальный `(pairId, ownerDeviceId)`
   таблицы `partner_preferences`. Defaults проверяются как
   метаданные схемы; вставки в новые таблицы этот тест не выполняет.
6. Новая Room instance снова открывает тот же файл: повторяются DAO/header/path
   проверки, затем после закрытия полный снимок совпадает с первым. Даты не должны
   нормализоваться повторно; данные и tombstone должны сохраниться на диске.

Структурный oracle — существующий `legacy-v13/schema.sql`, замороженный из старой
Android Room 2.6.1. Для чтения его метаданных тест создаёт отдельную **in-memory
Android SQLite** без Room. Только новые `cycle_periods`/`cycle_forecast_settings`
добавляются из exported v14. Таблица `partner_preferences` берётся из exported v17.
Имена, типы, nullable/default десяти полей и sync metadata, а также уникальный owner
index предпочтений дополнительно зафиксированы явным контрактом в
`CurrentMigrationSchema`. Схема старых таблиц остаётся frozen v13, новые generated-файлы
не подменяют legacy baseline. Это только эталон конечной схемы, не вход миграции.
Порядок колонок не сравнивается: ALTER и свежий CREATE могут давать разный порядок.

## Известное отличие схем и ограничения

Историческая миграция 10→11 добавляет `lessons.textbook_by TEXT NOT NULL DEFAULT ''`,
но frozen свежесозданная v13 и current entity имеют эту колонку без SQL default.
Тест явно требует NULL default в frozen oracle, а для результата миграций — `''`.
Это единственная предусмотренная структурная разница; production-код не меняется.
Она не объявляется runtime-несовместимостью без запуска: настоящая Room schema
validation обязана пройти сама; исключения открытия тест не перехватывает.

Часовой пояс устройства фиксируется в ожиданиях; его изменение во время сценария
приводит к отказу проверки. Один запуск проверяет текущий часовой пояс, не все зоны
или платформы. Birthday-поля и новые таблицы отсутствовали в v1, поэтому сценарий
не доказывает backfill уже существовавших wishes/gifts/cycle_days промежуточных
версий и перенос ненулевых birthdays. Для этого нужны отдельные версии fixture.

Изоляция повторяет `LegacyDatabaseTest`: новый `legacy-v1-<UUID>` в target cache,
`ContextWrapper` возвращает себя из `applicationContext` и разрешает только
`vdvoem.db`/абсолютный путь к тому же файлу. Files/cache/no-backup/data dirs также
находятся под этим новым root. В `finally` удаляется только этот test-owned root.
Assets читаются из instrumentation APK. Стандартный runner всё ещё запускает
target Application до теста; её побочные эффекты не покрыты изоляцией fixture.

При добавлении сценария сборка и instrumentation по поручению не запускались.
Runtime-успех следует фиксировать только после отдельного Android-запуска.
