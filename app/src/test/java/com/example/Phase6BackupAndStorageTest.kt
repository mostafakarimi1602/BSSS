package com.example

import android.content.Context
import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.data.AutosaveScheduler
import com.example.data.CreateProjectRequest
import com.example.data.LocalActionRepository
import com.example.data.LocalBackupRepository
import com.example.data.LocalBuilderRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.data.SaveActionRequest
import com.example.data.SaveButtonRequest
import com.example.data.SaveListItemInput
import com.example.data.SaveListRequest
import com.example.data.SavePageRequest
import com.example.models.ActionConfig
import com.example.models.ActionFormState
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.ArchiveValidationError
import com.example.models.BackupKind
import com.example.models.BackupOperationResult
import com.example.models.ButtonFormState
import com.example.models.ButtonIconKey
import com.example.models.ImportConflictPolicy
import com.example.models.MediaKind
import com.example.models.PageIconKey
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.AppDatabase
import com.example.storage.ElementActionEntity
import com.example.storage.MediaIntegrityChecker
import com.example.storage.ProjectArchiveManager
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectDraftRecoveryStore
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import com.example.storage.ProjectStorageAnalyzer
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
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
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase6BackupAndStorageTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var mediaStorage: ProjectMediaStorage
    private lateinit var backupManager: ProjectBackupManager
    private lateinit var archiveManager: ProjectArchiveManager
    private lateinit var draftStore: ProjectDraftRecoveryStore
    private lateinit var integrityChecker: MediaIntegrityChecker
    private lateinit var storageAnalyzer: ProjectStorageAnalyzer
    private lateinit var projectRepo: LocalProjectRepository
    private lateinit var builderRepo: LocalBuilderRepository
    private lateinit var actionRepo: LocalActionRepository
    private lateinit var backupRepo: LocalBackupRepository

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
        draftStore = ProjectDraftRecoveryStore(context)
        integrityChecker = MediaIntegrityChecker(
            context, fileStorage, database.projectDao(), database.actionDao()
        )
        storageAnalyzer = ProjectStorageAnalyzer(context, fileStorage)
        projectRepo = LocalProjectRepository(database, database.projectDao(), fileStorage)
        builderRepo = LocalBuilderRepository(
            database, database.projectDao(), database.builderDao(),
            backupManager, database.actionDao(), mediaStorage
        )
        actionRepo = LocalActionRepository(
            database, database.projectDao(), database.builderDao(),
            database.actionDao(), mediaStorage
        )
        backupRepo = LocalBackupRepository(
            database, database.projectDao(), database.builderDao(),
            database.actionDao(), fileStorage, archiveManager
        )
    }

    @After
    fun tearDown() {
        database.close()
        File(context.filesDir, ProjectFileStorage.PROJECTS_DIR_NAME).deleteRecursively()
        File(context.filesDir, ProjectDraftRecoveryStore.RECOVERY_DIR_NAME).deleteRecursively()
        File(context.cacheDir, "bsz_staging").deleteRecursively()
    }

    @Test
    fun `autosave scheduler runs every 5 minutes only while foreground active and flushes on pause`() = runTest {
        var dirty = false
        var saves = 0
        val scheduler = AutosaveScheduler(
            scope = this,
            intervalMs = ProjectBackupManager.AUTO_BACKUP_INTERVAL_MS,
            isDirty = { dirty },
            onSave = {
                saves++
                dirty = false
            }
        )

        scheduler.startOrResume()
        advanceTimeBy(5 * 60 * 1000L)
        runCurrent()
        assertEquals(0, saves) // clean state skips save

        dirty = true
        advanceTimeBy(4 * 60 * 1000L)
        runCurrent()
        assertEquals(0, saves) // not yet 5 minutes

        advanceTimeBy(1 * 60 * 1000L)
        runCurrent()
        assertEquals(1, saves) // saved at exact 5-minute mark

        // Background pause stops interval ticks and immediately flushes dirty edits
        dirty = true
        scheduler.pauseAndFlushIfDirty()
        runCurrent()
        assertEquals(2, saves)

        dirty = true
        advanceTimeBy(15 * 60 * 1000L)
        runCurrent()
        assertEquals(2, saves) // does NOT run while backgrounded

        scheduler.stop()
    }

    @Test
    fun `draft recovery store persists, reloads, and clears unsaved edits`() = runTest {
        val draft = ButtonFormState(
            projectId = 42L,
            pageId = 7L,
            editingButtonId = null,
            name = "دکمه بازیابی",
            displayText = "کلیک کن",
            backgroundColorHex = "#1A73E8",
            textColorHex = "#FFFFFF",
            action = ActionFormState(
                actionType = ActionType.SHOW_MESSAGE,
                messageTitle = "سلام",
                messageBody = "متن پیش‌نویس"
            )
        )
        draftStore.saveButtonDraft(draft)

        val loaded = draftStore.loadDraftForProject(42L)
        assertNotNull(loaded)
        val decoded = draftStore.decodeButtonDraft(loaded!!)
        assertNotNull(decoded)
        assertEquals("دکمه بازیابی", decoded!!.name)
        assertEquals("سلام", decoded.action.messageTitle)

        draftStore.clearDraft(42L)
        assertNull(draftStore.loadDraftForProject(42L))
    }

    @Test
    fun `full bsz backup captures metadata pages buttons lists actions icons and all media with checksums`() = runTest {
        val fixture = createRichProjectFixture("پروژه کامل", "com.barnamehsaz.p6full")

        val backupRes = backupRepo.createFullBackup(fixture.projectId, BackupKind.MANUAL)
        assertTrue(backupRes is BackupOperationResult.Success)
        val record = (backupRes as BackupOperationResult.Success).data
        assertTrue(record.isValidArchive)
        assertEquals(BackupKind.MANUAL, record.kind)
        assertEquals(2, record.pagesCount)
        assertEquals(1, record.buttonsCount)
        assertEquals(1, record.listsCount)
        assertEquals(3, record.actionsCount)
        assertEquals(3, record.mediaCount)
        assertTrue(record.sizeBytes > 0L)

        // Verify archive entries include manifest, project, db json, icons, and all 3 media types
        val archiveFile = File(record.absolutePath)
        val entries = readZipEntryNames(archiveFile)
        assertTrue(entries.contains("manifest.json"))
        assertTrue(entries.contains("project.json"))
        assertTrue(entries.contains("database/pages.json"))
        assertTrue(entries.contains("database/buttons.json"))
        assertTrue(entries.contains("database/lists.json"))
        assertTrue(entries.contains("database/actions.json"))
        assertTrue(entries.any { it.startsWith("icons/") })
        assertTrue(entries.any { it.startsWith("media/images/") })
        assertTrue(entries.any { it.startsWith("media/videos/") })
        assertTrue(entries.any { it.startsWith("media/audio/") })

        // Verify storage summary reports realistic byte breakdowns
        val summary = storageAnalyzer.analyzeProjectStorage(fixture.storageId)
        assertTrue(summary.projectBytes > 0L)
        assertTrue(summary.mediaBytes > 0L)
        assertTrue(summary.iconBytes > 0L)
        assertTrue(summary.backupBytes >= record.sizeBytes)
    }

    @Test
    fun `backup restoration creates mandatory recovery backup and restores deleted data with remapped ids`() = runTest {
        val fixture = createRichProjectFixture("اپ بازیابی", "com.barnamehsaz.p6restore")
        val initialBackup = (backupRepo.createFullBackup(fixture.projectId, BackupKind.MANUAL)
            as BackupOperationResult.Success).data

        // Mutate and delete everything after backup
        val extraBtn = createButton(fixture.projectId, fixture.homePageId, "دکمه جدید بعد از بکاپ")
        builderRepo.deleteButton(fixture.buttonId)
        builderRepo.deleteList(fixture.listId)
        assertEquals(1, builderRepo.observeCanvasElements(fixture.projectId).first().size)
        assertEquals(extraBtn.id, builderRepo.observeCanvasElements(fixture.projectId).first().first().let {
            (it as com.example.models.CanvasElement.ButtonElement).button.id
        })

        // Restore from initial backup
        val restoreRes = backupRepo.restoreBackup(fixture.projectId, initialBackup.fileName)
        assertTrue(restoreRes is BackupOperationResult.Success)
        val recoveryRecord = (restoreRes as BackupOperationResult.Success).data
        assertEquals(BackupKind.RECOVERY, recoveryRecord.kind)

        // Recovery backup MUST exist in history
        val history = backupRepo.listBackups(fixture.projectId)
        assertTrue(history.any { it.kind == BackupKind.RECOVERY })

        // Original elements, actions, and media references MUST be restored
        val restoredPages = builderRepo.observePagesForProject(fixture.projectId).first()
        val restoredElements = builderRepo.observeCanvasElements(fixture.projectId).first()
        val restoredActions = actionRepo.observeActionsForProject(fixture.projectId).first()
        assertEquals(2, restoredPages.size)
        assertEquals(2, restoredElements.size)
        assertEquals(3, restoredActions.size)

        val integrity = integrityChecker.inspectProject(fixture.projectId)
        assertNotNull(integrity)
        assertTrue("Restored media should be healthy: $integrity", integrity!!.isHealthy)
    }

    @Test
    fun `export and import round trip plus duplicate conflict handling create isolated copy`() = runTest {
        val fixture = createRichProjectFixture("اپ قابل انتقال", "com.barnamehsaz.p6export")
        val exportFile = File(context.cacheDir, "exported_app.bsz")
        exportFile.delete()

        val exportRes = backupRepo.exportProjectToFile(fixture.projectId, exportFile)
        assertTrue(exportRes is BackupOperationResult.Success)
        assertTrue(exportFile.exists() && exportFile.length() > 0L)

        // Inspecting while original exists MUST report Conflict (never silently overwrite)
        val conflictInspect = backupRepo.inspectImportFile(exportFile)
        assertTrue(conflictInspect is BackupOperationResult.Conflict)
        val preview = (conflictInspect as BackupOperationResult.Conflict).preview
        assertTrue(preview.hasConflict)
        assertTrue(preview.conflictByPackageName)

        // Abort policy must keep original untouched
        val aborted = backupRepo.importFromStagedPreview(preview, ImportConflictPolicy.ABORT)
        assertTrue(aborted is BackupOperationResult.Conflict)
        assertEquals(1, database.projectDao().getAllProjects().size)

        // Importing as a new copy must assign new storageId, unique packageName, intact data & media
        val copyRes = backupRepo.importFromStagedPreview(preview, ImportConflictPolicy.IMPORT_AS_NEW_COPY)
        assertTrue(copyRes is BackupOperationResult.Success)
        val imported = (copyRes as BackupOperationResult.Success).data
        assertNotEquals(fixture.projectId, imported.id)
        assertNotEquals(fixture.storageId, imported.storageId)
        assertNotEquals("com.barnamehsaz.p6export", imported.packageName)

        val importedIntegrity = integrityChecker.inspectProject(imported.id)
        assertNotNull(importedIntegrity)
        assertTrue("Imported copy media should be healthy: $importedIntegrity", importedIntegrity!!.isHealthy)
        assertEquals(3, actionRepo.getActionsForProject(imported.id).size)

        // Original project remains untouched
        assertNotNull(projectRepo.getProjectById(fixture.projectId))
        exportFile.delete()
    }

    @Test
    fun `corrupted truncated and zip slip archives are rejected safely`() = runTest {
        // 1. Zip-slip path traversal archive
        val slipFile = File(context.cacheDir, "zip_slip.bsz")
        ZipOutputStream(FileOutputStream(slipFile)).use { zip ->
            zip.putNextEntry(ZipEntry("../evil.txt"))
            zip.write("boom".toByteArray())
            zip.closeEntry()
        }
        val slipRes = backupRepo.inspectImportFile(slipFile)
        assertTrue(slipRes is BackupOperationResult.ValidationError)
        assertEquals(
            ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
            (slipRes as BackupOperationResult.ValidationError).error
        )

        // 2. Truncated / garbage archive
        val corruptFile = File(context.cacheDir, "corrupt.bsz")
        corruptFile.writeBytes("not-a-valid-zip-file".toByteArray())
        val corruptRes = backupRepo.inspectImportFile(corruptFile)
        assertTrue(corruptRes is BackupOperationResult.ValidationError)

        // 3. Valid backup whose content fails SHA-256 checksum after tampering
        val fixture = createRichProjectFixture("اپ دستکاری", "com.barnamehsaz.p6tamper")
        val exported = File(context.cacheDir, "tampered.bsz")
        assertTrue(backupRepo.exportProjectToFile(fixture.projectId, exported) is BackupOperationResult.Success)
        val tampered = File(context.cacheDir, "tampered_bad.bsz")
        tamperZipEntry(exported, tampered, "database/pages.json", "[]".toByteArray())

        val destDir = archiveManager.createExtractTempDir("tamper_test")
        var caughtChecksum = false
        try {
            archiveManager.extractAndValidateArchive(tampered, destDir)
        } catch (e: com.example.models.ArchiveException) {
            caughtChecksum = e.error == ArchiveValidationError.CHECKSUM_MISMATCH
        }
        assertTrue("Tampered archive must fail checksum check", caughtChecksum)

        // Existing project unaffected by failed restore attempt
        val failedRestore = backupRepo.restoreBackup(fixture.projectId, "nonexistent.bsz")
        assertTrue(failedRestore is BackupOperationResult.ValidationError)
        assertEquals(2, builderRepo.observePagesForProject(fixture.projectId).first().size)

        slipFile.delete()
        corruptFile.delete()
        exported.delete()
        tampered.delete()
    }

    @Test
    fun `media integrity checker detects all anomalies and safe cleanup preserves referenced media`() = runTest {
        val fixture = createRichProjectFixture("اپ سلامت", "com.barnamehsaz.p6integrity")
        val mediaRoot = File(fileStorage.getProjectDirectory(fixture.storageId), ProjectMediaStorage.MEDIA_DIR_NAME)
        val imagesDir = File(mediaRoot, MediaKind.IMAGE.folderName).apply { mkdirs() }

        // Add unused file
        val unusedFile = File(imagesDir, "unused_orphan.png")
        createValidPngFile(unusedFile, 0xFF00AAFF.toInt())

        // Add duplicate of unused file (identical bytes, different filename)
        val duplicateFile = File(imagesDir, "unused_duplicate.png")
        unusedFile.copyTo(duplicateFile, overwrite = true)

        // Add 0-byte corrupted file
        val emptyFile = File(imagesDir, "corrupted_zero.jpg")
        emptyFile.writeBytes(ByteArray(0))

        // Add DB action referencing missing file and invalid traversal path
        val now = System.currentTimeMillis()
        database.actionDao().insertAction(
            ElementActionEntity(
                projectId = fixture.projectId,
                sourceType = ActionSourceType.BUTTON.key,
                sourceElementId = 9991L,
                actionType = ActionType.SHOW_IMAGE.key,
                configJson = "{}",
                mediaRelativePath = "projects/${fixture.storageId}/media/images/missing_file.png",
                createdAtEpochMillis = now,
                lastModifiedEpochMillis = now
            )
        )
        database.actionDao().insertAction(
            ElementActionEntity(
                projectId = fixture.projectId,
                sourceType = ActionSourceType.BUTTON.key,
                sourceElementId = 9992L,
                actionType = ActionType.SHOW_IMAGE.key,
                configJson = "{}",
                mediaRelativePath = "../escape/secret.png",
                createdAtEpochMillis = now,
                lastModifiedEpochMillis = now
            )
        )

        val report = integrityChecker.inspectProject(fixture.projectId)!!
        assertEquals(1, report.missingFiles.size)
        assertEquals(1, report.invalidReferences.size)
        assertEquals(1, report.corruptedFiles.size)
        assertTrue(report.unusedMedia.size >= 3)
        assertTrue(report.duplicateGroups.isNotEmpty())

        // Attempt cleanup including a REFERENCED media path -> referenced path MUST survive!
        val referencedPath = fixture.imageRelativePath
        val candidates = report.unusedMedia.map { it.relativePath } + referencedPath
        val deletedCount = integrityChecker.cleanupUnusedMedia(fixture.projectId, candidates)
        assertTrue(deletedCount >= 1)
        assertNotNull(mediaStorage.resolveSafeMediaFile(fixture.storageId, referencedPath))
        assertFalse(unusedFile.exists())
    }

    @Test
    fun `project data persists cleanly across database close and reopen`() = runTest {
        val dbName = "phase6_persist_test.db"
        context.getDatabasePath(dbName).delete()

        val db1 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .addMigrations(
                AppDatabase.MIGRATION_1_2,
                AppDatabase.MIGRATION_2_3,
                AppDatabase.MIGRATION_3_4,
                AppDatabase.MIGRATION_4_5,
                AppDatabase.MIGRATION_5_6,
                AppDatabase.MIGRATION_6_7
            )
            .allowMainThreadQueries()
            .build()
        val pRepo1 = LocalProjectRepository(db1, db1.projectDao(), fileStorage)
        val bRepo1 = LocalBuilderRepository(
            db1, db1.projectDao(), db1.builderDao(), backupManager, db1.actionDao(), mediaStorage
        )
        val created = (pRepo1.createProject(
            CreateProjectRequest(
                name = "اپ ماندگار",
                packageName = "com.barnamehsaz.p6persist",
                iconKey = ProjectIconKey.STAR,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data
        val home = bRepo1.getHomePage(created.id)!!
        bRepo1.saveButton(
            SaveButtonRequest(
                projectId = created.id, pageId = home.id, name = "ماندگار", displayText = "تایید",
                backgroundColorHex = "#0F4C81", textColorHex = "#FFFFFF", textSizeSp = 15,
                widthDp = -1, heightDp = 50, cornerRadiusDp = 12,
                iconKey = ButtonIconKey.CHECK, isEnabled = true
            )
        )
        db1.close()

        val db2 = Room.databaseBuilder(context, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        val reloaded = db2.projectDao().getProjectById(created.id)
        assertNotNull(reloaded)
        assertEquals("اپ ماندگار", reloaded!!.name)
        assertEquals(1, db2.builderDao().getButtonsForProject(created.id).size)
        db2.close()
        context.getDatabasePath(dbName).delete()
    }

    private data class RichFixture(
        val projectId: Long,
        val storageId: String,
        val homePageId: Long,
        val buttonId: Long,
        val listId: Long,
        val imageRelativePath: String
    )

    private suspend fun createRichProjectFixture(name: String, packageName: String): RichFixture {
        val project = (projectRepo.createProject(
            CreateProjectRequest(
                name = name,
                packageName = packageName,
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.PRESET,
                adaptiveBgHex = "#0F4C81"
            )
        ) as ProjectOperationResult.Success).data
        val home = builderRepo.getHomePage(project.id)!!
        val secondPage = (builderRepo.savePage(
            SavePageRequest(projectId = project.id, name = "جزئیات", title = "صفحه جزئیات", iconKey = PageIconKey.INFO)
        ) as ProjectOperationResult.Success).data

        val button = createButton(project.id, home.id, "دکمه تصویر")
        val pngBytes = createValidPngBytes(0xFF0F4C81.toInt())
        val imgAsset = (actionRepo.importMediaFromStream(
            project.id, MediaKind.IMAGE, ByteArrayInputStream(pngBytes),
            "hero.png", "image/png", "png"
        ) as ProjectOperationResult.Success).data
        val vidAsset = (actionRepo.importMediaFromStream(
            project.id, MediaKind.VIDEO, ByteArrayInputStream("video-sample-data".toByteArray()),
            "intro.mp4", "video/mp4", "mp4"
        ) as ProjectOperationResult.Success).data
        val audAsset = (actionRepo.importMediaFromStream(
            project.id, MediaKind.AUDIO, ByteArrayInputStream("audio-sample-data".toByteArray()),
            "theme.mp3", "audio/mpeg", "mp3"
        ) as ProjectOperationResult.Success).data

        actionRepo.saveAction(
            SaveActionRequest(
                project.id, ActionSourceType.BUTTON, button.id,
                ActionConfig.ShowImage(imgAsset.relativePath, imgAsset.displayName, imgAsset.mimeType, imgAsset.sha256)
            )
        )

        val list = (builderRepo.saveList(
            SaveListRequest(
                projectId = project.id, pageId = secondPage.id, name = "رسانه‌ها", title = "فهرست رسانه‌ها",
                backgroundColorHex = "#FFFFFF", textColorHex = "#141C24", textSizeSp = 15,
                itemSpacingDp = 8, isEnabled = true,
                items = listOf(
                    SaveListItemInput(
                        title = "ویدیو",
                        actionConfig = ActionConfig.ShowVideo(vidAsset.relativePath, vidAsset.displayName, vidAsset.mimeType, vidAsset.sha256),
                        hasExplicitAction = true
                    ),
                    SaveListItemInput(
                        title = "موسیقی",
                        actionConfig = ActionConfig.PlayMusic(audAsset.relativePath, audAsset.displayName, audAsset.mimeType, audAsset.sha256),
                        hasExplicitAction = true
                    )
                )
            )
        ) as ProjectOperationResult.Success).data

        return RichFixture(project.id, project.storageId, home.id, button.id, list.id, imgAsset.relativePath)
    }

    private suspend fun createButton(projectId: Long, pageId: Long, name: String) =
        (builderRepo.saveButton(
            SaveButtonRequest(
                projectId = projectId, pageId = pageId, name = name, displayText = name,
                backgroundColorHex = "#0F4C81", textColorHex = "#FFFFFF", textSizeSp = 15,
                widthDp = -1, heightDp = 50, cornerRadiusDp = 12,
                iconKey = ButtonIconKey.NONE, isEnabled = true
            )
        ) as ProjectOperationResult.Success).data

    private fun createValidPngBytes(color: Int): ByteArray {
        val bmp = Bitmap.createBitmap(8, 8, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        bmp.recycle()
        return out.toByteArray()
    }

    private fun createValidPngFile(file: File, color: Int) {
        file.writeBytes(createValidPngBytes(color))
    }

    private fun readZipEntryNames(file: File): Set<String> {
        val names = mutableSetOf<String>()
        ZipInputStream(file.inputStream()).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                names.add(entry.name)
                zip.closeEntry()
            }
        }
        return names
    }

    private fun tamperZipEntry(source: File, dest: File, targetEntry: String, replacement: ByteArray) {
        ZipInputStream(source.inputStream()).use { zipIn ->
            ZipOutputStream(dest.outputStream()).use { zipOut ->
                while (true) {
                    val entry = zipIn.nextEntry ?: break
                    zipOut.putNextEntry(ZipEntry(entry.name))
                    if (entry.name == targetEntry) {
                        zipOut.write(replacement)
                    } else {
                        zipIn.copyTo(zipOut)
                    }
                    zipOut.closeEntry()
                    zipIn.closeEntry()
                }
            }
        }
    }
}
