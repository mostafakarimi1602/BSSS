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
import com.example.apk.ApkValidator
import com.example.apk.BuildConfigSpec
import com.example.apk.RuntimeProjectSerializer
import com.example.data.CreateProjectRequest
import com.example.data.LocalBackupRepository
import com.example.data.LocalBuilderRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.models.BackgroundGradientStyle
import com.example.models.BackupKind
import com.example.models.BackupOperationResult
import com.example.models.GradientDirection
import com.example.models.ImportConflictPolicy
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.models.SplashAnimationPreset
import com.example.models.SplashBackgroundType
import com.example.models.SplashConfigCodec
import com.example.models.SplashImageScale
import com.example.models.SplashLogoSource
import com.example.models.SplashScreenConfig
import com.example.models.SplashTemplateId
import com.example.models.SplashTemplates
import com.example.models.SplashTextAlign
import com.example.settings.DataStoreSettingsStore
import com.example.storage.AppDatabase
import com.example.storage.MediaIntegrityChecker
import com.example.storage.ProjectArchiveManager
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import com.example.ui.startup.StartupIllustrationPicker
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
import java.io.FileOutputStream
import java.util.zip.ZipFile
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase9SplashAndBrandTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var mediaStorage: ProjectMediaStorage
    private lateinit var backupManager: ProjectBackupManager
    private lateinit var archiveManager: ProjectArchiveManager
    private lateinit var integrityChecker: MediaIntegrityChecker
    private lateinit var projectRepo: LocalProjectRepository
    private lateinit var builderRepo: LocalBuilderRepository
    private lateinit var backupRepo: LocalBackupRepository
    private lateinit var keystoreManager: ApkKeystoreManager
    private lateinit var outputExporter: ApkOutputExporter
    private lateinit var buildEngine: ApkBuildEngine

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStorage = ProjectFileStorage(context)
        mediaStorage = ProjectMediaStorage(context, fileStorage)
        backupManager = ProjectBackupManager(fileStorage)
        archiveManager = ProjectArchiveManager(context, fileStorage)
        integrityChecker = MediaIntegrityChecker(
            context, fileStorage, database.projectDao(), database.actionDao()
        )
        projectRepo = LocalProjectRepository(database, database.projectDao(), fileStorage)
        builderRepo = LocalBuilderRepository(
            database, database.projectDao(), database.builderDao(),
            backupManager, database.actionDao(), mediaStorage
        )
        backupRepo = LocalBackupRepository(
            database, database.projectDao(), database.builderDao(),
            database.actionDao(), fileStorage, archiveManager
        )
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

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, ProjectFileStorage.PROJECTS_DIR_NAME).deleteRecursively()
        File(context.cacheDir, "bsz_staging").deleteRecursively()
        File(context.cacheDir, "phase9_test_tmp").deleteRecursively()
    }

    // 1. New splash config creation defaults
    @Test
    fun scenario01_newSplashConfigDefaultsToDisabledWithValidBounds() {
        val config = SplashScreenConfig()
        assertFalse(config.enabled)
        assertNull(config.templateId)
        assertEquals(SplashBackgroundType.GRADIENT, config.backgroundType)
        assertEquals(SplashLogoSource.APP_ICON, config.logoSource)
        assertEquals(SplashImageScale.CROP, config.bgImageScale)
        assertEquals(SplashTextAlign.CENTER, config.textAlign)
        assertEquals(SplashAnimationPreset.FADE_IN_OUT, config.animationPreset)
        assertTrue(config.durationMs in SplashScreenConfig.MIN_DURATION_MS..SplashScreenConfig.MAX_DURATION_MS)
        assertTrue(config.referencedMediaPaths().isEmpty())
    }

    // 2. Edit & save splash config via repository
    @Test
    fun scenario02_editAndSaveSplashConfigUpdatesDatabaseAndMetadata() = runTest {
        val project = createTestProject("برنامه اسپلش", "com.demo.p9edit")
        val updatedConfig = SplashScreenConfig(
            enabled = true,
            templateId = SplashTemplateId.MODERN_TECH,
            backgroundType = SplashBackgroundType.GRADIENT,
            bgGradient = BackgroundGradientStyle(
                colors = listOf("#071529", "#0E3A66", "#06B6D4"),
                direction = GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT
            ),
            logoSource = SplashLogoSource.APP_ICON,
            logoSizeDp = 128,
            title = "خوش آمدید",
            showTitle = true,
            subtitle = "نسخه حرفه‌ای آفلاین",
            showSubtitle = true,
            textColorHex = "#F0F9FF",
            titleSizeSp = 28,
            subtitleSizeSp = 15,
            textAlign = SplashTextAlign.CENTER,
            animationPreset = SplashAnimationPreset.PARTICLES,
            durationMs = 2800
        )

        val res = projectRepo.updateProjectSplashConfig(project.id, updatedConfig)
        assertTrue(res is ProjectOperationResult.Success)
        val saved = (res as ProjectOperationResult.Success).data
        assertTrue(saved.splashConfig.enabled)
        assertEquals("خوش آمدید", saved.splashConfig.title)
        assertEquals(SplashAnimationPreset.PARTICLES, saved.splashConfig.animationPreset)
        assertEquals(2800, saved.splashConfig.durationMs)

        // Verify metadata.json also persists splashConfigJson
        val metadataFile = File(fileStorage.getProjectDirectory(project.storageId), "metadata.json")
        assertTrue(metadataFile.exists())
        val metaJson = JSONObject(metadataFile.readText(Charsets.UTF_8))
        assertTrue(metaJson.has("splashConfigJson"))
        assertTrue(SplashConfigCodec.decode(metaJson.getString("splashConfigJson")).enabled)
    }

    // 3. Persistence after closing and reopening Room database
    @Test
    fun scenario03_splashConfigPersistsAcrossDatabaseCloseAndReopen() = runTest {
        val dbName = "phase9_splash_persist.db"
        context.getDatabasePath(dbName).delete()

        val db1 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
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
        val repo1 = LocalProjectRepository(db1, db1.projectDao(), fileStorage)
        val created = (repo1.createProject(
            CreateProjectRequest(
                name = "ماندگاری اسپلش",
                packageName = "com.demo.p9persist",
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0B2540"
            )
        ) as ProjectOperationResult.Success).data
        val customConfig = SplashScreenConfig(
            enabled = true,
            backgroundType = SplashBackgroundType.SOLID,
            bgColorHex = "#123456",
            title = "تیتر ماندگار",
            subtitle = "زیرتیتر ماندگار",
            animationPreset = SplashAnimationPreset.GLOW,
            durationMs = 3100
        )
        assertTrue(repo1.updateProjectSplashConfig(created.id, customConfig) is ProjectOperationResult.Success)
        db1.close()

        val db2 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val reloaded = db2.projectDao().getProjectById(created.id)
        assertNotNull(reloaded)
        val decoded = SplashConfigCodec.decode(reloaded!!.splashConfigJson)
        assertTrue(decoded.enabled)
        assertEquals("#123456", decoded.bgColorHex)
        assertEquals("تیتر ماندگار", decoded.title)
        assertEquals("زیرتیتر ماندگار", decoded.subtitle)
        assertEquals(SplashAnimationPreset.GLOW, decoded.animationPreset)
        assertEquals(3100, decoded.durationMs)
        db2.close()
        context.getDatabasePath(dbName).delete()
    }

    // 4. Backup & restore + .bsz export/import path rewriting + MediaIntegrityChecker protection
    @Test
    fun scenario04_backupSnapshotBszRoundTripAndIntegrityGuardProtectSplashAssets() = runTest {
        val project = createTestProject("پروژه بکاپ اسپلش", "com.demo.p9backup")
        val tmpDir = File(context.cacheDir, "phase9_test_tmp").apply { mkdirs() }
        val bgSource = writeSampleBitmapFile(File(tmpDir, "bg_src.png"), 64, 96, Color.rgb(12, 48, 96))
        val logoSource = writeSampleBitmapFile(File(tmpDir, "logo_src.png"), 64, 64, Color.rgb(240, 180, 40))

        val bgRelPath = fileStorage.writeSplashBackgroundAsset(project.storageId, bgSource)
        val logoRelPath = fileStorage.writeSplashLogoAsset(project.storageId, logoSource)
        val splashConfig = SplashScreenConfig(
            enabled = true,
            templateId = SplashTemplateId.DARK_PREMIUM,
            backgroundType = SplashBackgroundType.IMAGE,
            bgImageRelativePath = bgRelPath,
            bgImageScale = SplashImageScale.CROP,
            logoSource = SplashLogoSource.CUSTOM_IMAGE,
            customLogoRelativePath = logoRelPath,
            title = "اسپلش بکاپ",
            subtitle = "تست بازیابی کامل",
            animationPreset = SplashAnimationPreset.ZOOM_IN,
            durationMs = 2300
        )
        assertTrue(projectRepo.updateProjectSplashConfig(project.id, splashConfig) is ProjectOperationResult.Success)

        // Rolling snapshot backup schemaVersion == 7 includes splashConfigJson
        val savedProject = projectRepo.getProjectById(project.id)!!
        val pages = builderRepo.observePagesForProject(project.id).first()
        val snapResult = backupManager.writeSnapshot(savedProject, pages, emptyList(), emptyList(), emptyList())
        assertTrue("Snapshot write should succeed", snapResult.isSuccess)
        val snapshotFile = File(
            fileStorage.getProjectDirectory(project.storageId),
            "${ProjectBackupManager.BACKUPS_DIR_NAME}/${ProjectBackupManager.LATEST_BACKUP_FILENAME}"
        )
        assertTrue("Snapshot file should exist", snapshotFile.exists())
        val snapshotJson = JSONObject(snapshotFile.readText(Charsets.UTF_8))
        assertEquals(7, snapshotJson.getInt("schemaVersion"))
        assertTrue(snapshotJson.getJSONObject("project").has("splashConfigJson"))

        // Integrity checker must protect both splash assets from cleanup
        val integrity = integrityChecker.inspectProject(project.id)!!
        assertFalse(integrity.unusedMedia.any { it.relativePath == bgRelPath })
        assertFalse(integrity.unusedMedia.any { it.relativePath == logoRelPath })
        val deleted = integrityChecker.cleanupUnusedMedia(project.id, listOf(bgRelPath, logoRelPath))
        assertEquals(0, deleted)
        assertTrue(mediaStorage.resolveSafeMediaFile(project.storageId, bgRelPath)!!.exists())
        assertTrue(mediaStorage.resolveSafeMediaFile(project.storageId, logoRelPath)!!.exists())

        // Full .bsz backup & export -> import as new copy remaps paths to new storageId
        val backupRes = backupRepo.createFullBackup(project.id, BackupKind.MANUAL)
        assertTrue(backupRes is BackupOperationResult.Success)
        val record = (backupRes as BackupOperationResult.Success).data
        ZipFile(File(record.absolutePath)).use { zip ->
            val manifest = JSONObject(zip.getInputStream(zip.getEntry("manifest.json")).bufferedReader().readText())
            assertEquals(7, manifest.getInt("dataSchemaVersion"))
            assertNotNull(zip.getEntry("media/splash/splash_bg.jpg"))
            assertNotNull(zip.getEntry("media/splash/splash_logo.png"))
        }

        val exportFile = File(tmpDir, "splash_export.bsz")
        assertTrue(backupRepo.exportProjectToFile(project.id, exportFile) is BackupOperationResult.Success)
        val inspectRes = backupRepo.inspectImportFile(exportFile)
        assertTrue(inspectRes is BackupOperationResult.Conflict)
        val preview = (inspectRes as BackupOperationResult.Conflict).preview
        val importRes = backupRepo.importFromStagedPreview(preview, ImportConflictPolicy.IMPORT_AS_NEW_COPY)
        assertTrue(importRes is BackupOperationResult.Success)
        val imported = (importRes as BackupOperationResult.Success).data
        assertNotEquals(project.storageId, imported.storageId)

        val importedSplash = imported.splashConfig
        assertTrue(importedSplash.enabled)
        assertEquals("اسپلش بکاپ", importedSplash.title)
        assertTrue(importedSplash.bgImageRelativePath!!.startsWith("projects/${imported.storageId}/media/splash/"))
        assertTrue(importedSplash.customLogoRelativePath!!.startsWith("projects/${imported.storageId}/media/splash/"))
        assertTrue(mediaStorage.resolveSafeMediaFile(imported.storageId, importedSplash.bgImageRelativePath)!!.exists())
        assertTrue(mediaStorage.resolveSafeMediaFile(imported.storageId, importedSplash.customLogoRelativePath)!!.exists())

        // Restore original backup after disabling splash
        assertTrue(
            projectRepo.updateProjectSplashConfig(project.id, SplashScreenConfig(enabled = false))
                is ProjectOperationResult.Success
        )
        assertFalse(projectRepo.getProjectById(project.id)!!.splashConfig.enabled)
        val restoreRes = backupRepo.restoreBackup(project.id, record.fileName)
        assertTrue(restoreRes is BackupOperationResult.Success)
        val restoredProject = projectRepo.getProjectById(project.id)!!
        assertTrue(restoredProject.splashConfig.enabled)
        assertEquals(SplashTemplateId.DARK_PREMIUM, restoredProject.splashConfig.templateId)
    }

    // 5. All 6 templates apply cleanly and preserve custom logo path
    @Test
    fun scenario05_allSixTemplatesApplyCleanlyAndPreserveCustomLogo() {
        assertEquals(6, SplashTemplates.all.size)
        val base = SplashScreenConfig(
            enabled = false,
            logoSource = SplashLogoSource.CUSTOM_IMAGE,
            customLogoRelativePath = "projects/test/media/splash/splash_logo.png"
        )
        for (template in SplashTemplates.all) {
            val applied = template.build(base, "نام اپلیکیشن")
            assertTrue("Template ${template.id} must enable splash", applied.enabled)
            assertEquals(template.id, applied.templateId)
            assertEquals(SplashLogoSource.CUSTOM_IMAGE, applied.logoSource)
            assertEquals("projects/test/media/splash/splash_logo.png", applied.customLogoRelativePath)
            assertEquals("نام اپلیکیشن", applied.title)
            assertTrue(applied.durationMs in SplashScreenConfig.MIN_DURATION_MS..SplashScreenConfig.MAX_DURATION_MS)
            val decoded = SplashConfigCodec.decode(SplashConfigCodec.encode(applied))
            assertEquals(template.id, decoded.templateId)
        }
    }

    // 6. All 10 animation presets round-trip and duration clamps to 600..6000
    @Test
    fun scenario06_allTenAnimationPresetsRoundTripAndDurationClamps() {
        assertEquals(10, SplashAnimationPreset.entries.size)
        for (preset in SplashAnimationPreset.entries) {
            val original = SplashScreenConfig(
                enabled = true,
                animationPreset = preset,
                durationMs = preset.defaultDurationMs
            )
            val encoded = SplashConfigCodec.encode(original)
            assertNotNull(encoded)
            val decoded = SplashConfigCodec.decode(encoded)
            assertEquals(preset, decoded.animationPreset)
            assertEquals(preset.defaultDurationMs, decoded.durationMs)
        }

        // Clamping lower & upper bounds
        val tooShort = SplashConfigCodec.decode(
            SplashConfigCodec.encode(SplashScreenConfig(enabled = true, durationMs = 50))
        )
        assertEquals(SplashScreenConfig.MIN_DURATION_MS, tooShort.durationMs)

        val tooLong = SplashConfigCodec.decode(
            SplashConfigCodec.encode(SplashScreenConfig(enabled = true, durationMs = 99999))
        )
        assertEquals(SplashScreenConfig.MAX_DURATION_MS, tooLong.durationMs)
    }

    // 7. Random startup illustration selection bounds & edge cases
    @Test
    fun scenario07_startupIllustrationPickerRespectsBoundsAndEdgeCases() {
        assertEquals(4, StartupIllustrationPicker.defaultPool.size)
        assertEquals(-1, StartupIllustrationPicker.selectNextIndex(poolSize = 0, previousIndex = 0))
        assertEquals(0, StartupIllustrationPicker.selectNextIndex(poolSize = 1, previousIndex = 0))
        assertEquals(0, StartupIllustrationPicker.selectNextIndex(poolSize = 1, previousIndex = -1))

        val (_, emptyItem) = StartupIllustrationPicker.selectNext(previousIndex = 0, pool = emptyList())
        assertNull(emptyItem)

        val rng = Random(42)
        repeat(40) {
            val (idx, item) = StartupIllustrationPicker.selectNext(previousIndex = -1, random = rng)
            assertTrue(idx in StartupIllustrationPicker.defaultPool.indices)
            assertNotNull(item)
        }
    }

    // 8. No immediate repetition across 50 consecutive draws + DataStore persistence
    @Test
    fun scenario08_startupIllustrationNeverRepeatsImmediatelyAndPersistsInDataStore() = runTest {
        val rng = Random(12345)
        var prev = -1
        val poolSize = StartupIllustrationPicker.defaultPool.size
        val seen = mutableSetOf<Int>()

        repeat(50) {
            val next = StartupIllustrationPicker.selectNextIndex(poolSize, prev, rng)
            assertTrue(next in 0 until poolSize)
            if (prev != -1) {
                assertNotEquals("Illustration must not repeat back-to-back", prev, next)
            }
            seen.add(next)
            prev = next
        }
        assertTrue("Over 50 draws all pool illustrations should appear", seen.size == poolSize)

        val store = DataStoreSettingsStore(context)
        store.updateLastStartupIllustrationIndex(2)
        assertEquals(2, store.settingsFlow.first().lastStartupIllustrationIndex)
        store.updateLastStartupIllustrationIndex(0)
        assertEquals(0, store.settingsFlow.first().lastStartupIllustrationIndex)
    }

    // 9. RuntimeProjectSerializer emits schemaVersion = 3 and full splash block
    @Test
    fun scenario09_runtimeSerializerEmitsSchemaVersion3AndFullSplashObject() = runTest {
        val project = createTestProject("اپ راه‌انداز", "com.demo.p9runtime")
        val tmpDir = File(context.cacheDir, "phase9_test_tmp").apply { mkdirs() }
        val bgSource = writeSampleBitmapFile(File(tmpDir, "rt_bg.png"), 64, 96, Color.CYAN)
        val logoSource = writeSampleBitmapFile(File(tmpDir, "rt_logo.png"), 64, 64, Color.YELLOW)
        val bgRel = fileStorage.writeSplashBackgroundAsset(project.storageId, bgSource)
        val logoRel = fileStorage.writeSplashLogoAsset(project.storageId, logoSource)

        val splash = SplashScreenConfig(
            enabled = true,
            backgroundType = SplashBackgroundType.IMAGE,
            bgImageRelativePath = bgRel,
            bgImageScale = SplashImageScale.FIT,
            bgOffsetX = 0.1f,
            bgOffsetY = -0.2f,
            logoSource = SplashLogoSource.CUSTOM_IMAGE,
            customLogoRelativePath = logoRel,
            logoSizeDp = 120,
            logoOffsetX = 0.05f,
            logoOffsetY = -0.08f,
            title = "سلام کاربر",
            showTitle = true,
            subtitle = "در حال آماده‌سازی",
            showSubtitle = true,
            textColorHex = "#FFFFFF",
            titleSizeSp = 26,
            subtitleSizeSp = 14,
            textAlign = SplashTextAlign.END,
            animationPreset = SplashAnimationPreset.TYPEWRITER,
            durationMs = 2600
        )
        projectRepo.updateProjectSplashConfig(project.id, splash)
        val savedProject = projectRepo.getProjectById(project.id)!!
        val pages = builderRepo.observePagesForProject(project.id).first()
        val config = BuildConfigSpec(savedProject.id, savedProject.name, savedProject.packageName, "1.0.0", 1)

        val serialized = RuntimeProjectSerializer.serialize(
            project = savedProject,
            config = config,
            pages = pages,
            buttons = emptyList(),
            lists = emptyList(),
            actions = emptyList(),
            mediaStorage = mediaStorage
        )
        assertTrue("Unexpected issues: ${serialized.issues}", serialized.issues.isEmpty())

        val root = JSONObject(serialized.jsonText)
        assertEquals(3, root.getInt("schemaVersion"))
        val sp = root.getJSONObject("splash")
        assertTrue(sp.getBoolean("enabled"))
        assertEquals("image", sp.getString("backgroundType"))
        assertEquals("project_media/splash/splash_bg.jpg", sp.getString("bgImageAssetPath"))
        assertEquals("fit", sp.getString("bgImageScale"))
        assertEquals("custom_image", sp.getString("logoSource"))
        assertEquals("project_media/splash/splash_logo.png", sp.getString("logoAssetPath"))
        assertEquals(120, sp.getInt("logoSizeDp"))
        assertEquals("سلام کاربر", sp.getString("title"))
        assertEquals("در حال آماده‌سازی", sp.getString("subtitle"))
        assertEquals("end", sp.getString("textAlign"))
        assertEquals("typewriter", sp.getString("animationPreset"))
        assertEquals(2600, sp.getInt("durationMs"))
    }

    // 10. End-to-end APK build packages splash assets and project JSON inside signed APK
    @Test
    fun scenario10_generatedApkPackagesSplashAssetsAndJson() = runTest {
        val project = createTestProject("اپ مستقل", "com.demo.p9apk")
        val tmpDir = File(context.cacheDir, "phase9_test_tmp").apply { mkdirs() }
        val bgSource = writeSampleBitmapFile(File(tmpDir, "apk_bg.png"), 64, 96, Color.rgb(15, 35, 70))
        val logoSource = writeSampleBitmapFile(File(tmpDir, "apk_logo.png"), 64, 64, Color.rgb(255, 210, 60))
        val bgRel = fileStorage.writeSplashBackgroundAsset(project.storageId, bgSource)
        val logoRel = fileStorage.writeSplashLogoAsset(project.storageId, logoSource)

        projectRepo.updateProjectSplashConfig(
            project.id,
            SplashScreenConfig(
                enabled = true,
                backgroundType = SplashBackgroundType.IMAGE,
                bgImageRelativePath = bgRel,
                logoSource = SplashLogoSource.CUSTOM_IMAGE,
                customLogoRelativePath = logoRel,
                title = "اپ مستقل من",
                animationPreset = SplashAnimationPreset.FLOATING,
                durationMs = 2400
            )
        )
        val savedProject = projectRepo.getProjectById(project.id)!!
        val pages = builderRepo.observePagesForProject(project.id).first()
        val config = BuildConfigSpec(savedProject.id, savedProject.name, savedProject.packageName, "1.0.0", 1)

        val buildRes = buildEngine.buildApk(
            project = savedProject,
            config = config,
            pages = pages,
            buttons = emptyList(),
            lists = emptyList(),
            actions = emptyList()
        ) { _, _, _, _ -> }
        assertTrue("APK build failed: ${buildRes.exceptionOrNull()}", buildRes.isSuccess)
        val summary = buildRes.getOrThrow()
        val apkFile = File(summary.internalApkPath)
        assertTrue(apkFile.exists())

        val report = ApkValidator.validate(
            apkFile = apkFile,
            expectedConfig = config,
            expectedMediaAssets = listOf(
                "project_media/splash/splash_bg.jpg",
                "project_media/splash/splash_logo.png"
            ),
            requireSignature = true
        )
        assertTrue("APK validation errors: ${report.errors}", report.isValid)

        ZipFile(apkFile).use { zip ->
            assertNotNull(zip.getEntry("assets/barnamehsaz_project.json"))
            assertNotNull(zip.getEntry("assets/project_media/splash/splash_bg.jpg"))
            assertNotNull(zip.getEntry("assets/project_media/splash/splash_logo.png"))

            val jsonText = zip.getInputStream(zip.getEntry("assets/barnamehsaz_project.json")).bufferedReader().readText()
            val root = JSONObject(jsonText)
            assertEquals(3, root.getInt("schemaVersion"))
            assertTrue(root.getJSONObject("splash").getBoolean("enabled"))
            assertEquals("floating", root.getJSONObject("splash").getString("animationPreset"))
        }
    }

    // 11. Disabled splash serializes enabled=false and packages zero splash assets
    @Test
    fun scenario11_disabledSplashSerializesFalseAndPackagesNoSplashAssets() = runTest {
        val project = createTestProject("بدون اسپلش", "com.demo.p9disabled")
        val tmpDir = File(context.cacheDir, "phase9_test_tmp").apply { mkdirs() }
        val bgSource = writeSampleBitmapFile(File(tmpDir, "unused_bg.png"), 32, 32, Color.GRAY)
        val bgRel = fileStorage.writeSplashBackgroundAsset(project.storageId, bgSource)

        projectRepo.updateProjectSplashConfig(
            project.id,
            SplashScreenConfig(
                enabled = false,
                backgroundType = SplashBackgroundType.IMAGE,
                bgImageRelativePath = bgRel
            )
        )
        val savedProject = projectRepo.getProjectById(project.id)!!
        val pages = builderRepo.observePagesForProject(project.id).first()
        val config = BuildConfigSpec(savedProject.id, savedProject.name, savedProject.packageName, "1.0.0", 1)

        val serialized = RuntimeProjectSerializer.serialize(
            project = savedProject,
            config = config,
            pages = pages,
            buttons = emptyList(),
            lists = emptyList(),
            actions = emptyList(),
            mediaStorage = mediaStorage
        )
        assertTrue(serialized.issues.isEmpty())
        assertTrue(serialized.mediaItems.none { it.assetPath.contains("/splash/") })
        val sp = JSONObject(serialized.jsonText).getJSONObject("splash")
        assertFalse(sp.getBoolean("enabled"))
    }

    // 12. Backward compatibility: Room MIGRATION_7_8 + null/blank/corrupted JSON decoding
    @Test
    fun scenario12_migration7to8PreservesProjectsAndCorruptedJsonFallsBackSafely() {
        val dbName = "migration_7_8_test.db"
        context.deleteDatabase(dbName)
        val callback = object : SupportSQLiteOpenHelper.Callback(7) {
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
                        `icon_version` INTEGER NOT NULL,
                        `profile_image_path` TEXT,
                        `profile_image_original_path` TEXT
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    "INSERT INTO `projects` VALUES (1, 'st_v7', 'پروژه نسخه ۷', 'com.old.v7', 'blocks', 'preset', NULL, NULL, '#0F4C81', 1000, 2000, 1, NULL, NULL)"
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
            AppDatabase.MIGRATION_7_8.migrate(db)
            db.query("SELECT name, splash_config_json FROM projects WHERE id = 1").use { c ->
                assertTrue(c.moveToFirst())
                assertEquals("پروژه نسخه ۷", c.getString(0))
                assertTrue(c.isNull(1))
            }
        }
        context.deleteDatabase(dbName)

        // Safe fallback on null, blank, or malformed JSON
        assertFalse(SplashConfigCodec.decode(null).enabled)
        assertFalse(SplashConfigCodec.decode("").enabled)
        assertFalse(SplashConfigCodec.decode("{invalid-json").enabled)
    }

    // 13. Generated APK runtime JSON contract for app-icon fallback & enabled/disabled states
    @Test
    fun scenario13_runtimeSplashAppIconFallbackAndContractCheck() = runTest {
        val project = createTestProject("آیکون پیش‌فرض", "com.demo.p9iconfb")
        projectRepo.updateProjectSplashConfig(
            project.id,
            SplashScreenConfig(
                enabled = true,
                backgroundType = SplashBackgroundType.SOLID,
                bgColorHex = "#0B2540",
                logoSource = SplashLogoSource.APP_ICON,
                title = "",
                animationPreset = SplashAnimationPreset.PULSE,
                durationMs = 2400
            )
        )
        val savedProject = projectRepo.getProjectById(project.id)!!
        val pages = builderRepo.observePagesForProject(project.id).first()
        val config = BuildConfigSpec(savedProject.id, savedProject.name, savedProject.packageName, "1.0.0", 1)

        val serialized = RuntimeProjectSerializer.serialize(
            project = savedProject,
            config = config,
            pages = pages,
            buttons = emptyList(),
            lists = emptyList(),
            actions = emptyList(),
            mediaStorage = mediaStorage
        )
        assertTrue(serialized.issues.isEmpty())
        val sp = JSONObject(serialized.jsonText).getJSONObject("splash")
        assertTrue(sp.getBoolean("enabled"))
        assertEquals("project_media/splash/app_icon_512.png", sp.getString("logoAssetPath"))
        // Blank title falls back to appName in serialized runtime JSON
        assertEquals("آیکون پیش‌فرض", sp.getString("title"))
        assertTrue(serialized.mediaItems.any { it.assetPath == "project_media/splash/app_icon_512.png" })

        // Verify APK packages the fallback icon asset cleanly too
        val buildRes = buildEngine.buildApk(
            project = savedProject,
            config = config,
            pages = pages,
            buttons = emptyList(),
            lists = emptyList(),
            actions = emptyList()
        ) { _, _, _, _ -> }
        assertTrue("APK build failed: ${buildRes.exceptionOrNull()}", buildRes.isSuccess)
        ZipFile(File(buildRes.getOrThrow().internalApkPath)).use { zip ->
            assertNotNull(zip.getEntry("assets/project_media/splash/app_icon_512.png"))
            val parsed = JSONObject(zip.getInputStream(zip.getEntry("assets/barnamehsaz_project.json")).bufferedReader().readText())
            val splashNode = parsed.getJSONObject("splash")
            assertEquals("pulse", splashNode.getString("animationPreset"))
            assertEquals(2400, splashNode.getInt("durationMs"))
            assertEquals("solid", splashNode.getString("backgroundType"))
            assertEquals("#0B2540", splashNode.getString("bgColorHex"))
        }
    }

    private suspend fun createTestProject(name: String, packageName: String) =
        (projectRepo.createProject(
            CreateProjectRequest(
                name = name,
                packageName = packageName,
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0B2540"
            )
        ) as ProjectOperationResult.Success).data

    private fun writeSampleBitmapFile(file: File, width: Int, height: Int, color: Int): File {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }
}
