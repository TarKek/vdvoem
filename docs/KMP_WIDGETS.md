# iOS WidgetKit для «Вдвоём»

## Контракт данных

Общий код пишет минимальный снимок в App Group:

- контейнер: `group.app.vdvoem.shared`;
- ключ: `vdvoem.widget.snapshot.v1`;
- формат: JSON, `schemaVersion = 1`;
- `generatedAt` — Unix time в миллисекундах;
- `nextCalendarEvent` — название ближайшего события или `null`;
- `remainingDays` — число дней до события или `null`;
- `cyclePhase` — `PERIOD`, `FOLLICULAR`, `OVULATION`, `LUTEAL` или `null`;
- `cycleDay` — день текущего цикла или `null` до первой отметки;
- `nextPeriod` — ISO-дата `yyyy-MM-dd` или `null`;
- `wishOfDayTitle` — желание дня или `null`.

Модель находится в `composeApp/src/commonMain/kotlin/app/vdvoem/widget/WidgetSnapshot.kt`.
`IosWidgetRefresher` в `iosMain` получает репозитории из уже поднятого Koin,
собирает их Flow и использует общие `upcomingEvents`, `wishOfDay` и `buildForecast`.
Swift не прогнозирует цикл, не выбирает желание и не фильтрует данные. В частности,
сюрпризы фильтруются в общем `wishOfDay` по `ownerDeviceId`, как на Android.

## Запуск коллектора

После инициализации общего Koin в iOS host один раз создайте и запустите коллектор:

```kotlin
IosWidgetRefresher.fromKoin().start()
```

Из Swift удобнее использовать экспортированную фабрику
`IosWidgetRefresherKt.createIosWidgetRefresher()`, сохранить возвращённый объект и
вызвать у него `start()`.

Сохраняйте экземпляр, если host должен явно вызвать `stop()` при полном завершении
процесса. `start()` идемпотентен для одного экземпляра. Коллектор не является
background task и не обещает непрерывную работу в фоне.

После записи JSON Kotlin публикует notification
`app.vdvoem.widget.snapshotDidChange`. Host должен подписаться на неё и вызвать
`WidgetCenter.shared.reloadAllTimelines()`. Это позволяет обновить виджеты после
изменений, когда приложение активно; обычные timeline обновления всё равно
ограничиваются WidgetKit.

## Что добавить в Xcode host (делает CI-агент)

Файлы исходников и настройки extension уже лежат в `iosWidgets/`:

- добавить Widget Extension target **`VdvoemWidgets`**;
- target path: `iosWidgets`;
- bundle identifier extension: **`app.vdvoem.widgets`**;
- main app bundle identifier остаётся **`app.vdvoem`**;
- подключить `iosWidgets/Info.plist` и
  `iosWidgets/VdvoemWidgets.entitlements`;
- добавить все `.swift` из `iosWidgets/` в target;
- добавить `VdvoemWidgets.appex` в Embed App Extensions для `Vdvoem`;
- для main app target также включить capability **App Groups** с
  `group.app.vdvoem.shared` и добавить соответствующий entitlements-файл в
  `iosApp` (этот файл намеренно не создаётся здесь).

Оба target должны быть подписаны одной Apple Team. App Group требует реальной
capability/provisioning configuration: нельзя подменять её `UserDefaults.standard`
на симуляторе или при ошибке подписи. Без entitlement виджет показывает empty state,
а данные не записываются в другой контейнер. На физическом устройстве проверять,
что App Group включён для **обоих** bundle IDs в Apple Developer portal.

Публичные точки интеграции для host:

1. после старта Koin вызвать `IosWidgetRefresher.fromKoin().start()`;
2. подписаться на `app.vdvoem.widget.snapshotDidChange` и вызвать
   `WidgetCenter.shared.reloadAllTimelines()` (также обновлять при возврате
   приложения на передний план);
3. при полном teardown вызвать `stop()` у сохранённого экземпляра.

Проверка на Windows/macOS здесь не выполнялась; этот набор файлов подготовлен для
подключения CI-агентом к iOS project и проверки на Simulator/физическом устройстве.
