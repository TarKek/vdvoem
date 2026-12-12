# Аудит и перенос `core/sync` в KMP

Дата аудита: 2026-12-07/08. Scope реализации: только `core/sync/src`,
`core/sync/build.gradle.kts` и этот документ. `core/data`, `core/domain`, `app`,
сервер и production не изменялись.

## Фактическая архитектура до переноса

### Локальная БД и настройки

- Room-файл: `vdvoem.db`, версия **13**, `exportSchema=false`.
- Цепочка: `MIGRATION_1_2` (wishes/gifts), `2_3` (pair birthdays), `3_4`
  (pokes), `4_5` (quiz scores), `5_6` (lessons), `6_7` (wish priority/url/surprise/
  owner, gift wish link), `7_8` (cycle days/settings), `8_9` (gift privacy and
  bought/given dates), `9_10` (date-only → UTC midnight), `10_11` (textbook_by),
  `11_12` (tasks), `12_13` (diary entries/reminders). Registration is complete
  in `DataModule`; there is no destructive fallback.
- Tables: `pair`, `events`, `wishes`, `gifts`, `pokes`, `quiz_scores`, `lessons`,
  `tasks`, `cycle_days`, `cycle_settings`, `diary_entries`, `diary_reminders`.
- DataStore names and keys are part of the migration contract: `sync_prefs`,
  `app_settings`, `module_settings`; the common `core/data` factory preserves
  Android `files/datastore/<name>.preferences_pb` paths and singleton-per-path
  DataStore instances.
- Sync settings: `server_url`, `pair_id`, `invite_code`, `last_server_time`,
  `last_pushed_at`, `acknowledged_sync_versions`, `enabled`, `local_device_id`,
  and legacy `device_token`. New code keeps the legacy key readable once, then
  migrates its value to the platform vault without resetting it.

### Domain and wire contracts

Sync entities are pair, event, wish, gift, poke, quiz score, lesson, task,
cycle day/settings, diary entry and shared diary reminder. Every sync row carries
an ID, `pairId` (DTO fallback is the current settings pair), `updatedAt` and an
optional `deletedAt` tombstone. Task additionally has `version`; cycle uses
`Flow = NONE/LIGHT/MEDIUM/HEAVY`; wish status is `WANTED/RESERVED/DONE`; gift
status is `IDEA/BOUGHT/GIVEN`; diary mood is `JOY/CALM/NEUTRAL/SAD/TIRED`.

DTOs remain `kotlinx.serialization` compatible and ignore unknown fields. The
server response may be either legacy flat `{changes..., serverTime}` or the
current wrapper `{serverTime, changes}`. `serverTime` is an opaque monotonic
revision cursor, not a device/server wall clock.

### Sync algorithm

`SyncEngine` serializes passes with a mutex: **pull(since cursor) → apply local
LWW → mark received versions → collect unacknowledged local rows → push with
baseTime → apply push response → persist the maximum returned cursor**.

Pending work is not an operation table yet. Room holds the latest row/tombstone;
DataStore holds acknowledgements keyed by `pairId/type/id` and `updatedAt`.
An entry is pending when the local timestamp differs from its acknowledgement.
Retries are WorkManager exponential retry (Android, max five attempts), plus
foreground realtime polling (12 s, failure backoff 30 s) and WebSocket change
notifications with reconnect backoff. iOS scheduling is intentionally only an
app-scope foreground/resume adapter; no persistent-background guarantee is made.

The server applies `updatedAt` LWW in PostgreSQL `ON CONFLICT` clauses and stamps
opaque revisions atomically under the pair row lock. Surprise wishes/gifts are
filtered by device identity; private diary reminders never enter DTOs. Pair
creation stages credentials and atomically promotes local rows; join changes
credentials without adopting old local rows.

## Blocking platform imports found

Before this change, `core/sync` used Android `Context`, DataStore extension,
OkHttp, WorkManager, Koin Android, `android.util.Log`, `java.io.IOException`,
`java.util.UUID`, and Java time/concurrency details. Common code now uses the
`core/data` `PlatformContext`/`preferencesDataStore` seam, domain platform UUID,
Ktor `expect createHttpEngine()`, common `SyncScheduling`, and common Koin.
Android-only WorkManager and Android Keystore-backed vault are in `androidMain`;
iOS Darwin HTTP, Keychain vault and foreground scheduling are in `iosMain`.

## Proposed/implemented target layout

```text
core/sync/
  src/commonMain/kotlin/.../sync/
    SyncDto, SyncMappers, SyncLww, SyncEngine, PendingChanges
    SyncSettings, SyncController, SyncStatus, SyncResult
    RealtimeSync, PushClient, IncomingPokeHandler
    PlatformSync.kt              # engine, vault, scheduling expect/seams
  src/androidMain/kotlin/.../sync/
    PlatformSync.android.kt      # OkHttp, Android Keystore vault, WorkManager
    SyncWorker.kt
  src/iosMain/kotlin/.../sync/
    PlatformSync.ios.kt           # Darwin, Keychain vault, foreground adapter
```

The internal `SyncSettingsStore(DataStore<Preferences>, TokenVault)` constructor
remains available to existing JVM tests and defaults to `InMemoryTokenVault`.
Production DI receives `PlatformContext` and creates the real vault. The staged
pair-creation journal stores no token in DataStore: it writes a separate secure
staged value first, then writes the journal; recovery reads the staged value,
promotes Room, persists credentials and clears staged state. The legacy plaintext
token migration is one-way and repeat-safe.

## Risks and follow-up blockers

1. The current source tests are still under `src/test/java`; they should be
   explicitly wired as Android JVM tests while common DTO/LWW/outbox tests are
   added under `commonTest`. No build was run per request.
2. `core/sync` now expects Android application DI to provide `PlatformContext` and
   the platform vault; the existing Android caller must be adapted in its own
   out-of-scope change.
3. Android Keystore/`EncryptedSharedPreferences` requires the security-crypto
   dependency and a migration test on a real upgrade path. A Keystore reset must
   report logged-out state, never wipe user data.
4. iOS Keychain calls require an Apple-hosted compile check and entitlement/access
   review. Windows cannot validate iOS compilation.
5. Existing server contracts have known gaps: server UUID validation conflicts
   with TEXT cycle IDs; old docs omit the sync wrapper, device header and WebSocket;
   attachments use a separate timestamp path and code-level magic-byte validation
   is not evident. These are not changed in this scope.
6. Existing comments claim tombstones never revive, but executable LWW tests and
   code allow a strictly newer record to supersede a tombstone. The audit treats
   executable behavior as authoritative.
7. Local pokes/quiz tombstones are not collected by the current outbox path, and
   a common reminder becoming private does not retract an already uploaded public
   copy. Both need explicit protocol decisions before changing behavior.
8. No manual backup/restore implementation was found in the inspected data/domain/
   sync/server scope. The existing app-level legacy JSON backup remains outside
   this implementation scope and must be tested separately for private reminders.

## Verification status

Read-only source audit completed. No Gradle build, device, iOS, server, production
or push operation was performed. The next safe step is a compile/test pass on a
machine with the Android SDK and Xcode, followed by explicit migration tests for
legacy DataStore tokens, staged pair creation, and Android/iOS vault failure modes.
