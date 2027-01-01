package com.example.data

import androidx.room.withTransaction
import com.example.models.AppProject
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.models.SplashConfigCodec
import com.example.models.SplashScreenConfig
import com.example.storage.AppDatabase
import com.example.storage.ProjectDao
import com.example.storage.ProjectEntity
import com.example.storage.ProjectFileStorage
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
import java.util.UUID

sealed class ProjectOperationResult<out T> {
    data class Success<T>(val data: T) : ProjectOperationResult<T>()
    data object DuplicatePackageName : ProjectOperationResult<Nothing>()
    data object ProjectNotFound : ProjectOperationResult<Nothing>()
    data class ValidationError(val reason: String) : ProjectOperationResult<Nothing>()
    data class Failure(val cause: Throwable) : ProjectOperationResult<Nothing>()
}

data class CreateProjectRequest(
    val name: String,
    val packageName: String,
    val iconKey: ProjectIconKey,
    val iconType: ProjectIconType,
    val adaptiveBgHex: String,
    val stagedOriginalImagePath: String? = null,
    val cropParams: IconCropParams = IconCropParams(),
    val stagedProfileImagePath: String? = null,
    val profileCropParams: ProfileImageCropParams = ProfileImageCropParams()
)

data class UpdateProjectRequest(
    val projectId: Long,
    val name: String,
    val packageName: String,
    val iconKey: ProjectIconKey,
    val iconType: ProjectIconType,
    val adaptiveBgHex: String,
    val iconChanged: Boolean,
    val stagedOriginalImagePath: String? = null,
    val cropParams: IconCropParams = IconCropParams(),
    val profileImageChanged: Boolean = false,
    val removeProfileImage: Boolean = false,
    val stagedProfileImagePath: String? = null,
    val profileCropParams: ProfileImageCropParams = ProfileImageCropParams()
)

interface ProjectRepository {
    fun observeProjects(): Flow<List<AppProject>>
    fun observeProjectById(id: Long): Flow<AppProject?>
    suspend fun getProjectById(id: Long): AppProject?
    suspend fun isPackageNameAvailable(packageName: String, excludeProjectId: Long? = null): Boolean
    suspend fun createProject(request: CreateProjectRequest): ProjectOperationResult<AppProject>
    suspend fun updateProject(request: UpdateProjectRequest): ProjectOperationResult<AppProject>
    suspend fun updateProjectProfileImage(
        projectId: Long,
        stagedOriginalImagePath: String?,
        cropParams: ProfileImageCropParams,
        remove: Boolean = false
    ): ProjectOperationResult<AppProject>
    suspend fun updateProjectSplashConfig(
        projectId: Long,
        splashConfig: SplashScreenConfig
    ): ProjectOperationResult<AppProject>
    suspend fun deleteProject(projectId: Long): ProjectOperationResult<Unit>
}

