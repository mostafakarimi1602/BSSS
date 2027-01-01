package com.example.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Immutable
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.apk.ApkBuildEngine
import com.example.apk.ApkOutputExporter
import com.example.apk.BuildConfigSpec
import com.example.apk.BuildConfigValidator
import com.example.apk.BuildLogEntry
import com.example.apk.BuildLogLevel
import com.example.apk.BuildOutputSummary
import com.example.apk.BuildProgressState
import com.example.apk.BuildRecord
import com.example.apk.BuildStage
import com.example.apk.BuildValidationIssue
import com.example.apk.BuildValidationReport
import com.example.apk.SigningIdentityExistsException
import com.example.apk.SigningIdentityInfo
import com.example.billing.BuildAuthorizationOutcome
import com.example.data.AppContainer
import com.example.models.ActionConfigCodec
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.AppProject
import com.example.models.ButtonIconKey
import com.example.models.ElementAction
import com.example.models.GradientStyleCodec
import com.example.models.PageIconKey
import com.example.models.ProjectButton
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.models.ProjectPage
import com.example.storage.BuildConfigEntity
import com.example.storage.BuildRecordEntity
import com.example.storage.ProjectButtonEntity
import com.example.storage.ProjectEntity
import com.example.storage.ProjectListWithItems
import com.example.storage.ProjectPageEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

@Immutable
data class ApkBuilderUiState(
    val isLoading: Boolean = true,
    val project: AppProject? = null,
    val iconFile: File? = null,
    val appName: String = "",
    val packageName: String = "",
    val versionName: String = "1.0.0",
    val versionCodeText: String = "1",
    val configIssues: List<BuildValidationIssue> = emptyList(),
    val validationReport: BuildValidationReport? = null,
    val isValidating: Boolean = false,
    val signingIdentity: SigningIdentityInfo? = null,
    val buildProgress: BuildProgressState = BuildProgressState(),
    val buildHistory: List<BuildRecord> = emptyList(),
    val showKeyExportDialog: Boolean = false,
    val showKeyImportDialog: Boolean = false,
    val pendingKeyImportUri: Uri? = null,
    val showOverwriteKeyConfirm: Boolean = false,
    val pendingOverwritePassphrase: String = "",
    val keyOperationInProgress: Boolean = false
)

sealed interface BuildUiEvent {
    data class ShowMessage(val text: String) : BuildUiEvent
    data class LaunchIntent(val intent: Intent) : BuildUiEvent
    data class RequestUnknownAppsPermission(val intent: Intent) : BuildUiEvent
    data object RequireVipUpgrade : BuildUiEvent
}

class BuildViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val _uiState = MutableStateFlow(ApkBuilderUiState())
    val uiState: StateFlow<ApkBuilderUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<BuildUiEvent>()
    val events: SharedFlow<BuildUiEvent> = _events.asSharedFlow()

    private var activeBuildJob: Job? = null
    private var historyObserverJob: Job? = null
    private var loadedProjectId: Long = -1L

    init {
        viewModelScope.launch(Dispatchers.IO) {
            container.apkBuildEngine.cleanupInterruptedBuilds()
        }
    }

    fun loadProject(projectId: Long) {
        if (loadedProjectId == projectId && _uiState.value.project != null) return
        loadedProjectId = projectId
        historyObserverJob?.cancel()

        viewModelScope.launch {
            _uiState.update { it.copy(isLoading = true, validationReport = null) }
            val entity = withContext(Dispatchers.IO) {
                container.database.projectDao().getProjectById(projectId)
            }
            if (entity == null) {
                _uiState.update { it.copy(isLoading = false, project = null) }
                _events.emit(BuildUiEvent.ShowMessage("پروژه مورد نظر یافت نشد."))
                return@launch
            }
            val project = entity.toAppProject()
            val savedCfg = withContext(Dispatchers.IO) {
                container.database.buildDao().getBuildConfig(projectId)
            }
            val sigInfo = withContext(Dispatchers.IO) {
                container.keystoreManager.getIdentityInfo(projectId)
            }
            val iconFile = container.projectFileStorage.resolveProjectFile(project.iconFilePath)
            val versionName = savedCfg?.versionName ?: "1.0.0"
            val versionCode = savedCfg?.versionCode ?: 1

            _uiState.update {
                it.copy(
                    isLoading = false,
                    project = project,
                    iconFile = iconFile,
                    appName = project.name,
                    packageName = project.packageName,
                    versionName = versionName,
                    versionCodeText = versionCode.toString(),
                    signingIdentity = sigInfo,
                    configIssues = BuildConfigValidator.validate(
                        BuildConfigSpec(project.id, project.name, project.packageName, versionName, versionCode)
                    ),
                    buildProgress = BuildProgressState()
                )
            }

            historyObserverJob = launch {
                container.database.buildDao().observeBuildRecords(projectId).collect { list ->
                    _uiState.update { state -> state.copy(buildHistory = list.map { it.toDomain() }) }
                }
            }

            runValidation()
        }
    }

    fun updateAppName(value: String) {
        _uiState.update { state ->
            val updated = state.copy(appName = value)
            updated.copy(configIssues = validateCurrentFields(updated))
        }
    }

    fun updatePackageName(value: String) {
        val sanitized = value.lowercase().filter { ch ->
            ch in 'a'..'z' || ch in '0'..'9' || ch == '.' || ch == '_'
        }
        _uiState.update { state ->
            val updated = state.copy(packageName = sanitized)
            updated.copy(configIssues = validateCurrentFields(updated))
        }
    }

    fun updateVersionName(value: String) {
        _uiState.update { state ->
            val updated = state.copy(versionName = value.trim())
            updated.copy(configIssues = validateCurrentFields(updated))
        }
    }

    fun updateVersionCode(value: String) {
        val digitsOnly = value.filter { it in '0'..'9' }.take(9)
        _uiState.update { state ->
            val updated = state.copy(versionCodeText = digitsOnly)
            updated.copy(configIssues = validateCurrentFields(updated))
        }
    }

    fun runValidation() {
        val state = _uiState.value
        val project = state.project ?: return
        val spec = currentBuildSpec(state) ?: return

        viewModelScope.launch {
            _uiState.update { it.copy(isValidating = true) }
            persistConfig(spec)
            val data = loadProjectSnapshot(project.id)
            val report = container.apkBuildEngine.validateProject(
                project = project,
                config = spec,
                pages = data.pages,
                buttons = data.buttons,
                lists = data.lists,
                actions = data.actions
            )
            _uiState.update {
                it.copy(
                    isValidating = false,
                    validationReport = report,
                    configIssues = BuildConfigValidator.validate(spec)
                )
            }
        }
    }

    fun startBuild() {
        if (activeBuildJob?.isActive == true) return
        val state = _uiState.value
        val project = state.project ?: return
        val spec = currentBuildSpec(state) ?: run {
            viewModelScope.launch {
                _events.emit(BuildUiEvent.ShowMessage("کد نسخه باید یک عدد صحیح مثبت باشد."))
            }
            return
        }

        val fieldIssues = BuildConfigValidator.validate(spec)
        if (fieldIssues.isNotEmpty()) {
            _uiState.update { it.copy(configIssues = fieldIssues) }
            viewModelScope.launch {
                _events.emit(BuildUiEvent.ShowMessage(fieldIssues.first().message))
            }
            return
        }

        activeBuildJob = viewModelScope.launch {
            val authOutcome = container.walletRepository.reserveBuildAuthorization()
            val reservation = when (authOutcome) {
                is BuildAuthorizationOutcome.Authorized -> authOutcome.reservation
                is BuildAuthorizationOutcome.InsufficientCoins -> {
                    activeBuildJob = null
                    _events.emit(BuildUiEvent.RequireVipUpgrade)
                    return@launch
                }
                is BuildAuthorizationOutcome.Offline -> {
                    activeBuildJob = null
                    _events.emit(BuildUiEvent.ShowMessage(authOutcome.message))
                    return@launch
                }
                is BuildAuthorizationOutcome.Error -> {
                    activeBuildJob = null
                    _events.emit(BuildUiEvent.ShowMessage(authOutcome.message))
                    return@launch
                }
            }

            var exportSucceeded = false
            var builtApkPath: String? = null
            try {
                persistConfig(spec)
                _uiState.update {
                    it.copy(
                        buildProgress = BuildProgressState(
                            stage = BuildStage.VALIDATING,
                            progress = 0.04f,
                            statusText = "شروع فرایند ساخت APK آفلاین...",
                            logs = emptyList(),
                            isRunning = true,
                            output = null,
                            errorMessage = null
                        )
                    )
                }

                val data = loadProjectSnapshot(project.id)
                val result = container.apkBuildEngine.buildApk(
                    project = project,
                    config = spec,
                    pages = data.pages,
                    buttons = data.buttons,
                    lists = data.lists,
                    actions = data.actions
                ) { stage, progress, status, logEntry ->
                    _uiState.update { curr ->
                        val nextLogs = if (logEntry != null) curr.buildProgress.logs + logEntry else curr.buildProgress.logs
                        curr.copy(
                            buildProgress = curr.buildProgress.copy(
                                stage = stage,
                                progress = progress,
                                statusText = status,
                                logs = nextLogs,
                                isRunning = stage != BuildStage.COMPLETED &&
                                    stage != BuildStage.FAILED &&
                                    stage != BuildStage.CANCELLED
                            )
                        )
                    }
                }

                val sigInfo = withContext(Dispatchers.IO) {
                    container.keystoreManager.getIdentityInfo(project.id)
                }

                result.onSuccess { summary ->
                    exportSucceeded = true
                    builtApkPath = summary.internalApkPath
                    recordBuildResult(spec, "SUCCESS", summary, null)
                    withContext(Dispatchers.IO) {
                        val existing = container.database.buildDao().getBuildConfig(project.id)
                        container.database.buildDao().upsertBuildConfig(
                            BuildConfigEntity(
                                id = existing?.id ?: 0L,
                                projectId = project.id,
                                versionName = spec.versionName,
                                versionCode = spec.versionCode,
                                lastBuiltAtEpochMillis = summary.builtAtEpochMillis,
                                updatedAtEpochMillis = summary.builtAtEpochMillis
                            )
                        )
                    }
                    _uiState.update { curr ->
                        curr.copy(
                            signingIdentity = sigInfo,
                            buildProgress = curr.buildProgress.copy(
                                stage = BuildStage.COMPLETED,
                                progress = 1f,
                                isRunning = false,
                                output = summary,
                                errorMessage = null
                            )
                        )
                    }
                    _events.emit(BuildUiEvent.ShowMessage("فایل APK با موفقیت ساخته و امضا شد."))
                }.onFailure { err ->
                    val msg = err.message ?: "خطا در ساخت APK"
                    recordBuildResult(spec, "FAILED", null, msg)
                    _uiState.update { curr ->
                        curr.copy(
                            signingIdentity = sigInfo,
                            buildProgress = curr.buildProgress.copy(
                                stage = BuildStage.FAILED,
                                progress = 0f,
                                isRunning = false,
                                errorMessage = msg
                            )
                        )
                    }
                    _events.emit(BuildUiEvent.ShowMessage(msg))
                }
            } catch (_: CancellationException) {
                recordBuildResult(spec, "CANCELLED", null, "لغو شده توسط کاربر")
                _uiState.update { curr ->
                    curr.copy(
                        buildProgress = curr.buildProgress.copy(
                            stage = BuildStage.CANCELLED,
                            progress = 0f,
                            isRunning = false,
                            statusText = "فرایند ساخت لغو شد.",
                            errorMessage = null
                        )
                    )
                }
            } finally {
                withContext(NonCancellable) {
                    if (exportSucceeded) {
                        val finalized = container.walletRepository.completeBuildAuthorization(
                            reservationId = reservation.reservationId,
                            projectId = project.id,
                            apkOutputPath = builtApkPath,
                            expiresAtIso = reservation.expiresAt
                        )
                        val notice = container.walletRepository.buildFinalizationNotice.value
                        if (notice != null) {
                            _events.emit(BuildUiEvent.ShowMessage(notice))
                            container.walletRepository.clearBuildFinalizationNotice()
                        } else if (!finalized) {
                            _events.emit(
                                BuildUiEvent.ShowMessage(
                                    "فایل APK با موفقیت ذخیره شد. نهایی‌سازی رزرو با سرور پس از اتصال پایدار به‌صورت خودکار انجام می‌شود."
                                )
                            )
                        }
                    } else {
                        container.walletRepository.cancelBuildAuthorization(
                            reservationId = reservation.reservationId,
                            projectId = project.id,
                            expiresAtIso = reservation.expiresAt
                        )
                    }
                }
                activeBuildJob = null
            }
        }
    }

    fun cancelBuild() {
        activeBuildJob?.cancel()
    }

    fun openExportDialog() {
        _uiState.update { it.copy(showKeyExportDialog = true) }
    }

    fun dismissExportDialog() {
        _uiState.update { it.copy(showKeyExportDialog = false) }
    }

    fun exportSigningKeyToUri(context: Context, uri: Uri, passphrase: String) {
        val projectId = _uiState.value.project?.id ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(keyOperationInProgress = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    container.keystoreManager.getOrCreateIdentity(projectId, _uiState.value.appName)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        container.keystoreManager.exportEncryptedBackup(projectId, passphrase, out)
                    } ?: error("امکان باز کردن مسیر خروجی وجود ندارد.")
                }
            }
            val refreshedInfo = withContext(Dispatchers.IO) {
                container.keystoreManager.getIdentityInfo(projectId)
            }
            _uiState.update {
                it.copy(
                    keyOperationInProgress = false,
                    showKeyExportDialog = false,
                    signingIdentity = refreshedInfo
                )
            }
            result.onSuccess {
                _events.emit(BuildUiEvent.ShowMessage("پشتیبان رمزنگاری‌شده کلید امضا (.bskey) ذخیره شد."))
            }.onFailure { err ->
                _events.emit(BuildUiEvent.ShowMessage(err.message ?: "خطا در خروجی گرفتن از کلید امضا."))
            }
        }
    }

    fun onKeyImportUriSelected(uri: Uri) {
        _uiState.update {
            it.copy(pendingKeyImportUri = uri, showKeyImportDialog = true)
        }
    }

    fun dismissKeyImportDialog() {
        _uiState.update {
            it.copy(
                pendingKeyImportUri = null,
                showKeyImportDialog = false,
                showOverwriteKeyConfirm = false,
                pendingOverwritePassphrase = ""
            )
        }
    }

    fun importSigningKey(context: Context, passphrase: String, allowOverwrite: Boolean = false) {
        val projectId = _uiState.value.project?.id ?: return
        val uri = _uiState.value.pendingKeyImportUri ?: return
        viewModelScope.launch {
            _uiState.update { it.copy(keyOperationInProgress = true) }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.use { input ->
                        container.keystoreManager.importEncryptedBackup(
                            projectId = projectId,
                            passphrase = passphrase,
                            inputStream = input,
                            allowOverwrite = allowOverwrite
                        )
                    } ?: error("امکان خواندن فایل انتخاب‌شده وجود ندارد.")
                }
            }
            _uiState.update { it.copy(keyOperationInProgress = false) }
            result.onSuccess { info ->
                _uiState.update {
                    it.copy(
                        signingIdentity = info,
                        showKeyImportDialog = false,
                        showOverwriteKeyConfirm = false,
                        pendingKeyImportUri = null,
                        pendingOverwritePassphrase = ""
                    )
                }
                _events.emit(BuildUiEvent.ShowMessage("کلید امضا با موفقیت بازیابی شد."))
            }.onFailure { err ->
                if (err is SigningIdentityExistsException) {
                    _uiState.update {
                        it.copy(
                            showKeyImportDialog = false,
                            showOverwriteKeyConfirm = true,
                            pendingOverwritePassphrase = passphrase
                        )
                    }
                } else {
                    _events.emit(BuildUiEvent.ShowMessage(err.message ?: "خطا در بازیابی کلید امضا."))
                }
            }
        }
    }

    fun confirmOverwriteSigningKey(context: Context) {
        val pass = _uiState.value.pendingOverwritePassphrase
        importSigningKey(context, pass, allowOverwrite = true)
    }

    fun shareApk(context: Context, output: BuildOutputSummary) {
        viewModelScope.launch {
            val file = File(output.internalApkPath)
            if (!file.exists()) {
                _events.emit(BuildUiEvent.ShowMessage("فایل APK برای اشتراک‌گذاری یافت نشد."))
                return@launch
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = ApkOutputExporter.APK_MIME_TYPE
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            _events.emit(BuildUiEvent.LaunchIntent(Intent.createChooser(shareIntent, "اشتراک‌گذاری APK")))
        }
    }

    fun installApk(context: Context, output: BuildOutputSummary) {
        viewModelScope.launch {
            val file = File(output.internalApkPath)
            if (!file.exists()) {
                _events.emit(BuildUiEvent.ShowMessage("فایل APK برای نصب یافت نشد."))
                return@launch
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
                !context.packageManager.canRequestPackageInstalls()
            ) {
                val permIntent = Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:${context.packageName}")
                )
                _events.emit(BuildUiEvent.RequestUnknownAppsPermission(permIntent))
                return@launch
            }
            val uri = FileProvider.getUriForFile(
                context,
                "${context.packageName}.fileprovider",
                file
            )
            val installIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, ApkOutputExporter.APK_MIME_TYPE)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            _events.emit(BuildUiEvent.LaunchIntent(installIntent))
        }
    }

    fun openOutputLocation(context: Context) {
        viewModelScope.launch {
            val intent = Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (intent.resolveActivity(context.packageManager) != null) {
                _events.emit(BuildUiEvent.LaunchIntent(intent))
            } else {
                _events.emit(
                    BuildUiEvent.ShowMessage(
                        "فایل در مسیر Download/${ApkOutputExporter.PUBLIC_FOLDER_NAME} ذخیره شده است."
                    )
                )
            }
        }
    }

    private fun currentBuildSpec(state: ApkBuilderUiState): BuildConfigSpec? {
        val project = state.project ?: return null
        val code = state.versionCodeText.toIntOrNull() ?: 0
        return BuildConfigSpec(
            projectId = project.id,
            appName = state.appName.trim(),
            packageName = state.packageName.trim(),
            versionName = state.versionName.trim(),
            versionCode = code
        )
    }

    private fun validateCurrentFields(state: ApkBuilderUiState): List<BuildValidationIssue> {
        val spec = currentBuildSpec(state) ?: return emptyList()
        return BuildConfigValidator.validate(spec)
    }

    private suspend fun persistConfig(spec: BuildConfigSpec) = withContext(Dispatchers.IO) {
        val existing = container.database.buildDao().getBuildConfig(spec.projectId)
        container.database.buildDao().upsertBuildConfig(
            BuildConfigEntity(
                id = existing?.id ?: 0L,
                projectId = spec.projectId,
                versionName = spec.versionName.ifBlank { "1.0.0" },
                versionCode = spec.versionCode.coerceAtLeast(1),
                lastBuiltAtEpochMillis = existing?.lastBuiltAtEpochMillis,
                updatedAtEpochMillis = System.currentTimeMillis()
            )
        )
    }

    private suspend fun recordBuildResult(
        spec: BuildConfigSpec,
        status: String,
        output: BuildOutputSummary?,
        error: String?
    ) = withContext(Dispatchers.IO) {
        container.database.buildDao().insertBuildRecord(
            BuildRecordEntity(
                projectId = spec.projectId,
                appName = spec.appName,
                packageName = spec.packageName,
                versionName = spec.versionName,
                versionCode = spec.versionCode.coerceAtLeast(1),
                status = status,
                outputFileName = output?.outputFileName,
                outputLocation = output?.displayLocation,
                sizeBytes = output?.sizeBytes ?: 0L,
                signatureSha256 = output?.signatureSha256,
                errorMessage = error,
                createdAtEpochMillis = System.currentTimeMillis()
            )
        )
    }

    private data class ProjectSnapshotData(
        val pages: List<com.example.models.ProjectPage>,
        val buttons: List<com.example.models.ProjectButton>,
        val lists: List<com.example.models.ProjectList>,
        val actions: List<ElementAction>
    )

    private suspend fun loadProjectSnapshot(projectId: Long): ProjectSnapshotData =
        withContext(Dispatchers.IO) {
            val pages = container.database.builderDao().getPagesForProject(projectId).map { it.toProjectPage() }
            val buttons = container.database.builderDao().getButtonsForProject(projectId).map { it.toProjectButton() }
            val lists = container.database.builderDao().getListsWithItemsForProject(projectId).map { it.toProjectList() }
            val actions = container.database.actionDao().getActionsForProject(projectId).mapNotNull { entity ->
                val type = ActionType.fromKey(entity.actionType) ?: return@mapNotNull null
                val cfg = ActionConfigCodec.decode(type, entity.configJson) ?: return@mapNotNull null
                ElementAction(
                    id = entity.id,
                    projectId = entity.projectId,
                    sourceType = ActionSourceType.fromKey(entity.sourceType),
                    sourceElementId = entity.sourceElementId,
                    actionType = type,
                    config = cfg,
                    createdAtEpochMillis = entity.createdAtEpochMillis,
                    lastModifiedEpochMillis = entity.lastModifiedEpochMillis
                )
            }
            ProjectSnapshotData(pages, buttons, lists, actions)
        }

    private fun ProjectEntity.toAppProject(): AppProject = AppProject(
        id = id,
        storageId = storageId,
        name = name,
        packageName = packageName,
        iconKey = ProjectIconKey.fromKey(iconKey),
        iconType = ProjectIconType.fromKey(iconType),
        iconFilePath = iconFilePath,
        originalIconPath = originalIconPath,
        adaptiveBgHex = adaptiveBgHex,
        createdAtEpochMillis = createdAtEpochMillis,
        lastModifiedEpochMillis = lastModifiedEpochMillis,
        iconVersion = iconVersion,
        profileImagePath = profileImagePath,
        profileImageOriginalPath = profileImageOriginalPath,
        splashConfigJson = splashConfigJson
    )

    private fun ProjectPageEntity.toProjectPage(): ProjectPage = ProjectPage(
        id = id,
        pageKey = pageKey,
        projectId = projectId,
        name = name,
        title = title,
        iconKey = PageIconKey.fromKey(iconKey),
        displayOrder = displayOrder,
        isHomePage = isHomePage,
        createdAtEpochMillis = createdAtEpochMillis,
        lastModifiedEpochMillis = lastModifiedEpochMillis,
        elementId = elementId
    )

    private fun ProjectButtonEntity.toProjectButton(): ProjectButton = ProjectButton(
        id = id,
        projectId = projectId,
        pageId = pageId,
        name = name,
        displayText = displayText,
        backgroundColorHex = backgroundColorHex,
        textColorHex = textColorHex,
        textSizeSp = textSizeSp,
        widthDp = widthDp,
        heightDp = heightDp,
        cornerRadiusDp = cornerRadiusDp,
        iconKey = ButtonIconKey.fromKey(iconKey),
        targetPageKey = targetPageKey,
        displayOrder = displayOrder,
        isEnabled = isEnabled,
        updatedAtEpochMillis = updatedAtEpochMillis,
        elementId = elementId,
        gradientStyle = GradientStyleCodec.decode(gradientJson),
        customIconKey = iconKey.takeIf { it.isNotBlank() && it != ButtonIconKey.NONE.key },
        iconColorHex = iconColorHex,
        isPremium = isPremium,
        lockedBgColorHex = lockedBgColorHex,
        lockedTextColorHex = lockedTextColorHex,
        lockedMessage = lockedMessage
    )

    private fun ProjectListWithItems.toProjectList(): ProjectList = ProjectList(
        id = list.id,
        projectId = list.projectId,
        pageId = list.pageId,
        name = list.name,
        title = list.title,
        backgroundColorHex = list.backgroundColorHex,
        textColorHex = list.textColorHex,
        textSizeSp = list.textSizeSp,
        itemSpacingDp = list.itemSpacingDp,
        displayOrder = list.displayOrder,
        isEnabled = list.isEnabled,
        items = items.sortedBy { it.displayOrder }.map { item ->
            ProjectListItem(
                id = item.id,
                listId = item.listId,
                projectId = item.projectId,
                title = item.title,
                subtitle = item.subtitle,
                displayOrder = item.displayOrder,
                elementId = item.elementId
            )
        },
        updatedAtEpochMillis = list.updatedAtEpochMillis,
        elementId = list.elementId,
        gradientStyle = GradientStyleCodec.decode(list.gradientJson),
        isPremium = list.isPremium,
        lockedBgColorHex = list.lockedBgColorHex,
        lockedTextColorHex = list.lockedTextColorHex,
        lockedMessage = list.lockedMessage
    )
}

class BuildViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(BuildViewModel::class.java)) {
            return BuildViewModel(container) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
