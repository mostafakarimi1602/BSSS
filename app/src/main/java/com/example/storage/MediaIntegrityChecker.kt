package com.example.storage

import android.content.Context
import android.graphics.BitmapFactory
import com.example.models.ActionValidator
import com.example.models.DuplicateMediaGroup
import com.example.models.MediaIntegrityIssue
import com.example.models.MediaIntegrityReport
import com.example.models.MediaKind
import com.example.models.SplashConfigCodec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.security.MessageDigest

class MediaIntegrityChecker(
    private val context: Context,
    private val fileStorage: ProjectFileStorage,
    private val projectDao: ProjectDao,
    private val actionDao: ActionDao
) {
    private val appFilesDir: File = context.applicationContext.filesDir

    suspend fun inspectProject(projectId: Long): MediaIntegrityReport? = withContext(Dispatchers.IO) {
        val project = projectDao.getProjectById(projectId) ?: return@withContext null
        val storageId = project.storageId
        val projectDir = fileStorage.getProjectDirectory(storageId)
        val mediaRoot = File(projectDir, ProjectMediaStorage.MEDIA_DIR_NAME)
        val expectedPrefix =
            "${ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/"

        val actions = actionDao.getActionsForProject(projectId)
        val profileMasterPath = if (!project.profileImagePath.isNullOrBlank()) {
            "${expectedPrefix}${ProjectFileStorage.PROFILE_DIR_NAME}/${com.example.image.ProfileImageProcessor.PROFILE_1024_FILENAME}"
        } else {
            null
        }
        val profileRefs = listOfNotNull(
            project.profileImagePath?.takeIf(String::isNotBlank),
            project.profileImageOriginalPath?.takeIf(String::isNotBlank),
            profileMasterPath?.takeIf { File(appFilesDir, it).exists() }
        )
        val splashRefs = SplashConfigCodec.decode(project.splashConfigJson).referencedMediaPaths()
        val referencedPaths = (
            actions.mapNotNull { it.mediaRelativePath?.takeIf(String::isNotBlank) } +
                profileRefs +
                splashRefs
            ).distinct()

        val missingFiles = mutableListOf<MediaIntegrityIssue>()
        val invalidReferences = mutableListOf<MediaIntegrityIssue>()
        val corruptedFiles = mutableListOf<MediaIntegrityIssue>()
        val validReferencedPaths = mutableSetOf<String>()

        // 1. Validate every DB media reference
        for (ref in referencedPaths) {
            if (!ActionValidator.isSafeMediaRelativePath(ref) || !ref.startsWith(expectedPrefix)) {
                invalidReferences.add(
                    MediaIntegrityIssue(
                        relativePath = ref,
                        reason = "invalid_prefix_or_traversal"
                    )
                )
                continue
            }

            val resolved = try {
                val mediaCanonical = mediaRoot.canonicalFile
                val candidate = File(appFilesDir, ref).canonicalFile
                if (!candidate.path.startsWith(mediaCanonical.path + File.separator)) {
                    invalidReferences.add(
                        MediaIntegrityIssue(
                            relativePath = ref,
                            reason = "escaped_media_dir"
                        )
                    )
                    null
                } else {
                    candidate
                }
            } catch (_: Throwable) {
                invalidReferences.add(
                    MediaIntegrityIssue(
                        relativePath = ref,
                        reason = "unresolvable_path"
                    )
                )
                null
            } ?: continue

            if (!resolved.exists() || !resolved.isFile) {
                missingFiles.add(
                    MediaIntegrityIssue(
                        relativePath = ref,
                        reason = "missing_on_disk"
                    )
                )
                continue
            }

            validReferencedPaths.add(ref)
        }

        // 2. Scan all files on disk under media/
        val diskFiles = mutableListOf<Pair<String, File>>()
        if (mediaRoot.exists() && mediaRoot.isDirectory) {
            val baseCanonical = appFilesDir.canonicalPath
            mediaRoot.walkTopDown().forEach { file ->
                if (file.isFile && !file.name.endsWith(".tmp")) {
                    val rel = file.canonicalPath.removePrefix(baseCanonical)
                        .trimStart(File.separatorChar)
                        .replace(File.separatorChar, '/')
                    diskFiles.add(rel to file)
                }
            }
        }

        val unusedMedia = mutableListOf<MediaIntegrityIssue>()
        val bySha256 = mutableMapOf<String, MutableList<Pair<String, Long>>>()

        for ((relPath, file) in diskFiles) {
            val size = file.length()
            if (size == 0L || !file.canRead()) {
                corruptedFiles.add(
                    MediaIntegrityIssue(
                        relativePath = relPath,
                        reason = if (size == 0L) "empty_file" else "unreadable_file",
                        sizeBytes = size
                    )
                )
            } else if (relPath.contains("/${MediaKind.IMAGE.folderName}/") && !hasValidImageHeader(file)) {
                corruptedFiles.add(
                    MediaIntegrityIssue(
                        relativePath = relPath,
                        reason = "corrupted_image_header",
                        sizeBytes = size
                    )
                )
            }

            if (relPath !in validReferencedPaths) {
                unusedMedia.add(
                    MediaIntegrityIssue(
                        relativePath = relPath,
                        reason = "unused_media",
                        sizeBytes = size
                    )
                )
            }

            if (size > 0L && file.canRead()) {
                val hash = runCatching { computeSha256(file) }.getOrNull()
                if (hash != null) {
                    bySha256.getOrPut(hash) { mutableListOf() }.add(relPath to size)
                }
            }
        }

        val duplicateGroups = bySha256.entries
            .filter { it.value.size > 1 }
            .map { (hash, entries) ->
                DuplicateMediaGroup(
                    sha256 = hash,
                    relativePaths = entries.map { it.first }.sorted(),
                    singleFileSizeBytes = entries.first().second
                )
            }
            .sortedByDescending { it.singleFileSizeBytes * (it.relativePaths.size - 1) }

        MediaIntegrityReport(
            checkedAtEpochMillis = System.currentTimeMillis(),
            referencedCount = referencedPaths.size,
            diskFilesCount = diskFiles.size,
            missingFiles = missingFiles,
            invalidReferences = invalidReferences,
            corruptedFiles = corruptedFiles,
            unusedMedia = unusedMedia.sortedByDescending { it.sizeBytes },
            duplicateGroups = duplicateGroups
        )
    }

    /**
     * Safely removes ONLY unused media files inside the project's private media directory.
     * Re-checks the database reference count immediately before deleting each file so
     * referenced media can never be deleted automatically.
     */
    suspend fun cleanupUnusedMedia(projectId: Long, candidatePaths: List<String>): Int =
        withContext(Dispatchers.IO) {
            val project = projectDao.getProjectById(projectId) ?: return@withContext 0
            val storageId = project.storageId
            val mediaRoot = File(
                fileStorage.getProjectDirectory(storageId),
                ProjectMediaStorage.MEDIA_DIR_NAME
            ).canonicalFile
            val expectedPrefix =
                "${ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/"

            var deletedCount = 0
            for (rel in candidatePaths.distinct()) {
                if (!ActionValidator.isSafeMediaRelativePath(rel) || !rel.startsWith(expectedPrefix)) {
                    continue
                }
                val profileMasterPath = if (!project.profileImagePath.isNullOrBlank()) {
                    "${expectedPrefix}${ProjectFileStorage.PROFILE_DIR_NAME}/${com.example.image.ProfileImageProcessor.PROFILE_1024_FILENAME}"
                } else {
                    null
                }
                val splashRefs = SplashConfigCodec.decode(project.splashConfigJson).referencedMediaPaths()
                if (rel == project.profileImagePath ||
                    rel == project.profileImageOriginalPath ||
                    rel == profileMasterPath ||
                    rel in splashRefs
                ) {
                    continue // Safety guard: never delete active project profile or splash assets
                }
                val refCount = actionDao.countActionsReferencingMedia(projectId, rel)
                if (refCount > 0) {
                    continue // Safety guard: never delete referenced media
                }
                val candidate = try {
                    File(appFilesDir, rel).canonicalFile
                } catch (_: Throwable) {
                    continue
                }
                if (candidate.path.startsWith(mediaRoot.path + File.separator) &&
                    candidate.exists() && candidate.isFile && candidate.delete()
                ) {
                    deletedCount++
                }
            }
            deletedCount
        }

    private fun hasValidImageHeader(file: File): Boolean = try {
        val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, opts)
        opts.outWidth > 0 && opts.outHeight > 0
    } catch (_: Throwable) {
        false
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(16 * 1024)
        FileInputStream(file).use { input ->
            while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
