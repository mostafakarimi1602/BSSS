package com.example.data

import android.net.Uri
import androidx.room.withTransaction
import com.example.models.ActionConfig
import com.example.models.ActionConfigCodec
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.ActionValidationError
import com.example.models.ActionValidator
import com.example.models.ElementAction
import com.example.models.EmailValidator
import com.example.models.GradientStyleCodec
import com.example.models.MediaKind
import com.example.models.ProjectList
import com.example.models.ProjectPage
import com.example.storage.ActionDao
import com.example.storage.AppDatabase
import com.example.storage.BuilderDao
import com.example.storage.ElementActionEntity
import com.example.storage.ImportedMediaAsset
import com.example.storage.ProjectDao
import com.example.storage.ProjectMediaStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.io.InputStream

data class SaveActionRequest(
    val projectId: Long,
    val sourceType: ActionSourceType,
    val sourceElementId: Long,
    val config: ActionConfig
)

sealed interface RuntimeActionResolution {
    data class OpenVideo(val file: File, val displayName: String) : RuntimeActionResolution
    data class OpenImage(val file: File, val displayName: String) : RuntimeActionResolution
    data class PlayAudio(val file: File, val displayName: String) : RuntimeActionResolution
    data class ShowMessageDialog(val title: String, val body: String) : RuntimeActionResolution
    data class NavigateToList(val list: ProjectList) : RuntimeActionResolution
    data class NavigateToPage(val page: ProjectPage) : RuntimeActionResolution
    data class OpenExternalUrl(val url: String) : RuntimeActionResolution
    data class OpenContactUs(
        val recipientEmail: String,
        val subject: String,
        val introMessage: String
    ) : RuntimeActionResolution
    data class Error(val reason: RuntimeActionError) : RuntimeActionResolution
}

enum class RuntimeActionError {
    MISSING_MEDIA,
    INVALID_MEDIA_PATH,
    INVALID_URL,
    INVALID_EMAIL,
    INVALID_MESSAGE,
    DESTINATION_PAGE_NOT_FOUND,
    DESTINATION_LIST_NOT_FOUND,
    CROSS_PROJECT_REFERENCE,
    PROJECT_NOT_FOUND
}

interface ActionRepository {
    fun observeActionsForProject(projectId: Long): Flow<List<ElementAction>>
    suspend fun getActionsForProject(projectId: Long): List<ElementAction>
    suspend fun getActionForSource(
        projectId: Long,
        sourceType: ActionSourceType,
        sourceElementId: Long
    ): ElementAction?
    suspend fun saveAction(request: SaveActionRequest): ProjectOperationResult<ElementAction>
    suspend fun deleteActionForSource(
        projectId: Long,
        sourceType: ActionSourceType,
        sourceElementId: Long
    ): ProjectOperationResult<Unit>
    suspend fun deleteActionById(actionId: Long): ProjectOperationResult<Unit>
    suspend fun importMediaFromUri(
        projectId: Long,
        kind: MediaKind,
        uri: Uri
    ): ProjectOperationResult<ImportedMediaAsset>
    suspend fun importMediaFromStream(
        projectId: Long,
        kind: MediaKind,
        inputStream: InputStream,
        displayName: String,
        mimeType: String? = null,
        extension: String = kind.defaultExtension
    ): ProjectOperationResult<ImportedMediaAsset>
    suspend fun resolveMediaFile(projectId: Long, relativePath: String?): File?
    suspend fun resolveRuntimeAction(action: ElementAction): RuntimeActionResolution
}

