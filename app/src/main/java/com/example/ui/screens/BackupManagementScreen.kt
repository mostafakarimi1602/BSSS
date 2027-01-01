package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.HealthAndSafety
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Storage
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PersianDateFormatter
import com.example.models.BackupKind
import com.example.models.BackupRecord
import com.example.models.MediaIntegrityReport
import com.example.models.ProjectStorageSummary
import com.example.ui.BackupManagerUiState
import com.example.ui.components.CleanupOldBackupsDialog
import com.example.ui.components.CleanupUnusedMediaDialog
import com.example.ui.components.DeleteBackupConfirmDialog
import com.example.ui.components.RestoreBackupConfirmDialog
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

@Composable
fun BackupManagementScreen(
    uiState: BackupManagerUiState,
    onBackClick: () -> Unit,
    onCreateBackupClick: () -> Unit,
    onExportToUri: (android.net.Uri) -> Unit,
    onRunIntegrityCheck: () -> Unit,
    onRequestCleanupUnused: () -> Unit,
    onConfirmCleanupUnused: () -> Unit,
    onDismissCleanupUnused: () -> Unit,
    onRequestCleanupOldBackups: () -> Unit,
    onConfirmCleanupOldBackups: () -> Unit,
    onDismissCleanupOldBackups: () -> Unit,
    onRequestRestore: (BackupRecord) -> Unit,
    onConfirmRestore: () -> Unit,
    onDismissRestore: () -> Unit,
    onRequestDeleteBackup: (BackupRecord) -> Unit,
    onConfirmDeleteBackup: () -> Unit,
    onDismissDeleteBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/zip")
    ) { uri ->
        if (uri != null) onExportToUri(uri)
    }

    uiState.pendingRestoreBackup?.let { record ->
        RestoreBackupConfirmDialog(
            record = record,
            onDismiss = onDismissRestore,
            onConfirm = onConfirmRestore
        )
    }

    uiState.pendingDeleteBackup?.let { record ->
        DeleteBackupConfirmDialog(
            record = record,
            onDismiss = onDismissDeleteBackup,
            onConfirm = onConfirmDeleteBackup
        )
    }

    if (uiState.showCleanupUnusedDialog) {
        CleanupUnusedMediaDialog(
            unusedCount = uiState.integrityReport?.unusedMedia?.size ?: 0,
            onDismiss = onDismissCleanupUnused,
            onConfirm = onConfirmCleanupUnused
        )
    }

    if (uiState.showCleanupOldBackupsDialog) {
        CleanupOldBackupsDialog(
            onDismiss = onDismissCleanupOldBackups,
            onConfirm = onConfirmCleanupOldBackups
        )
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("backup_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.backup_manager_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = uiState.project?.name ?: stringResource(R.string.backup_manager_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }

        if (uiState.progress.isActive) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 6.dp)
                    .testTag("backup_progress_banner"),
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.primaryContainer
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp
                        )
                        Text(
                            text = stringResource(
                                uiState.progress.labelRes ?: R.string.backup_progress_creating
                            ),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                    LinearProgressIndicator(
                        progress = { uiState.progress.fraction.coerceIn(0f, 1f) },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .testTag("backup_manager_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Primary actions card
            item(key = "primary_actions") {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = onCreateBackupClick,
                            enabled = !uiState.progress.isActive && uiState.project != null,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("backup_create_now_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Backup,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_create_full_backup),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = {
                                val safeName = (uiState.project?.packageName ?: "project")
                                    .replace(Regex("[^a-zA-Z0-9._-]"), "_")
                                exportLauncher.launch("${safeName}.bsz")
                            },
                            enabled = !uiState.progress.isActive && uiState.project != null,
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("backup_export_bsz_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_export_project_bsz),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    OutlinedButton(
                        onClick = onRequestCleanupOldBackups,
                        enabled = !uiState.progress.isActive &&
                            uiState.backups.count { it.kind == BackupKind.AUTO } > 2,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp)
                            .testTag("backup_cleanup_old_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.action_cleanup_old_backups))
                    }
                }
            }

            // Storage breakdown card
            item(key = "storage_summary") {
                StorageSummaryCard(
                    summary = uiState.storageSummary,
                    formatSize = { bytes -> formatFileSizePersian(context, bytes) }
                )
            }

            // Media integrity checker card
            item(key = "media_integrity") {
                MediaIntegrityCard(
                    report = uiState.integrityReport,
                    isChecking = uiState.isCheckingIntegrity,
                    onRunCheck = onRunIntegrityCheck,
                    onCleanupUnused = onRequestCleanupUnused
                )
            }

            // Backup history header
            item(key = "history_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.History,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                    Text(
                        text = stringResource(R.string.backup_history_title),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
            }

            if (uiState.backups.isEmpty()) {
                item(key = "history_empty") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier.padding(18.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderZip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(R.string.backup_history_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            } else {
                items(
                    items = uiState.backups,
                    key = { it.fileName }
                ) { record ->
                    BackupRecordCard(
                        record = record,
                        formattedSize = formatFileSizePersian(context, record.sizeBytes),
                        enabled = !uiState.progress.isActive,
                        onRestore = { onRequestRestore(record) },
                        onDelete = { onRequestDeleteBackup(record) }
                    )
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun StorageSummaryCard(
    summary: ProjectStorageSummary?,
    formatSize: (Long) -> String
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("storage_summary_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Storage,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(
                    text = stringResource(R.string.backup_storage_section_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (summary != null) {
                StorageStatRow(stringResource(R.string.backup_storage_total), formatSize(summary.projectBytes))
                StorageStatRow(stringResource(R.string.backup_storage_media), formatSize(summary.mediaBytes))
                StorageStatRow(stringResource(R.string.backup_storage_icons), formatSize(summary.iconBytes))
                StorageStatRow(stringResource(R.string.backup_storage_backups), formatSize(summary.backupBytes))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
                StorageStatRow(
                    label = stringResource(R.string.backup_storage_available),
                    value = summary.availableDeviceBytes?.let(formatSize)
                        ?: stringResource(R.string.backup_storage_unavailable),
                    emphasize = true
                )
            }
        }
    }
}

@Composable
private fun StorageStatRow(
    label: String,
    value: String,
    emphasize: Boolean = false
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = label,
            style = if (emphasize) MaterialTheme.typography.labelLarge else MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = value,
            style = if (emphasize) {
                MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.Bold)
            } else {
                MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium)
            },
            color = if (emphasize) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun MediaIntegrityCard(
    report: MediaIntegrityReport?,
    isChecking: Boolean,
    onRunCheck: () -> Unit,
    onCleanupUnused: () -> Unit
) {
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("media_integrity_card"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.HealthAndSafety,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = stringResource(R.string.backup_integrity_title),
                    style = MaterialTheme.typography.titleMedium
                )
            }

            if (report == null) {
                Text(
                    text = stringResource(R.string.backup_integrity_not_run),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else if (report.isHealthy && report.unusedMedia.isEmpty() && report.duplicateGroups.isEmpty()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                    Text(
                        text = stringResource(R.string.backup_integrity_healthy),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.secondary
                    )
                }
            } else {
                Text(
                    text = stringResource(
                        R.string.backup_integrity_missing,
                        PersianDateFormatter.formatInt(report.missingFiles.size)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (report.missingFiles.isNotEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.backup_integrity_invalid,
                        PersianDateFormatter.formatInt(report.invalidReferences.size)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (report.invalidReferences.isNotEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.backup_integrity_corrupted,
                        PersianDateFormatter.formatInt(report.corruptedFiles.size)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = if (report.corruptedFiles.isNotEmpty()) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.backup_integrity_unused,
                        PersianDateFormatter.formatInt(report.unusedMedia.size)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(
                        R.string.backup_integrity_duplicates,
                        PersianDateFormatter.formatInt(report.duplicateGroups.size)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.backup_integrity_safe_note),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilledTonalButton(
                    onClick = onRunCheck,
                    enabled = !isChecking,
                    modifier = Modifier
                        .weight(1f)
                        .height(48.dp)
                        .testTag("integrity_check_button")
                ) {
                    if (isChecking) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.HealthAndSafety,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_check_media_integrity),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                if (report != null && report.unusedMedia.isNotEmpty()) {
                    OutlinedButton(
                        onClick = onCleanupUnused,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("integrity_cleanup_unused_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CleaningServices,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(
                            text = stringResource(R.string.action_cleanup_unused_media),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BackupRecordCard(
    record: BackupRecord,
    formattedSize: String,
    enabled: Boolean,
    onRestore: () -> Unit,
    onDelete: () -> Unit
) {
    val kindLabel = when (record.kind) {
        BackupKind.AUTO -> stringResource(R.string.backup_kind_auto)
        BackupKind.MANUAL -> stringResource(R.string.backup_kind_manual)
        BackupKind.RECOVERY -> stringResource(R.string.backup_kind_recovery)
    }
    val dateLabel = formatBackupDateTime(record.createdAtEpochMillis)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("backup_record_${record.fileName}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(
            1.dp,
            if (record.isValidArchive) MaterialTheme.colorScheme.outlineVariant
            else MaterialTheme.colorScheme.error.copy(alpha = 0.5f)
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Surface(
                        shape = MaterialTheme.shapes.extraSmall,
                        color = when {
                            !record.isValidArchive -> MaterialTheme.colorScheme.errorContainer
                            record.kind == BackupKind.RECOVERY -> MaterialTheme.colorScheme.tertiaryContainer
                            record.kind == BackupKind.MANUAL -> MaterialTheme.colorScheme.primaryContainer
                            else -> MaterialTheme.colorScheme.secondaryContainer
                        }
                    ) {
                        Text(
                            text = if (record.isValidArchive) kindLabel else stringResource(R.string.backup_corrupted_badge),
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                        )
                    }
                    Text(
                        text = dateLabel,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Text(
                    text = formattedSize,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (record.isValidArchive) {
                Text(
                    text = stringResource(
                        R.string.backup_item_counts,
                        PersianDateFormatter.formatInt(record.pagesCount),
                        PersianDateFormatter.formatInt(record.buttonsCount),
                        PersianDateFormatter.formatInt(record.listsCount),
                        PersianDateFormatter.formatInt(record.actionsCount),
                        PersianDateFormatter.formatInt(record.mediaCount)
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (!record.isValidArchive) {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.weight(1f))
                }

                TextButton(
                    onClick = onRestore,
                    enabled = enabled && record.isValidArchive,
                    modifier = Modifier.testTag("backup_restore_${record.fileName}")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.action_restore_backup))
                }

                IconButton(
                    onClick = onDelete,
                    enabled = enabled,
                    modifier = Modifier.testTag("backup_delete_${record.fileName}")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete_backup),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

private fun formatFileSizePersian(context: android.content.Context, bytes: Long): String {
    val safe = bytes.coerceAtLeast(0L)
    return when {
        safe < 1024L -> context.getString(R.string.size_bytes, PersianDateFormatter.formatInt(safe.toInt()))
        safe < 1024L * 1024L -> {
            val kb = String.format(Locale.US, "%.1f", safe / 1024.0)
            context.getString(R.string.size_kb, PersianDateFormatter.toPersianDigits(kb))
        }
        safe < 1024L * 1024L * 1024L -> {
            val mb = String.format(Locale.US, "%.2f", safe / (1024.0 * 1024.0))
            context.getString(R.string.size_mb, PersianDateFormatter.toPersianDigits(mb))
        }
        else -> {
            val gb = String.format(Locale.US, "%.2f", safe / (1024.0 * 1024.0 * 1024.0))
            context.getString(R.string.size_gb, PersianDateFormatter.toPersianDigits(gb))
        }
    }
}

private fun formatBackupDateTime(epochMillis: Long): String = try {
    val zdt = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault())
    val formatted = DateTimeFormatter.ofPattern("yyyy/MM/dd HH:mm").format(zdt)
    PersianDateFormatter.toPersianDigits(formatted)
} catch (_: Throwable) {
    "—"
}
