package com.example.storage

import android.content.Context
import android.os.StatFs
import com.example.models.ProjectStorageSummary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

class ProjectStorageAnalyzer(
    private val context: Context,
    private val fileStorage: ProjectFileStorage
) {
    private val appFilesDir: File = context.applicationContext.filesDir

    suspend fun analyzeProjectStorage(storageId: String): ProjectStorageSummary =
        withContext(Dispatchers.IO) {
            val projectDir = fileStorage.getProjectDirectory(storageId)
            val mediaBytes = directorySizeBytes(File(projectDir, ProjectMediaStorage.MEDIA_DIR_NAME))
            val iconBytes = directorySizeBytes(File(projectDir, ProjectFileStorage.ICON_DIR_NAME))
            val backupBytes = directorySizeBytes(File(projectDir, ProjectBackupManager.BACKUPS_DIR_NAME))
            val totalProjectBytes = directorySizeBytes(projectDir)
            val otherBytes = (totalProjectBytes - mediaBytes - iconBytes - backupBytes).coerceAtLeast(0L)

            ProjectStorageSummary(
                projectBytes = totalProjectBytes,
                mediaBytes = mediaBytes,
                iconBytes = iconBytes,
                backupBytes = backupBytes,
                otherBytes = otherBytes,
                availableDeviceBytes = queryAvailableDeviceBytes()
            )
        }

    fun queryAvailableDeviceBytes(): Long? = try {
        appFilesDir.mkdirs()
        val stat = StatFs(appFilesDir.absolutePath)
        if (stat.totalBytes > 0L) stat.availableBytes else null
    } catch (_: Throwable) {
        null
    }

    private fun directorySizeBytes(dir: File): Long {
        if (!dir.exists()) return 0L
        if (dir.isFile) return dir.length()
        var total = 0L
        dir.walkTopDown().forEach { file ->
            if (file.isFile) {
                total += file.length()
            }
        }
        return total
    }
}
