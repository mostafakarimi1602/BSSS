package com.example.apk

import android.content.Context
import android.graphics.Bitmap
import android.os.StatFs
import com.example.models.AppProject
import com.example.models.ElementAction
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.models.ProjectPage
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectIconProcessor
import com.example.storage.ProjectMediaStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.util.UUID
import java.util.zip.ZipInputStream
import kotlin.coroutines.coroutineContext

/**
 * Offline on-device APK build orchestrator.
 *
 * Uses the bundled standalone :runtime template APK (zero internet, zero Gradle daemon on device),
 * patches binary AndroidManifest.xml (AXML), injects launcher icons, serializes project pages/
 * buttons/lists/items/actions, packages media assets STORED with 4-byte alignment, signs with both
 * v1 (JAR) and v2 (APK Signature Scheme v2) using a persistent per-project PKCS#12 identity,
 * verifies the output APK on-device, and atomically exports it to Download/Barnameh Saz/.
 */
class ApkBuildEngine(
    private val context: Context,
    private val fileStorage: ProjectFileStorage,
    private val mediaStorage: ProjectMediaStorage,
    val keystoreManager: ApkKeystoreManager,
    private val outputExporter: ApkOutputExporter,
    private val templateProvider: (() -> ByteArray?)? = null
) {
    private val appContext = context.applicationContext
    private val stagingRoot = File(appContext.cacheDir, BUILD_STAGING_DIR_NAME)

    /**
     * Cleans up stale temp build directories left behind by interrupted builds or process death.
     */
    fun cleanupInterruptedBuilds(): Int {
        if (!stagingRoot.exists()) return 0
        var removed = 0
        stagingRoot.listFiles()?.forEach { child ->
            if (child.deleteRecursively()) {
                removed++
            }
        }
        return removed
    }

    fun isTemplateAvailable(): Boolean = try {
        if (templateProvider != null) {
            templateProvider.invoke()?.isNotEmpty() == true
        } else {
            appContext.assets.open(TEMPLATE_ASSET_PATH).use { it.available() > 0 }
        }
    } catch (_: Throwable) {
        false
    }

    fun queryAvailableStorageBytes(): Long? = try {
        val stat = StatFs(appContext.filesDir.absolutePath)
        if (stat.totalBytes > 0L) stat.availableBytes else null
    } catch (_: Throwable) {
        null
    }

    suspend fun validateProject(
        project: AppProject,
        config: BuildConfigSpec,
        pages: List<ProjectPage>,
        buttons: List<ProjectButton>,
        lists: List<ProjectList>,
        actions: List<ElementAction>
    ): BuildValidationReport = withContext(Dispatchers.IO) {
        val serialized = RuntimeProjectSerializer.serialize(
            project = project,
            config = config,
            pages = pages,
            buttons = buttons,
            lists = lists,
            actions = actions,
            mediaStorage = mediaStorage
        )
        val issues = serialized.issues.toMutableList()
        val templateOk = isTemplateAvailable()
        if (!templateOk) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.TEMPLATE_MISSING,
                    "قالب اجرای برنامه (barnamehsaz_runtime.apk) در بسته برنامه‌ساز یافت نشد."
                )
            )
        }
        val avail = queryAvailableStorageBytes()
        val requiredEstimate = maxOf(MIN_FREE_BYTES, serialized.totalMediaBytes * 3L + 16L * 1024L * 1024L)
        if (avail != null && avail < requiredEstimate) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.INSUFFICIENT_STORAGE,
                    "فضای ذخیره‌سازی کافی برای ساخت APK موجود نیست (نیاز تقریبی: ${formatMb(requiredEstimate)} مگابایت)."
                )
            )
        }

        BuildValidationReport(
            isValid = issues.none { it.isBlocking },
            issues = issues,
            totalMediaCount = serialized.totalMediaCount,
            validMediaCount = serialized.validMediaCount,
            missingMediaCount = serialized.missingMediaCount,
            totalMediaBytes = serialized.totalMediaBytes,
            pageCount = pages.size,
            buttonCount = buttons.size,
            listCount = lists.size,
            actionCount = actions.size,
            templateAvailable = templateOk,
            availableStorageBytes = avail
        )
    }

    suspend fun buildApk(
        project: AppProject,
        config: BuildConfigSpec,
        pages: List<ProjectPage>,
        buttons: List<ProjectButton>,
        lists: List<ProjectList>,
        actions: List<ElementAction>,
        onProgress: (stage: BuildStage, progress: Float, status: String, log: BuildLogEntry?) -> Unit
    ): Result<BuildOutputSummary> = withContext(Dispatchers.IO) {
        val workDir = File(stagingRoot, "build_${project.id}_${UUID.randomUUID()}")
        fun emit(stage: BuildStage, progress: Float, msg: String, level: BuildLogLevel = BuildLogLevel.INFO) {
            onProgress(stage, progress, msg, BuildLogEntry(stage = stage, message = msg, level = level))
        }

        try {
            emit(BuildStage.VALIDATING, 0.06f, "در حال اعتبارسنجی پروژه، پیکربندی و رسانه‌ها...")
            coroutineContext.ensureActive()

            val serialized = RuntimeProjectSerializer.serialize(
                project = project,
                config = config,
                pages = pages,
                buttons = buttons,
                lists = lists,
                actions = actions,
                mediaStorage = mediaStorage
            )
            val blocking = serialized.issues.filter { it.isBlocking }
            if (blocking.isNotEmpty()) {
                val firstErr = blocking.first().message
                emit(BuildStage.FAILED, 0.06f, firstErr, BuildLogLevel.ERROR)
                return@withContext Result.failure(IllegalStateException(firstErr))
            }

            val availBytes = queryAvailableStorageBytes()
            val requiredBytes = maxOf(MIN_FREE_BYTES, serialized.totalMediaBytes * 3L + 16L * 1024L * 1024L)
            if (availBytes != null && availBytes < requiredBytes) {
                val msg = "فضای ذخیره‌سازی کافی نیست (نیاز تقریبی: ${formatMb(requiredBytes)} مگابایت)."
                emit(BuildStage.FAILED, 0.08f, msg, BuildLogLevel.ERROR)
                return@withContext Result.failure(IOException(msg))
            }

            emit(BuildStage.PREPARING_WORKSPACE, 0.14f, "در حال آماده‌سازی فضای کاری موقت...")
            workDir.mkdirs()
            val templateBytes = loadTemplateApkBytes()
                ?: throw IOException("قالب اجرای مستقل برنامه (barnamehsaz_runtime.apk) یافت نشد.")
            coroutineContext.ensureActive()

            emit(BuildStage.PATCHING_MANIFEST, 0.25f, "در حال ویرایش دودویی AndroidManifest.xml...")
            val baseEntries = LinkedHashMap<String, ApkEntryInput>()
            ZipInputStream(templateBytes.inputStream()).use { zis ->
                while (true) {
                    val entry = zis.nextEntry ?: break
                    if (entry.isDirectory) continue
                    val name = entry.name
                    if (ApkSigner.isSignatureMetaInf(name)) continue
                    val data = zis.readBytes()
                    val isStored = name == "resources.arsc" || name.endsWith(".png")
                    val patchedBytes = if (name == "AndroidManifest.xml") {
                        AxmlPatcher.patch(
                            data,
                            AxmlPatcher.PatchRequest(
                                packageName = config.packageName.trim(),
                                versionCode = config.versionCode,
                                versionName = config.versionName.trim(),
                                appLabel = config.appName.trim()
                            )
                        )
                    } else {
                        data
                    }
                    baseEntries[name] = ApkEntryInput(
                        name = name,
                        bytes = patchedBytes,
                        stored = isStored,
                        alignBytes = 4
                    )
                    zis.closeEntry()
                }
            }
            if (!baseEntries.containsKey("AndroidManifest.xml") || !baseEntries.containsKey("classes.dex")) {
                throw IOException("ساختار قالب اجرایی APK ناقص است.")
            }
            coroutineContext.ensureActive()

            emit(BuildStage.PACKAGING_ICONS, 0.38f, "در حال جایگزینی آیکن‌های برنامه در تمام چگالی‌ها...")
            val iconReplacements = loadProjectIconBytesMap(project)
            var replacedIconsCount = 0
            for ((existingKey, existingEntry) in baseEntries.entries.toList()) {
                if (!existingKey.startsWith("res/") || !existingKey.endsWith(".png")) continue
                val densityMatch = ProjectIconProcessor.LAUNCHER_DENSITIES.firstOrNull { d ->
                    existingKey.contains(d.folderName)
                }
                if (densityMatch != null) {
                    when {
                        existingKey.endsWith("/ic_launcher.png") -> {
                            iconReplacements[densityMatch.folderName to false]?.let { pngBytes ->
                                baseEntries[existingKey] = ApkEntryInput(existingKey, pngBytes, stored = true, alignBytes = 4)
                                replacedIconsCount++
                            }
                        }
                        existingKey.endsWith("/ic_launcher_round.png") -> {
                            iconReplacements[densityMatch.folderName to true]?.let { pngBytes ->
                                baseEntries[existingKey] = ApkEntryInput(existingKey, pngBytes, stored = true, alignBytes = 4)
                                replacedIconsCount++
                            }
                        }
                    }
                } else {
                    // AGP 9+ optimizeReleaseResources shortens resource entry paths (e.g. res/8c.png).
                    // Match each template launcher PNG by its exact density size (px) and round alpha mask.
                    val spec = detectLauncherPngSpec(existingEntry.bytes)
                    if (spec != null) {
                        val (densityFolder, isRound) = spec
                        iconReplacements[densityFolder to isRound]?.let { pngBytes ->
                            baseEntries[existingKey] = ApkEntryInput(existingKey, pngBytes, stored = true, alignBytes = 4)
                            replacedIconsCount++
                        }
                    }
                }
            }
            if (replacedIconsCount == 0) {
                throw IOException("هیچ فایل آیکنی برای جایگزینی در قالب APK یافت نشد.")
            }
            coroutineContext.ensureActive()

            emit(
                BuildStage.PACKAGING_PROJECT,
                0.48f,
                "در حال بسته‌بندی ${pages.size} صفحه، ${buttons.size} دکمه، ${lists.size} فهرست و ${actions.size} عملیات..."
            )
            baseEntries[RuntimeProjectSerializer.RUNTIME_JSON_ASSET_PATH] = ApkEntryInput(
                name = RuntimeProjectSerializer.RUNTIME_JSON_ASSET_PATH,
                bytes = serialized.jsonText.toByteArray(Charsets.UTF_8),
                stored = false
            )

            emit(
                BuildStage.PACKAGING_MEDIA,
                0.60f,
                "در حال بسته‌بندی ${serialized.mediaItems.size} فایل رسانه به‌صورت آفلاین..."
            )
            for (mediaItem in serialized.mediaItems) {
                coroutineContext.ensureActive()
                val mediaBytes = mediaItem.localFile.readBytes()
                val assetEntryName = "assets/${mediaItem.assetPath}"
                baseEntries[assetEntryName] = ApkEntryInput(
                    name = assetEntryName,
                    bytes = mediaBytes,
                    stored = true, // STORED for direct streaming via AssetFileDescriptor
                    alignBytes = 4
                )
            }

            // Canonical entry ordering: resources.arsc & AndroidManifest.xml first
            val orderedEntries = baseEntries.values.sortedWith(
                compareBy(
                    {
                        when {
                            it.name == "AndroidManifest.xml" -> 0
                            it.name == "resources.arsc" -> 1
                            it.name == "classes.dex" -> 2
                            it.name.startsWith("res/") -> 3
                            it.name.startsWith("assets/barnamehsaz") -> 4
                            it.name.startsWith("assets/") -> 5
                            else -> 6
                        }
                    },
                    { it.name }
                )
            )

            emit(BuildStage.ALIGNING_ARCHIVE, 0.70f, "در حال هم‌ترازسازی ۴ بایتی فایل‌های آرشیو APK...")
            val unsignedFile = File(workDir, "unsigned.apk")
            unsignedFile.outputStream().use { out ->
                ApkZipAlignWriter.write(orderedEntries, out)
            }
            val preCheck = ApkValidator.validate(
                apkFile = unsignedFile,
                expectedConfig = config,
                expectedMediaAssets = serialized.mediaItems.map { it.assetPath },
                requireSignature = false
            )
            if (!preCheck.isValid) {
                val err = preCheck.errors.firstOrNull() ?: "اعتبارسنجی پیش از امضا ناموفق بود."
                throw IOException(err)
            }
            coroutineContext.ensureActive()

            emit(BuildStage.PREPARING_KEYSTORE, 0.78f, "در حال آماده‌سازی کلید امضای اختصاصی پروژه...")
            val signingIdentity = keystoreManager.getOrCreateIdentity(project.id, config.appName)
            coroutineContext.ensureActive()

            emit(BuildStage.SIGNING_APK, 0.85f, "در حال امضای دیجیتال APK (طرح v1 و v2)...")
            val v1Entries = ApkSigner.buildV1SignatureEntries(
                unsignedEntries = orderedEntries,
                privateKey = signingIdentity.privateKey,
                cert = signingIdentity.certificate
            )
            val entriesWithV1 = orderedEntries + v1Entries
            val signedTempApk = File(workDir, "signed.apk")
            ApkSigner.writeSignedApk(
                entriesWithV1 = entriesWithV1,
                outputFile = signedTempApk,
                privateKey = signingIdentity.privateKey,
                cert = signingIdentity.certificate
            )
            coroutineContext.ensureActive()

            emit(BuildStage.VERIFYING_APK, 0.92f, "در حال اعتبارسنجی نهایی ساختار، مانیفست و امضای دیجیتال...")
            val finalValidation = ApkValidator.validate(
                apkFile = signedTempApk,
                expectedConfig = config,
                expectedMediaAssets = serialized.mediaItems.map { it.assetPath },
                requireSignature = true
            )
            if (!finalValidation.isValid) {
                val err = finalValidation.errors.firstOrNull() ?: "اعتبارسنجی نهایی APK ناموفق بود."
                throw IOException(err)
            }
            coroutineContext.ensureActive()

            emit(BuildStage.EXPORTING_OUTPUT, 0.97f, "در حال ذخیره اتمیک خروجی در Download/Barnameh Saz...")
            val exported = outputExporter.export(
                verifiedTempApk = signedTempApk,
                projectId = project.id,
                appName = config.appName.trim(),
                versionName = config.versionName.trim()
            )
            val summary = BuildOutputSummary(
                projectId = project.id,
                appName = config.appName.trim(),
                packageName = config.packageName.trim(),
                versionName = config.versionName.trim(),
                versionCode = config.versionCode,
                outputFileName = exported.fileName,
                displayLocation = exported.displayLocation,
                exportedUriString = exported.exportedUri?.toString(),
                internalApkPath = exported.internalCopy.absolutePath,
                sizeBytes = exported.internalCopy.length(),
                signatureSha256 = finalValidation.signatureResult.signerSha256 ?: signingIdentity.info.sha256Fingerprint,
                builtAtEpochMillis = System.currentTimeMillis(),
                validationPassed = true
            )
            emit(
                BuildStage.COMPLETED,
                1.0f,
                "ساخت و امضای APK با موفقیت انجام شد: ${exported.displayLocation}",
                BuildLogLevel.SUCCESS
            )
            Result.success(summary)
        } catch (ce: CancellationException) {
            emit(BuildStage.CANCELLED, 0f, "فرایند ساخت توسط کاربر لغو شد و فایل‌های موقت پاک‌سازی شدند.", BuildLogLevel.WARNING)
            throw ce
        } catch (t: Throwable) {
            val msg = t.message ?: "خطای غیرمنتظره در ساخت APK."
            emit(BuildStage.FAILED, 0f, msg, BuildLogLevel.ERROR)
            Result.failure(t)
        } finally {
            workDir.deleteRecursively()
        }
    }

    private fun loadTemplateApkBytes(): ByteArray? = try {
        if (templateProvider != null) {
            templateProvider.invoke()
        } else {
            appContext.assets.open(TEMPLATE_ASSET_PATH).use { it.readBytes() }
        }
    } catch (_: Throwable) {
        null
    }

    private fun loadProjectIconBytesMap(project: AppProject): Map<Pair<String, Boolean>, ByteArray> {
        val out = HashMap<Pair<String, Boolean>, ByteArray>()
        val iconDir = File(fileStorage.getProjectDirectory(project.storageId), ProjectFileStorage.ICON_DIR_NAME)

        // Check generated density PNGs first
        for (density in ProjectIconProcessor.LAUNCHER_DENSITIES) {
            val sqFile = File(iconDir, "${density.folderName}/ic_launcher.png")
            val rdFile = File(iconDir, "${density.folderName}/ic_launcher_round.png")
            if (sqFile.exists() && sqFile.length() > 0L) {
                out[density.folderName to false] = sqFile.readBytes()
            }
            if (rdFile.exists() && rdFile.length() > 0L) {
                out[density.folderName to true] = rdFile.readBytes()
            }
        }

        // If any density is missing (e.g. legacy project), synthesize cleanly from preset icon
        if (out.size < ProjectIconProcessor.LAUNCHER_DENSITIES.size * 2) {
            val presetBitmap = ProjectIconProcessor.renderPresetIconBitmap(
                iconKey = project.iconKey,
                backgroundHex = project.adaptiveBgHex,
                sizePx = ProjectIconProcessor.OUTPUT_ICON_SIZE_PX
            )
            try {
                for (density in ProjectIconProcessor.LAUNCHER_DENSITIES) {
                    if (!out.containsKey(density.folderName to false)) {
                        val scaled = Bitmap.createScaledBitmap(presetBitmap, density.sizePx, density.sizePx, true)
                        try {
                            out[density.folderName to false] = bitmapToPngBytes(scaled)
                        } finally {
                            scaled.recycle()
                        }
                    }
                    if (!out.containsKey(density.folderName to true)) {
                        val round = ProjectIconProcessor.renderRoundLauncherBitmap(presetBitmap, density.sizePx)
                        try {
                            out[density.folderName to true] = bitmapToPngBytes(round)
                        } finally {
                            round.recycle()
                        }
                    }
                }
            } finally {
                presetBitmap.recycle()
            }
        }
        return out
    }

    private fun detectLauncherPngSpec(pngBytes: ByteArray): Pair<String, Boolean>? {
        return try {
            val bmp = android.graphics.BitmapFactory.decodeByteArray(pngBytes, 0, pngBytes.size)
                ?: return null
            try {
                if (bmp.width != bmp.height) return null
                val density = ProjectIconProcessor.LAUNCHER_DENSITIES.firstOrNull {
                    it.sizePx == bmp.width
                } ?: return null
                val cornerAlpha = android.graphics.Color.alpha(bmp.getPixel(0, 0))
                val isRound = cornerAlpha == 0
                density.folderName to isRound
            } finally {
                bmp.recycle()
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun bitmapToPngBytes(bitmap: Bitmap): ByteArray {
        val baos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
        return baos.toByteArray()
    }

    private fun formatMb(bytes: Long): String = "%.1f".format(bytes / (1024.0 * 1024.0))

    companion object {
        const val TEMPLATE_ASSET_PATH = "runtime_template/barnamehsaz_runtime.apk"
        private const val BUILD_STAGING_DIR_NAME = "apk_build_staging"
        private const val MIN_FREE_BYTES = 20L * 1024L * 1024L
    }
}
