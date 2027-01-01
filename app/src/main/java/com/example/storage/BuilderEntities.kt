package com.example.storage

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

@Entity(
    tableName = "project_pages",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["page_key"], unique = true),
        Index(value = ["project_id"]),
        Index(value = ["project_id", "display_order"])
    ]
)
data class ProjectPageEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "page_key")
    val pageKey: String,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "icon_key")
    val iconKey: String,
    @ColumnInfo(name = "display_order")
    val displayOrder: Int,
    @ColumnInfo(name = "is_home_page")
    val isHomePage: Boolean,
    @ColumnInfo(name = "created_at_epoch_millis")
    val createdAtEpochMillis: Long,
    @ColumnInfo(name = "last_modified_epoch_millis")
    val lastModifiedEpochMillis: Long,
    @ColumnInfo(name = "element_id", defaultValue = "")
    val elementId: String = ""
)

@Entity(
    tableName = "project_buttons",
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
        Index(value = ["page_id"]),
        Index(value = ["project_id", "display_order"]),
        Index(value = ["page_id", "display_order"])
    ]
)
data class ProjectButtonEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "page_id", defaultValue = "0")
    val pageId: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "display_text")
    val displayText: String,
    @ColumnInfo(name = "background_color_hex")
    val backgroundColorHex: String,
    @ColumnInfo(name = "text_color_hex")
    val textColorHex: String,
    @ColumnInfo(name = "text_size_sp")
    val textSizeSp: Int,
    @ColumnInfo(name = "width_dp")
    val widthDp: Int,
    @ColumnInfo(name = "height_dp")
    val heightDp: Int,
    @ColumnInfo(name = "corner_radius_dp")
    val cornerRadiusDp: Int,
    @ColumnInfo(name = "icon_key")
    val iconKey: String,
    @ColumnInfo(name = "target_page_key")
    val targetPageKey: String? = null,
    @ColumnInfo(name = "display_order")
    val displayOrder: Int,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean,
    @ColumnInfo(name = "updated_at_epoch_millis")
    val updatedAtEpochMillis: Long,
    @ColumnInfo(name = "element_id", defaultValue = "")
    val elementId: String = "",
    @ColumnInfo(name = "gradient_json")
    val gradientJson: String? = null,
    @ColumnInfo(name = "icon_color_hex")
    val iconColorHex: String? = null,
    @ColumnInfo(name = "is_premium", defaultValue = "0")
    val isPremium: Boolean = false,
    @ColumnInfo(name = "locked_bg_color_hex")
    val lockedBgColorHex: String? = null,
    @ColumnInfo(name = "locked_text_color_hex")
    val lockedTextColorHex: String? = null,
    @ColumnInfo(name = "locked_message")
    val lockedMessage: String? = null
)

@Entity(
    tableName = "project_lists",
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
        Index(value = ["page_id"]),
        Index(value = ["project_id", "display_order"]),
        Index(value = ["page_id", "display_order"])
    ]
)
data class ProjectListEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "page_id", defaultValue = "0")
    val pageId: Long = 0L,
    @ColumnInfo(name = "name")
    val name: String,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "background_color_hex")
    val backgroundColorHex: String,
    @ColumnInfo(name = "text_color_hex")
    val textColorHex: String,
    @ColumnInfo(name = "text_size_sp")
    val textSizeSp: Int,
    @ColumnInfo(name = "item_spacing_dp")
    val itemSpacingDp: Int,
    @ColumnInfo(name = "display_order")
    val displayOrder: Int,
    @ColumnInfo(name = "is_enabled")
    val isEnabled: Boolean,
    @ColumnInfo(name = "updated_at_epoch_millis")
    val updatedAtEpochMillis: Long,
    @ColumnInfo(name = "element_id", defaultValue = "")
    val elementId: String = "",
    @ColumnInfo(name = "gradient_json")
    val gradientJson: String? = null,
    @ColumnInfo(name = "is_premium", defaultValue = "0")
    val isPremium: Boolean = false,
    @ColumnInfo(name = "locked_bg_color_hex")
    val lockedBgColorHex: String? = null,
    @ColumnInfo(name = "locked_text_color_hex")
    val lockedTextColorHex: String? = null,
    @ColumnInfo(name = "locked_message")
    val lockedMessage: String? = null
)

@Entity(
    tableName = "project_list_items",
    foreignKeys = [
        ForeignKey(
            entity = ProjectListEntity::class,
            parentColumns = ["id"],
            childColumns = ["list_id"],
            onDelete = ForeignKey.CASCADE
        ),
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["project_id"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [
        Index(value = ["list_id"]),
        Index(value = ["project_id"]),
        Index(value = ["list_id", "display_order"])
    ]
)
data class ProjectListItemEntity(
    @PrimaryKey(autoGenerate = true)
    val id: Long = 0L,
    @ColumnInfo(name = "list_id")
    val listId: Long,
    @ColumnInfo(name = "project_id")
    val projectId: Long,
    @ColumnInfo(name = "title")
    val title: String,
    @ColumnInfo(name = "subtitle")
    val subtitle: String,
    @ColumnInfo(name = "display_order")
    val displayOrder: Int,
    @ColumnInfo(name = "element_id", defaultValue = "")
    val elementId: String = ""
)

data class ProjectListWithItems(
    @Embedded
    val list: ProjectListEntity,
    @Relation(
        parentColumn = "id",
        entityColumn = "list_id"
    )
    val items: List<ProjectListItemEntity>
)
