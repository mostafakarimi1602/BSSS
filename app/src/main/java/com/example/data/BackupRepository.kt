package com.example.data

import android.net.Uri
import androidx.room.withTransaction
import com.example.models.ActionConfig
import com.example.models.ActionConfigCodec
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.AppProject
import com.example.models.ArchiveException
import com.example.models.ArchiveManifest
import com.example.models.ArchiveValidationError
import com.example.models.BackupKind
import com.example.models.BackupOperationResult
import com.example.models.BackupRecord
import com.example.models.ImportConflictPolicy
import com.example.models.ImportPreviewInfo
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.ActionDao
import com.example.storage.AppDatabase
import com.example.storage.BuilderDao
import com.example.storage.ElementActionEntity
import com.example.storage.ParsedArchiveData
import com.example.storage.ProjectArchiveManager
import com.example.storage.ProjectArchivePayload
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectButtonEntity
import com.example.storage.ProjectDao
import com.example.storage.ProjectEntity
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectListEntity
import com.example.storage.ProjectListItemEntity
import com.example.storage.ProjectMediaStorage
import com.example.storage.ProjectPageEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

interface BackupRepository {
    suspend fun createFullBackup(
        projectId: Long,
        kind: BackupKind = BackupKind.MANUAL,
        onProgress: ((Float, String) -> Unit)? = null
    ): BackupOperationResult<BackupRecord>

    suspend fun listBackups(projectId: Long): List<BackupRecord>

    suspend fun deleteBackup(projectId: Long, fileName: String): BackupOperationResult<Unit>

    suspend fun deleteOldAutoBackups(
        projectId: Long,
        keepLatestCount: Int = ProjectBackupManager.MAX_ROLLING_BACKUPS
    ): BackupOperationResult<Int>

    suspend fun restoreBackup(
        projectId: Long,
        fileName: String,
        onProgress: ((Float, String) -> Unit)? = null
    ): BackupOperationResult<BackupRecord>

    suspend fun exportProjectToUri(
        projectId: Long,
        targetUri: Uri,
        onProgress: ((Float, String) -> Unit)? = null
    ): BackupOperationResult<ArchiveManifest>

    suspend fun exportProjectToFile(
        projectId: Long,
        targetFile: File,
        onProgress: ((Float, String) -> Unit)? = null
    ): BackupOperationResult<ArchiveManifest>

    suspend fun inspectImportUri(uri: Uri): BackupOperationResult<ImportPreviewInfo>

    suspend fun inspectImportFile(archiveFile: File): BackupOperationResult<ImportPreviewInfo>

    suspend fun importFromStagedPreview(
        preview: ImportPreviewInfo,
        conflictPolicy: ImportConflictPolicy,
        onProgress: ((Float, String) -> Unit)? = null
    ): BackupOperationResult<AppProject>

    fun discardImportPreview(preview: ImportPreviewInfo)
}

