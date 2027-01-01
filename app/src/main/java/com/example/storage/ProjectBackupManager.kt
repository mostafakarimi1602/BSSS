package com.example.storage

import com.example.models.ActionConfigCodec
import com.example.models.AppProject
import com.example.models.ElementAction
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.models.ProjectPage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class BackupSnapshotInfo(
    val fileName: String,
    val createdAtEpochMillis: Long,
    val pagesCount: Int,
    val buttonsCount: Int,
    val listsCount: Int,
    val actionsCount: Int = 0
)

class ProjectBackupManager(
    private val fileStorage: ProjectFileStorage
) {

    suspend fun writeSnapshot(
        project: AppProject,
        pages: List<ProjectPage>,
        buttons: List<ProjectButton>,
        lists: List<ProjectList>,
        actions: List<ElementAction> = emptyList(),
        timestampMillis: Long = System.currentTimeMillis()
    ): Result<BackupSnapshotInfo> = withContext(Dispatchers.IO) {
        runCatching {
            val backupsDir = File(
                fileStorage.getProjectDirectory(project.storageId),
                BACKUPS_DIR_NAME
            ).apply { mkdirs() }

            val json = JSONObject().apply {
                put("schemaVersion", 7)
                put("backupTimestampEpochMillis", timestampMillis)
                put("project", JSONObject().apply {
                    put("id", project.id)
                    put("storageId", project.storageId)
                    put("name", project.name)
                    put("packageName", project.packageName)
                    put("iconType", project.iconType.key)
                    put("iconKey", project.iconKey.key)
                    put("adaptiveBgHex", project.adaptiveBgHex)
                    put("profileImagePath", project.profileImagePath ?: JSONObject.NULL)
                    put("profileImageOriginalPath", project.profileImageOriginalPath ?: JSONObject.NULL)
                    put("splashConfigJson", project.splashConfigJson ?: JSONObject.NULL)
                    put("createdAtEpochMillis", project.createdAtEpochMillis)
                    put("lastModifiedEpochMillis", project.lastModifiedEpochMillis)
                })
                put("pages", JSONArray().apply {
                    pages.forEach { page ->
                        put(JSONObject().apply {
                            put("id", page.id)
                            put("pageKey", page.pageKey)
                            put("elementId", page.effectiveElementId)
                            put("name", page.name)
                            put("title", page.title)
                            put("iconKey", page.iconKey.key)
                            put("displayOrder", page.displayOrder)
                            put("isHomePage", page.isHomePage)
                            put("createdAtEpochMillis", page.createdAtEpochMillis)
                            put("lastModifiedEpochMillis", page.lastModifiedEpochMillis)
                        })
                    }
                })
                put("buttons", JSONArray().apply {
                    buttons.forEach { button ->
                        put(JSONObject().apply {
                            put("id", button.id)
                            put("pageId", button.pageId)
                            put("elementId", button.effectiveElementId)
                            put("name", button.name)
                            put("displayText", button.displayText)
                            put("backgroundColorHex", button.backgroundColorHex)
                            put("gradientJson", com.example.models.GradientStyleCodec.encode(button.gradientStyle) ?: JSONObject.NULL)
                            put("textColorHex", button.textColorHex)
                            put("textSizeSp", button.textSizeSp)
                            put("widthDp", button.widthDp)
                            put("heightDp", button.heightDp)
                            put("cornerRadiusDp", button.cornerRadiusDp)
                            put("iconKey", button.effectiveIconKey)
                            put("iconColorHex", button.iconColorHex ?: JSONObject.NULL)
                            put("isPremium", button.isPremium)
                            put("lockedBgColorHex", button.lockedBgColorHex ?: JSONObject.NULL)
                            put("lockedTextColorHex", button.lockedTextColorHex ?: JSONObject.NULL)
                            put("lockedMessage", button.lockedMessage ?: JSONObject.NULL)
                            put("targetPageKey", button.targetPageKey ?: JSONObject.NULL)
                            put("displayOrder", button.displayOrder)
                            put("isEnabled", button.isEnabled)
                            put("updatedAtEpochMillis", button.updatedAtEpochMillis)
                        })
                    }
                })
                put("lists", JSONArray().apply {
                    lists.forEach { list ->
                        put(JSONObject().apply {
                            put("id", list.id)
                            put("pageId", list.pageId)
                            put("elementId", list.effectiveElementId)
                            put("name", list.name)
                            put("title", list.title)
                            put("backgroundColorHex", list.backgroundColorHex)
                            put("gradientJson", com.example.models.GradientStyleCodec.encode(list.gradientStyle) ?: JSONObject.NULL)
                            put("textColorHex", list.textColorHex)
                            put("textSizeSp", list.textSizeSp)
                            put("itemSpacingDp", list.itemSpacingDp)
                            put("isPremium", list.isPremium)
                            put("lockedBgColorHex", list.lockedBgColorHex ?: JSONObject.NULL)
                            put("lockedTextColorHex", list.lockedTextColorHex ?: JSONObject.NULL)
                            put("lockedMessage", list.lockedMessage ?: JSONObject.NULL)
                            put("displayOrder", list.displayOrder)
                            put("isEnabled", list.isEnabled)
                            put("updatedAtEpochMillis", list.updatedAtEpochMillis)
                            put("items", JSONArray().apply {
                                list.items.forEach { item ->
                                    put(JSONObject().apply {
                                        put("id", item.id)
                                        put("elementId", item.effectiveElementId)
                                        put("title", item.title)
                                        put("subtitle", item.subtitle)
                                        put("displayOrder", item.displayOrder)
                                    })
                                }
                            })
                        })
                    }
                })
                put("actions", JSONArray().apply {
                    actions.forEach { action ->
                        put(JSONObject().apply {
                            put("id", action.id)
                            put("projectId", action.projectId)
                            put("sourceType", action.sourceType.key)
                            put("sourceElementId", action.sourceElementId)
                            put("actionType", action.actionType.key)
                            put("config", JSONObject(ActionConfigCodec.encode(action.config)))
                            put("createdAtEpochMillis", action.createdAtEpochMillis)
                            put("lastModifiedEpochMillis", action.lastModifiedEpochMillis)
                        })
                    }
                })
            }

            val serialized = json.toString(2)
            writeTextAtomically(File(backupsDir, LATEST_BACKUP_FILENAME), serialized)

            val rollingName = "backup_$timestampMillis.json"
            writeTextAtomically(File(backupsDir, rollingName), serialized)
            pruneOldBackups(backupsDir)

            BackupSnapshotInfo(
                fileName = rollingName,
                createdAtEpochMillis = timestampMillis,
                pagesCount = pages.size,
                buttonsCount = buttons.size,
                listsCount = lists.size,
                actionsCount = actions.size
            )
        }
    }

    suspend fun getLatestBackupTimestamp(storageId: String): Long? = withContext(Dispatchers.IO) {
        val file = File(
            fileStorage.getProjectDirectory(storageId),
            "$BACKUPS_DIR_NAME/$LATEST_BACKUP_FILENAME"
        )
        if (!file.exists()) return@withContext null
        return@withContext try {
            val json = JSONObject(file.readText(Charsets.UTF_8))
            json.optLong("backupTimestampEpochMillis").takeIf { it > 0L }
        } catch (_: Throwable) {
            null
        }
    }

    private fun pruneOldBackups(backupsDir: File) {
        val rollingFiles = backupsDir.listFiles { file ->
            file.isFile &&
                file.name.startsWith("backup_") &&
                file.name.endsWith(".json") &&
                file.name != LATEST_BACKUP_FILENAME
        }?.sortedByDescending { it.name } ?: return

        if (rollingFiles.size > MAX_ROLLING_BACKUPS) {
            rollingFiles.drop(MAX_ROLLING_BACKUPS).forEach { it.delete() }
        }
    }

    private fun writeTextAtomically(target: File, content: String) {
        val temp = File(target.parentFile, "${target.name}.tmp")
        try {
            temp.writeText(content, Charsets.UTF_8)
            if (target.exists()) target.delete()
            if (!temp.renameTo(target)) {
                temp.copyTo(target, overwrite = true)
                temp.delete()
            }
        } catch (t: Throwable) {
            temp.delete()
            throw t
        }
    }

    companion object {
        const val BACKUPS_DIR_NAME = "backups"
        const val LATEST_BACKUP_FILENAME = "backup_latest.json"
        const val MAX_ROLLING_BACKUPS = 5
        const val AUTO_BACKUP_INTERVAL_MS = 5 * 60 * 1000L // 5 minutes
    }
}
