package com.example.ui

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppContainer
import com.example.data.CreateProjectRequest
import com.example.data.ProjectOperationResult
import com.example.data.ProjectRepository
import com.example.data.ProjectValidator
import com.example.data.UpdateProjectRequest
import com.example.models.AppNameValidationError
import com.example.models.AppProject
import com.example.models.AppThemeMode
import com.example.models.IconCropParams
import com.example.models.PackageNameValidationError
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectFormState
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.settings.AppSettingsState
import com.example.settings.SettingsStore
import com.example.image.AutomaticImageConverter
import com.example.image.ImageOperationResult
import com.example.image.ImageProcessingRepository
import com.example.image.ImageProcessingTarget
import com.example.image.PendingImageSelection
import com.example.image.TRANSPARENT_BG_HEX
import com.example.storage.ProjectFileStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

@Immutable
sealed interface ProjectsUiState {
    data object Loading : ProjectsUiState
    data class Ready(val projects: List<AppProject>) : ProjectsUiState
}

@Immutable
data class BarnamehUiState(
    val projectsState: ProjectsUiState = ProjectsUiState.Loading,
    val searchQuery: String = "",
    val settings: AppSettingsState = AppSettingsState(),
    val filteredProjects: List<AppProject> = emptyList(),
    val totalProjectsCount: Int = 0
)

sealed interface BarnamehUiEvent {
    data class ProjectCreated(val project: AppProject) : BarnamehUiEvent
    data class ProjectUpdated(val project: AppProject) : BarnamehUiEvent
    data class ProjectDeleted(val projectName: String) : BarnamehUiEvent
    data class ShowMessage(val messageRes: Int, val arg: String? = null) : BarnamehUiEvent
}

