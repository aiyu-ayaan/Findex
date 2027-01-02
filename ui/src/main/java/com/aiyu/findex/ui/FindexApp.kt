package com.aiyu.findex.ui

import io.github.aiyuayaan.dwell.FeedbackKind
import com.aiyu.findex.ui.components.FeedbackDialog
import io.github.aiyuayaan.dwell.feedback.FeedbackOptions
import io.github.aiyuayaan.dwell.feedback.FeedbackTexts
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import com.aiyu.findex.ui.R
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import com.aiyu.findex.ui.playback.MiniPlayer
import com.aiyu.findex.ui.playback.PlaybackService
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavBackStackEntry
import androidx.navigation.NavDestination.Companion.hasRoute
import android.app.Activity
import androidx.compose.ui.platform.LocalContext
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.dialog
import androidx.navigation.compose.rememberNavController
import com.aiyu.findex.core.analytics.Track
import com.aiyu.findex.core.model.FileOperation
import com.aiyu.findex.core.model.OperationResult
import com.aiyu.findex.core.model.StorageItem
import coil3.compose.setSingletonImageLoaderFactory
import com.aiyu.findex.ui.components.FindexDrawerSheet
import com.aiyu.findex.ui.components.findexImageLoader
import com.aiyu.findex.ui.components.LocalHideNavigation
import com.aiyu.findex.ui.components.ProvideWindowSize
import com.aiyu.findex.ui.components.PushDrawer
import com.aiyu.findex.ui.components.FindexNavRail
import com.aiyu.findex.ui.components.windowWidth
import com.aiyu.findex.ui.components.rememberPushDrawerState
import com.aiyu.findex.ui.di.failureRes
import com.aiyu.findex.ui.di.operationCount
import com.aiyu.findex.ui.di.operationDoneRes
import com.aiyu.findex.ui.explorer.ExplorerScreen
import com.aiyu.findex.ui.explorer.MediaViewerDialog
import com.aiyu.findex.ui.home.HomeScreen
import com.aiyu.findex.ui.archive.ArchiveScreen
import com.aiyu.findex.ui.navigation.ArchiveRoute
import com.aiyu.findex.ui.navigation.DuplicatesRoute
import com.aiyu.findex.ui.navigation.NetworkRoute
import com.aiyu.findex.ui.navigation.ShareRoute
import com.aiyu.findex.ui.navigation.FolderSyncRoute
import com.aiyu.findex.ui.navigation.FolderSyncEditRoute
import com.aiyu.findex.ui.share.ShareScreen
import com.aiyu.findex.ui.network.NetworkScreen
import com.aiyu.findex.core.network.SmbPath
import com.aiyu.findex.ui.navigation.SearchRoute
import com.aiyu.findex.ui.tools.DuplicatesScreen
import com.aiyu.findex.ui.search.SearchScreen
import com.aiyu.findex.ui.navigation.AnalyzerRoute
import com.aiyu.findex.ui.navigation.CategoryRoute
import com.aiyu.findex.ui.navigation.CleanerRoute
import com.aiyu.findex.ui.navigation.CleanerHubRoute
import com.aiyu.findex.ui.tools.CleanerHubScreen
import com.aiyu.findex.ui.navigation.ExplorerRoute
import com.aiyu.findex.ui.navigation.LanguageRoute
import com.aiyu.findex.ui.navigation.SettingsRoute
import com.aiyu.findex.ui.navigation.WhatsAppRoute
import com.aiyu.findex.ui.category.CategoryScreen
import com.aiyu.findex.ui.settings.LanguageScreen
import com.aiyu.findex.ui.settings.SettingsScreen
import com.aiyu.findex.ui.tools.AnalyzerScreen
import com.aiyu.findex.ui.tools.CleanerScreen
import com.aiyu.findex.ui.tools.WhatsAppScreen
import com.aiyu.findex.ui.tools.TelegramScreen
import com.aiyu.findex.ui.tools.InstagramScreen
import com.aiyu.findex.ui.tools.AppCleanerScreen
import com.aiyu.findex.ui.dualpane.DualPaneScreen
import com.aiyu.findex.ui.navigation.TelegramRoute
import com.aiyu.findex.ui.navigation.InstagramRoute
import com.aiyu.findex.ui.navigation.AppCleanerRoute
import com.aiyu.findex.ui.navigation.DualPaneRoute
import com.aiyu.findex.ui.navigation.HomeRoute
import com.aiyu.findex.ui.navigation.OnboardingRoute
import com.aiyu.findex.ui.navigation.RecycleBinRoute
import com.aiyu.findex.ui.navigation.TabsRoute
import com.aiyu.findex.ui.tabs.TabsScreen
import com.aiyu.findex.ui.trash.RecycleBinScreen
import com.aiyu.findex.ui.onboarding.OnboardingScreen
import com.aiyu.findex.ui.theme.FindexTheme
import com.aiyu.findex.ui.theme.isDark
import com.aiyu.findex.ui.components.TransferDialog
import com.aiyu.findex.ui.explorer.LocalFileDrop
import com.aiyu.findex.ui.update.UpdateDialog
import com.aiyu.findex.ui.about.AboutScreen
import com.aiyu.findex.ui.about.AcknowledgementsScreen
import com.aiyu.findex.ui.navigation.AboutRoute
import com.aiyu.findex.ui.navigation.UpdatesRoute
import com.aiyu.findex.ui.update.UpdatesScreen
import com.aiyu.findex.ui.navigation.AcknowledgementsRoute
import com.aiyu.findex.ui.util.hasNotificationAccess
import com.aiyu.findex.ui.util.hasStorageAccess
import com.aiyu.findex.ui.changes.RecentChangesScreen
import com.aiyu.findex.ui.imagecompress.ImageCompressDialog
import com.aiyu.findex.ui.navigation.AudioPlayerRoute
import com.aiyu.findex.ui.navigation.BatchRenameRoute
import com.aiyu.findex.ui.navigation.FavoritesRoute
import com.aiyu.findex.ui.navigation.ImageCompressRoute
import com.aiyu.findex.ui.navigation.LargeFilesRoute
import com.aiyu.findex.ui.navigation.LaunchRequests
import com.aiyu.findex.ui.navigation.DocumentViewerRoute
import com.aiyu.findex.ui.navigation.PdfViewerRoute
import com.aiyu.findex.ui.navigation.PlaylistRoute
import com.aiyu.findex.ui.navigation.PlaylistsRoute
import com.aiyu.findex.ui.playlist.PlaylistScreen
import com.aiyu.findex.ui.playlist.PlaylistsScreen
import com.aiyu.findex.ui.navigation.RecentChangesRoute
import com.aiyu.findex.ui.navigation.TaggedFilesRoute
import com.aiyu.findex.ui.navigation.TextViewerRoute
import com.aiyu.findex.ui.navigation.VaultRoute
import com.aiyu.findex.ui.rename.BatchRenameScreen
import com.aiyu.findex.ui.tags.FavoritesScreen
import com.aiyu.findex.ui.tags.TaggedFilesScreen
import com.aiyu.findex.ui.tools.LargeFilesScreen
import com.aiyu.findex.ui.vault.VaultScreen
import com.aiyu.findex.ui.viewer.AudioPlayerScreen
import com.aiyu.findex.ui.viewer.PdfViewerScreen
import com.aiyu.findex.ui.viewer.TextViewerScreen
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.widget.Toast
import android.net.Uri
import android.content.Intent
import androidx.core.content.IntentCompat
import kotlinx.coroutines.flow.MutableStateFlow
import com.aiyu.findex.core.model.ArchiveFormat
import com.aiyu.findex.ui.util.IncomingFiles
import com.aiyu.findex.ui.shortcuts.AppShortcut
import com.aiyu.findex.ui.viewer.InAppViewers
import kotlinx.coroutines.launch
import java.io.File

