package com.example.storage

import android.content.Context
import com.example.image.ImageDecoderCompat
import com.example.image.ImageOperationResult
import com.example.image.ImageProcessingException
import com.example.image.LauncherIconGenerator
import com.example.image.MASTER_OUTPUT_SIZE_PX
import com.example.image.ManualImageCropper
import com.example.image.ProfileImageProcessor
import com.example.image.TRANSPARENT_BG_HEX
import com.example.models.AppProject
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectIconKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.UUID

data class GeneratedIconPaths(
    val icon512RelativePath: String,
    val originalIconRelativePath: String?
)

data class GeneratedProfileImagePaths(
    val profile512RelativePath: String,
    val originalProfileRelativePath: String
)

class ProjectFileStorage(context: Context) {

    private val appFilesDir: File = context.applicationContext.filesDir
    private val appCacheDir: File = context.applicationContext.cacheDir
    private val projectsRootDir: File = File(appFilesDir, PROJECTS_DIR_NAME)
    private val stagingRootDir: File = File(appCacheDir, STAGING_DIR_NAME)

    fun resolveProjectFile(relativePath: String?): File? {
        if (relativePath.isNullOrBlank()) return null
        val file = File(appFilesDir, relativePath)
        return file.takeIf { it.exists() }
    }

    fun getProjectDirectory(storageId: String): File = File(projectsRootDir, storageId)

    fun createStagingFile(prefix: String, extension: String = "png"): File {
        stagingRootDir.mkdirs()
        return File(stagingRootDir, "${prefix}_${UUID.randomUUID()}.$extension")
    }

    fun cleanupStagingFile(path: String?) {
        if (path.isNullOrBlank()) return
        val file = File(path)
        if (file.exists() && file.canonicalPath.startsWith(stagingRootDir.canonicalPath)) {
            file.delete()
        }
    }

