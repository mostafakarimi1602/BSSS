package com.example.ui

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.models.CanvasElement
import com.example.navigation.BarnamehNavHost
import com.example.navigation.BarnamehRoutes
import com.example.navigation.BottomNavDestination
import com.example.ui.components.AutoImagePreviewDialog
import com.example.ui.components.DeleteElementDialog
import com.example.ui.components.DeletePageDialog
import com.example.ui.components.DeleteProjectDialog
import com.example.ui.components.ImageProcessingModeDialog
import com.example.ui.components.ImportConflictDialog
import com.example.ui.components.PageEditorDialog
import com.example.ui.components.RuntimeActionHost
import com.example.ui.components.UrlLaunchResult
import com.example.ui.theme.BarnamehSazTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import com.example.billing.WalletStartupState
import com.example.ui.components.OneTimeRecoveryCodeDialog
import com.example.ui.components.OnlineStartupGateScreen
import com.example.ui.components.RecoverAccountDialog
import com.example.ui.components.VipUpgradeDialog
import com.example.ui.splash.SplashDesignerViewModel
import com.example.ui.startup.BarnamehStartupScreen
import com.example.ui.startup.StartupIllustration
import com.example.ui.startup.StartupIllustrationPicker
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch

@Composable
fun BarnamehApp(
    viewModel: BarnamehViewModel,
    builderViewModel: BuilderViewModel,
    backupViewModel: BackupViewModel,
    buildViewModel: BuildViewModel,
    vipPurchaseViewModel: VipPurchaseViewModel,
    walletViewModel: WalletViewModel,
    splashDesignerViewModel: SplashDesignerViewModel
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val formState by viewModel.formState.collectAsStateWithLifecycle()
    val cropEditorFile by viewModel.cropEditorFile.collectAsStateWithLifecycle()
    val profileCropEditorFile by viewModel.profileCropEditorFile.collectAsStateWithLifecycle()
    val directProfileCropEditorFile by viewModel.directProfileCropEditorFile.collectAsStateWithLifecycle()
    val pendingImageSelection by viewModel.pendingImageSelection.collectAsStateWithLifecycle()
    val imageProcessingStatusRes by viewModel.imageProcessingStatusRes.collectAsStateWithLifecycle()
    val pendingDeleteProject by viewModel.pendingDeleteProject.collectAsStateWithLifecycle()

    val selectedPageIds by builderViewModel.selectedPageIds.collectAsStateWithLifecycle()
    val pageFormState by builderViewModel.pageForm.collectAsStateWithLifecycle()
    val showPageEditorDialog by builderViewModel.showPageEditorDialog.collectAsStateWithLifecycle()
    val pendingPageDeletion by builderViewModel.pendingPageDeletion.collectAsStateWithLifecycle()
    val buttonFormState by builderViewModel.buttonForm.collectAsStateWithLifecycle()
    val listFormState by builderViewModel.listForm.collectAsStateWithLifecycle()
    val pendingDeleteElement by builderViewModel.pendingDeleteElement.collectAsStateWithLifecycle()
    val lastBackupEpochMillis by builderViewModel.lastBackupEpochMillis.collectAsStateWithLifecycle()
    val isBackingUp by builderViewModel.isBackingUp.collectAsStateWithLifecycle()
    val pendingDraftRecovery by builderViewModel.pendingDraftRecovery.collectAsStateWithLifecycle()
    val previewActionResolution by builderViewModel.previewActionResolution.collectAsStateWithLifecycle()
    val backupUiState by backupViewModel.uiState.collectAsStateWithLifecycle()
    val vipUiState by vipPurchaseViewModel.uiState.collectAsStateWithLifecycle()
    val walletUiState by walletViewModel.uiState.collectAsStateWithLifecycle()
    val hostActivity = remember(context) { context.findActivity() }

    val snackbarHostState = remember { SnackbarHostState() }
    val appScope = rememberCoroutineScope()
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: BarnamehRoutes.HOME
    val showMainNavigation = currentRoute in setOf(
        BarnamehRoutes.HOME,
        BarnamehRoutes.PROJECTS,
        BarnamehRoutes.SETTINGS
    )

    var showStartupOverlay by rememberSaveable { mutableStateOf(true) }
    var startupIllustration by remember { mutableStateOf<StartupIllustration?>(null) }
    var hasPickedStartupIllustration by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(uiState.projectsState, showStartupOverlay) {
        if (showStartupOverlay && !hasPickedStartupIllustration && uiState.projectsState is ProjectsUiState.Ready) {
            hasPickedStartupIllustration = true
            val (nextIdx, picked) = StartupIllustrationPicker.selectNext(
                previousIndex = uiState.settings.lastStartupIllustrationIndex
            )
            startupIllustration = picked
            if (nextIdx >= 0) {
                viewModel.persistLastStartupIllustrationIndex(nextIdx)
            }
        }
    }

    DisposableEffect(lifecycleOwner, builderViewModel, vipPurchaseViewModel) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    builderViewModel.onAppForegroundChanged(true)
                    vipPurchaseViewModel.refreshInBackground()
                }
                Lifecycle.Event.ON_PAUSE -> builderViewModel.onAppForegroundChanged(false)
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    LaunchedEffect(vipPurchaseViewModel) {
        vipPurchaseViewModel.events.collect { event ->
            when (event) {
                is VipUiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                VipUiEvent.VipActivated -> Unit
            }
        }
    }

    LaunchedEffect(walletViewModel) {
        walletViewModel.events.collect { event ->
            when (event) {
                is WalletUiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.text)
                WalletUiEvent.AccountRecovered -> Unit
            }
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BarnamehUiEvent.ProjectCreated -> {
                    navController.navigate(BarnamehRoutes.projectEditorRoute(event.project.id)) {
                        popUpTo(BarnamehRoutes.NEW_PROJECT) { inclusive = true }
                        launchSingleTop = true
                    }
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.snackbar_project_created, event.project.name)
                    )
                }

                is BarnamehUiEvent.ProjectUpdated -> {
                    navController.popBackStack()
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.snackbar_project_saved, event.project.name)
                    )
                }

                is BarnamehUiEvent.ProjectDeleted -> {
                    if (currentRoute == BarnamehRoutes.PROJECT_EDITOR) {
                        navController.popBackStack()
                    }
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.snackbar_project_deleted, event.projectName)
                    )
                }

                is BarnamehUiEvent.ShowMessage -> {
                    val message = if (event.arg != null) {
                        context.getString(event.messageRes, event.arg)
                    } else {
                        context.getString(event.messageRes)
                    }
                    snackbarHostState.showSnackbar(message)
                }
            }
        }
    }

    LaunchedEffect(builderViewModel) {
        builderViewModel.events.collect { event ->
            when (event) {
                is BuilderUiEvent.SavedAndPop -> {
                    navController.popBackStack()
                    snackbarHostState.showSnackbar(
                        context.getString(event.messageRes, event.name)
                    )
                }

                is BuilderUiEvent.DeletedAndPop -> {
                    navController.popBackStack()
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.snackbar_element_deleted, event.name)
                    )
                }

                is BuilderUiEvent.ShowMessage -> {
                    val message = if (event.arg != null) {
                        context.getString(event.messageRes, event.arg)
                    } else {
                        context.getString(event.messageRes)
                    }
                    snackbarHostState.showSnackbar(message)
                }
            }
        }
    }

    LaunchedEffect(backupViewModel) {
        backupViewModel.events.collect { event ->
            when (event) {
                is BackupUiEvent.ShowMessage -> {
                    val message = if (event.arg != null) {
                        context.getString(event.messageRes, event.arg)
                    } else {
                        context.getString(event.messageRes)
                    }
                    snackbarHostState.showSnackbar(message)
                }
                is BackupUiEvent.ProjectImported -> {
                    snackbarHostState.showSnackbar(
                        context.getString(R.string.snackbar_import_success, event.project.name)
                    )
                    navController.navigate(BarnamehRoutes.projectEditorRoute(event.project.id)) {
                        launchSingleTop = true
                    }
                }
            }
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        if (currentRoute != route) {
            navController.navigate(route) {
                popUpTo(navController.graph.findStartDestination().id) {
                    saveState = true
                }
                launchSingleTop = true
                restoreState = true
            }
        }
    }

    val navigateToNewProject: () -> Unit = {
        viewModel.prepareNewProjectForm()
        navController.navigate(BarnamehRoutes.NEW_PROJECT) {
            launchSingleTop = true
        }
    }

    val navigateToEditProject: (Long) -> Unit = { projectId ->
        navController.navigate(BarnamehRoutes.editProjectRoute(projectId)) {
            launchSingleTop = true
        }
    }

    val navigateToProjectEditor: (Long) -> Unit = { projectId ->
        navController.navigate(BarnamehRoutes.projectEditorRoute(projectId)) {
            launchSingleTop = true
        }
    }

    val navigateToPagesManager: (Long) -> Unit = { projectId ->
        navController.navigate(BarnamehRoutes.pagesManagerRoute(projectId)) {
            launchSingleTop = true
        }
    }

    val navigateToButtonBuilder: (Long, Long, Long) -> Unit = { projectId, pageId, buttonId ->
        navController.navigate(BarnamehRoutes.buttonBuilderRoute(projectId, pageId, buttonId)) {
            launchSingleTop = true
        }
    }

    val navigateToListBuilder: (Long, Long, Long) -> Unit = { projectId, pageId, listId ->
        navController.navigate(BarnamehRoutes.listBuilderRoute(projectId, pageId, listId)) {
            launchSingleTop = true
        }
    }

    val navigateToRuntimePreview: (Long, Long) -> Unit = { projectId, pageId ->
        navController.navigate(BarnamehRoutes.runtimePreviewRoute(projectId, pageId)) {
            launchSingleTop = true
        }
    }

    val navigateToBackupManager: (Long) -> Unit = { projectId ->
        navController.navigate(BarnamehRoutes.backupManagerRoute(projectId)) {
            launchSingleTop = true
        }
    }

    val navigateToApkBuilder: (Long) -> Unit = { projectId ->
        navController.navigate(BarnamehRoutes.apkBuilderRoute(projectId)) {
            launchSingleTop = true
        }
    }

    val navigateToSplashDesigner: (Long) -> Unit = { projectId ->
        navController.navigate(BarnamehRoutes.splashDesignerRoute(projectId)) {
            launchSingleTop = true
        }
    }

    val navigateToWallet: () -> Unit = {
        walletViewModel.openWalletScreen()
        navController.navigate(BarnamehRoutes.WALLET) {
            launchSingleTop = true
        }
    }

    val showSnackbarMessage: (String) -> Unit = { text ->
        appScope.launch {
            snackbarHostState.showSnackbar(text)
        }
    }

    BarnamehSazTheme(themeMode = uiState.settings.themeMode) {
        if (pendingDeleteProject != null) {
            DeleteProjectDialog(
                project = pendingDeleteProject!!,
                onDismiss = viewModel::dismissDeleteDialog,
                onConfirmDelete = viewModel::confirmDeleteProject
            )
        }

        pendingDeleteElement?.let { element ->
            val elementName = when (element) {
                is CanvasElement.ButtonElement -> element.button.name
                is CanvasElement.ListElement -> element.list.name
            }
            DeleteElementDialog(
                elementName = elementName,
                onDismiss = builderViewModel::dismissDeleteElementDialog,
                onConfirmDelete = { builderViewModel.confirmDeleteElement(popAfterDelete = false) }
            )
        }

        if (showPageEditorDialog) {
            PageEditorDialog(
                formState = pageFormState,
                onNameChange = builderViewModel::updatePageFormName,
                onTitleChange = builderViewModel::updatePageFormTitle,
                onIconSelect = builderViewModel::updatePageFormIcon,
                onDismiss = builderViewModel::dismissPageEditorDialog,
                onConfirm = builderViewModel::savePageForm,
                onElementIdChange = builderViewModel::updatePageFormElementId
            )
        }

        pendingPageDeletion?.let { pending ->
            DeletePageDialog(
                pendingDeletion = pending,
                onDismiss = builderViewModel::dismissDeletePageDialog,
                onConfirm = builderViewModel::confirmDeletePage
            )
        }

        backupUiState.pendingImportConflict?.let { conflict ->
            ImportConflictDialog(
                preview = conflict,
                onDismiss = backupViewModel::cancelPendingImport,
                onImportAsNewCopy = backupViewModel::confirmImportAsNewCopy
            )
        }

        imageProcessingStatusRes?.let { statusRes ->
            Dialog(
                onDismissRequest = { viewModel.cancelActiveImageOperation() },
                properties = DialogProperties(dismissOnBackPress = true, dismissOnClickOutside = false)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    tonalElevation = 6.dp,
                    modifier = Modifier.testTag("image_processing_status_dialog")
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(28.dp),
                                strokeWidth = 3.dp
                            )
                            Text(
                                text = stringResource(statusRes),
                                style = MaterialTheme.typography.bodyLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        TextButton(
                            onClick = { viewModel.cancelActiveImageOperation() },
                            modifier = Modifier.testTag("image_processing_cancel_button")
                        ) {
                            Text(stringResource(R.string.action_cancel))
                        }
                    }
                }
            }
        }

        pendingImageSelection?.let { pending ->
            when {
                pending.showModeChoice -> {
                    ImageProcessingModeDialog(
                        target = pending.target,
                        onSelectAuto = viewModel::selectAutoImageMode,
                        onSelectManual = { viewModel.selectManualImageMode() },
                        onDismiss = viewModel::dismissPendingImageSelection
                    )
                }
                pending.showAutoPreview -> {
                    AutoImagePreviewDialog(
                        target = pending.target,
                        originalImageFile = pending.stagingOriginalFile,
                        initialBackgroundHex = pending.autoBackgroundHex,
                        onSwitchToManual = { chosenBg -> viewModel.selectManualImageMode(chosenBg) },
                        onConfirm = viewModel::confirmAutoImageConversion,
                        onDismiss = viewModel::dismissPendingImageSelection
                    )
                }
            }
        }

        RuntimeActionHost(
            resolution = previewActionResolution,
            itemActionsById = emptyMap(),
            onListItemActivated = {},
            onExternalUrlResult = { result ->
                if (result != UrlLaunchResult.OPENED) {
                    appScope.launch {
                        val msgRes = if (result == UrlLaunchResult.NO_BROWSER_FOUND) {
                            R.string.action_error_browser_missing
                        } else {
                            R.string.action_error_url_invalid
                        }
                        snackbarHostState.showSnackbar(context.getString(msgRes))
                    }
                }
            },
            onDismiss = builderViewModel::dismissPreviewActionDialog
        )

        if (vipUiState.showUpgradeDialog) {
            VipUpgradeDialog(
                vipState = vipUiState,
                onPurchaseClick = {
                    val act = hostActivity
                    if (act != null) {
                        vipPurchaseViewModel.startVipPurchase(act)
                    } else {
                        appScope.launch {
                            snackbarHostState.showSnackbar(
                                context.getString(R.string.vip_status_connection_failed)
                            )
                        }
                    }
                },
                onRestoreClick = vipPurchaseViewModel::restorePurchases,
                onRetryVerificationClick = vipPurchaseViewModel::retryPendingVerification,
                onDismiss = vipPurchaseViewModel::dismissUpgradeDialog
            )
        }

        val oneTimeRecovery = walletUiState.oneTimeRecoveryCode
        if (!showStartupOverlay && oneTimeRecovery != null && walletUiState.startupState is WalletStartupState.Ready) {
            OneTimeRecoveryCodeDialog(
                recoveryCode = oneTimeRecovery,
                initialCoins = walletUiState.account.coinBalance.takeIf { it > 0 } ?: 3,
                onCopyFeedback = {
                    showSnackbarMessage(context.getString(R.string.wallet_recovery_copied))
                },
                onConfirmed = walletViewModel::confirmRecoveryCodeSaved
            )
        }

        if (walletUiState.showRecoverDialog) {
            RecoverAccountDialog(
                isRecovering = walletUiState.isRecovering,
                errorMessage = walletUiState.recoveryError,
                onSubmit = walletViewModel::submitRecoveryCode,
                onDismiss = walletViewModel::dismissRecoverDialog
            )
        }

        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
            val useNavigationRail = maxWidth >= 840.dp

            if (useNavigationRail) {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (showMainNavigation) {
                            BarnamehNavigationRail(
                                currentRoute = currentRoute,
                                onSelectTab = navigateToTab
                            )
                        }
                        BarnamehNavHost(
                            navController = navController,
                            uiState = uiState,
                            formState = formState,
                            cropEditorFile = cropEditorFile,
                            profileCropEditorFile = profileCropEditorFile,
                            directProfileCropEditorFile = directProfileCropEditorFile,
                            selectedPageIds = selectedPageIds,
                            buttonFormState = buttonFormState,
                            listFormState = listFormState,
                            lastBackupEpochMillis = lastBackupEpochMillis,
                            isBackingUp = isBackingUp,
                            pendingDraftRecovery = pendingDraftRecovery,
                            viewModel = viewModel,
                            builderViewModel = builderViewModel,
                            backupViewModel = backupViewModel,
                            buildViewModel = buildViewModel,
                            splashDesignerViewModel = splashDesignerViewModel,
                            vipState = vipUiState,
                            onVipPurchaseClick = {
                                val act = hostActivity
                                if (act != null) {
                                    vipPurchaseViewModel.startVipPurchase(act)
                                } else {
                                    appScope.launch {
                                        snackbarHostState.showSnackbar(
                                            context.getString(R.string.vip_status_connection_failed)
                                        )
                                    }
                                }
                            },
                            onVipRestoreClick = vipPurchaseViewModel::restorePurchases,
                            onVipRetryVerificationClick = vipPurchaseViewModel::retryPendingVerification,
                            onOpenVipUpgrade = vipPurchaseViewModel::openUpgradeDialog,
                            onNavigateToTab = navigateToTab,
                            onNavigateToNewProject = navigateToNewProject,
                            onNavigateToEditProject = navigateToEditProject,
                            onNavigateToProjectEditor = navigateToProjectEditor,
                            onNavigateToPagesManager = navigateToPagesManager,
                            onNavigateToButtonBuilder = navigateToButtonBuilder,
                            onNavigateToListBuilder = navigateToListBuilder,
                            onNavigateToRuntimePreview = navigateToRuntimePreview,
                            onNavigateToBackupManager = navigateToBackupManager,
                            onNavigateToApkBuilder = navigateToApkBuilder,
                            onNavigateToSplashDesigner = navigateToSplashDesigner,
                            onShowSnackbar = showSnackbarMessage,
                            walletUiState = walletUiState,
                            onOpenWallet = navigateToWallet,
                            onWalletRefresh = walletViewModel::refreshWallet,
                            onWalletBuyProduct = { product ->
                                val act = hostActivity
                                if (act != null) {
                                    walletViewModel.purchaseProduct(act, product)
                                } else {
                                    showSnackbarMessage(context.getString(R.string.vip_status_connection_failed))
                                }
                            },
                            onWalletRetryPending = walletViewModel::retryPendingPurchases,
                            onWalletRestore = walletViewModel::restorePurchases,
                            onWalletLoadMoreTransactions = { walletViewModel.loadTransactions(reset = false) },
                            onWalletOpenRecoverDialog = walletViewModel::openRecoverDialog,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            } else {
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
                    bottomBar = {
                        if (showMainNavigation) {
                            BarnamehBottomBar(
                                currentRoute = currentRoute,
                                onSelectTab = navigateToTab
                            )
                        }
                    }
                ) { innerPadding ->
                    BarnamehNavHost(
                        navController = navController,
                        uiState = uiState,
                        formState = formState,
                        cropEditorFile = cropEditorFile,
                        profileCropEditorFile = profileCropEditorFile,
                        directProfileCropEditorFile = directProfileCropEditorFile,
                        selectedPageIds = selectedPageIds,
                        buttonFormState = buttonFormState,
                        listFormState = listFormState,
                        lastBackupEpochMillis = lastBackupEpochMillis,
                        isBackingUp = isBackingUp,
                        pendingDraftRecovery = pendingDraftRecovery,
                        viewModel = viewModel,
                        builderViewModel = builderViewModel,
                        backupViewModel = backupViewModel,
                        buildViewModel = buildViewModel,
                        splashDesignerViewModel = splashDesignerViewModel,
                        vipState = vipUiState,
                        onVipPurchaseClick = {
                            val act = hostActivity
                            if (act != null) {
                                vipPurchaseViewModel.startVipPurchase(act)
                            } else {
                                appScope.launch {
                                    snackbarHostState.showSnackbar(
                                        context.getString(R.string.vip_status_connection_failed)
                                    )
                                }
                            }
                        },
                        onVipRestoreClick = vipPurchaseViewModel::restorePurchases,
                        onVipRetryVerificationClick = vipPurchaseViewModel::retryPendingVerification,
                        onOpenVipUpgrade = vipPurchaseViewModel::openUpgradeDialog,
                        onNavigateToTab = navigateToTab,
                        onNavigateToNewProject = navigateToNewProject,
                        onNavigateToEditProject = navigateToEditProject,
                        onNavigateToProjectEditor = navigateToProjectEditor,
                        onNavigateToPagesManager = navigateToPagesManager,
                        onNavigateToButtonBuilder = navigateToButtonBuilder,
                        onNavigateToListBuilder = navigateToListBuilder,
                        onNavigateToRuntimePreview = navigateToRuntimePreview,
                        onNavigateToBackupManager = navigateToBackupManager,
                        onNavigateToApkBuilder = navigateToApkBuilder,
                        onNavigateToSplashDesigner = navigateToSplashDesigner,
                        onShowSnackbar = showSnackbarMessage,
                        walletUiState = walletUiState,
                        onOpenWallet = navigateToWallet,
                        onWalletRefresh = walletViewModel::refreshWallet,
                        onWalletBuyProduct = { product ->
                            val act = hostActivity
                            if (act != null) {
                                walletViewModel.purchaseProduct(act, product)
                            } else {
                                showSnackbarMessage(context.getString(R.string.vip_status_connection_failed))
                            }
                        },
                        onWalletRetryPending = walletViewModel::retryPendingPurchases,
                        onWalletRestore = walletViewModel::restorePurchases,
                        onWalletLoadMoreTransactions = { walletViewModel.loadTransactions(reset = false) },
                        onWalletOpenRecoverDialog = walletViewModel::openRecoverDialog,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }

        if (!showStartupOverlay) {
            when (val ws = walletUiState.startupState) {
                WalletStartupState.Checking -> OnlineStartupGateScreen(
                    isChecking = true,
                    errorMessage = "",
                    onRetry = walletViewModel::retryStartupSync
                )
                is WalletStartupState.OfflineError -> OnlineStartupGateScreen(
                    isChecking = false,
                    errorMessage = ws.message,
                    onRetry = walletViewModel::retryStartupSync
                )
                is WalletStartupState.ServiceError -> OnlineStartupGateScreen(
                    isChecking = false,
                    errorMessage = ws.message,
                    onRetry = walletViewModel::retryStartupSync
                )
                is WalletStartupState.Ready -> Unit
            }
        }

        if (showStartupOverlay) {
            BarnamehStartupScreen(
                themeMode = uiState.settings.themeMode,
                illustration = startupIllustration ?: StartupIllustrationPicker.defaultPool.firstOrNull(),
                onFinished = { showStartupOverlay = false },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun BarnamehBottomBar(
    currentRoute: String,
    onSelectTab: (String) -> Unit
) {
    NavigationBar(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        tonalElevation = 2.dp,
        modifier = Modifier.testTag("bottom_navigation_bar")
    ) {
        BottomNavDestination.entries.forEach { destination ->
            val selected = currentRoute == destination.route
            val label = stringResource(destination.labelRes)
            NavigationBarItem(
                selected = selected,
                onClick = { onSelectTab(destination.route) },
                modifier = Modifier.testTag(destination.testTag),
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                        contentDescription = label
                    )
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        maxLines = 1
                    )
                },
                colors = NavigationBarItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

@Composable
private fun BarnamehNavigationRail(
    currentRoute: String,
    onSelectTab: (String) -> Unit
) {
    NavigationRail(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
        modifier = Modifier.testTag("navigation_rail")
    ) {
        BottomNavDestination.entries.forEach { destination ->
            val selected = currentRoute == destination.route
            val label = stringResource(destination.labelRes)
            NavigationRailItem(
                selected = selected,
                onClick = { onSelectTab(destination.route) },
                modifier = Modifier.testTag(destination.testTag),
                icon = {
                    Icon(
                        imageVector = if (selected) destination.selectedIcon else destination.unselectedIcon,
                        contentDescription = label
                    )
                },
                label = {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1
                    )
                },
                colors = NavigationRailItemDefaults.colors(
                    selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedTextColor = MaterialTheme.colorScheme.primary,
                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

