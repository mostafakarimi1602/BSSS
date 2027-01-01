package com.example.storage

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProjectEntity::class,
        ProjectPageEntity::class,
        ProjectButtonEntity::class,
        ProjectListEntity::class,
        ProjectListItemEntity::class,
        ElementActionEntity::class,
        BuildConfigEntity::class,
        BuildRecordEntity::class
    ],
    version = 8,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun builderDao(): BuilderDao
    abstract fun actionDao(): ActionDao
    abstract fun buildDao(): BuildDao

    companion object {
        private const val DATABASE_NAME = "barnamehsaz_local.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN storage_id TEXT NOT NULL DEFAULT ''"
                )
                db.execSQL(
                    "UPDATE projects SET storage_id = 'legacy_' || id WHERE storage_id = ''"
                )
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN icon_type TEXT NOT NULL DEFAULT 'preset'"
                )
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN icon_file_path TEXT"
                )
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN original_icon_path TEXT"
                )
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN adaptive_bg_hex TEXT NOT NULL DEFAULT '#0F4C81'"
                )
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN created_at_epoch_millis INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE projects SET created_at_epoch_millis = last_modified_epoch_millis " +
                        "WHERE created_at_epoch_millis = 0"
                )
                db.execSQL(
                    "ALTER TABLE projects ADD COLUMN icon_version INTEGER NOT NULL DEFAULT 1"
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS index_projects_storage_id ON projects(storage_id)"
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_buttons` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `display_text` TEXT NOT NULL,
                        `background_color_hex` TEXT NOT NULL,
                        `text_color_hex` TEXT NOT NULL,
                        `text_size_sp` INTEGER NOT NULL,
                        `width_dp` INTEGER NOT NULL,
                        `height_dp` INTEGER NOT NULL,
                        `corner_radius_dp` INTEGER NOT NULL,
                        `icon_key` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        `is_enabled` INTEGER NOT NULL,
                        `updated_at_epoch_millis` INTEGER NOT NULL,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_buttons_project_id` ON `project_buttons` (`project_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_buttons_project_id_display_order` ON `project_buttons` (`project_id`, `display_order`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_lists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `background_color_hex` TEXT NOT NULL,
                        `text_color_hex` TEXT NOT NULL,
                        `text_size_sp` INTEGER NOT NULL,
                        `item_spacing_dp` INTEGER NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        `is_enabled` INTEGER NOT NULL,
                        `updated_at_epoch_millis` INTEGER NOT NULL,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_lists_project_id` ON `project_lists` (`project_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_lists_project_id_display_order` ON `project_lists` (`project_id`, `display_order`)"
                )

                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_list_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `list_id` INTEGER NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        FOREIGN KEY(`list_id`) REFERENCES `project_lists`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_list_items_list_id` ON `project_list_items` (`list_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_list_items_project_id` ON `project_list_items` (`project_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_list_items_list_id_display_order` ON `project_list_items` (`list_id`, `display_order`)"
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_pages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `page_key` TEXT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `icon_key` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        `is_home_page` INTEGER NOT NULL,
                        `created_at_epoch_millis` INTEGER NOT NULL,
                        `last_modified_epoch_millis` INTEGER NOT NULL,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_project_pages_page_key` ON `project_pages` (`page_key`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_pages_project_id` ON `project_pages` (`project_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_pages_project_id_display_order` ON `project_pages` (`project_id`, `display_order`)"
                )

                // Create one default home page for every existing project without deleting data
                db.execSQL(
                    """
                    INSERT INTO `project_pages` (
                        `page_key`,
                        `project_id`,
                        `name`,
                        `title`,
                        `icon_key`,
                        `display_order`,
                        `is_home_page`,
                        `created_at_epoch_millis`,
                        `last_modified_epoch_millis`
                    )
                    SELECT
                        'home_' || `id` || '_' || `storage_id`,
                        `id`,
                        'صفحه اصلی',
                        `name`,
                        'home',
                        0,
                        1,
                        `created_at_epoch_millis`,
                        `last_modified_epoch_millis`
                    FROM `projects`
                    """.trimIndent()
                )

                // Add page_id and target_page_key to project_buttons and attach to each project's home page
                db.execSQL(
                    "ALTER TABLE `project_buttons` ADD COLUMN `page_id` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "ALTER TABLE `project_buttons` ADD COLUMN `target_page_key` TEXT"
                )
                db.execSQL(
                    """
                    UPDATE `project_buttons`
                    SET `page_id` = (
                        SELECT `id` FROM `project_pages`
                        WHERE `project_pages`.`project_id` = `project_buttons`.`project_id`
                          AND `project_pages`.`is_home_page` = 1
                        LIMIT 1
                    )
                    WHERE `page_id` = 0
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_buttons_page_id` ON `project_buttons` (`page_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_buttons_page_id_display_order` ON `project_buttons` (`page_id`, `display_order`)"
                )

                // Add page_id to project_lists and attach to each project's home page
                db.execSQL(
                    "ALTER TABLE `project_lists` ADD COLUMN `page_id` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    """
                    UPDATE `project_lists`
                    SET `page_id` = (
                        SELECT `id` FROM `project_pages`
                        WHERE `project_pages`.`project_id` = `project_lists`.`project_id`
                          AND `project_pages`.`is_home_page` = 1
                        LIMIT 1
                    )
                    WHERE `page_id` = 0
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_lists_page_id` ON `project_lists` (`page_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_project_lists_page_id_display_order` ON `project_lists` (`page_id`, `display_order`)"
                )
            }
        }

        val MIGRATION_4_5: Migration = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `element_actions` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `source_type` TEXT NOT NULL,
                        `source_element_id` INTEGER NOT NULL,
                        `action_type` TEXT NOT NULL,
                        `config_json` TEXT NOT NULL,
                        `media_relative_path` TEXT,
                        `target_page_id` INTEGER,
                        `target_list_id` INTEGER,
                        `created_at_epoch_millis` INTEGER NOT NULL,
                        `last_modified_epoch_millis` INTEGER NOT NULL,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_element_actions_project_id_source_type_source_element_id` " +
                        "ON `element_actions` (`project_id`, `source_type`, `source_element_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_element_actions_project_id` ON `element_actions` (`project_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_element_actions_project_id_media_relative_path` " +
                        "ON `element_actions` (`project_id`, `media_relative_path`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_element_actions_target_page_id` ON `element_actions` (`target_page_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_element_actions_target_list_id` ON `element_actions` (`target_list_id`)"
                )

                // Carry forward any Phase 4 button target_page_key references as OPEN_PAGE actions
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `element_actions` (
                        `project_id`,
                        `source_type`,
                        `source_element_id`,
                        `action_type`,
                        `config_json`,
                        `media_relative_path`,
                        `target_page_id`,
                        `target_list_id`,
                        `created_at_epoch_millis`,
                        `last_modified_epoch_millis`
                    )
                    SELECT
                        b.`project_id`,
                        'button',
                        b.`id`,
                        'open_page',
                        '{"targetPageId":' || p.`id` || ',"targetPageKey":"' || replace(p.`page_key`, '"', '') || '"}',
                        NULL,
                        p.`id`,
                        NULL,
                        b.`updated_at_epoch_millis`,
                        b.`updated_at_epoch_millis`
                    FROM `project_buttons` b
                    INNER JOIN `project_pages` p
                        ON p.`page_key` = b.`target_page_key`
                        AND p.`project_id` = b.`project_id`
                    WHERE b.`target_page_key` IS NOT NULL AND b.`target_page_key` != ''
                    """.trimIndent()
                )
            }
        }

        val MIGRATION_5_6: Migration = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_build_configs` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `version_name` TEXT NOT NULL,
                        `version_code` INTEGER NOT NULL,
                        `last_built_at_epoch_millis` INTEGER,
                        `updated_at_epoch_millis` INTEGER NOT NULL,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_project_build_configs_project_id` " +
                        "ON `project_build_configs` (`project_id`)"
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `build_records` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `app_name` TEXT NOT NULL,
                        `package_name` TEXT NOT NULL,
                        `version_name` TEXT NOT NULL,
                        `version_code` INTEGER NOT NULL,
                        `status` TEXT NOT NULL,
                        `output_file_name` TEXT,
                        `output_location` TEXT,
                        `size_bytes` INTEGER NOT NULL,
                        `signature_sha256` TEXT,
                        `error_message` TEXT,
                        `created_at_epoch_millis` INTEGER NOT NULL,
                        FOREIGN KEY(`project_id`) REFERENCES `projects`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_build_records_project_id` ON `build_records` (`project_id`)"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_build_records_project_id_created_at_epoch_millis` " +
                        "ON `build_records` (`project_id`, `created_at_epoch_millis`)"
                )
            }
        }

        val MIGRATION_6_7: Migration = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Projects: separate profile image fields (distinct from launcher icon)
                db.execSQL("ALTER TABLE `projects` ADD COLUMN `profile_image_path` TEXT")
                db.execSQL("ALTER TABLE `projects` ADD COLUMN `profile_image_original_path` TEXT")

                // Pages: English identifier
                db.execSQL("ALTER TABLE `project_pages` ADD COLUMN `element_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `project_pages` SET `element_id` = 'page_' || `id` WHERE `element_id` = ''")

                // Buttons: English identifier, multi-stop gradient, icon color, premium config
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `element_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `project_buttons` SET `element_id` = 'btn_' || `id` WHERE `element_id` = ''")
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `gradient_json` TEXT")
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `icon_color_hex` TEXT")
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `is_premium` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `locked_bg_color_hex` TEXT")
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `locked_text_color_hex` TEXT")
                db.execSQL("ALTER TABLE `project_buttons` ADD COLUMN `locked_message` TEXT")

                // Lists: English identifier, multi-stop gradient, premium config
                db.execSQL("ALTER TABLE `project_lists` ADD COLUMN `element_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `project_lists` SET `element_id` = 'lst_' || `id` WHERE `element_id` = ''")
                db.execSQL("ALTER TABLE `project_lists` ADD COLUMN `gradient_json` TEXT")
                db.execSQL("ALTER TABLE `project_lists` ADD COLUMN `is_premium` INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE `project_lists` ADD COLUMN `locked_bg_color_hex` TEXT")
                db.execSQL("ALTER TABLE `project_lists` ADD COLUMN `locked_text_color_hex` TEXT")
                db.execSQL("ALTER TABLE `project_lists` ADD COLUMN `locked_message` TEXT")

                // List items: English identifier
                db.execSQL("ALTER TABLE `project_list_items` ADD COLUMN `element_id` TEXT NOT NULL DEFAULT ''")
                db.execSQL("UPDATE `project_list_items` SET `element_id` = 'item_' || `id` WHERE `element_id` = ''")
            }
        }

        val MIGRATION_7_8: Migration = object : Migration(7, 8) {
            override fun migrate(db: SupportSQLiteDatabase) {
                // Non-destructive: older projects receive NULL and default to splash disabled
                db.execSQL("ALTER TABLE `projects` ADD COLUMN `splash_config_json` TEXT")
            }
        }

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    DATABASE_NAME
                )
                    .addMigrations(
                        MIGRATION_1_2,
                        MIGRATION_2_3,
                        MIGRATION_3_4,
                        MIGRATION_4_5,
                        MIGRATION_5_6,
                        MIGRATION_6_7,
                        MIGRATION_7_8
                    )
                    .build()
                    .also { instance = it }
            }
        }
    }
}
