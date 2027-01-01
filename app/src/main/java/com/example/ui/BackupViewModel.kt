package com.example.ui

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.data.AppContainer
import com.example.data.BackupRepository
import com.example.data.ProjectRepository
import com.example.models.AppProject
import com.example.models.ArchiveValidationError
import com.example.models.BackupKind
import com.example.models.BackupOperationResult
import com.example.models.BackupProgressState
import com.example.models.BackupRecord
import com.example.models.ImportConflictPolicy
import com.example.models.ImportPreviewInfo
import com.example.models.MediaIntegrityReport
import com.example.models.ProjectStorageSummary
import com.example.storage.MediaIntegrityChecker
import com.example.storage.ProjectStorageAnalyzer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class BackupManagerUiState(
    val projectId: Long = 0L,
    val project: AppProject? = null,
    val backups: List<BackupRecord> = emptyList(),
    val storageSummary: ProjectStorageSummary? = null,
    val integrityReport: MediaIntegrityReport? = null,
    val progress: BackupProgressState = BackupProgressState(),
    val isCheckingIntegrity: Boolean = false,
    val isLoading: Boolean = false,
    val pendingRestoreBackup: BackupRecord? = null,
    val pendingDeleteBackup: BackupRecord? = null,
    val showCleanupUnusedDialog: Boolean = false,
    val showCleanupOldBackupsDialog: Boolean = false,
    val pendingImportConflict: ImportPreviewInfo? = null
)

sealed interface BackupUiEvent {
    data class ShowMessage(val messageRes: Int, val arg: String? = null) : BackupUiEvent
    data class ProjectImported(val project: AppProject) : BackupUiEvent
}

