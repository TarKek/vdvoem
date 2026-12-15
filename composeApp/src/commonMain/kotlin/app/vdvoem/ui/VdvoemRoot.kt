package app.vdvoem.ui

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Menu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import app.vdvoem.core.ui.components.VdvoemNavigationBar
import app.vdvoem.core.ui.components.vdvoemNavigationBarItemColors
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import app.vdvoem.core.ui.components.VdvoemSurface as Surface
import androidx.compose.material3.Text
import app.vdvoem.core.ui.components.VdvoemTopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import org.jetbrains.compose.resources.getString
import org.jetbrains.compose.resources.stringResource
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import app.vdvoem.update.UpdateInfo
import app.vdvoem.platform.rememberAppPlatform
import app.vdvoem.core.data.LocalChangeSignal
import app.vdvoem.core.domain.model.Poke
import app.vdvoem.core.domain.module.ModuleRegistry
import app.vdvoem.core.domain.repository.PokeRepository
import app.vdvoem.core.domain.settings.ThemeMode
import app.vdvoem.core.sync.SyncController
import app.vdvoem.core.sync.SyncSettings
import app.vdvoem.core.sync.SyncStatus
import app.vdvoem.core.ui.theme.VdvoemTheme
import app.vdvoem.core.ui.theme.appBackgroundColor
import app.vdvoem.feature.settings.AppearanceEditorScreen
import app.vdvoem.feature.settings.SettingsViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import app.vdvoem.data.HomePreferences
import app.vdvoem.feature.store.StoreModule
import app.vdvoem.feature.store.StoreScreen
import app.vdvoem.ui.dashboard.DashboardScreen
import app.vdvoem.ui.dashboard.DashboardViewModel
import app.vdvoem.ui.dashboard.PairDialog
import app.vdvoem.ui.more.MoreScreen
import app.vdvoem.ui.pair.ConnectPairScreen
import app.vdvoem.ui.pair.ConnectPairViewModel
import app.vdvoem.ui.presents.PresentsModule
import app.vdvoem.ui.presents.PresentsTabController
import app.vdvoem.ui.productivity.ProductivityModule
import app.vdvoem.ui.productivity.canonicalProductivityRoute
import app.vdvoem.ui.productivity.canonicalizeProductivityRoutes
import app.vdvoem.ui.productivity.productivityTabForRoute
import app.vdvoem.ui.sync.BackupViewModel
import app.vdvoem.core.domain.repository.PreferenceSession
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.koin.compose.viewmodel.koinViewModel
import org.koin.compose.koinInject
import app.vdvoem.core.domain.platform.randomUuid
import app.vdvoem.resources.*
import app.vdvoem.resources.Res as R
import app.vdvoem.feature.settings.resources.*
import app.vdvoem.feature.settings.resources.Res as SettingsR

