package com.example

import android.content.ContentProvider
import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.media.ExifInterface
import android.net.Uri
import android.os.ParcelFileDescriptor
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.apk.ApkBuildEngine
import com.example.apk.ApkKeystoreManager
import com.example.apk.ApkOutputExporter
import com.example.apk.BuildConfigSpec
import com.example.data.BackupRepository
import com.example.data.CreateProjectRequest
import com.example.data.LocalBackupRepository
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.image.AutomaticImageConverter
import com.example.image.ImageDecoderCompat
import com.example.image.ImageImportManager
import com.example.image.ImageOperationResult
import com.example.image.ImageOrientationHandler
import com.example.image.ImageProcessingError
import com.example.image.ImageProcessingRepository
import com.example.image.LauncherIconGenerator
import com.example.image.MASTER_OUTPUT_SIZE_PX
import com.example.image.ManualImageCropper
import com.example.image.ProfileImageProcessor
import com.example.image.TRANSPARENT_BG_HEX
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.AppDatabase
import com.example.storage.ProjectArchiveManager
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class Phase76ImageProcessingTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var fileStorage: ProjectFileStorage
    private lateinit var mediaStorage: ProjectMediaStorage
    private lateinit var archiveManager: ProjectArchiveManager
    private lateinit var projectRepository: LocalProjectRepository
    private lateinit var backupRepository: BackupRepository
    private lateinit var imageRepo: ImageProcessingRepository

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        fileStorage = ProjectFileStorage(context)
        mediaStorage = ProjectMediaStorage(context, fileStorage)
        archiveManager = ProjectArchiveManager(context, fileStorage)
        projectRepository = LocalProjectRepository(database, database.projectDao(), fileStorage)
        backupRepository = LocalBackupRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            actionDao = database.actionDao(),
            fileStorage = fileStorage,
            archiveManager = archiveManager
        )
        imageRepo = ImageProcessingRepository(fileStorage)
    }

    @After
    fun tearDown() {
        database.close()
        File(context.cacheDir, ProjectFileStorage.STAGING_DIR_NAME).deleteRecursively()
    }

    @Test
    fun singlePassImport_opensContentResolverStreamOnlyOnce() = runBlocking {
        val sampleFile = writeColoredPng(width = 640, height = 480, color = Color.BLUE)
        val uri = Uri.parse("content://com.barnamehsaz.test.singleuse/image1")
        val openCount = AtomicInteger(0)

        val shadowResolver = shadowOf(context.contentResolver)
        shadowResolver.registerInputStream(
            uri,
            object : InputStream() {
                private val delegate = sampleFile.inputStream()
                init {
                    if (openCount.incrementAndGet() > 1) {
                        throw IOException("Stream must not be opened more than once")
                    }
                }
                override fun read(): Int = delegate.read()
                override fun read(b: ByteArray, off: Int, len: Int): Int = delegate.read(b, off, len)
                override fun close() = delegate.close()
            }
        )

        val dest = fileStorage.createStagingFile(prefix = "single_pass")
        val result = ImageImportManager.importUriToNormalizedPng(context, uri, dest)
        assertTrue("Expected single-pass import to succeed: $result", result is ImageOperationResult.Success)
        assertEquals("ContentResolver stream should be opened only once", 1, openCount.get())
        assertTrue(dest.exists() && dest.length() > 0L)
        val decoded = BitmapFactory.decodeFile(dest.absolutePath)
        assertNotNull(decoded)
        assertEquals(640, decoded.width)
        assertEquals(480, decoded.height)
    }

    @Test
    fun importSupportsJpegPngWebpAndAspectRatiosAndLargeDownsample() = runBlocking {
        val cases = listOf(
            Triple("portrait.png", Bitmap.CompressFormat.PNG, 500 to 1000),
            Triple("landscape.jpg", Bitmap.CompressFormat.JPEG, 1200 to 600),
            Triple("square.webp", Bitmap.CompressFormat.WEBP_LOSSY, 800 to 800),
            Triple("huge.jpg", Bitmap.CompressFormat.JPEG, 4096 to 2048)
        )

        for ((name, format, dims) in cases) {
            val (w, h) = dims
            val source = createBitmapWithQuadrants(w, h)
            val file = File(context.cacheDir, name)
            FileOutputStream(file).use { out ->
                source.compress(format, 90, out)
            }
            source.recycle()

            val uri = Uri.parse("content://com.barnamehsaz.test/$name")
            shadowOf(context.contentResolver).registerInputStream(uri, file.inputStream())

            val result = imageRepo.importImageFromUri(context, uri, "fmt_test")
            assertTrue("Expected $name to import cleanly, got $result", result is ImageOperationResult.Success)
            val imported = (result as ImageOperationResult.Success).data
            assertTrue("Expected max dimension <= 2048 for $name, got ${imported.info.width}x${imported.info.height}",
                maxOf(imported.info.width, imported.info.height) <= 2048)
            assertTrue(imported.stagingFile.exists() && imported.stagingFile.length() > 0L)
            imported.stagingFile.delete()
            file.delete()
        }
    }

    @Test
    fun importHandlesInvalidEmptyMissingAndUnsupportedFormats() = runBlocking {
        // 1. Invalid random bytes
        val corruptUri = Uri.parse("content://com.barnamehsaz.test/corrupt.jpg")
        shadowOf(context.contentResolver).registerInputStream(
            corruptUri,
            "not-an-image-at-all-xyz".toByteArray().inputStream()
        )
        val corruptRes = imageRepo.importImageFromUri(context, corruptUri, "bad")
        assertTrue(corruptRes is ImageOperationResult.Failure)
        assertEquals(ImageProcessingError.UNREADABLE, (corruptRes as ImageOperationResult.Failure).error)

        // 2. Empty stream (0 bytes)
        val emptyUri = Uri.parse("content://com.barnamehsaz.test/empty.png")
        shadowOf(context.contentResolver).registerInputStream(emptyUri, ByteArray(0).inputStream())
        val emptyRes = imageRepo.importImageFromUri(context, emptyUri, "empty")
        assertTrue(emptyRes is ImageOperationResult.Failure)
        assertEquals(ImageProcessingError.EMPTY_STREAM, (emptyRes as ImageOperationResult.Failure).error)

        // 3. Missing URI / null stream
        val missingUri = Uri.parse("content://com.barnamehsaz.test/missing.png")
        val missingRes = imageRepo.importImageFromUri(context, missingUri, "miss")
        assertTrue("Expected Failure for missing URI, got $missingRes", missingRes is ImageOperationResult.Failure)
        val missingError = (missingRes as ImageOperationResult.Failure).error
        assertTrue(
            "Unexpected error for missing URI: $missingRes",
            missingError in setOf(
                ImageProcessingError.EMPTY_STREAM,
                ImageProcessingError.UNREADABLE,
                ImageProcessingError.INVALID_URI
            )
        )

        // 4. Unsupported container (SVG, PDF, TIFF, AVIF)
        val svgUri = Uri.parse("content://com.barnamehsaz.test/vector.svg")
        shadowOf(context.contentResolver).registerInputStream(
            svgUri,
            "<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".toByteArray().inputStream()
        )
        val svgRes = imageRepo.importImageFromUri(context, svgUri, "svg")
        assertTrue(svgRes is ImageOperationResult.Failure)
        assertEquals(ImageProcessingError.UNSUPPORTED_FORMAT, (svgRes as ImageOperationResult.Failure).error)

        val pdfBytes = "%PDF-1.7\n".toByteArray()
        assertEquals("application/pdf", ImageDecoderCompat.sniffMimeType(pdfBytes, pdfBytes.size))
        val avifBytes = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'a'.code.toByte(), 'v'.code.toByte(), 'i'.code.toByte(), 'f'.code.toByte())
        assertEquals("image/avif", ImageDecoderCompat.sniffMimeType(avifBytes, avifBytes.size))
    }

    @Test
    fun orientationHandler_handlesAllEightExifOrientationsIncludingTransposeAndTransverse() {
        val base = Bitmap.createBitmap(100, 50, Bitmap.Config.ARGB_8888)
        // Paint top-left pixel red, bottom-right pixel blue
        base.eraseColor(Color.WHITE)
        base.setPixel(0, 0, Color.RED)
        base.setPixel(99, 49, Color.BLUE)

        val rot90 = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_ROTATE_90)
        assertEquals(50, rot90.width)
        assertEquals(100, rot90.height)

        val rot180 = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_ROTATE_180)
        assertEquals(100, rot180.width)
        assertEquals(50, rot180.height)
        assertEquals(Color.BLUE, rot180.getPixel(0, 0))

        val rot270 = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_ROTATE_270)
        assertEquals(50, rot270.width)
        assertEquals(100, rot270.height)

        val flipH = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_FLIP_HORIZONTAL)
        assertEquals(Color.RED, flipH.getPixel(99, 0))

        val flipV = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_FLIP_VERTICAL)
        assertEquals(Color.RED, flipV.getPixel(0, 49))

        val transpose = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_TRANSPOSE)
        assertEquals(50, transpose.width)
        assertEquals(100, transpose.height)

        val transverse = ImageOrientationHandler.applyOrientation(base, ExifInterface.ORIENTATION_TRANSVERSE)
        assertEquals(50, transverse.width)
        assertEquals(100, transverse.height)
    }

    @Test
    fun automaticImageConverter_creates1024SquareWithoutDistortionOrCroppingAndPreservesAlpha() {
        // Wide 2:1 opaque landscape image
        val landscape = Bitmap.createBitmap(1000, 500, Bitmap.Config.ARGB_8888)
        landscape.eraseColor(Color.RED)
        val autoOpaque = AutomaticImageConverter.convertToSquare(
            source = landscape,
            outputSizePx = MASTER_OUTPUT_SIZE_PX,
            backgroundHex = "#102030",
            preserveTransparencyIfAlpha = false
        )
        assertEquals(1024, autoOpaque.width)
        assertEquals(1024, autoOpaque.height)
        // Top & bottom letterbox margins keep background color (no cropping/stretching!)
        assertEquals(Color.parseColor("#102030"), autoOpaque.getPixel(512, 50))
        assertEquals(Color.parseColor("#102030"), autoOpaque.getPixel(512, 974))
        // Center preserves full image content
        assertEquals(Color.RED, autoOpaque.getPixel(512, 512))
        // Far left and right edges contain the image content
        assertEquals(Color.RED, autoOpaque.getPixel(10, 512))
        assertEquals(Color.RED, autoOpaque.getPixel(1014, 512))

        // Transparent PNG with solid circle center
        val transparentSrc = Bitmap.createBitmap(400, 200, Bitmap.Config.ARGB_8888)
        transparentSrc.eraseColor(Color.TRANSPARENT)
        val canvas = Canvas(transparentSrc)
        val paint = android.graphics.Paint().apply { color = Color.GREEN }
        canvas.drawCircle(200f, 100f, 60f, paint)

        val autoTrans = AutomaticImageConverter.convertToSquare(
            source = transparentSrc,
            outputSizePx = MASTER_OUTPUT_SIZE_PX,
            backgroundHex = TRANSPARENT_BG_HEX,
            preserveTransparencyIfAlpha = true
        )
        assertEquals(0, Color.alpha(autoTrans.getPixel(0, 0)))
        assertEquals(0, Color.alpha(autoTrans.getPixel(512, 50)))
        assertEquals(Color.GREEN, autoTrans.getPixel(512, 512))
    }

    @Test
    fun launcherIconGenerator_producesAllDensities1024MasterAndAdaptiveSafeZone() {
        val dir = File(context.cacheDir, "icon_suite_test").apply { deleteRecursively(); mkdirs() }
        val src = Bitmap.createBitmap(800, 400, Bitmap.Config.ARGB_8888)
        src.eraseColor(Color.TRANSPARENT)
        Canvas(src).drawColor(Color.TRANSPARENT)
        val p = android.graphics.Paint().apply { color = Color.MAGENTA }
        Canvas(src).drawRect(200f, 100f, 600f, 300f, p)

        val master = AutomaticImageConverter.convertToSquare(
            source = src,
            outputSizePx = MASTER_OUTPUT_SIZE_PX,
            backgroundHex = TRANSPARENT_BG_HEX
        )
        LauncherIconGenerator.writeLauncherSuite(dir, master, TRANSPARENT_BG_HEX)

        val icon1024 = BitmapFactory.decodeFile(File(dir, LauncherIconGenerator.ICON_1024_FILENAME).absolutePath)
        assertEquals(1024, icon1024.width)
        assertEquals(1024, icon1024.height)

        val icon512 = BitmapFactory.decodeFile(File(dir, ProjectFileStorage.ICON_512_FILENAME).absolutePath)
        assertEquals(512, icon512.width)
        assertEquals(512, icon512.height)

        val fg = BitmapFactory.decodeFile(File(dir, "adaptive/foreground_432.png").absolutePath)
        assertEquals(432, fg.width)
        assertEquals(432, fg.height)
        // Outer margin outside 264px safe zone must remain transparent
        assertEquals(0, Color.alpha(fg.getPixel(10, 10)))
        // Center holds the subject
        assertEquals(Color.MAGENTA, fg.getPixel(216, 216))

        val bgXml = File(dir, "adaptive/ic_launcher_background.xml").readText()
        assertTrue("Expected transparent adaptive background", bgXml.contains("#00000000"))

        for (density in LauncherIconGenerator.LAUNCHER_DENSITIES) {
            val sq = BitmapFactory.decodeFile(File(dir, "${density.folderName}/ic_launcher.png").absolutePath)
            val rd = BitmapFactory.decodeFile(File(dir, "${density.folderName}/ic_launcher_round.png").absolutePath)
            assertEquals(density.sizePx, sq.width)
            assertEquals(density.sizePx, sq.height)
            assertEquals(density.sizePx, rd.width)
            assertEquals(density.sizePx, rd.height)
            assertEquals("Round launcher icon corner must be transparent", 0, Color.alpha(rd.getPixel(0, 0)))
        }
        dir.deleteRecursively()
    }

    @Test
    fun manualImageCropper_supportsZoomPanRotateAndClampsFillBounds() {
        val src = createBitmapWithQuadrants(400, 200)
        // Fill mode with extreme offset must never expose empty background pixels at edges
        val filled = ManualImageCropper.renderIcon(
            source = src,
            cropParams = IconCropParams(
                zoom = 1.5f,
                offsetXFraction = 1f,
                offsetYFraction = -1f,
                rotationDegrees = 90,
                autoFit = false,
                backgroundColorHex = "#010203"
            ),
            outputSizePx = 512
        )
        assertEquals(512, filled.width)
        assertEquals(512, filled.height)
        val bg = Color.parseColor("#010203")
        assertTrue("Top-left corner must be covered by image", filled.getPixel(0, 0) != bg)
        assertTrue("Bottom-right corner must be covered by image", filled.getPixel(511, 511) != bg)

        // Preview and master match identically in color/content
        val preview = ManualImageCropper.renderProfile(
            source = src,
            cropParams = ProfileImageCropParams(zoom = 1f, rotationDegrees = 180, autoFit = true, backgroundColorHex = "#FFFFFF"),
            outputSizePx = 256
        )
        val saved = ManualImageCropper.renderProfile(
            source = src,
            cropParams = ProfileImageCropParams(zoom = 1f, rotationDegrees = 180, autoFit = true, backgroundColorHex = "#FFFFFF"),
            outputSizePx = 1024
        )
        // Sample interior quadrant centers (avoid exact 4-quadrant seam affected by bilinear filtering)
        assertEquals(preview.getPixel(64, 96), saved.getPixel(256, 384))
        assertEquals(preview.getPixel(192, 160), saved.getPixel(768, 640))
        // Letterbox margins stay white in auto-fit mode
        assertEquals(Color.WHITE, preview.getPixel(128, 24))
        assertEquals(Color.WHITE, saved.getPixel(512, 96))
    }

    @Test
    fun failedReplacementPreservesExistingIconAndProfileAndApkPackagesRealAssets() = runBlocking {
        val iconSrc = writeColoredPng(600, 600, Color.CYAN)
        val profileSrc = writeColoredPng(600, 400, Color.YELLOW)
        val corruptSrc = File(context.cacheDir, "corrupt_replace.png").apply {
            writeText("broken image bytes")
        }

        val createResult = projectRepository.createProject(
            CreateProjectRequest(
                name = "آزمایش تصاویر",
                packageName = "com.barnamehsaz.imgtest",
                iconKey = ProjectIconKey.BLOCKS,
                iconType = ProjectIconType.CUSTOM,
                adaptiveBgHex = "#0F4C81",
                stagedOriginalImagePath = iconSrc.absolutePath,
                cropParams = IconCropParams(autoFit = true, backgroundColorHex = "#0F4C81"),
                stagedProfileImagePath = profileSrc.absolutePath,
                profileCropParams = ProfileImageCropParams(autoFit = true, backgroundColorHex = "#FFFFFF")
            )
        )
        assertTrue(createResult is ProjectOperationResult.Success)
        val project = (createResult as ProjectOperationResult.Success).data

        val originalIconBytes = fileStorage.resolveProjectFile(project.iconFilePath)!!.readBytes()
        val originalProfileBytes = fileStorage.resolveProjectFile(project.profileImagePath)!!.readBytes()

        // Attempt failed profile replacement — previous profile MUST remain intact!
        val failedProfileUpdate = projectRepository.updateProjectProfileImage(
            projectId = project.id,
            stagedOriginalImagePath = corruptSrc.absolutePath,
            cropParams = ProfileImageCropParams(),
            remove = false
        )
        assertTrue(failedProfileUpdate is ProjectOperationResult.Failure)
        val afterFailProject = projectRepository.getProjectById(project.id)!!
        assertEquals(project.profileImagePath, afterFailProject.profileImagePath)
        assertTrue(originalProfileBytes.contentEquals(fileStorage.resolveProjectFile(afterFailProject.profileImagePath)!!.readBytes()))

        // Attempt failed icon replacement — previous icon MUST remain intact!
        val failedIconResult = runCatching {
            fileStorage.writeCustomIconAssets(
                storageId = project.storageId,
                originalImageFile = corruptSrc,
                cropParams = IconCropParams()
            )
        }
        assertTrue(failedIconResult.isFailure)
        assertTrue(originalIconBytes.contentEquals(fileStorage.resolveProjectFile(project.iconFilePath)!!.readBytes()))

        // Verify APK packages real processed launcher icons and profile_512.png (no cache/staging paths)
        val buildEngine = ApkBuildEngine(
            context = context,
            fileStorage = fileStorage,
            mediaStorage = mediaStorage,
            keystoreManager = ApkKeystoreManager(context),
            outputExporter = ApkOutputExporter(context)
        )
        val pages = listOf(
            com.example.models.ProjectPage(
                id = 1L,
                pageKey = "home",
                projectId = project.id,
                name = "اصلی",
                title = project.name,
                displayOrder = 0,
                isHomePage = true,
                createdAtEpochMillis = 1L,
                lastModifiedEpochMillis = 1L,
                elementId = "home_page"
            )
        )
        val buildResult = buildEngine.buildApk(
            project = project,
            config = BuildConfigSpec(project.id, project.name, project.packageName, "1.0.0", 1),
            pages = pages,
            buttons = emptyList(),
            lists = emptyList(),
            actions = emptyList()
        ) { _, _, _, _ -> }
        assertTrue("Expected APK build to succeed: $buildResult", buildResult.isSuccess)
        val apkPath = buildResult.getOrThrow().internalApkPath
        ZipFile(apkPath).use { zip ->
            val profileAssetName = "assets/${com.example.apk.RuntimeProjectSerializer.RUNTIME_MEDIA_ASSET_ROOT}/profile/profile_512.png"
            val profileEntry = zip.getEntry(profileAssetName)
            assertNotNull("Expected packaged $profileAssetName inside generated APK", profileEntry)
            val jsonText = zip.getInputStream(zip.getEntry("assets/barnamehsaz_project.json")).bufferedReader().use { it.readText() }
            assertFalse("Packaged JSON must not reference cache staging dir", jsonText.contains(ProjectFileStorage.STAGING_DIR_NAME))
            val packagedProfileBytes = zip.getInputStream(profileEntry).use { it.readBytes() }
            assertTrue("Packaged profile bytes must match saved processed file", originalProfileBytes.contentEquals(packagedProfileBytes))
        }

        // Verify backup archive preserves custom icon & profile image
        val backupRes = backupRepository.createFullBackup(project.id, com.example.models.BackupKind.MANUAL)
        assertTrue("Expected backup to succeed: $backupRes", backupRes is com.example.models.BackupOperationResult.Success)
        val backupFile = File((backupRes as com.example.models.BackupOperationResult.Success).data.absolutePath)
        assertTrue(backupFile.exists() && backupFile.length() > 0L)
        ZipFile(backupFile).use { bZip ->
            val names = bZip.entries().toList().map { it.name }
            assertTrue("Backup must include processed profile_512.png: $names", names.any { it.endsWith("profile_512.png") })
            assertTrue("Backup must include processed icon_512.png: $names", names.any { it.endsWith("icon_512.png") })
        }
    }

    private fun writeColoredPng(width: Int, height: Int, color: Int): File {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        bmp.eraseColor(color)
        val file = File.createTempFile("p76_src_", ".png", context.cacheDir)
        FileOutputStream(file).use { out ->
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        }
        bmp.recycle()
        return file
    }

    private fun createBitmapWithQuadrants(width: Int, height: Int): Bitmap {
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val halfW = width / 2f
        val halfH = height / 2f
        val paint = android.graphics.Paint()
        paint.color = Color.RED
        canvas.drawRect(0f, 0f, halfW, halfH, paint)
        paint.color = Color.GREEN
        canvas.drawRect(halfW, 0f, width.toFloat(), halfH, paint)
        paint.color = Color.BLUE
        canvas.drawRect(0f, halfH, halfW, height.toFloat(), paint)
        paint.color = Color.YELLOW
        canvas.drawRect(halfW, halfH, width.toFloat(), height.toFloat(), paint)
        return bmp
    }
}
