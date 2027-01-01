package com.example.ui.splash

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppContainer
import com.example.data.ProjectOperationResult
import com.example.data.ProjectRepository
import com.example.image.ImageImportManager
import com.example.image.ImageOperationResult
import com.example.models.AppProject
import com.example.models.SplashBackgroundType
import com.example.models.SplashLogoSource
import com.example.models.SplashScreenConfig
import com.example.models.SplashTemplateId
import com.example.models.SplashTemplates
import com.example.storage.ProjectFileStorage
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

@Immutable
data class SplashDesignerUiState(
    val isLoading: Boolean = true,
    val isSaving: Boolean = false,
    val isImportingImage: Boolean = false,
    val project: AppProject? = null,
    val config: SplashScreenConfig = SplashScreenConfig(),
    val hasUnsavedChanges: Boolean = false,
    val replayToken: Int = 0
)

sealed interface SplashDesignerEvent {
    data object Saved : SplashDesignerEvent
    data class ShowMessage(val messageRes: Int) : SplashDesignerEvent
}

class SplashDesignerViewModel(
    private val projectRepository: ProjectRepository,
    private val fileStorage: ProjectFileStorage
) : ViewModel() {

    private val _uiState = MutableStateFlow(SplashDesignerUiState())
    val uiState: StateFlow<SplashDesignerUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<SplashDesignerEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<SplashDesignerEvent> = _events.asSharedFlow()

    private var loadedProjectId: Long = -1L

    fun loadProject(projectId: Long, forceReload: Boolean = false) {
        if (!forceReload && loadedProjectId == projectId && _uiState.value.project != null) return
        loadedProjectId = projectId
        _uiState.update { it.copy(isLoading = true) }
        viewModelScope.launch {
            val project = projectRepository.getProjectById(projectId)
            if (project == null) {
                _uiState.update { it.copy(isLoading = false, project = null) }
                return@launch
            }
            val rawConfig = project.splashConfig
            val hydrated = if (rawConfig.title.isBlank()) {
                rawConfig.copy(title = project.name)
            } else {
                rawConfig
            }
            _uiState.update {
                SplashDesignerUiState(
                    isLoading = false,
                    project = project,
                    config = hydrated,
                    hasUnsavedChanges = false,
                    replayToken = it.replayToken + 1
                )
            }
        }
    }

    fun updateConfig(transform: (SplashScreenConfig) -> SplashScreenConfig) {
        _uiState.update { state ->
            val updated = transform(state.config).normalized()
            state.copy(
                config = updated,
                hasUnsavedChanges = true
            )
        }
    }

    fun applyTemplate(templateId: SplashTemplateId) {
        val state = _uiState.value
        val appName = state.project?.name.orEmpty()
        val preset = SplashTemplates.byId(templateId)
        _uiState.update {
            it.copy(
                config = preset.build(it.config, appName).normalized(),
                hasUnsavedChanges = true,
                replayToken = it.replayToken + 1
            )
        }
    }

    fun triggerReplay() {
        _uiState.update { it.copy(replayToken = it.replayToken + 1) }
    }

    fun resolveProjectFile(relativePath: String?): File? = fileStorage.resolveProjectFile(relativePath)

    fun importBackgroundImage(context: Context, uri: Uri) {
        importImageInternal(context, uri, isBackground = true)
    }

    fun importCustomLogoImage(context: Context, uri: Uri) {
        importImageInternal(context, uri, isBackground = false)
    }

    private fun importImageInternal(context: Context, uri: Uri, isBackground: Boolean) {
        val project = _uiState.value.project ?: return
        _uiState.update { it.copy(isImportingImage = true) }
        viewModelScope.launch {
            val stagingFile = fileStorage.createStagingFile(
                prefix = if (isBackground) "splash_bg" else "splash_logo",
                extension = "png"
            )
            try {
                val maxDim = if (isBackground) 1600 else 1024
                when (val imported = ImageImportManager.importUriToNormalizedPng(context, uri, stagingFile, maxDim)) {
                    is ImageOperationResult.Failure -> {
                        _events.emit(SplashDesignerEvent.ShowMessage(R.string.splash_image_import_error))
                    }
                    is ImageOperationResult.Success -> {
                        val relPath = if (isBackground) {
                            fileStorage.writeSplashBackgroundAsset(project.storageId, imported.data.stagingFile)
                        } else {
                            fileStorage.writeSplashLogoAsset(project.storageId, imported.data.stagingFile)
                        }
                        _uiState.update { state ->
                            val nextConfig = if (isBackground) {
                                state.config.copy(
                                    backgroundType = SplashBackgroundType.IMAGE,
                                    bgImageRelativePath = relPath
                                )
                            } else {
                                state.config.copy(
                                    logoSource = SplashLogoSource.CUSTOM_IMAGE,
                                    customLogoRelativePath = relPath
                                )
                            }
                            state.copy(
                                config = nextConfig.normalized(),
                                hasUnsavedChanges = true,
                                replayToken = state.replayToken + 1
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                _events.emit(SplashDesignerEvent.ShowMessage(R.string.splash_image_import_error))
            } finally {
                fileStorage.cleanupStagingFile(stagingFile.absolutePath)
                _uiState.update { it.copy(isImportingImage = false) }
            }
        }
    }

    fun removeBackgroundImage() {
        val currentPath = _uiState.value.config.bgImageRelativePath
        updateConfig { cfg ->
            cfg.copy(
                bgImageRelativePath = null,
                backgroundType = if (cfg.backgroundType == SplashBackgroundType.IMAGE) {
                    SplashBackgroundType.GRADIENT
                } else {
                    cfg.backgroundType
                }
            )
        }
        if (!currentPath.isNullOrBlank()) {
            viewModelScope.launch {
                runCatching { fileStorage.deleteSplashAsset(currentPath) }
            }
        }
    }

    fun removeCustomLogoImage() {
        val currentPath = _uiState.value.config.customLogoRelativePath
        updateConfig { cfg ->
            cfg.copy(
                customLogoRelativePath = null,
                logoSource = if (cfg.logoSource == SplashLogoSource.CUSTOM_IMAGE) {
                    SplashLogoSource.APP_ICON
                } else {
                    cfg.logoSource
                }
            )
        }
        if (!currentPath.isNullOrBlank()) {
            viewModelScope.launch {
                runCatching { fileStorage.deleteSplashAsset(currentPath) }
            }
        }
    }

    fun saveSplashConfig(onSaved: (() -> Unit)? = null) {
        val project = _uiState.value.project ?: return
        val normalized = _uiState.value.config.normalized()
        _uiState.update { it.copy(isSaving = true) }
        viewModelScope.launch {
            when (val result = projectRepository.updateProjectSplashConfig(project.id, normalized)) {
                is ProjectOperationResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isSaving = false,
                            project = result.data,
                            config = normalized,
                            hasUnsavedChanges = false
                        )
                    }
                    _events.emit(SplashDesignerEvent.Saved)
                    _events.emit(SplashDesignerEvent.ShowMessage(R.string.splash_saved_snackbar))
                    onSaved?.invoke()
                }
                else -> {
                    _uiState.update { it.copy(isSaving = false) }
                    _events.emit(SplashDesignerEvent.ShowMessage(R.string.splash_save_error))
                }
            }
        }
    }
}

class SplashDesignerViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(SplashDesignerViewModel::class.java)) {
            return SplashDesignerViewModel(
                projectRepository = appContainer.projectRepository,
                fileStorage = appContainer.projectFileStorage
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
