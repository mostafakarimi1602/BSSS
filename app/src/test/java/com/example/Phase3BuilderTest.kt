package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CreateProjectRequest
import com.example.data.LocalBuilderRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.data.SaveButtonRequest
import com.example.data.SaveListItemInput
import com.example.data.SaveListRequest
import com.example.models.ButtonIconKey
import com.example.models.CanvasElement
import com.example.models.MoveDirection
import com.example.models.ProjectButton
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
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase3BuilderTest {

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
    fun `button create edit duplicate toggle and delete`() = runTest {
        val project = createTestProject("پروژه دکمه", "com.barnamehsaz.btntest")
        val homePageId = builderRepo.getHomePage(project.id)!!.id

        val createdRes = builderRepo.saveButton(
            SaveButtonRequest(
                projectId = project.id,
                pageId = homePageId,
                name = "دکمه ثبت",
                displayText = "ثبت نام",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 16,
                widthDp = 220,
                heightDp = 56,
                cornerRadiusDp = 18,
                iconKey = ButtonIconKey.CHECK,
                isEnabled = true
            )
        )
        assertTrue(createdRes is ProjectOperationResult.Success)
        val created = (createdRes as ProjectOperationResult.Success).data
        assertEquals(220, created.widthDp)
        assertEquals(ButtonIconKey.CHECK, created.iconKey)
        assertEquals(0, created.displayOrder)

        // Edit button
        val editedRes = builderRepo.saveButton(
            SaveButtonRequest(
                id = created.id,
                projectId = project.id,
                pageId = homePageId,
                name = "دکمه تأیید نهایی",
                displayText = "تأیید و ادامه",
                backgroundColorHex = "#00796B",
                textColorHex = "#FFFFFF",
                textSizeSp = 18,
                widthDp = ProjectButton.WIDTH_MATCH_PARENT,
                heightDp = 60,
                cornerRadiusDp = 24,
                iconKey = ButtonIconKey.STAR,
                isEnabled = false
            )
        )
        assertTrue(editedRes is ProjectOperationResult.Success)
        val edited = (editedRes as ProjectOperationResult.Success).data
        assertEquals("دکمه تأیید نهایی", edited.name)
        assertEquals("#00796B", edited.backgroundColorHex)
        assertFalse(edited.isEnabled)
        assertEquals(ProjectButton.WIDTH_MATCH_PARENT, edited.widthDp)

        // Toggle enabled
        builderRepo.toggleButtonEnabled(edited.id, true)
        assertTrue(builderRepo.getButtonById(edited.id)!!.isEnabled)

        // Duplicate button
        val copyRes = builderRepo.duplicateButton(edited.id)
        assertTrue(copyRes is ProjectOperationResult.Success)
        val copy = (copyRes as ProjectOperationResult.Success).data
        assertNotEquals(edited.id, copy.id)
        assertTrue(copy.name.contains("کپی"))
        assertEquals(1, copy.displayOrder)

        // Delete original
        val delRes = builderRepo.deleteButton(edited.id)
        assertTrue(delRes is ProjectOperationResult.Success)
        val remaining = builderRepo.observeCanvasElements(project.id).first()
        assertEquals(1, remaining.size)
        assertEquals(0, remaining.first().displayOrder)
    }

    @Test
    fun `list create edit items duplicate and delete`() = runTest {
        val project = createTestProject("پروژه فهرست", "com.barnamehsaz.listtest")
        val homePageId = builderRepo.getHomePage(project.id)!!.id

        val listRes = builderRepo.saveList(
            SaveListRequest(
                projectId = project.id,
                pageId = homePageId,
                name = "فهرست خدمات",
                title = "خدمات ما",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 10,
                isEnabled = true,
                items = listOf(
                    SaveListItemInput("طراحی رابط", "ساده و سریع"),
                    SaveListItemInput("پشتیبانی آفلاین", "")
                )
            )
        )
        assertTrue(listRes is ProjectOperationResult.Success)
        val savedList = (listRes as ProjectOperationResult.Success).data
        assertEquals(2, savedList.items.size)
        assertEquals("طراحی رابط", savedList.items[0].title)
        assertEquals(10, savedList.itemSpacingDp)

        // Edit & reorder items
        val updatedRes = builderRepo.saveList(
            SaveListRequest(
                id = savedList.id,
                projectId = project.id,
                pageId = homePageId,
                name = "فهرست خدمات ویژه",
                title = "خدمات ویژه",
                backgroundColorHex = "#EDF2F7",
                textColorHex = "#0F4C81",
                textSizeSp = 17,
                itemSpacingDp = 14,
                isEnabled = true,
                items = listOf(
                    SaveListItemInput("پشتیبانی آفلاین", "بدون نیاز به اینترنت"),
                    SaveListItemInput("طراحی رابط", "ساده و سریع"),
                    SaveListItemInput("آیتم سوم", "")
                )
            )
        )
        assertTrue(updatedRes is ProjectOperationResult.Success)
        val updatedList = (updatedRes as ProjectOperationResult.Success).data
        assertEquals(3, updatedList.items.size)
        assertEquals("پشتیبانی آفلاین", updatedList.items[0].title)

        // Duplicate list preserves independent copy of all items
        val dupRes = builderRepo.duplicateList(updatedList.id)
        assertTrue(dupRes is ProjectOperationResult.Success)
        val dupList = (dupRes as ProjectOperationResult.Success).data
        assertNotEquals(updatedList.id, dupList.id)
        assertEquals(3, dupList.items.size)
        assertNotEquals(updatedList.items[0].id, dupList.items[0].id)

        // Delete original list leaves duplicate untouched
        builderRepo.deleteList(updatedList.id)
        val remainingElements = builderRepo.observeCanvasElements(project.id).first()
        assertEquals(1, remainingElements.size)
        val stillThere = (remainingElements.first() as CanvasElement.ListElement).list
        assertEquals(dupList.id, stillThere.id)
        assertEquals(3, stillThere.items.size)
    }

    @Test
    fun `unified cross-element reorder and project isolation with cascade delete`() = runTest {
        val projectA = createTestProject("پروژه الف", "com.barnamehsaz.alpha")
        val projectB = createTestProject("پروژه ب", "com.barnamehsaz.beta")
        val homePageA = builderRepo.getHomePage(projectA.id)!!.id
        val homePageB = builderRepo.getHomePage(projectB.id)!!.id

        val btn1 = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectA.id,
                pageId = homePageA,
                name = "B1",
                displayText = "یک",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 14,
                widthDp = -1,
                heightDp = 48,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true
            )
        ) as ProjectOperationResult.Success).data

        val lst1 = (builderRepo.saveList(
            SaveListRequest(
                projectId = projectA.id,
                pageId = homePageA,
                name = "L1",
                title = "فهرست یک",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 14,
                itemSpacingDp = 8,
                isEnabled = true,
                items = listOf(SaveListItemInput("آیتم ۱"))
            )
        ) as ProjectOperationResult.Success).data

        val btn2 = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectA.id,
                pageId = homePageA,
                name = "B2",
                displayText = "دو",
                backgroundColorHex = "#00796B",
                textColorHex = "#FFFFFF",
                textSizeSp = 14,
                widthDp = -1,
                heightDp = 48,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true
            )
        ) as ProjectOperationResult.Success).data

        val btnB = (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectB.id,
                pageId = homePageB,
                name = "BB",
                displayText = "پروژه دیگر",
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

        // Initial order in A: btn1, lst1, btn2
        var orderA = builderRepo.observeCanvasElements(projectA.id).first().map { it.key }
        assertEquals(listOf("btn_${btn1.id}", "lst_${lst1.id}", "btn_${btn2.id}"), orderA)

        // Move lst1 UP -> lst1, btn1, btn2
        builderRepo.moveElement(homePageA, "lst_${lst1.id}", MoveDirection.UP)
        orderA = builderRepo.observeCanvasElements(projectA.id).first().map { it.key }
        assertEquals(listOf("lst_${lst1.id}", "btn_${btn1.id}", "btn_${btn2.id}"), orderA)

        // Move btn1 DOWN -> lst1, btn2, btn1
        builderRepo.moveElement(homePageA, "btn_${btn1.id}", MoveDirection.DOWN)
        orderA = builderRepo.observeCanvasElements(projectA.id).first().map { it.key }
        assertEquals(listOf("lst_${lst1.id}", "btn_${btn2.id}", "btn_${btn1.id}"), orderA)

        // Create backup snapshot and verify v4 JSON contents
        val backupRes = builderRepo.createBackupSnapshot(projectA.id)
        assertTrue(backupRes is ProjectOperationResult.Success)
        val backupFile = File(
            fileStorage.getProjectDirectory(projectA.storageId),
            "${ProjectBackupManager.BACKUPS_DIR_NAME}/${ProjectBackupManager.LATEST_BACKUP_FILENAME}"
        )
        assertTrue(backupFile.exists())
        val json = JSONObject(backupFile.readText(Charsets.UTF_8))
        assertEquals(7, json.getInt("schemaVersion"))
        assertEquals(1, json.getJSONArray("pages").length())
        assertEquals(2, json.getJSONArray("buttons").length())
        assertEquals(1, json.getJSONArray("lists").length())
        assertNotNull(builderRepo.getLatestBackupTimestamp(projectA.id))

        // Delete Project A -> cascades cleanly while Project B stays untouched
        projectRepo.deleteProject(projectA.id)
        assertTrue(builderRepo.observeCanvasElements(projectA.id).first().isEmpty())
        val elementsB = builderRepo.observeCanvasElements(projectB.id).first()
        assertEquals(1, elementsB.size)
        assertEquals("btn_${btnB.id}", elementsB.first().key)
    }

    @Test
    fun `elements persist across database close and reopen`() = runTest {
        val dbFile = context.getDatabasePath("restart_persistence_test.db")
        dbFile.delete()

        val storage = ProjectFileStorage(context)
        val backups = ProjectBackupManager(storage)

        val db1 = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .allowMainThreadQueries()
            .build()
        val pRepo1 = LocalProjectRepository(db1, db1.projectDao(), storage)
        val bRepo1 = LocalBuilderRepository(db1, db1.projectDao(), db1.builderDao(), backups)

        val project = (pRepo1.createProject(
            CreateProjectRequest(
                name = "اپ پایدار",
                packageName = "com.barnamehsaz.persist",
                iconKey = ProjectIconKey.SETTINGS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#455A64"
            )
        ) as ProjectOperationResult.Success).data

        val homePageId = bRepo1.getHomePage(project.id)!!.id

        bRepo1.saveButton(
            SaveButtonRequest(
                projectId = project.id,
                pageId = homePageId,
                name = "دکمه ذخیره شده",
                displayText = "شروع",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 16,
                widthDp = -1,
                heightDp = 52,
                cornerRadiusDp = 14,
                iconKey = ButtonIconKey.HOME,
                isEnabled = true
            )
        )
        bRepo1.saveList(
            SaveListRequest(
                projectId = project.id,
                pageId = homePageId,
                name = "فهرست پایدار",
                title = "لیست تست",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#141C24",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = listOf(SaveListItemInput("آیتم ماندگار", "پس از راه‌اندازی مجدد"))
            )
        )
        db1.close()

        // Reopen fresh DB instance simulating app restart
        val db2 = Room.databaseBuilder(context, AppDatabase::class.java, dbFile.name)
            .allowMainThreadQueries()
            .build()
        val bRepo2 = LocalBuilderRepository(db2, db2.projectDao(), db2.builderDao(), backups)
        val restored = bRepo2.observeCanvasElements(project.id).first()

        assertEquals(2, restored.size)
        val restoredBtn = (restored[0] as CanvasElement.ButtonElement).button
        assertEquals("دکمه ذخیره شده", restoredBtn.name)
        assertEquals(ButtonIconKey.HOME, restoredBtn.iconKey)

        val restoredList = (restored[1] as CanvasElement.ListElement).list
        assertEquals("فهرست پایدار", restoredList.name)
        assertEquals(1, restoredList.items.size)
        assertEquals("آیتم ماندگار", restoredList.items[0].title)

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
