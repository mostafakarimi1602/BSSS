package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.CreateProjectRequest
import com.example.data.LocalProjectRepository
import com.example.data.PersianDateFormatter
import com.example.data.ProjectOperationResult
import com.example.data.ProjectValidator
import com.example.data.UpdateProjectRequest
import com.example.models.AppNameValidationError
import com.example.models.IconCropParams
import com.example.models.PackageNameValidationError
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.AppDatabase
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectIconProcessor
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class Phase2StorageAndCrudTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var repository: LocalProjectRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStorage = ProjectFileStorage(context)
        repository = LocalProjectRepository(
            database = database,
            projectDao = database.projectDao(),
            fileStorage = fileStorage
        )
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, ProjectFileStorage.PROJECTS_DIR_NAME).deleteRecursively()
        File(context.cacheDir, ProjectFileStorage.STAGING_DIR_NAME).deleteRecursively()
    }

    @Test
    fun `validator checks app name and android package rules`() {
        assertEquals(AppNameValidationError.EMPTY, ProjectValidator.validateAppName("   "))
        assertEquals(
            AppNameValidationError.TOO_LONG,
            ProjectValidator.validateAppName("الف".repeat(41))
        )
        assertEquals(
            AppNameValidationError.NONE,
            ProjectValidator.validateAppName("دفترچه من")
        )

        assertEquals(
            PackageNameValidationError.INVALID_FORMAT,
            ProjectValidator.validatePackageName("invalid")
        )
        assertEquals(
            PackageNameValidationError.INVALID_FORMAT,
            ProjectValidator.validatePackageName("123.app.test")
        )
        assertEquals(
            PackageNameValidationError.INVALID_FORMAT,
            ProjectValidator.validatePackageName("com..myapp")
        )
        assertEquals(
            PackageNameValidationError.NONE,
            ProjectValidator.validatePackageName("com.barnamehsaz.notes_app")
        )
        assertEquals(
            "com.my_apptest1",
            ProjectValidator.sanitizePackageInput("Com.My_App! Test1")
        )
    }

    @Test
    fun `create preset project writes room record metadata and all launcher densities`() = runTest {
        val result = repository.createProject(
            CreateProjectRequest(
                name = "برنامه تستی",
                packageName = "com.barnamehsaz.testapp",
                iconKey = ProjectIconKey.TOOLS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#00796B"
            )
        )

        assertTrue(result is ProjectOperationResult.Success)
        val project = (result as ProjectOperationResult.Success).data

        val fetched = repository.getProjectById(project.id)
        assertNotNull(fetched)
        assertEquals("برنامه تستی", fetched?.name)
        assertEquals("com.barnamehsaz.testapp", fetched?.packageName)
        assertTrue(fetched!!.createdAtEpochMillis > 0L)
        assertEquals(fetched.createdAtEpochMillis, fetched.lastModifiedEpochMillis)

        val projectDir = fileStorage.getProjectDirectory(project.storageId)
        assertTrue(File(projectDir, ProjectFileStorage.METADATA_FILENAME).exists())

        val icon512 = fileStorage.resolveProjectFile(project.iconFilePath)
        assertNotNull(icon512)
        val bmp512 = BitmapFactory.decodeFile(icon512!!.absolutePath)
        assertEquals(512, bmp512.width)
        assertEquals(512, bmp512.height)
        bmp512.recycle()

        val adaptiveDir = File(projectDir, "${ProjectFileStorage.ICON_DIR_NAME}/${ProjectFileStorage.ADAPTIVE_DIR_NAME}")
        assertTrue(File(adaptiveDir, "foreground_432.png").exists())
        assertTrue(File(adaptiveDir, "ic_launcher_background.xml").exists())
        assertTrue(File(adaptiveDir, "ic_launcher.xml").exists())

        for (density in ProjectIconProcessor.LAUNCHER_DENSITIES) {
            val sq = File(projectDir, "${ProjectFileStorage.ICON_DIR_NAME}/${density.folderName}/ic_launcher.png")
            val rd = File(projectDir, "${ProjectFileStorage.ICON_DIR_NAME}/${density.folderName}/ic_launcher_round.png")
            assertTrue("Missing ${density.folderName} square icon", sq.exists())
            assertTrue("Missing ${density.folderName} round icon", rd.exists())

            val sqBmp = BitmapFactory.decodeFile(sq.absolutePath)
            assertEquals(density.sizePx, sqBmp.width)
            assertEquals(density.sizePx, sqBmp.height)
            sqBmp.recycle()

            val rdBmp = BitmapFactory.decodeFile(rd.absolutePath)
            assertEquals(density.sizePx, rdBmp.width)
            assertEquals(density.sizePx, rdBmp.height)
            // Corner pixel of round icon must be transparent
            assertEquals(0, Color.alpha(rdBmp.getPixel(0, 0)))
            rdBmp.recycle()
        }
    }

    @Test
    fun `create edit recrop and preserve original custom image safely`() = runTest {
        val sampleBmp = Bitmap.createBitmap(600, 400, Bitmap.Config.ARGB_8888)
        sampleBmp.eraseColor(Color.rgb(20, 120, 200))
        val stagedOriginal = fileStorage.createStagingFile("test_orig")
        ProjectIconProcessor.writeBitmapPngAtomically(sampleBmp, stagedOriginal)
        sampleBmp.recycle()

        val createResult = repository.createProject(
            CreateProjectRequest(
                name = "اپ تصویری",
                packageName = "com.barnamehsaz.photoicon",
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.CUSTOM,
                adaptiveBgHex = "#0F4C81",
                stagedOriginalImagePath = stagedOriginal.absolutePath,
                cropParams = IconCropParams(
                    zoom = 1.6f,
                    offsetXFraction = 0.2f,
                    offsetYFraction = -0.1f,
                    backgroundColorHex = "#0F4C81"
                )
            )
        )
        assertTrue(createResult is ProjectOperationResult.Success)
        val created = (createResult as ProjectOperationResult.Success).data
        assertEquals(ProjectIconType.CUSTOM, created.iconType)
        assertNotNull(fileStorage.resolveProjectFile(created.originalIconPath))
        assertEquals(1, created.iconVersion)

        // Delete staging source to prove saved project does NOT depend on temp file
        stagedOriginal.delete()
        assertTrue(fileStorage.resolveProjectFile(created.originalIconPath)!!.exists())

        // Re-crop existing preserved original with new background color
        val recropResult = repository.updateProject(
            UpdateProjectRequest(
                projectId = created.id,
                name = "اپ تصویری جدید",
                packageName = "com.barnamehsaz.photoicon",
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.CUSTOM,
                adaptiveBgHex = "#C27803",
                iconChanged = true,
                stagedOriginalImagePath = null,
                cropParams = IconCropParams(
                    zoom = 2.0f,
                    offsetXFraction = -0.25f,
                    offsetYFraction = 0.0f,
                    backgroundColorHex = "#C27803"
                )
            )
        )
        assertTrue(recropResult is ProjectOperationResult.Success)
        val updated = (recropResult as ProjectOperationResult.Success).data
        assertEquals("اپ تصویری جدید", updated.name)
        assertEquals("#C27803", updated.adaptiveBgHex)
        assertEquals(2, updated.iconVersion)
        assertTrue(fileStorage.resolveProjectFile(updated.originalIconPath)!!.exists())
        assertTrue(fileStorage.resolveProjectFile(updated.iconFilePath)!!.exists())
    }

    @Test
    fun `duplicate package name rejected and editing one project preserves others`() = runTest {
        val first = (repository.createProject(
            CreateProjectRequest(
                name = "پروژه اول",
                packageName = "com.barnamehsaz.one",
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data

        val second = (repository.createProject(
            CreateProjectRequest(
                name = "پروژه دوم",
                packageName = "com.barnamehsaz.two",
                iconKey = ProjectIconKey.NOTES,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#3949AB"
            )
        ) as ProjectOperationResult.Success).data

        // Duplicate on create (case-insensitive)
        val duplicateCreate = repository.createProject(
            CreateProjectRequest(
                name = "تکراری",
                packageName = "COM.BARNAMEHSAZ.ONE",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#C27803"
            )
        )
        assertTrue(duplicateCreate is ProjectOperationResult.DuplicatePackageName)

        // Duplicate on edit (trying to use first's package name for second)
        val duplicateEdit = repository.updateProject(
            UpdateProjectRequest(
                projectId = second.id,
                name = "پروژه دوم",
                packageName = "com.barnamehsaz.one",
                iconKey = second.iconKey,
                iconType = second.iconType,
                adaptiveBgHex = second.adaptiveBgHex,
                iconChanged = false
            )
        )
        assertTrue(duplicateEdit is ProjectOperationResult.DuplicatePackageName)

        // Valid edit keeping second's own package name
        val validEdit = repository.updateProject(
            UpdateProjectRequest(
                projectId = second.id,
                name = "پروژه دوم ویرایش‌شده",
                packageName = "com.barnamehsaz.two",
                iconKey = second.iconKey,
                iconType = second.iconType,
                adaptiveBgHex = second.adaptiveBgHex,
                iconChanged = false
            )
        )
        assertTrue(validEdit is ProjectOperationResult.Success)

        // First project must be completely intact
        val firstStillThere = repository.getProjectById(first.id)
        assertEquals("پروژه اول", firstStillThere?.name)
        assertTrue(fileStorage.getGeneratedAssetSummary(firstStillThere!!))

        // Delete second project and verify first remains untouched
        val deleteResult = repository.deleteProject(second.id)
        assertTrue(deleteResult is ProjectOperationResult.Success)
        assertNull(repository.getProjectById(second.id))
        assertFalse(fileStorage.getProjectDirectory(second.storageId).exists())

        val allRemaining = repository.observeProjects().first()
        assertEquals(1, allRemaining.size)
        assertEquals(first.id, allRemaining.first().id)
        assertTrue(fileStorage.getProjectDirectory(first.storageId).exists())
    }

    @Test
    fun `persian digit formatting works offline`() {
        assertEquals("۱۲۳۴۵", PersianDateFormatter.toPersianDigits("12345"))
        assertEquals("۰", PersianDateFormatter.formatInt(0))
    }
}