class BackupViewModel(
    private val backupRepository: BackupRepository,
    private val projectRepository: ProjectRepository,
    private val mediaIntegrityChecker: MediaIntegrityChecker,
    private val storageAnalyzer: ProjectStorageAnalyzer
) : ViewModel() {

    private val _uiState = MutableStateFlow(BackupManagerUiState())
    val uiState: StateFlow<BackupManagerUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<BackupUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<BackupUiEvent> = _events.asSharedFlow()

    fun loadProject(projectId: Long) {
        if (projectId <= 0L) return
        viewModelScope.launch {
            _uiState.update { it.copy(projectId = projectId, isLoading = true) }
            val project = projectRepository.getProjectById(projectId)
            if (project == null) {
                _uiState.update { it.copy(isLoading = false) }
                _events.emit(BackupUiEvent.ShowMessage(R.string.error_project_not_found))
                return@launch
            }
            val backups = backupRepository.listBackups(projectId)
            val summary = storageAnalyzer.analyzeProjectStorage(project.storageId)
            _uiState.update {
                it.copy(
                    projectId = projectId,
                    project = project,
                    backups = backups,
                    storageSummary = summary,
                    isLoading = false
                )
            }
        }
    }

    fun refresh(projectId: Long = _uiState.value.projectId) {
        if (projectId <= 0L) return
        viewModelScope.launch {
            val project = projectRepository.getProjectById(projectId) ?: return@launch
            val backups = backupRepository.listBackups(projectId)
            val summary = storageAnalyzer.analyzeProjectStorage(project.storageId)
            _uiState.update {
                it.copy(
                    project = project,
                    backups = backups,
                    storageSummary = summary
                )
            }
        }
    }

    fun createManualBackup() {
        val projectId = _uiState.value.projectId
        if (projectId <= 0L || _uiState.value.progress.isActive) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(progress = BackupProgressState(true, 0.1f, R.string.backup_progress_creating))
            }
            val result = backupRepository.createFullBackup(
                projectId = projectId,
                kind = BackupKind.MANUAL,
                onProgress = { fraction, _ ->
                    _uiState.update {
                        it.copy(progress = BackupProgressState(true, fraction, R.string.backup_progress_creating))
                    }
                }
            )
            _uiState.update { it.copy(progress = BackupProgressState()) }
            when (result) {
                is BackupOperationResult.Success -> {
                    refresh(projectId)
                    _events.emit(BackupUiEvent.ShowMessage(R.string.snackbar_full_backup_created))
                }
                is BackupOperationResult.ValidationError -> {
                    _events.emit(BackupUiEvent.ShowMessage(mapArchiveErrorToString(result.error)))
                }
                else -> {
                    _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_generic))
                }
            }
        }
    }

    fun exportProjectToUri(targetUri: Uri) {
        val projectId = _uiState.value.projectId
        if (projectId <= 0L || _uiState.value.progress.isActive) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(progress = BackupProgressState(true, 0.1f, R.string.backup_progress_exporting))
            }
            val result = backupRepository.exportProjectToUri(
                projectId = projectId,
                targetUri = targetUri,
                onProgress = { fraction, _ ->
                    _uiState.update {
                        it.copy(progress = BackupProgressState(true, fraction, R.string.backup_progress_exporting))
                    }
                }
            )
            _uiState.update { it.copy(progress = BackupProgressState()) }
            when (result) {
                is BackupOperationResult.Success -> {
                    _events.emit(BackupUiEvent.ShowMessage(R.string.snackbar_export_success))
                }
                is BackupOperationResult.ValidationError -> {
                    _events.emit(BackupUiEvent.ShowMessage(mapArchiveErrorToString(result.error)))
                }
                else -> {
                    _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_export_failed))
                }
            }
        }
    }

    fun inspectAndImportUri(sourceUri: Uri) {
        if (_uiState.value.progress.isActive) return
        viewModelScope.launch {
            _uiState.update {
                it.copy(progress = BackupProgressState(true, 0.15f, R.string.backup_progress_validating))
            }
            when (val inspect = backupRepository.inspectImportUri(sourceUri)) {
                is BackupOperationResult.Success -> {
                    performImport(inspect.data, ImportConflictPolicy.IMPORT_AS_NEW_COPY)
                }
                is BackupOperationResult.Conflict -> {
                    _uiState.update {
                        it.copy(
                            progress = BackupProgressState(),
                            pendingImportConflict = inspect.preview
                        )
                    }
                }
                is BackupOperationResult.ValidationError -> {
                    _uiState.update { it.copy(progress = BackupProgressState()) }
                    _events.emit(BackupUiEvent.ShowMessage(mapArchiveErrorToString(inspect.error)))
                }
                else -> {
                    _uiState.update { it.copy(progress = BackupProgressState()) }
                    _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_corrupted_archive))
                }
            }
        }
    }

    fun confirmImportAsNewCopy() {
        val conflict = _uiState.value.pendingImportConflict ?: return
        _uiState.update { it.copy(pendingImportConflict = null) }
        viewModelScope.launch {
            performImport(conflict, ImportConflictPolicy.IMPORT_AS_NEW_COPY)
        }
    }

    fun cancelPendingImport() {
        val conflict = _uiState.value.pendingImportConflict ?: return
        backupRepository.discardImportPreview(conflict)
        _uiState.update { it.copy(pendingImportConflict = null) }
    }

    private suspend fun performImport(
        preview: ImportPreviewInfo,
        policy: ImportConflictPolicy
    ) {
        _uiState.update {
            it.copy(progress = BackupProgressState(true, 0.25f, R.string.backup_progress_importing))
        }
        val result = backupRepository.importFromStagedPreview(
            preview = preview,
            conflictPolicy = policy,
            onProgress = { fraction, _ ->
                _uiState.update {
                    it.copy(progress = BackupProgressState(true, fraction, R.string.backup_progress_importing))
                }
            }
        )
        _uiState.update { it.copy(progress = BackupProgressState()) }
        when (result) {
            is BackupOperationResult.Success -> {
                _events.emit(BackupUiEvent.ProjectImported(result.data))
            }
            is BackupOperationResult.ValidationError -> {
                _events.emit(BackupUiEvent.ShowMessage(mapArchiveErrorToString(result.error)))
            }
            else -> {
                _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_import_failed))
            }
        }
    }

    fun requestRestoreBackup(record: BackupRecord) {
        _uiState.update { it.copy(pendingRestoreBackup = record) }
    }

    fun dismissRestoreDialog() {
        _uiState.update { it.copy(pendingRestoreBackup = null) }
    }

    fun confirmRestoreBackup() {
        val record = _uiState.value.pendingRestoreBackup ?: return
        val projectId = _uiState.value.projectId
        _uiState.update { it.copy(pendingRestoreBackup = null) }
        if (projectId <= 0L || _uiState.value.progress.isActive) return

        viewModelScope.launch {
            _uiState.update {
                it.copy(progress = BackupProgressState(true, 0.1f, R.string.backup_progress_restoring))
            }
            val result = backupRepository.restoreBackup(
                projectId = projectId,
                fileName = record.fileName,
                onProgress = { fraction, _ ->
                    _uiState.update {
                        it.copy(progress = BackupProgressState(true, fraction, R.string.backup_progress_restoring))
                    }
                }
            )
            _uiState.update { it.copy(progress = BackupProgressState()) }
            when (result) {
                is BackupOperationResult.Success -> {
                    refresh(projectId)
                    runIntegrityCheck()
                    _events.emit(BackupUiEvent.ShowMessage(R.string.snackbar_restore_success))
                }
                is BackupOperationResult.ValidationError -> {
                    _events.emit(BackupUiEvent.ShowMessage(mapArchiveErrorToString(result.error)))
                }
                else -> {
                    _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_restore_failed))
                }
            }
        }
    }

    fun requestDeleteBackup(record: BackupRecord) {
        _uiState.update { it.copy(pendingDeleteBackup = record) }
    }

    fun dismissDeleteBackupDialog() {
        _uiState.update { it.copy(pendingDeleteBackup = null) }
    }

    fun confirmDeleteBackup() {
        val record = _uiState.value.pendingDeleteBackup ?: return
        val projectId = _uiState.value.projectId
        _uiState.update { it.copy(pendingDeleteBackup = null) }
        if (projectId <= 0L) return

        viewModelScope.launch {
            when (backupRepository.deleteBackup(projectId, record.fileName)) {
                is BackupOperationResult.Success -> {
                    refresh(projectId)
                    _events.emit(BackupUiEvent.ShowMessage(R.string.snackbar_backup_deleted))
                }
                else -> {
                    _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_generic))
                }
            }
        }
    }

    fun runIntegrityCheck() {
        val projectId = _uiState.value.projectId
        if (projectId <= 0L || _uiState.value.isCheckingIntegrity) return
        viewModelScope.launch {
            _uiState.update { it.copy(isCheckingIntegrity = true) }
            val report = mediaIntegrityChecker.inspectProject(projectId)
            _uiState.update { it.copy(integrityReport = report, isCheckingIntegrity = false) }
            if (report != null) {
                val msgRes = if (report.isHealthy && report.unusedMedia.isEmpty()) {
                    R.string.snackbar_integrity_healthy
                } else {
                    R.string.snackbar_integrity_issues_found
                }
                _events.emit(BackupUiEvent.ShowMessage(msgRes))
            }
        }
    }

    fun requestCleanupUnusedMedia() {
        _uiState.update { it.copy(showCleanupUnusedDialog = true) }
    }

    fun dismissCleanupUnusedDialog() {
        _uiState.update { it.copy(showCleanupUnusedDialog = false) }
    }

    fun confirmCleanupUnusedMedia() {
        val projectId = _uiState.value.projectId
        val unusedPaths = _uiState.value.integrityReport?.unusedMedia?.map { it.relativePath }.orEmpty()
        _uiState.update { it.copy(showCleanupUnusedDialog = false) }
        if (projectId <= 0L || unusedPaths.isEmpty()) return

        viewModelScope.launch {
            val removed = mediaIntegrityChecker.cleanupUnusedMedia(projectId, unusedPaths)
            refresh(projectId)
            runIntegrityCheck()
            _events.emit(
                BackupUiEvent.ShowMessage(
                    R.string.snackbar_unused_media_cleaned,
                    com.example.data.PersianDateFormatter.formatInt(removed)
                )
            )
        }
    }

    fun requestCleanupOldBackups() {
        _uiState.update { it.copy(showCleanupOldBackupsDialog = true) }
    }

    fun dismissCleanupOldBackupsDialog() {
        _uiState.update { it.copy(showCleanupOldBackupsDialog = false) }
    }

    fun confirmCleanupOldBackups() {
        val projectId = _uiState.value.projectId
        _uiState.update { it.copy(showCleanupOldBackupsDialog = false) }
        if (projectId <= 0L) return

        viewModelScope.launch {
            when (val res = backupRepository.deleteOldAutoBackups(projectId, keepLatestCount = 2)) {
                is BackupOperationResult.Success -> {
                    refresh(projectId)
                    _events.emit(
                        BackupUiEvent.ShowMessage(
                            R.string.snackbar_old_backups_cleaned,
                            com.example.data.PersianDateFormatter.formatInt(res.data)
                        )
                    )
                }
                else -> _events.emit(BackupUiEvent.ShowMessage(R.string.backup_error_generic))
            }
        }
    }

    private fun mapArchiveErrorToString(error: ArchiveValidationError): Int = when (error) {
        ArchiveValidationError.INSUFFICIENT_STORAGE -> R.string.backup_error_insufficient_storage
        ArchiveValidationError.UNSUPPORTED_VERSION -> R.string.backup_error_unsupported_version
        ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
        ArchiveValidationError.DUPLICATE_ENTRY_DETECTED -> R.string.backup_error_unsafe_archive
        ArchiveValidationError.CHECKSUM_MISMATCH -> R.string.backup_error_checksum_mismatch
        ArchiveValidationError.ARCHIVE_TOO_LARGE -> R.string.backup_error_archive_too_large
        ArchiveValidationError.INVALID_FORMAT,
        ArchiveValidationError.MISSING_REQUIRED_FILE,
        ArchiveValidationError.INVALID_JSON_PAYLOAD,
        ArchiveValidationError.CORRUPTED_OR_UNREADABLE -> R.string.backup_error_corrupted_archive
    }
}

class BackupViewModelFactory(
    private val appContainer: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BackupViewModel::class.java)) {
            return BackupViewModel(
                backupRepository = appContainer.backupRepository,
                projectRepository = appContainer.projectRepository,
                mediaIntegrityChecker = appContainer.mediaIntegrityChecker,
                storageAnalyzer = appContainer.storageAnalyzer
            ) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
