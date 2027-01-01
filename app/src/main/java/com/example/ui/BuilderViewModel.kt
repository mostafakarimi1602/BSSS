package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.ActionRepository
import com.example.data.AppContainer
import com.example.data.AutosaveScheduler
import com.example.data.BackupRepository
import com.example.data.BuilderRepository
import com.example.data.DeletePageRequest
import com.example.data.ProjectOperationResult
import com.example.data.ProjectRepository
import com.example.data.RuntimeActionError
import com.example.data.RuntimeActionResolution
import com.example.data.SaveActionRequest
import com.example.data.SaveButtonRequest
import com.example.data.SaveListItemInput
import com.example.data.SaveListRequest
import com.example.data.SavePageRequest
import com.example.models.ActionConfig
import com.example.models.ActionFormState
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.ActionValidationError
import com.example.models.ActionValidator
import com.example.models.BackgroundGradientStyle
import com.example.models.BackupKind
import com.example.models.BackupOperationResult
import com.example.models.ButtonFormState
import com.example.models.ButtonIconKey
import com.example.models.ButtonWidthMode
import com.example.models.CanvasElement
import com.example.models.DeletePageElementStrategy
import com.example.models.ElementAction
import com.example.models.IdentifierValidationError
import com.example.models.IdentifierValidator
import com.example.models.ListFormState
import com.example.models.ListItemDraft
import com.example.models.MediaKind
import com.example.models.MoveDirection
import com.example.models.PageFormState
import com.example.models.PageIconKey
import com.example.models.PendingPageDeletion
import com.example.models.ProjectButton
import com.example.models.ProjectPage
import com.example.models.UnsavedDraftSnapshot
import com.example.storage.ImportedMediaAsset
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectDraftRecoveryStore
import com.example.storage.ProjectMediaStorage
import com.example.storage.UnsupportedMediaFormatException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.File

sealed interface BuilderUiEvent {
    data class SavedAndPop(val messageRes: Int, val name: String) : BuilderUiEvent
    data class DeletedAndPop(val name: String) : BuilderUiEvent
    data class ShowMessage(val messageRes: Int, val arg: String? = null) : BuilderUiEvent
}

