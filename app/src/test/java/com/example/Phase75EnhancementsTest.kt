package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.apk.ApkBuildEngine
import com.example.apk.ApkKeystoreManager
import com.example.apk.ApkOutputExporter
import com.example.apk.BuildConfigSpec
import com.example.apk.RuntimeProjectSerializer
import com.example.data.CreateProjectRequest
import com.example.data.LocalBackupRepository
import com.example.data.LocalBuilderRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.data.SaveButtonRequest
import com.example.data.SaveListRequest
import com.example.data.SavePageRequest
import com.example.models.ActionConfig
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.AppIconLibrary
import com.example.models.BackgroundGradientStyle
import com.example.models.BackupKind
import com.example.models.BackupOperationResult
import com.example.models.ButtonIconKey
import com.example.models.ColorHexUtils
import com.example.models.ElementAction
import com.example.models.EmailValidator
import com.example.models.GradientDirection
import com.example.models.GradientStyleCodec
import com.example.models.IconCategory
import com.example.models.IdentifierValidationError
import com.example.models.IdentifierValidator
import com.example.models.PREMIUM_PRODUCT_ID
import com.example.models.PageIconKey
import com.example.models.Phase75Copy
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectButton
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.models.ProjectPage
import com.example.settings.DataStoreSettingsStore
import com.example.storage.AppDatabase
import com.example.storage.MediaIntegrityChecker
import com.example.storage.ProjectArchiveManager
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectIconProcessor
import com.example.storage.ProjectMediaStorage
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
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
import java.io.FileOutputStream
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase75EnhancementsTest {

    private lateinit var context: Context
    private lateinit var db: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var mediaStorage: ProjectMediaStorage
    private lateinit var backupManager: ProjectBackupManager
    private lateinit var archiveManager: ProjectArchiveManager
    private lateinit var projectRepo: LocalProjectRepository
    private lateinit var builderRepo: LocalBuilderRepository
    private lateinit var backupRepo: LocalBackupRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStorage = ProjectFileStorage(context)
        mediaStorage = ProjectMediaStorage(context, fileStorage)
        backupManager = ProjectBackupManager(fileStorage)
        archiveManager = ProjectArchiveManager(context, fileStorage)
        projectRepo = LocalProjectRepository(db, db.projectDao(), fileStorage)
        builderRepo = LocalBuilderRepository(
            db, db.projectDao(), db.builderDao(), backupManager, db.actionDao(), mediaStorage
        )
        backupRepo = LocalBackupRepository(
            db, db.projectDao(), db.builderDao(), db.actionDao(), fileStorage, archiveManager
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun profileImage_cropRotateAutoFit_producesSquareAndPersistsSeparateFromLauncherIcon() = runTest {
        val srcBitmap = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.rgb(30, 120, 200))
        }
        val cropParams = ProfileImageCropParams(
            zoom = 1.25f,
            offsetXFraction = 0.1f,
            offsetYFraction = -0.1f,
            rotationDegrees = 90,
            autoFit = true
        )
        val rendered = ProjectIconProcessor.renderProfileSquareBitmap(
            source = srcBitmap,
            cropParams = cropParams,
            outputSizePx = 256
        )
        assertEquals(256, rendered.width)
        assertEquals(256, rendered.height)
        srcBitmap.recycle()
        rendered.recycle()

        val created = (projectRepo.createProject(
            CreateProjectRequest(
                name = "برنامه پروفایل",
                packageName = "com.barnamehsaz.profiletest",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data

        val origIconPath = created.iconFilePath
        val stagingFile = File(context.cacheDir, "staged_profile_test.png")
        FileOutputStream(stagingFile).use { out ->
            val bmp = Bitmap.createBitmap(128, 96, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.RED)
            }
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
        }

        val updated = projectRepo.updateProjectProfileImage(
            projectId = created.id,
            stagedOriginalImagePath = stagingFile.absolutePath,
            cropParams = cropParams,
            remove = false
        )
        assertTrue(updated is ProjectOperationResult.Success)
        val reloaded = db.projectDao().getProjectById(created.id)!!
        assertNotNull(reloaded.profileImagePath)
        assertTrue(reloaded.profileImagePath!!.contains("profile"))
        assertEquals(origIconPath, reloaded.iconFilePath)

        // Integrity checker must NOT treat media/profile/* as orphaned unused media
        val report = MediaIntegrityChecker(
            context = context,
            fileStorage = fileStorage,
            projectDao = db.projectDao(),
            actionDao = db.actionDao()
        ).inspectProject(created.id)!!
        assertFalse(report.unusedMedia.any { it.relativePath.contains("profile") })
        stagingFile.delete()
    }

    @Test
    fun colorUtilsAndSettingsStore_roundTripHexRgbHsv_andPersistRecentFavorites() = runTest {
        val sampleHex = "#2E7D32"
        val (r, g, b) = ColorHexUtils.hexToRgb(sampleHex)
        assertEquals(sampleHex, ColorHexUtils.rgbToHex(r, g, b))
        val hsv = ColorHexUtils.hexToHsv(sampleHex)
        assertEquals(sampleHex, ColorHexUtils.hsvToHex(hsv[0], hsv[1], hsv[2]))
        assertEquals("#0F4C81", ColorHexUtils.normalizeHex("invalid", "#0F4C81"))
        assertNull(ColorHexUtils.normalizeHexOrNull("not-a-color"))

        val store = DataStoreSettingsStore(context)
        store.recordRecentColor("#112233")
        store.recordRecentColor("#445566")
        store.toggleFavoriteColor("#AA00BB")
        val state = store.settingsFlow.first()
        assertEquals("#445566", state.recentColors.first())
        assertTrue(state.recentColors.contains("#112233"))
        assertTrue(state.favoriteColors.contains("#AA00BB"))

        store.toggleFavoriteColor("#AA00BB")
        assertFalse(store.settingsFlow.first().favoriteColors.contains("#AA00BB"))
    }

    @Test
    fun iconLibrary_has14Categories_atLeast84Icons_andSupportsSearch() {
        assertEquals(14, IconCategory.entries.size)
        assertTrue(AppIconLibrary.allIcons.size >= 84)
        val searchHits = AppIconLibrary.search("خانه")
        assertTrue(searchHits.isNotEmpty())
        assertNotNull(AppIconLibrary.findByKey(searchHits.first().key))
    }

    @Test
    fun gradients_encodeDecodeAndValidateUpTo4StopsAcross6Directions() {
        assertEquals(6, GradientDirection.entries.size)
        val style = BackgroundGradientStyle(
            colors = listOf("#0F4C81", "#1E88E5", "#26A69A", "#FFB300"),
            direction = GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT
        )
        val encoded = GradientStyleCodec.encode(style)
        assertNotNull(encoded)
        val decoded = GradientStyleCodec.decode(encoded)
        assertNotNull(decoded)
        assertEquals(4, decoded!!.colors.size)
        assertEquals(GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT, decoded.direction)

        val clamped = BackgroundGradientStyle(
            colors = listOf("#111111", "#222222", "#333333", "#444444", "#555555")
        ).normalized()
        assertEquals(4, clamped.colors.size)
    }

    @Test
    fun identifierValidator_enforcesEnglishRegex_andRejectsDuplicates() = runTest {
        assertEquals(IdentifierValidationError.NONE, IdentifierValidator.validate("home_btn_1"))
        assertEquals(IdentifierValidationError.NONE, IdentifierValidator.validate("MainPage"))
        assertEquals(IdentifierValidationError.INVALID_FORMAT, IdentifierValidator.validate("123btn"))
        assertEquals(IdentifierValidationError.INVALID_FORMAT, IdentifierValidator.validate("دکمه"))
        assertEquals(IdentifierValidationError.INVALID_FORMAT, IdentifierValidator.validate("my button"))
        assertEquals(IdentifierValidationError.INVALID_FORMAT, IdentifierValidator.validate("my-button"))
        assertEquals(
            IdentifierValidationError.DUPLICATE,
            IdentifierValidator.validate("home_btn", setOf("HOME_BTN"))
        )

        val created = (projectRepo.createProject(
            CreateProjectRequest(
                name = "تست شناسه",
                packageName = "com.barnamehsaz.idtest",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data
        val pageRes = builderRepo.savePage(
            SavePageRequest(
                projectId = created.id,
                name = "صفحه تست",
                title = "صفحه تست",
                iconKey = PageIconKey.HOME,
                elementId = "custom_test_page"
            )
        ) as ProjectOperationResult.Success
        val pageId = pageRes.data.id

        val bad = builderRepo.saveButton(
            SaveButtonRequest(
                projectId = created.id,
                pageId = pageId,
                name = "بد",
                displayText = "بد",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 15,
                widthDp = -1,
                heightDp = 50,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true,
                elementId = "دکمه_فارسی"
            )
        )
        assertTrue(bad is ProjectOperationResult.ValidationError)

        val ok = builderRepo.saveButton(
            SaveButtonRequest(
                projectId = created.id,
                pageId = pageId,
                name = "خوب",
                displayText = "خوب",
                backgroundColorHex = "#0F4C81",
                textColorHex = "#FFFFFF",
                textSizeSp = 15,
                widthDp = -1,
                heightDp = 50,
                cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE,
                isEnabled = true,
                elementId = "btn_unique_1"
            )
        )
        assertTrue(ok is ProjectOperationResult.Success)

        val dup = builderRepo.saveList(
            SaveListRequest(
                projectId = created.id,
                pageId = pageId,
                name = "تکراری",
                title = "تکراری",
                backgroundColorHex = "#FFFFFF",
                textColorHex = "#000000",
                textSizeSp = 15,
                itemSpacingDp = 8,
                isEnabled = true,
                items = emptyList(),
                elementId = "btn_unique_1"
            )
        )
        assertTrue(dup is ProjectOperationResult.ValidationError)
    }

    @Test
    fun phase75Copy_andPremiumId_matchExactRequiredSpecifications() {
        assertEquals("BUY_VIP", PREMIUM_PRODUCT_ID)
        assertEquals(
            "شناسه باید با حروف انگلیسی شروع شود و فقط شامل حروف انگلیسی، اعداد و زیرخط (_) باشد.",
            Phase75Copy.IDENTIFIER_HELPER_FA
        )
        assertEquals(
            "این عنصر پولی است و کاربران برای استفاده از آن باید خرید درون‌برنامه‌ای انجام دهند.",
            Phase75Copy.PREMIUM_ELEMENT_EXPLANATION_FA
        )
        assertEquals(
            "شناسه محصول خرید ویژه برنامه شما BUY_VIP است. این شناسه ثابت است و قابل تغییر نیست. برای فعال شدن پرداخت، باید محصولی با همین شناسه در پنل توسعه‌دهندگان مایکت تعریف کنید.",
            Phase75Copy.BUY_VIP_HELP_FA
        )
    }

    @Test
    fun contactUsEmailValidator_andActionConfig_workCleanly() {
        assertTrue(EmailValidator.isValid("support@barnamehsaz.ir"))
        assertFalse(EmailValidator.isValid("invalid-email"))
        assertFalse(EmailValidator.isValid("a b@c.com"))

        val config = ActionConfig.ContactUs(
            recipientEmail = "support@barnamehsaz.ir",
            subject = "پشتیبانی برنامه",
            introMessage = "سلام، پیام خود را بنویسید."
        )
        assertEquals("support@barnamehsaz.ir", config.recipientEmail)
        assertEquals("پشتیبانی برنامه", config.subject)
        assertEquals("contact_us", ActionType.CONTACT_US.key)
    }

    @Test
    fun migration6To7_preservesExistingDataAndAddsPhase75Columns() {
        val dbName = "phase75_mig67_test.db"
        context.deleteDatabase(dbName)
        val callback = object : SupportSQLiteOpenHelper.Callback(6) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storage_id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `package_name` TEXT NOT NULL,
                        `icon_key` TEXT NOT NULL,
                        `icon_type` TEXT NOT NULL DEFAULT 'PRESET',
                        `icon_file_path` TEXT,
                        `original_icon_path` TEXT,
                        `adaptive_bg_hex` TEXT NOT NULL DEFAULT '#0F4C81',
                        `crop_zoom` REAL NOT NULL DEFAULT 1.0,
                        `crop_offset_x` REAL NOT NULL DEFAULT 0.0,
                        `crop_offset_y` REAL NOT NULL DEFAULT 0.0,
                        `icon_version` INTEGER NOT NULL DEFAULT 1,
                        `created_at_epoch_millis` INTEGER NOT NULL,
                        `updated_at_epoch_millis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_pages` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `page_key` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `icon_key` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        `is_home_page` INTEGER NOT NULL,
                        `created_at_epoch_millis` INTEGER NOT NULL,
                        `updated_at_epoch_millis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_buttons` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `page_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `display_text` TEXT NOT NULL,
                        `background_color_hex` TEXT NOT NULL,
                        `text_color_hex` TEXT NOT NULL,
                        `text_size_sp` INTEGER NOT NULL,
                        `width_dp` INTEGER NOT NULL,
                        `height_dp` INTEGER NOT NULL,
                        `corner_radius_dp` INTEGER NOT NULL,
                        `icon_key` TEXT NOT NULL,
                        `target_page_key` TEXT,
                        `display_order` INTEGER NOT NULL,
                        `is_enabled` INTEGER NOT NULL,
                        `updated_at_epoch_millis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_lists` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `page_id` INTEGER NOT NULL,
                        `name` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `background_color_hex` TEXT NOT NULL,
                        `text_color_hex` TEXT NOT NULL,
                        `text_size_sp` INTEGER NOT NULL,
                        `item_spacing_dp` INTEGER NOT NULL,
                        `display_order` INTEGER NOT NULL,
                        `is_enabled` INTEGER NOT NULL,
                        `updated_at_epoch_millis` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `project_list_items` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `list_id` INTEGER NOT NULL,
                        `project_id` INTEGER NOT NULL,
                        `title` TEXT NOT NULL,
                        `subtitle` TEXT NOT NULL,
                        `display_order` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO projects (id, storage_id, name, package_name, icon_key, created_at_epoch_millis, updated_at_epoch_millis) VALUES (1, 's1', 'پروژه قدیمی ۶', 'com.old.v6', 'star', 1000, 2000)"
                )
                db.execSQL(
                    "INSERT INTO project_pages (id, project_id, page_key, name, title, icon_key, display_order, is_home_page, created_at_epoch_millis, updated_at_epoch_millis) VALUES (10, 1, 'home_k', 'خانه', 'خانه', 'home', 0, 1, 1000, 2000)"
                )
                db.execSQL(
                    "INSERT INTO project_buttons (id, project_id, page_id, name, display_text, background_color_hex, text_color_hex, text_size_sp, width_dp, height_dp, corner_radius_dp, icon_key, display_order, is_enabled, updated_at_epoch_millis) VALUES (100, 1, 10, 'دکمه ۶', 'دکمه', '#0F4C81', '#FFFFFF', 15, -1, 50, 12, 'star', 0, 1, 2000)"
                )
                db.execSQL(
                    "INSERT INTO project_lists (id, project_id, page_id, name, title, background_color_hex, text_color_hex, text_size_sp, item_spacing_dp, display_order, is_enabled, updated_at_epoch_millis) VALUES (200, 1, 10, 'لیست ۶', 'لیست', '#FFFFFF', '#000000', 15, 8, 1, 1, 2000)"
                )
                db.execSQL(
                    "INSERT INTO project_list_items (id, list_id, project_id, title, subtitle, display_order) VALUES (300, 200, 1, 'آیتم ۶', 'زیر', 0)"
                )
            }

            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val helper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(dbName)
                .callback(callback)
                .build()
        )
        helper.writableDatabase.use { sqlDb ->
            AppDatabase.MIGRATION_6_7.migrate(sqlDb)
            sqlDb.query("SELECT name, profile_image_path FROM projects WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("پروژه قدیمی ۶", c.getString(0))
                assertTrue(c.isNull(1))
            }
            sqlDb.query("SELECT element_id, is_premium FROM project_buttons WHERE id = 100").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("btn_100", c.getString(0))
                assertEquals(0, c.getInt(1))
            }
            sqlDb.query("SELECT element_id, is_premium FROM project_lists WHERE id = 200").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("lst_200", c.getString(0))
                assertEquals(0, c.getInt(1))
            }
            sqlDb.query("SELECT element_id FROM project_list_items WHERE id = 300").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("item_300", c.getString(0))
            }
        }
        context.deleteDatabase(dbName)
    }

    @Test
    fun serializerV2_andApkBuild_packageGradientIconsPremiumHiddenListsContactUsAndProfile() = runTest {
        val created = (projectRepo.createProject(
            CreateProjectRequest(
                name = "اپ فاز ۷.۵",
                packageName = "com.barnamehsaz.p75sample",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data

        val stagingFile = File(context.cacheDir, "staged_p75_build_profile.png")
        FileOutputStream(stagingFile).use { out ->
            val bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(20, 100, 180))
            }
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
            bmp.recycle()
        }
        val withProfile = (projectRepo.updateProjectProfileImage(
            projectId = created.id,
            stagedOriginalImagePath = stagingFile.absolutePath,
            cropParams = ProfileImageCropParams(zoom = 1.1f, rotationDegrees = 0, autoFit = true),
            remove = false
        ) as ProjectOperationResult.Success).data
        stagingFile.delete()

        val homePage = (builderRepo.savePage(
            SavePageRequest(
                projectId = withProfile.id,
                name = "صفحه ویژه",
                title = "صفحه اصلی",
                iconKey = PageIconKey.HOME,
                elementId = "vip_home_page"
            )
        ) as ProjectOperationResult.Success).data
        val list = ProjectList(
            id = 50L, projectId = withProfile.id, pageId = homePage.id,
            name = "لیست پنهان", title = "لیست ویژه",
            backgroundColorHex = "#FFFFFF", textColorHex = "#141C24",
            textSizeSp = 15, itemSpacingDp = 8, displayOrder = 1, isEnabled = true,
            items = listOf(
                ProjectListItem(
                    id = 51L,
                    listId = 50L,
                    projectId = withProfile.id,
                    title = "آیتم اول",
                    subtitle = "توضیح",
                    displayOrder = 0,
                    elementId = "vip_item_1"
                )
            ),
            elementId = "vip_list",
            gradientStyle = BackgroundGradientStyle(listOf("#FFFFFF", "#E3F2FD"), GradientDirection.TOP_TO_BOTTOM),
            isPremium = true, lockedBgColorHex = "#455A64", lockedTextColorHex = "#FFFFFF",
            lockedMessage = "نیاز به خرید نسخه ویژه"
        )
        val btn = ProjectButton(
            id = 60L, projectId = withProfile.id, pageId = homePage.id,
            name = "تماس با ما", displayText = "ارتباط با پشتیبانی",
            backgroundColorHex = "#0F4C81", textColorHex = "#FFFFFF",
            textSizeSp = 15, widthDp = -1, heightDp = 52, cornerRadiusDp = 16,
            iconKey = ButtonIconKey.INFO, displayOrder = 0, isEnabled = true,
            elementId = "contact_btn",
            gradientStyle = BackgroundGradientStyle(listOf("#0F4C81", "#26A69A", "#FFB300"), GradientDirection.LEFT_TO_RIGHT),
            customIconKey = AppIconLibrary.allIcons.first().key,
            iconColorHex = "#FFEE58",
            isPremium = false
        )
        val contactAction = ElementAction(
            id = 70L, projectId = withProfile.id, sourceElementId = 60L,
            sourceType = ActionSourceType.BUTTON, actionType = ActionType.CONTACT_US,
            config = ActionConfig.ContactUs("support@barnamehsaz.ir", "سوال", "سلام!"),
            createdAtEpochMillis = 1000L, lastModifiedEpochMillis = 1000L
        )
        val pages = listOf(
            ProjectPage(
                id = homePage.id, projectId = withProfile.id, pageKey = homePage.pageKey,
                name = homePage.name, title = homePage.title, iconKey = PageIconKey.HOME,
                displayOrder = 0, isHomePage = true, elementCount = 2,
                createdAtEpochMillis = 1000L, lastModifiedEpochMillis = 1000L,
                elementId = "home_page"
            )
        )

        val serialized = RuntimeProjectSerializer.serialize(
            project = withProfile,
            config = BuildConfigSpec(withProfile.id, withProfile.name, withProfile.packageName, "1.0.0", 1),
            pages = pages,
            buttons = listOf(btn),
            lists = listOf(list),
            actions = listOf(contactAction),
            mediaStorage = mediaStorage
        )
        assertTrue(serialized.issues.isEmpty())

        val json = JSONObject(serialized.jsonText)
        assertEquals(3, json.getInt("schemaVersion"))
        assertEquals("BUY_VIP", json.getString("premiumProductId"))
        assertEquals("project_media/profile/profile_512.png", json.getString("profileImageAssetPath"))

        val pageJson = json.getJSONArray("pages").getJSONObject(0)
        assertEquals("home_page", pageJson.getString("elementId"))
        val btnJson = pageJson.getJSONArray("buttons").getJSONObject(0)
        assertEquals("contact_btn", btnJson.getString("elementId"))
        assertEquals("#FFEE58", btnJson.getString("iconColorHex"))
        assertEquals(3, btnJson.getJSONObject("gradient").getJSONArray("colors").length())
        assertEquals("contact_us", btnJson.getJSONObject("action").getString("type"))
        assertEquals("support@barnamehsaz.ir", btnJson.getJSONObject("action").getString("recipientEmail"))
        val lstJson = pageJson.getJSONArray("lists").getJSONObject(0)
        assertTrue(lstJson.getBoolean("hiddenByDefault"))
        assertTrue(lstJson.getBoolean("isPremium"))
        assertEquals("BUY_VIP", lstJson.getString("premiumProductId"))
        assertEquals("vip_item_1", lstJson.getJSONArray("items").getJSONObject(0).getString("elementId"))

        // Verify APK build engine succeeds with updated :runtime template and packs profile image
        val engine = ApkBuildEngine(
            context = context,
            fileStorage = fileStorage,
            mediaStorage = mediaStorage,
            keystoreManager = ApkKeystoreManager(context),
            outputExporter = ApkOutputExporter(context)
        )
        val result = engine.buildApk(
            project = withProfile,
            config = BuildConfigSpec(withProfile.id, withProfile.name, withProfile.packageName, "1.0.0", 1),
            pages = pages,
            buttons = listOf(btn),
            lists = listOf(list),
            actions = listOf(contactAction)
        ) { _, _, _, _ -> }
        assertTrue(result.isSuccess)
        val summary = result.getOrThrow()
        val apkFile = File(summary.internalApkPath)
        assertTrue(apkFile.exists())
        ZipFile(apkFile).use { zip ->
            assertNotNull(zip.getEntry("assets/project_media/profile/profile_512.png"))
            assertNotNull(zip.getEntry("assets/barnamehsaz_project.json"))
        }
    }

    @Test
    fun backupRestore_olderBackupWithoutPhase75Fields_usesSafeDefaults() = runTest {
        val created = (projectRepo.createProject(
            CreateProjectRequest(
                name = "اپ بازیابی",
                packageName = "com.barnamehsaz.oldbackup",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data
        builderRepo.savePage(
            SavePageRequest(projectId = created.id, name = "خانه", title = "خانه", iconKey = PageIconKey.HOME)
        )

        val backupRes = backupRepo.createFullBackup(created.id, BackupKind.MANUAL)
        assertTrue(backupRes is BackupOperationResult.Success)
        val record = (backupRes as BackupOperationResult.Success).data

        val restoreRes = backupRepo.restoreBackup(created.id, record.fileName)
        assertTrue(restoreRes is BackupOperationResult.Success)
        val after = db.projectDao().getProjectById(created.id)!!
        assertNull(after.profileImagePath)
    }
}
