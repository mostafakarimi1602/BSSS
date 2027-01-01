package com.example.data

import androidx.room.withTransaction
import com.example.models.ActionConfig
import com.example.models.ActionConfigCodec
import com.example.models.ActionSourceType
import com.example.models.BackgroundGradientStyle
import com.example.models.ButtonIconKey
import com.example.models.CanvasElement
import com.example.models.ColorHexUtils
import com.example.models.DeletePageElementStrategy
import com.example.models.GradientStyleCodec
import com.example.models.IdentifierValidationError
import com.example.models.IdentifierValidator
import com.example.models.MoveDirection
import com.example.models.PageIconKey
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.models.ProjectPage
import com.example.storage.ActionDao
import com.example.storage.AppDatabase
import com.example.storage.BackupSnapshotInfo
import com.example.storage.BuilderDao
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectButtonEntity
import com.example.storage.ProjectDao
import com.example.storage.ProjectEntity
import com.example.storage.ProjectListEntity
import com.example.storage.ProjectListItemEntity
import com.example.storage.ProjectListWithItems
import com.example.storage.ProjectMediaStorage
import com.example.storage.ProjectPageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.util.UUID
import kotlin.math.max

data class SavePageRequest(
    val id: Long? = null,
    val projectId: Long,
    val name: String,
    val title: String,
    val iconKey: PageIconKey = PageIconKey.NONE,
    val elementId: String = ""
)

data class DeletePageRequest(
    val pageId: Long,
    val replacementHomePageId: Long? = null,
    val elementStrategy: DeletePageElementStrategy = DeletePageElementStrategy.MOVE_TO_PAGE,
    val destinationPageId: Long? = null
)

data class SaveButtonRequest(
    val id: Long? = null,
    val projectId: Long,
    val pageId: Long,
    val name: String,
    val displayText: String,
    val backgroundColorHex: String,
    val textColorHex: String,
    val textSizeSp: Int,
    val widthDp: Int,
    val heightDp: Int,
    val cornerRadiusDp: Int,
    val iconKey: ButtonIconKey,
    val targetPageKey: String? = null,
    val isEnabled: Boolean,
    val elementId: String = "",
    val gradientStyle: BackgroundGradientStyle? = null,
    val customIconKey: String? = null,
    val iconColorHex: String? = null,
    val isPremium: Boolean = false,
    val lockedBgColorHex: String? = null,
    val lockedTextColorHex: String? = null,
    val lockedMessage: String? = null
)

data class SaveListItemInput(
    val title: String,
    val subtitle: String = "",
    val persistedId: Long? = null,
    val elementId: String = "",
    val actionConfig: ActionConfig? = null,
    val hasExplicitAction: Boolean = false
)

data class SaveListRequest(
    val id: Long? = null,
    val projectId: Long,
    val pageId: Long,
    val name: String,
    val title: String,
    val backgroundColorHex: String,
    val textColorHex: String,
    val textSizeSp: Int,
    val itemSpacingDp: Int,
    val isEnabled: Boolean,
    val items: List<SaveListItemInput>,
    val elementId: String = "",
    val gradientStyle: BackgroundGradientStyle? = null,
    val isPremium: Boolean = false,
    val lockedBgColorHex: String? = null,
    val lockedTextColorHex: String? = null,
    val lockedMessage: String? = null
)

interface BuilderRepository {
    fun observePagesForProject(projectId: Long): Flow<List<ProjectPage>>
    fun observeCanvasElements(projectId: Long): Flow<List<CanvasElement>>
    suspend fun getPageById(pageId: Long): ProjectPage?
    suspend fun getPageByKey(pageKey: String): ProjectPage?
    suspend fun getHomePage(projectId: Long): ProjectPage?
    suspend fun savePage(request: SavePageRequest): ProjectOperationResult<ProjectPage>
    suspend fun duplicatePage(pageId: Long): ProjectOperationResult<ProjectPage>
    suspend fun setHomePage(projectId: Long, pageId: Long): ProjectOperationResult<Unit>
    suspend fun movePage(projectId: Long, pageId: Long, direction: MoveDirection): ProjectOperationResult<Unit>
    suspend fun deletePage(request: DeletePageRequest): ProjectOperationResult<Unit>

    suspend fun getButtonById(buttonId: Long): ProjectButton?
    suspend fun getListById(listId: Long): ProjectList?
    suspend fun saveButton(request: SaveButtonRequest): ProjectOperationResult<ProjectButton>
    suspend fun duplicateButton(buttonId: Long): ProjectOperationResult<ProjectButton>
    suspend fun toggleButtonEnabled(buttonId: Long, enabled: Boolean): ProjectOperationResult<Unit>
    suspend fun deleteButton(buttonId: Long): ProjectOperationResult<Unit>
    suspend fun saveList(request: SaveListRequest): ProjectOperationResult<ProjectList>
    suspend fun duplicateList(listId: Long): ProjectOperationResult<ProjectList>
    suspend fun toggleListEnabled(listId: Long, enabled: Boolean): ProjectOperationResult<Unit>
    suspend fun deleteList(listId: Long): ProjectOperationResult<Unit>
    suspend fun moveElement(
        pageId: Long,
        elementKey: String,
        direction: MoveDirection
    ): ProjectOperationResult<Unit>
    suspend fun moveElementToPage(
        elementKey: String,
        targetPageId: Long
    ): ProjectOperationResult<Unit>
    suspend fun createBackupSnapshot(projectId: Long): ProjectOperationResult<BackupSnapshotInfo>
    suspend fun getLatestBackupTimestamp(projectId: Long): Long?
}