class BuilderViewModel(
    private val builderRepository: BuilderRepository,
    private val actionRepository: ActionRepository,
    private val projectRepository: ProjectRepository,
    private val mediaStorage: ProjectMediaStorage,
    private val backupRepository: BackupRepository,
    private val draftRecoveryStore: ProjectDraftRecoveryStore
) : ViewModel() {

    private val _selectedPageIds = MutableStateFlow<Map<Long, Long>>(emptyMap())
    val selectedPageIds: StateFlow<Map<Long, Long>> = _selectedPageIds.asStateFlow()

    private val _pageForm = MutableStateFlow(PageFormState())
    val pageForm: StateFlow<PageFormState> = _pageForm.asStateFlow()

    private val _showPageEditorDialog = MutableStateFlow(false)
    val showPageEditorDialog: StateFlow<Boolean> = _showPageEditorDialog.asStateFlow()

    private val _pendingPageDeletion = MutableStateFlow<PendingPageDeletion?>(null)
    val pendingPageDeletion: StateFlow<PendingPageDeletion?> = _pendingPageDeletion.asStateFlow()

    private val _buttonForm = MutableStateFlow(ButtonFormState())
    val buttonForm: StateFlow<ButtonFormState> = _buttonForm.asStateFlow()

    private val _listForm = MutableStateFlow(ListFormState())
    val listForm: StateFlow<ListFormState> = _listForm.asStateFlow()

    private val _pendingDeleteElement = MutableStateFlow<CanvasElement?>(null)
    val pendingDeleteElement: StateFlow<CanvasElement?> = _pendingDeleteElement.asStateFlow()

    private val _lastBackupEpochMillis = MutableStateFlow<Long?>(null)
    val lastBackupEpochMillis: StateFlow<Long?> = _lastBackupEpochMillis.asStateFlow()

    private val _isBackingUp = MutableStateFlow(false)
    val isBackingUp: StateFlow<Boolean> = _isBackingUp.asStateFlow()

    private val _previewActionResolution = MutableStateFlow<RuntimeActionResolution?>(null)
    val previewActionResolution: StateFlow<RuntimeActionResolution?> = _previewActionResolution.asStateFlow()

    private val _pendingDraftRecovery = MutableStateFlow<UnsavedDraftSnapshot?>(null)
    val pendingDraftRecovery: StateFlow<UnsavedDraftSnapshot?> = _pendingDraftRecovery.asStateFlow()

    private val _events = MutableSharedFlow<BuilderUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BuilderUiEvent> = _events.asSharedFlow()

    private var nextTempItemId: Long = -1L
    private var loadedButtonKey: String? = null
    private var loadedListKey: String? = null
    private var activeBackupProjectId: Long? = null
    private var autoBackupDirty: Boolean = false
    private var draftSaveJob: Job? = null
    private val projectStorageIds = mutableMapOf<Long, String>()

    private val autosaveScheduler = AutosaveScheduler(
        scope = viewModelScope,
        intervalMs = ProjectBackupManager.AUTO_BACKUP_INTERVAL_MS,
        isDirty = { autoBackupDirty },
        onSave = {
            val targetId = activeBackupProjectId ?: return@AutosaveScheduler
            performBackup(targetId, kind = BackupKind.AUTO, notifyUser = false)
        }
    )

    fun observePages(projectId: Long): Flow<List<ProjectPage>> =
        builderRepository.observePagesForProject(projectId)

    fun observeElements(projectId: Long): Flow<List<CanvasElement>> =
        builderRepository.observeCanvasElements(projectId)

    fun observeActions(projectId: Long): Flow<List<ElementAction>> =
        actionRepository.observeActionsForProject(projectId)

    fun cacheProjectStorageId(projectId: Long, storageId: String) {
        if (projectId > 0L && storageId.isNotBlank()) {
            projectStorageIds[projectId] = storageId
        }
    }

    fun resolveMediaFileSync(projectId: Long, relativePath: String?): File? {
        if (relativePath.isNullOrBlank()) return null
        val storageId = projectStorageIds[projectId] ?: return null
        return mediaStorage.resolveSafeMediaFile(storageId, relativePath)
    }

    fun importMedia(
        projectId: Long,
        kind: MediaKind,
        uri: Uri,
        onError: () -> Unit = {},
        onSuccess: (ImportedMediaAsset) -> Unit
    ) {
        viewModelScope.launch {
            ensureStorageIdCached(projectId)
            when (val result = actionRepository.importMediaFromUri(projectId, kind, uri)) {
                is ProjectOperationResult.Success -> {
                    onSuccess(result.data)
                }
                is ProjectOperationResult.Failure -> {
                    onError()
                    val msgRes = if (result.cause is UnsupportedMediaFormatException) {
                        R.string.action_error_media_unsupported
                    } else {
                        R.string.action_error_media_import_failed
                    }
                    _events.emit(BuilderUiEvent.ShowMessage(msgRes))
                }
                else -> {
                    onError()
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.action_error_media_import_failed))
                }
            }
        }
    }

    suspend fun resolveRuntimeAction(action: ElementAction): RuntimeActionResolution =
        actionRepository.resolveRuntimeAction(action)

    fun previewActionDraft(projectId: Long, state: ActionFormState) {
        val config = state.toActionConfigOrNull() ?: return
        val validationError = ActionValidator.validate(config)
        if (validationError != ActionValidationError.NONE) {
            val mapped = when (validationError) {
                ActionValidationError.MEDIA_REQUIRED -> RuntimeActionError.MISSING_MEDIA
                ActionValidationError.MEDIA_PATH_INVALID -> RuntimeActionError.INVALID_MEDIA_PATH
                ActionValidationError.MESSAGE_TITLE_EMPTY,
                ActionValidationError.MESSAGE_BODY_EMPTY -> RuntimeActionError.INVALID_MESSAGE
                ActionValidationError.LIST_REQUIRED -> RuntimeActionError.DESTINATION_LIST_NOT_FOUND
                ActionValidationError.PAGE_REQUIRED -> RuntimeActionError.DESTINATION_PAGE_NOT_FOUND
                ActionValidationError.URL_INVALID -> RuntimeActionError.INVALID_URL
                ActionValidationError.EMAIL_INVALID -> RuntimeActionError.INVALID_EMAIL
                ActionValidationError.NONE -> return
            }
            _previewActionResolution.value = RuntimeActionResolution.Error(mapped)
            return
        }
        viewModelScope.launch {
            val tempAction = ElementAction(
                id = 0L,
                projectId = projectId,
                sourceType = ActionSourceType.BUTTON,
                sourceElementId = 0L,
                actionType = state.actionType ?: return@launch,
                config = config
            )
            val resolved = actionRepository.resolveRuntimeAction(tempAction)
            _previewActionResolution.value = if (resolved is RuntimeActionResolution.NavigateToPage) {
                RuntimeActionResolution.ShowMessageDialog(
                    title = resolved.page.title.ifBlank { resolved.page.name },
                    body = resolved.page.name
                )
            } else {
                resolved
            }
        }
    }

    fun dismissPreviewActionDialog() {
        _previewActionResolution.value = null
    }

    private suspend fun ensureStorageIdCached(projectId: Long) {
        if (projectStorageIds.containsKey(projectId)) return
        projectRepository.getProjectById(projectId)?.let { project ->
            projectStorageIds[projectId] = project.storageId
        }
    }

    fun selectActivePage(projectId: Long, pageId: Long) {
        _selectedPageIds.update { it + (projectId to pageId) }
    }

    fun startAutoBackupMonitor(projectId: Long) {
        val projectChanged = activeBackupProjectId != projectId
        activeBackupProjectId = projectId
        autosaveScheduler.startOrResume()

        if (projectChanged) {
            viewModelScope.launch {
                val jsonTs = builderRepository.getLatestBackupTimestamp(projectId)
                val latestArchiveTs = backupRepository.listBackups(projectId).firstOrNull()?.createdAtEpochMillis
                _lastBackupEpochMillis.value = listOfNotNull(jsonTs, latestArchiveTs).maxOrNull()
                _pendingDraftRecovery.value = draftRecoveryStore.loadDraftForProject(projectId)
            }
        }
    }

    fun onAppForegroundChanged(inForeground: Boolean) {
        if (inForeground) {
            if (activeBackupProjectId != null) {
                autosaveScheduler.startOrResume()
            }
        } else {
            autosaveScheduler.pauseAndFlushIfDirty()
        }
    }

    fun consumeDraftRecovery(onRecovered: (formType: String, pageId: Long, editingElementId: Long?) -> Unit) {
        val snapshot = _pendingDraftRecovery.value ?: return
        _pendingDraftRecovery.value = null
        if (snapshot.formType == ProjectDraftRecoveryStore.FORM_TYPE_BUTTON) {
            val decoded = draftRecoveryStore.decodeButtonDraft(snapshot) ?: return
            loadedButtonKey = "${snapshot.projectId}_${snapshot.targetPageId}_${snapshot.editingElementId ?: "new"}"
            _buttonForm.value = decoded
            onRecovered(snapshot.formType, snapshot.targetPageId, snapshot.editingElementId)
        } else {
            val decoded = draftRecoveryStore.decodeListDraft(snapshot) ?: return
            loadedListKey = "${snapshot.projectId}_${snapshot.targetPageId}_${snapshot.editingElementId ?: "new"}"
            _listForm.value = decoded
            onRecovered(snapshot.formType, snapshot.targetPageId, snapshot.editingElementId)
        }
    }

    fun discardDraftRecovery() {
        val snapshot = _pendingDraftRecovery.value ?: return
        _pendingDraftRecovery.value = null
        viewModelScope.launch {
            draftRecoveryStore.clearDraft(snapshot.projectId)
        }
    }

    private fun scheduleButtonDraftPersist() {
        val snapshot = _buttonForm.value
        if (snapshot.projectId <= 0L) return
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(DRAFT_DEBOUNCE_MS)
            draftRecoveryStore.saveButtonDraft(_buttonForm.value)
        }
    }

    private fun scheduleListDraftPersist() {
        val snapshot = _listForm.value
        if (snapshot.projectId <= 0L) return
        draftSaveJob?.cancel()
        draftSaveJob = viewModelScope.launch {
            delay(DRAFT_DEBOUNCE_MS)
            draftRecoveryStore.saveListDraft(_listForm.value)
        }
    }

    fun triggerManualBackup(projectId: Long) {
        viewModelScope.launch {
            performBackup(projectId, kind = BackupKind.MANUAL, notifyUser = true)
        }
    }

    private suspend fun performBackup(projectId: Long, kind: BackupKind, notifyUser: Boolean) {
        if (_isBackingUp.value) return
        _isBackingUp.value = true
        // Write lightweight rolling JSON snapshot for fast metadata inspection
        builderRepository.createBackupSnapshot(projectId)
        // Write complete portable .bsz backup archive including icons and all media files
        when (val result = backupRepository.createFullBackup(projectId, kind)) {
            is BackupOperationResult.Success -> {
                _lastBackupEpochMillis.value = result.data.createdAtEpochMillis
                autoBackupDirty = false
                if (notifyUser) {
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.snackbar_backup_created))
                }
            }
            else -> {
                if (notifyUser) {
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.backup_error_generic))
                }
            }
        }
        _isBackingUp.value = false
    }

    override fun onCleared() {
        autosaveScheduler.stop()
        draftSaveJob?.cancel()
        super.onCleared()
    }

    // --- Page Management ---
    fun openCreatePageDialog(projectId: Long) {
        _pageForm.value = PageFormState(projectId = projectId)
        _showPageEditorDialog.value = true
    }

    fun openEditPageDialog(page: ProjectPage) {
        _pageForm.value = PageFormState(
            projectId = page.projectId,
            editingPageId = page.id,
            elementId = page.elementId,
            name = page.name,
            title = page.title,
            iconKey = page.iconKey,
            isHomePage = page.isHomePage
        )
        _showPageEditorDialog.value = true
    }

    fun dismissPageEditorDialog() {
        _showPageEditorDialog.value = false
    }

    fun updatePageFormName(value: String) {
        _pageForm.update { it.copy(name = value, nameError = false) }
    }

    fun updatePageFormTitle(value: String) {
        _pageForm.update { it.copy(title = value, titleError = false) }
    }

    fun updatePageFormElementId(value: String) {
        _pageForm.update {
            it.copy(
                elementId = IdentifierValidator.sanitizeInput(value),
                elementIdError = IdentifierValidationError.NONE
            )
        }
    }

    fun updatePageFormIcon(iconKey: PageIconKey) {
        _pageForm.update { it.copy(iconKey = iconKey) }
    }

    fun savePageForm() {
        val state = _pageForm.value
        val nameInvalid = state.name.trim().isEmpty()
        val titleInvalid = state.title.trim().isEmpty()
        val idTrimmed = state.elementId.trim()
        val idError = if (idTrimmed.isNotEmpty() && !IdentifierValidator.isValid(idTrimmed)) {
            IdentifierValidationError.INVALID_FORMAT
        } else {
            IdentifierValidationError.NONE
        }
        if (nameInvalid || titleInvalid || idError != IdentifierValidationError.NONE) {
            _pageForm.update {
                it.copy(
                    nameError = nameInvalid,
                    titleError = titleInvalid,
                    elementIdError = idError
                )
            }
            return
        }

        viewModelScope.launch {
            val result = builderRepository.savePage(
                SavePageRequest(
                    id = state.editingPageId,
                    projectId = state.projectId,
                    name = state.name,
                    title = state.title,
                    iconKey = state.iconKey,
                    elementId = idTrimmed
                )
            )
            when (result) {
                is ProjectOperationResult.Success -> {
                    _showPageEditorDialog.value = false
                    autoBackupDirty = true
                    if (!state.isEditMode) {
                        selectActivePage(state.projectId, result.data.id)
                    }
                    _events.emit(
                        BuilderUiEvent.ShowMessage(R.string.snackbar_page_saved, result.data.name)
                    )
                }
                is ProjectOperationResult.ValidationError -> {
                    val mappedError = if (result.reason.contains("Duplicate", ignoreCase = true)) {
                        IdentifierValidationError.DUPLICATE
                    } else {
                        IdentifierValidationError.INVALID_FORMAT
                    }
                    _pageForm.update { it.copy(elementIdError = mappedError) }
                }
                else -> {
                    _showPageEditorDialog.value = false
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    fun duplicatePage(page: ProjectPage) {
        viewModelScope.launch {
            when (val result = builderRepository.duplicatePage(page.id)) {
                is ProjectOperationResult.Success -> {
                    autoBackupDirty = true
                    selectActivePage(page.projectId, result.data.id)
                    _events.emit(
                        BuilderUiEvent.ShowMessage(R.string.snackbar_page_duplicated, result.data.name)
                    )
                }
                else -> {
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    fun setHomePage(projectId: Long, page: ProjectPage) {
        viewModelScope.launch {
            when (builderRepository.setHomePage(projectId, page.id)) {
                is ProjectOperationResult.Success -> {
                    autoBackupDirty = true
                    _events.emit(
                        BuilderUiEvent.ShowMessage(R.string.snackbar_home_page_updated, page.name)
                    )
                }
                else -> {
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    fun movePage(projectId: Long, pageId: Long, direction: MoveDirection) {
        viewModelScope.launch {
            val result = builderRepository.movePage(projectId, pageId, direction)
            if (result is ProjectOperationResult.Success) {
                autoBackupDirty = true
            }
        }
    }

    fun requestDeletePage(projectId: Long, page: ProjectPage) {
        viewModelScope.launch {
            val allPages = builderRepository.observePagesForProject(projectId).first()
            if (allPages.size <= 1) {
                _events.emit(BuilderUiEvent.ShowMessage(R.string.error_cannot_delete_only_page))
                return@launch
            }
            val otherPages = allPages.filter { it.id != page.id }
            val assignedCount = allPages.firstOrNull { it.id == page.id }?.elementCount
                ?: page.elementCount
            _pendingPageDeletion.value = PendingPageDeletion(
                page = page,
                otherPages = otherPages,
                assignedElementsCount = assignedCount
            )
        }
    }

    fun dismissDeletePageDialog() {
        _pendingPageDeletion.value = null
    }

    fun confirmDeletePage(
        replacementHomePageId: Long?,
        strategy: DeletePageElementStrategy,
        destinationPageId: Long?
    ) {
        val pending = _pendingPageDeletion.value ?: return
        _pendingPageDeletion.value = null

        viewModelScope.launch {
            val result = builderRepository.deletePage(
                DeletePageRequest(
                    pageId = pending.page.id,
                    replacementHomePageId = replacementHomePageId,
                    elementStrategy = strategy,
                    destinationPageId = destinationPageId
                )
            )
            when (result) {
                is ProjectOperationResult.Success -> {
                    autoBackupDirty = true
                    if (_selectedPageIds.value[pending.page.projectId] == pending.page.id) {
                        val fallbackId = replacementHomePageId
                            ?: destinationPageId
                            ?: pending.otherPages.firstOrNull()?.id
                        if (fallbackId != null) {
                            selectActivePage(pending.page.projectId, fallbackId)
                        } else {
                            _selectedPageIds.update { it - pending.page.projectId }
                        }
                    }
                    _events.emit(
                        BuilderUiEvent.ShowMessage(R.string.snackbar_page_deleted, pending.page.name)
                    )
                }
                else -> {
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    // --- Button Form ---
    fun prepareButtonForm(projectId: Long, pageId: Long, buttonId: Long?) {
        val key = "${projectId}_${pageId}_${buttonId ?: "new"}"
        if (loadedButtonKey == key) return
        loadedButtonKey = key

        if (buttonId == null || buttonId <= 0L) {
            if (pageId > 0L) {
                _buttonForm.value = ButtonFormState(projectId = projectId, pageId = pageId)
            } else {
                viewModelScope.launch {
                    val homeId = builderRepository.getHomePage(projectId)?.id ?: 0L
                    _buttonForm.value = ButtonFormState(projectId = projectId, pageId = homeId)
                }
            }
            return
        }

        viewModelScope.launch {
            ensureStorageIdCached(projectId)
            val button = builderRepository.getButtonById(buttonId)
            if (button == null) {
                _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_not_found))
                return@launch
            }
            val existingAction = actionRepository.getActionForSource(
                projectId = button.projectId,
                sourceType = ActionSourceType.BUTTON,
                sourceElementId = button.id
            )
            _buttonForm.value = ButtonFormState(
                projectId = button.projectId,
                pageId = button.pageId,
                editingButtonId = button.id,
                elementId = button.elementId,
                name = button.name,
                displayText = button.displayText,
                backgroundColorHex = button.backgroundColorHex,
                gradientStyle = button.effectiveGradientStyle,
                textColorHex = button.textColorHex,
                textSizeSp = button.textSizeSp,
                widthMode = button.widthMode,
                customWidthDp = if (button.widthMode == ButtonWidthMode.CUSTOM) {
                    button.widthDp
                } else {
                    200
                },
                heightDp = button.heightDp,
                cornerRadiusDp = button.cornerRadiusDp,
                iconKey = button.iconKey,
                customIconKey = button.customIconKey,
                iconColorHex = button.iconColorHex,
                targetPageKey = button.targetPageKey,
                isEnabled = button.isEnabled,
                isPremium = button.isPremium,
                lockedBgColorHex = button.lockedBgColorHex ?: "#455A64",
                lockedTextColorHex = button.lockedTextColorHex ?: "#FFFFFF",
                lockedMessage = button.lockedMessage.orEmpty(),
                action = ActionFormState.fromAction(existingAction)
            )
        }
    }

    fun clearButtonFormCache() {
        val projectId = _buttonForm.value.projectId
        loadedButtonKey = null
        draftSaveJob?.cancel()
        if (projectId > 0L) {
            viewModelScope.launch { draftRecoveryStore.clearDraft(projectId) }
        }
    }

    fun updateButtonElementId(value: String) {
        _buttonForm.update {
            it.copy(
                elementId = IdentifierValidator.sanitizeInput(value),
                elementIdError = IdentifierValidationError.NONE
            )
        }
        scheduleButtonDraftPersist()
    }

    fun updateButtonName(value: String) {
        _buttonForm.update { it.copy(name = value, nameError = false) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonDisplayText(value: String) {
        _buttonForm.update { it.copy(displayText = value, displayTextError = false) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonBackgroundColor(hex: String) {
        _buttonForm.update {
            it.copy(
                backgroundColorHex = hex,
                gradientStyle = BackgroundGradientStyle.solid(hex)
            )
        }
        scheduleButtonDraftPersist()
    }

    fun updateButtonGradientStyle(style: BackgroundGradientStyle) {
        val norm = style.normalized(_buttonForm.value.backgroundColorHex)
        _buttonForm.update {
            it.copy(
                gradientStyle = norm,
                backgroundColorHex = norm.primaryColorHex
            )
        }
        scheduleButtonDraftPersist()
    }

    fun updateButtonTextColor(hex: String) {
        _buttonForm.update { it.copy(textColorHex = hex) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonTextSize(sp: Int) {
        _buttonForm.update {
            it.copy(
                textSizeSp = sp.coerceIn(
                    ProjectButton.MIN_TEXT_SIZE_SP,
                    ProjectButton.MAX_TEXT_SIZE_SP
                )
            )
        }
    }

    fun updateButtonWidthMode(mode: ButtonWidthMode) {
        _buttonForm.update { it.copy(widthMode = mode) }
    }

    fun updateButtonCustomWidth(dp: Int) {
        _buttonForm.update {
            it.copy(
                customWidthDp = dp.coerceIn(
                    ProjectButton.MIN_CUSTOM_WIDTH_DP,
                    ProjectButton.MAX_CUSTOM_WIDTH_DP
                )
            )
        }
    }

    fun updateButtonHeight(dp: Int) {
        _buttonForm.update {
            it.copy(
                heightDp = dp.coerceIn(
                    ProjectButton.MIN_HEIGHT_DP,
                    ProjectButton.MAX_HEIGHT_DP
                )
            )
        }
    }

    fun updateButtonCornerRadius(dp: Int) {
        _buttonForm.update {
            it.copy(
                cornerRadiusDp = dp.coerceIn(
                    ProjectButton.MIN_CORNER_RADIUS_DP,
                    ProjectButton.MAX_CORNER_RADIUS_DP
                )
            )
        }
    }

    fun updateButtonIcon(iconKey: ButtonIconKey) {
        _buttonForm.update {
            it.copy(
                iconKey = iconKey,
                customIconKey = iconKey.key.takeIf { k -> k != "none" }
            )
        }
        scheduleButtonDraftPersist()
    }

    fun updateButtonCustomIcon(customIconKey: String?, iconColorHex: String?) {
        _buttonForm.update {
            it.copy(
                customIconKey = customIconKey?.takeIf { k -> k.isNotBlank() && k != "none" },
                iconKey = ButtonIconKey.fromKey(customIconKey),
                iconColorHex = iconColorHex
            )
        }
        scheduleButtonDraftPersist()
    }

    fun updateButtonPremium(isPremium: Boolean) {
        _buttonForm.update { it.copy(isPremium = isPremium) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonLockedBgColor(hex: String) {
        _buttonForm.update { it.copy(lockedBgColorHex = hex) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonLockedTextColor(hex: String) {
        _buttonForm.update { it.copy(lockedTextColorHex = hex) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonLockedMessage(message: String) {
        _buttonForm.update { it.copy(lockedMessage = message) }
        scheduleButtonDraftPersist()
    }

    fun updateButtonTargetPageKey(targetPageKey: String?) {
        _buttonForm.update { it.copy(targetPageKey = targetPageKey) }
    }

    fun updateButtonEnabled(enabled: Boolean) {
        _buttonForm.update { it.copy(isEnabled = enabled) }
    }

    fun updateButtonAction(actionState: ActionFormState) {
        _buttonForm.update {
            it.copy(
                action = actionState,
                targetPageKey = if (actionState.actionType == ActionType.OPEN_PAGE) {
                    actionState.targetPageKey
                } else {
                    null
                }
            )
        }
        scheduleButtonDraftPersist()
    }

    fun saveButtonForm() {
        val state = _buttonForm.value
        if (state.isSaving) return

        val nameInvalid = state.name.trim().isEmpty()
        val textInvalid = state.displayText.trim().isEmpty()
        val idTrimmed = state.elementId.trim()
        val idError = if (idTrimmed.isNotEmpty() && !IdentifierValidator.isValid(idTrimmed)) {
            IdentifierValidationError.INVALID_FORMAT
        } else {
            IdentifierValidationError.NONE
        }
        val actionConfig = state.action.toActionConfigOrNull()
        val actionError = if (actionConfig != null) {
            ActionValidator.validate(actionConfig)
        } else {
            ActionValidationError.NONE
        }
        if (nameInvalid || textInvalid || idError != IdentifierValidationError.NONE || actionError != ActionValidationError.NONE) {
            _buttonForm.update {
                it.copy(
                    nameError = nameInvalid,
                    displayTextError = textInvalid,
                    elementIdError = idError,
                    action = it.action.copy(validationError = actionError)
                )
            }
            return
        }

        viewModelScope.launch {
            val resolvedPageId = if (state.pageId > 0L) {
                state.pageId
            } else {
                builderRepository.getHomePage(state.projectId)?.id ?: 0L
            }
            val syncedTargetPageKey = (actionConfig as? ActionConfig.OpenPage)?.targetPageKey
            _buttonForm.update { it.copy(isSaving = true) }
            val normalizedGradient = state.gradientStyle.normalized(state.backgroundColorHex)
            val result = builderRepository.saveButton(
                SaveButtonRequest(
                    id = state.editingButtonId,
                    projectId = state.projectId,
                    pageId = resolvedPageId,
                    name = state.name,
                    displayText = state.displayText,
                    backgroundColorHex = normalizedGradient.primaryColorHex,
                    textColorHex = state.textColorHex,
                    textSizeSp = state.textSizeSp,
                    widthDp = state.resolvedWidthDp,
                    heightDp = state.heightDp,
                    cornerRadiusDp = state.cornerRadiusDp,
                    iconKey = state.iconKey,
                    targetPageKey = syncedTargetPageKey,
                    isEnabled = state.isEnabled,
                    elementId = idTrimmed,
                    gradientStyle = normalizedGradient,
                    customIconKey = state.customIconKey,
                    iconColorHex = state.iconColorHex,
                    isPremium = state.isPremium,
                    lockedBgColorHex = state.lockedBgColorHex.takeIf { it.isNotBlank() },
                    lockedTextColorHex = state.lockedTextColorHex.takeIf { it.isNotBlank() },
                    lockedMessage = state.lockedMessage.takeIf { it.isNotBlank() }
                )
            )
            when (result) {
                is ProjectOperationResult.Success -> {
                    val savedButton = result.data
                    val actionResult = if (actionConfig != null) {
                        actionRepository.saveAction(
                            SaveActionRequest(
                                projectId = savedButton.projectId,
                                sourceType = ActionSourceType.BUTTON,
                                sourceElementId = savedButton.id,
                                config = actionConfig
                            )
                        )
                    } else {
                        actionRepository.deleteActionForSource(
                            projectId = savedButton.projectId,
                            sourceType = ActionSourceType.BUTTON,
                            sourceElementId = savedButton.id
                        )
                    }
                    if (actionResult is ProjectOperationResult.ValidationError ||
                        actionResult is ProjectOperationResult.Failure
                    ) {
                        _buttonForm.update { it.copy(isSaving = false) }
                        _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                        return@launch
                    }

                    autoBackupDirty = true
                    loadedButtonKey = null
                    draftSaveJob?.cancel()
                    draftRecoveryStore.clearDraft(savedButton.projectId)
                    _pendingDraftRecovery.value = null
                    _buttonForm.update { it.copy(isSaving = false) }
                    _events.emit(
                        BuilderUiEvent.SavedAndPop(
                            messageRes = R.string.snackbar_button_saved,
                            name = savedButton.name
                        )
                    )
                }
                is ProjectOperationResult.ValidationError -> {
                    val mapped = if (result.reason.contains("Duplicate", ignoreCase = true)) {
                        IdentifierValidationError.DUPLICATE
                    } else {
                        IdentifierValidationError.INVALID_FORMAT
                    }
                    _buttonForm.update { it.copy(isSaving = false, elementIdError = mapped) }
                }
                else -> {
                    _buttonForm.update { it.copy(isSaving = false) }
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    // --- List Form ---
    fun prepareListForm(projectId: Long, pageId: Long, listId: Long?) {
        val key = "${projectId}_${pageId}_${listId ?: "new"}"
        if (loadedListKey == key) return
        loadedListKey = key

        if (listId == null || listId <= 0L) {
            if (pageId > 0L) {
                _listForm.value = ListFormState(projectId = projectId, pageId = pageId)
            } else {
                viewModelScope.launch {
                    val homeId = builderRepository.getHomePage(projectId)?.id ?: 0L
                    _listForm.value = ListFormState(projectId = projectId, pageId = homeId)
                }
            }
            return
        }

        viewModelScope.launch {
            ensureStorageIdCached(projectId)
            val list = builderRepository.getListById(listId)
            if (list == null) {
                _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_not_found))
                return@launch
            }
            val itemActions = actionRepository.getActionsForProject(list.projectId)
                .filter { it.sourceType == ActionSourceType.LIST_ITEM }
                .associateBy { it.sourceElementId }

            _listForm.value = ListFormState(
                projectId = list.projectId,
                pageId = list.pageId,
                editingListId = list.id,
                elementId = list.elementId,
                name = list.name,
                title = list.title,
                backgroundColorHex = list.backgroundColorHex,
                gradientStyle = list.effectiveGradientStyle,
                textColorHex = list.textColorHex,
                textSizeSp = list.textSizeSp,
                itemSpacingDp = list.itemSpacingDp,
                isEnabled = list.isEnabled,
                isPremium = list.isPremium,
                lockedBgColorHex = list.lockedBgColorHex ?: "#ECEFF1",
                lockedTextColorHex = list.lockedTextColorHex ?: "#37474F",
                lockedMessage = list.lockedMessage.orEmpty(),
                items = list.items.map { item ->
                    ListItemDraft(
                        tempId = nextTempItemId--,
                        persistedId = item.id,
                        elementId = item.elementId,
                        title = item.title,
                        subtitle = item.subtitle,
                        action = ActionFormState.fromAction(itemActions[item.id])
                    )
                }
            )
        }
    }

    fun clearListFormCache() {
        val projectId = _listForm.value.projectId
        loadedListKey = null
        draftSaveJob?.cancel()
        if (projectId > 0L) {
            viewModelScope.launch { draftRecoveryStore.clearDraft(projectId) }
        }
    }

    fun updateListElementId(value: String) {
        _listForm.update {
            it.copy(
                elementId = IdentifierValidator.sanitizeInput(value),
                elementIdError = IdentifierValidationError.NONE
            )
        }
        scheduleListDraftPersist()
    }

    fun updateListName(value: String) {
        _listForm.update { it.copy(name = value, nameError = false) }
        scheduleListDraftPersist()
    }

    fun updateListTitle(value: String) {
        _listForm.update { it.copy(title = value, titleError = false) }
        scheduleListDraftPersist()
    }

    fun updateListBackgroundColor(hex: String) {
        _listForm.update {
            it.copy(
                backgroundColorHex = hex,
                gradientStyle = BackgroundGradientStyle.solid(hex, "#FFFFFF")
            )
        }
        scheduleListDraftPersist()
    }

    fun updateListGradientStyle(style: BackgroundGradientStyle) {
        val norm = style.normalized(_listForm.value.backgroundColorHex)
        _listForm.update {
            it.copy(
                gradientStyle = norm,
                backgroundColorHex = norm.primaryColorHex
            )
        }
        scheduleListDraftPersist()
    }

    fun updateListTextColor(hex: String) {
        _listForm.update { it.copy(textColorHex = hex) }
        scheduleListDraftPersist()
    }

    fun updateListTextSize(sp: Int) {
        _listForm.update { it.copy(textSizeSp = sp.coerceIn(11, 26)) }
    }

    fun updateListItemSpacing(dp: Int) {
        _listForm.update { it.copy(itemSpacingDp = dp.coerceIn(0, 24)) }
    }

    fun updateListEnabled(enabled: Boolean) {
        _listForm.update { it.copy(isEnabled = enabled) }
    }

    fun updateListPremium(isPremium: Boolean) {
        _listForm.update { it.copy(isPremium = isPremium) }
        scheduleListDraftPersist()
    }

    fun updateListLockedBgColor(hex: String) {
        _listForm.update { it.copy(lockedBgColorHex = hex) }
        scheduleListDraftPersist()
    }

    fun updateListLockedTextColor(hex: String) {
        _listForm.update { it.copy(lockedTextColorHex = hex) }
        scheduleListDraftPersist()
    }

    fun updateListLockedMessage(message: String) {
        _listForm.update { it.copy(lockedMessage = message) }
        scheduleListDraftPersist()
    }

    fun addListItemDraft(
        title: String,
        subtitle: String,
        action: ActionFormState = ActionFormState(),
        elementId: String = ""
    ) {
        val draft = ListItemDraft(
            tempId = nextTempItemId--,
            elementId = elementId.trim(),
            title = title.trim(),
            subtitle = subtitle.trim(),
            action = action
        )
        _listForm.update { it.copy(items = it.items + draft) }
        scheduleListDraftPersist()
    }

    fun updateListItemDraft(
        tempId: Long,
        title: String,
        subtitle: String,
        action: ActionFormState = ActionFormState(),
        elementId: String? = null
    ) {
        _listForm.update { state ->
            state.copy(
                items = state.items.map { item ->
                    if (item.tempId == tempId) {
                        item.copy(
                            title = title.trim(),
                            subtitle = subtitle.trim(),
                            elementId = elementId?.trim() ?: item.elementId,
                            action = action
                        )
                    } else {
                        item
                    }
                }
            )
        }
        scheduleListDraftPersist()
    }

    fun moveListItemDraft(tempId: Long, direction: MoveDirection) {
        _listForm.update { state ->
            val mutable = state.items.toMutableList()
            val index = mutable.indexOfFirst { it.tempId == tempId }
            if (index == -1) return@update state
            val target = when (direction) {
                MoveDirection.UP -> index - 1
                MoveDirection.DOWN -> index + 1
            }
            if (target !in mutable.indices) return@update state
            val moved = mutable.removeAt(index)
            mutable.add(target, moved)
            state.copy(items = mutable)
        }
        scheduleListDraftPersist()
    }

    fun removeListItemDraft(tempId: Long) {
        _listForm.update { state ->
            state.copy(items = state.items.filterNot { it.tempId == tempId })
        }
        scheduleListDraftPersist()
    }

    fun saveListForm() {
        val state = _listForm.value
        if (state.isSaving) return

        val nameInvalid = state.name.trim().isEmpty()
        val titleInvalid = state.title.trim().isEmpty()
        val idTrimmed = state.elementId.trim()
        val idError = if (idTrimmed.isNotEmpty() && !IdentifierValidator.isValid(idTrimmed)) {
            IdentifierValidationError.INVALID_FORMAT
        } else {
            IdentifierValidationError.NONE
        }
        if (nameInvalid || titleInvalid || idError != IdentifierValidationError.NONE) {
            _listForm.update {
                it.copy(
                    nameError = nameInvalid,
                    titleError = titleInvalid,
                    elementIdError = idError
                )
            }
            return
        }

        viewModelScope.launch {
            val resolvedPageId = if (state.pageId > 0L) {
                state.pageId
            } else {
                builderRepository.getHomePage(state.projectId)?.id ?: 0L
            }
            _listForm.update { it.copy(isSaving = true) }
            val normalizedGradient = state.gradientStyle.normalized(state.backgroundColorHex)
            val result = builderRepository.saveList(
                SaveListRequest(
                    id = state.editingListId,
                    projectId = state.projectId,
                    pageId = resolvedPageId,
                    name = state.name,
                    title = state.title,
                    backgroundColorHex = normalizedGradient.primaryColorHex,
                    textColorHex = state.textColorHex,
                    textSizeSp = state.textSizeSp,
                    itemSpacingDp = state.itemSpacingDp,
                    isEnabled = state.isEnabled,
                    elementId = idTrimmed,
                    gradientStyle = normalizedGradient,
                    isPremium = state.isPremium,
                    lockedBgColorHex = state.lockedBgColorHex.takeIf { it.isNotBlank() },
                    lockedTextColorHex = state.lockedTextColorHex.takeIf { it.isNotBlank() },
                    lockedMessage = state.lockedMessage.takeIf { it.isNotBlank() },
                    items = state.items.map {
                        SaveListItemInput(
                            persistedId = it.persistedId,
                            elementId = it.elementId,
                            title = it.title,
                            subtitle = it.subtitle,
                            actionConfig = it.action.toActionConfigOrNull(),
                            hasExplicitAction = true
                        )
                    }
                )
            )
            when (result) {
                is ProjectOperationResult.Success -> {
                    autoBackupDirty = true
                    loadedListKey = null
                    draftSaveJob?.cancel()
                    draftRecoveryStore.clearDraft(result.data.projectId)
                    _pendingDraftRecovery.value = null
                    _listForm.update { it.copy(isSaving = false) }
                    _events.emit(
                        BuilderUiEvent.SavedAndPop(
                            messageRes = R.string.snackbar_list_saved,
                            name = result.data.name
                        )
                    )
                }
                is ProjectOperationResult.ValidationError -> {
                    val mapped = if (result.reason.contains("Duplicate", ignoreCase = true)) {
                        IdentifierValidationError.DUPLICATE
                    } else {
                        IdentifierValidationError.INVALID_FORMAT
                    }
                    _listForm.update { it.copy(isSaving = false, elementIdError = mapped) }
                }
                else -> {
                    _listForm.update { it.copy(isSaving = false) }
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    // --- Element Management ---
    fun moveElement(pageId: Long, elementKey: String, direction: MoveDirection) {
        viewModelScope.launch {
            val result = builderRepository.moveElement(pageId, elementKey, direction)
            if (result is ProjectOperationResult.Success) {
                autoBackupDirty = true
            }
        }
    }

    fun moveElementToPage(elementKey: String, targetPageId: Long, targetPageName: String) {
        viewModelScope.launch {
            when (builderRepository.moveElementToPage(elementKey, targetPageId)) {
                is ProjectOperationResult.Success -> {
                    autoBackupDirty = true
                    _events.emit(
                        BuilderUiEvent.ShowMessage(
                            R.string.snackbar_element_moved_page,
                            targetPageName
                        )
                    )
                }
                else -> {
                    _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
            }
        }
    }

    fun duplicateElement(element: CanvasElement) {
        viewModelScope.launch {
            val result = when (element) {
                is CanvasElement.ButtonElement ->
                    builderRepository.duplicateButton(element.button.id).let { res ->
                        if (res is ProjectOperationResult.Success) res.data.name else null
                    }
                is CanvasElement.ListElement ->
                    builderRepository.duplicateList(element.list.id).let { res ->
                        if (res is ProjectOperationResult.Success) res.data.name else null
                    }
            }
            if (result != null) {
                autoBackupDirty = true
                _events.emit(
                    BuilderUiEvent.ShowMessage(R.string.snackbar_element_duplicated, result)
                )
            }
        }
    }

    fun toggleElementEnabled(element: CanvasElement, enabled: Boolean) {
        viewModelScope.launch {
            val result = when (element) {
                is CanvasElement.ButtonElement ->
                    builderRepository.toggleButtonEnabled(element.button.id, enabled)
                is CanvasElement.ListElement ->
                    builderRepository.toggleListEnabled(element.list.id, enabled)
            }
            if (result is ProjectOperationResult.Success) {
                autoBackupDirty = true
            }
        }
    }

    fun requestDeleteElement(element: CanvasElement) {
        _pendingDeleteElement.value = element
    }

    fun dismissDeleteElementDialog() {
        _pendingDeleteElement.value = null
    }

    fun confirmDeleteElement(popAfterDelete: Boolean = false) {
        val target = _pendingDeleteElement.value ?: return
        _pendingDeleteElement.value = null

        viewModelScope.launch {
            val elementName = when (target) {
                is CanvasElement.ButtonElement -> target.button.name
                is CanvasElement.ListElement -> target.list.name
            }
            val result = when (target) {
                is CanvasElement.ButtonElement -> builderRepository.deleteButton(target.button.id)
                is CanvasElement.ListElement -> builderRepository.deleteList(target.list.id)
            }
            if (result is ProjectOperationResult.Success) {
                autoBackupDirty = true
                if (popAfterDelete) {
                    loadedButtonKey = null
                    loadedListKey = null
                    _events.emit(BuilderUiEvent.DeletedAndPop(elementName))
                } else {
                    _events.emit(
                        BuilderUiEvent.ShowMessage(R.string.snackbar_element_deleted, elementName)
                    )
                }
            } else {
                _events.emit(BuilderUiEvent.ShowMessage(R.string.error_project_save_failed))
            }
        }
    }
    companion object {
        private const val DRAFT_DEBOUNCE_MS = 800L
    }
}

class BuilderViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BuilderViewModel::class.java)) {
            return BuilderViewModel(
                builderRepository = appContainer.builderRepository,
                actionRepository = appContainer.actionRepository,
                projectRepository = appContainer.projectRepository,
                mediaStorage = appContainer.mediaStorage,
                backupRepository = appContainer.backupRepository,
                draftRecoveryStore = appContainer.draftRecoveryStore
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
