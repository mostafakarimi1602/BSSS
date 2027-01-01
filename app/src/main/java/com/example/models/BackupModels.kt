package com.example.models

import androidx.compose.runtime.Immutable

enum class BackupKind(val key: String) {
    AUTO("auto"),
    MANUAL("manual"),
    RECOVERY("recovery");

    companion object {
        fun fromKey(value: String?): BackupKind =
            entries.firstOrNull { it.key == value } ?: MANUAL
    }
}

@Immutable
data class BackupRecord(
    val fileName: String,
    val absolutePath: String,
    val kind: BackupKind,
    val createdAtEpochMillis: Long,
    val sizeBytes: Long,
    val pagesCount: Int,
    val buttonsCount: Int,
    val listsCount: Int,
    val actionsCount: Int,
    val mediaCount: Int,
    val archiveVersion: Int,
    val dataSchemaVersion: Int,
    val isValidArchive: Boolean = true
)

data class ArchiveManifest(
    val format: String,
    val archiveVersion: Int,
    val dataSchemaVersion: Int,
    val appVersion: String,
    val createdAtEpochMillis: Long,
    val backupKind: BackupKind,
    val projectName: String,
    val packageName: String,
    val storageId: String,
    val pagesCount: Int,
    val buttonsCount: Int,
    val listsCount: Int,
    val actionsCount: Int,
    val mediaCount: Int,
    val totalUncompressedBytes: Long,
    val checksums: Map<String, String>
)

enum class ArchiveValidationError {
    CORRUPTED_OR_UNREADABLE,
    INVALID_FORMAT,
    UNSUPPORTED_VERSION,
    MISSING_REQUIRED_FILE,
    PATH_TRAVERSAL_DETECTED,
    DUPLICATE_ENTRY_DETECTED,
    ARCHIVE_TOO_LARGE,
    CHECKSUM_MISMATCH,
    INVALID_JSON_PAYLOAD,
    INSUFFICIENT_STORAGE
}

class ArchiveException(
    val error: ArchiveValidationError,
    message: String,
    cause: Throwable? = null
) : Exception(message, cause)

enum class ImportConflictPolicy {
    ABORT,
    IMPORT_AS_NEW_COPY
}

@Immutable
data class ImportPreviewInfo(
    val tempArchivePath: String,
    val manifest: ArchiveManifest,
    val conflictingProjectId: Long? = null,
    val conflictingProjectName: String? = null,
    val conflictByPackageName: Boolean = false,
    val conflictByStorageId: Boolean = false,
    val archiveSizeBytes: Long = 0L
) {
    val hasConflict: Boolean
        get() = conflictingProjectId != null
}

@Immutable
data class MediaIntegrityIssue(
    val relativePath: String,
    val reason: String,
    val sizeBytes: Long = 0L
)

@Immutable
data class DuplicateMediaGroup(
    val sha256: String,
    val relativePaths: List<String>,
    val singleFileSizeBytes: Long
)

@Immutable
data class MediaIntegrityReport(
    val checkedAtEpochMillis: Long,
    val referencedCount: Int,
    val diskFilesCount: Int,
    val missingFiles: List<MediaIntegrityIssue> = emptyList(),
    val invalidReferences: List<MediaIntegrityIssue> = emptyList(),
    val corruptedFiles: List<MediaIntegrityIssue> = emptyList(),
    val unusedMedia: List<MediaIntegrityIssue> = emptyList(),
    val duplicateGroups: List<DuplicateMediaGroup> = emptyList()
) {
    val totalIssuesCount: Int
        get() = missingFiles.size +
            invalidReferences.size +
            corruptedFiles.size +
            unusedMedia.size +
            duplicateGroups.size

    val isHealthy: Boolean
        get() = missingFiles.isEmpty() &&
            invalidReferences.isEmpty() &&
            corruptedFiles.isEmpty()
}

@Immutable
data class ProjectStorageSummary(
    val projectBytes: Long,
    val mediaBytes: Long,
    val iconBytes: Long,
    val backupBytes: Long,
    val otherBytes: Long,
    val availableDeviceBytes: Long?
)

@Immutable
data class BackupProgressState(
    val isActive: Boolean = false,
    val fraction: Float = 0f,
    val labelRes: Int? = null
)

@Immutable
data class UnsavedDraftSnapshot(
    val projectId: Long,
    val formType: String, // "button" or "list"
    val targetPageId: Long,
    val editingElementId: Long?,
    val payloadJson: String,
    val savedAtEpochMillis: Long
)

sealed interface BackupOperationResult<out T> {
    data class Success<T>(val data: T) : BackupOperationResult<T>
    data class ValidationError(val error: ArchiveValidationError, val detail: String = "") :
        BackupOperationResult<Nothing>
    data class Conflict(val preview: ImportPreviewInfo) : BackupOperationResult<Nothing>
    data class ProjectNotFound(val projectId: Long) : BackupOperationResult<Nothing>
    data class Failure(val cause: Throwable) : BackupOperationResult<Nothing>
}