class LocalBuilderRepository(
    private val database: AppDatabase,
    private val projectDao: ProjectDao,
    private val builderDao: BuilderDao,
    private val backupManager: ProjectBackupManager,
    private val actionDao: ActionDao = database.actionDao(),
    private val mediaStorage: ProjectMediaStorage? = null
) : BuilderRepository {

    override fun observePagesForProject(projectId: Long): Flow<List<ProjectPage>> {
        return combine(
            builderDao.observePagesForProject(projectId),
            builderDao.observeButtonsForProject(projectId),
            builderDao.observeListsWithItemsForProject(projectId)
        ) { pageEntities, buttonEntities, listEntities ->
            val countsByPage = mutableMapOf<Long, Int>()
            buttonEntities.forEach { b ->
                countsByPage[b.pageId] = (countsByPage[b.pageId] ?: 0) + 1
            }
            listEntities.forEach { l ->
                countsByPage[l.list.pageId] = (countsByPage[l.list.pageId] ?: 0) + 1
            }
            pageEntities.map { entity ->
                entity.toDomainModel(elementCount = countsByPage[entity.id] ?: 0)
            }
        }
    }

    override fun observeCanvasElements(projectId: Long): Flow<List<CanvasElement>> {
        return combine(
            builderDao.observeButtonsForProject(projectId),
            builderDao.observeListsWithItemsForProject(projectId)
        ) { buttonEntities, listEntities ->
            val elements = ArrayList<CanvasElement>(buttonEntities.size + listEntities.size)
            buttonEntities.forEach { entity ->
                elements.add(CanvasElement.ButtonElement(entity.toDomainModel()))
            }
            listEntities.forEach { relation ->
                elements.add(CanvasElement.ListElement(relation.toDomainModel()))
            }
            elements.sortWith(
                compareBy<CanvasElement> { it.pageId }
                    .thenBy { it.displayOrder }
                    .thenBy { it.key }
            )
            elements
        }
    }

    override suspend fun getPageById(pageId: Long): ProjectPage? {
        return builderDao.getPageById(pageId)?.toDomainModel()
    }

    override suspend fun getPageByKey(pageKey: String): ProjectPage? {
        return builderDao.getPageByKey(pageKey)?.toDomainModel()
    }

    override suspend fun getHomePage(projectId: Long): ProjectPage? {
        return builderDao.getHomePageForProject(projectId)?.toDomainModel()
    }

    override suspend fun savePage(
        request: SavePageRequest
    ): ProjectOperationResult<ProjectPage> = try {
        val now = System.currentTimeMillis()
        val saved = database.withTransaction {
            val editingId = request.id
            if (editingId == null) {
                if (projectDao.getProjectById(request.projectId) == null) {
                    throw MissingElementException()
                }
                val existingPages = builderDao.getPagesForProject(request.projectId)
                val isFirstPage = existingPages.isEmpty()
                val nextOrder = (builderDao.getMaxPageOrder(request.projectId) ?: -1) + 1
                val resolvedElementId = resolveAndValidateElementId(
                    projectId = request.projectId,
                    requestedRaw = request.elementId,
                    excludePageId = null,
                    fallbackPrefix = "page"
                )
                val entity = ProjectPageEntity(
                    pageKey = "page_${UUID.randomUUID()}",
                    projectId = request.projectId,
                    name = request.name.trim(),
                    title = request.title.trim(),
                    iconKey = request.iconKey.key,
                    displayOrder = nextOrder,
                    isHomePage = isFirstPage,
                    createdAtEpochMillis = now,
                    lastModifiedEpochMillis = now,
                    elementId = resolvedElementId
                )
                val insertedId = builderDao.insertPage(entity)
                val finalElementId = if (resolvedElementId.isBlank()) {
                    IdentifierValidator.defaultFor("page", insertedId)
                } else {
                    resolvedElementId
                }
                val finalEntity = entity.copy(id = insertedId, elementId = finalElementId)
                if (resolvedElementId.isBlank()) {
                    builderDao.updatePage(finalEntity)
                }
                builderDao.touchProjectModifiedAt(request.projectId, now)
                finalEntity.toDomainModel()
            } else {
                val existing = builderDao.getPageById(editingId)
                    ?: throw MissingElementException()
                if (existing.projectId != request.projectId) {
                    throw ValidationFailureException("Page belongs to another project")
                }
                val resolvedElementId = if (request.elementId.isNotBlank()) {
                    resolveAndValidateElementId(
                        projectId = request.projectId,
                        requestedRaw = request.elementId,
                        excludePageId = editingId,
                        fallbackPrefix = "page"
                    )
                } else {
                    existing.elementId.ifBlank { IdentifierValidator.defaultFor("page", editingId) }
                }
                val updated = existing.copy(
                    name = request.name.trim(),
                    title = request.title.trim(),
                    iconKey = request.iconKey.key,
                    lastModifiedEpochMillis = now,
                    elementId = resolvedElementId
                )
                builderDao.updatePage(updated)
                builderDao.touchProjectModifiedAt(existing.projectId, now)
                updated.toDomainModel()
            }
        }
        ProjectOperationResult.Success(saved)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun duplicatePage(pageId: Long): ProjectOperationResult<ProjectPage> = try {
        val now = System.currentTimeMillis()
        val copy = database.withTransaction {
            val original = builderDao.getPageById(pageId)
                ?: throw MissingElementException()
            val nextPageOrder = (builderDao.getMaxPageOrder(original.projectId) ?: -1) + 1
            val newPageEntity = original.copy(
                id = 0L,
                pageKey = "page_${UUID.randomUUID()}",
                name = "${original.name} (کپی)",
                displayOrder = nextPageOrder,
                isHomePage = false,
                createdAtEpochMillis = now,
                lastModifiedEpochMillis = now,
                elementId = ""
            )
            val newPageId = builderDao.insertPage(newPageEntity)
            val newPageSaved = newPageEntity.copy(
                id = newPageId,
                elementId = IdentifierValidator.defaultFor("page", newPageId)
            )
            builderDao.updatePage(newPageSaved)

            // Deep copy all buttons assigned to the original page + their actions
            val origButtons = builderDao.getButtonsForPage(original.id)
            origButtons.forEach { button ->
                val newButtonId = builderDao.insertButton(
                    button.copy(
                        id = 0L,
                        pageId = newPageId,
                        updatedAtEpochMillis = now,
                        elementId = ""
                    )
                )
                builderDao.updateButton(
                    button.copy(
                        id = newButtonId,
                        pageId = newPageId,
                        updatedAtEpochMillis = now,
                        elementId = IdentifierValidator.defaultFor("btn", newButtonId)
                    )
                )
                copyActionIfPresent(
                    projectId = original.projectId,
                    sourceType = ActionSourceType.BUTTON,
                    fromSourceId = button.id,
                    toSourceId = newButtonId,
                    timestamp = now
                )
            }

            // Deep copy all lists, their items, and item actions assigned to the original page
            val origLists = builderDao.getListsWithItemsForPage(original.id)
            origLists.forEach { listWithItems ->
                val newListId = builderDao.insertList(
                    listWithItems.list.copy(
                        id = 0L,
                        pageId = newPageId,
                        updatedAtEpochMillis = now,
                        elementId = ""
                    )
                )
                builderDao.updateList(
                    listWithItems.list.copy(
                        id = newListId,
                        pageId = newPageId,
                        updatedAtEpochMillis = now,
                        elementId = IdentifierValidator.defaultFor("lst", newListId)
                    )
                )
                val sortedItems = listWithItems.items.sortedBy { it.displayOrder }
                sortedItems.forEachIndexed { idx, item ->
                    val newItemId = builderDao.insertListItem(
                        item.copy(id = 0L, listId = newListId, displayOrder = idx, elementId = "")
                    )
                    copyActionIfPresent(
                        projectId = original.projectId,
                        sourceType = ActionSourceType.LIST_ITEM,
                        fromSourceId = item.id,
                        toSourceId = newItemId,
                        timestamp = now
                    )
                }
            }

            builderDao.touchProjectModifiedAt(original.projectId, now)
            newPageEntity.copy(id = newPageId)
                .toDomainModel(elementCount = origButtons.size + origLists.size)
        }
        ProjectOperationResult.Success(copy)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun setHomePage(
        projectId: Long,
        pageId: Long
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val target = builderDao.getPageById(pageId)
                ?: throw MissingElementException()
            if (target.projectId != projectId) {
                throw ValidationFailureException("Page does not belong to this project")
            }
            builderDao.clearHomePageFlagForProject(projectId)
            builderDao.markHomePage(projectId, pageId, now)
            builderDao.touchProjectModifiedAt(projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun movePage(
        projectId: Long,
        pageId: Long,
        direction: MoveDirection
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val pages = builderDao.getPagesForProject(projectId).toMutableList()
            val index = pages.indexOfFirst { it.id == pageId }
            if (index == -1) return@withTransaction
            val targetIndex = when (direction) {
                MoveDirection.UP -> index - 1
                MoveDirection.DOWN -> index + 1
            }
            if (targetIndex !in pages.indices) return@withTransaction
            val moved = pages.removeAt(index)
            pages.add(targetIndex, moved)
            pages.forEachIndexed { idx, page ->
                builderDao.updatePageOrder(page.id, idx)
            }
            builderDao.touchProjectModifiedAt(projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun deletePage(
        request: DeletePageRequest
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val page = builderDao.getPageById(request.pageId)
                ?: throw MissingElementException()
            val allPages = builderDao.getPagesForProject(page.projectId)
            if (allPages.size <= 1) {
                throw ValidationFailureException("Cannot delete the only remaining page")
            }

            if (page.isHomePage) {
                val replacementId = request.replacementHomePageId
                    ?: throw ValidationFailureException("Replacement home page is required")
                if (replacementId == page.id) {
                    throw ValidationFailureException("Replacement home page cannot be the deleted page")
                }
                val replacement = allPages.firstOrNull { it.id == replacementId }
                    ?: throw ValidationFailureException("Replacement home page belongs to another project")
                builderDao.clearHomePageFlagForProject(page.projectId)
                builderDao.markHomePage(page.projectId, replacement.id, now)
            }

            val pageButtons = builderDao.getButtonsForPage(page.id)
            val pageLists = builderDao.getListsWithItemsForPage(page.id)
            val hasElements = pageButtons.isNotEmpty() || pageLists.isNotEmpty()

            if (hasElements) {
                when (request.elementStrategy) {
                    DeletePageElementStrategy.MOVE_TO_PAGE -> {
                        val destId = request.destinationPageId
                            ?: throw ValidationFailureException("Destination page required to move elements")
                        if (destId == page.id) {
                            throw ValidationFailureException("Destination cannot be the deleted page")
                        }
                        val destPage = allPages.firstOrNull { it.id == destId }
                            ?: throw ValidationFailureException("Destination page belongs to another project")
                        var nextOrder = getNextDisplayOrderForPage(destPage.id)
                        pageButtons.forEach { button ->
                            builderDao.moveButtonToPage(button.id, destPage.id, nextOrder++, now)
                        }
                        pageLists.forEach { listWithItems ->
                            builderDao.moveListToPage(listWithItems.list.id, destPage.id, nextOrder++, now)
                        }
                        normalizePageElementOrders(destPage.id)
                        builderDao.touchPageModifiedAt(destPage.id, now)
                    }
                    DeletePageElementStrategy.DELETE_ELEMENTS -> {
                        val storageId = projectDao.getProjectById(page.projectId)?.storageId
                        val candidateMediaPaths = mutableSetOf<String>()
                        pageButtons.forEach { btn ->
                            collectAndDeleteAction(page.projectId, ActionSourceType.BUTTON, btn.id, candidateMediaPaths)
                        }
                        pageLists.forEach { lwi ->
                            lwi.items.forEach { item ->
                                collectAndDeleteAction(page.projectId, ActionSourceType.LIST_ITEM, item.id, candidateMediaPaths)
                            }
                        }
                        builderDao.deleteButtonsForPage(page.id)
                        builderDao.deleteListsForPage(page.id)
                        if (storageId != null) {
                            cleanupUnreferencedMedia(page.projectId, storageId, candidateMediaPaths)
                        }
                    }
                }
            }

            // Clear any prepared navigation target references pointing to deleted pageKey
            builderDao.clearTargetPageKeyReferences(page.pageKey)
            builderDao.deletePage(page)

            // Normalize remaining page display orders
            builderDao.getPagesForProject(page.projectId).forEachIndexed { idx, remaining ->
                builderDao.updatePageOrder(remaining.id, idx)
            }
            builderDao.touchProjectModifiedAt(page.projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun getButtonById(buttonId: Long): ProjectButton? {
        return builderDao.getButtonById(buttonId)?.toDomainModel()
    }

    override suspend fun getListById(listId: Long): ProjectList? {
        return builderDao.getListWithItemsById(listId)?.toDomainModel()
    }

    override suspend fun saveButton(
        request: SaveButtonRequest
    ): ProjectOperationResult<ProjectButton> = try {
        val now = System.currentTimeMillis()
        val saved = database.withTransaction {
            val targetPage = builderDao.getPageById(request.pageId)
                ?: throw ValidationFailureException("Target page not found")
            if (targetPage.projectId != request.projectId) {
                throw ValidationFailureException("Target page belongs to another project")
            }

            val validatedTargetPageKey = request.targetPageKey?.takeIf { it.isNotBlank() }?.let { key ->
                val dest = builderDao.getPageByKey(key)
                if (dest == null || dest.projectId != request.projectId) {
                    throw ValidationFailureException("Destination page key is invalid for this project")
                }
                dest.pageKey
            }

            val normalizedGradient = request.gradientStyle?.normalized(request.backgroundColorHex)
            val resolvedBgHex = normalizedGradient?.primaryColorHex
                ?: normalizeHex(request.backgroundColorHex, "#0F4C81")
            val resolvedIconKey = request.customIconKey?.takeIf { it.isNotBlank() } ?: request.iconKey.key
            val resolvedIconColor = ColorHexUtils.normalizeHexOrNull(request.iconColorHex)
            val resolvedLockedBg = ColorHexUtils.normalizeHexOrNull(request.lockedBgColorHex)
            val resolvedLockedText = ColorHexUtils.normalizeHexOrNull(request.lockedTextColorHex)
            val resolvedLockedMsg = request.lockedMessage?.trim()?.takeIf { it.isNotEmpty() }

            val editingId = request.id
            if (editingId == null) {
                val resolvedElementId = resolveAndValidateElementId(
                    projectId = request.projectId,
                    requestedRaw = request.elementId,
                    excludeButtonId = null,
                    fallbackPrefix = "btn"
                )
                val nextOrder = getNextDisplayOrderForPage(request.pageId)
                val entity = ProjectButtonEntity(
                    projectId = request.projectId,
                    pageId = request.pageId,
                    name = request.name.trim(),
                    displayText = request.displayText.trim(),
                    backgroundColorHex = resolvedBgHex,
                    textColorHex = normalizeHex(request.textColorHex, "#FFFFFF"),
                    textSizeSp = request.textSizeSp.coerceIn(
                        ProjectButton.MIN_TEXT_SIZE_SP,
                        ProjectButton.MAX_TEXT_SIZE_SP
                    ),
                    widthDp = normalizeWidthDp(request.widthDp),
                    heightDp = request.heightDp.coerceIn(
                        ProjectButton.MIN_HEIGHT_DP,
                        ProjectButton.MAX_HEIGHT_DP
                    ),
                    cornerRadiusDp = request.cornerRadiusDp.coerceIn(
                        ProjectButton.MIN_CORNER_RADIUS_DP,
                        ProjectButton.MAX_CORNER_RADIUS_DP
                    ),
                    iconKey = resolvedIconKey,
                    targetPageKey = validatedTargetPageKey,
                    displayOrder = nextOrder,
                    isEnabled = request.isEnabled,
                    updatedAtEpochMillis = now,
                    elementId = resolvedElementId,
                    gradientJson = GradientStyleCodec.encode(normalizedGradient),
                    iconColorHex = resolvedIconColor,
                    isPremium = request.isPremium,
                    lockedBgColorHex = resolvedLockedBg,
                    lockedTextColorHex = resolvedLockedText,
                    lockedMessage = resolvedLockedMsg
                )
                val insertedId = builderDao.insertButton(entity)
                val finalElementId = if (resolvedElementId.isBlank()) {
                    IdentifierValidator.defaultFor("btn", insertedId)
                } else {
                    resolvedElementId
                }
                val finalEntity = entity.copy(id = insertedId, elementId = finalElementId)
                if (resolvedElementId.isBlank()) {
                    builderDao.updateButton(finalEntity)
                }
                builderDao.touchPageModifiedAt(request.pageId, now)
                builderDao.touchProjectModifiedAt(request.projectId, now)
                finalEntity.toDomainModel()
            } else {
                val existing = builderDao.getButtonById(editingId)
                    ?: throw MissingElementException()
                if (existing.projectId != request.projectId) {
                    throw ValidationFailureException("Button belongs to another project")
                }
                val resolvedElementId = if (request.elementId.isNotBlank()) {
                    resolveAndValidateElementId(
                        projectId = request.projectId,
                        requestedRaw = request.elementId,
                        excludeButtonId = editingId,
                        fallbackPrefix = "btn"
                    )
                } else {
                    existing.elementId.ifBlank { IdentifierValidator.defaultFor("btn", editingId) }
                }
                val updated = existing.copy(
                    pageId = request.pageId,
                    name = request.name.trim(),
                    displayText = request.displayText.trim(),
                    backgroundColorHex = resolvedBgHex,
                    textColorHex = normalizeHex(request.textColorHex, "#FFFFFF"),
                    textSizeSp = request.textSizeSp.coerceIn(
                        ProjectButton.MIN_TEXT_SIZE_SP,
                        ProjectButton.MAX_TEXT_SIZE_SP
                    ),
                    widthDp = normalizeWidthDp(request.widthDp),
                    heightDp = request.heightDp.coerceIn(
                        ProjectButton.MIN_HEIGHT_DP,
                        ProjectButton.MAX_HEIGHT_DP
                    ),
                    cornerRadiusDp = request.cornerRadiusDp.coerceIn(
                        ProjectButton.MIN_CORNER_RADIUS_DP,
                        ProjectButton.MAX_CORNER_RADIUS_DP
                    ),
                    iconKey = resolvedIconKey,
                    targetPageKey = validatedTargetPageKey,
                    isEnabled = request.isEnabled,
                    updatedAtEpochMillis = now,
                    elementId = resolvedElementId,
                    gradientJson = GradientStyleCodec.encode(normalizedGradient),
                    iconColorHex = resolvedIconColor,
                    isPremium = request.isPremium,
                    lockedBgColorHex = resolvedLockedBg,
                    lockedTextColorHex = resolvedLockedText,
                    lockedMessage = resolvedLockedMsg
                )
                builderDao.updateButton(updated)
                builderDao.touchPageModifiedAt(request.pageId, now)
                builderDao.touchProjectModifiedAt(existing.projectId, now)
                updated.toDomainModel()
            }
        }
        ProjectOperationResult.Success(saved)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun duplicateButton(
        buttonId: Long
    ): ProjectOperationResult<ProjectButton> = try {
        val now = System.currentTimeMillis()
        val copy = database.withTransaction {
            val original = builderDao.getButtonById(buttonId)
                ?: throw MissingElementException()
            val nextOrder = getNextDisplayOrderForPage(original.pageId)
            val duplicatedEntity = original.copy(
                id = 0L,
                name = "${original.name} (کپی)",
                displayOrder = nextOrder,
                updatedAtEpochMillis = now,
                elementId = ""
            )
            val insertedId = builderDao.insertButton(duplicatedEntity)
            val finalizedEntity = duplicatedEntity.copy(
                id = insertedId,
                elementId = IdentifierValidator.defaultFor("btn", insertedId)
            )
            builderDao.updateButton(finalizedEntity)
            copyActionIfPresent(
                projectId = original.projectId,
                sourceType = ActionSourceType.BUTTON,
                fromSourceId = original.id,
                toSourceId = insertedId,
                timestamp = now
            )
            builderDao.touchPageModifiedAt(original.pageId, now)
            builderDao.touchProjectModifiedAt(original.projectId, now)
            finalizedEntity.toDomainModel()
        }
        ProjectOperationResult.Success(copy)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun toggleButtonEnabled(
        buttonId: Long,
        enabled: Boolean
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existing = builderDao.getButtonById(buttonId)
                ?: throw MissingElementException()
            builderDao.updateButton(existing.copy(isEnabled = enabled, updatedAtEpochMillis = now))
            builderDao.touchPageModifiedAt(existing.pageId, now)
            builderDao.touchProjectModifiedAt(existing.projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun deleteButton(buttonId: Long): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        val mediaToCheck = mutableSetOf<String>()
        var projectId = 0L
        var storageId: String? = null
        database.withTransaction {
            val existing = builderDao.getButtonById(buttonId)
                ?: throw MissingElementException()
            projectId = existing.projectId
            storageId = projectDao.getProjectById(projectId)?.storageId
            collectAndDeleteAction(existing.projectId, ActionSourceType.BUTTON, existing.id, mediaToCheck)
            builderDao.deleteButton(existing)
            normalizePageElementOrders(existing.pageId)
            builderDao.touchPageModifiedAt(existing.pageId, now)
            builderDao.touchProjectModifiedAt(existing.projectId, now)
        }
        if (storageId != null) {
            cleanupUnreferencedMedia(projectId, storageId!!, mediaToCheck)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun saveList(
        request: SaveListRequest
    ): ProjectOperationResult<ProjectList> = try {
        val now = System.currentTimeMillis()
        val saved = database.withTransaction {
            val targetPage = builderDao.getPageById(request.pageId)
                ?: throw ValidationFailureException("Target page not found")
            if (targetPage.projectId != request.projectId) {
                throw ValidationFailureException("Target page belongs to another project")
            }

            val normalizedGradient = request.gradientStyle?.normalized(request.backgroundColorHex)
            val resolvedBgHex = normalizedGradient?.primaryColorHex
                ?: normalizeHex(request.backgroundColorHex, "#FFFFFF")
            val resolvedLockedBg = ColorHexUtils.normalizeHexOrNull(request.lockedBgColorHex)
            val resolvedLockedText = ColorHexUtils.normalizeHexOrNull(request.lockedTextColorHex)
            val resolvedLockedMsg = request.lockedMessage?.trim()?.takeIf { it.isNotEmpty() }

            val editingId = request.id
            val listId: Long
            val listEntity: ProjectListEntity

            if (editingId == null) {
                val resolvedElementId = resolveAndValidateElementId(
                    projectId = request.projectId,
                    requestedRaw = request.elementId,
                    excludeListId = null,
                    fallbackPrefix = "lst"
                )
                val nextOrder = getNextDisplayOrderForPage(request.pageId)
                val newEntity = ProjectListEntity(
                    projectId = request.projectId,
                    pageId = request.pageId,
                    name = request.name.trim(),
                    title = request.title.trim(),
                    backgroundColorHex = resolvedBgHex,
                    textColorHex = normalizeHex(request.textColorHex, "#141C24"),
                    textSizeSp = request.textSizeSp.coerceIn(
                        ProjectList.MIN_TEXT_SIZE_SP,
                        ProjectList.MAX_TEXT_SIZE_SP
                    ),
                    itemSpacingDp = request.itemSpacingDp.coerceIn(
                        ProjectList.MIN_SPACING_DP,
                        ProjectList.MAX_SPACING_DP
                    ),
                    displayOrder = nextOrder,
                    isEnabled = request.isEnabled,
                    updatedAtEpochMillis = now,
                    elementId = resolvedElementId,
                    gradientJson = GradientStyleCodec.encode(normalizedGradient),
                    isPremium = request.isPremium,
                    lockedBgColorHex = resolvedLockedBg,
                    lockedTextColorHex = resolvedLockedText,
                    lockedMessage = resolvedLockedMsg
                )
                listId = builderDao.insertList(newEntity)
                val finalElementId = if (resolvedElementId.isBlank()) {
                    IdentifierValidator.defaultFor("lst", listId)
                } else {
                    resolvedElementId
                }
                listEntity = newEntity.copy(id = listId, elementId = finalElementId)
                if (resolvedElementId.isBlank()) {
                    builderDao.updateList(listEntity)
                }
            } else {
                val existing = builderDao.getListById(editingId)
                    ?: throw MissingElementException()
                if (existing.projectId != request.projectId) {
                    throw ValidationFailureException("List belongs to another project")
                }
                val resolvedElementId = if (request.elementId.isNotBlank()) {
                    resolveAndValidateElementId(
                        projectId = request.projectId,
                        requestedRaw = request.elementId,
                        excludeListId = editingId,
                        fallbackPrefix = "lst"
                    )
                } else {
                    existing.elementId.ifBlank { IdentifierValidator.defaultFor("lst", editingId) }
                }
                val updated = existing.copy(
                    pageId = request.pageId,
                    name = request.name.trim(),
                    title = request.title.trim(),
                    backgroundColorHex = resolvedBgHex,
                    textColorHex = normalizeHex(request.textColorHex, "#141C24"),
                    textSizeSp = request.textSizeSp.coerceIn(
                        ProjectList.MIN_TEXT_SIZE_SP,
                        ProjectList.MAX_TEXT_SIZE_SP
                    ),
                    itemSpacingDp = request.itemSpacingDp.coerceIn(
                        ProjectList.MIN_SPACING_DP,
                        ProjectList.MAX_SPACING_DP
                    ),
                    isEnabled = request.isEnabled,
                    updatedAtEpochMillis = now,
                    elementId = resolvedElementId,
                    gradientJson = GradientStyleCodec.encode(normalizedGradient),
                    isPremium = request.isPremium,
                    lockedBgColorHex = resolvedLockedBg,
                    lockedTextColorHex = resolvedLockedText,
                    lockedMessage = resolvedLockedMsg
                )
                builderDao.updateList(updated)
                listId = editingId
                listEntity = updated
            }

            // Preserve stable list-item IDs on edit so attached actions never break
            val existingItemsById = if (editingId != null) {
                builderDao.getListWithItemsById(editingId)?.items?.associateBy { it.id } ?: emptyMap()
            } else {
                emptyMap()
            }
            val retainedIds = mutableSetOf<Long>()
            val removedMediaPaths = mutableSetOf<String>()

            request.items.forEachIndexed { index, input ->
                val itemId: Long
                val matchedExisting = input.persistedId?.let { existingItemsById[it] }
                val trimmedItemId = input.elementId.trim()
                if (trimmedItemId.isNotEmpty() && !IdentifierValidator.isValid(trimmedItemId)) {
                    throw ValidationFailureException("Invalid list item identifier: $trimmedItemId")
                }
                if (matchedExisting != null) {
                    val resolvedItemElId = trimmedItemId.ifEmpty {
                        matchedExisting.elementId.ifBlank {
                            IdentifierValidator.defaultFor("item", matchedExisting.id)
                        }
                    }
                    builderDao.updateListItem(
                        matchedExisting.copy(
                            title = input.title.trim(),
                            subtitle = input.subtitle.trim(),
                            displayOrder = index,
                            elementId = resolvedItemElId
                        )
                    )
                    itemId = matchedExisting.id
                    retainedIds.add(itemId)
                } else {
                    itemId = builderDao.insertListItem(
                        ProjectListItemEntity(
                            listId = listId,
                            projectId = listEntity.projectId,
                            title = input.title.trim(),
                            subtitle = input.subtitle.trim(),
                            displayOrder = index,
                            elementId = trimmedItemId
                        )
                    )
                    if (trimmedItemId.isEmpty()) {
                        builderDao.updateListItem(
                            ProjectListItemEntity(
                                id = itemId,
                                listId = listId,
                                projectId = listEntity.projectId,
                                title = input.title.trim(),
                                subtitle = input.subtitle.trim(),
                                displayOrder = index,
                                elementId = IdentifierValidator.defaultFor("item", itemId)
                            )
                        )
                    }
                }

                if (input.hasExplicitAction) {
                    val existingAction = actionDao.getActionForSource(
                        listEntity.projectId,
                        ActionSourceType.LIST_ITEM.key,
                        itemId
                    )
                    val cfg = input.actionConfig
                    if (cfg == null) {
                        if (existingAction != null) {
                            existingAction.mediaRelativePath?.let { removedMediaPaths.add(it) }
                            actionDao.deleteAction(existingAction)
                        }
                    } else {
                        if (existingAction?.mediaRelativePath != null &&
                            existingAction.mediaRelativePath != cfg.mediaRelativePathOrNull
                        ) {
                            removedMediaPaths.add(existingAction.mediaRelativePath)
                        }
                        val actionEntity = com.example.storage.ElementActionEntity(
                            id = existingAction?.id ?: 0L,
                            projectId = listEntity.projectId,
                            sourceType = ActionSourceType.LIST_ITEM.key,
                            sourceElementId = itemId,
                            actionType = actionTypeFor(cfg).key,
                            configJson = ActionConfigCodec.encode(cfg),
                            mediaRelativePath = cfg.mediaRelativePathOrNull,
                            targetPageId = cfg.targetPageIdOrNull,
                            targetListId = cfg.targetListIdOrNull,
                            createdAtEpochMillis = existingAction?.createdAtEpochMillis ?: now,
                            lastModifiedEpochMillis = now
                        )
                        if (existingAction == null) {
                            actionDao.insertAction(actionEntity)
                        } else {
                            actionDao.updateAction(actionEntity)
                        }
                    }
                }
            }

            // Delete removed items and their actions
            existingItemsById.keys.filterNot { it in retainedIds }.forEach { removedItemId ->
                collectAndDeleteAction(
                    listEntity.projectId,
                    ActionSourceType.LIST_ITEM,
                    removedItemId,
                    removedMediaPaths
                )
                builderDao.deleteListItemById(removedItemId)
            }

            builderDao.touchPageModifiedAt(request.pageId, now)
            builderDao.touchProjectModifiedAt(listEntity.projectId, now)
            val savedModel = builderDao.getListWithItemsById(listId)?.toDomainModel()
                ?: throw MissingElementException()
            val storageId = projectDao.getProjectById(listEntity.projectId)?.storageId
            if (storageId != null && removedMediaPaths.isNotEmpty()) {
                cleanupUnreferencedMedia(listEntity.projectId, storageId, removedMediaPaths)
            }
            savedModel
        }
        ProjectOperationResult.Success(saved)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun duplicateList(listId: Long): ProjectOperationResult<ProjectList> = try {
        val now = System.currentTimeMillis()
        val copy = database.withTransaction {
            val original = builderDao.getListWithItemsById(listId)
                ?: throw MissingElementException()
            val nextOrder = getNextDisplayOrderForPage(original.list.pageId)
            val duplicatedEntity = original.list.copy(
                id = 0L,
                name = "${original.list.name} (کپی)",
                displayOrder = nextOrder,
                updatedAtEpochMillis = now,
                elementId = ""
            )
            val newListId = builderDao.insertList(duplicatedEntity)
            builderDao.updateList(
                duplicatedEntity.copy(
                    id = newListId,
                    elementId = IdentifierValidator.defaultFor("lst", newListId)
                )
            )
            val sortedItems = original.items.sortedBy { it.displayOrder }
            sortedItems.forEachIndexed { index, item ->
                val newItemId = builderDao.insertListItem(
                    item.copy(
                        id = 0L,
                        listId = newListId,
                        displayOrder = index,
                        elementId = ""
                    )
                )
                copyActionIfPresent(
                    projectId = original.list.projectId,
                    sourceType = ActionSourceType.LIST_ITEM,
                    fromSourceId = item.id,
                    toSourceId = newItemId,
                    timestamp = now
                )
            }
            builderDao.touchPageModifiedAt(original.list.pageId, now)
            builderDao.touchProjectModifiedAt(original.list.projectId, now)
            builderDao.getListWithItemsById(newListId)?.toDomainModel()
                ?: throw MissingElementException()
        }
        ProjectOperationResult.Success(copy)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun toggleListEnabled(
        listId: Long,
        enabled: Boolean
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val existing = builderDao.getListById(listId)
                ?: throw MissingElementException()
            builderDao.updateList(existing.copy(isEnabled = enabled, updatedAtEpochMillis = now))
            builderDao.touchPageModifiedAt(existing.pageId, now)
            builderDao.touchProjectModifiedAt(existing.projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun deleteList(listId: Long): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        val mediaToCheck = mutableSetOf<String>()
        var projectId = 0L
        var storageId: String? = null
        database.withTransaction {
            val existing = builderDao.getListWithItemsById(listId)
                ?: throw MissingElementException()
            projectId = existing.list.projectId
            storageId = projectDao.getProjectById(projectId)?.storageId
            existing.items.forEach { item ->
                collectAndDeleteAction(existing.list.projectId, ActionSourceType.LIST_ITEM, item.id, mediaToCheck)
            }
            builderDao.deleteList(existing.list)
            normalizePageElementOrders(existing.list.pageId)
            builderDao.touchPageModifiedAt(existing.list.pageId, now)
            builderDao.touchProjectModifiedAt(existing.list.projectId, now)
        }
        if (storageId != null) {
            cleanupUnreferencedMedia(projectId, storageId!!, mediaToCheck)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun moveElement(
        pageId: Long,
        elementKey: String,
        direction: MoveDirection
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val page = builderDao.getPageById(pageId) ?: return@withTransaction
            val ordered = loadOrderedElementKeysForPage(pageId).toMutableList()
            val index = ordered.indexOfFirst { it.key == elementKey }
            if (index == -1) return@withTransaction

            val targetIndex = when (direction) {
                MoveDirection.UP -> index - 1
                MoveDirection.DOWN -> index + 1
            }
            if (targetIndex !in ordered.indices) return@withTransaction

            val moved = ordered.removeAt(index)
            ordered.add(targetIndex, moved)
            persistElementOrders(ordered)
            builderDao.touchPageModifiedAt(pageId, now)
            builderDao.touchProjectModifiedAt(page.projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun moveElementToPage(
        elementKey: String,
        targetPageId: Long
    ): ProjectOperationResult<Unit> = try {
        val now = System.currentTimeMillis()
        database.withTransaction {
            val targetPage = builderDao.getPageById(targetPageId)
                ?: throw ValidationFailureException("Target page not found")

            val nextOrder = getNextDisplayOrderForPage(targetPageId)
            if (elementKey.startsWith("btn_")) {
                val buttonId = elementKey.removePrefix("btn_").toLongOrNull()
                    ?: throw ValidationFailureException("Invalid button reference")
                val button = builderDao.getButtonById(buttonId)
                    ?: throw MissingElementException()
                if (button.projectId != targetPage.projectId) {
                    throw ValidationFailureException("Cannot move button to another project's page")
                }
                if (button.pageId == targetPageId) return@withTransaction
                val sourcePageId = button.pageId
                builderDao.moveButtonToPage(button.id, targetPageId, nextOrder, now)
                normalizePageElementOrders(sourcePageId)
                builderDao.touchPageModifiedAt(sourcePageId, now)
            } else if (elementKey.startsWith("lst_")) {
                val listId = elementKey.removePrefix("lst_").toLongOrNull()
                    ?: throw ValidationFailureException("Invalid list reference")
                val list = builderDao.getListById(listId)
                    ?: throw MissingElementException()
                if (list.projectId != targetPage.projectId) {
                    throw ValidationFailureException("Cannot move list to another project's page")
                }
                if (list.pageId == targetPageId) return@withTransaction
                val sourcePageId = list.pageId
                builderDao.moveListToPage(list.id, targetPageId, nextOrder, now)
                normalizePageElementOrders(sourcePageId)
                builderDao.touchPageModifiedAt(sourcePageId, now)
            } else {
                throw ValidationFailureException("Invalid element key")
            }

            builderDao.touchPageModifiedAt(targetPageId, now)
            builderDao.touchProjectModifiedAt(targetPage.projectId, now)
        }
        ProjectOperationResult.Success(Unit)
    } catch (_: MissingElementException) {
        ProjectOperationResult.ProjectNotFound
    } catch (e: ValidationFailureException) {
        ProjectOperationResult.ValidationError(e.message ?: "Validation failed")
    } catch (t: Throwable) {
        ProjectOperationResult.Failure(t)
    }

    override suspend fun createBackupSnapshot(
        projectId: Long
    ): ProjectOperationResult<BackupSnapshotInfo> {
        val projectEntity = projectDao.getProjectById(projectId)
            ?: return ProjectOperationResult.ProjectNotFound
        val pages = builderDao.getPagesForProject(projectId).map { it.toDomainModel() }
        val buttons = builderDao.getButtonsForProject(projectId).map { it.toDomainModel() }
        val lists = builderDao.getListsWithItemsForProject(projectId).map { it.toDomainModel() }
        val actions = actionDao.getActionsForProject(projectId).mapNotNull { it.toDomainModelOrNull() }

        val result = backupManager.writeSnapshot(
            project = projectEntity.toProjectDomain(),
            pages = pages,
            buttons = buttons,
            lists = lists,
            actions = actions
        )
        return result.fold(
            onSuccess = { ProjectOperationResult.Success(it) },
            onFailure = { ProjectOperationResult.Failure(it) }
        )
    }

    override suspend fun getLatestBackupTimestamp(projectId: Long): Long? {
        val projectEntity = projectDao.getProjectById(projectId) ?: return null
        return backupManager.getLatestBackupTimestamp(projectEntity.storageId)
    }

    private suspend fun copyActionIfPresent(
        projectId: Long,
        sourceType: ActionSourceType,
        fromSourceId: Long,
        toSourceId: Long,
        timestamp: Long
    ) {
        val existing = actionDao.getActionForSource(projectId, sourceType.key, fromSourceId) ?: return
        actionDao.insertAction(
            existing.copy(
                id = 0L,
                sourceElementId = toSourceId,
                createdAtEpochMillis = timestamp,
                lastModifiedEpochMillis = timestamp
            )
        )
    }

    private suspend fun collectAndDeleteAction(
        projectId: Long,
        sourceType: ActionSourceType,
        sourceElementId: Long,
        mediaCandidates: MutableSet<String>
    ) {
        val existing = actionDao.getActionForSource(projectId, sourceType.key, sourceElementId) ?: return
        existing.mediaRelativePath?.let { mediaCandidates.add(it) }
        actionDao.deleteAction(existing)
    }

    private suspend fun cleanupUnreferencedMedia(
        projectId: Long,
        storageId: String,
        mediaPaths: Set<String>
    ) {
        val storage = mediaStorage ?: return
        mediaPaths.forEach { path ->
            if (actionDao.countActionsReferencingMedia(projectId, path) == 0) {
                storage.deleteMediaFile(storageId, path)
            }
        }
    }

    private suspend fun getNextDisplayOrderForPage(pageId: Long): Int {
        val maxButton = builderDao.getMaxButtonOrderForPage(pageId) ?: -1
        val maxList = builderDao.getMaxListOrderForPage(pageId) ?: -1
        return max(maxButton, maxList) + 1
    }

    private suspend fun normalizePageElementOrders(pageId: Long) {
        val ordered = loadOrderedElementKeysForPage(pageId)
        persistElementOrders(ordered)
    }

    private suspend fun loadOrderedElementKeysForPage(pageId: Long): List<SortableElementRef> {
        val refs = mutableListOf<SortableElementRef>()
        builderDao.getButtonsForPage(pageId).forEach {
            refs.add(SortableElementRef("btn_${it.id}", it.id, isButton = true, it.displayOrder))
        }
        builderDao.getListsWithItemsForPage(pageId).forEach {
            refs.add(SortableElementRef("lst_${it.list.id}", it.list.id, isButton = false, it.list.displayOrder))
        }
        return refs.sortedWith(compareBy<SortableElementRef> { it.order }.thenBy { it.key })
    }

    private suspend fun persistElementOrders(ordered: List<SortableElementRef>) {
        ordered.forEachIndexed { index, ref ->
            if (ref.isButton) {
                builderDao.updateButtonOrder(ref.id, index)
            } else {
                builderDao.updateListOrder(ref.id, index)
            }
        }
    }

    private fun normalizeWidthDp(raw: Int): Int = when {
        raw == ProjectButton.WIDTH_MATCH_PARENT -> ProjectButton.WIDTH_MATCH_PARENT
        raw == ProjectButton.WIDTH_WRAP_CONTENT -> ProjectButton.WIDTH_WRAP_CONTENT
        else -> raw.coerceIn(ProjectButton.MIN_CUSTOM_WIDTH_DP, ProjectButton.MAX_CUSTOM_WIDTH_DP)
    }

    private suspend fun resolveAndValidateElementId(
        projectId: Long,
        requestedRaw: String,
        excludePageId: Long? = null,
        excludeButtonId: Long? = null,
        excludeListId: Long? = null,
        fallbackPrefix: String
    ): String {
        val trimmed = requestedRaw.trim()
        if (trimmed.isEmpty()) return ""
        val existingIds = mutableSetOf<String>()
        builderDao.getPagesForProject(projectId).forEach { p ->
            if (p.id != excludePageId && p.elementId.isNotBlank()) existingIds.add(p.elementId)
        }
        builderDao.getButtonsForProject(projectId).forEach { b ->
            if (b.id != excludeButtonId && b.elementId.isNotBlank()) existingIds.add(b.elementId)
        }
        builderDao.getListsWithItemsForProject(projectId).forEach { lwi ->
            if (lwi.list.id != excludeListId && lwi.list.elementId.isNotBlank()) {
                existingIds.add(lwi.list.elementId)
            }
        }
        return when (IdentifierValidator.validate(trimmed, existingIds)) {
            IdentifierValidationError.NONE -> trimmed
            IdentifierValidationError.EMPTY -> ""
            IdentifierValidationError.INVALID_FORMAT ->
                throw ValidationFailureException("Invalid English identifier for $fallbackPrefix")
            IdentifierValidationError.DUPLICATE ->
                throw ValidationFailureException("Duplicate identifier: $trimmed")
        }
    }

    private fun normalizeHex(raw: String, fallback: String): String {
        val trimmed = raw.trim()
        return if (trimmed.matches(Regex("^#[0-9A-Fa-f]{6}$"))) trimmed.uppercase() else fallback
    }

    private data class SortableElementRef(
        val key: String,
        val id: Long,
        val isButton: Boolean,
        val order: Int
    )

    private class MissingElementException : RuntimeException()
    private class ValidationFailureException(message: String) : RuntimeException(message)

    private fun ProjectPageEntity.toDomainModel(elementCount: Int = 0): ProjectPage = ProjectPage(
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
        elementCount = elementCount,
        elementId = elementId
    )

    private fun ProjectButtonEntity.toDomainModel(): ProjectButton = ProjectButton(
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

    private fun ProjectListWithItems.toDomainModel(): ProjectList = ProjectList(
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

    private fun ProjectEntity.toProjectDomain() = com.example.models.AppProject(
        id = id,
        storageId = storageId,
        name = name,
        packageName = packageName,
        iconKey = com.example.models.ProjectIconKey.fromKey(iconKey),
        iconType = com.example.models.ProjectIconType.fromKey(iconType),
        iconFilePath = iconFilePath,
        originalIconPath = originalIconPath,
        adaptiveBgHex = adaptiveBgHex,
        createdAtEpochMillis = createdAtEpochMillis,
        lastModifiedEpochMillis = lastModifiedEpochMillis,
        iconVersion = iconVersion,
        profileImagePath = profileImagePath,
        profileImageOriginalPath = profileImageOriginalPath
    )
}