class LocalActionRepository(
    private val database: AppDatabase,
    private val projectDao: ProjectDao,
    private val builderDao: BuilderDao,
    private val actionDao: ActionDao,
    private val mediaStorage: ProjectMediaStorage
) : ActionRepository {

    override fun observeActionsForProject(projectId: Long): Flow<List<ElementAction>> =
        actionDao.observeActionsForProject(projectId).map { entities ->
            entities.mapNotNull { it.toDomainModelOrNull() }
        }

    override suspend fun getActionsForProject(projectId: Long): List<ElementAction> =
        actionDao.getActionsForProject(projectId).mapNotNull { it.toDomainModelOrNull() }

    override suspend fun getActionForSource(
        projectId: Long,
        sourceType: ActionSourceType,
        sourceElementId: Long
    ): ElementAction? = actionDao.getActionForSource(
        projectId = projectId,
        sourceType = sourceType.key,
        sourceElementId = sourceElementId
    )?.toDomainModelOrNull()

    override suspend fun saveAction(
        request: SaveActionRequest
    ): ProjectOperationResult<ElementAction> = try {
        val validationError = ActionValidator.validate(request.config)
        if (validationError != ActionValidationError.NONE) {
            return ProjectOperationResult.ValidationError("Action validation failed: $validationError")
        }

        val now = System.currentTimeMillis()
        var oldMediaToMaybeDelete: String? = null
        var projectStorageId = ""

        val saved = database.withTransaction {
            val project = projectDao.getProjectById(request.projectId)
                ?: throw MissingProjectException()
            projectStorageId = project.storageId

            // Verify source element belongs to this project
            verifySourceElementOwnership(request.projectId, request.sourceType, request.sourceElementId)

            // Verify action config references belong strictly to this project
            val normalizedConfig = validateAndNormalizeConfig(project.id, project.storageId, request.config)

            val existing = actionDao.getActionForSource(
                projectId = request.projectId,
                sourceType = request.sourceType.key,
                sourceElementId = request.sourceElementId
            )

            val newMediaPath = normalizedConfig.mediaRelativePathOrNull
            if (existing?.mediaRelativePath != null && existing.mediaRelativePath != newMediaPath) {
                oldMediaToMaybeDelete = existing.mediaRelativePath
            }

            val actionType = actionTypeFor(normalizedConfig)
            val configJson = ActionConfigCodec.encode(normalizedConfig)

            val entity = if (existing == null) {
                ElementActionEntity(
                    projectId = request.projectId,
                    sourceType = request.sourceType.key,
                    sourceElementId = request.sourceElementId,
                    actionType = actionType.key,
                    configJson = configJson,
                    mediaRelativePath = newMediaPath,
                    targetPageId = normalizedConfig.targetPageIdOrNull,
                    targetListId = normalizedConfig.targetListIdOrNull,
                    createdAtEpochMillis = now,
                    lastModifiedEpochMillis = now
                )
            } else {
                existing.copy(
                    actionType = actionType.key,
                    configJson = configJson,
                    mediaRelativePath = newMediaPath,
                    targetPageId = normalizedConfig.targetPageIdOrNull,
                    targetListId = normalizedConfig.targetListIdOrNull,
                    lastModifiedEpochMillis = now
                )
            }

            val id = if (existing == null) {
                actionDao.insertAction(entity)
            } else {
                actionDao.updateAction(entity)
                existing.id
            }

            builderDao.touchProjectModifiedAt(request.projectId, now)
            entity.copy(id = id).toDomainModelOrNull()
                ?: throw ValidationFailureException("Failed to decode saved action")
        }

        // Safely clean up unreferenced media file after transaction commits
        val candidateOld = oldMediaToMaybeDelete
        if (candidateOld != null && projectStorageId.isNotBlank()) {
            cleanupMediaIfUnreferenced(request.projectId, projectStorageId, candidateOld)
        }

        ProjectOperationResult.Success(saved)
    } catch (_: MissingProjectException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun deleteActionForSource(
        projectId: Long,
        sourceType: ActionSourceType,
        sourceElementId: Long
    ): ProjectOperationResult<Unit> = try {
        var removedMediaPath: String? = null
        var storageId: String? = null

        database.withTransaction {
            val project = projectDao.getProjectById(projectId) ?: return@withTransaction
            storageId = project.storageId
            val existing = actionDao.getActionForSource(projectId, sourceType.key, sourceElementId)
                ?: return@withTransaction
            removedMediaPath = existing.mediaRelativePath
            actionDao.deleteAction(existing)
            builderDao.touchProjectModifiedAt(projectId, System.currentTimeMillis())
        }

        if (removedMediaPath != null && !storageId.isNullOrBlank()) {
            cleanupMediaIfUnreferenced(projectId, storageId!!, removedMediaPath!!)
        }
        ProjectOperationResult.Success(Unit)
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun deleteActionById(actionId: Long): ProjectOperationResult<Unit> = try {
        var removedMediaPath: String? = null
        var projectId = 0L
        var storageId: String? = null

        database.withTransaction {
            val existing = actionDao.getActionById(actionId) ?: return@withTransaction
            projectId = existing.projectId
            storageId = projectDao.getProjectById(projectId)?.storageId
            removedMediaPath = existing.mediaRelativePath
            actionDao.deleteAction(existing)
            builderDao.touchProjectModifiedAt(projectId, System.currentTimeMillis())
        }

        if (removedMediaPath != null && !storageId.isNullOrBlank()) {
            cleanupMediaIfUnreferenced(projectId, storageId!!, removedMediaPath!!)
        }
        ProjectOperationResult.Success(Unit)
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun importMediaFromUri(
        projectId: Long,
        kind: MediaKind,
        uri: Uri
    ): ProjectOperationResult<ImportedMediaAsset> = try {
        val project = projectDao.getProjectById(projectId)
            ?: return ProjectOperationResult.ProjectNotFound
        val asset = mediaStorage.importFromUri(project.storageId, kind, uri)
        ProjectOperationResult.Success(asset)
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun importMediaFromStream(
        projectId: Long,
        kind: MediaKind,
        inputStream: InputStream,
        displayName: String,
        mimeType: String?,
        extension: String
    ): ProjectOperationResult<ImportedMediaAsset> = try {
        val project = projectDao.getProjectById(projectId)
            ?: return ProjectOperationResult.ProjectNotFound
        val asset = mediaStorage.importFromStream(
            storageId = project.storageId,
            kind = kind,
            inputStream = inputStream,
            displayName = displayName,
            mimeType = mimeType,
            extension = extension
        )
        ProjectOperationResult.Success(asset)
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun resolveMediaFile(projectId: Long, relativePath: String?): File? {
        val project = projectDao.getProjectById(projectId) ?: return null
        return mediaStorage.resolveSafeMediaFile(project.storageId, relativePath)
    }

    override suspend fun resolveRuntimeAction(action: ElementAction): RuntimeActionResolution {
        val project = projectDao.getProjectById(action.projectId)
            ?: return RuntimeActionResolution.Error(RuntimeActionError.PROJECT_NOT_FOUND)

        return when (val c = action.config) {
            is ActionConfig.ShowVideo -> {
                if (!ActionValidator.isSafeMediaRelativePath(c.mediaRelativePath)) {
                    return RuntimeActionResolution.Error(RuntimeActionError.INVALID_MEDIA_PATH)
                }
                val file = mediaStorage.resolveSafeMediaFile(project.storageId, c.mediaRelativePath)
                    ?: return RuntimeActionResolution.Error(RuntimeActionError.MISSING_MEDIA)
                RuntimeActionResolution.OpenVideo(file, c.displayName.ifBlank { file.name })
            }

            is ActionConfig.ShowImage -> {
                if (!ActionValidator.isSafeMediaRelativePath(c.mediaRelativePath)) {
                    return RuntimeActionResolution.Error(RuntimeActionError.INVALID_MEDIA_PATH)
                }
                val file = mediaStorage.resolveSafeMediaFile(project.storageId, c.mediaRelativePath)
                    ?: return RuntimeActionResolution.Error(RuntimeActionError.MISSING_MEDIA)
                RuntimeActionResolution.OpenImage(file, c.displayName.ifBlank { file.name })
            }

            is ActionConfig.PlayMusic -> {
                if (!ActionValidator.isSafeMediaRelativePath(c.mediaRelativePath)) {
                    return RuntimeActionResolution.Error(RuntimeActionError.INVALID_MEDIA_PATH)
                }
                val file = mediaStorage.resolveSafeMediaFile(project.storageId, c.mediaRelativePath)
                    ?: return RuntimeActionResolution.Error(RuntimeActionError.MISSING_MEDIA)
                RuntimeActionResolution.PlayAudio(file, c.displayName.ifBlank { file.name })
            }

            is ActionConfig.ShowMessage -> {
                if (c.title.isBlank() || c.body.isBlank()) {
                    RuntimeActionResolution.Error(RuntimeActionError.INVALID_MESSAGE)
                } else {
                    RuntimeActionResolution.ShowMessageDialog(c.title, c.body)
                }
            }

            is ActionConfig.OpenList -> {
                val listWithItems = builderDao.getListWithItemsById(c.targetListId)
                    ?: return RuntimeActionResolution.Error(RuntimeActionError.DESTINATION_LIST_NOT_FOUND)
                if (listWithItems.list.projectId != project.id) {
                    return RuntimeActionResolution.Error(RuntimeActionError.CROSS_PROJECT_REFERENCE)
                }
                RuntimeActionResolution.NavigateToList(
                    ProjectList(
                        id = listWithItems.list.id,
                        projectId = listWithItems.list.projectId,
                        pageId = listWithItems.list.pageId,
                        name = listWithItems.list.name,
                        title = listWithItems.list.title,
                        backgroundColorHex = listWithItems.list.backgroundColorHex,
                        textColorHex = listWithItems.list.textColorHex,
                        textSizeSp = listWithItems.list.textSizeSp,
                        itemSpacingDp = listWithItems.list.itemSpacingDp,
                        displayOrder = listWithItems.list.displayOrder,
                        isEnabled = listWithItems.list.isEnabled,
                        items = listWithItems.items.sortedBy { it.displayOrder }.map { item ->
                            com.example.models.ProjectListItem(
                                id = item.id,
                                listId = item.listId,
                                projectId = item.projectId,
                                title = item.title,
                                subtitle = item.subtitle,
                                displayOrder = item.displayOrder,
                                elementId = item.elementId
                            )
                        },
                        updatedAtEpochMillis = listWithItems.list.updatedAtEpochMillis,
                        elementId = listWithItems.list.elementId,
                        gradientStyle = GradientStyleCodec.decode(listWithItems.list.gradientJson),
                        isPremium = listWithItems.list.isPremium,
                        lockedBgColorHex = listWithItems.list.lockedBgColorHex,
                        lockedTextColorHex = listWithItems.list.lockedTextColorHex,
                        lockedMessage = listWithItems.list.lockedMessage
                    )
                )
            }

            is ActionConfig.OpenPage -> {
                val page = builderDao.getPageById(c.targetPageId)
                    ?: c.targetPageKey?.let { builderDao.getPageByKey(it) }
                    ?: return RuntimeActionResolution.Error(RuntimeActionError.DESTINATION_PAGE_NOT_FOUND)
                if (page.projectId != project.id) {
                    return RuntimeActionResolution.Error(RuntimeActionError.CROSS_PROJECT_REFERENCE)
                }
                RuntimeActionResolution.NavigateToPage(
                    ProjectPage(
                        id = page.id,
                        pageKey = page.pageKey,
                        projectId = page.projectId,
                        name = page.name,
                        title = page.title,
                        iconKey = com.example.models.PageIconKey.fromKey(page.iconKey),
                        displayOrder = page.displayOrder,
                        isHomePage = page.isHomePage,
                        createdAtEpochMillis = page.createdAtEpochMillis,
                        lastModifiedEpochMillis = page.lastModifiedEpochMillis,
                        elementId = page.elementId
                    )
                )
            }

            is ActionConfig.OpenUrl -> {
                if (!ActionValidator.isValidHttpUrl(c.url)) {
                    RuntimeActionResolution.Error(RuntimeActionError.INVALID_URL)
                } else {
                    RuntimeActionResolution.OpenExternalUrl(c.url.trim())
                }
            }

            is ActionConfig.ContactUs -> {
                if (!EmailValidator.isValid(c.recipientEmail)) {
                    RuntimeActionResolution.Error(RuntimeActionError.INVALID_EMAIL)
                } else {
                    RuntimeActionResolution.OpenContactUs(
                        recipientEmail = c.recipientEmail.trim(),
                        subject = c.subject.trim(),
                        introMessage = c.introMessage.trim()
                    )
                }
            }
        }
    }

    private suspend fun verifySourceElementOwnership(
        projectId: Long,
        sourceType: ActionSourceType,
        sourceElementId: Long
    ) {
        when (sourceType) {
            ActionSourceType.BUTTON -> {
                val btn = builderDao.getButtonById(sourceElementId)
                    ?: throw ValidationFailureException("Source button not found")
                if (btn.projectId != projectId) {
                    throw ValidationFailureException("Source button belongs to another project")
                }
            }
            ActionSourceType.LIST_ITEM -> {
                val lists = builderDao.getListsWithItemsForProject(projectId)
                val ownsItem = lists.any { lwi -> lwi.items.any { it.id == sourceElementId } }
                if (!ownsItem) {
                    throw ValidationFailureException("Source list item not found in project")
                }
            }
        }
    }

    private suspend fun validateAndNormalizeConfig(
        projectId: Long,
        storageId: String,
        config: ActionConfig
    ): ActionConfig = when (config) {
        is ActionConfig.ShowVideo -> {
            ensureMediaInProject(storageId, config.mediaRelativePath)
            config
        }
        is ActionConfig.ShowImage -> {
            ensureMediaInProject(storageId, config.mediaRelativePath)
            config
        }
        is ActionConfig.PlayMusic -> {
            ensureMediaInProject(storageId, config.mediaRelativePath)
            config
        }
        is ActionConfig.ShowMessage -> config.copy(
            title = config.title.trim(),
            body = config.body.trim()
        )
        is ActionConfig.OpenList -> {
            val targetList = builderDao.getListById(config.targetListId)
                ?: throw ValidationFailureException("Destination list not found")
            if (targetList.projectId != projectId) {
                throw ValidationFailureException("Destination list belongs to another project")
            }
            config
        }
        is ActionConfig.OpenPage -> {
            val targetPage = builderDao.getPageById(config.targetPageId)
                ?: throw ValidationFailureException("Destination page not found")
            if (targetPage.projectId != projectId) {
                throw ValidationFailureException("Destination page belongs to another project")
            }
            config.copy(targetPageKey = targetPage.pageKey)
        }
        is ActionConfig.OpenUrl -> config.copy(url = config.url.trim())
        is ActionConfig.ContactUs -> config.copy(
            recipientEmail = config.recipientEmail.trim(),
            subject = config.subject.trim(),
            introMessage = config.introMessage.trim()
        )
    }

    private fun ensureMediaInProject(storageId: String, relativePath: String) {
        val expectedPrefix = "${com.example.storage.ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/"
        if (!ActionValidator.isSafeMediaRelativePath(relativePath) || !relativePath.startsWith(expectedPrefix)) {
            throw ValidationFailureException("Media reference belongs to another project or is unsafe")
        }
    }

    private suspend fun cleanupMediaIfUnreferenced(
        projectId: Long,
        storageId: String,
        relativePath: String
    ) {
        if (actionDao.countActionsReferencingMedia(projectId, relativePath) == 0) {
            mediaStorage.deleteMediaFile(storageId, relativePath)
        }
    }

    private class MissingProjectException : RuntimeException()
    private class ValidationFailureException(message: String) : RuntimeException(message)
}

fun actionTypeFor(config: ActionConfig): ActionType = when (config) {
    is ActionConfig.ShowVideo -> ActionType.SHOW_VIDEO
    is ActionConfig.ShowImage -> ActionType.SHOW_IMAGE
    is ActionConfig.PlayMusic -> ActionType.PLAY_MUSIC
    is ActionConfig.ShowMessage -> ActionType.SHOW_MESSAGE
    is ActionConfig.OpenList -> ActionType.OPEN_LIST
    is ActionConfig.OpenPage -> ActionType.OPEN_PAGE
    is ActionConfig.OpenUrl -> ActionType.OPEN_URL
    is ActionConfig.ContactUs -> ActionType.CONTACT_US
}

fun ElementActionEntity.toDomainModelOrNull(): ElementAction? {
    val type = ActionType.fromKey(actionType) ?: return null
    val decoded = ActionConfigCodec.decode(type, configJson) ?: return null
    return ElementAction(
        id = id,
        projectId = projectId,
        sourceType = ActionSourceType.fromKey(sourceType),
        sourceElementId = sourceElementId,
        actionType = type,
        config = decoded,
        createdAtEpochMillis = createdAtEpochMillis,
        lastModifiedEpochMillis = lastModifiedEpochMillis
    )
}