class LocalProjectRepository(
    private val database: AppDatabase,
    private val projectDao: ProjectDao,
    private val fileStorage: ProjectFileStorage
) : ProjectRepository {

    override fun observeProjects(): Flow<List<AppProject>> {
        return projectDao.observeAllProjects().map { entities ->
            entities.map { it.toDomainModel() }
        }
    }

    override fun observeProjectById(id: Long): Flow<AppProject?> {
        return projectDao.observeProjectById(id).map { it?.toDomainModel() }
    }

    override suspend fun getProjectById(id: Long): AppProject? {
        return projectDao.getProjectById(id)?.toDomainModel()
    }

    override suspend fun isPackageNameAvailable(
        packageName: String,
        excludeProjectId: Long?
    ): Boolean {
        val normalized = packageName.trim().lowercase()
        val count = if (excludeProjectId == null) {
            projectDao.countByPackageName(normalized)
        } else {
            projectDao.countByPackageNameExcluding(normalized, excludeProjectId)
        }
        return count == 0
    }

    override suspend fun createProject(
        request: CreateProjectRequest
    ): ProjectOperationResult<AppProject> {
        val trimmedName = request.name.trim()
        val normalizedPackage = request.packageName.trim().lowercase()

        if (!isPackageNameAvailable(normalizedPackage)) {
            return ProjectOperationResult.DuplicatePackageName
        }

        val storageId = UUID.randomUUID().toString()
        val now = System.currentTimeMillis()
        var directoryCreated = false

        return try {
            val iconPaths = if (
                request.iconType == ProjectIconType.CUSTOM &&
                !request.stagedOriginalImagePath.isNullOrBlank()
            ) {
                val stagedFile = File(request.stagedOriginalImagePath)
                directoryCreated = true
                fileStorage.writeCustomIconAssets(
                    storageId = storageId,
                    originalImageFile = stagedFile,
                    cropParams = request.cropParams.copy(backgroundColorHex = request.adaptiveBgHex)
                )
            } else {
                directoryCreated = true
                fileStorage.writePresetIconAssets(
                    storageId = storageId,
                    iconKey = request.iconKey,
                    backgroundHex = request.adaptiveBgHex
                )
            }

            val profilePaths = if (!request.stagedProfileImagePath.isNullOrBlank()) {
                fileStorage.writeProfileImageAssets(
                    storageId = storageId,
                    originalImageFile = File(request.stagedProfileImagePath),
                    cropParams = request.profileCropParams
                )
            } else {
                null
            }

            val insertedId = database.withTransaction {
                if (projectDao.countByPackageName(normalizedPackage) > 0) {
                    throw DuplicatePackageException()
                }
                val projectId = projectDao.insertProject(
                    ProjectEntity(
                        storageId = storageId,
                        name = trimmedName,
                        packageName = normalizedPackage,
                        iconKey = request.iconKey.key,
                        iconType = request.iconType.key,
                        iconFilePath = iconPaths.icon512RelativePath,
                        originalIconPath = iconPaths.originalIconRelativePath,
                        adaptiveBgHex = request.adaptiveBgHex,
                        createdAtEpochMillis = now,
                        lastModifiedEpochMillis = now,
                        iconVersion = 1,
                        profileImagePath = profilePaths?.profile512RelativePath,
                        profileImageOriginalPath = profilePaths?.originalProfileRelativePath
                    )
                )
                database.builderDao().insertPage(
                    com.example.storage.ProjectPageEntity(
                        pageKey = "page_${UUID.randomUUID()}",
                        projectId = projectId,
                        name = "صفحه اصلی",
                        title = trimmedName,
                        iconKey = com.example.models.PageIconKey.HOME.key,
                        displayOrder = 0,
                        isHomePage = true,
                        createdAtEpochMillis = now,
                        lastModifiedEpochMillis = now,
                        elementId = "home_page"
                    )
                )
                projectId
            }

            val savedProject = AppProject(
                id = insertedId,
                storageId = storageId,
                name = trimmedName,
                packageName = normalizedPackage,
                iconKey = request.iconKey,
                iconType = request.iconType,
                iconFilePath = iconPaths.icon512RelativePath,
                originalIconPath = iconPaths.originalIconRelativePath,
                adaptiveBgHex = request.adaptiveBgHex,
                createdAtEpochMillis = now,
                lastModifiedEpochMillis = now,
                iconVersion = 1,
                profileImagePath = profilePaths?.profile512RelativePath,
                profileImageOriginalPath = profilePaths?.originalProfileRelativePath
            )

            fileStorage.writeProjectMetadata(savedProject)
            ProjectOperationResult.Success(savedProject)
        } catch (_: DuplicatePackageException) {
            if (directoryCreated) {
                fileStorage.deleteProjectDirectory(storageId)
            }
            ProjectOperationResult.DuplicatePackageName
        } catch (t: Throwable) {
            if (directoryCreated) {
                fileStorage.deleteProjectDirectory(storageId)
            }
            ProjectOperationResult.Failure(t)
        }
    }

    override suspend fun updateProject(
        request: UpdateProjectRequest
    ): ProjectOperationResult<AppProject> {
        val existingEntity = projectDao.getProjectById(request.projectId)
            ?: return ProjectOperationResult.ProjectNotFound

        val trimmedName = request.name.trim()
        val normalizedPackage = request.packageName.trim().lowercase()

        if (!isPackageNameAvailable(normalizedPackage, excludeProjectId = request.projectId)) {
            return ProjectOperationResult.DuplicatePackageName
        }

        return try {
            var newIconFilePath = existingEntity.iconFilePath
            var newOriginalIconPath = existingEntity.originalIconPath
            var newIconVersion = existingEntity.iconVersion

            if (request.iconChanged) {
                val paths = if (request.iconType == ProjectIconType.CUSTOM) {
                    val candidateFile = when {
                        !request.stagedOriginalImagePath.isNullOrBlank() ->
                            File(request.stagedOriginalImagePath)
                        else ->
                            fileStorage.resolveProjectFile(existingEntity.originalIconPath)
                    } ?: throw IllegalStateException("Original icon file missing")

                    fileStorage.writeCustomIconAssets(
                        storageId = existingEntity.storageId,
                        originalImageFile = candidateFile,
                        cropParams = request.cropParams.copy(
                            backgroundColorHex = request.adaptiveBgHex
                        )
                    )
                } else {
                    fileStorage.writePresetIconAssets(
                        storageId = existingEntity.storageId,
                        iconKey = request.iconKey,
                        backgroundHex = request.adaptiveBgHex
                    )
                }
                newIconFilePath = paths.icon512RelativePath
                newOriginalIconPath = paths.originalIconRelativePath
                newIconVersion = existingEntity.iconVersion + 1
            }

            var newProfilePath = existingEntity.profileImagePath
            var newProfileOrigPath = existingEntity.profileImageOriginalPath
            if (request.profileImageChanged) {
                if (request.removeProfileImage) {
                    fileStorage.deleteProfileImageAssets(existingEntity.storageId)
                    newProfilePath = null
                    newProfileOrigPath = null
                } else {
                    val candidateFile = when {
                        !request.stagedProfileImagePath.isNullOrBlank() ->
                            File(request.stagedProfileImagePath)
                        else ->
                            fileStorage.resolveProjectFile(existingEntity.profileImageOriginalPath)
                    } ?: throw IllegalStateException("Original profile image file missing")
                    val generated = fileStorage.writeProfileImageAssets(
                        storageId = existingEntity.storageId,
                        originalImageFile = candidateFile,
                        cropParams = request.profileCropParams
                    )
                    newProfilePath = generated.profile512RelativePath
                    newProfileOrigPath = generated.originalProfileRelativePath
                }
            }

            val now = System.currentTimeMillis()
            val updatedEntity = existingEntity.copy(
                name = trimmedName,
                packageName = normalizedPackage,
                iconKey = request.iconKey.key,
                iconType = request.iconType.key,
                iconFilePath = newIconFilePath,
                originalIconPath = newOriginalIconPath,
                adaptiveBgHex = request.adaptiveBgHex,
                lastModifiedEpochMillis = now,
                iconVersion = newIconVersion,
                profileImagePath = newProfilePath,
                profileImageOriginalPath = newProfileOrigPath
            )

            database.withTransaction {
                if (projectDao.countByPackageNameExcluding(normalizedPackage, request.projectId) > 0) {
                    throw DuplicatePackageException()
                }
                projectDao.updateProject(updatedEntity)
            }

            val updatedProject = updatedEntity.toDomainModel()
            fileStorage.writeProjectMetadata(updatedProject)
            ProjectOperationResult.Success(updatedProject)
        } catch (_: DuplicatePackageException) {
            ProjectOperationResult.DuplicatePackageName
        } catch (t: Throwable) {
            ProjectOperationResult.Failure(t)
        }
    }

    override suspend fun updateProjectProfileImage(
        projectId: Long,
        stagedOriginalImagePath: String?,
        cropParams: ProfileImageCropParams,
        remove: Boolean
    ): ProjectOperationResult<AppProject> {
        val existingEntity = projectDao.getProjectById(projectId)
            ?: return ProjectOperationResult.ProjectNotFound
        return try {
            val newProfilePath: String?
            val newProfileOrigPath: String?
            if (remove) {
                fileStorage.deleteProfileImageAssets(existingEntity.storageId)
                newProfilePath = null
                newProfileOrigPath = null
            } else {
                val candidateFile = when {
                    !stagedOriginalImagePath.isNullOrBlank() -> File(stagedOriginalImagePath)
                    else -> fileStorage.resolveProjectFile(existingEntity.profileImageOriginalPath)
                } ?: throw IllegalStateException("Original profile image file missing")
                val generated = fileStorage.writeProfileImageAssets(
                    storageId = existingEntity.storageId,
                    originalImageFile = candidateFile,
                    cropParams = cropParams
                )
                newProfilePath = generated.profile512RelativePath
                newProfileOrigPath = generated.originalProfileRelativePath
            }
            val now = System.currentTimeMillis()
            val updatedEntity = existingEntity.copy(
                profileImagePath = newProfilePath,
                profileImageOriginalPath = newProfileOrigPath,
                lastModifiedEpochMillis = now
            )
            database.withTransaction {
                projectDao.updateProject(updatedEntity)
            }
            val updatedProject = updatedEntity.toDomainModel()
            fileStorage.writeProjectMetadata(updatedProject)
            ProjectOperationResult.Success(updatedProject)
        } catch (t: Throwable) {
            ProjectOperationResult.Failure(t)
        }
    }

    override suspend fun updateProjectSplashConfig(
        projectId: Long,
        splashConfig: SplashScreenConfig
    ): ProjectOperationResult<AppProject> {
        val existingEntity = projectDao.getProjectById(projectId)
            ?: return ProjectOperationResult.ProjectNotFound
        return try {
            val encodedJson = SplashConfigCodec.encode(splashConfig)
            val now = System.currentTimeMillis()
            val updatedEntity = existingEntity.copy(
                splashConfigJson = encodedJson,
                lastModifiedEpochMillis = now
            )
            database.withTransaction {
                projectDao.updateProject(updatedEntity)
            }
            val updatedProject = updatedEntity.toDomainModel()
            fileStorage.writeProjectMetadata(updatedProject)
            ProjectOperationResult.Success(updatedProject)
        } catch (t: Throwable) {
            ProjectOperationResult.Failure(t)
        }
    }

    override suspend fun deleteProject(projectId: Long): ProjectOperationResult<Unit> {
        val existingEntity = projectDao.getProjectById(projectId)
            ?: return ProjectOperationResult.ProjectNotFound

        return try {
            database.withTransaction {
                projectDao.deleteProject(existingEntity)
            }
            fileStorage.deleteProjectDirectory(existingEntity.storageId)
            ProjectOperationResult.Success(Unit)
        } catch (t: Throwable) {
            ProjectOperationResult.Failure(t)
        }
    }

    private class DuplicatePackageException : RuntimeException()

    private fun ProjectEntity.toDomainModel(): AppProject = AppProject(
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
}
