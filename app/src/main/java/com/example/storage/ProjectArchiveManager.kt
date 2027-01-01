package com.example.storage

import android.content.Context
import android.net.Uri
import android.os.StatFs
import com.example.models.ActionConfig
import com.example.models.ActionConfigCodec
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.ArchiveException
import com.example.models.ArchiveManifest
import com.example.models.ArchiveValidationError
import com.example.models.BackupKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class ProjectArchivePayload(
    val project: ProjectEntity,
    val pages: List<ProjectPageEntity>,
    val buttons: List<ProjectButtonEntity>,
    val lists: List<ProjectListWithItems>,
    val actions: List<ElementActionEntity>
)

data class ParsedArchiveData(
    val manifest: ArchiveManifest,
    val projectJson: JSONObject,
    val pagesJson: JSONArray,
    val buttonsJson: JSONArray,
    val listsJson: JSONArray,
    val actionsJson: JSONArray,
    val extractedDir: File
)

class ProjectArchiveManager(
    private val context: Context,
    private val fileStorage: ProjectFileStorage
) {
    private val appFilesDir: File = context.applicationContext.filesDir
    private val importStagingDir: File = File(context.applicationContext.cacheDir, "bsz_staging")

    fun getAvailableStorageBytes(targetDir: File = appFilesDir): Long? = try {
        val dir = if (targetDir.exists()) targetDir else appFilesDir
        dir.mkdirs()
        val stat = StatFs(dir.absolutePath)
        if (stat.totalBytes > 0L) stat.availableBytes else null
    } catch (_: Throwable) {
        null
    }

    fun ensureSufficientStorage(requiredBytes: Long, targetDir: File = appFilesDir) {
        val available = getAvailableStorageBytes(targetDir) ?: return
        val safetyMargin = (requiredBytes.coerceAtLeast(1024L * 1024L) * 0.25).toLong()
            .coerceAtLeast(2L * 1024L * 1024L)
        if (available < requiredBytes + safetyMargin) {
            throw ArchiveException(
                ArchiveValidationError.INSUFFICIENT_STORAGE,
                "Insufficient free storage: required=${requiredBytes + safetyMargin}, available=$available"
            )
        }
    }

    suspend fun writeArchiveToFile(
        payload: ProjectArchivePayload,
        targetFile: File,
        backupKind: BackupKind,
        timestampMillis: Long = System.currentTimeMillis(),
        onProgress: ((Float, String) -> Unit)? = null
    ): ArchiveManifest = withContext(Dispatchers.IO) {
        targetFile.parentFile?.mkdirs()
        val tempFile = File(targetFile.parentFile, "${targetFile.name}.${UUID.randomUUID()}.tmp")
        val estimatedSize = estimateProjectAssetBytes(payload.project.storageId) + 256L * 1024L
        ensureSufficientStorage(estimatedSize, targetFile.parentFile ?: appFilesDir)

        try {
            val manifest = FileOutputStream(tempFile).use { fos ->
                writeArchiveToStream(
                    payload = payload,
                    outputStream = fos,
                    backupKind = backupKind,
                    timestampMillis = timestampMillis,
                    onProgress = onProgress
                )
            }
            if (targetFile.exists()) {
                targetFile.delete()
            }
            if (!tempFile.renameTo(targetFile)) {
                tempFile.copyTo(targetFile, overwrite = true)
                tempFile.delete()
            }
            manifest
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    suspend fun writeArchiveToUri(
        payload: ProjectArchivePayload,
        targetUri: Uri,
        backupKind: BackupKind = BackupKind.MANUAL,
        timestampMillis: Long = System.currentTimeMillis(),
        onProgress: ((Float, String) -> Unit)? = null
    ): ArchiveManifest = withContext(Dispatchers.IO) {
        val output = context.contentResolver.openOutputStream(targetUri)
            ?: throw IOException("Unable to open destination URI for archive export")
        output.use { stream ->
            writeArchiveToStream(
                payload = payload,
                outputStream = stream,
                backupKind = backupKind,
                timestampMillis = timestampMillis,
                onProgress = onProgress
            )
        }
    }

    fun writeArchiveToStream(
        payload: ProjectArchivePayload,
        outputStream: OutputStream,
        backupKind: BackupKind,
        timestampMillis: Long = System.currentTimeMillis(),
        onProgress: ((Float, String) -> Unit)? = null
    ): ArchiveManifest {
        val projectDir = fileStorage.getProjectDirectory(payload.project.storageId)
        val iconFiles = collectFilesRelative(
            baseDir = File(projectDir, ProjectFileStorage.ICON_DIR_NAME),
            entryPrefix = ENTRY_ICONS_PREFIX
        )
        val mediaFiles = collectMediaFilesForArchive(projectDir)

        val checksums = LinkedHashMap<String, String>()
        var totalUncompressed = 0L

        val projectJsonBytes = buildProjectJson(payload.project).toString(2).toByteArray(Charsets.UTF_8)
        val pagesJsonBytes = buildPagesJson(payload.pages).toString(2).toByteArray(Charsets.UTF_8)
        val buttonsJsonBytes = buildButtonsJson(payload.buttons).toString(2).toByteArray(Charsets.UTF_8)
        val listsJsonBytes = buildListsJson(payload.lists).toString(2).toByteArray(Charsets.UTF_8)
        val actionsJsonBytes = buildActionsJson(payload.actions, payload.project.storageId)
            .toString(2).toByteArray(Charsets.UTF_8)

        val totalSteps = (5 + iconFiles.size + mediaFiles.size).coerceAtLeast(1)
        var doneSteps = 0

        ZipOutputStream(BufferedOutputStream(outputStream, STREAM_BUFFER_SIZE)).use { zip ->
            zip.setLevel(Deflater.DEFAULT_COMPRESSION)

            fun writeBytesEntry(entryName: String, bytes: ByteArray) {
                validateArchiveEntryName(entryName)
                val entry = ZipEntry(entryName)
                zip.putNextEntry(entry)
                zip.write(bytes)
                zip.closeEntry()
                checksums[entryName] = sha256Hex(bytes)
                totalUncompressed += bytes.size
                doneSteps++
                onProgress?.invoke(doneSteps.toFloat() / totalSteps.toFloat(), entryName)
            }

            fun writeFileEntry(entryName: String, file: File) {
                validateArchiveEntryName(entryName)
                val entry = ZipEntry(entryName)
                val digest = MessageDigest.getInstance("SHA-256")
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                var entryBytes = 0L
                zip.putNextEntry(entry)
                FileInputStream(file).use { input ->
                    while (true) {
                        val read = input.read(buffer)
                        if (read <= 0) break
                        zip.write(buffer, 0, read)
                        digest.update(buffer, 0, read)
                        entryBytes += read
                    }
                }
                zip.closeEntry()
                checksums[entryName] = digest.digest().toHexString()
                totalUncompressed += entryBytes
                doneSteps++
                onProgress?.invoke(doneSteps.toFloat() / totalSteps.toFloat(), entryName)
            }

            writeBytesEntry(ENTRY_PROJECT_JSON, projectJsonBytes)
            writeBytesEntry(ENTRY_PAGES_JSON, pagesJsonBytes)
            writeBytesEntry(ENTRY_BUTTONS_JSON, buttonsJsonBytes)
            writeBytesEntry(ENTRY_LISTS_JSON, listsJsonBytes)
            writeBytesEntry(ENTRY_ACTIONS_JSON, actionsJsonBytes)

            iconFiles.forEach { (entryName, file) ->
                if (file.isFile) writeFileEntry(entryName, file)
            }
            mediaFiles.forEach { (entryName, file) ->
                if (file.isFile) writeFileEntry(entryName, file)
            }

            val manifest = ArchiveManifest(
                format = ARCHIVE_FORMAT_ID,
                archiveVersion = ARCHIVE_VERSION,
                dataSchemaVersion = DATA_SCHEMA_VERSION,
                appVersion = APP_VERSION_LABEL,
                createdAtEpochMillis = timestampMillis,
                backupKind = backupKind,
                projectName = payload.project.name,
                packageName = payload.project.packageName,
                storageId = payload.project.storageId,
                pagesCount = payload.pages.size,
                buttonsCount = payload.buttons.size,
                listsCount = payload.lists.size,
                actionsCount = payload.actions.size,
                mediaCount = mediaFiles.size,
                totalUncompressedBytes = totalUncompressed,
                checksums = checksums
            )

            val manifestBytes = buildManifestJson(manifest).toString(2).toByteArray(Charsets.UTF_8)
            zip.putNextEntry(ZipEntry(ENTRY_MANIFEST_JSON))
            zip.write(manifestBytes)
            zip.closeEntry()
            zip.finish()
            onProgress?.invoke(1f, ENTRY_MANIFEST_JSON)
            return manifest
        }
    }

    suspend fun copyUriToStagingFile(
        uri: Uri,
        onProgress: ((Float, String) -> Unit)? = null
    ): File = withContext(Dispatchers.IO) {
        importStagingDir.mkdirs()
        val destFile = File(importStagingDir, "import_${UUID.randomUUID()}.$ARCHIVE_EXTENSION")
        val input = context.contentResolver.openInputStream(uri)
            ?: throw ArchiveException(
                ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                "Unable to open selected archive URI"
            )
        try {
            var copied = 0L
            val buffer = ByteArray(STREAM_BUFFER_SIZE)
            input.use { src ->
                FileOutputStream(destFile).use { dst ->
                    while (true) {
                        val read = src.read(buffer)
                        if (read <= 0) break
                        copied += read
                        if (copied > MAX_ARCHIVE_UNCOMPRESSED_BYTES) {
                            throw ArchiveException(
                                ArchiveValidationError.ARCHIVE_TOO_LARGE,
                                "Archive exceeds maximum permitted size"
                            )
                        }
                        dst.write(buffer, 0, read)
                        onProgress?.invoke(0.25f, destFile.name)
                    }
                    dst.flush()
                }
            }
            if (copied == 0L) {
                throw ArchiveException(
                    ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                    "Selected archive is empty"
                )
            }
            destFile
        } catch (t: Throwable) {
            destFile.delete()
            if (t is ArchiveException) throw t
            throw ArchiveException(
                ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                "Failed reading archive stream",
                t
            )
        }
    }

    fun readManifestOnly(archiveFile: File): ArchiveManifest {
        if (!archiveFile.exists() || !archiveFile.isFile || archiveFile.length() == 0L) {
            throw ArchiveException(
                ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                "Archive file missing or empty"
            )
        }
        try {
            ZipInputStream(BufferedInputStream(FileInputStream(archiveFile), STREAM_BUFFER_SIZE)).use { zip ->
                val seenNames = mutableSetOf<String>()
                var manifestBytes: ByteArray? = null
                var entryCount = 0
                while (true) {
                    val entry = zip.nextEntry ?: break
                    entryCount++
                    if (entryCount > MAX_ARCHIVE_ENTRIES) {
                        throw ArchiveException(
                            ArchiveValidationError.ARCHIVE_TOO_LARGE,
                            "Archive contains too many entries"
                        )
                    }
                    val safeName = normalizeAndValidateEntry(entry.name)
                    if (!seenNames.add(safeName)) {
                        throw ArchiveException(
                            ArchiveValidationError.DUPLICATE_ENTRY_DETECTED,
                            "Duplicate archive entry: $safeName"
                        )
                    }
                    if (safeName == ENTRY_MANIFEST_JSON) {
                        manifestBytes = readBoundedEntryBytes(zip, MAX_JSON_ENTRY_BYTES)
                    }
                    zip.closeEntry()
                }
                val raw = manifestBytes ?: throw ArchiveException(
                    ArchiveValidationError.MISSING_REQUIRED_FILE,
                    "manifest.json is missing"
                )
                return parseManifestJson(JSONObject(raw.toString(Charsets.UTF_8)))
            }
        } catch (e: ArchiveException) {
            throw e
        } catch (t: Throwable) {
            throw ArchiveException(
                ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                "Failed to inspect archive",
                t
            )
        }
    }

    fun extractAndValidateArchive(
        archiveFile: File,
        destinationDir: File,
        onProgress: ((Float, String) -> Unit)? = null
    ): ParsedArchiveData {
        if (!archiveFile.exists() || !archiveFile.isFile || archiveFile.length() == 0L) {
            throw ArchiveException(
                ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                "Archive file missing or empty"
            )
        }

        destinationDir.deleteRecursively()
        destinationDir.mkdirs()
        val destCanonical = destinationDir.canonicalFile

        val estimatedSpace = (archiveFile.length() * 2L).coerceAtLeast(2L * 1024L * 1024L)
        ensureSufficientStorage(estimatedSpace, destinationDir)

        try {
            val extractedChecksums = mutableMapOf<String, String>()
            val seenEntries = mutableSetOf<String>()
            var entryCount = 0
            var totalExtractedBytes = 0L

            ZipInputStream(BufferedInputStream(FileInputStream(archiveFile), STREAM_BUFFER_SIZE)).use { zip ->
                val buffer = ByteArray(STREAM_BUFFER_SIZE)
                while (true) {
                    val entry = zip.nextEntry ?: break
                    if (entry.isDirectory) {
                        zip.closeEntry()
                        continue
                    }

                    entryCount++
                    if (entryCount > MAX_ARCHIVE_ENTRIES) {
                        throw ArchiveException(
                            ArchiveValidationError.ARCHIVE_TOO_LARGE,
                            "Archive exceeds maximum entry count ($MAX_ARCHIVE_ENTRIES)"
                        )
                    }

                    val safeEntryName = normalizeAndValidateEntry(entry.name)
                    if (!seenEntries.add(safeEntryName)) {
                        throw ArchiveException(
                            ArchiveValidationError.DUPLICATE_ENTRY_DETECTED,
                            "Duplicate entry detected: $safeEntryName"
                        )
                    }

                    val targetFile = File(destinationDir, safeEntryName).canonicalFile
                    if (!targetFile.path.startsWith(destCanonical.path + File.separator)) {
                        throw ArchiveException(
                            ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
                            "Entry escapes target directory: $safeEntryName"
                        )
                    }
                    targetFile.parentFile?.mkdirs()

                    val maxForEntry = if (safeEntryName.endsWith(".json")) {
                        MAX_JSON_ENTRY_BYTES
                    } else {
                        MAX_SINGLE_FILE_BYTES
                    }
                    val digest = MessageDigest.getInstance("SHA-256")
                    var entryBytes = 0L

                    FileOutputStream(targetFile).use { out ->
                        while (true) {
                            val read = zip.read(buffer)
                            if (read <= 0) break
                            entryBytes += read
                            totalExtractedBytes += read
                            if (entryBytes > maxForEntry || totalExtractedBytes > MAX_ARCHIVE_UNCOMPRESSED_BYTES) {
                                throw ArchiveException(
                                    ArchiveValidationError.ARCHIVE_TOO_LARGE,
                                    "Extracted archive exceeds safety limits"
                                )
                            }
                            out.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                        }
                        out.flush()
                    }
                    extractedChecksums[safeEntryName] = digest.digest().toHexString()
                    zip.closeEntry()
                    onProgress?.invoke(0.6f, safeEntryName)
                }
            }

            // Require all core metadata files
            val requiredEntries = listOf(
                ENTRY_MANIFEST_JSON,
                ENTRY_PROJECT_JSON,
                ENTRY_PAGES_JSON,
                ENTRY_BUTTONS_JSON,
                ENTRY_LISTS_JSON,
                ENTRY_ACTIONS_JSON
            )
            for (req in requiredEntries) {
                if (!File(destinationDir, req).exists()) {
                    throw ArchiveException(
                        ArchiveValidationError.MISSING_REQUIRED_FILE,
                        "Required archive entry missing: $req"
                    )
                }
            }

            val manifest = try {
                parseManifestJson(
                    JSONObject(File(destinationDir, ENTRY_MANIFEST_JSON).readText(Charsets.UTF_8))
                )
            } catch (e: ArchiveException) {
                throw e
            } catch (t: Throwable) {
                throw ArchiveException(
                    ArchiveValidationError.INVALID_JSON_PAYLOAD,
                    "Invalid manifest.json",
                    t
                )
            }

            // Verify every checksum declared in manifest
            for ((entryName, expectedHash) in manifest.checksums) {
                val safeName = normalizeAndValidateEntry(entryName)
                val actualHash = extractedChecksums[safeName]
                    ?: throw ArchiveException(
                        ArchiveValidationError.MISSING_REQUIRED_FILE,
                        "File listed in manifest is missing: $safeName"
                    )
                if (!actualHash.equals(expectedHash, ignoreCase = true)) {
                    throw ArchiveException(
                        ArchiveValidationError.CHECKSUM_MISMATCH,
                        "SHA-256 mismatch for entry: $safeName"
                    )
                }
            }

            val projectJson: JSONObject
            val pagesJson: JSONArray
            val buttonsJson: JSONArray
            val listsJson: JSONArray
            val actionsJson: JSONArray
            try {
                projectJson = JSONObject(File(destinationDir, ENTRY_PROJECT_JSON).readText(Charsets.UTF_8))
                pagesJson = JSONArray(File(destinationDir, ENTRY_PAGES_JSON).readText(Charsets.UTF_8))
                buttonsJson = JSONArray(File(destinationDir, ENTRY_BUTTONS_JSON).readText(Charsets.UTF_8))
                listsJson = JSONArray(File(destinationDir, ENTRY_LISTS_JSON).readText(Charsets.UTF_8))
                actionsJson = JSONArray(File(destinationDir, ENTRY_ACTIONS_JSON).readText(Charsets.UTF_8))
            } catch (t: Throwable) {
                throw ArchiveException(
                    ArchiveValidationError.INVALID_JSON_PAYLOAD,
                    "Corrupted JSON payload in archive database files",
                    t
                )
            }

            if (projectJson.optString("name", "").isBlank() ||
                projectJson.optString("packageName", "").isBlank()
            ) {
                throw ArchiveException(
                    ArchiveValidationError.INVALID_JSON_PAYLOAD,
                    "project.json is missing required fields"
                )
            }

            return ParsedArchiveData(
                manifest = manifest,
                projectJson = projectJson,
                pagesJson = pagesJson,
                buttonsJson = buttonsJson,
                listsJson = listsJson,
                actionsJson = actionsJson,
                extractedDir = destinationDir
            )
        } catch (e: ArchiveException) {
            destinationDir.deleteRecursively()
            throw e
        } catch (t: Throwable) {
            destinationDir.deleteRecursively()
            throw ArchiveException(
                ArchiveValidationError.CORRUPTED_OR_UNREADABLE,
                "Failed extracting archive",
                t
            )
        }
    }

    fun createExtractTempDir(prefix: String = "extract"): File {
        importStagingDir.mkdirs()
        return File(importStagingDir, "${prefix}_${UUID.randomUUID()}")
    }

    fun cleanupTempPath(path: String?) {
        if (path.isNullOrBlank()) return
        try {
            val file = File(path).canonicalFile
            val stagingCanonical = importStagingDir.canonicalFile
            if (file.path.startsWith(stagingCanonical.path + File.separator)) {
                if (file.isDirectory) file.deleteRecursively() else file.delete()
            }
        } catch (_: Throwable) {
            // Best-effort staging cleanup
        }
    }

    fun normalizeAndValidateEntry(rawName: String): String {
        if (rawName.isBlank() || rawName.contains('\u0000')) {
            throw ArchiveException(
                ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
                "Invalid archive entry name"
            )
        }
        val normalized = rawName.replace('\\', '/')
        if (normalized.startsWith("/") || normalized.contains(':')) {
            throw ArchiveException(
                ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
                "Absolute path not permitted in archive: $rawName"
            )
        }
        val segments = normalized.split('/')
        if (segments.any { it == ".." || it == "." || it.isEmpty() }) {
            throw ArchiveException(
                ArchiveValidationError.PATH_TRAVERSAL_DETECTED,
                "Unsafe path segment in archive entry: $rawName"
            )
        }
        return normalized
    }

    private fun validateArchiveEntryName(entryName: String) {
        normalizeAndValidateEntry(entryName)
    }

    private fun parseManifestJson(json: JSONObject): ArchiveManifest {
        val format = json.optString("format", "")
        if (format != ARCHIVE_FORMAT_ID) {
            throw ArchiveException(
                ArchiveValidationError.INVALID_FORMAT,
                "Unknown archive format: $format"
            )
        }
        val version = json.optInt("archiveVersion", -1)
        if (version <= 0 || version > ARCHIVE_VERSION) {
            throw ArchiveException(
                ArchiveValidationError.UNSUPPORTED_VERSION,
                "Unsupported archive version: $version"
            )
        }
        val checksumsObj = json.optJSONObject("checksums") ?: JSONObject()
        val checksums = LinkedHashMap<String, String>()
        val keys = checksumsObj.keys()
        while (keys.hasNext()) {
            val k = keys.next()
            checksums[k] = checksumsObj.optString(k, "")
        }

        return ArchiveManifest(
            format = format,
            archiveVersion = version,
            dataSchemaVersion = json.optInt("dataSchemaVersion", DATA_SCHEMA_VERSION),
            appVersion = json.optString("appVersion", APP_VERSION_LABEL),
            createdAtEpochMillis = json.optLong("createdAtEpochMillis", 0L),
            backupKind = BackupKind.fromKey(json.optString("backupKind", BackupKind.MANUAL.key)),
            projectName = json.optString("projectName", ""),
            packageName = json.optString("packageName", ""),
            storageId = json.optString("storageId", ""),
            pagesCount = json.optInt("pagesCount", 0),
            buttonsCount = json.optInt("buttonsCount", 0),
            listsCount = json.optInt("listsCount", 0),
            actionsCount = json.optInt("actionsCount", 0),
            mediaCount = json.optInt("mediaCount", 0),
            totalUncompressedBytes = json.optLong("totalUncompressedBytes", 0L),
            checksums = checksums
        )
    }

    private fun buildManifestJson(manifest: ArchiveManifest): JSONObject = JSONObject().apply {
        put("format", manifest.format)
        put("archiveVersion", manifest.archiveVersion)
        put("dataSchemaVersion", manifest.dataSchemaVersion)
        put("appVersion", manifest.appVersion)
        put("createdAtEpochMillis", manifest.createdAtEpochMillis)
        put("backupKind", manifest.backupKind.key)
        put("projectName", manifest.projectName)
        put("packageName", manifest.packageName)
        put("storageId", manifest.storageId)
        put("pagesCount", manifest.pagesCount)
        put("buttonsCount", manifest.buttonsCount)
        put("listsCount", manifest.listsCount)
        put("actionsCount", manifest.actionsCount)
        put("mediaCount", manifest.mediaCount)
        put("totalUncompressedBytes", manifest.totalUncompressedBytes)
        put("checksums", JSONObject().apply {
            manifest.checksums.forEach { (k, v) -> put(k, v) }
        })
    }

    private fun buildProjectJson(project: ProjectEntity): JSONObject = JSONObject().apply {
        put("id", project.id)
        put("storageId", project.storageId)
        put("name", project.name)
        put("packageName", project.packageName)
        put("iconKey", project.iconKey)
        put("iconType", project.iconType)
        put("adaptiveBgHex", project.adaptiveBgHex)
        put("hasCustomOriginalIcon", !project.originalIconPath.isNullOrBlank())
        put("hasProfileImage", !project.profileImagePath.isNullOrBlank())
        put(
            "splashConfigJson",
            com.example.models.SplashConfigCodec.toArchiveJson(
                rawJson = project.splashConfigJson,
                storageId = project.storageId
            ) ?: JSONObject.NULL
        )
        put("createdAtEpochMillis", project.createdAtEpochMillis)
        put("lastModifiedEpochMillis", project.lastModifiedEpochMillis)
        put("iconVersion", project.iconVersion)
    }

    private fun buildPagesJson(pages: List<ProjectPageEntity>): JSONArray = JSONArray().apply {
        pages.sortedWith(compareBy({ it.displayOrder }, { it.id })).forEach { page ->
            put(JSONObject().apply {
                put("id", page.id)
                put("pageKey", page.pageKey)
                put("elementId", page.elementId)
                put("name", page.name)
                put("title", page.title)
                put("iconKey", page.iconKey)
                put("displayOrder", page.displayOrder)
                put("isHomePage", page.isHomePage)
                put("createdAtEpochMillis", page.createdAtEpochMillis)
                put("lastModifiedEpochMillis", page.lastModifiedEpochMillis)
            })
        }
    }

    private fun buildButtonsJson(buttons: List<ProjectButtonEntity>): JSONArray = JSONArray().apply {
        buttons.sortedWith(compareBy({ it.pageId }, { it.displayOrder }, { it.id })).forEach { btn ->
            put(JSONObject().apply {
                put("id", btn.id)
                put("pageId", btn.pageId)
                put("elementId", btn.elementId)
                put("name", btn.name)
                put("displayText", btn.displayText)
                put("backgroundColorHex", btn.backgroundColorHex)
                put("gradientJson", btn.gradientJson ?: JSONObject.NULL)
                put("textColorHex", btn.textColorHex)
                put("textSizeSp", btn.textSizeSp)
                put("widthDp", btn.widthDp)
                put("heightDp", btn.heightDp)
                put("cornerRadiusDp", btn.cornerRadiusDp)
                put("iconKey", btn.iconKey)
                put("iconColorHex", btn.iconColorHex ?: JSONObject.NULL)
                put("isPremium", btn.isPremium)
                put("lockedBgColorHex", btn.lockedBgColorHex ?: JSONObject.NULL)
                put("lockedTextColorHex", btn.lockedTextColorHex ?: JSONObject.NULL)
                put("lockedMessage", btn.lockedMessage ?: JSONObject.NULL)
                put("targetPageKey", btn.targetPageKey ?: JSONObject.NULL)
                put("displayOrder", btn.displayOrder)
                put("isEnabled", btn.isEnabled)
                put("updatedAtEpochMillis", btn.updatedAtEpochMillis)
            })
        }
    }

    private fun buildListsJson(lists: List<ProjectListWithItems>): JSONArray = JSONArray().apply {
        lists.sortedWith(compareBy({ it.list.pageId }, { it.list.displayOrder }, { it.list.id })).forEach { rel ->
            val list = rel.list
            put(JSONObject().apply {
                put("id", list.id)
                put("pageId", list.pageId)
                put("elementId", list.elementId)
                put("name", list.name)
                put("title", list.title)
                put("backgroundColorHex", list.backgroundColorHex)
                put("gradientJson", list.gradientJson ?: JSONObject.NULL)
                put("textColorHex", list.textColorHex)
                put("textSizeSp", list.textSizeSp)
                put("itemSpacingDp", list.itemSpacingDp)
                put("isPremium", list.isPremium)
                put("lockedBgColorHex", list.lockedBgColorHex ?: JSONObject.NULL)
                put("lockedTextColorHex", list.lockedTextColorHex ?: JSONObject.NULL)
                put("lockedMessage", list.lockedMessage ?: JSONObject.NULL)
                put("displayOrder", list.displayOrder)
                put("isEnabled", list.isEnabled)
                put("updatedAtEpochMillis", list.updatedAtEpochMillis)
                put("items", JSONArray().apply {
                    rel.items.sortedBy { it.displayOrder }.forEach { item ->
                        put(JSONObject().apply {
                            put("id", item.id)
                            put("elementId", item.elementId)
                            put("title", item.title)
                            put("subtitle", item.subtitle)
                            put("displayOrder", item.displayOrder)
                        })
                    }
                })
            })
        }
    }

    private fun buildActionsJson(
        actions: List<ElementActionEntity>,
        storageId: String
    ): JSONArray = JSONArray().apply {
        val projectMediaPrefix = "${ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/${ProjectMediaStorage.MEDIA_DIR_NAME}/"
        actions.sortedBy { it.id }.forEach { action ->
            val mediaArchivePath = action.mediaRelativePath?.takeIf { it.startsWith(projectMediaPrefix) }
                ?.removePrefix("${ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/")
            val actionType = ActionType.fromKey(action.actionType)
            val normalizedConfigJson = if (actionType != null && mediaArchivePath != null) {
                val decoded = ActionConfigCodec.decode(actionType, action.configJson)
                if (decoded != null) {
                    val rewritten = when (decoded) {
                        is ActionConfig.ShowVideo -> decoded.copy(mediaRelativePath = mediaArchivePath)
                        is ActionConfig.ShowImage -> decoded.copy(mediaRelativePath = mediaArchivePath)
                        is ActionConfig.PlayMusic -> decoded.copy(mediaRelativePath = mediaArchivePath)
                        else -> decoded
                    }
                    ActionConfigCodec.encode(rewritten)
                } else {
                    action.configJson
                }
            } else {
                action.configJson
            }

            put(JSONObject().apply {
                put("id", action.id)
                put("sourceType", ActionSourceType.fromKey(action.sourceType).key)
                put("sourceElementId", action.sourceElementId)
                put("actionType", action.actionType)
                put("configJson", normalizedConfigJson)
                put("mediaArchivePath", mediaArchivePath ?: JSONObject.NULL)
                put("targetPageId", action.targetPageId ?: JSONObject.NULL)
                put("targetListId", action.targetListId ?: JSONObject.NULL)
                put("createdAtEpochMillis", action.createdAtEpochMillis)
                put("lastModifiedEpochMillis", action.lastModifiedEpochMillis)
            })
        }
    }

    private fun collectMediaFilesForArchive(projectDir: File): List<Pair<String, File>> {
        val mediaRoot = File(projectDir, ProjectMediaStorage.MEDIA_DIR_NAME)
        if (!mediaRoot.exists() || !mediaRoot.isDirectory) return emptyList()
        return collectFilesRelative(mediaRoot, ENTRY_MEDIA_PREFIX)
            .filterNot { (name, _) -> name.endsWith(".tmp") }
    }

    private fun collectFilesRelative(baseDir: File, entryPrefix: String): List<Pair<String, File>> {
        if (!baseDir.exists() || !baseDir.isDirectory) return emptyList()
        val result = mutableListOf<Pair<String, File>>()
        val baseCanonical = baseDir.canonicalPath
        baseDir.walkTopDown().forEach { file ->
            if (file.isFile && !file.name.endsWith(".tmp")) {
                val rel = file.canonicalPath.removePrefix(baseCanonical)
                    .trimStart(File.separatorChar)
                    .replace(File.separatorChar, '/')
                if (rel.isNotBlank()) {
                    result.add("$entryPrefix$rel" to file)
                }
            }
        }
        return result.sortedBy { it.first }
    }

    private fun estimateProjectAssetBytes(storageId: String): Long {
        val dir = fileStorage.getProjectDirectory(storageId)
        if (!dir.exists()) return 0L
        var total = 0L
        val backupsDir = File(dir, ProjectBackupManager.BACKUPS_DIR_NAME).canonicalPath
        dir.walkTopDown().forEach { f ->
            if (f.isFile && !f.canonicalPath.startsWith(backupsDir)) {
                total += f.length()
            }
        }
        return total
    }

    private fun readBoundedEntryBytes(input: InputStream, maxBytes: Long): ByteArray {
        val buffer = ByteArray(STREAM_BUFFER_SIZE)
        val out = java.io.ByteArrayOutputStream()
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read <= 0) break
            total += read
            if (total > maxBytes) {
                throw ArchiveException(
                    ArchiveValidationError.ARCHIVE_TOO_LARGE,
                    "Archive metadata entry exceeds limit"
                )
            }
            out.write(buffer, 0, read)
        }
        return out.toByteArray()
    }

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).toHexString()

    private fun ByteArray.toHexString(): String = joinToString("") { "%02x".format(it) }

    companion object {
        const val ARCHIVE_FORMAT_ID = "barnamehsaz-bsz"
        const val ARCHIVE_EXTENSION = "bsz"
        const val ARCHIVE_VERSION = 1
        const val DATA_SCHEMA_VERSION = 7
        const val APP_VERSION_LABEL = "1.9.0"

        const val ENTRY_MANIFEST_JSON = "manifest.json"
        const val ENTRY_PROJECT_JSON = "project.json"
        const val ENTRY_PAGES_JSON = "database/pages.json"
        const val ENTRY_BUTTONS_JSON = "database/buttons.json"
        const val ENTRY_LISTS_JSON = "database/lists.json"
        const val ENTRY_ACTIONS_JSON = "database/actions.json"
        const val ENTRY_ICONS_PREFIX = "icons/"
        const val ENTRY_MEDIA_PREFIX = "media/"

        private const val STREAM_BUFFER_SIZE = 16 * 1024
        const val MAX_ARCHIVE_ENTRIES = 2000
        const val MAX_JSON_ENTRY_BYTES = 16L * 1024L * 1024L
        const val MAX_SINGLE_FILE_BYTES = 250L * 1024L * 1024L
        const val MAX_ARCHIVE_UNCOMPRESSED_BYTES = 500L * 1024L * 1024L
    }
}
