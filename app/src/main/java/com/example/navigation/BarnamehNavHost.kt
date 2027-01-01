package com.example.navigation

import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import com.example.models.AppProject
import com.example.models.ButtonFormState
import com.example.models.CanvasElement
import com.example.models.ListFormState
import com.example.models.ProjectFormState
import com.example.models.UnsavedDraftSnapshot
import com.example.storage.ProjectDraftRecoveryStore
import com.example.ui.BackupViewModel
import com.example.ui.BarnamehUiState
import com.example.ui.BarnamehViewModel
import com.example.ui.BuildViewModel
import com.example.ui.BuilderViewModel
import com.example.ui.VipUiState
import com.example.ui.screens.ApkBuilderScreen
import com.example.ui.screens.BackupManagementScreen
import com.example.ui.screens.ButtonBuilderScreen
import com.example.ui.screens.HomeScreen
import com.example.ui.screens.ListBuilderScreen
import com.example.ui.screens.MyProjectsScreen
import com.example.ui.screens.NewProjectScreen
import com.example.ui.screens.PagesManagementScreen
import com.example.ui.screens.ProjectEditorScreen
import com.example.ui.screens.RuntimePreviewScreen
import com.example.ui.screens.SettingsScreen
import com.example.ui.screens.SplashDesignerScreen
import com.example.ui.screens.WalletScreen
import com.example.ui.WalletUiState
import com.example.billing.BarnamehSazProduct
import com.example.ui.splash.SplashDesignerEvent
import com.example.ui.splash.SplashDesignerViewModel
import java.io.File