class BarnamehViewModel(
    private val projectRepository: ProjectRepository,
    private val fileStorage: ProjectFileStorage,
    private val settingsStore: SettingsStore,
    private val imageProcessingRepository: ImageProcessingRepository = ImageProcessingRepository(fileStorage)
) : ViewModel() {

    private val _searchQuery = MutableStateFlow("")
    private val _formState = MutableStateFlow(ProjectFormState())
    val formState: StateFlow<ProjectFormState> = _formState.asStateFlow()

    private val _cropEditorFile = MutableStateFlow<File?>(null)
    val cropEditorFile: StateFlow<File?> = _cropEditorFile.asStateFlow()

    private val _profileCropEditorFile = MutableStateFlow<File?>(null)
    val profileCropEditorFile: StateFlow<File?> = _profileCropEditorFile.asStateFlow()

    private val _directProfileCropEditorFile = MutableStateFlow<Pair<Long, File>?>(null)
    val directProfileCropEditorFile: StateFlow<Pair<Long, File>?> = _directProfileCropEditorFile.asStateFlow()

    private val _pendingImageSelection = MutableStateFlow<PendingImageSelection?>(null)
    val pendingImageSelection: StateFlow<PendingImageSelection?> = _pendingImageSelection.asStateFlow()

    private val _imageProcessingStatusRes = MutableStateFlow<Int?>(null)
    val imageProcessingStatusRes: StateFlow<Int?> = _imageProcessingStatusRes.asStateFlow()

    private val _pendingDeleteProject = MutableStateFlow<AppProject?>(null)
    val pendingDeleteProject: StateFlow<AppProject?> = _pendingDeleteProject.asStateFlow()

    private val _events = MutableSharedFlow<BarnamehUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BarnamehUiEvent> = _events.asSharedFlow()

    private var iconChangedDuringEdit: Boolean = false
    private var profileChangedDuringEdit: Boolean = false
    private var lastLoadedEditProjectId: Long? = null
    private var pendingStagedProfileTempFile: File? = null
    private var activeIconJob: Job? = null
    private var activeProfileJob: Job? = null
    private var activeDirectProfileJob: Job? = null

    val uiState: StateFlow<BarnamehUiState> = combine(
        projectRepository.observeProjects(),
        _searchQuery,
        settingsStore.settingsFlow
    ) { projects, query, settings ->
        val normalizedQuery = query.trim().lowercase()
        val filtered = if (normalizedQuery.isEmpty()) {
            projects
        } else {
            projects.filter { project ->
                project.name.lowercase().contains(normalizedQuery) ||
                    project.packageName.lowercase().contains(normalizedQuery)
            }
        }
        BarnamehUiState(
            projectsState = ProjectsUiState.Ready(projects),
            searchQuery = query,
            settings = settings,
            filteredProjects = filtered,
            totalProjectsCount = projects.size
        )
    }.stateIn(
        scope = viewModelScope,
        started = SharingStarted.WhileSubscribed(5_000),
        initialValue = BarnamehUiState()
    )

    fun observeProject(projectId: Long): Flow<AppProject?> =
        projectRepository.observeProjectById(projectId)

    fun resolveProjectIconFile(relativePath: String?): File? =
        fileStorage.resolveProjectFile(relativePath)

    fun hasVerifiedProjectAssets(project: AppProject): Boolean =
        fileStorage.getGeneratedAssetSummary(project)

    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun clearSearchQuery() {
        _searchQuery.value = ""
    }

    fun updateThemeMode(mode: AppThemeMode) {
        viewModelScope.launch {
            settingsStore.updateThemeMode(mode)
        }
    }

    fun recordRecentColor(hex: String) {
        viewModelScope.launch {
            settingsStore.recordRecentColor(hex)
        }
    }

    fun toggleFavoriteColor(hex: String) {
        viewModelScope.launch {
            settingsStore.toggleFavoriteColor(hex)
        }
    }

    fun prepareNewProjectForm() {
        cleanupCurrentStagingFiles()
        iconChangedDuringEdit = false
        profileChangedDuringEdit = false
        lastLoadedEditProjectId = null
        _cropEditorFile.value = null
        _profileCropEditorFile.value = null
        _formState.value = ProjectFormState()
    }

    fun prepareEditProjectForm(projectId: Long) {
        if (lastLoadedEditProjectId == projectId && _formState.value.editingProjectId == projectId) {
            return
        }
        viewModelScope.launch {
            val project = projectRepository.getProjectById(projectId)
            if (project == null) {
                _events.emit(BarnamehUiEvent.ShowMessage(R.string.error_project_not_found))
                return@launch
            }
            cleanupCurrentStagingFiles()
            iconChangedDuringEdit = false
            profileChangedDuringEdit = false
            lastLoadedEditProjectId = projectId
            _cropEditorFile.value = null
            _profileCropEditorFile.value = null
            _formState.value = ProjectFormState(
                editingProjectId = project.id,
                appName = project.name,
                packageName = project.packageName,
                selectedIconKey = project.iconKey,
                iconType = project.iconType,
                adaptiveBgHex = project.adaptiveBgHex,
                existingIconPath = project.iconFilePath,
                existingOriginalIconPath = project.originalIconPath,
                existingIconVersion = project.iconVersion,
                stagedCropParams = IconCropParams(backgroundColorHex = project.adaptiveBgHex),
                existingProfileImagePath = project.profileImagePath,
                existingProfileOriginalPath = project.profileImageOriginalPath
            )
        }
    }

    fun clearFormOnExit() {
        cancelActiveImageOperation()
        cleanupCurrentStagingFiles()
        _cropEditorFile.value = null
        _profileCropEditorFile.value = null
        _pendingImageSelection.value = null
        iconChangedDuringEdit = false
        profileChangedDuringEdit = false
        lastLoadedEditProjectId = null
    }

    fun updateFormAppName(name: String) {
        _formState.update { current ->
            current.copy(
                appName = name,
                appNameError = AppNameValidationError.NONE,
                formErrorMessageRes = null
            )
        }
    }

    fun updateFormPackageName(rawPackage: String) {
        val sanitized = ProjectValidator.sanitizePackageInput(rawPackage)
        _formState.update { current ->
            current.copy(
                packageName = sanitized,
                packageNameError = PackageNameValidationError.NONE,
                formErrorMessageRes = null
            )
        }
    }

    fun selectPresetIcon(iconKey: ProjectIconKey) {
        val colorHex = presetDefaultColorHex(iconKey)
        _formState.update { current ->
            current.copy(
                selectedIconKey = iconKey,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = colorHex,
                formErrorMessageRes = null
            )
        }
        iconChangedDuringEdit = true
    }

    fun cancelActiveImageOperation() {
        activeIconJob?.cancel()
        activeProfileJob?.cancel()
        activeDirectProfileJob?.cancel()
        activeIconJob = null
        activeProfileJob = null
        activeDirectProfileJob = null
        _imageProcessingStatusRes.value = null
        _formState.update { it.copy(isProcessingIcon = false, isProcessingProfileImage = false) }
    }

    fun selectAutoImageMode() {
        val pending = _pendingImageSelection.value ?: return
        _pendingImageSelection.value = pending.copy(
            showModeChoice = false,
            showAutoPreview = true,
            showManualEditor = false
        )
    }

    fun selectManualImageMode(overrideBackgroundHex: String? = null) {
        val pending = _pendingImageSelection.value ?: return
        val bgHex = overrideBackgroundHex ?: pending.autoBackgroundHex
        _pendingImageSelection.value = null

        when (pending.target) {
            ImageProcessingTarget.LAUNCHER_ICON -> {
                val isTransparent = bgHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)
                _formState.update { current ->
                    current.copy(
                        adaptiveBgHex = if (isTransparent) current.adaptiveBgHex else bgHex,
                        stagedCropParams = current.stagedCropParams.copy(
                            backgroundColorHex = if (isTransparent) current.adaptiveBgHex else bgHex,
                            preserveTransparency = isTransparent
                        )
                    )
                }
                _cropEditorFile.value = pending.stagingOriginalFile
            }
            ImageProcessingTarget.PROFILE_IMAGE -> {
                if (pending.projectId != null) {
                    _directProfileCropEditorFile.value = pending.projectId to pending.stagingOriginalFile
                } else {
                    pendingStagedProfileTempFile = pending.stagingOriginalFile
                    _formState.update { current ->
                        current.copy(
                            stagedProfileCropParams = current.stagedProfileCropParams.copy(
                                backgroundColorHex = bgHex
                            )
                        )
                    }
                    _profileCropEditorFile.value = pending.stagingOriginalFile
                }
            }
        }
    }

    fun dismissPendingImageSelection() {
        val pending = _pendingImageSelection.value ?: return
        _pendingImageSelection.value = null
        if (pending.isTemporaryOriginal &&
            pending.stagingOriginalFile.absolutePath != _formState.value.stagedOriginalPath &&
            pending.stagingOriginalFile.absolutePath != _formState.value.stagedProfileOriginalPath
        ) {
            imageProcessingRepository.cleanupTempFile(pending.stagingOriginalFile)
        }
    }

    fun confirmAutoImageConversion(backgroundHex: String) {
        val pending = _pendingImageSelection.value ?: return
        _pendingImageSelection.value = null
        val isTransparent = backgroundHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)

        when (pending.target) {
            ImageProcessingTarget.LAUNCHER_ICON -> {
                val cropParams = IconCropParams(
                    zoom = 1f,
                    offsetXFraction = 0f,
                    offsetYFraction = 0f,
                    backgroundColorHex = if (isTransparent) _formState.value.adaptiveBgHex else backgroundHex,
                    rotationDegrees = 0,
                    autoFit = true,
                    preserveTransparency = isTransparent
                )
                applyIconSelection(
                    originalFile = pending.stagingOriginalFile,
                    cropParams = cropParams,
                    isTempOriginal = pending.isTemporaryOriginal
                )
            }
            ImageProcessingTarget.PROFILE_IMAGE -> {
                val cropParams = ProfileImageCropParams(
                    zoom = 1f,
                    offsetXFraction = 0f,
                    offsetYFraction = 0f,
                    rotationDegrees = 0,
                    autoFit = true,
                    backgroundColorHex = backgroundHex
                )
                if (pending.projectId != null) {
                    applyDirectProfileSelection(
                        projectId = pending.projectId,
                        sourceFile = pending.stagingOriginalFile,
                        isTemp = pending.isTemporaryOriginal,
                        cropParams = cropParams
                    )
                } else {
                    applyFormProfileSelection(
                        originalFile = pending.stagingOriginalFile,
                        cropParams = cropParams
                    )
                }
            }
        }
    }

    fun importGalleryIcon(context: Context, uri: Uri) {
        if (_formState.value.isProcessingIcon || activeIconJob?.isActive == true) return
        activeIconJob = viewModelScope.launch {
            _formState.update { it.copy(isProcessingIcon = true, formErrorMessageRes = null) }
            _imageProcessingStatusRes.value = R.string.image_status_reading
            try {
                when (
                    val result = imageProcessingRepository.importImageFromUri(
                        context = context.applicationContext,
                        sourceUri = uri,
                        stagingPrefix = "orig"
                    )
                ) {
                    is ImageOperationResult.Success -> {
                        val imported = result.data
                        val initialBg = if (imported.info.hasAlpha) {
                            TRANSPARENT_BG_HEX
                        } else {
                            AutomaticImageConverter.DEFAULT_NEUTRAL_BG_HEX
                        }
                        _imageProcessingStatusRes.value = null
                        _formState.update { it.copy(isProcessingIcon = false, formErrorMessageRes = null) }
                        _pendingImageSelection.value = PendingImageSelection(
                            target = ImageProcessingTarget.LAUNCHER_ICON,
                            stagingOriginalFile = imported.stagingFile,
                            isTemporaryOriginal = true,
                            info = imported.info,
                            showModeChoice = true,
                            autoBackgroundHex = initialBg
                        )
                    }
                    is ImageOperationResult.Failure -> {
                        _imageProcessingStatusRes.value = null
                        _formState.update {
                            it.copy(
                                isProcessingIcon = false,
                                formErrorMessageRes = result.error.messageRes
                            )
                        }
                        _events.emit(BarnamehUiEvent.ShowMessage(result.error.messageRes))
                    }
                }
            } catch (_: CancellationException) {
                _imageProcessingStatusRes.value = null
                _formState.update { it.copy(isProcessingIcon = false) }
            } finally {
                activeIconJob = null
            }
        }
    }

    fun openCropEditorForCurrentIcon() {
        val state = _formState.value
        val sourceFile = when {
            !state.stagedOriginalPath.isNullOrBlank() -> File(state.stagedOriginalPath)
            else -> fileStorage.resolveProjectFile(state.existingOriginalIconPath)
        }
        if (sourceFile != null && sourceFile.exists()) {
            _cropEditorFile.value = sourceFile
        }
    }

    fun dismissCropEditor() {
        val currentFile = _cropEditorFile.value
        _cropEditorFile.value = null
        if (currentFile != null &&
            currentFile.name.startsWith("orig_") &&
            currentFile.absolutePath != _formState.value.stagedOriginalPath
        ) {
            imageProcessingRepository.cleanupTempFile(currentFile)
        }
    }

    fun confirmIconCrop(cropParams: IconCropParams) {
        val originalFile = _cropEditorFile.value ?: return
        _cropEditorFile.value = null
        applyIconSelection(
            originalFile = originalFile,
            cropParams = cropParams,
            isTempOriginal = originalFile.name.startsWith("orig_")
        )
    }

    private fun applyIconSelection(
        originalFile: File,
        cropParams: IconCropParams,
        isTempOriginal: Boolean
    ) {
        if (activeIconJob?.isActive == true) return
        activeIconJob = viewModelScope.launch {
            _formState.update { it.copy(isProcessingIcon = true, formErrorMessageRes = null) }
            _imageProcessingStatusRes.value = R.string.image_status_preparing
            try {
                when (
                    val result = imageProcessingRepository.renderManualIconPreview(
                        originalFile = originalFile,
                        cropParams = cropParams,
                        previewOutputPrefix = "preview"
                    )
                ) {
                    is ImageOperationResult.Success -> {
                        val renderedFile = result.data
                        val previousOrig = _formState.value.stagedOriginalPath
                        val previousPreview = _formState.value.stagedPreviewPath
                        _formState.update { current ->
                            current.copy(
                                iconType = ProjectIconType.CUSTOM,
                                adaptiveBgHex = if (cropParams.preserveTransparency) {
                                    current.adaptiveBgHex
                                } else {
                                    cropParams.backgroundColorHex
                                },
                                stagedOriginalPath = if (isTempOriginal) originalFile.absolutePath else current.stagedOriginalPath,
                                stagedPreviewPath = renderedFile.absolutePath,
                                stagedCropParams = cropParams,
                                isProcessingIcon = false,
                                formErrorMessageRes = null
                            )
                        }
                        if (isTempOriginal && previousOrig != null && previousOrig != originalFile.absolutePath) {
                            imageProcessingRepository.cleanupTempFile(previousOrig)
                        }
                        if (previousPreview != null && previousPreview != renderedFile.absolutePath) {
                            imageProcessingRepository.cleanupTempFile(previousPreview)
                        }
                        iconChangedDuringEdit = true
                        _imageProcessingStatusRes.value = null
                        _events.emit(BarnamehUiEvent.ShowMessage(R.string.image_status_ready))
                    }
                    is ImageOperationResult.Failure -> {
                        if (isTempOriginal && originalFile.absolutePath != _formState.value.stagedOriginalPath) {
                            imageProcessingRepository.cleanupTempFile(originalFile)
                        }
                        _imageProcessingStatusRes.value = null
                        _formState.update {
                            it.copy(
                                isProcessingIcon = false,
                                formErrorMessageRes = result.error.messageRes
                            )
                        }
                        _events.emit(BarnamehUiEvent.ShowMessage(result.error.messageRes))
                    }
                }
            } catch (_: CancellationException) {
                _imageProcessingStatusRes.value = null
                _formState.update { it.copy(isProcessingIcon = false) }
            } finally {
                activeIconJob = null
            }
        }
    }

    fun importGalleryProfileImage(context: Context, uri: Uri) {
        if (_formState.value.isProcessingProfileImage || activeProfileJob?.isActive == true) return
        activeProfileJob = viewModelScope.launch {
            _formState.update { it.copy(isProcessingProfileImage = true, formErrorMessageRes = null) }
            _imageProcessingStatusRes.value = R.string.image_status_reading
            try {
                when (
                    val result = imageProcessingRepository.importImageFromUri(
                        context = context.applicationContext,
                        sourceUri = uri,
                        stagingPrefix = "prof_orig"
                    )
                ) {
                    is ImageOperationResult.Success -> {
                        val imported = result.data
                        val initialBg = if (imported.info.hasAlpha) TRANSPARENT_BG_HEX else "#FFFFFF"
                        _imageProcessingStatusRes.value = null
                        _formState.update { it.copy(isProcessingProfileImage = false, formErrorMessageRes = null) }
                        _pendingImageSelection.value = PendingImageSelection(
                            target = ImageProcessingTarget.PROFILE_IMAGE,
                            stagingOriginalFile = imported.stagingFile,
                            isTemporaryOriginal = true,
                            projectId = null,
                            info = imported.info,
                            showModeChoice = true,
                            autoBackgroundHex = initialBg
                        )
                    }
                    is ImageOperationResult.Failure -> {
                        _imageProcessingStatusRes.value = null
                        _formState.update {
                            it.copy(
                                isProcessingProfileImage = false,
                                formErrorMessageRes = result.error.messageRes
                            )
                        }
                        _events.emit(BarnamehUiEvent.ShowMessage(result.error.messageRes))
                    }
                }
            } catch (_: CancellationException) {
                _imageProcessingStatusRes.value = null
                _formState.update { it.copy(isProcessingProfileImage = false) }
            } finally {
                activeProfileJob = null
            }
        }
    }

    fun openProfileCropEditorForCurrent() {
        val state = _formState.value
        val sourceFile = when {
            !state.stagedProfileOriginalPath.isNullOrBlank() -> File(state.stagedProfileOriginalPath)
            else -> fileStorage.resolveProjectFile(state.existingProfileOriginalPath)
        }
        if (sourceFile != null && sourceFile.exists()) {
            _profileCropEditorFile.value = sourceFile
        }
    }

    fun dismissProfileCropEditor() {
        val currentEditor = _profileCropEditorFile.value
        _profileCropEditorFile.value = null
        if (currentEditor != null &&
            currentEditor.absolutePath == pendingStagedProfileTempFile?.absolutePath &&
            currentEditor.absolutePath != _formState.value.stagedProfileOriginalPath
        ) {
            imageProcessingRepository.cleanupTempFile(currentEditor)
        }
        pendingStagedProfileTempFile = null
    }

    fun confirmProfileImageCrop(cropParams: ProfileImageCropParams) {
        val originalFile = _profileCropEditorFile.value ?: return
        _profileCropEditorFile.value = null
        pendingStagedProfileTempFile = null
        applyFormProfileSelection(originalFile, cropParams)
    }

    private fun applyFormProfileSelection(
        originalFile: File,
        cropParams: ProfileImageCropParams
    ) {
        if (activeProfileJob?.isActive == true) return
        activeProfileJob = viewModelScope.launch {
            _formState.update { it.copy(isProcessingProfileImage = true, formErrorMessageRes = null) }
            _imageProcessingStatusRes.value = R.string.image_status_preparing
            try {
                when (
                    val result = imageProcessingRepository.renderManualProfilePreview(
                        originalFile = originalFile,
                        cropParams = cropParams,
                        previewOutputPrefix = "prof_preview"
                    )
                ) {
                    is ImageOperationResult.Success -> {
                        val renderedFile = result.data
                        val prevOrig = _formState.value.stagedProfileOriginalPath
                        val prevPreview = _formState.value.stagedProfilePreviewPath
                        _formState.update { current ->
                            current.copy(
                                stagedProfileOriginalPath = originalFile.absolutePath,
                                stagedProfilePreviewPath = renderedFile.absolutePath,
                                stagedProfileCropParams = cropParams,
                                profileImageRemoved = false,
                                profileImageChanged = true,
                                isProcessingProfileImage = false,
                                formErrorMessageRes = null
                            )
                        }
                        if (prevOrig != null && prevOrig != originalFile.absolutePath) {
                            imageProcessingRepository.cleanupTempFile(prevOrig)
                        }
                        if (prevPreview != null && prevPreview != renderedFile.absolutePath) {
                            imageProcessingRepository.cleanupTempFile(prevPreview)
                        }
                        profileChangedDuringEdit = true
                        _imageProcessingStatusRes.value = null
                        _events.emit(BarnamehUiEvent.ShowMessage(R.string.image_status_ready))
                    }
                    is ImageOperationResult.Failure -> {
                        if (originalFile.name.startsWith("prof_orig") &&
                            originalFile.absolutePath != _formState.value.stagedProfileOriginalPath
                        ) {
                            imageProcessingRepository.cleanupTempFile(originalFile)
                        }
                        _imageProcessingStatusRes.value = null
                        _formState.update {
                            it.copy(
                                isProcessingProfileImage = false,
                                formErrorMessageRes = result.error.messageRes
                            )
                        }
                        _events.emit(BarnamehUiEvent.ShowMessage(result.error.messageRes))
                    }
                }
            } catch (_: CancellationException) {
                _imageProcessingStatusRes.value = null
                _formState.update { it.copy(isProcessingProfileImage = false) }
            } finally {
                activeProfileJob = null
            }
        }
    }

    fun removeFormProfileImage() {
        val state = _formState.value
        imageProcessingRepository.cleanupTempFile(state.stagedProfileOriginalPath)
        imageProcessingRepository.cleanupTempFile(state.stagedProfilePreviewPath)
        pendingStagedProfileTempFile = null
        _profileCropEditorFile.value = null
        _formState.update {
            it.copy(
                stagedProfileOriginalPath = null,
                stagedProfilePreviewPath = null,
                existingProfileImagePath = null,
                existingProfileOriginalPath = null,
                profileImageRemoved = true,
                profileImageChanged = true
            )
        }
        profileChangedDuringEdit = true
    }

    fun importDirectProfileImageForProject(context: Context, projectId: Long, uri: Uri) {
        if (activeDirectProfileJob?.isActive == true) return
        activeDirectProfileJob = viewModelScope.launch {
            _imageProcessingStatusRes.value = R.string.image_status_reading
            try {
                when (
                    val result = imageProcessingRepository.importImageFromUri(
                        context = context.applicationContext,
                        sourceUri = uri,
                        stagingPrefix = "dprof_orig"
                    )
                ) {
                    is ImageOperationResult.Success -> {
                        val imported = result.data
                        val initialBg = if (imported.info.hasAlpha) TRANSPARENT_BG_HEX else "#FFFFFF"
                        _imageProcessingStatusRes.value = null
                        _pendingImageSelection.value = PendingImageSelection(
                            target = ImageProcessingTarget.PROFILE_IMAGE,
                            stagingOriginalFile = imported.stagingFile,
                            isTemporaryOriginal = true,
                            projectId = projectId,
                            info = imported.info,
                            showModeChoice = true,
                            autoBackgroundHex = initialBg
                        )
                    }
                    is ImageOperationResult.Failure -> {
                        _imageProcessingStatusRes.value = null
                        _events.emit(BarnamehUiEvent.ShowMessage(result.error.messageRes))
                    }
                }
            } catch (_: CancellationException) {
                _imageProcessingStatusRes.value = null
            } finally {
                activeDirectProfileJob = null
            }
        }
    }

    fun openDirectProfileCropEditor(project: AppProject) {
        val source = fileStorage.resolveProjectFile(project.profileImageOriginalPath)
            ?: fileStorage.resolveProjectFile(project.profileImagePath)
        if (source != null && source.exists()) {
            _directProfileCropEditorFile.value = project.id to source
        }
    }

    fun dismissDirectProfileCropEditor() {
        val pending = _directProfileCropEditorFile.value
        _directProfileCropEditorFile.value = null
        if (pending != null && pending.second.name.startsWith("dprof_orig")) {
            imageProcessingRepository.cleanupTempFile(pending.second)
        }
    }

    fun confirmDirectProfileImageCrop(projectId: Long, cropParams: ProfileImageCropParams) {
        val pending = _directProfileCropEditorFile.value ?: return
        _directProfileCropEditorFile.value = null
        val sourceFile = pending.second
        val isTemp = sourceFile.name.startsWith("dprof_orig")
        applyDirectProfileSelection(projectId, sourceFile, isTemp, cropParams)
    }

    private fun applyDirectProfileSelection(
        projectId: Long,
        sourceFile: File,
        isTemp: Boolean,
        cropParams: ProfileImageCropParams
    ) {
        if (activeDirectProfileJob?.isActive == true) return
        activeDirectProfileJob = viewModelScope.launch {
            _imageProcessingStatusRes.value = R.string.image_status_preparing
            try {
                val result = projectRepository.updateProjectProfileImage(
                    projectId = projectId,
                    stagedOriginalImagePath = if (isTemp) sourceFile.absolutePath else null,
                    cropParams = cropParams,
                    remove = false
                )
                if (isTemp) {
                    imageProcessingRepository.cleanupTempFile(sourceFile)
                }
                _imageProcessingStatusRes.value = null
                when (result) {
                    is ProjectOperationResult.Success -> {
                        _events.emit(BarnamehUiEvent.ShowMessage(R.string.image_status_ready))
                    }
                    is ProjectOperationResult.Failure -> {
                        val errRes = (result.cause as? com.example.image.ImageProcessingException)?.error?.messageRes
                            ?: R.string.image_error_processing_failed
                        _events.emit(BarnamehUiEvent.ShowMessage(errRes))
                    }
                    else -> {
                        _events.emit(BarnamehUiEvent.ShowMessage(R.string.image_error_processing_failed))
                    }
                }
            } catch (_: CancellationException) {
                if (isTemp) imageProcessingRepository.cleanupTempFile(sourceFile)
                _imageProcessingStatusRes.value = null
            } finally {
                activeDirectProfileJob = null
            }
        }
    }

    fun removeDirectProfileImage(projectId: Long) {
        viewModelScope.launch {
            projectRepository.updateProjectProfileImage(
                projectId = projectId,
                stagedOriginalImagePath = null,
                cropParams = ProfileImageCropParams(),
                remove = true
            )
        }
    }

    fun saveProjectForm() {
        val current = _formState.value
        if (current.isSaving || current.isProcessingIcon || current.isProcessingProfileImage) return

        val nameError = ProjectValidator.validateAppName(current.appName)
        val packageError = ProjectValidator.validatePackageName(current.packageName)

        if (nameError != AppNameValidationError.NONE || packageError != PackageNameValidationError.NONE) {
            _formState.update {
                it.copy(
                    appNameError = nameError,
                    packageNameError = packageError
                )
            }
            return
        }

        viewModelScope.launch {
            _formState.update { it.copy(isSaving = true, formErrorMessageRes = null) }

            val editingId = current.editingProjectId
            val result = if (editingId == null) {
                projectRepository.createProject(
                    CreateProjectRequest(
                        name = current.appName,
                        packageName = current.packageName,
                        iconKey = current.selectedIconKey,
                        iconType = current.iconType,
                        adaptiveBgHex = current.adaptiveBgHex,
                        stagedOriginalImagePath = current.stagedOriginalPath,
                        cropParams = current.stagedCropParams,
                        stagedProfileImagePath = current.stagedProfileOriginalPath,
                        profileCropParams = current.stagedProfileCropParams
                    )
                )
            } else {
                projectRepository.updateProject(
                    UpdateProjectRequest(
                        projectId = editingId,
                        name = current.appName,
                        packageName = current.packageName,
                        iconKey = current.selectedIconKey,
                        iconType = current.iconType,
                        adaptiveBgHex = current.adaptiveBgHex,
                        iconChanged = iconChangedDuringEdit,
                        stagedOriginalImagePath = current.stagedOriginalPath,
                        cropParams = current.stagedCropParams,
                        profileImageChanged = profileChangedDuringEdit,
                        removeProfileImage = current.profileImageRemoved,
                        stagedProfileImagePath = current.stagedProfileOriginalPath,
                        profileCropParams = current.stagedProfileCropParams
                    )
                )
            }

            when (result) {
                is ProjectOperationResult.Success -> {
                    cleanupCurrentStagingFiles()
                    iconChangedDuringEdit = false
                    profileChangedDuringEdit = false
                    lastLoadedEditProjectId = null
                    _formState.update { it.copy(isSaving = false) }
                    if (editingId == null) {
                        _events.emit(BarnamehUiEvent.ProjectCreated(result.data))
                    } else {
                        _events.emit(BarnamehUiEvent.ProjectUpdated(result.data))
                    }
                }

                ProjectOperationResult.DuplicatePackageName -> {
                    _formState.update {
                        it.copy(
                            isSaving = false,
                            packageNameError = PackageNameValidationError.DUPLICATE
                        )
                    }
                }

                ProjectOperationResult.ProjectNotFound -> {
                    _formState.update {
                        it.copy(
                            isSaving = false,
                            formErrorMessageRes = R.string.error_project_not_found
                        )
                    }
                }

                is ProjectOperationResult.ValidationError,
                is ProjectOperationResult.Failure -> {
                    _formState.update {
                        it.copy(
                            isSaving = false,
                            formErrorMessageRes = R.string.error_project_save_failed
                        )
                    }
                }
            }
        }
    }

    fun requestDeleteProject(project: AppProject) {
        _pendingDeleteProject.value = project
    }

    fun dismissDeleteDialog() {
        _pendingDeleteProject.value = null
    }

    fun confirmDeleteProject() {
        val target = _pendingDeleteProject.value ?: return
        _pendingDeleteProject.value = null

        viewModelScope.launch {
            when (projectRepository.deleteProject(target.id)) {
                is ProjectOperationResult.Success -> {
                    _events.emit(BarnamehUiEvent.ProjectDeleted(target.name))
                }
                ProjectOperationResult.ProjectNotFound -> {
                    _events.emit(BarnamehUiEvent.ShowMessage(R.string.error_project_not_found))
                }
                is ProjectOperationResult.ValidationError,
                is ProjectOperationResult.Failure -> {
                    _events.emit(BarnamehUiEvent.ShowMessage(R.string.error_project_save_failed))
                }
                ProjectOperationResult.DuplicatePackageName -> Unit
            }
        }
    }

    fun persistLastStartupIllustrationIndex(index: Int) {
        viewModelScope.launch {
            settingsStore.updateLastStartupIllustrationIndex(index)
        }
    }

    override fun onCleared() {
        cleanupCurrentStagingFiles()
        super.onCleared()
    }

    private fun cleanupCurrentStagingFiles() {
        val state = _formState.value
        fileStorage.cleanupStagingFile(state.stagedOriginalPath)
        fileStorage.cleanupStagingFile(state.stagedPreviewPath)
        fileStorage.cleanupStagingFile(state.stagedProfileOriginalPath)
        fileStorage.cleanupStagingFile(state.stagedProfilePreviewPath)
        pendingStagedProfileTempFile?.let { fileStorage.cleanupStagingFile(it.absolutePath) }
        pendingStagedProfileTempFile = null
    }

    private fun presetDefaultColorHex(iconKey: ProjectIconKey): String = when (iconKey) {
        ProjectIconKey.BLOCKS -> "#0F4C81"
        ProjectIconKey.TOOLS -> "#00796B"
        ProjectIconKey.NOTES -> "#3949AB"
        ProjectIconKey.SHOP -> "#2E7D32"
        ProjectIconKey.SETTINGS -> "#455A64"
        ProjectIconKey.STAR -> "#C27803"
    }
}

class BarnamehViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BarnamehViewModel::class.java)) {
            return BarnamehViewModel(
                projectRepository = appContainer.projectRepository,
                fileStorage = appContainer.projectFileStorage,
                settingsStore = appContainer.settingsStore,
                imageProcessingRepository = appContainer.imageProcessingRepository
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
