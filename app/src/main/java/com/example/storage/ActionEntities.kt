package com.example.storage

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(
    tableName = "element_actions",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(
            value = ["project_id", "source_type", "source_element_id"],
            unique = true
        ),
        Index(value = ["project_id"]),
        Index(value = ["project_id", "media_relative_path"]),
        Index(value = ["target_page_id"]),
        Index(value = ["target_list_id"])
    ]
)
data class ElementActionEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "source_type")
    val sourceType: String,
    @ColumnInfo(name = "source_element_id")
    val sourceElementId: Long,
    @ColumnInfo(name = "action_type")
    val actionType: String,
    @ColumnInfo(name = "config_json")
    val configJson: String,
    @ColumnInfo(name = "media_relative_path")
    val mediaRelativePath: String? = null,
    @ColumnInfo(name = "target_page_id")
    val targetPageId: Long? = null,
    @ColumnInfo(name = "target_list_id")
    val targetListId: Long? = null,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,
    @ColumnInfo(name = "last_modified_epoch_millis")
    val lastModifiedEpochMillis: Long
)