class LocalBackupRepository(
    private val database: AppDatabase,
    private val projectDao: ProjectDao,
    private val builderDao: BuilderDao,
    private val actionDao: ActionDao,
    private val fileStorage: ProjectFileStorage,
    private val archiveManager: ProjectArchiveManager
) : BackupRepository {

    override suspend fun createFullBackup(
        projectId: Long,
        kind: BackupKind,
        onProgress: ((Float, String) -> Unit)?
    ): BackupOperationResult<BackupRecord> = withContext(Dispatchers.IO) {
        try {
            val payload = loadPayload(projectId)
                ?: return@withContext BackupOperationResult.ProjectNotFound(projectId)
            val backupsDir = File(
                fileStorage.getProjectDirectory(payload.project.storageId),
                ProjectBackupManager.BACKUPS_DIR_NAME
            ).apply { mkdirs() }

            val now = System.currentTimeMillis()
            val prefix = when (kind) {
                BackupKind.AUTO -> AUTO_PREFIX
                BackupKind.MANUAL -> MANUAL_PREFIX
                BackupKind.RECOVERY -> RECOVERY_PREFIX
            }
            val fileName = "${prefix}${now}_${UUID.randomUUID().toString().take(4)}.${ProjectArchiveManager.ARCHIVE_EXTENSION}"
            val targetFile = File(backupsDir, fileName)

            val manifest = archiveManager.writeArchiveToFile(
                payload = payload,
                targetFile = targetFile,
                backupKind = kind,
                timestampMillis = now,
                onProgress = onProgress
            )

            if (kind == BackupKind.AUTO) {
                pruneBackupsByPrefix(backupsDir, AUTO_PREFIX, MAX_AUTO_ARCHIVES)
            }

            BackupOperationResult.Success(manifestToRecord(targetFile, manifest))
        } catch (e: ArchiveException) {
            BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
        } catch (t: Throwable) {
            BackupOperationResult.Failure(t)
        }
    }

    override suspend fun listBackups(projectId: Long): List<BackupRecord> =
        withContext(Dispatchers.IO) {
            val project = projectDao.getProjectById(projectId) ?: return@withContext emptyList()
            val backupsDir = File(
                fileStorage.getProjectDirectory(project.storageId),
                ProjectBackupManager.BACKUPS_DIR_NAME
            )
            if (!backupsDir.exists() || !backupsDir.isDirectory) return@withContext emptyList()

            val archives = backupsDir.listFiles { file ->
                file.isFile && file.name.endsWith(".${ProjectArchiveManager.ARCHIVE_EXTENSION}") &&
                    !file.name.endsWith(".tmp")
            } ?: return@withContext emptyList()

            archives.map { file ->
                try {
                    val manifest = archiveManager.readManifestOnly(file)
                    manifestToRecord(file, manifest)
                } catch (_: Throwable) {
                    val inferredKind = when {
                        file.name.startsWith(RECOVERY_PREFIX) -> BackupKind.RECOVERY
                        file.name.startsWith(AUTO_PREFIX) -> BackupKind.AUTO
                        else -> BackupKind.MANUAL
                    }
                    BackupRecord(
                        fileName = file.name,
                        absolutePath = file.absolutePath,
                        kind = inferredKind,
                        createdAtEpochMillis = file.lastModified(),
                        sizeBytes = file.length(),
                        pagesCount = 0,
                        buttonsCount = 0,
                        listsCount = 0,
                        actionsCount = 0,
                        mediaCount = 0,
                        archiveVersion = 0,
                        dataSchemaVersion = 0,
                        isValidArchive = false
                    )
                }
            }.sortedByDescending { it.createdAtEpochMillis }
        }

    override suspend fun deleteBackup(
        projectId: Long,
        fileName: String
    ): BackupOperationResult<Unit> = withContext(Dispatchers.IO) {
        val project = projectDao.getProjectById(projectId)
            ?: return@withContext BackupOperationResult.ProjectNotFound(projectId)
        val file = resolveSafeBackupFile(project.storageId, fileName)
            ?: return@withContext BackupOperationResult.ValidationError(
                ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
                "Invalid backup file name"
            )
        if (!file.exists()) {
            return@withContext BackupOperationResult.Success(Unit)
        }
        return@withContext if (file.delete()) {
            BackupOperationResult.Success(Unit)
        } else {
            BackupOperationResult.Failure(IOException("Failed deleting backup file"))
        }
    }

    override suspend fun deleteOldAutoBackups(
        projectId: Long,
        keepLatestCount: Int
    ): BackupOperationResult<Int> = withContext(Dispatchers.IO) {
        val project = projectDao.getProjectById(projectId)
            ?: return@withContext BackupOperationResult.ProjectNotFound(projectId)
        val backupsDir = File(
            fileStorage.getProjectDirectory(project.storageId),
            ProjectBackupManager.BACKUPS_DIR_NAME
        )
        if (!backupsDir.exists()) return@withContext BackupOperationResult.Success(0)
        val deleted = pruneBackupsByPrefix(
            backupsDir = backupsDir,
            prefix = AUTO_PREFIX,
            keepLatest = keepLatestCount.coerceAtLeast(1)
        )
        BackupOperationResult.Success(deleted)
    }

    override suspend fun restoreBackup(
        projectId: Long,
        fileName: String,
        onProgress: ((Float, String) -> Unit)?
    ): BackupOperationResult<BackupRecord> = withContext(Dispatchers.IO) {
        val currentProject = projectDao.getProjectById(projectId)
            ?: return@withContext BackupOperationResult.ProjectNotFound(projectId)
        val backupFile = resolveSafeBackupFile(currentProject.storageId, fileName)
            ?: return@withContext BackupOperationResult.ValidationError(
                ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
                "Invalid backup filename"
            )
        if (!backupFile.exists()) {
            return@withContext BackupOperationResult.ValidationError(
                ArchiveValidationError.MISSING_REQUIRED_FILE,
                "Backup archive does not exist"
            )
        }

        val extractDir = archiveManager.createExtractTempDir("restore")
        try {
            // 1. Validate target backup completely BEFORE mutating current project
            onProgress?.invoke(0.15f, "validate")
            val parsed = archiveManager.extractAndValidateArchive(backupFile, extractDir, onProgress)

            // 2. Create mandatory pre-restore recovery backup before overwriting anything
            onProgress?.invoke(0.45f, "recovery_backup")
            val recoveryResult = createFullBackup(projectId, BackupKind.RECOVERY)
            val recoveryRecord = when (recoveryResult) {
                is BackupOperationResult.Success -> recoveryResult.data
                is BackupOperationResult.ValidationError ->
                    return@withContext recoveryResult
                is BackupOperationResult.Failure ->
                    return@withContext recoveryResult
                else -> return@withContext BackupOperationResult.Failure(
                    IOException("Unable to create pre-restore recovery backup")
                )
            }

            // 3. Stage extracted icons and media into temporary sibling folders inside project dir
            val projectDir = fileStorage.getProjectDirectory(currentProject.storageId)
            val iconStage = stageDirectoryIfPresent(
                sourceDir = File(parsed.extractedDir, "icons"),
                parentDir = projectDir,
                prefix = "icon_restore_stage"
            )
            val mediaStage = stageDirectoryIfPresent(
                sourceDir = File(parsed.extractedDir, "media"),
                parentDir = projectDir,
                prefix = "media_restore_stage"
            )

            val iconBackupDir = File(projectDir, "icon_rollback_${UUID.randomUUID()}")
            val mediaBackupDir = File(projectDir, "media_rollback_${UUID.randomUUID()}")
            var iconSwapped = false
            var mediaSwapped = false

            try {
                // 4. Atomically swap icon and media folders with rollback protection
                onProgress?.invoke(0.65f, "assets")
                if (iconStage != null) {
                    swapDirectoryWithRollback(
                        activeDir = File(projectDir, ProjectFileStorage.ICON_DIR_NAME),
                        stagedDir = iconStage,
                        rollbackDir = iconBackupDir
                    )
                    iconSwapped = true
                }
                if (mediaStage != null) {
                    swapDirectoryWithRollback(
                        activeDir = File(projectDir, ProjectMediaStorage.MEDIA_DIR_NAME),
                        stagedDir = mediaStage,
                        rollbackDir = mediaBackupDir
                    )
                    mediaSwapped = true
                }

                // 5. Replace project contents inside a single Room transaction with ID remapping
                onProgress?.invoke(0.85f, "database")
                val restoredProject = database.withTransaction {
                    val now = System.currentTimeMillis()
                    val projJson = parsed.projectJson
                    val hasOriginalIcon = File(
                        projectDir,
                        "${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ORIGINAL_ICON_FILENAME}"
                    ).exists()
                    val hasIcon512 = File(
                        projectDir,
                        "${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ICON_512_FILENAME}"
                    ).exists()
                    val hasProfile512 = File(
                        projectDir,
                        "${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_512_FILENAME}"
                    ).exists()
                    val hasProfileOrig = File(
                        projectDir,
                        "${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_ORIGINAL_FILENAME}"
                    ).exists()

                    val updatedProjectEntity = currentProject.copy(
                        name = projJson.optString("name", currentProject.name),
                        iconKey = projJson.optString("iconKey", currentProject.iconKey),
                        iconType = projJson.optString("iconType", currentProject.iconType),
                        adaptiveBgHex = projJson.optString("adaptiveBgHex", currentProject.adaptiveBgHex),
                        iconFilePath = if (hasIcon512) {
                            "${ProjectFileStorage.PROJECTS_DIR_NAME}/${currentProject.storageId}/${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ICON_512_FILENAME}"
                        } else {
                            currentProject.iconFilePath
                        },
                        originalIconPath = if (hasOriginalIcon) {
                            "${ProjectFileStorage.PROJECTS_DIR_NAME}/${currentProject.storageId}/${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ORIGINAL_ICON_FILENAME}"
                        } else {
                            null
                        },
                        profileImagePath = if (hasProfile512) {
                            "${ProjectFileStorage.PROJECTS_DIR_NAME}/${currentProject.storageId}/${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_512_FILENAME}"
                        } else {
                            null
                        },
                        profileImageOriginalPath = if (hasProfileOrig) {
                            "${ProjectFileStorage.PROJECTS_DIR_NAME}/${currentProject.storageId}/${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_ORIGINAL_FILENAME}"
                        } else {
                            null
                        },
                        splashConfigJson = com.example.models.SplashConfigCodec.fromArchiveJson(
                            rawJson = projJson.optStringOrNull("splashConfigJson"),
                            targetStorageId = currentProject.storageId
                        ),
                        lastModifiedEpochMillis = now,
                        iconVersion = currentProject.iconVersion + 1
                    )
                    projectDao.updateProject(updatedProjectEntity)

                    actionDao.deleteActionsForProject(projectId)
                    builderDao.deleteListItemsForProject(projectId)
                    builderDao.deleteListsForProject(projectId)
                    builderDao.deleteButtonsForProject(projectId)
                    builderDao.deletePagesForProject(projectId)

                    insertParsedHierarchyIntoProject(
                        targetProjectId = projectId,
                        targetStorageId = currentProject.storageId,
                        parsed = parsed,
                        assignNewPageKeys = false
                    )
                    updatedProjectEntity
                }

                // Cleanup rollback dirs once DB commit succeeds
                iconBackupDir.deleteRecursively()
                mediaBackupDir.deleteRecursively()
                fileStorage.writeProjectMetadata(restoredProject.toAppProject())
                onProgress?.invoke(1f, "done")
                BackupOperationResult.Success(recoveryRecord)
            } catch (t: Throwable) {
                // Roll back swapped filesystem directories on DB/IO failure
                if (iconSwapped) {
                    rollbackDirectory(
                        activeDir = File(projectDir, ProjectFileStorage.ICON_DIR_NAME),
                        rollbackDir = iconBackupDir
                    )
                }
                if (mediaSwapped) {
                    rollbackDirectory(
                        activeDir = File(projectDir, ProjectMediaStorage.MEDIA_DIR_NAME),
                        rollbackDir = mediaBackupDir
                    )
                }
                iconStage?.deleteRecursively()
                mediaStage?.deleteRecursively()
                throw t
            }
        } catch (e: ArchiveException) {
            BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
        } catch (t: Throwable) {
            BackupOperationResult.Failure(t)
        } finally {
            extractDir.deleteRecursively()
        }
    }

    override suspend fun exportProjectToUri(
        projectId: Long,
        targetUri: Uri,
        onProgress: ((Float, String) -> Unit)?
    ): BackupOperationResult<ArchiveManifest> = withContext(Dispatchers.IO) {
        try {
            val payload = loadPayload(projectId)
                ?: return@withContext BackupOperationResult.ProjectNotFound(projectId)
            val manifest = archiveManager.writeArchiveToUri(
                payload = payload,
                targetUri = targetUri,
                backupKind = BackupKind.MANUAL,
                onProgress = onProgress
            )
            BackupOperationResult.Success(manifest)
        } catch (e: ArchiveException) {
            BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
        } catch (t: Throwable) {
            BackupOperationResult.Failure(t)
        }
    }

    override suspend fun exportProjectToFile(
        projectId: Long,
        targetFile: File,
        onProgress: ((Float, String) -> Unit)?
    ): BackupOperationResult<ArchiveManifest> = withContext(Dispatchers.IO) {
        try {
            val payload = loadPayload(projectId)
                ?: return@withContext BackupOperationResult.ProjectNotFound(projectId)
            val manifest = archiveManager.writeArchiveToFile(
                payload = payload,
                targetFile = targetFile,
                backupKind = BackupKind.MANUAL,
                onProgress = onProgress
            )
            BackupOperationResult.Success(manifest)
        } catch (e: ArchiveException) {
            BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
        } catch (t: Throwable) {
            BackupOperationResult.Failure(t)
        }
    }

    override suspend fun inspectImportUri(uri: Uri): BackupOperationResult<ImportPreviewInfo> =
        withContext(Dispatchers.IO) {
            var stagedFile: File? = null
            try {
                stagedFile = archiveManager.copyUriToStagingFile(uri)
                val result = inspectStagedFile(stagedFile)
                if (result !is BackupOperationResult.Success && result !is BackupOperationResult.Conflict) {
                    stagedFile.delete()
                }
                result
            } catch (e: ArchiveException) {
                stagedFile?.delete()
                BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
            } catch (t: Throwable) {
                stagedFile?.delete()
                BackupOperationResult.Failure(t)
            }
        }

    override suspend fun inspectImportFile(archiveFile: File): BackupOperationResult<ImportPreviewInfo> =
        withContext(Dispatchers.IO) {
            val stagingCopy = File(
                archiveManager.createExtractTempDir("inspect"),
                "candidate.${ProjectArchiveManager.ARCHIVE_EXTENSION}"
            )
            try {
                stagingCopy.parentFile?.mkdirs()
                archiveFile.copyTo(stagingCopy, overwrite = true)
                val result = inspectStagedFile(stagingCopy)
                if (result !is BackupOperationResult.Success && result !is BackupOperationResult.Conflict) {
                    stagingCopy.delete()
                    stagingCopy.parentFile?.deleteRecursively()
                }
                result
            } catch (e: ArchiveException) {
                stagingCopy.delete()
                stagingCopy.parentFile?.deleteRecursively()
                BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
            } catch (t: Throwable) {
                stagingCopy.delete()
                stagingCopy.parentFile?.deleteRecursively()
                BackupOperationResult.Failure(t)
            }
        }

    private suspend fun inspectStagedFile(stagedFile: File): BackupOperationResult<ImportPreviewInfo> {
        val manifest = archiveManager.readManifestOnly(stagedFile)
        val byPkg = projectDao.getProjectByPackageName(manifest.packageName)
        val byStorage = if (manifest.storageId.isNotBlank()) {
            projectDao.getProjectByStorageId(manifest.storageId)
        } else null
        val conflict = byPkg ?: byStorage

        val preview = ImportPreviewInfo(
            tempArchivePath = stagedFile.absolutePath,
            manifest = manifest,
            conflictingProjectId = conflict?.id,
            conflictingProjectName = conflict?.name,
            conflictByPackageName = byPkg != null,
            conflictByStorageId = byStorage != null,
            archiveSizeBytes = stagedFile.length()
        )
        return if (conflict != null) {
            BackupOperationResult.Conflict(preview)
        } else {
            BackupOperationResult.Success(preview)
        }
    }

    override suspend fun importFromStagedPreview(
        preview: ImportPreviewInfo,
        conflictPolicy: ImportConflictPolicy,
        onProgress: ((Float, String) -> Unit)?
    ): BackupOperationResult<AppProject> = withContext(Dispatchers.IO) {
        val archiveFile = File(preview.tempArchivePath)
        if (!archiveFile.exists()) {
            return@withContext BackupOperationResult.ValidationError(
                ArchiveValidationError.MISSING_REQUIRED_FILE,
                "Staged import archive no longer exists"
            )
        }
        if (preview.hasConflict && conflictPolicy == ImportConflictPolicy.ABORT) {
            return@withContext BackupOperationResult.Conflict(preview)
        }

        val extractDir = archiveManager.createExtractTempDir("import")
        val newStorageId = UUID.randomUUID().toString()
        val newProjectDir = fileStorage.getProjectDirectory(newStorageId)
        var createdDir = false

        try {
            onProgress?.invoke(0.15f, "validate")
            val parsed = archiveManager.extractAndValidateArchive(archiveFile, extractDir, onProgress)

            val origPkg = parsed.projectJson.optString("packageName", "").trim().lowercase()
            val finalPkg = ensureUniquePackageName(origPkg)
            val origName = parsed.projectJson.optString("name", "پروژه واردشده").trim()
            val finalName = if (preview.hasConflict) "$origName (واردشده)" else origName

            onProgress?.invoke(0.55f, "copy_assets")
            newProjectDir.mkdirs()
            createdDir = true

            val extractedIcons = File(parsed.extractedDir, "icons")
            if (extractedIcons.exists() && extractedIcons.isDirectory) {
                extractedIcons.copyRecursively(
                    File(newProjectDir, ProjectFileStorage.ICON_DIR_NAME),
                    overwrite = true
                )
            } else {
                // Regenerate fallback preset icon if archive had no icon folder
                fileStorage.writePresetIconAssets(
                    storageId = newStorageId,
                    iconKey = ProjectIconKey.fromKey(parsed.projectJson.optString("iconKey", "")),
                    backgroundHex = parsed.projectJson.optString("adaptiveBgHex", "#0F4C81")
                )
            }

            val extractedMedia = File(parsed.extractedDir, "media")
            if (extractedMedia.exists() && extractedMedia.isDirectory) {
                extractedMedia.copyRecursively(
                    File(newProjectDir, ProjectMediaStorage.MEDIA_DIR_NAME),
                    overwrite = true
                )
            }

            val hasIcon512 = File(
                newProjectDir,
                "${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ICON_512_FILENAME}"
            ).exists()
            val hasOriginal = File(
                newProjectDir,
                "${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ORIGINAL_ICON_FILENAME}"
            ).exists()
            val hasProfile512 = File(
                newProjectDir,
                "${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_512_FILENAME}"
            ).exists()
            val hasProfileOrig = File(
                newProjectDir,
                "${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_ORIGINAL_FILENAME}"
            ).exists()

            val now = System.currentTimeMillis()
            onProgress?.invoke(0.8f, "database")
            val savedEntity = database.withTransaction {
                val projectEntity = ProjectEntity(
                    storageId = newStorageId,
                    name = finalName,
                    packageName = finalPkg,
                    iconKey = parsed.projectJson.optString("iconKey", ProjectIconKey.BLOCKS.key),
                    iconType = parsed.projectJson.optString("iconType", ProjectIconType.PRESET.key),
                    iconFilePath = if (hasIcon512) {
                        "${ProjectFileStorage.PROJECTS_DIR_NAME}/$newStorageId/${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ICON_512_FILENAME}"
                    } else null,
                    originalIconPath = if (hasOriginal) {
                        "${ProjectFileStorage.PROJECTS_DIR_NAME}/$newStorageId/${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ORIGINAL_ICON_FILENAME}"
                    } else null,
                    adaptiveBgHex = parsed.projectJson.optString("adaptiveBgHex", "#0F4C81"),
                    createdAtEpochMillis = parsed.projectJson.optLong("createdAtEpochMillis", now).takeIf { it > 0L } ?: now,
                    lastModifiedEpochMillis = now,
                    iconVersion = parsed.projectJson.optInt("iconVersion", 1).coerceAtLeast(1),
                    profileImagePath = if (hasProfile512) {
                        "${ProjectFileStorage.PROJECTS_DIR_NAME}/$newStorageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_512_FILENAME}"
                    } else null,
                    profileImageOriginalPath = if (hasProfileOrig) {
                        "${ProjectFileStorage.PROJECTS_DIR_NAME}/$newStorageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/${ProjectFileStorage.PROFILE_DIR_NAME}/${ProjectFileStorage.PROFILE_ORIGINAL_FILENAME}"
                    } else null,
                    splashConfigJson = com.example.models.SplashConfigCodec.fromArchiveJson(
                        rawJson = parsed.projectJson.optStringOrNull("splashConfigJson"),
                        targetStorageId = newStorageId
                    )
                )
                val insertedProjectId = projectDao.insertProject(projectEntity)
                insertParsedHierarchyIntoProject(
                    targetProjectId = insertedProjectId,
                    targetStorageId = newStorageId,
                    parsed = parsed,
                    assignNewPageKeys = true
                )
                projectEntity.copy(id = insertedProjectId)
            }

            val domainProject = savedEntity.toAppProject()
            fileStorage.writeProjectMetadata(domainProject)
            onProgress?.invoke(1f, "done")
            BackupOperationResult.Success(domainProject)
        } catch (e: ArchiveException) {
            if (createdDir) newProjectDir.deleteRecursively()
            BackupOperationResult.ValidationError(e.error, e.message.orEmpty())
        } catch (t: Throwable) {
            if (createdDir) newProjectDir.deleteRecursively()
            BackupOperationResult.Failure(t)
        } finally {
            extractDir.deleteRecursively()
            discardImportPreview(preview)
        }
    }

    override fun discardImportPreview(preview: ImportPreviewInfo) {
        archiveManager.cleanupTempPath(preview.tempArchivePath)
        val parent = File(preview.tempArchivePath).parentFile
        if (parent != null && parent.name.startsWith("inspect_")) {
            archiveManager.cleanupTempPath(parent.absolutePath)
        }
    }

    private suspend fun insertParsedHierarchyIntoProject(
        targetProjectId: Long,
        targetStorageId: String,
        parsed: ParsedArchiveData,
        assignNewPageKeys: Boolean
    ) {
        val pageIdMap = mutableMapOf<Long, Long>()
        val pageKeyMap = mutableMapOf<String, String>()
        val buttonIdMap = mutableMapOf<Long, Long>()
        val listIdMap = mutableMapOf<Long, Long>()
        val listItemIdMap = mutableMapOf<Long, Long>()

        var hasHomePage = false
        val insertedPageEntities = mutableListOf<ProjectPageEntity>()

        for (i in 0 until parsed.pagesJson.length()) {
            val obj = parsed.pagesJson.getJSONObject(i)
            val oldPageId = obj.optLong("id", -(i + 1L))
            val oldPageKey = obj.optString("pageKey", "page_${UUID.randomUUID()}")
            val candidateKey = if (assignNewPageKeys || builderDao.getPageByKey(oldPageKey) != null) {
                "page_${UUID.randomUUID()}"
            } else {
                oldPageKey
            }
            val isHome = obj.optBoolean("isHomePage", false) && !hasHomePage
            if (isHome) hasHomePage = true

            val entity = ProjectPageEntity(
                pageKey = candidateKey,
                projectId = targetProjectId,
                name = obj.optString("name", "صفحه"),
                title = obj.optString("title", "صفحه"),
                iconKey = obj.optString("iconKey", "none"),
                displayOrder = obj.optInt("displayOrder", i),
                isHomePage = isHome,
                createdAtEpochMillis = obj.optLong("createdAtEpochMillis", System.currentTimeMillis()),
                lastModifiedEpochMillis = obj.optLong("lastModifiedEpochMillis", System.currentTimeMillis()),
                elementId = obj.optString("elementId", "").ifBlank { "" }
            )
            val newPageId = builderDao.insertPage(entity)
            pageIdMap[oldPageId] = newPageId
            pageKeyMap[oldPageKey] = candidateKey
            insertedPageEntities.add(entity.copy(id = newPageId))
        }

        // Guarantee at least one home page exists
        if (insertedPageEntities.isEmpty()) {
            val now = System.currentTimeMillis()
            val home = ProjectPageEntity(
                pageKey = "page_${UUID.randomUUID()}",
                projectId = targetProjectId,
                name = "صفحه اصلی",
                title = parsed.projectJson.optString("name", "صفحه اصلی"),
                iconKey = "home",
                displayOrder = 0,
                isHomePage = true,
                createdAtEpochMillis = now,
                lastModifiedEpochMillis = now
            )
            val newId = builderDao.insertPage(home)
            insertedPageEntities.add(home.copy(id = newId))
        } else if (!hasHomePage) {
            val first = insertedPageEntities.first()
            builderDao.markHomePage(targetProjectId, first.id, System.currentTimeMillis())
        }

        val fallbackPageId = insertedPageEntities.first().id

        // Insert Buttons
        for (i in 0 until parsed.buttonsJson.length()) {
            val obj = parsed.buttonsJson.getJSONObject(i)
            val oldBtnId = obj.optLong("id", -(i + 1L))
            val oldPageId = obj.optLong("pageId", -1L)
            val mappedPageId = pageIdMap[oldPageId] ?: fallbackPageId
            val oldTargetKey = obj.optString("targetPageKey", "").ifBlank { null }
            val mappedTargetKey = oldTargetKey?.let { pageKeyMap[it] }

            val newBtnId = builderDao.insertButton(
                ProjectButtonEntity(
                    projectId = targetProjectId,
                    pageId = mappedPageId,
                    name = obj.optString("name", "دکمه"),
                    displayText = obj.optString("displayText", "دکمه"),
                    backgroundColorHex = obj.optString("backgroundColorHex", "#0F4C81"),
                    textColorHex = obj.optString("textColorHex", "#FFFFFF"),
                    textSizeSp = obj.optInt("textSizeSp", 15),
                    widthDp = obj.optInt("widthDp", -1),
                    heightDp = obj.optInt("heightDp", 52),
                    cornerRadiusDp = obj.optInt("cornerRadiusDp", 14),
                    iconKey = obj.optString("iconKey", "none"),
                    targetPageKey = mappedTargetKey,
                    displayOrder = obj.optInt("displayOrder", i),
                    isEnabled = obj.optBoolean("isEnabled", true),
                    updatedAtEpochMillis = obj.optLong("updatedAtEpochMillis", System.currentTimeMillis()),
                    elementId = obj.optString("elementId", ""),
                    gradientJson = obj.optStringOrNull("gradientJson"),
                    iconColorHex = obj.optStringOrNull("iconColorHex"),
                    isPremium = obj.optBoolean("isPremium", false),
                    lockedBgColorHex = obj.optStringOrNull("lockedBgColorHex"),
                    lockedTextColorHex = obj.optStringOrNull("lockedTextColorHex"),
                    lockedMessage = obj.optStringOrNull("lockedMessage")
                )
            )
            buttonIdMap[oldBtnId] = newBtnId
        }

        // Insert Lists & Items
        for (i in 0 until parsed.listsJson.length()) {
            val obj = parsed.listsJson.getJSONObject(i)
            val oldListId = obj.optLong("id", -(i + 1L))
            val oldPageId = obj.optLong("pageId", -1L)
            val mappedPageId = pageIdMap[oldPageId] ?: fallbackPageId

            val newListId = builderDao.insertList(
                ProjectListEntity(
                    projectId = targetProjectId,
                    pageId = mappedPageId,
                    name = obj.optString("name", "فهرست"),
                    title = obj.optString("title", "فهرست"),
                    backgroundColorHex = obj.optString("backgroundColorHex", "#FFFFFF"),
                    textColorHex = obj.optString("textColorHex", "#141C24"),
                    textSizeSp = obj.optInt("textSizeSp", 15),
                    itemSpacingDp = obj.optInt("itemSpacingDp", 8),
                    displayOrder = obj.optInt("displayOrder", i),
                    isEnabled = obj.optBoolean("isEnabled", true),
                    updatedAtEpochMillis = obj.optLong("updatedAtEpochMillis", System.currentTimeMillis()),
                    elementId = obj.optString("elementId", ""),
                    gradientJson = obj.optStringOrNull("gradientJson"),
                    isPremium = obj.optBoolean("isPremium", false),
                    lockedBgColorHex = obj.optStringOrNull("lockedBgColorHex"),
                    lockedTextColorHex = obj.optStringOrNull("lockedTextColorHex"),
                    lockedMessage = obj.optStringOrNull("lockedMessage")
                )
            )
            listIdMap[oldListId] = newListId

            val itemsArr = obj.optJSONArray("items") ?: JSONArray()
            for (j in 0 until itemsArr.length()) {
                val itemObj = itemsArr.getJSONObject(j)
                val oldItemId = itemObj.optLong("id", -(j + 1L))
                val newItemId = builderDao.insertListItem(
                    ProjectListItemEntity(
                        listId = newListId,
                        projectId = targetProjectId,
                        title = itemObj.optString("title", ""),
                        subtitle = itemObj.optString("subtitle", ""),
                        displayOrder = itemObj.optInt("displayOrder", j),
                        elementId = itemObj.optString("elementId", "")
                    )
                )
                listItemIdMap[oldItemId] = newItemId
            }
        }

        // Insert Actions with exact ID & media path remapping
        for (i in 0 until parsed.actionsJson.length()) {
            val obj = parsed.actionsJson.getJSONObject(i)
            val sourceType = ActionSourceType.fromKey(obj.optString("sourceType", "button"))
            val oldSourceId = obj.optLong("sourceElementId", -1L)
            val newSourceId = when (sourceType) {
                ActionSourceType.BUTTON -> buttonIdMap[oldSourceId]
                ActionSourceType.LIST_ITEM -> listItemIdMap[oldSourceId]
            } ?: continue

            val actionType = ActionType.fromKey(obj.optString("actionType", "")) ?: continue
            val rawConfigJson = obj.optString("configJson", "{}")
            val decodedConfig = ActionConfigCodec.decode(actionType, rawConfigJson) ?: continue

            val archiveMediaRel = obj.optString("mediaArchivePath", "").ifBlank { null }
            val rewrittenMediaPath = archiveMediaRel?.let { rel ->
                if (rel.startsWith("media/")) {
                    "${ProjectFileStorage.PROJECTS_DIR_NAME}/$targetStorageId/$rel"
                } else {
                    rel
                }
            }

            val remappedConfig = when (decodedConfig) {
                is ActionConfig.ShowVideo -> decodedConfig.copy(
                    mediaRelativePath = rewrittenMediaPath ?: decodedConfig.mediaRelativePath
                )
                is ActionConfig.ShowImage -> decodedConfig.copy(
                    mediaRelativePath = rewrittenMediaPath ?: decodedConfig.mediaRelativePath
                )
                is ActionConfig.PlayMusic -> decodedConfig.copy(
                    mediaRelativePath = rewrittenMediaPath ?: decodedConfig.mediaRelativePath
                )
                is ActionConfig.OpenPage -> {
                    val newTargetPageId = pageIdMap[decodedConfig.targetPageId] ?: continue
                    val newTargetPageKey = decodedConfig.targetPageKey?.let { pageKeyMap[it] }
                    decodedConfig.copy(
                        targetPageId = newTargetPageId,
                        targetPageKey = newTargetPageKey
                    )
                }
                is ActionConfig.OpenList -> {
                    val newTargetListId = listIdMap[decodedConfig.targetListId] ?: continue
                    decodedConfig.copy(targetListId = newTargetListId)
                }
                is ActionConfig.ShowMessage,
                is ActionConfig.OpenUrl,
                is ActionConfig.ContactUs -> decodedConfig
            }

            actionDao.insertAction(
                ElementActionEntity(
                    projectId = targetProjectId,
                    sourceType = sourceType.key,
                    sourceElementId = newSourceId,
                    actionType = actionType.key,
                    configJson = ActionConfigCodec.encode(remappedConfig),
                    mediaRelativePath = remappedConfig.mediaRelativePathOrNull,
                    targetPageId = remappedConfig.targetPageIdOrNull,
                    targetListId = remappedConfig.targetListIdOrNull,
                    createdAtEpochMillis = obj.optLong("createdAtEpochMillis", System.currentTimeMillis()),
                    lastModifiedEpochMillis = obj.optLong("lastModifiedEpochMillis", System.currentTimeMillis())
                )
            )
        }
    }

    private suspend fun ensureUniquePackageName(basePkg: String): String {
        val cleaned = basePkg.trim().lowercase()
            .ifBlank { "com.barnamehsaz.imported" }
        if (projectDao.countByPackageName(cleaned) == 0) return cleaned
        var suffix = 1
        while (suffix < 1000) {
            val candidate = "$cleaned.copy$suffix"
            if (projectDao.countByPackageName(candidate) == 0) return candidate
            suffix++
        }
        return "$cleaned.copy${UUID.randomUUID().toString().take(4)}"
    }

    private suspend fun loadPayload(projectId: Long): ProjectArchivePayload? {
        val project = projectDao.getProjectById(projectId) ?: return null
        val pages = builderDao.getPagesForProject(projectId)
        val buttons = builderDao.getButtonsForProject(projectId)
        val lists = builderDao.getListsWithItemsForProject(projectId)
        val actions = actionDao.getActionsForProject(projectId)
        return ProjectArchivePayload(project, pages, buttons, lists, actions)
    }

    private fun resolveSafeBackupFile(storageId: String, fileName: String): File? {
        if (fileName.isBlank() || fileName.contains('/') || fileName.contains('\\') || fileName.contains("..")) {
            return null
        }
        if (!fileName.endsWith(".${ProjectArchiveManager.ARCHIVE_EXTENSION}")) return null
        val backupsDir = File(
            fileStorage.getProjectDirectory(storageId),
            ProjectBackupManager.BACKUPS_DIR_NAME
        ).canonicalFile
        val candidate = File(backupsDir, fileName).canonicalFile
        return candidate.takeIf { it.path.startsWith(backupsDir.path + File.separator) }
    }

    private fun stageDirectoryIfPresent(sourceDir: File, parentDir: File, prefix: String): File? {
        if (!sourceDir.exists() || !sourceDir.isDirectory) return null
        parentDir.mkdirs()
        val stage = File(parentDir, "${prefix}_${UUID.randomUUID()}")
        sourceDir.copyRecursively(stage, overwrite = true)
        return stage
    }

    private fun swapDirectoryWithRollback(activeDir: File, stagedDir: File, rollbackDir: File) {
        if (activeDir.exists()) {
            if (!activeDir.renameTo(rollbackDir)) {
                activeDir.copyRecursively(rollbackDir, overwrite = true)
                activeDir.deleteRecursively()
            }
        }
        if (!stagedDir.renameTo(activeDir)) {
            stagedDir.copyRecursively(activeDir, overwrite = true)
            stagedDir.deleteRecursively()
        }
    }

    private fun rollbackDirectory(activeDir: File, rollbackDir: File) {
        if (activeDir.exists()) activeDir.deleteRecursively()
        if (rollbackDir.exists()) {
            if (!rollbackDir.renameTo(activeDir)) {
                rollbackDir.copyRecursively(activeDir, overwrite = true)
                rollbackDir.deleteRecursively()
            }
        }
    }

    private fun pruneBackupsByPrefix(backupsDir: File, prefix: String, keepLatest: Int): Int {
        val files = backupsDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith(prefix) &&
                file.name.endsWith(".${ProjectArchiveManager.ARCHIVE_EXTENSION}")
        }?.sortedByDescending { it.lastModified() } ?: return 0

        if (files.size <= keepLatest) return 0
        var deleted = 0
        files.drop(keepLatest).forEach {
            if (it.delete()) deleted++
        }
        return deleted
    }

    private fun manifestToRecord(file: File, manifest: ArchiveManifest): BackupRecord = BackupRecord(
        fileName = file.name,
        absolutePath = file.absolutePath,
        kind = manifest.backupKind,
        createdAtEpochMillis = manifest.createdAtEpochMillis.takeIf { it > 0L } ?: file.lastModified(),
        sizeBytes = file.length(),
        pagesCount = manifest.pagesCount,
        buttonsCount = manifest.buttonsCount,
        listsCount = manifest.listsCount,
        actionsCount = manifest.actionsCount,
        mediaCount = manifest.mediaCount,
        archiveVersion = manifest.archiveVersion,
        dataSchemaVersion = manifest.dataSchemaVersion,
        isValidArchive = true
    )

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

    private fun org.json.JSONObject.optStringOrNull(key: String): String? {
        if (isNull(key)) return null
        return optString(key, "").takeIf { it.isNotBlank() }
    }

    companion object {
        const val AUTO_PREFIX = "auto_backup_"
        const val MANUAL_PREFIX = "full_backup_"
        const val RECOVERY_PREFIX = "recovery_backup_"
        const val MAX_AUTO_ARCHIVES = 5
    }
}