/** App-wide snackbar so results of background operations show on whatever screen is visible. */
val LocalSnackbarHostState = staticCompositionLocalOf { SnackbarHostState() }

/** Settings > "Delete permanently by default", for every delete dialog. */
val LocalDeletePermanently = staticCompositionLocalOf { false }

/** Lets a dialog send the user to Settings. */
val LocalOpenSettings = staticCompositionLocalOf<() -> Unit> { {} }

@Composable
/**
 * [externalIntents] carries intents from outside the app: VIEW ("Open with"), SEND ("Save to Findex"), folder
 * and screen shortcuts. Per activity, not global: a recreated or second instance must not lose them to an older one.
 */
fun FindexApp(
    onReady: () -> Unit = {},
    externalIntents: MutableStateFlow<Intent?> = MutableStateFlow(null),
    viewModel: AppViewModel = hiltViewModel()
) {
    setSingletonImageLoaderFactory { context -> findexImageLoader(context) }
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val current = settings ?: return // the splash stays up until settings are known
    SideEffect(onReady)
    SideEffect { InAppViewers.enabled = current.builtInViewers }

    FindexTheme(darkTheme = current.themeMode.isDark(), dynamicColor = current.dynamicColor, amoled = current.amoled) {
        val snackbarHostState = remember { SnackbarHostState() }
        val resources by rememberUpdatedState(LocalResources.current)
        LaunchedEffect(Unit) {
            viewModel.operationResults.collect { result ->
                val trash = (result as? OperationResult.Success)?.operation as? FileOperation.Trash
                if (trash != null) {
                    val count = trash.targets.size
                    val undo = snackbarHostState.showSnackbar(
                        message = resources.getQuantityString(R.plurals.moved_to_bin, count, count),
                        actionLabel = resources.getString(R.string.undo),
                        // With an action the default is Indefinite, which would block later results.
                        duration = SnackbarDuration.Long
                    )
                    if (undo == SnackbarResult.ActionPerformed) viewModel.undoTrash(trash.id)
                    return@collect
                }
                val message = when (result) {
                    is OperationResult.Success -> {
                        val done = resources.getString(operationDoneRes(result.operation), operationCount(result.operation))
                        if (result.skipped > 0) done + " · " + resources.getQuantityString(R.plurals.imgc_skipped, result.skipped, result.skipped) else done
                    }
                    is OperationResult.Cancelled -> resources.getString(R.string.operation_cancelled)
                    is OperationResult.Failed -> resources.getString(failureRes(result.reason))
                }
                snackbarHostState.showSnackbar(message)
            }
        }
        CompositionLocalProvider(LocalSnackbarHostState provides snackbarHostState, LocalDeletePermanently provides current.deletePermanently, LocalFileDrop provides viewModel.transferGate::drop) {
            Box(Modifier.fillMaxSize()) {
                val tabCount by viewModel.tabCount.collectAsStateWithLifecycle()
                val updateState by viewModel.updateState.collectAsStateWithLifecycle()
                UpdateDialog(
                    state = updateState,
                    installed = viewModel.installedVersion,
                    canInstall = viewModel.canInstall(),
                    onInstall = viewModel::installUpdate,
                    onDismiss = viewModel::dismissUpdate
                )
                val transfer by viewModel.transferGate.pending.collectAsStateWithLifecycle()
                transfer?.let { TransferDialog(it, viewModel.transferGate) }
                // Counted once for each launch, not again after a rotation.
                var counted by rememberSaveable { mutableStateOf(false) }
                LaunchedEffect(Unit) {
                    if (!counted && current.onboardingDone) viewModel.countOpen()
                    counted = true
                }
                val askRating by viewModel.askRating.collectAsStateWithLifecycle()
                ProvideWindowSize {
                    FindexNavigation(askRating = askRating, onRatingShown = viewModel::ratingShown, onRatingClosed = viewModel::ratingClosed, onRated = viewModel::rated, onboardingDone = current.onboardingDone, onOnboardingFinished = viewModel::completeOnboarding, tabCount = tabCount.takeIf { current.tabBrowsing }, externalIntents = externalIntents, onImport = viewModel::importShared)
                }
                SnackbarHost(
                    hostState = snackbarHostState,
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .navigationBarsPadding()
                        .padding(bottom = 88.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FindexNavigation(askRating: Boolean, onRatingShown: () -> Unit, onRatingClosed: () -> Unit, onRated: () -> Unit, onboardingDone: Boolean, onOnboardingFinished: () -> Unit, tabCount: Int?, externalIntents: MutableStateFlow<Intent?>, onImport: (List<String>) -> Unit) {
    val navController = rememberNavController()
    // Which screens are used. Dwell drops it without consent.
    LaunchedEffect(navController) {
        navController.currentBackStackEntryFlow.collect { entry -> entry.destination.route?.let(Track::screen) }
    }
    val activity = LocalContext.current as? Activity
    val drawerState = rememberPushDrawerState()
    val scope = rememberCoroutineScope()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val onHome = backStackEntry?.destination?.hasRoute(HomeRoute::class) == true
    // Only on Home, so it never lands on top of a file being viewed.
    if (askRating && onHome) {
        LaunchedEffect(Unit) { onRatingShown() }
        FeedbackDialog(
            onDismiss = onRatingClosed,
            onSent = { draft -> if (draft.kind == FeedbackKind.RATING) onRated() },
            options = FeedbackOptions(kind = FeedbackKind.RATING),
            texts = FeedbackTexts.defaults().copy(title = stringResource(R.string.rate_title)),
        )
    }
    // Onboarding is the only place permissions are asked: storage is required, notifications once.
    val startDestination: Any = remember {
        val context = navController.context
        if (context.hasStorageAccess() && (onboardingDone || context.hasNotificationAccess())) HomeRoute else OnboardingRoute
    }

    // MD3 navigation by window width: modal drawer < 600dp, rail < 1200dp, standard drawer beyond.
    val width = windowWidth()
    val hideNavigation = remember { mutableStateOf(false) }
    val showNav = !hideNavigation.value && backStackEntry?.destination?.hasRoute(OnboardingRoute::class) != true
    val useRail = showNav && width >= 600.dp && width < 1200.dp
    val permanentDrawer = showNav && width >= 1200.dp
    val isCurrent: (Any) -> Boolean = { route -> backStackEntry?.destination?.hasRoute(route::class) == true }
    var activeVideoPath by rememberSaveable { mutableStateOf<String?>(null) }
    val openNowPlaying: () -> Unit = {
        val media = PlaybackService.activeMedia.value
        if (media?.isVideo == true) {
            activeVideoPath = media.path
        } else if (navController.currentDestination?.hasRoute(AudioPlayerRoute::class) != true) {
            navController.navigate(AudioPlayerRoute()) { launchSingleTop = true }
        }
    }
    val navigate: (Any) -> Unit = { route ->
        scope.launch { drawerState.close() }
        // Home is the root: go back to it instead of stacking another copy.
        if (route == HomeRoute) navController.goHome()
        else navController.navigate(route) { launchSingleTop = true; popUpTo<HomeRoute>() }
    }
    // Requests from outside the app, per activity. Skipped until onboarding has granted storage access.
    if (startDestination == HomeRoute) {
        LaunchedEffect(navController) {
            val context = navController.context
            externalIntents.filterNotNull().collect { intent ->
                externalIntents.value = null
                if (intent.action == LaunchRequests.ACTION_OPEN_PLAYER) {
                    openNowPlaying()
                    return@collect
                }
                // Pinned folder shortcuts.
                intent.getStringExtra(LaunchRequests.EXTRA_FOLDER_PATH)?.let { path ->
                    navController.navigate(ExplorerRoute(path)) { launchSingleTop = true; popUpTo<HomeRoute>() }
                    return@collect
                }
                // Launcher shortcuts, the widget, notifications and the Quick Settings tile.
                intent.getStringExtra(LaunchRequests.EXTRA_SCREEN)?.let { name ->
                    val route: Any = when (runCatching { AppShortcut.valueOf(name) }.getOrNull()) {
                        AppShortcut.SEARCH -> SearchRoute
                        AppShortcut.DOWNLOADS -> ExplorerRoute(
                            android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS).path
                        )
                        AppShortcut.RECENT -> RecentChangesRoute
                        AppShortcut.CLEAN -> CleanerRoute
                        AppShortcut.SHARE -> ShareRoute
                        null -> return@collect
                    }
                    navController.navigate(route) { launchSingleTop = true; popUpTo<HomeRoute>() }
                    return@collect
                }
                // "Save to Findex": the shared files wait on the clipboard; the user browses to a folder and taps Save.
                val shared = intent.sharedUris()
                if (shared.isNotEmpty()) {
                    onImport(shared.map { it.toString() })
                    navController.openExplorer(null)
                    Toast.makeText(context, R.string.save_to_findex_hint, Toast.LENGTH_LONG).show()
                    return@collect
                }
                // "Open with Findex": archives open in the archive browser, the rest in a built-in viewer.
                val uri = intent.data ?: return@collect
                val path = withContext(Dispatchers.IO) { IncomingFiles.resolve(context, uri) }
                val route = path?.let { if (ArchiveFormat.of(it) != null) ArchiveRoute(it) else InAppViewers.routeFor(it, force = true) }
                // Started by another app for this file: no Home underneath, so Back returns to that app.
                if (route != null) navController.navigate(route) { if (intent === activity?.intent) popUpTo<HomeRoute> { inclusive = true } }
                else Toast.makeText(context, R.string.error_open_unsupported, Toast.LENGTH_SHORT).show()
            }
        }
    }
    PushDrawer(
        state = drawerState,
        permanent = permanentDrawer,
        rail = if (useRail) ({ FindexNavRail(onNavigate = navigate, tabCount = tabCount, isCurrent = isCurrent) }) else null,
        gesturesEnabled = onHome || drawerState.isOpen,
        drawerContent = {
            FindexDrawerSheet(
                tabCount = tabCount,
                isCurrent = isCurrent,
                onNavigate = navigate
            )
        }
    ) {
        val spatial = MaterialTheme.motionScheme.defaultSpatialSpec<IntOffset>()
        val effects = MaterialTheme.motionScheme.defaultEffectsSpec<Float>()
        val nowPlaying by PlaybackService.nowPlaying.collectAsStateWithLifecycle()
        val activeMedia by PlaybackService.activeMedia.collectAsStateWithLifecycle()
        val onPlayer = backStackEntry?.destination?.hasRoute(AudioPlayerRoute::class) == true
        val showMini = nowPlaying != null && showNav && !onPlayer && activeVideoPath == null && !WindowInsets.isImeVisible
        CompositionLocalProvider(LocalHideNavigation provides hideNavigation, LocalOpenSettings provides { navController.navigate(SettingsRoute) { launchSingleTop = true } }) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.surface)) {
                    NavHost(
                        navController = navController,
                        startDestination = startDestination,
                        enterTransition = { sharedAxisEnter(spatial, effects, forward = true) },
                        exitTransition = { sharedAxisExit(spatial, effects, forward = true) },
                        popEnterTransition = { sharedAxisEnter(spatial, effects, forward = false) },
                        // Predictive back: the outgoing screen shrinks while the gesture is dragged.
                        popExitTransition = { scaleOut(targetScale = 0.9f, animationSpec = effects) + fadeOut(effects) },
                        // The bar already sits above the navigation bar.
                        modifier = Modifier.weight(1f).then(if (showMini) Modifier.consumeWindowInsets(WindowInsets.navigationBars.only(WindowInsetsSides.Bottom)) else Modifier),
                    ) {
                        composable<OnboardingRoute> {
                            OnboardingScreen(onFinished = {
                                onOnboardingFinished()
                                navController.navigate(HomeRoute) { popUpTo<OnboardingRoute> { inclusive = true } }
                            })
                        }
                        composable<HomeRoute> {
                            HomeScreen(
                                // A permanent drawer or rail is always visible, so Home has no menu button then.
                                onOpenDrawer = if (permanentDrawer || useRail) null else ({ scope.launch { drawerState.open() } }),
                                drawerProgress = { drawerState.fraction },
                                onNavigate = { if (it is ExplorerRoute) navController.openExplorer(it.path) else navController.navigate(it) }
                            )
                        }
                        appDestinations(navController, onExit = { activity?.finish() })
                    }
                    MiniPlayer(visible = showMini, onOpen = openNowPlaying)
                }
                activeVideoPath?.let { videoPath ->
                    val mediaSize = activeMedia?.takeIf { it.path == videoPath }?.size ?: -1L
                    val item = remember(videoPath, mediaSize) {
                        val isRemote = SmbPath.parse(videoPath) != null
                        val name = videoPath.substringAfterLast('/')
                        val file = if (isRemote) null else File(videoPath)
                        val size = when {
                            !isRemote -> file?.length() ?: 0L
                            mediaSize >= 0L -> mediaSize
                            else -> 0L
                        }
                        StorageItem(
                            path = videoPath,
                            name = name,
                            size = size,
                            lastModified = file?.lastModified() ?: 0L,
                            isDirectory = false,
                            extension = name.substringAfterLast('.', "")
                        )
                    }
                    MediaViewerDialog(
                        items = listOf(item),
                        initialPath = videoPath,
                        onDismiss = { activeVideoPath = null },
                        autoPlayVideo = true
                    )
                }
            }
        }
    }
}

/**
 * One Explorer on the back stack, like ES File Explorer's single browser with windows: a folder opened from
 * Home, search or a tool replaces any Explorer (and the screens above it); the tab's own history handles Back.
 */
private fun NavHostController.openExplorer(path: String?) =
    navigate(ExplorerRoute(path)) { popUpTo<ExplorerRoute> { inclusive = true } }

/** Home is missing from the back stack when another app opened a file with Findex. */
private fun NavHostController.goHome() {
    if (!popBackStack(HomeRoute, inclusive = false)) navigate(HomeRoute) { launchSingleTop = true }
}

/** Feature destinations; each milestone registers its screens here. */
private fun androidx.navigation.NavGraphBuilder.appDestinations(navController: NavHostController, onExit: () -> Unit) {
    val back: () -> Unit = { if (navController.previousBackStackEntry == null) onExit() else navController.popBackStack() }
    val openFolder: (String) -> Unit = { navController.openExplorer(it) }
    val openArchive: (String) -> Unit = { navController.navigate(ArchiveRoute(it)) }
    val openFile: (Any) -> Unit = { navController.navigate(it) }
    composable<ExplorerRoute> {
        ExplorerScreen(
            onBack = back,
            onHome = navController::goHome,
            onOpenTabs = { navController.navigate(TabsRoute) { launchSingleTop = true } },
            onOpenArchive = openArchive,
            onFeatureRoute = openFile
        )
    }
    composable<ArchiveRoute> { ArchiveScreen(onBack = back) }
    // A share opens as a normal explorer tab, so copy / paste works between it and the device.
    composable<NetworkRoute> { NetworkScreen(onBack = back, onOpenServer = { navController.openExplorer(SmbPath.of(it, "")) }) }
    composable<ShareRoute> { ShareScreen(onBack = back) }
    composable<FolderSyncRoute> { com.aiyu.findex.ui.sync.FolderSyncScreen(onBack = back, onEdit = { navController.navigate(FolderSyncEditRoute(it ?: 0)) }) }
    composable<FolderSyncEditRoute> { com.aiyu.findex.ui.sync.SyncRulesScreen(onBack = back) }
    composable<CategoryRoute> { CategoryScreen(onBack = back, onOpenFolder = openFolder, onOpenArchive = openArchive, onOpenFile = openFile) }
    composable<AnalyzerRoute> { AnalyzerScreen(onBack = back, onOpenFolder = openFolder, onOpenCategory = { navController.navigate(CategoryRoute(it.name)) }, onOpenApps = { navController.navigate(com.aiyu.findex.ui.navigation.AppSizesRoute) })
    }
    composable<com.aiyu.findex.ui.navigation.AppSizesRoute> { com.aiyu.findex.ui.tools.AppSizesScreen(onBack = back) }
    composable<CleanerRoute> { CleanerScreen(onBack = back, onOpenFile = openFile) }
    composable<CleanerHubRoute> { CleanerHubScreen(onBack = back, onNavigate = { navController.navigate(it) }) }
    composable<WhatsAppRoute> { WhatsAppScreen(onBack = back, onOpenFile = openFile) }
    composable<TelegramRoute> { TelegramScreen(onBack = back, onOpenFile = openFile) }
    composable<InstagramRoute> { InstagramScreen(onBack = back, onOpenFile = openFile) }
    composable<AppCleanerRoute> { AppCleanerScreen(onBack = back, onOpenFile = openFile) }
    composable<DualPaneRoute> { DualPaneScreen(onBack = back) }
    composable<SettingsRoute> {
        SettingsScreen(
            onBack = back,
            onOpenAbout = { navController.navigate(AboutRoute) },
            onOpenUpdates = { navController.navigate(UpdatesRoute) },
            onOpenLanguage = { navController.navigate(LanguageRoute) }
        )
    }
    composable<LanguageRoute> { LanguageScreen(onBack = back) }
    composable<UpdatesRoute> { UpdatesScreen(onBack = back) }
    composable<AboutRoute> { AboutScreen(onBack = back, onOpenAcknowledgements = { navController.navigate(AcknowledgementsRoute) }) }
    composable<AcknowledgementsRoute> { AcknowledgementsScreen(onBack = back) }
    composable<RecycleBinRoute> { RecycleBinScreen(onBack = back) }
    composable<DuplicatesRoute> { DuplicatesScreen(onBack = back, onOpenFolder = openFolder, onOpenFile = openFile) }
    composable<SearchRoute> { SearchScreen(onBack = back, onOpenFolder = openFolder, onOpenArchive = openArchive, onOpenFile = openFile) }
    composable<BatchRenameRoute> { BatchRenameScreen(onBack = back) }
    composable<VaultRoute> { VaultScreen(onBack = back) }
    composable<LargeFilesRoute> { LargeFilesScreen(onBack = back, onOpenFolder = openFolder, onOpenFile = openFile) }
    dialog<ImageCompressRoute> { ImageCompressDialog(onDismiss = back) }
    composable<TextViewerRoute> { TextViewerScreen(onBack = back) }
    composable<PdfViewerRoute> { PdfViewerScreen(onBack = back) }
    composable<DocumentViewerRoute> { com.aiyu.findex.ui.viewer.DocumentViewerScreen(onBack = back) }
    composable<PlaylistsRoute> { PlaylistsScreen(onBack = back, onOpen = { navController.navigate(PlaylistRoute(it)) }) }
    composable<PlaylistRoute> { PlaylistScreen(onBack = back, onPlay = { id, path -> navController.navigate(AudioPlayerRoute(path, id)) }) }
    composable<AudioPlayerRoute> { AudioPlayerScreen(onBack = back) }
    composable<FavoritesRoute> {
        FavoritesScreen(
            onBack = back,
            onOpenFolder = openFolder,
            onOpenTag = { navController.navigate(TaggedFilesRoute(it)) },
            onOpenFile = openFile
        )
    }
    composable<TaggedFilesRoute> { TaggedFilesScreen(onBack = back, onOpenFolder = openFolder, onOpenFile = openFile) }
    composable<RecentChangesRoute> { RecentChangesScreen(onBack = back, onOpenFolder = openFolder, onOpenFile = openFile) }
    composable<TabsRoute> {
        TabsScreen(onBack = back, onOpenExplorer = {
            // Opened from an explorer: go back to it (it follows the shared session).
            // Opened from the drawer: replace the overview so Back from the explorer returns Home.
            if (navController.previousBackStackEntry?.destination?.hasRoute(ExplorerRoute::class) == true) navController.popBackStack()
            else navController.navigate(ExplorerRoute()) { popUpTo<TabsRoute> { inclusive = true } }
        })
    }
}

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sharedAxisEnter(
    spatial: FiniteAnimationSpec<IntOffset>, effects: FiniteAnimationSpec<Float>, forward: Boolean
): EnterTransition = slideInHorizontally(spatial) { w -> if (forward) w / 10 else -w / 10 } + fadeIn(effects)

private fun AnimatedContentTransitionScope<NavBackStackEntry>.sharedAxisExit(
    spatial: FiniteAnimationSpec<IntOffset>, effects: FiniteAnimationSpec<Float>, forward: Boolean
): ExitTransition = slideOutHorizontally(spatial) { w -> if (forward) -w / 10 else w / 10 } + fadeOut(effects)

/** Content URIs in an ACTION_SEND / ACTION_SEND_MULTIPLE intent. */
private fun Intent.sharedUris(): List<Uri> = when (action) {
    Intent.ACTION_SEND -> listOfNotNull(IntentCompat.getParcelableExtra(this, Intent.EXTRA_STREAM, Uri::class.java))
    Intent.ACTION_SEND_MULTIPLE -> IntentCompat.getParcelableArrayListExtra(this, Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
    else -> emptyList()
}.filter { it.scheme == "content" }