private object Routes {
    const val HOME = "home"
    const val STORE = "store"
    const val MORE = "more"
    const val CONNECT = "connect"
    const val APPEARANCE_COLORS = "appearance-colors"
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VdvoemRoot(
    registry: ModuleRegistry = koinInject(),
    viewModel: ModulesViewModel = koinViewModel(),
    dashboardViewModel: DashboardViewModel = koinViewModel(),
    backupViewModel: BackupViewModel = koinViewModel(),
    settingsViewModel: SettingsViewModel = koinViewModel()
) {
    // Модули не включаются и не выключаются: всё из APK доступно всегда.
    // Пользователь решает только, показывать модуль в навигации или скрыть.
    val hiddenIds by viewModel.hiddenIds.collectAsStateWithLifecycle()
    val orderIds by viewModel.order.collectAsStateWithLifecycle()
    val dashboardState by dashboardViewModel.state.collectAsStateWithLifecycle()
    val homePreferences: HomePreferences = koinInject()
    val pokeRepository: PokeRepository = koinInject()
    val syncController: SyncController = koinInject()
    val presentsTabController: PresentsTabController = koinInject()
    val productivityModule: ProductivityModule = koinInject()
    val widgets by homePreferences.widgets
        .collectAsStateWithLifecycle(initialValue = HomePreferences.DEFAULT_WIDGETS)
    val lastPoke = dashboardState.lastPoke?.text
    val sentPokeIds by homePreferences.sentPokeIds
        .collectAsStateWithLifecycle(initialValue = emptySet())
    val syncStatus by syncController.status.collectAsStateWithLifecycle(initialValue = SyncStatus.Idle)
    // Нужно, чтобы подсказки про синхронизацию показывались только тем, у кого она не настроена.
    val syncSettings by syncController.settings.collectAsStateWithLifecycle(initialValue = SyncSettings())
    val syncReady = syncSettings.isConfigured && syncSettings.enabled
    val pendingSyncCount by syncController.pendingCount.collectAsStateWithLifecycle()
    val syncing = syncStatus is SyncStatus.Running
    val navController = rememberNavController()
    val platform = rememberAppPlatform()

    // Автообновление: при запуске смотрим последний релиз на GitHub.
    var updateInfo by remember { mutableStateOf<UpdateInfo?>(null) }
    var updateChecking by remember { mutableStateOf(false) }
    var updateDownloading by remember { mutableStateOf(false) }
    var updateFailed by remember { mutableStateOf(false) }

    suspend fun checkUpdates() {
        updateChecking = true
        val result = runCatching { platform.checkUpdate() }
        updateInfo = result.getOrNull()
        updateFailed = result.isFailure
        updateChecking = false
    }

    LaunchedEffect(Unit) { checkUpdates() }

    // Любая локальная правка (событие, желание, подарок, сердечко) сразу уезжает на сервер:
    // раньше приходилось ждать ближайший фоновый проход и казалось, что синка нет.
    LaunchedEffect(Unit) {
        LocalChangeSignal.changes.collectLatest {
            delay(LOCAL_CHANGE_SYNC_DELAY_MS)
            syncController.syncInBackground()
        }
    }

    // Каждое возвращение в приложение — повод сходить на сервер: без этого изменения
    // партнёра ждали до ближайшего фонового прохода (15 минут) и казалось, что синка нет.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) syncController.syncInBackground()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val scope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val appearanceSaveFailedMessage = stringResource(SettingsR.string.appearance_save_failed)
    val backupSession: PreferenceSession = koinInject()
    val backupDoneMessage = stringResource(R.string.backup_export_done)
    val backupFailedMessage = stringResource(R.string.backup_failed)
    val updatePermissionMessage = stringResource(R.string.more_update_permission)
    val updateFailedMessage = stringResource(R.string.more_update_failed)
    LaunchedEffect(settingsViewModel) {
        settingsViewModel.saveErrors.collect {
            snackbarHostState.showSnackbar(appearanceSaveFailedMessage)
        }
    }
    var pairDialogOpen by rememberSaveable { mutableStateOf(false) }

    // Пользовательский порядок из магазина: известные модули идут как сохранили,
    // остальные — по манифесту. Тот же список использует магазин.
    val orderedModules = remember(orderIds, registry) { registry.ordered(orderIds) }
    val effectiveOrder = remember(orderedModules) { orderedModules.map { it.manifest.id } }
    // Маршруты всех модулей, включая скрытые: восстановление back stack после поворота
    // или смерти процесса не должно падать на маршруте, которого нет в графе.
    val allNavModules = remember(orderedModules) {
        orderedModules.filter {
            it.manifest.id != StoreModule.ID && !it.manifest.comingSoon
        }
    }
    // Модули для навигации: всё собранное в APK за вычетом скрытых пользователем.
    // Скрытие не удаляет данные — модуль просто пропадает из вкладок и «Ещё».
    val visibleModules = remember(orderedModules, hiddenIds) {
        registry.visible(orderedModules, hiddenIds).filter {
            it.manifest.id != StoreModule.ID && !it.manifest.comingSoon
        }
    }
    val visibleRoutes = remember(visibleModules) { visibleModules.map { it.route }.toSet() }
    // Магазин дополнений работает на старой сигнатуре enabledIds/onToggle: «включено» в нём
    // теперь означает «видно в навигации», то есть модуль не скрыт пользователем.
    val visibleIds = remember(orderedModules, hiddenIds) {
        orderedModules.map { it.manifest.id }.toSet() - hiddenIds
    }
    // «Главная» и «Ещё» закреплены, между ними — две настраиваемые вкладки (не больше четырёх всего).
    val navRoutes by homePreferences.navRoutes
        .collectAsStateWithLifecycle(initialValue = HomePreferences.DEFAULT_NAV_ROUTES)
    val bottomModules = remember(visibleModules, navRoutes) {
        val byRoute = visibleModules.associateBy { it.route }
        val position = visibleModules.withIndex().associate { (index, module) -> module.route to index }
        // Какие вкладки выбраны — решает navRoutes, а их порядок берём из магазина.
        // Скрытая вкладка просто выпадает из нижней панели, а не роняет навигацию.
        canonicalizeProductivityRoutes(navRoutes).mapNotNull { byRoute[it] }
            .sortedBy { position[it.route] ?: Int.MAX_VALUE }
            .take(HomePreferences.NAV_SLOTS)
    }
    val overflowModules = remember(visibleModules, bottomModules) {
        val inBottomBar = bottomModules.map { it.route }.toSet()
        visibleModules.filterNot { it.route in inBottomBar }
    }

    /**
     * Единый переход к вкладке/модулю: не новый уровень, а переключение вкладки.
     * Модуль скрыт — ведём в магазин дополнений, чтобы его можно было вернуть.
     */
    fun openTab(route: String) {
        val canonicalRoute = canonicalProductivityRoute(route)
        val target = when {
            canonicalRoute == Routes.HOME || canonicalRoute == Routes.MORE || canonicalRoute == Routes.STORE -> canonicalRoute
            canonicalRoute in visibleRoutes -> route
            else -> Routes.STORE
        }
        navController.navigate(target) {
            popUpTo(Routes.HOME) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route?.let(::canonicalProductivityRoute)

    val title = when (currentRoute) {
        Routes.STORE -> stringResource(R.string.title_store)
        Routes.MORE -> stringResource(R.string.more_title)
        Routes.CONNECT -> stringResource(R.string.connect_title)
        Routes.HOME, null -> stringResource(R.string.title_home)
        else -> registry.byRoute(currentRoute)
            ?.let { stringResource(it.manifest.titleRes) }
            ?: stringResource(R.string.app_name)
    }

    // Модуль скрыли, пока он открыт, — уводим на «Главную», чтобы не остаться в пустоте.
    LaunchedEffect(hiddenIds, currentRoute) {
        val module = registry.byRoute(currentRoute)
        if (module != null && module.manifest.id in hiddenIds) {
            navController.navigate(Routes.HOME) {
                popUpTo(Routes.HOME) { inclusive = true }
                launchSingleTop = true
            }
        }
    }

    Scaffold(
        containerColor = appBackgroundColor(),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            if (currentRoute != null && currentRoute != Routes.HOME &&
                currentRoute != Routes.MORE && currentRoute != Routes.APPEARANCE_COLORS
            ) VdvoemTopAppBar(
                title = { Text(text = title) },
                navigationIcon = {
                    when (currentRoute) {
                        Routes.STORE, Routes.CONNECT -> {
                            IconButton(onClick = { navController.popBackStack() }) {
                                Icon(
                                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                    contentDescription = stringResource(R.string.action_back)
                                )
                            }
                        }
                    }
                }
            )
        },
        bottomBar = {
            if (currentRoute != Routes.APPEARANCE_COLORS) VdvoemNavigationBar {
                NavigationBarItem(
                    selected = currentRoute == Routes.HOME,
                    colors = vdvoemNavigationBarItemColors(),
                    onClick = { openTab(Routes.HOME) },
                    icon = { Icon(Icons.Filled.Home, contentDescription = stringResource(R.string.title_home)) },
                    label = { Text(stringResource(R.string.title_home), minLines = 2, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                    alwaysShowLabel = true
                )
                bottomModules.forEach { module ->
                    val selected = currentRoute == module.route
                    NavigationBarItem(
                        selected = selected,
                        colors = vdvoemNavigationBarItemColors(),
                        onClick = { openTab(module.route) },
                        icon = { Icon(module.icon, contentDescription = stringResource(module.manifest.titleRes)) },
                        label = {
                            val labelRes = module.manifest.shortTitleRes ?: module.manifest.titleRes
                            Text(stringResource(labelRes), minLines = 2, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        },
                        alwaysShowLabel = true
                    )
                }
                val moreSelected = currentRoute == Routes.MORE ||
                    overflowModules.any { it.route == currentRoute }
                NavigationBarItem(
                    selected = moreSelected,
                    colors = vdvoemNavigationBarItemColors(),
                    onClick = { openTab(Routes.MORE) },
                    icon = {
                        Icon(
                            imageVector = Icons.Filled.Menu,
                            contentDescription = stringResource(R.string.more_title)
                        )
                    },
                    label = { Text(stringResource(R.string.more_title), minLines = 2, maxLines = 2, textAlign = androidx.compose.ui.text.style.TextAlign.Center) },
                    alwaysShowLabel = true
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Routes.HOME,
            modifier = Modifier.padding(innerPadding),
            enterTransition = {
                slideInHorizontally(animationSpec = tween(260)) { it / 6 } +
                    fadeIn(animationSpec = tween(200))
            },
            exitTransition = { fadeOut(animationSpec = tween(140)) },
            popEnterTransition = { fadeIn(animationSpec = tween(200)) },
            popExitTransition = {
                slideOutHorizontally(animationSpec = tween(240)) { it / 6 } +
                    fadeOut(animationSpec = tween(160))
            }
        ) {
            composable(Routes.HOME) {
                DashboardScreen(
                    modules = visibleModules,
                    pair = dashboardState.pair,
                    events = dashboardState.events,
                    eventCount = dashboardState.eventCount,
                    wishCount = dashboardState.wishCount,
                    giftCount = dashboardState.giftCount,
                    onOpenModule = { module -> openTab(module.route) },
                    onOpenStore = { openTab(Routes.STORE) },
                    onOpenWishes = {
                        presentsTabController.select(PresentsTabController.TAB_WISHES)
                        openTab(PresentsModule.ROUTE)
                    },
                    onOpenGifts = {
                        presentsTabController.select(PresentsTabController.TAB_GIFTS)
                        openTab(PresentsModule.ROUTE)
                    },
                    onOpenQuizzes = { openTab("quizzes") },
                    onOpenCycle = { openTab("cycle") },
                    onOpenPairEditor = { pairDialogOpen = true },
                    widgets = widgets,
                    lastPoke = lastPoke,
                    pokes = dashboardState.pokes,
                    sentPokeIds = sentPokeIds,
                    cycleStats = dashboardState.cycleStats,
                    today = dashboardState.today,
                    todayLessons = dashboardState.todayLessons,
                    todayTasks = dashboardState.todayTasks,
                    activeTasks = dashboardState.activeTasks,
                    todayNotes = dashboardState.todayNotes,
                    taskError = dashboardState.taskError,
                    todayTasksLoadFailed = dashboardState.todayTasksLoadFailed,
                    todayNotesLoadFailed = dashboardState.todayNotesLoadFailed,
                    onDismissTaskError = dashboardViewModel::dismissTaskError,
                    upcomingEvents = dashboardState.upcomingEvents,
                    refreshing = syncing,
                    syncReady = syncReady,
                    onRefresh = { syncController.syncInBackground() },
                    onWidgetsChange = { list ->
                        scope.launch { homePreferences.setWidgets(list) }
                    },
                    onAddWidget = { type ->
                        scope.launch { homePreferences.addWidget(type) }
                    },
                    onSendPoke = { text ->
                        scope.launch {
                            val pokeId = randomUuid()
                            homePreferences.addSentPokeId(pokeId)
                            pokeRepository.save(
                                Poke(
                                    id = pokeId,
                                    pairId = dashboardState.pair?.id.orEmpty(),
                                    text = text
                                )
                            )
                            // Сердечко уже видно в карточке пары («Последнее сердечко»),
                            // поэтому отдельная плашка не нужна — она только мешала.
                            syncController.syncInBackground()
                        }
                    },
                    onOpenCalendar = { openTab("calendar") },
                    onOpenProductivity = { openTab(ProductivityModule.ROUTE) },
                    onTaskToggle = dashboardViewModel::toggleTask
                )
            }
            composable(Routes.STORE) {
                StoreScreen(
                    registry = registry,
                    hiddenIds = hiddenIds,
                    onHiddenChange = viewModel::setHidden,
                    order = effectiveOrder,
                    onOrderChange = viewModel::setOrder
                )
            }
            composable(Routes.MORE) {
                MoreScreen(
                    overflowModules = overflowModules,
                    onOpenModule = { module -> openTab(module.route) },
                    onOpenStore = { openTab(Routes.STORE) },
                    onOpenConnect = { navController.navigate(Routes.CONNECT) { launchSingleTop = true } },
                    bottomModules = bottomModules,
                    navModules = visibleModules,
                    onNavRoutesChange = { routes ->
                        scope.launch { homePreferences.setNavRoutes(canonicalizeProductivityRoutes(routes)) }
                    },
                    pairLabel = dashboardState.pair
                        ?.takeIf { it.sinceMillis > 0 && it.nameA.isNotBlank() && it.nameB.isNotBlank() }
                        ?.let { "${it.nameA} и ${it.nameB}" },
                    onExport = {
                        scope.launch {
                            val json = try {
                                backupViewModel.buildExport(backupSession)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(getString(R.string.backup_database_failed))
                                return@launch
                            }
                            if (json == null) {
                                snackbarHostState.showSnackbar(getString(R.string.backup_no_pair))
                                return@launch
                            }
                            val saved = try {
                                platform.exportBackup(json)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) { false }
                            snackbarHostState.showSnackbar(when (saved) {
                                true -> backupDoneMessage
                                false -> getString(R.string.backup_write_failed)
                                null -> getString(R.string.backup_cancelled)
                            })
                        }
                    },
                    onImport = {
                        scope.launch {
                            val raw = try {
                                platform.importBackup()
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(getString(R.string.backup_read_failed))
                                return@launch
                            }
                            if (raw == null) {
                                snackbarHostState.showSnackbar(getString(R.string.backup_cancelled))
                                return@launch
                            }
                            val result = try {
                                backupViewModel.import(raw, backupSession)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(getString(R.string.backup_database_failed))
                                return@launch
                            }
                            snackbarHostState.showSnackbar(if (result.ok)
                                getString(R.string.backup_import_done, result.imported, result.skipped)
                            else backupFailedMessage)
                        }
                    },
                    pendingCount = pendingSyncCount,
                    onSyncNow = { syncController.syncInBackground() },
                    appVersion = platform.versionName,
                    updateVersion = updateInfo?.version,
                    updateChecking = updateChecking,
                    updateDownloading = updateDownloading,
                    updateFailed = updateFailed,
                    onOpenAppearanceEditor = {
                        navController.navigate(Routes.APPEARANCE_COLORS) { launchSingleTop = true }
                    },
                    onUpdateClick = {
                        val available = updateInfo
                        if (available == null) {
                            scope.launch { checkUpdates() }
                        } else {
                            scope.launch {
                                updateDownloading = true
                                updateFailed = false
                                val downloaded = runCatching {
                                    platform.downloadAndInstall(available)
                                }
                                if (downloaded.isFailure || downloaded.getOrNull() != true) {
                                    updateFailed = true
                                    snackbarHostState.showSnackbar(
                                        if (platform.supportsApkUpdates) updateFailedMessage else updatePermissionMessage
                                    )
                                }
                                updateDownloading = false
                            }
                        }
                    }
                )
            }
            composable(Routes.APPEARANCE_COLORS) {
                val settings by settingsViewModel.state.collectAsStateWithLifecycle()
                val rollbackVersion by settingsViewModel.appearanceRollbackVersion.collectAsStateWithLifecycle()
                val darkTheme = when (settings.themeMode) {
                    ThemeMode.SYSTEM -> isSystemInDarkTheme()
                    ThemeMode.LIGHT -> false
                    ThemeMode.DARK -> true
                }
                VdvoemTheme(
                    darkTheme = darkTheme,
                    dynamicColor = settings.dynamicColor,
                    appearance = settings.appearance.copy(lightColors = emptyMap(), darkColors = emptyMap())
                ) {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background,
                        contentColor = MaterialTheme.colorScheme.onBackground
                    ) {
                        AppearanceEditorScreen(
                            appearance = settings.appearance,
                            colorClipboard = settings.colorClipboard,
                            onSaveColorToClipboard = settingsViewModel::addColorToClipboard,
                            dynamicColor = settings.dynamicColor,
                            colorsOnly = true,
                            onChange = settingsViewModel::setAppearance,
                            initialDarkTheme = darkTheme,
                            selectedDarkPalette = darkTheme,
                            onSelectedDarkPaletteChange = { dark ->
                                settingsViewModel.setThemeMode(if (dark) ThemeMode.DARK else ThemeMode.LIGHT)
                            },
                            appearanceRollbackVersion = rollbackVersion,
                            onBack = { navController.popBackStack() },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }
            composable(Routes.CONNECT) {
                val connectViewModel: ConnectPairViewModel = koinViewModel()
                val connectState by connectViewModel.state.collectAsStateWithLifecycle()
                ConnectPairScreen(
                    state = connectState,
                    onServerChange = connectViewModel::onServerChange,
                    onInviteCodeChange = connectViewModel::onInviteCodeChange,
                    onNamesChange = connectViewModel::onNamesChange,
                    onSinceChange = connectViewModel::onSinceChange,
                    onCreatePair = connectViewModel::createPair,
                    onJoin = { code -> connectViewModel.join(code) },
                    onSyncNow = connectViewModel::syncNow,
                    onEnableSync = {
                        scope.launch {
                            try {
                                syncController.setEnabled(true)
                            } catch (cancel: CancellationException) {
                                throw cancel
                            } catch (_: Exception) {
                                snackbarHostState.showSnackbar(getString(R.string.connect_enable_sync_failed))
                            }
                        }
                    },
                    onLeavePair = connectViewModel::leavePair,
                    onCancel = { navController.popBackStack() },
                    modifier = Modifier.fillMaxSize()
                )
            }
            // Совместимость со старым back stack, где открыты прежние маршруты модулей.
            ProductivityModule.LEGACY_ROUTES.forEach { route ->
                composable(route) {
                    productivityModule.Screen(
                        Modifier.fillMaxSize(),
                        initialTab = productivityTabForRoute(route)
                    )
                }
            }
            // Скрытые модули тоже объявлены в графе — их экран просто никогда не показывается
            // в навигации, а открытый скрытый маршрут уводит на «Главную» (см. LaunchedEffect).
            allNavModules.forEach { module ->
                composable(module.route) {
                    module.Screen(Modifier.fillMaxSize())
                }
            }
        }
    }

    if (pairDialogOpen) {
        PairDialog(
            pair = dashboardState.pair,
            onDismiss = { pairDialogOpen = false },
            onConfirm = { nameA, nameB, sinceMillis, birthdayA, birthdayB ->
                dashboardViewModel.savePair(nameA, nameB, sinceMillis, birthdayA, birthdayB)
                pairDialogOpen = false
                syncController.syncInBackground()
            }
        )
    }
}

/** Пауза перед отправкой после правки: несколько быстрых изменений уедут одним проходом. */
private const val LOCAL_CHANGE_SYNC_DELAY_MS = 900L
