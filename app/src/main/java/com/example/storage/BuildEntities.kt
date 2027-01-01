package com.example.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import com.example.apk.BuildRecord

@Entity(
    tableName = "project_build_configs",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["project_id"], unique = true)
    ]
)
data class BuildConfigEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "version_name")
    val versionName: String,
    @ColumnInfo(name = "version_code")
    val versionCode: Int,
    @ColumnInfo(name = "last_built_at_epoch_millis")
    val lastBuiltAtEpochMillis: Long? = null,
    @ColumnInfo(name = "updated_at_epoch_millis")
    val updatedAtEpochMillis: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "build_records",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["project_id"]),
        Index(value = ["project_id", "created_at_epoch_millis"])
    ]
)
data class BuildRecordEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "app_name")
    val appName: String,
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "version_name")
    val versionName: String,
    @ColumnInfo(name = "version_code")
    val versionCode: Int,
    @ColumnInfo(name = "status")
    val status: String,
    @ColumnInfo(name = "output_file_name")
    val outputFileName: String? = null,
    @ColumnInfo(name = "output_location")
    val outputLocation: String? = null,
    @ColumnInfo(name = "size_bytes")
    val sizeBytes: Long = 0L,
    @ColumnInfo(name = "signature_sha256")
    val signatureSha256: String? = null,
    @ColumnInfo(name = "error_message")
    val errorMessage: String? = null,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long = System.currentTimeMillis()
) {
    fun toDomain(): BuildRecord = BuildRecord(
        id = id,
        projectId = projectId,
        appName = appName,
        packageName = packageName,
        versionName = versionName,
        versionCode = versionCode,
        status = status,
        outputFileName = outputFileName,
        outputLocation = outputLocation,
        sizeBytes = sizeBytes,
        signatureSha256 = signatureSha256,
        errorMessage = errorMessage,
        createdAtEpochMillis = createdAtEpochMillis
    )
}
