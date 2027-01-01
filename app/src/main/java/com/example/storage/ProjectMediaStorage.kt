package com.example.storage

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import com.example.models.ActionValidator
import com.example.models.MediaKind
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID

data class ImportedMediaAsset(
    val relativePath: String,
    val displayName: String,
    val mimeType: String?,
    val sha256: String,
    val sizeBytes: Long,
    val deduplicated: Boolean
)

class UnsupportedMediaFormatException(message: String) : IOException(message)

class ProjectMediaStorage(
    private val context: Context,
    private val fileStorage: ProjectFileStorage
) {
    private val appFilesDir: File = context.applicationContext.filesDir

    fun getMediaDirectory(storageId: String, kind: MediaKind): File =
        File(fileStorage.getProjectDirectory(storageId), "$MEDIA_DIR_NAME/${kind.folderName}")

    fun resolveSafeMediaFile(storageId: String, relativePath: String?): File? {
        if (relativePath.isNullOrBlank()) return null
        if (!ActionValidator.isSafeMediaRelativePath(relativePath)) return null
        val expectedPrefix = "${ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/$MEDIA_DIR_NAME/"
        if (!relativePath.startsWith(expectedPrefix)) return null
        return try {
            val mediaRoot = File(fileStorage.getProjectDirectory(storageId), MEDIA_DIR_NAME).canonicalFile
            val candidate = File(appFilesDir, relativePath).canonicalFile
            if (!candidate.path.startsWith(mediaRoot.path + File.separator)) {
                null
            } else {
                candidate.takeIf { it.exists() && it.isFile && it.length() > 0L }
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun importFromUri(
        storageId: String,
        kind: MediaKind,
        uri: Uri
    ): ImportedMediaAsset = withContext(Dispatchers.IO) {
        val resolver = context.contentResolver
        val mimeType = resolver.getType(uri)
        if (!ActionValidator.isSupportedMimeType(kind, mimeType)) {
            throw UnsupportedMediaFormatException("Unsupported MIME type: $mimeType")
        }

        val displayName = queryDisplayName(uri) ?: "media.${kind.defaultExtension}"
        val extension = resolveExtension(displayName, mimeType, kind)

        val stream = resolver.openInputStream(uri)
            ?: throw IOException("Unable to open selected media URI")
        stream.use { input ->
            importFromStream(
                storageId = storageId,
                kind = kind,
                inputStream = input,
                displayName = displayName,
                mimeType = mimeType,
                extension = extension
            )
        }
    }

    suspend fun importFromStream(
        storageId: String,
        kind: MediaKind,
        inputStream: InputStream,
        displayName: String,
        mimeType: String? = null,
        extension: String = kind.defaultExtension
    ): ImportedMediaAsset = withContext(Dispatchers.IO) {
        if (!ActionValidator.isSupportedMimeType(kind, mimeType)) {
            throw UnsupportedMediaFormatException("Unsupported MIME type: $mimeType")
        }

        val safeExt = extension.lowercase()
            .replace(Regex("[^a-z0-9]"), "")
            .ifBlank { kind.defaultExtension }
        val targetDir = getMediaDirectory(storageId, kind).apply { mkdirs() }
        val tempFile = File(targetDir, "import_${UUID.randomUUID()}.tmp")

        try {
            val digest = MessageDigest.getInstance("SHA-256")
            var totalBytes = 0L
            val buffer = ByteArray(DEFAULT_BUFFER_SIZE)

            tempFile.outputStream().use { out ->
                while (true) {
                    val read = inputStream.read(buffer)
                    if (read <= 0) break
                    digest.update(buffer, 0, read)
                    out.write(buffer, 0, read)
                    totalBytes += read
                }
                out.flush()
            }

            if (totalBytes <= 0L) {
                throw IOException("Imported media file is empty")
            }

            val sha256Hex = digest.digest().joinToString("") { "%02x".format(it) }
            val shortHash = sha256Hex.take(16)

            // Deduplicate if an identical SHA-256 asset already exists inside this project folder
            val existing = targetDir.listFiles { file ->
                file.isFile && !file.name.endsWith(".tmp") && file.name.startsWith("${shortHash}_")
            }?.firstOrNull { it.length() == totalBytes }

            val finalFile: File
            val deduplicated: Boolean
            if (existing != null) {
                tempFile.delete()
                finalFile = existing
                deduplicated = true
            } else {
                finalFile = File(targetDir, "${shortHash}_$totalBytes.$safeExt")
                if (!tempFile.renameTo(finalFile)) {
                    tempFile.copyTo(finalFile, overwrite = true)
                    tempFile.delete()
                }
                deduplicated = false
            }

            val relativePath =
                "${ProjectFileStorage.PROJECTS_DIR_NAME}/$storageId/$MEDIA_DIR_NAME/${kind.folderName}/${finalFile.name}"

            ImportedMediaAsset(
                relativePath = relativePath,
                displayName = displayName.ifBlank { finalFile.name },
                mimeType = mimeType,
                sha256 = sha256Hex,
                sizeBytes = totalBytes,
                deduplicated = deduplicated
            )
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    suspend fun deleteMediaFile(storageId: String, relativePath: String?): Boolean =
        withContext(Dispatchers.IO) {
            val file = resolveSafeMediaFile(storageId, relativePath) ?: return@withContext false
            file.delete()
        }

    private fun queryDisplayName(uri: Uri): String? = try {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (idx >= 0) cursor.getString(idx) else null
                } else null
            }
    } catch (_: Throwable) {
        null
    }

    private fun resolveExtension(displayName: String, mimeType: String?, kind: MediaKind): String {
        val fromName = displayName.substringAfterLast('.', missingDelimiterValue = "")
            .lowercase()
            .takeIf { it.isNotBlank() && it.length <= 6 }
        if (fromName != null) return fromName
        val fromMime = mimeType?.let { MimeTypeMap.getSingleton().getExtensionFromMimeType(it) }
        return fromMime?.takeIf { it.isNotBlank() } ?: kind.defaultExtension
    }

    companion object {
        const val MEDIA_DIR_NAME = "media"
    }
}
