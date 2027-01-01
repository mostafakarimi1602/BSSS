package com.example

import android.content.Context
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.example.apk.ApkBuildEngine
import com.example.apk.ApkKeystoreManager
import com.example.apk.ApkOutputExporter
import com.example.apk.ApkSigner
import com.example.apk.ApkValidator
import com.example.apk.AxmlPatcher
import com.example.apk.BuildConfigSpec
import com.example.apk.BuildConfigValidator
import com.example.apk.BuildValidationErrorCode
import com.example.apk.InvalidKeyBackupException
import com.example.apk.RuntimeProjectSerializer
import com.example.apk.SigningIdentityExistsException
import com.example.models.ActionConfig
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.AppProject
import com.example.models.ButtonIconKey
import com.example.models.ElementAction
import com.example.models.MediaKind
import com.example.models.PageIconKey
import com.example.models.ProjectButton
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.models.ProjectPage
import com.example.storage.AppDatabase
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase7ApkBuildTest {

    private lateinit var context: Context
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var mediaStorage: ProjectMediaStorage
    private lateinit var keystoreManager: ApkKeystoreManager
    private lateinit var outputExporter: ApkOutputExporter
    private lateinit var buildEngine: ApkBuildEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        fileStorage = ProjectFileStorage(context)
        mediaStorage = ProjectMediaStorage(context, fileStorage)
        keystoreManager = ApkKeystoreManager(context)
        outputExporter = ApkOutputExporter(context)
        buildEngine = ApkBuildEngine(
            context = context,
            fileStorage = fileStorage,
            mediaStorage = mediaStorage,
            keystoreManager = keystoreManager,
            outputExporter = outputExporter
        )
    }

    @Test
    fun buildConfigValidator_rejectsInvalidPackageReservedKeywordsAndVersion() {
        val valid = BuildConfigValidator.validate(
            BuildConfigSpec(1L, "برنامه نمونه", "com.studio.demoapp", "1.2.3", 5)
        )
        assertTrue(valid.isEmpty())

        val badPkg = BuildConfigValidator.validate(
            BuildConfigSpec(1L, "تست", "singleword", "1.0.0", 1)
        )
        assertTrue(badPkg.any { it.code == BuildValidationErrorCode.PACKAGE_NAME_INVALID })

        val reserved = BuildConfigValidator.validate(
            BuildConfigSpec(1L, "تست", "com.class.app", "1.0.0", 1)
        )
        assertTrue(reserved.any { it.code == BuildValidationErrorCode.PACKAGE_NAME_RESERVED })

        val collides = BuildConfigValidator.validate(
            BuildConfigSpec(1L, "تست", BuildConfigValidator.BUILDER_PACKAGE_ID, "1.0.0", 1)
        )
        assertTrue(collides.any { it.code == BuildValidationErrorCode.PACKAGE_NAME_COLLIDES_BUILDER })

        val badVersion = BuildConfigValidator.validate(
            BuildConfigSpec(1L, "", "com.studio.ok", "", 0)
        )
        assertTrue(badVersion.any { it.code == BuildValidationErrorCode.APP_NAME_EMPTY })
        assertTrue(badVersion.any { it.code == BuildValidationErrorCode.VERSION_NAME_EMPTY })
        assertTrue(badVersion.any { it.code == BuildValidationErrorCode.VERSION_CODE_INVALID })
    }

    @Test
    fun runtimeSerializer_preservesPagesAllSevenActionsAndDetectsMissingMedia() = runBlocking {
        val sample = createSampleProjectGraph(includeMissingMedia = false)
        val serialized = RuntimeProjectSerializer.serialize(
            project = sample.project,
            config = sample.config,
            pages = sample.pages,
            buttons = sample.buttons,
            lists = sample.lists,
            actions = sample.actions,
            mediaStorage = mediaStorage
        )
        assertTrue("Expected no blocking issues, got: ${serialized.issues}", serialized.issues.isEmpty())
        assertEquals(3, serialized.mediaItems.size)
        assertEquals(3, serialized.validMediaCount)
        assertEquals(0, serialized.missingMediaCount)

        val root = JSONObject(serialized.jsonText)
        assertEquals("فروشگاه من", root.getString("appName"))
        assertEquals("com.demo.myshop", root.getString("packageName"))
        assertEquals("2.1.0", root.getString("versionName"))
        assertEquals(7, root.getInt("versionCode"))
        assertEquals(2, root.getJSONArray("pages").length())
        // Ensure no private path or BarnamehSaz filesDir leaks into runtime JSON
        assertFalse(serialized.jsonText.contains(context.filesDir.absolutePath))

        // Verify all 7 action types appear in serialized JSON
        val text = serialized.jsonText
        val phase7ActionTypes = listOf(
            ActionType.SHOW_VIDEO,
            ActionType.SHOW_IMAGE,
            ActionType.PLAY_MUSIC,
            ActionType.SHOW_MESSAGE,
            ActionType.OPEN_LIST,
            ActionType.OPEN_PAGE,
            ActionType.OPEN_URL
        )
        for (type in phase7ActionTypes) {
            assertTrue("Missing action type ${type.key}", text.contains("\"type\":\"${type.key}\""))
        }

        // Now test missing media detection
        val missingSample = createSampleProjectGraph(includeMissingMedia = true)
        val badSerialized = RuntimeProjectSerializer.serialize(
            project = missingSample.project,
            config = missingSample.config,
            pages = missingSample.pages,
            buttons = missingSample.buttons,
            lists = missingSample.lists,
            actions = missingSample.actions,
            mediaStorage = mediaStorage
        )
        assertTrue(badSerialized.missingMediaCount >= 1)
        assertTrue(badSerialized.issues.any { it.code == BuildValidationErrorCode.MISSING_MEDIA })
    }

    @Test
    fun axmlPatcher_updatesPackageVersionAndPersianLabelRoundTrip() {
        val templateBytes = loadRealTemplateBytes()
        val origManifest = ZipFile(writeTempFile("orig_tpl.apk", templateBytes)).use { zip ->
            zip.getInputStream(zip.getEntry("AndroidManifest.xml")).readBytes()
        }
        val origInfo = AxmlPatcher.parseManifest(origManifest)
        assertEquals("com.barnamehsaz.runtime.template", origInfo.packageName)
        assertTrue(origInfo.hasLauncherActivity)

        val patched = AxmlPatcher.patch(
            origManifest,
            AxmlPatcher.PatchRequest(
                packageName = "ir.barnameh.persianshop",
                versionCode = 42,
                versionName = "3.4.5",
                appLabel = "فروشگاه فارسی من"
            )
        )
        val parsed = AxmlPatcher.parseManifest(patched)
        assertEquals("ir.barnameh.persianshop", parsed.packageName)
        assertEquals(42, parsed.versionCode)
        assertEquals("3.4.5", parsed.versionName)
        assertEquals("فروشگاه فارسی من", parsed.appLabel)
        assertTrue(parsed.hasLauncherActivity)
        assertFalse(parsed.isDebuggable)
    }

    @Test
    fun keystoreManager_persistsIdentityExportsEncryptedBackupAndBlocksSilentOverwrite() {
        val id = keystoreManager.getOrCreateIdentity(901L, "تست کلید")
        val idAgain = keystoreManager.getOrCreateIdentity(901L, "نام جدید")
        assertEquals(id.info.sha256Fingerprint, idAgain.info.sha256Fingerprint)
        assertTrue(id.info.exists)

        // Export encrypted .bskey backup
        val exportOut = ByteArrayOutputStream()
        keystoreManager.exportEncryptedBackup(901L, "StrongPass123!", exportOut)
        val backupBytes = exportOut.toByteArray()
        assertTrue(backupBytes.size > 100)

        // Refuse silent overwrite of existing project key
        var overwriteBlocked = false
        try {
            keystoreManager.importEncryptedBackup(
                901L,
                "StrongPass123!",
                ByteArrayInputStream(backupBytes),
                allowOverwrite = false
            )
        } catch (_: SigningIdentityExistsException) {
            overwriteBlocked = true
        }
        assertTrue(overwriteBlocked)

        // Wrong passphrase must fail
        var wrongPassRejected = false
        try {
            keystoreManager.importEncryptedBackup(
                902L,
                "WrongPass!",
                ByteArrayInputStream(backupBytes),
                allowOverwrite = false
            )
        } catch (_: InvalidKeyBackupException) {
            wrongPassRejected = true
        }
        assertTrue(wrongPassRejected)

        // Restore to clean project ID 902L preserves exact certificate fingerprint
        val restored = keystoreManager.importEncryptedBackup(
            902L,
            "StrongPass123!",
            ByteArrayInputStream(backupBytes),
            allowOverwrite = false
        )
        assertEquals(id.info.sha256Fingerprint, restored.sha256Fingerprint)
    }

    @Test
    fun endToEndBuild_generatesValidSignedApkAndRejectsTamperedCopy(): Unit = runBlocking {
        val sample = createSampleProjectGraph(includeMissingMedia = false)
        val stages = mutableListOf<String>()

        val result = buildEngine.buildApk(
            project = sample.project,
            config = sample.config,
            pages = sample.pages,
            buttons = sample.buttons,
            lists = sample.lists,
            actions = sample.actions
        ) { stage, _, _, _ ->
            stages.add(stage.name)
        }
        assertTrue("Build failed: ${result.exceptionOrNull()}", result.isSuccess)
        val summary = result.getOrThrow()
        assertTrue(summary.validationPassed)
        assertTrue(summary.sizeBytes > 10_000L)
        assertTrue(summary.displayLocation.startsWith("Download/Barnameh Saz/"))
        assertTrue(stages.contains("SIGNING_APK"))
        assertTrue(stages.contains("VERIFYING_APK"))

        val builtApk = File(summary.internalApkPath)
        assertTrue(builtApk.exists())

        // Copy generated real APK into app/build/outputs for external SDK tool verification
        val exportVerifyApk = File("build/outputs/sample_verified_phase7.apk")
        exportVerifyApk.parentFile?.mkdirs()
        builtApk.copyTo(exportVerifyApk, overwrite = true)

        // Run on-device validator
        val report = ApkValidator.validate(
            apkFile = builtApk,
            expectedConfig = sample.config,
            expectedMediaAssets = sample.expectedMediaAssets,
            requireSignature = true
        )
        assertTrue("Validation errors: ${report.errors}", report.isValid)
        assertTrue(report.validZip)
        assertTrue(report.manifestMatches)
        assertTrue(report.hasClassesDex)
        assertTrue(report.hasResourcesArsc)
        assertTrue(report.resourcesArscAlignedAndStored)
        assertTrue(report.hasLauncherIcons)
        assertTrue(report.hasProjectJson)
        assertTrue(report.allMediaAssetsPresent)
        assertTrue(report.signatureResult.v2Valid)
        assertTrue(report.signatureResult.v1Valid)

        // Tamper a single byte inside the signed APK and verify signature rejection
        val tampered = File(context.cacheDir, "tampered_test.apk")
        val bytes = builtApk.readBytes()
        bytes[12] = (bytes[12].toInt() xor 0xFF).toByte()
        tampered.writeBytes(bytes)
        val tamperedSig = ApkSigner.verifyApkSignature(tampered)
        assertFalse("Tampered APK must fail v2 signature verification", tamperedSig.v2Valid)
        tampered.delete()
    }

    @Test
    fun buildEngine_cleansUpInterruptedTempDirsAndHandlesDuplicateOutputNames() {
        val staleDir = File(context.cacheDir, "apk_build_staging/stale_interrupted_build").apply {
            mkdirs()
            File(this, "partial.apk").writeText("incomplete")
        }
        assertTrue(staleDir.exists())
        val cleaned = buildEngine.cleanupInterruptedBuilds()
        assertTrue(cleaned >= 1)
        assertFalse(staleDir.exists())

        val outDir = File(context.cacheDir, "dup_out_test").apply { mkdirs() }
        val f1 = outputExporter.resolveUniqueFile(outDir, "MyApp_v1.0.0", "apk")
        f1.writeText("1")
        val f2 = outputExporter.resolveUniqueFile(outDir, "MyApp_v1.0.0", "apk")
        assertEquals("MyApp_v1.0.0 (2).apk", f2.name)
        outDir.deleteRecursively()
    }

    @Test
    fun buildEngine_supportsCancellationCleanly() = runBlocking {
        val sample = createSampleProjectGraph(includeMissingMedia = false)
        var cancelled = false
        val job: Job = launch {
            try {
                buildEngine.buildApk(
                    project = sample.project,
                    config = sample.config,
                    pages = sample.pages,
                    buttons = sample.buttons,
                    lists = sample.lists,
                    actions = sample.actions
                ) { _, _, _, _ -> }
            } catch (_: CancellationException) {
                cancelled = true
            }
        }
        job.cancel()
        job.join()
        // Wait briefly and ensure no stale build dir left behind
        delay(50)
        assertTrue(job.isCancelled || cancelled)
        assertEquals(0, buildEngine.cleanupInterruptedBuilds())
    }

    @Test
    fun databaseMigration_5_to_6_preservesExistingProjectsAndCreatesBuildTables(): Unit = runBlocking {
        val dbName = "migration_5_6_test.db"
        context.deleteDatabase(dbName)
        val callback = object : SupportSQLiteOpenHelper.Callback(5) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE `projects` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `storage_id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `package_name` TEXT NOT NULL,
                        `icon_key` TEXT NOT NULL,
                        `icon_type` TEXT NOT NULL,
                        `icon_file_path` TEXT,
                        `original_icon_path` TEXT,
                        `adaptive_bg_hex` TEXT NOT NULL,
                        `created_at_epoch_millis` INTEGER NOT NULL,
                        `last_modified_epoch_millis` INTEGER NOT NULL,
                        `icon_version` INTEGER NOT NULL
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE UNIQUE INDEX `index_projects_storage_id` ON `projects` (`storage_id`)"
                )
                db.execSQL(
                    "INSERT INTO `projects` VALUES (1, 'st_1', 'پروژه قدیمی', 'com.old.proj', 'blocks', 'preset', NULL, NULL, '#0F4C81', 1000, 2000, 1)"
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
        helper.writableDatabase.use { db ->
            AppDatabase.MIGRATION_5_6.migrate(db)
            db.query("SELECT name FROM projects WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("پروژه قدیمی", c.getString(0))
            }
            db.query("SELECT COUNT(*) FROM project_build_configs").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
            db.query("SELECT COUNT(*) FROM build_records").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals(0, c.getInt(0))
            }
        }
        context.deleteDatabase(dbName)
    }

    private data class SampleGraph(
        val project: AppProject,
        val config: BuildConfigSpec,
        val pages: List<ProjectPage>,
        val buttons: List<ProjectButton>,
        val lists: List<ProjectList>,
        val actions: List<ElementAction>,
        val expectedMediaAssets: List<String>
    )

    private suspend fun createSampleProjectGraph(includeMissingMedia: Boolean): SampleGraph {
        val storageId = "sample_p7_${System.nanoTime()}"
        val imgAsset = mediaStorage.importFromStream(
            storageId = storageId,
            kind = MediaKind.IMAGE,
            inputStream = ByteArrayInputStream(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 1, 2, 3, 4)),
            displayName = "banner.png",
            mimeType = "image/png",
            extension = "png"
        )
        val vidAsset = mediaStorage.importFromStream(
            storageId = storageId,
            kind = MediaKind.VIDEO,
            inputStream = ByteArrayInputStream(ByteArray(128) { (it % 97).toByte() }),
            displayName = "intro.mp4",
            mimeType = "video/mp4",
            extension = "mp4"
        )
        val audAsset = mediaStorage.importFromStream(
            storageId = storageId,
            kind = MediaKind.AUDIO,
            inputStream = ByteArrayInputStream(ByteArray(96) { (it % 53).toByte() }),
            displayName = "sound.mp3",
            mimeType = "audio/mpeg",
            extension = "mp3"
        )

        val project = AppProject(
            id = 701L,
            storageId = storageId,
            name = "فروشگاه من",
            packageName = "com.demo.myshop",
            iconKey = ProjectIconKey.SHOP,
            iconType = ProjectIconType.PRESET,
            adaptiveBgHex = "#0F4C81",
            createdAtEpochMillis = 1000L,
            lastModifiedEpochMillis = 2000L
        )
        val config = BuildConfigSpec(
            projectId = 701L,
            appName = "فروشگاه من",
            packageName = "com.demo.myshop",
            versionName = "2.1.0",
            versionCode = 7
        )
        val home = ProjectPage(10L, "home_key", 701L, "خانه", "صفحه اصلی", PageIconKey.HOME, 0, true)
        val details = ProjectPage(20L, "details_key", 701L, "جزئیات", "صفحه دوم", PageIconKey.INFO, 1, false)
        val pages = listOf(home, details)

        val buttons = listOf(
            ProjectButton(101L, 701L, 10L, "btn_msg", "پیام", displayOrder = 0),
            ProjectButton(102L, 701L, 10L, "btn_img", "تصویر", displayOrder = 1),
            ProjectButton(103L, 701L, 10L, "btn_vid", "ویدیو", displayOrder = 2),
            ProjectButton(104L, 701L, 10L, "btn_aud", "موسیقی", displayOrder = 3),
            ProjectButton(105L, 701L, 10L, "btn_page", "صفحه دوم", displayOrder = 4),
            ProjectButton(106L, 701L, 10L, "btn_list", "باز کردن فهرست", displayOrder = 5),
            ProjectButton(107L, 701L, 20L, "btn_url", "وب‌سایت", displayOrder = 0)
        )
        val lists = listOf(
            ProjectList(
                id = 201L,
                projectId = 701L,
                pageId = 10L,
                name = "main_list",
                title = "فهرست نمونه",
                items = listOf(
                    ProjectListItem(301L, 201L, 701L, "آیتم اول", "توضیح کوتاه", 0)
                ),
                displayOrder = 6
            )
        )

        val imgPath = if (includeMissingMedia) {
            "projects/$storageId/media/images/does_not_exist.png"
        } else imgAsset.relativePath

        val actions = listOf(
            ElementAction(1L, 701L, ActionSourceType.BUTTON, 101L, ActionType.SHOW_MESSAGE, ActionConfig.ShowMessage("خوش آمدید", "پیام آفلاین")),
            ElementAction(2L, 701L, ActionSourceType.BUTTON, 102L, ActionType.SHOW_IMAGE, ActionConfig.ShowImage(imgPath, "banner.png", "image/png", if (includeMissingMedia) null else imgAsset.sha256)),
            ElementAction(3L, 701L, ActionSourceType.BUTTON, 103L, ActionType.SHOW_VIDEO, ActionConfig.ShowVideo(vidAsset.relativePath, "intro.mp4", "video/mp4", vidAsset.sha256)),
            ElementAction(4L, 701L, ActionSourceType.BUTTON, 104L, ActionType.PLAY_MUSIC, ActionConfig.PlayMusic(audAsset.relativePath, "sound.mp3", "audio/mpeg", audAsset.sha256)),
            ElementAction(5L, 701L, ActionSourceType.BUTTON, 105L, ActionType.OPEN_PAGE, ActionConfig.OpenPage(20L, "details_key")),
            ElementAction(6L, 701L, ActionSourceType.BUTTON, 106L, ActionType.OPEN_LIST, ActionConfig.OpenList(201L)),
            ElementAction(7L, 701L, ActionSourceType.BUTTON, 107L, ActionType.OPEN_URL, ActionConfig.OpenUrl("https://example.com")),
            ElementAction(8L, 701L, ActionSourceType.LIST_ITEM, 301L, ActionType.SHOW_MESSAGE, ActionConfig.ShowMessage("آیتم", "اجرای اکشن آیتم فهرست"))
        )

        val expectedAssets = listOf(
            "project_media/images/${imgAsset.relativePath.substringAfterLast('/')}",
            "project_media/videos/${vidAsset.relativePath.substringAfterLast('/')}",
            "project_media/audio/${audAsset.relativePath.substringAfterLast('/')}"
        )
        return SampleGraph(project, config, pages, buttons, lists, actions, expectedAssets)
    }

    private fun loadRealTemplateBytes(): ByteArray =
        context.assets.open(ApkBuildEngine.TEMPLATE_ASSET_PATH).use { it.readBytes() }

    private fun writeTempFile(name: String, bytes: ByteArray): File =
        File(context.cacheDir, name).apply { writeBytes(bytes) }
}
