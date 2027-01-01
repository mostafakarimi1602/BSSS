package com.example.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "projects",
    indices = [
        Index(value = ["package_name"], unique = true),
        Index(value = ["storage_id"], unique = true)
    ]
)
data class ProjectEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "storage_id")
    val storageId: String,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "package_name")
    val packageName: String,
    @ColumnInfo(name = "icon_key")
    val iconKey: String,
    @ColumnInfo(name = "icon_type")
    val iconType: String,
    @ColumnInfo(name = "icon_file_path")
    val iconFilePath: String?,
    @ColumnInfo(name = "original_icon_path")
    val originalIconPath: String?,
    @ColumnInfo(name = "adaptive_bg_hex")
    val adaptiveBgHex: String,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,
    @ColumnInfo(name = "last_modified_epoch_millis")
    val lastModifiedEpochMillis: Long,
    @ColumnInfo(name = "icon_version")
    val iconVersion: Int,
    @ColumnInfo(name = "profile_image_path")
    val profileImagePath: String? = null,
    @ColumnInfo(name = "profile_image_original_path")
    val profileImageOriginalPath: String? = null,
    @ColumnInfo(name = "splash_config_json")
    val splashConfigJson: String? = null
)