    suspend fun writeCustomIconAssets(
        storageId: String,
        originalImageFile: File,
        cropParams: IconCropParams
    ): GeneratedIconPaths = withContext(Dispatchers.IO) {
        val projectDir = getProjectDirectory(storageId)
        val stagingIconDir = File(projectDir, "icon_tmp_${UUID.randomUUID()}")
        stagingIconDir.mkdirs()

        val decoded = when (val res = ImageDecoderCompat.decodeFile(originalImageFile, applyExif = true)) {
            is ImageOperationResult.Success -> res.data.bitmap
            is ImageOperationResult.Failure -> {
                stagingIconDir.deleteRecursively()
                throw ImageProcessingException(
                    error = res.error,
                    detail = res.debugDetail ?: "Failed to decode original icon image"
                )
            }
        }

        try {
            val originalDest = File(stagingIconDir, ORIGINAL_ICON_FILENAME)
            originalImageFile.copyTo(originalDest, overwrite = true)

            val master1024 = ManualImageCropper.renderIcon(
                source = decoded,
                cropParams = cropParams,
                outputSizePx = MASTER_OUTPUT_SIZE_PX
            )
            try {
                val effectiveBg = if (cropParams.preserveTransparency) {
                    TRANSPARENT_BG_HEX
                } else {
                    cropParams.backgroundColorHex
                }
                LauncherIconGenerator.writeLauncherSuite(
                    targetIconDir = stagingIconDir,
                    master1024 = master1024,
                    adaptiveBgHex = effectiveBg
                )
            } finally {
                if (!master1024.isRecycled) master1024.recycle()
            }

            commitIconDirectoryAtomically(projectDir, stagingIconDir)

            GeneratedIconPaths(
                icon512RelativePath = "$PROJECTS_DIR_NAME/$storageId/$ICON_DIR_NAME/$ICON_512_FILENAME",
                originalIconRelativePath = "$PROJECTS_DIR_NAME/$storageId/$ICON_DIR_NAME/$ORIGINAL_ICON_FILENAME"
            )
        } catch (t: Throwable) {
            stagingIconDir.deleteRecursively()
            throw t
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    suspend fun writePresetIconAssets(
        storageId: String,
        iconKey: ProjectIconKey,
        backgroundHex: String
    ): GeneratedIconPaths = withContext(Dispatchers.IO) {
        val projectDir = getProjectDirectory(storageId)
        val stagingIconDir = File(projectDir, "icon_tmp_${UUID.randomUUID()}")
        stagingIconDir.mkdirs()

        try {
            val master1024 = ProjectIconProcessor.renderPresetIconBitmap(
                iconKey = iconKey,
                backgroundHex = backgroundHex,
                sizePx = MASTER_OUTPUT_SIZE_PX
            )
            try {
                LauncherIconGenerator.writeLauncherSuite(
                    targetIconDir = stagingIconDir,
                    master1024 = master1024,
                    adaptiveBgHex = backgroundHex
                )
            } finally {
                if (!master1024.isRecycled) master1024.recycle()
            }

            commitIconDirectoryAtomically(projectDir, stagingIconDir)

            GeneratedIconPaths(
                icon512RelativePath = "$PROJECTS_DIR_NAME/$storageId/$ICON_DIR_NAME/$ICON_512_FILENAME",
                originalIconRelativePath = null
            )
        } catch (t: Throwable) {
            stagingIconDir.deleteRecursively()
            throw t
        }
    }

    suspend fun writeProjectMetadata(project: AppProject) = withContext(Dispatchers.IO) {
        val projectDir = getProjectDirectory(project.storageId)
        projectDir.mkdirs()

        val metadataFile = File(projectDir, METADATA_FILENAME)
        val tempFile = File(projectDir, "$METADATA_FILENAME.tmp")

        val json = JSONObject().apply {
            put("id", project.id)
            put("storageId", project.storageId)
            put("name", project.name)
            put("packageName", project.packageName)
            put("iconType", project.iconType.key)
            put("iconKey", project.iconKey.key)
            put("adaptiveBgHex", project.adaptiveBgHex)
            put("iconFilePath", project.iconFilePath ?: JSONObject.NULL)
            put("originalIconPath", project.originalIconPath ?: JSONObject.NULL)
            put("profileImagePath", project.profileImagePath ?: JSONObject.NULL)
            put("profileImageOriginalPath", project.profileImageOriginalPath ?: JSONObject.NULL)
            put("splashConfigJson", project.splashConfigJson ?: JSONObject.NULL)
            put("createdAtEpochMillis", project.createdAtEpochMillis)
            put("lastModifiedEpochMillis", project.lastModifiedEpochMillis)
            put("iconVersion", project.iconVersion)
            put(
                "densities",
                JSONArray(ProjectIconProcessor.LAUNCHER_DENSITIES.map { it.folderName })
            )
        }

        try {
            tempFile.writeText(json.toString(2), Charsets.UTF_8)
            if (metadataFile.exists()) {
                metadataFile.delete()
            }
            if (!tempFile.renameTo(metadataFile)) {
                tempFile.copyTo(metadataFile, overwrite = true)
                tempFile.delete()
            }
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    suspend fun writeProfileImageAssets(
        storageId: String,
        originalImageFile: File,
        cropParams: ProfileImageCropParams
    ): GeneratedProfileImagePaths = withContext(Dispatchers.IO) {
        val projectDir = getProjectDirectory(storageId)
        val profileDir = File(projectDir, "${ProjectMediaStorage.MEDIA_DIR_NAME}/$PROFILE_DIR_NAME")
        profileDir.mkdirs()

        val sourceBitmap = when (val res = ImageDecoderCompat.decodeFile(originalImageFile, applyExif = true)) {
            is ImageOperationResult.Success -> res.data.bitmap
            is ImageOperationResult.Failure -> throw ImageProcessingException(
                error = res.error,
                detail = res.debugDetail ?: "Failed to decode profile image"
            )
        }

        try {
            ProfileImageProcessor.writeProfileAssets(
                profileDir = profileDir,
                originalImageFile = originalImageFile,
                sourceBitmap = sourceBitmap,
                cropParams = cropParams
            )

            GeneratedProfileImagePaths(
                profile512RelativePath =
                    "$PROJECTS_DIR_NAME/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/$PROFILE_DIR_NAME/$PROFILE_512_FILENAME",
                originalProfileRelativePath =
                    "$PROJECTS_DIR_NAME/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/$PROFILE_DIR_NAME/$PROFILE_ORIGINAL_FILENAME"
            )
        } finally {
            if (!sourceBitmap.isRecycled) sourceBitmap.recycle()
        }
    }

    suspend fun deleteProfileImageAssets(storageId: String) = withContext(Dispatchers.IO) {
        val profileDir = File(
            getProjectDirectory(storageId),
            "${ProjectMediaStorage.MEDIA_DIR_NAME}/$PROFILE_DIR_NAME"
        )
        if (profileDir.exists()) {
            profileDir.deleteRecursively()
        }
    }

    suspend fun writeSplashBackgroundAsset(
        storageId: String,
        sourceFile: File
    ): String = withContext(Dispatchers.IO) {
        writeSplashScaledAsset(
            storageId = storageId,
            sourceFile = sourceFile,
            fileName = SPLASH_BG_FILENAME,
            maxDimensionPx = 1440,
            usePng = false
        )
    }

    suspend fun writeSplashLogoAsset(
        storageId: String,
        sourceFile: File
    ): String = withContext(Dispatchers.IO) {
        writeSplashScaledAsset(
            storageId = storageId,
            sourceFile = sourceFile,
            fileName = SPLASH_LOGO_FILENAME,
            maxDimensionPx = 768,
            usePng = true
        )
    }

    private fun writeSplashScaledAsset(
        storageId: String,
        sourceFile: File,
        fileName: String,
        maxDimensionPx: Int,
        usePng: Boolean
    ): String {
        val projectDir = getProjectDirectory(storageId)
        val splashDir = File(projectDir, "${ProjectMediaStorage.MEDIA_DIR_NAME}/$SPLASH_DIR_NAME")
        splashDir.mkdirs()

        val decoded = when (val res = ImageDecoderCompat.decodeFile(sourceFile, applyExif = true)) {
            is ImageOperationResult.Success -> res.data.bitmap
            is ImageOperationResult.Failure -> throw ImageProcessingException(
                error = res.error,
                detail = res.debugDetail ?: "Failed to decode splash image"
            )
        }

        val scaled = try {
            val maxSide = maxOf(decoded.width, decoded.height)
            if (maxSide > maxDimensionPx && maxSide > 0) {
                val ratio = maxDimensionPx.toFloat() / maxSide.toFloat()
                val targetW = (decoded.width * ratio).toInt().coerceAtLeast(1)
                val targetH = (decoded.height * ratio).toInt().coerceAtLeast(1)
                android.graphics.Bitmap.createScaledBitmap(decoded, targetW, targetH, true)
            } else {
                decoded
            }
        } catch (t: Throwable) {
            if (!decoded.isRecycled) decoded.recycle()
            throw t
        }

        val targetFile = File(splashDir, fileName)
        val tempFile = File(splashDir, "$fileName.tmp")
        try {
            tempFile.outputStream().use { out ->
                val format = if (usePng) {
                    android.graphics.Bitmap.CompressFormat.PNG
                } else {
                    android.graphics.Bitmap.CompressFormat.JPEG
                }
                val quality = if (usePng) 100 else 88
                if (!scaled.compress(format, quality, out)) {
                    throw IOException("Failed compressing splash asset")
                }
                out.flush()
            }
            if (targetFile.exists()) targetFile.delete()
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            return "$PROJECTS_DIR_NAME/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/$SPLASH_DIR_NAME/$fileName"
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        } finally {
            if (scaled !== decoded && !scaled.isRecycled) scaled.recycle()
            if (!decoded.isRecycled) decoded.recycle()
        }
    }

    suspend fun deleteSplashAsset(relativePath: String?) = withContext(Dispatchers.IO) {
        if (relativePath.isNullOrBlank()) return@withContext
        val file = File(appFilesDir, relativePath)
        if (file.exists() && file.path.contains("/${ProjectMediaStorage.MEDIA_DIR_NAME}/$SPLASH_DIR_NAME/")) {
            file.delete()
        }
    }

    suspend fun deleteProjectDirectory(storageId: String) = withContext(Dispatchers.IO) {
        val projectDir = getProjectDirectory(storageId)
        if (projectDir.exists()) {
            projectDir.deleteRecursively()
        }
    }

    private fun commitIconDirectoryAtomically(projectDir: File, stagingIconDir: File) {
        val activeIconDir = File(projectDir, ICON_DIR_NAME)
        val backupIconDir = File(projectDir, "icon_bak_${UUID.randomUUID()}")

        if (activeIconDir.exists()) {
            if (!activeIconDir.renameTo(backupIconDir)) {
                throw IOException("Failed to prepare backup for icon update")
            }
        }

        if (!stagingIconDir.renameTo(activeIconDir)) {
            if (backupIconDir.exists()) {
                backupIconDir.renameTo(activeIconDir)
            }
            stagingIconDir.deleteRecursively()
            throw IOException("Failed to commit icon assets")
        }

        if (backupIconDir.exists()) {
            backupIconDir.deleteRecursively()
        }
    }

    fun getGeneratedAssetSummary(project: AppProject): Boolean {
        val iconFile = resolveProjectFile(project.iconFilePath)
        val metadataFile = File(getProjectDirectory(project.storageId), METADATA_FILENAME)
        return iconFile != null && metadataFile.exists()
    }

    companion object {
        const val PROJECTS_DIR_NAME = "projects"
        const val STAGING_DIR_NAME = "icon_staging"
        const val ICON_DIR_NAME = "icon"
        const val ADAPTIVE_DIR_NAME = "adaptive"
        const val ORIGINAL_ICON_FILENAME = "original.png"
        const val ICON_512_FILENAME = "icon_512.png"
        const val PROFILE_DIR_NAME = "profile"
        const val PROFILE_512_FILENAME = "profile_512.png"
        const val PROFILE_ORIGINAL_FILENAME = "profile_original.png"
        const val SPLASH_DIR_NAME = "splash"
        const val SPLASH_BG_FILENAME = "splash_bg.jpg"
        const val SPLASH_LOGO_FILENAME = "splash_logo.png"
        const val METADATA_FILENAME = "metadata.json"
    }
}
