package com.example

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CreateProjectRequest
import com.example.data.DeletePageRequest
import com.example.data.LocalBuilderRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.data.SaveButtonRequest
import com.example.data.SaveListItemInput
import com.example.data.SaveListRequest
import com.example.data.SavePageRequest
import com.example.models.ButtonIconKey
import com.example.models.CanvasElement
import com.example.models.DeletePageElementStrategy
import com.example.models.MoveDirection
import com.example.models.PageIconKey
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.AppDatabase
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectFileStorage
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
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase4PagesTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var backupManager: ProjectBackupManager
    private lateinit var projectRepo: LocalProjectRepository
    private lateinit var builderRepo: LocalBuilderRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStorage = ProjectFileStorage(context)
        backupManager = ProjectBackupManager(fileStorage)
        projectRepo = LocalProjectRepository(database, database.projectDao(), fileStorage)
        builderRepo = LocalBuilderRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            backupManager = backupManager
        )
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, ProjectFileStorage.PROJECTS_DIR_NAME).deleteRecursively()
    }

    @Test
    fun `new project auto-creates exactly one default home page`() = runTest {
        val project = createTestProject("فروشگاه من", "com.barnamehsaz.shop")
        val pages = builderRepo.observePagesForProject(project.id).first()

        assertEquals(1, pages.size)
        val home = pages.first()
        assertTrue(home.isHomePage)
        assertEquals("صفحه اصلی", home.name)
        assertEquals("فروشگاه من", home.title)
        assertEquals(PageIconKey.HOME, home.iconKey)
        assertTrue(home.pageKey.isNotBlank())
        assertEquals(home.id, builderRepo.getHomePage(project.id)?.id)
    }

    @Test
    fun `create edit reorder and change home page`() = runTest {
        val project = createTestProject("برنامه نمونه", "com.barnamehsaz.sample")
        val home = builderRepo.getHomePage(project.id)!!

        val products = (builderRepo.savePage(
            SavePageRequest(
                projectId = project.id,
                name = "محصولات",
                title = "فهرست محصولات",
                iconKey = PageIconKey.SHOP
            )
        ) as ProjectOperationResult.Success).data

        val about = (builderRepo.savePage(
            SavePageRequest(
                projectId = project.id,
                name = "درباره ما",
                title = "اطلاعات تماس",
                iconKey = PageIconKey.INFO
            )
        ) as ProjectOperationResult.Success).data

        assertFalse(products.isHomePage)
        assertFalse(about.isHomePage)
        assertNotEquals(home.pageKey, products.pageKey)
        assertNotEquals(products.pageKey, about.pageKey)

        // Edit page
        val edited = (builderRepo.savePage(
            SavePageRequest(
                id = products.id,
                projectId = project.id,
                name = "کالاها",
                title = "ویترین کالاها",
                iconKey = PageIconKey.STAR
            )
        ) as ProjectOperationResult.Success).data
        assertEquals("کالاها", edited.name)
        assertEquals(products.pageKey, edited.pageKey) // stable key preserved!
        assertEquals(PageIconKey.STAR, edited.iconKey)

        // Reorder: move about UP -> home, about, products
        builderRepo.movePage(project.id, about.id, MoveDirection.UP)
        val reordered = builderRepo.observePagesForProject(project.id).first()
        assertEquals(listOf(home.id, about.id, products.id), reordered.map { it.id })

        // Switch home page -> exactly one home page
        val setHomeRes = builderRepo.setHomePage(project.id, about.id)
        assertTrue(setHomeRes is ProjectOperationResult.Success)
        val afterHomeSwitch = builderRepo.observePagesForProject(project.id).first()
        val homePages = afterHomeSwitch.filter { it.isHomePage }
        assertEquals(1, homePages.size)
        assertEquals(about.id, homePages.first().id)
    }

    @Test
    fun `duplicate page deep-copies buttons lists and list items independently`() = runTest {
        val project = createTestProject("کپی صفحه", "com.barnamehsaz.duppage")
        val home = builderRepo.getHomePage(project.id)!!

        val btn = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = project.id,
                pageId = home.id,
                name = "دکمه خرید",
                displayText = "افزودن به سبد",
                backgroundColorHex = "#00796B",
                textColorHex = "#FFFFFF",
                textSizeSp = 16,
                widthDp = -1,
                heightDp = 52,
                cornerRadiusDp = 16,
                iconKey = ButtonIconKey.CART,
                isEnabled = true
            )
        ) as ProjectOperationResult.Success).data

        val list = (builderRepo.saveList(
            SaveListRequest(
                projectId = project.id,
                pageId = home.id,
                name = "سبد خرید",
                title = "اقلام انتخاب‌شده",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = listOf(
                    SaveListItemInput("آیتم اول", "توضیح ۱"),
                    SaveListItemInput("آیتم دوم", "توضیح ۲")
                )
            )
        ) as ProjectOperationResult.Success).data

        val copyRes = builderRepo.duplicatePage(home.id)
        assertTrue(copyRes is ProjectOperationResult.Success)
        val copiedPage = (copyRes as ProjectOperationResult.Success).data

        assertFalse(copiedPage.isHomePage)
        assertNotEquals(home.pageKey, copiedPage.pageKey)
        assertEquals(2, copiedPage.elementCount)

        val allElements = builderRepo.observeCanvasElements(project.id).first()
        val copiedElements = allElements.filter { it.pageId == copiedPage.id }
        assertEquals(2, copiedElements.size)

        val copiedBtn = copiedElements.filterIsInstance<CanvasElement.ButtonElement>().single().button
        val copiedList = copiedElements.filterIsInstance<CanvasElement.ListElement>().single().list
        assertNotEquals(btn.id, copiedBtn.id)
        assertEquals("دکمه خرید", copiedBtn.name)
        assertEquals("#00796B", copiedBtn.backgroundColorHex)
        assertNotEquals(list.id, copiedList.id)
        assertEquals(2, copiedList.items.size)
        assertNotEquals(list.items.first().id, copiedList.items.first().id)
    }

    @Test
    fun `delete page guards last page home replacement element move and clears targetPageKey`() = runTest {
        val project = createTestProject("تست حذف", "com.barnamehsaz.delpage")
        val home = builderRepo.getHomePage(project.id)!!

        // Cannot delete the only remaining page
        val deleteOnlyRes = builderRepo.deletePage(DeletePageRequest(pageId = home.id))
        assertTrue(deleteOnlyRes is ProjectOperationResult.ValidationError)

        val pageB = (builderRepo.savePage(
            SavePageRequest(projectId = project.id, name = "صفحه دوم", title = "دوم", iconKey = PageIconKey.LIST)
        ) as ProjectOperationResult.Success).data

        val btnOnHome = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = project.id,
                pageId = home.id,
                name = "دکمه اصلی",
                displayText = "برو به دوم",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 15,
                widthDp = -1,
                heightDp = 50,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.HOME,
                targetPageKey = pageB.pageKey,
                isEnabled = true
            )
        ) as ProjectOperationResult.Success).data

        // Deleting home without replacement must fail
        val missingReplacement = builderRepo.deletePage(
            DeletePageRequest(
                pageId = home.id,
                replacementHomePageId = null,
                elementStrategy = DeletePageElementStrategy.MOVE_TO_PAGE,
                destinationPageId = pageB.id
            )
        )
        assertTrue(missingReplacement is ProjectOperationResult.ValidationError)

        // Delete home WITH replacement and MOVE_TO_PAGE preserves button ID & properties
        val delHomeRes = builderRepo.deletePage(
            DeletePageRequest(
                pageId = home.id,
                replacementHomePageId = pageB.id,
                elementStrategy = DeletePageElementStrategy.MOVE_TO_PAGE,
                destinationPageId = pageB.id
            )
        )
        assertTrue(delHomeRes is ProjectOperationResult.Success)
        val newHome = builderRepo.getHomePage(project.id)!!
        assertEquals(pageB.id, newHome.id)
        val movedBtn = builderRepo.getButtonById(btnOnHome.id)!!
        assertEquals(pageB.id, movedBtn.pageId)
        assertEquals("#0F4C81", movedBtn.backgroundColorHex)
        assertEquals(pageB.pageKey, movedBtn.targetPageKey)

        // Create pageC and point btnOnHome -> pageC, then delete pageC with DELETE_ELEMENTS
        val pageC = (builderRepo.savePage(
            SavePageRequest(projectId = project.id, name = "موقت", title = "حذف‌شدنی", iconKey = PageIconKey.NONE)
        ) as ProjectOperationResult.Success).data

        builderRepo.saveButton(
            SaveButtonRequest(
                id = movedBtn.id,
                projectId = project.id,
                pageId = pageB.id,
                name = movedBtn.name,
                displayText = movedBtn.displayText,
                backgroundColorHex = movedBtn.backgroundColorHex,
                textColorHex = movedBtn.textColorHex,
                textSizeSp = movedBtn.textSizeSp,
                widthDp = movedBtn.widthDp,
                heightDp = movedBtn.heightDp,
                cornerRadiusDp = movedBtn.cornerRadiusDp,
                iconKey = movedBtn.iconKey,
                targetPageKey = pageC.pageKey,
                isEnabled = true
            )
        )

        val btnOnC = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = project.id,
                pageId = pageC.id,
                name = "حذف همراه صفحه",
                displayText = "موقت",
                backgroundColorHex = "#C27803",
                textColorHex = "#FFFFFF",
                textSizeSp = 14,
                widthDp = -1,
                heightDp = 48,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true
            )
        ) as ProjectOperationResult.Success).data

        val delCRes = builderRepo.deletePage(
            DeletePageRequest(
                pageId = pageC.id,
                elementStrategy = DeletePageElementStrategy.DELETE_ELEMENTS
            )
        )
        assertTrue(delCRes is ProjectOperationResult.Success)
        assertNull(builderRepo.getButtonById(btnOnC.id))
        // Reference pointing to deleted pageC must be cleared automatically!
        assertNull(builderRepo.getButtonById(btnOnHome.id)!!.targetPageKey)
    }

    @Test
    fun `move element between pages preserves id and blocks cross-project references`() = runTest {
        val projectA = createTestProject("پروژه الف", "com.barnamehsaz.p4alpha")
        val projectB = createTestProject("پروژه ب", "com.barnamehsaz.p4beta")
        val homeA = builderRepo.getHomePage(projectA.id)!!
        val homeB = builderRepo.getHomePage(projectB.id)!!

        val pageA2 = (builderRepo.savePage(
            SavePageRequest(projectId = projectA.id, name = "دوم الف", title = "دوم الف")
        ) as ProjectOperationResult.Success).data

        val btnA = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectA.id,
                pageId = homeA.id,
                name = "دکمه جابه‌جایی",
                displayText = "متن ثابت",
                backgroundColorHex = "#512DA8",
                textColorHex = "#FFFFFF",
                textSizeSp = 17,
                widthDp = 190,
                heightDp = 54,
                cornerRadiusDp = 20,
                iconKey = ButtonIconKey.STAR,
                targetPageKey = pageA2.pageKey,
                isEnabled = false
            )
        ) as ProjectOperationResult.Success).data

        // Cross-project move must fail
        val badMove = builderRepo.moveElementToPage("btn_${btnA.id}", homeB.id)
        assertTrue(badMove is ProjectOperationResult.ValidationError)

        // Cross-project button save must fail
        val badSave = builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectA.id,
                pageId = homeB.id,
                name = "نامعتبر",
                displayText = "نامعتبر",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 14,
                widthDp = -1,
                heightDp = 48,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true
            )
        )
        assertTrue(badSave is ProjectOperationResult.ValidationError)

        // Cross-project targetPageKey must fail
        val badTargetRef = builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectA.id,
                pageId = homeA.id,
                name = "ارجاع نامعتبر",
                displayText = "ارجاع",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 14,
                widthDp = -1,
                heightDp = 48,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                targetPageKey = homeB.pageKey,
                isEnabled = true
            )
        )
        assertTrue(badTargetRef is ProjectOperationResult.ValidationError)

        // Valid move within project A preserves ID and all styling properties
        val goodMove = builderRepo.moveElementToPage("btn_${btnA.id}", pageA2.id)
        assertTrue(goodMove is ProjectOperationResult.Success)
        val afterMove = builderRepo.getButtonById(btnA.id)!!
        assertEquals(btnA.id, afterMove.id)
        assertEquals(pageA2.id, afterMove.pageId)
        assertEquals("#512DA8", afterMove.backgroundColorHex)
        assertEquals(190, afterMove.widthDp)
        assertEquals(ButtonIconKey.STAR, afterMove.iconKey)
        assertEquals(pageA2.pageKey, afterMove.targetPageKey)
        assertFalse(afterMove.isEnabled)

        // Backup v4 snapshot captures pages and targetPageKey
        val backupRes = builderRepo.createBackupSnapshot(projectA.id)
        assertTrue(backupRes is ProjectOperationResult.Success)
        assertEquals(2, (backupRes as ProjectOperationResult.Success).data.pagesCount)
        val backupFile = File(
            fileStorage.getProjectDirectory(projectA.storageId),
            "${ProjectBackupManager.BACKUPS_DIR_NAME}/${ProjectBackupManager.LATEST_BACKUP_FILENAME}"
        )
        val json = JSONObject(backupFile.readText(Charsets.UTF_8))
        assertEquals(7, json.getInt("schemaVersion"))
        assertEquals(2, json.getJSONArray("pages").length())
        val jsonBtn = json.getJSONArray("buttons").getJSONObject(0)
        assertEquals(pageA2.id, jsonBtn.getLong("pageId"))
        assertEquals(pageA2.pageKey, jsonBtn.getString("targetPageKey"))
    }

    @Test
    fun `migration 3 to 4 creates default home page and attaches existing buttons and lists`() = runTest {
        val dbFile = context.getDatabasePath("migration_3_4_test.db")
        dbFile.delete()

        // Create a real v3 SQLite database with pre-existing project, button, list, and list item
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
            CREATE TABLE IF NOT EXISTS project_buttons (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                project_id INTEGER NOT NULL,
                name TEXT NOT NULL,
                display_text TEXT NOT NULL,
                background_color_hex TEXT NOT NULL,
                text_color_hex TEXT NOT NULL,
                text_size_sp INTEGER NOT NULL,
                width_dp INTEGER NOT NULL,
                height_dp INTEGER NOT NULL,
                corner_radius_dp INTEGER NOT NULL,
                icon_key TEXT NOT NULL,
                display_order INTEGER NOT NULL,
                is_enabled INTEGER NOT NULL,
                updated_at_epoch_millis INTEGER NOT NULL,
                FOREIGN KEY(project_id) REFERENCES projects(id) ON UPDATE NO ACTION ON DELETE CASCADE
            )
            """.trimIndent()
        )
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_buttons_project_id ON project_buttons (project_id)")
        rawDb.execSQL("CREATE INDEX IF NOT EXISTS index_project_buttons_project_id_display_order ON project_buttons (project_id, display_order)")
        rawDb.execSQL(
            """
            CREATE TABLE IF NOT EXISTS project_lists (
                id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                project_id INTEGER NOT NULL,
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
            "INSERT INTO projects (id, storage_id, name, package_name, icon_key, icon_type, adaptive_bg_hex, created_at_epoch_millis, last_modified_epoch_millis, icon_version) VALUES (1, 'legacy_stor', 'پروژه قدیمی', 'com.barnamehsaz.legacy', 'blocks', 'preset', '#0F4C81', 1000, 2000, 1)"
        )
        rawDb.execSQL(
            "INSERT INTO project_buttons (id, project_id, name, display_text, background_color_hex, text_color_hex, text_size_sp, width_dp, height_dp, corner_radius_dp, icon_key, display_order, is_enabled, updated_at_epoch_millis) VALUES (10, 1, 'دکمه قدیمی', 'سلام', '#0F4C81', '#FFFFFF', 15, -1, 50, 12, 'none', 0, 1, 2000)"
        )
        rawDb.execSQL(
            "INSERT INTO project_lists (id, project_id, name, title, background_color_hex, text_color_hex, text_size_sp, item_spacing_dp, display_order, is_enabled, updated_at_epoch_millis) VALUES (20, 1, 'فهرست قدیمی', 'عنوان قدیمی', '#FFFFFF', '#141C24', 15, 8, 1, 1, 2000)"
        )
        rawDb.execSQL(
            "INSERT INTO project_list_items (id, list_id, project_id, title, subtitle, display_order) VALUES (30, 20, 1, 'آیتم قدیمی', 'زیرعنوان', 0)"
        )
        rawDb.version = 3
        rawDb.close()

        // Reopen using Room v4 with MIGRATION_3_4
        val migratedDb = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7,
                AppDatabase.MIGRATION_7_8
            )
            .allowMainThreadQueries()
            .build()

        val migratedRepo = LocalBuilderRepository(
            migratedDb,
            migratedDb.projectDao(),
            migratedDb.builderDao(),
            backupManager
        )

        val pages = migratedRepo.observePagesForProject(1L).first()
        assertEquals(1, pages.size)
        val homePage = pages.first()
        assertTrue(homePage.isHomePage)
        assertEquals("صفحه اصلی", homePage.name)
        assertEquals("پروژه قدیمی", homePage.title)
        assertEquals(2, homePage.elementCount)

        val migratedBtn = migratedRepo.getButtonById(10L)
        assertNotNull(migratedBtn)
        assertEquals(homePage.id, migratedBtn!!.pageId)
        assertNull(migratedBtn.targetPageKey)

        val migratedList = migratedRepo.getListById(20L)
        assertNotNull(migratedList)
        assertEquals(homePage.id, migratedList!!.pageId)
        assertEquals(1, migratedList.items.size)
        assertEquals("آیتم قدیمی", migratedList.items.first().title)

        migratedDb.close()
        dbFile.delete()
    }

    @Test
    fun `pages and page assignments persist across database restart`() = runTest {
        val dbFile = context.getDatabasePath("phase4_restart_test.db")
        dbFile.delete()

        val db1 = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .allowMainThreadQueries()
            .build()
        val pRepo1 = LocalProjectRepository(db1, db1.projectDao(), fileStorage)
        val bRepo1 = LocalBuilderRepository(db1, db1.projectDao(), db1.builderDao(), backupManager)

        val project = (pRepo1.createProject(
            CreateProjectRequest(
                name = "ماندگار ۴",
                packageName = "com.barnamehsaz.p4persist",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data

        val page2 = (bRepo1.savePage(
            SavePageRequest(
                projectId = project.id,
                name = "گزارش‌ها",
                title = "گزارش ماهانه",
                iconKey = PageIconKey.DASHBOARD
            )
        ) as ProjectOperationResult.Success).data

        bRepo1.saveButton(
            SaveButtonRequest(
                projectId = project.id,
                pageId = page2.id,
                name = "دکمه گزارش",
                displayText = "مشاهده",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 15,
                widthDp = -1,
                heightDp = 50,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.CHECK,
                targetPageKey = page2.pageKey,
                isEnabled = true
            )
        )
        db1.close()

        val db2 = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .allowMainThreadQueries()
            .build()
        val bRepo2 = LocalBuilderRepository(db2, db2.projectDao(), db2.builderDao(), backupManager)

        val restoredPages = bRepo2.observePagesForProject(project.id).first()
        assertEquals(2, restoredPages.size)
        val restoredPage2 = restoredPages.first { it.id == page2.id }
        assertEquals("گزارش‌ها", restoredPage2.name)
        assertEquals(page2.pageKey, restoredPage2.pageKey)
        assertEquals(1, restoredPage2.elementCount)

        val restoredElements = bRepo2.observeCanvasElements(project.id).first()
        val btn = (restoredElements.single() as CanvasElement.ButtonElement).button
        assertEquals(page2.id, btn.pageId)
        assertEquals(page2.pageKey, btn.targetPageKey)

        db2.close()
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
}