@Composable
fun BarnamehNavHost(
    navController: NavHostController,
    uiState: BarnamehUiState,
    formState: ProjectFormState,
    cropEditorFile: File?,
    profileCropEditorFile: File?,
    directProfileCropEditorFile: Pair<Long, File>?,
    selectedPageIds: Map<Long, Long>,
    buttonFormState: ButtonFormState,
    listFormState: ListFormState,
    lastBackupEpochMillis: Long?,
    isBackingUp: Boolean,
    pendingDraftRecovery: UnsavedDraftSnapshot?,
    viewModel: BarnamehViewModel,
    builderViewModel: BuilderViewModel,
    backupViewModel: BackupViewModel,
    buildViewModel: BuildViewModel,
    splashDesignerViewModel: SplashDesignerViewModel,
    vipState: VipUiState,
    onVipPurchaseClick: () -> Unit,
    onVipRestoreClick: () -> Unit,
    onVipRetryVerificationClick: () -> Unit = {},
    onOpenVipUpgrade: () -> Unit,
    onNavigateToTab: (String) -> Unit,
    onNavigateToNewProject: () -> Unit,
    onNavigateToEditProject: (Long) -> Unit,
    onNavigateToProjectEditor: (Long) -> Unit,
    onNavigateToPagesManager: (Long) -> Unit,
    onNavigateToButtonBuilder: (projectId: Long, pageId: Long, buttonId: Long) -> Unit,
    onNavigateToListBuilder: (projectId: Long, pageId: Long, listId: Long) -> Unit,
    onNavigateToRuntimePreview: (projectId: Long, pageId: Long) -> Unit,
    onNavigateToBackupManager: (Long) -> Unit,
    onNavigateToApkBuilder: (Long) -> Unit,
    onNavigateToSplashDesigner: (Long) -> Unit,
    onShowSnackbar: (String) -> Unit,
    walletUiState: WalletUiState = WalletUiState(),
    onOpenWallet: () -> Unit = {},
    onWalletRefresh: () -> Unit = {},
    onWalletBuyProduct: (BarnamehSazProduct) -> Unit = {},
    onWalletRetryPending: () -> Unit = {},
    onWalletRestore: () -> Unit = {},
    onWalletLoadMoreTransactions: () -> Unit = {},
    onWalletOpenRecoverDialog: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    NavHost(
        navController = navController,
        startDestination = BarnamehRoutes.HOME,
        modifier = modifier,
        enterTransition = { fadeIn(animationSpec = tween(180)) },
        exitTransition = { fadeOut(animationSpec = tween(180)) },
        popEnterTransition = { fadeIn(animationSpec = tween(180)) },
        popExitTransition = { fadeOut(animationSpec = tween(180)) }
    ) {
        composable(route = BarnamehRoutes.HOME) {
            HomeScreen(
                uiState = uiState,
                resolveIconFile = viewModel::resolveProjectIconFile,
                onCreateNewProject = onNavigateToNewProject,
                onOpenSettings = { onNavigateToTab(BarnamehRoutes.SETTINGS) },
                onViewAllProjects = { onNavigateToTab(BarnamehRoutes.PROJECTS) },
                onOpenProject = { project: AppProject -> onNavigateToProjectEditor(project.id) },
                walletAccount = walletUiState.account,
                onOpenWallet = onOpenWallet
            )
        }

        composable(route = BarnamehRoutes.PROJECTS) {
            MyProjectsScreen(
                uiState = uiState,
                resolveIconFile = viewModel::resolveProjectIconFile,
                onSearchQueryChange = viewModel::updateSearchQuery,
                onClearSearch = viewModel::clearSearchQuery,
                onCreateNewProject = onNavigateToNewProject,
                onOpenProject = { project -> onNavigateToProjectEditor(project.id) },
                onEditProject = { project -> onNavigateToEditProject(project.id) },
                onDeleteProject = viewModel::requestDeleteProject,
                onImportProjectUri = backupViewModel::inspectAndImportUri
            )
        }

        composable(route = BarnamehRoutes.SETTINGS) {
            SettingsScreen(
                settings = uiState.settings,
                onThemeModeChange = viewModel::updateThemeMode,
                vipState = vipState,
                onVipPurchaseClick = onVipPurchaseClick,
                onVipRestoreClick = onVipRestoreClick,
                onVipRetryVerificationClick = onVipRetryVerificationClick,
                walletAccount = walletUiState.account,
                onOpenWallet = onOpenWallet,
                onOpenRecoverDialog = onWalletOpenRecoverDialog
            )
        }

        composable(route = BarnamehRoutes.WALLET) {
            WalletScreen(
                uiState = walletUiState,
                onBackClick = { navController.popBackStack() },
                onRefreshClick = onWalletRefresh,
                onBuyProduct = onWalletBuyProduct,
                onRetryPendingClick = onWalletRetryPending,
                onRestoreClick = onWalletRestore,
                onLoadMoreTransactions = onWalletLoadMoreTransactions,
                onOpenRecoverDialog = onWalletOpenRecoverDialog
            )
        }

        composable(route = BarnamehRoutes.NEW_PROJECT) {
            NewProjectScreen(
                formState = formState,
                cropEditorFile = cropEditorFile,
                resolveIconFile = viewModel::resolveProjectIconFile,
                onBackClick = {
                    viewModel.clearFormOnExit()
                    navController.popBackStack()
                },
                onAppNameChange = viewModel::updateFormAppName,
                onPackageNameChange = viewModel::updateFormPackageName,
                onSelectPresetIcon = viewModel::selectPresetIcon,
                onImagePicked = viewModel::importGalleryIcon,
                onOpenCropEditor = viewModel::openCropEditorForCurrentIcon,
                onDismissCropEditor = viewModel::dismissCropEditor,
                onConfirmIconCrop = viewModel::confirmIconCrop,
                onSaveClick = viewModel::saveProjectForm,
                profileCropEditorFile = profileCropEditorFile,
                onProfileImagePicked = viewModel::importGalleryProfileImage,
                onOpenProfileCropEditor = viewModel::openProfileCropEditorForCurrent,
                onDismissProfileCropEditor = viewModel::dismissProfileCropEditor,
                onConfirmProfileCrop = viewModel::confirmProfileImageCrop,
                onRemoveProfileImage = viewModel::removeFormProfileImage
            )
        }

        composable(
            route = BarnamehRoutes.EDIT_PROJECT,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            LaunchedEffect(projectId) {
                viewModel.prepareEditProjectForm(projectId)
            }
            NewProjectScreen(
                formState = formState,
                cropEditorFile = cropEditorFile,
                resolveIconFile = viewModel::resolveProjectIconFile,
                onBackClick = {
                    viewModel.clearFormOnExit()
                    navController.popBackStack()
                },
                onAppNameChange = viewModel::updateFormAppName,
                onPackageNameChange = viewModel::updateFormPackageName,
                onSelectPresetIcon = viewModel::selectPresetIcon,
                onImagePicked = viewModel::importGalleryIcon,
                onOpenCropEditor = viewModel::openCropEditorForCurrentIcon,
                onDismissCropEditor = viewModel::dismissCropEditor,
                onConfirmIconCrop = viewModel::confirmIconCrop,
                onSaveClick = viewModel::saveProjectForm,
                profileCropEditorFile = profileCropEditorFile,
                onProfileImagePicked = viewModel::importGalleryProfileImage,
                onOpenProfileCropEditor = viewModel::openProfileCropEditorForCurrent,
                onDismissProfileCropEditor = viewModel::dismissProfileCropEditor,
                onConfirmProfileCrop = viewModel::confirmProfileImageCrop,
                onRemoveProfileImage = viewModel::removeFormProfileImage
            )
        }

        composable(
            route = BarnamehRoutes.PROJECT_EDITOR,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(
                initialValue = null
            )
            val pages by builderViewModel.observePages(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val elements by builderViewModel.observeElements(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val actions by builderViewModel.observeActions(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val selectedPageId = selectedPageIds[projectId]
            val selectedPage = pages.firstOrNull { it.id == selectedPageId }
                ?: pages.firstOrNull { it.isHomePage }
                ?: pages.firstOrNull()

            LaunchedEffect(projectId, project?.storageId) {
                project?.storageId?.let { builderViewModel.cacheProjectStorageId(projectId, it) }
                builderViewModel.startAutoBackupMonitor(projectId)
            }
            ProjectEditorScreen(
                project = project,
                pages = pages,
                selectedPage = selectedPage,
                allElements = elements,
                actions = actions,
                iconFile = viewModel.resolveProjectIconFile(project?.iconFilePath),
                hasVerifiedAssets = project?.let { viewModel.hasVerifiedProjectAssets(it) } ?: false,
                lastBackupEpochMillis = lastBackupEpochMillis,
                isBackingUp = isBackingUp,
                onBackClick = { navController.popBackStack() },
                onRunPreviewClick = onNavigateToRuntimePreview,
                onEditProjectClick = { target -> onNavigateToEditProject(target.id) },
                onDeleteProjectClick = viewModel::requestDeleteProject,
                onSelectPage = { pageId -> builderViewModel.selectActivePage(projectId, pageId) },
                onCreatePageClick = { id -> builderViewModel.openCreatePageDialog(id) },
                onManagePagesClick = onNavigateToPagesManager,
                onCreateButtonClick = { id, pageId -> onNavigateToButtonBuilder(id, pageId, -1L) },
                onCreateListClick = { id, pageId -> onNavigateToListBuilder(id, pageId, -1L) },
                onEditElementClick = { element ->
                    when (element) {
                        is CanvasElement.ButtonElement ->
                            onNavigateToButtonBuilder(projectId, element.pageId, element.button.id)
                        is CanvasElement.ListElement ->
                            onNavigateToListBuilder(projectId, element.pageId, element.list.id)
                    }
                },
                onDuplicateElementClick = builderViewModel::duplicateElement,
                onDeleteElementClick = builderViewModel::requestDeleteElement,
                onMoveElementClick = builderViewModel::moveElement,
                onMoveElementToPageClick = builderViewModel::moveElementToPage,
                onToggleElementEnabled = builderViewModel::toggleElementEnabled,
                onManualBackupClick = builderViewModel::triggerManualBackup,
                onOpenBackupManagerClick = onNavigateToBackupManager,
                onOpenApkBuilderClick = onNavigateToApkBuilder,
                onOpenSplashDesignerClick = onNavigateToSplashDesigner,
                pendingDraftRecovery = pendingDraftRecovery,
                onRecoverDraftClick = {
                    builderViewModel.consumeDraftRecovery { formType, pageId, editingId ->
                        if (formType == ProjectDraftRecoveryStore.FORM_TYPE_BUTTON) {
                            onNavigateToButtonBuilder(projectId, pageId, editingId ?: -1L)
                        } else {
                            onNavigateToListBuilder(projectId, pageId, editingId ?: -1L)
                        }
                    }
                },
                onDiscardDraftClick = builderViewModel::discardDraftRecovery,
                profileImageFile = viewModel.resolveProjectIconFile(project?.profileImagePath),
                directProfileCropFile = directProfileCropEditorFile?.takeIf { it.first == projectId }?.second,
                onPickProfileImage = { ctx, uri -> viewModel.importDirectProfileImageForProject(ctx, projectId, uri) },
                onEditProfileCrop = viewModel::openDirectProfileCropEditor,
                onDismissDirectProfileCrop = viewModel::dismissDirectProfileCropEditor,
                onConfirmDirectProfileCrop = viewModel::confirmDirectProfileImageCrop,
                onRemoveProfileImage = viewModel::removeDirectProfileImage
            )
        }

        composable(
            route = BarnamehRoutes.PAGES_MANAGER,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val pages by builderViewModel.observePages(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val activeId = selectedPageIds[projectId]
                ?: pages.firstOrNull { it.isHomePage }?.id
                ?: pages.firstOrNull()?.id

            PagesManagementScreen(
                pages = pages,
                selectedPageId = activeId,
                onBackClick = { navController.popBackStack() },
                onCreatePageClick = { builderViewModel.openCreatePageDialog(projectId) },
                onSelectPageClick = { page ->
                    builderViewModel.selectActivePage(projectId, page.id)
                    navController.popBackStack()
                },
                onEditPageClick = builderViewModel::openEditPageDialog,
                onDuplicatePageClick = builderViewModel::duplicatePage,
                onSetHomePageClick = { page -> builderViewModel.setHomePage(projectId, page) },
                onMovePageClick = { pageId, dir -> builderViewModel.movePage(projectId, pageId, dir) },
                onDeletePageClick = { page -> builderViewModel.requestDeletePage(projectId, page) }
            )
        }

        composable(
            route = BarnamehRoutes.BUTTON_BUILDER,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType },
                navArgument(BarnamehRoutes.ARG_PAGE_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument(BarnamehRoutes.ARG_BUTTON_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val pageId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PAGE_ID) ?: -1L
            val buttonId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_BUTTON_ID) ?: -1L
            val projectPages by builderViewModel.observePages(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val allElements by builderViewModel.observeElements(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val projectLists = allElements.filterIsInstance<CanvasElement.ListElement>().map { it.list }
            val hostPageName = projectPages.firstOrNull {
                it.id == (if (buttonFormState.pageId > 0L) buttonFormState.pageId else pageId)
            }?.name

            LaunchedEffect(projectId, pageId, buttonId) {
                builderViewModel.prepareButtonForm(
                    projectId = projectId,
                    pageId = pageId,
                    buttonId = buttonId.takeIf { it > 0L }
                )
            }
            ButtonBuilderScreen(
                formState = buttonFormState,
                parentPageName = hostPageName,
                projectPages = projectPages,
                projectLists = projectLists,
                resolveMediaFile = { path -> builderViewModel.resolveMediaFileSync(projectId, path) },
                onBackClick = {
                    builderViewModel.clearButtonFormCache()
                    navController.popBackStack()
                },
                onNameChange = builderViewModel::updateButtonName,
                onDisplayTextChange = builderViewModel::updateButtonDisplayText,
                onBgColorChange = builderViewModel::updateButtonBackgroundColor,
                onTextColorChange = builderViewModel::updateButtonTextColor,
                onTextSizeChange = builderViewModel::updateButtonTextSize,
                onWidthModeChange = builderViewModel::updateButtonWidthMode,
                onCustomWidthChange = builderViewModel::updateButtonCustomWidth,
                onHeightChange = builderViewModel::updateButtonHeight,
                onCornerRadiusChange = builderViewModel::updateButtonCornerRadius,
                onIconSelect = builderViewModel::updateButtonIcon,
                onActionChange = builderViewModel::updateButtonAction,
                onImportMedia = { kind, uri, onImported, onImportError ->
                    builderViewModel.importMedia(
                        projectId = projectId,
                        kind = kind,
                        uri = uri,
                        onError = onImportError,
                        onSuccess = onImported
                    )
                },
                onPreviewAction = { state -> builderViewModel.previewActionDraft(projectId, state) },
                onEnabledChange = builderViewModel::updateButtonEnabled,
                onSaveClick = builderViewModel::saveButtonForm,
                recentColors = uiState.settings.recentColors,
                favoriteColors = uiState.settings.favoriteColors,
                onRecordRecentColor = viewModel::recordRecentColor,
                onToggleFavoriteColor = viewModel::toggleFavoriteColor,
                onElementIdChange = builderViewModel::updateButtonElementId,
                onGradientStyleChange = builderViewModel::updateButtonGradientStyle,
                onCustomIconSelect = builderViewModel::updateButtonCustomIcon,
                onPremiumChange = builderViewModel::updateButtonPremium,
                onLockedBgColorChange = builderViewModel::updateButtonLockedBgColor,
                onLockedTextColorChange = builderViewModel::updateButtonLockedTextColor,
                onLockedMessageChange = builderViewModel::updateButtonLockedMessage
            )
        }

        composable(
            route = BarnamehRoutes.LIST_BUILDER,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType },
                navArgument(BarnamehRoutes.ARG_PAGE_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                },
                navArgument(BarnamehRoutes.ARG_LIST_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val pageId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PAGE_ID) ?: -1L
            val listId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_LIST_ID) ?: -1L
            val projectPages by builderViewModel.observePages(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val allElements by builderViewModel.observeElements(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val projectLists = allElements.filterIsInstance<CanvasElement.ListElement>().map { it.list }
            val hostPageName = projectPages.firstOrNull {
                it.id == (if (listFormState.pageId > 0L) listFormState.pageId else pageId)
            }?.name

            LaunchedEffect(projectId, pageId, listId) {
                builderViewModel.prepareListForm(
                    projectId = projectId,
                    pageId = pageId,
                    listId = listId.takeIf { it > 0L }
                )
            }
            ListBuilderScreen(
                formState = listFormState,
                parentPageName = hostPageName,
                projectPages = projectPages,
                projectLists = projectLists,
                resolveMediaFile = { path -> builderViewModel.resolveMediaFileSync(projectId, path) },
                onImportMedia = { kind, uri, onImported, onImportError ->
                    builderViewModel.importMedia(
                        projectId = projectId,
                        kind = kind,
                        uri = uri,
                        onError = onImportError,
                        onSuccess = onImported
                    )
                },
                onPreviewAction = { state -> builderViewModel.previewActionDraft(projectId, state) },
                onBackClick = {
                    builderViewModel.clearListFormCache()
                    navController.popBackStack()
                },
                onNameChange = builderViewModel::updateListName,
                onTitleChange = builderViewModel::updateListTitle,
                onBgColorChange = builderViewModel::updateListBackgroundColor,
                onTextColorChange = builderViewModel::updateListTextColor,
                onTextSizeChange = builderViewModel::updateListTextSize,
                onItemSpacingChange = builderViewModel::updateListItemSpacing,
                onEnabledChange = builderViewModel::updateListEnabled,
                onAddItem = builderViewModel::addListItemDraft,
                onUpdateItem = builderViewModel::updateListItemDraft,
                onMoveItem = builderViewModel::moveListItemDraft,
                onDeleteItem = builderViewModel::removeListItemDraft,
                onSaveClick = builderViewModel::saveListForm,
                recentColors = uiState.settings.recentColors,
                favoriteColors = uiState.settings.favoriteColors,
                onRecordRecentColor = viewModel::recordRecentColor,
                onToggleFavoriteColor = viewModel::toggleFavoriteColor,
                onElementIdChange = builderViewModel::updateListElementId,
                onGradientStyleChange = builderViewModel::updateListGradientStyle,
                onPremiumChange = builderViewModel::updateListPremium,
                onLockedBgColorChange = builderViewModel::updateListLockedBgColor,
                onLockedTextColorChange = builderViewModel::updateListLockedTextColor,
                onLockedMessageChange = builderViewModel::updateListLockedMessage,
                onAddItemWithElementId = { title, subtitle, elementId, action ->
                    builderViewModel.addListItemDraft(title, subtitle, action, elementId)
                },
                onUpdateItemWithElementId = { tempId, title, subtitle, elementId, action ->
                    builderViewModel.updateListItemDraft(tempId, title, subtitle, action, elementId)
                }
            )
        }

        composable(
            route = BarnamehRoutes.RUNTIME_PREVIEW,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType },
                navArgument(BarnamehRoutes.ARG_PAGE_ID) {
                    type = NavType.LongType
                    defaultValue = -1L
                }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val initialPageId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PAGE_ID)
                ?.takeIf { it > 0L }
            val project by viewModel.observeProject(projectId).collectAsStateWithLifecycle(
                initialValue = null
            )
            val pages by builderViewModel.observePages(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val elements by builderViewModel.observeElements(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )
            val actions by builderViewModel.observeActions(projectId).collectAsStateWithLifecycle(
                initialValue = emptyList()
            )

            RuntimePreviewScreen(
                project = project,
                pages = pages,
                allElements = elements,
                actions = actions,
                initialPageId = initialPageId,
                onResolveAction = builderViewModel::resolveRuntimeAction,
                onExitPreview = { navController.popBackStack() },
                profileImageFile = viewModel.resolveProjectIconFile(project?.profileImagePath)
            )
        }

        composable(
            route = BarnamehRoutes.BACKUP_MANAGER,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val backupUiState by backupViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(projectId) {
                backupViewModel.loadProject(projectId)
            }

            BackupManagementScreen(
                uiState = backupUiState,
                onBackClick = { navController.popBackStack() },
                onCreateBackupClick = backupViewModel::createManualBackup,
                onExportToUri = backupViewModel::exportProjectToUri,
                onRunIntegrityCheck = backupViewModel::runIntegrityCheck,
                onRequestCleanupUnused = backupViewModel::requestCleanupUnusedMedia,
                onConfirmCleanupUnused = backupViewModel::confirmCleanupUnusedMedia,
                onDismissCleanupUnused = backupViewModel::dismissCleanupUnusedDialog,
                onRequestCleanupOldBackups = backupViewModel::requestCleanupOldBackups,
                onConfirmCleanupOldBackups = backupViewModel::confirmCleanupOldBackups,
                onDismissCleanupOldBackups = backupViewModel::dismissCleanupOldBackupsDialog,
                onRequestRestore = backupViewModel::requestRestoreBackup,
                onConfirmRestore = backupViewModel::confirmRestoreBackup,
                onDismissRestore = backupViewModel::dismissRestoreDialog,
                onRequestDeleteBackup = backupViewModel::requestDeleteBackup,
                onConfirmDeleteBackup = backupViewModel::confirmDeleteBackup,
                onDismissDeleteBackup = backupViewModel::dismissDeleteBackupDialog
            )
        }

        composable(
            route = BarnamehRoutes.APK_BUILDER,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val buildUiState by buildViewModel.uiState.collectAsStateWithLifecycle()

            LaunchedEffect(projectId) {
                buildViewModel.loadProject(projectId)
            }

            ApkBuilderScreen(
                uiState = buildUiState,
                viewModel = buildViewModel,
                onBackClick = { navController.popBackStack() },
                onShowSnackbar = onShowSnackbar,
                vipState = vipState,
                onOpenVipUpgrade = onOpenWallet,
                walletAccount = walletUiState.account
            )
        }

        composable(
            route = BarnamehRoutes.SPLASH_DESIGNER,
            arguments = listOf(
                navArgument(BarnamehRoutes.ARG_PROJECT_ID) { type = NavType.LongType }
            )
        ) { backStackEntry ->
            val projectId = backStackEntry.arguments?.getLong(BarnamehRoutes.ARG_PROJECT_ID) ?: 0L
            val splashUiState by splashDesignerViewModel.uiState.collectAsStateWithLifecycle()
            val ctx = androidx.compose.ui.platform.LocalContext.current

            LaunchedEffect(projectId) {
                splashDesignerViewModel.loadProject(projectId, forceReload = true)
            }
            LaunchedEffect(splashDesignerViewModel) {
                splashDesignerViewModel.events.collect { event ->
                    when (event) {
                        is SplashDesignerEvent.ShowMessage -> onShowSnackbar(ctx.getString(event.messageRes))
                        SplashDesignerEvent.Saved -> Unit
                    }
                }
            }

            SplashDesignerScreen(
                uiState = splashUiState,
                recentColors = uiState.settings.recentColors,
                favoriteColors = uiState.settings.favoriteColors,
                onRecordRecentColor = viewModel::recordRecentColor,
                onToggleFavoriteColor = viewModel::toggleFavoriteColor,
                resolveFile = splashDesignerViewModel::resolveProjectFile,
                onBackClick = { navController.popBackStack() },
                onUpdateConfig = splashDesignerViewModel::updateConfig,
                onApplyTemplate = splashDesignerViewModel::applyTemplate,
                onReplayClick = splashDesignerViewModel::triggerReplay,
                onPickBackgroundUri = splashDesignerViewModel::importBackgroundImage,
                onRemoveBackgroundImage = splashDesignerViewModel::removeBackgroundImage,
                onPickLogoUri = splashDesignerViewModel::importCustomLogoImage,
                onRemoveLogoImage = splashDesignerViewModel::removeCustomLogoImage,
                onSaveClick = { splashDesignerViewModel.saveSplashConfig() }
            )
        }
    }
}
