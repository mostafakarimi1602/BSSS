package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CreateProjectRequest
import com.example.data.LocalActionRepository
import com.example.data.LocalBuilderRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.data.RuntimeActionError
import com.example.data.RuntimeActionResolution
import com.example.data.SaveActionRequest
import com.example.data.SaveButtonRequest
import com.example.data.SaveListItemInput
import com.example.data.SaveListRequest
import com.example.data.SavePageRequest
import com.example.models.ActionConfig
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.ActionValidationError
import com.example.models.ActionValidator
import com.example.models.ButtonIconKey
import com.example.models.CanvasElement
import com.example.models.MediaKind
import com.example.models.PageIconKey
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.AppDatabase
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import com.example.storage.UnsupportedMediaFormatException
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5ActionsTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var mediaStorage: ProjectMediaStorage
    private lateinit var backupManager: ProjectBackupManager
    private lateinit var projectRepo: LocalProjectRepository
    private lateinit var builderRepo: LocalBuilderRepository
    private lateinit var actionRepo: LocalActionRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStorage = ProjectFileStorage(context)
        mediaStorage = ProjectMediaStorage(context, fileStorage)
        backupManager = ProjectBackupManager(fileStorage)
        projectRepo = LocalProjectRepository(database, database.projectDao(), fileStorage)
        builderRepo = LocalBuilderRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            backupManager = backupManager,
            actionDao = database.actionDao(),
            mediaStorage = mediaStorage
        )
        actionRepo = LocalActionRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            actionDao = database.actionDao(),
            mediaStorage = mediaStorage
        )
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, ProjectFileStorage.PROJECTS_DIR_NAME).deleteRecursively()
    }

    @Test
    fun `all 7 action types CRUD and offline runtime resolution succeed`() = runTest {
        val project = createTestProject("برنامه اکشن‌ها", "com.barnamehsaz.p5all")
        val home = builderRepo.getHomePage(project.id)!!
        val secondPage = (builderRepo.savePage(
            SavePageRequest(projectId = project.id, name = "دوم", title = "صفحه دوم", iconKey = PageIconKey.INFO)
        ) as ProjectOperationResult.Success).data
        val targetList = (builderRepo.saveList(
            SaveListRequest(
                projectId = project.id,
                pageId = home.id,
                name = "فهرست مقصد",
                title = "محصولات",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = listOf(SaveListItemInput("آیتم ۱"))
            )
        ) as ProjectOperationResult.Success).data

        val videoAsset = (actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.VIDEO,
            inputStream = ByteArrayInputStream("fake-mp4-bytes".toByteArray()),
            displayName = "clip.mp4",
            mimeType = "video/mp4",
            extension = "mp4"
        ) as ProjectOperationResult.Success).data

        val imageAsset = (actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.IMAGE,
            inputStream = ByteArrayInputStream("fake-png-bytes".toByteArray()),
            displayName = "photo.png",
            mimeType = "image/png",
            extension = "png"
        ) as ProjectOperationResult.Success).data

        val audioAsset = (actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.AUDIO,
            inputStream = ByteArrayInputStream("fake-mp3-bytes".toByteArray()),
            displayName = "music.mp3",
            mimeType = "audio/mpeg",
            extension = "mp3"
        ) as ProjectOperationResult.Success).data

        val configs = listOf(
            ActionConfig.ShowVideo(videoAsset.relativePath, videoAsset.displayName, videoAsset.mimeType, videoAsset.sha256),
            ActionConfig.ShowImage(imageAsset.relativePath, imageAsset.displayName, imageAsset.mimeType, imageAsset.sha256),
            ActionConfig.PlayMusic(audioAsset.relativePath, audioAsset.displayName, audioAsset.mimeType, audioAsset.sha256),
            ActionConfig.ShowMessage("خوش آمدید", "این یک پیام آفلاین است."),
            ActionConfig.OpenList(targetList.id),
            ActionConfig.OpenPage(secondPage.id),
            ActionConfig.OpenUrl("https://barnamehsaz.example.com/help")
        )

        configs.forEachIndexed { idx, config ->
            val btn = createButton(project.id, home.id, "دکمه $idx")
            val saved = actionRepo.saveAction(
                SaveActionRequest(
                    projectId = project.id,
                    sourceType = ActionSourceType.BUTTON,
                    sourceElementId = btn.id,
                    config = config
                )
            )
            assertTrue("Expected success for $config but got $saved", saved is ProjectOperationResult.Success)
            val action = (saved as ProjectOperationResult.Success).data
            val resolution = actionRepo.resolveRuntimeAction(action)
            when (config) {
                is ActionConfig.ShowVideo -> {
                    assertTrue(resolution is RuntimeActionResolution.OpenVideo)
                    assertTrue((resolution as RuntimeActionResolution.OpenVideo).file.exists())
                }
                is ActionConfig.ShowImage -> {
                    assertTrue(resolution is RuntimeActionResolution.OpenImage)
                    assertTrue((resolution as RuntimeActionResolution.OpenImage).file.exists())
                }
                is ActionConfig.PlayMusic -> {
                    assertTrue(resolution is RuntimeActionResolution.PlayAudio)
                    assertTrue((resolution as RuntimeActionResolution.PlayAudio).file.exists())
                }
                is ActionConfig.ShowMessage -> {
                    assertTrue(resolution is RuntimeActionResolution.ShowMessageDialog)
                    assertEquals("خوش آمدید", (resolution as RuntimeActionResolution.ShowMessageDialog).title)
                }
                is ActionConfig.OpenList -> {
                    assertTrue(resolution is RuntimeActionResolution.NavigateToList)
                    assertEquals(targetList.id, (resolution as RuntimeActionResolution.NavigateToList).list.id)
                }
                is ActionConfig.OpenPage -> {
                    assertTrue(resolution is RuntimeActionResolution.NavigateToPage)
                    assertEquals(secondPage.id, (resolution as RuntimeActionResolution.NavigateToPage).page.id)
                }
                is ActionConfig.OpenUrl -> {
                    assertTrue(resolution is RuntimeActionResolution.OpenExternalUrl)
                    assertEquals("https://barnamehsaz.example.com/help", (resolution as RuntimeActionResolution.OpenExternalUrl).url)
                }
                is ActionConfig.ContactUs -> {
                    assertTrue(resolution is RuntimeActionResolution.OpenContactUs)
                    assertEquals(config.recipientEmail, (resolution as RuntimeActionResolution.OpenContactUs).recipientEmail)
                }
            }
        }

        // Backup v5 captures all 7 actions
        val backupRes = builderRepo.createBackupSnapshot(project.id)
        assertTrue(backupRes is ProjectOperationResult.Success)
        val info = (backupRes as ProjectOperationResult.Success).data
        assertEquals(7, info.actionsCount)
        val backupFile = File(
            fileStorage.getProjectDirectory(project.storageId),
            "${ProjectBackupManager.BACKUPS_DIR_NAME}/${ProjectBackupManager.LATEST_BACKUP_FILENAME}"
        )
        val json = JSONObject(backupFile.readText(Charsets.UTF_8))
        assertEquals(7, json.getInt("schemaVersion"))
        assertEquals(7, json.getJSONArray("actions").length())
    }

    @Test
    fun `list save preserves item ids and keeps attached item actions across edits`() = runTest {
        val project = createTestProject("اکشن آیتم", "com.barnamehsaz.p5listitem")
        val home = builderRepo.getHomePage(project.id)!!

        val initial = (builderRepo.saveList(
            SaveListRequest(
                projectId = project.id,
                pageId = home.id,
                name = "منو",
                title = "منوی اصلی",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = listOf(
                    SaveListItemInput(
                        title = "آیتم پیام",
                        actionConfig = ActionConfig.ShowMessage("تیتر", "متن"),
                        hasExplicitAction = true
                    ),
                    SaveListItemInput(
                        title = "آیتم لینک",
                        actionConfig = ActionConfig.OpenUrl("https://example.org"),
                        hasExplicitAction = true
                    )
                )
            )
        ) as ProjectOperationResult.Success).data

        val item1Id = initial.items[0].id
        val item2Id = initial.items[1].id
        assertNotNull(actionRepo.getActionForSource(project.id, ActionSourceType.LIST_ITEM, item1Id))
        assertNotNull(actionRepo.getActionForSource(project.id, ActionSourceType.LIST_ITEM, item2Id))

        // Reorder and rename item 1, remove item 2
        val edited = (builderRepo.saveList(
            SaveListRequest(
                id = initial.id,
                projectId = project.id,
                pageId = home.id,
                name = "منو",
                title = "منوی ویرایش‌شده",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = listOf(
                    SaveListItemInput(
                        persistedId = item1Id,
                        title = "آیتم پیام جدید",
                        actionConfig = ActionConfig.ShowMessage("تیتر جدید", "متن جدید"),
                        hasExplicitAction = true
                    )
                )
            )
        ) as ProjectOperationResult.Success).data

        assertEquals(1, edited.items.size)
        assertEquals(item1Id, edited.items[0].id)
        val preserved = actionRepo.getActionForSource(project.id, ActionSourceType.LIST_ITEM, item1Id)
        assertNotNull(preserved)
        assertEquals("تیتر جدید", (preserved!!.config as ActionConfig.ShowMessage).title)
        assertNull(actionRepo.getActionForSource(project.id, ActionSourceType.LIST_ITEM, item2Id))
    }

    @Test
    fun `media import deduplicates, rejects bad formats, and ref-counts deletion safely`() = runTest {
        val project = createTestProject("مدیا", "com.barnamehsaz.p5media")
        val home = builderRepo.getHomePage(project.id)!!
        val btn1 = createButton(project.id, home.id, "دکمه ۱")

        // Reject unsupported MIME type
        val badMime = actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.IMAGE,
            inputStream = ByteArrayInputStream("not-image".toByteArray()),
            displayName = "evil.exe",
            mimeType = "application/x-msdownload",
            extension = "exe"
        )
        assertTrue(badMime is ProjectOperationResult.Failure)
        assertTrue((badMime as ProjectOperationResult.Failure).cause is UnsupportedMediaFormatException)

        // Reject empty file
        val emptyRes = actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.AUDIO,
            inputStream = ByteArrayInputStream(ByteArray(0)),
            displayName = "empty.mp3",
            mimeType = "audio/mpeg",
            extension = "mp3"
        )
        assertTrue(emptyRes is ProjectOperationResult.Failure)

        // Import same image twice -> deduplicated
        val bytes = "same-image-payload-123456".toByteArray()
        val first = (actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.IMAGE,
            inputStream = ByteArrayInputStream(bytes),
            displayName = "img1.png",
            mimeType = "image/png",
            extension = "png"
        ) as ProjectOperationResult.Success).data
        assertFalse(first.deduplicated)

        val second = (actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.IMAGE,
            inputStream = ByteArrayInputStream(bytes),
            displayName = "img2.png",
            mimeType = "image/png",
            extension = "png"
        ) as ProjectOperationResult.Success).data
        assertTrue(second.deduplicated)
        assertEquals(first.relativePath, second.relativePath)

        // Attach to btn1 and duplicate btn1 -> two actions share the media file
        actionRepo.saveAction(
            SaveActionRequest(
                projectId = project.id,
                sourceType = ActionSourceType.BUTTON,
                sourceElementId = btn1.id,
                config = ActionConfig.ShowImage(first.relativePath, first.displayName, first.mimeType, first.sha256)
            )
        )
        val btn1Copy = (builderRepo.duplicateButton(btn1.id) as ProjectOperationResult.Success).data
        assertNotEquals(btn1.id, btn1Copy.id)
        val copiedAction = actionRepo.getActionForSource(project.id, ActionSourceType.BUTTON, btn1Copy.id)
        assertNotNull(copiedAction)

        val mediaFile = actionRepo.resolveMediaFile(project.id, first.relativePath)
        assertNotNull(mediaFile)
        assertTrue(mediaFile!!.exists())

        // Delete original button -> media MUST remain because duplicate still references it
        builderRepo.deleteButton(btn1.id)
        assertNotNull(actionRepo.resolveMediaFile(project.id, first.relativePath))

        // Delete duplicate button -> now media MUST be cleaned up
        builderRepo.deleteButton(btn1Copy.id)
        assertNull(actionRepo.resolveMediaFile(project.id, first.relativePath))
    }

    @Test
    fun `cross-project references and invalid configs are rejected cleanly`() = runTest {
        val projectA = createTestProject("الف", "com.barnamehsaz.p5crossa")
        val projectB = createTestProject("ب", "com.barnamehsaz.p5crossb")
        val homeA = builderRepo.getHomePage(projectA.id)!!
        val homeB = builderRepo.getHomePage(projectB.id)!!
        val btnA = createButton(projectA.id, homeA.id, "دکمه الف")
        val listB = (builderRepo.saveList(
            SaveListRequest(
                projectId = projectB.id,
                pageId = homeB.id,
                name = "لیست ب",
                title = "ب",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = emptyList()
            )
        ) as ProjectOperationResult.Success).data

        val mediaB = (actionRepo.importMediaFromStream(
            projectId = projectB.id,
            kind = MediaKind.IMAGE,
            inputStream = ByteArrayInputStream("project-b-only".toByteArray()),
            displayName = "b.png",
            mimeType = "image/png",
            extension = "png"
        ) as ProjectOperationResult.Success).data

        // Block cross-project page, list, and media
        assertTrue(
            actionRepo.saveAction(
                SaveActionRequest(projectA.id, ActionSourceType.BUTTON, btnA.id, ActionConfig.OpenPage(homeB.id))
            ) is ProjectOperationResult.ValidationError
        )
        assertTrue(
            actionRepo.saveAction(
                SaveActionRequest(projectA.id, ActionSourceType.BUTTON, btnA.id, ActionConfig.OpenList(listB.id))
            ) is ProjectOperationResult.ValidationError
        )
        assertTrue(
            actionRepo.saveAction(
                SaveActionRequest(projectA.id, ActionSourceType.BUTTON, btnA.id, ActionConfig.ShowImage(mediaB.relativePath, "b.png"))
            ) is ProjectOperationResult.ValidationError
        )

        // Reject unsafe/invalid URLs, blank messages, and path traversal
        assertFalse(ActionValidator.isValidHttpUrl("ftp://example.com"))
        assertFalse(ActionValidator.isValidHttpUrl("javascript:alert(1)"))
        assertFalse(ActionValidator.isValidHttpUrl(""))
        assertEquals(ActionValidationError.URL_INVALID, ActionValidator.validate(ActionConfig.OpenUrl("javascript:void(0)")))
        assertEquals(ActionValidationError.MESSAGE_TITLE_EMPTY, ActionValidator.validate(ActionConfig.ShowMessage("", "متن")))
        assertEquals(ActionValidationError.MESSAGE_BODY_EMPTY, ActionValidator.validate(ActionConfig.ShowMessage("عنوان", "  ")))
        assertEquals(
            ActionValidationError.MEDIA_PATH_INVALID,
            ActionValidator.validate(ActionConfig.ShowVideo("projects/x/media/videos/../../etc/passwd"))
        )
    }

    @Test
    fun `missing destination and deleted media return graceful runtime errors`() = runTest {
        val project = createTestProject("خطاها", "com.barnamehsaz.p5errors")
        val home = builderRepo.getHomePage(project.id)!!
        val btn = createButton(project.id, home.id, "دکمه تست")

        val asset = (actionRepo.importMediaFromStream(
            projectId = project.id,
            kind = MediaKind.VIDEO,
            inputStream = ByteArrayInputStream("video-bytes".toByteArray()),
            displayName = "gone.mp4",
            mimeType = "video/mp4",
            extension = "mp4"
        ) as ProjectOperationResult.Success).data

        val savedMediaAction = (actionRepo.saveAction(
            SaveActionRequest(
                projectId = project.id,
                sourceType = ActionSourceType.BUTTON,
                sourceElementId = btn.id,
                config = ActionConfig.ShowVideo(asset.relativePath, "gone.mp4")
            )
        ) as ProjectOperationResult.Success).data

        // Delete physical file behind the scenes
        assertTrue(mediaStorage.deleteMediaFile(project.storageId, asset.relativePath))
        val missingRes = actionRepo.resolveRuntimeAction(savedMediaAction)
        assertTrue(missingRes is RuntimeActionResolution.Error)
        assertEquals(RuntimeActionError.MISSING_MEDIA, (missingRes as RuntimeActionResolution.Error).reason)

        // Missing page/list IDs
        val missingPageRes = actionRepo.resolveRuntimeAction(
            savedMediaAction.copy(actionType = ActionType.OPEN_PAGE, config = ActionConfig.OpenPage(99999L))
        )
        assertEquals(RuntimeActionError.DESTINATION_PAGE_NOT_FOUND, (missingPageRes as RuntimeActionResolution.Error).reason)

        val missingListRes = actionRepo.resolveRuntimeAction(
            savedMediaAction.copy(actionType = ActionType.OPEN_LIST, config = ActionConfig.OpenList(88888L))
        )
        assertEquals(RuntimeActionError.DESTINATION_LIST_NOT_FOUND, (missingListRes as RuntimeActionResolution.Error).reason)
    }

    @Test
    fun `migration 4 to 5 creates element_actions and converts target_page_key to open_page action`() = runTest {
        val dbFile = context.getDatabasePath("migration_4_5_test.db")
        dbFile.delete()

        val rawDb = SQLiteDatabase.openOrCreateDatabase(dbFile, null)
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS projects (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                storage_id TEXT NOT NULL,
                name TEXT NOT NULL,
                package_name TEXT NOT NULL,
                icon_key TEXT NOT NULL,
                icon_type TEXT NOT NULL DEFAULT 'preset',
                icon_file_path TEXT,
                original_icon_path TEXT,
                adaptive_bg_hex TEXT NOT NULL DEFAULT '#0F4C81',
                created_at_epoch_millis INTEGER NOT NULL,
                last_modified_epoch_millis INTEGER NOT NULL,
                icon_version INTEGER NOT NULL DEFAULT 1
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_projects_package_name ON projects (package_name)")
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_projects_storage_id ON projects (storage_id)")
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS project_pages (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                page_key TEXT NOT NULL,
                project_id INTEGER NOT NULL,
                name TEXT NOT NULL,
                title TEXT NOT NULL,
                icon_key TEXT NOT NULL,
                display_order INTEGER NOT NULL,
                is_home_page INTEGER NOT NULL,
                created_at_epoch_millis INTEGER NOT NULL,
                last_modified_epoch_millis INTEGER NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS index_project_pages_page_key ON project_pages (page_key)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_pages_project_id ON project_pages (project_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_pages_project_id_display_order ON project_pages (project_id, display_order)")
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS project_buttons (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                project_id INTEGER NOT NULL,
                page_id INTEGER NOT NULL DEFAULT 0,
                name TEXT NOT NULL,
                display_text TEXT NOT NULL,
                background_color_hex TEXT NOT NULL,
                text_color_hex TEXT NOT NULL,
                text_size_sp INTEGER NOT NULL,
                width_dp INTEGER NOT NULL,
                height_dp INTEGER NOT NULL,
                corner_radius_dp INTEGER NOT NULL,
                icon_key TEXT NOT NULL,
                target_page_key TEXT,
                display_order INTEGER NOT NULL,
                is_enabled INTEGER NOT NULL,
                updated_at_epoch_millis INTEGER NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_buttons_project_id ON project_buttons (project_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_buttons_project_id_display_order ON project_buttons (project_id, display_order)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_buttons_page_id ON project_buttons (page_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_buttons_page_id_display_order ON project_buttons (page_id, display_order)")
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS project_lists (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                project_id INTEGER NOT NULL,
                page_id INTEGER NOT NULL DEFAULT 0,
                name TEXT NOT NULL,
                title TEXT NOT NULL,
                background_color_hex TEXT NOT NULL,
                text_color_hex TEXT NOT NULL,
                text_size_sp INTEGER NOT NULL,
                item_spacing_dp INTEGER NOT NULL,
                display_order INTEGER NOT NULL,
                is_enabled INTEGER NOT NULL,
                updated_at_epoch_millis INTEGER NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_lists_project_id ON project_lists (project_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_lists_project_id_display_order ON project_lists (project_id, display_order)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_lists_page_id ON project_lists (page_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_lists_page_id_display_order ON project_lists (page_id, display_order)")
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS project_list_items (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                list_id INTEGER NOT NULL,
                project_id INTEGER NOT NULL,
                title TEXT NOT NULL,
                subtitle TEXT NOT NULL,
                display_order INTEGER NOT NULL,
                FOREIGN KEY(list_id) REFERENCES project_lists(id) ON UPDATE NO ACTION ON DELETE CASCADE,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_list_items_list_id ON project_list_items (list_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_list_items_project_id ON project_list_items (project_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_list_items_list_id_display_order ON project_list_items (list_id, display_order)")

        rawDb.execSQL(
            "INSERT INTO projects (id, storage_id, name, package_name, icon_key, icon_type, adaptive_bg_hex, created_at_epoch_millis, last_modified_epoch_millis, icon_version) VALUES (1, 'p4_stor', 'اپ فاز ۴', 'com.barnamehsaz.p4migr', 'blocks', 'preset', '#0F4C81', 1000, 2000, 1)"
        )
        rawDb.execSQL(
            "INSERT INTO project_pages (id, page_key, project_id, name, title, icon_key, display_order, is_home_page, created_at_epoch_millis, last_modified_epoch_millis) VALUES (10, 'key_home', 1, 'خانه', 'خانه', 'home', 0, 1, 1000, 1000)"
        )
        rawDb.execSQL(
            "INSERT INTO project_pages (id, page_key, project_id, name, title, icon_key, display_order, is_home_page, created_at_epoch_millis, last_modified_epoch_millis) VALUES (11, 'key_about', 1, 'درباره', 'درباره ما', 'info', 1, 0, 1000, 1000)"
        )
        rawDb.execSQL(
            "INSERT INTO project_buttons (id, project_id, page_id, name, display_text, background_color_hex, text_color_hex, text_size_sp, width_dp, height_dp, corner_radius_dp, icon_key, target_page_key, display_order, is_enabled, updated_at_epoch_millis) VALUES (100, 1, 10, 'برو به درباره', 'درباره', '#0F4C81', '#FFFFFF', 15, -1, 50, 12, 'info', 'key_about', 0, 1, 2000)"
        )
        rawDb.version = 4
        rawDb.close()

        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .addMigrations(
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8
            )
            .allowMainThreadQueries()
            .build()

        val migratedActionRepo = LocalActionRepository(
            migratedDb,
            migratedDb.projectDao(),
            migratedDb.builderDao(),
            migratedDb.actionDao(),
            mediaStorage
        )
        val actions = migratedActionRepo.getActionsForProject(1L)
        assertEquals(1, actions.size)
        val converted = actions.single()
        assertEquals(ActionSourceType.BUTTON, converted.sourceType)
        assertEquals(100L, converted.sourceElementId)
        assertEquals(ActionType.OPEN_PAGE, converted.actionType)
        val cfg = converted.config as ActionConfig.OpenPage
        assertEquals(11L, cfg.targetPageId)
        assertEquals("key_about", cfg.targetPageKey)

        migratedDb.close()
        dbFile.delete()
    }

    private suspend fun createTestProject(name: String, packageName: String) =
        (projectRepo.createProject(
            CreateProjectRequest(
                name = name,
                packageName = packageName,
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data

    private suspend fun createButton(projectId: Long, pageId: Long, name: String) =
        (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectId,
                pageId = pageId,
                name = name,
                displayText = name,
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 15,
                widthDp = -1,
                heightDp = 50,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true
            )
        ) as ProjectOperationResult.Success).data
}
