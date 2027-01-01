package com.example.image

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.IOException
import java.util.UUID
import kotlin.coroutines.coroutineContext

/**
 * Safely imports images from Android Photo Picker / DocumentsUI content:// URIs in a **single
 * stream read** into app-private cache storage, eliminating multi-open failures on ephemeral
 * or cloud-backed content providers.
 */
object ImageImportManager {

    private const val TAG = "ImageImportManager"
    private const val COPY_BUFFER_BYTES = 16 * 1024

    suspend fun importUriToNormalizedPng(
        context: Context,
        sourceUri: Uri,
        destinationFile: File,
        maxDimensionPx: Int = MAX_IMPORT_DIMENSION_PX
    ): ImageOperationResult<ImportedImageResult> = withContext(Dispatchers.IO) {
        val rawTempFile = createRawTempFile(context, destinationFile)
        try {
            coroutineContext.ensureActive()

            // 1. Copy the content:// stream ONCE into a private temp file.
            val copyResult = copyUriStreamOnce(context, sourceUri, rawTempFile)
            if (copyResult is ImageOperationResult.Failure) {
                return@withContext copyResult
            }

            coroutineContext.ensureActive()

            // 2. Decode from the private local file (ImageDecoder API 28+ / BitmapFactory fallback + EXIF).
            val decodeResult = ImageDecoderCompat.decodeFile(
                file = rawTempFile,
                maxDimensionPx = maxDimensionPx,
                applyExif = true
            )
            when (decodeResult) {
                is ImageOperationResult.Failure -> {
                    Log.w(TAG, "Decode failed after single-pass copy: ${decodeResult.error} (${decodeResult.debugDetail})")
                    return@withContext decodeResult
                }
                is ImageOperationResult.Success -> {
                    val decoded = decodeResult.data
                    try {
                        coroutineContext.ensureActive()
                        // 3. Persist normalized oriented PNG atomically into staging destination.
                        writeBitmapPngAtomically(decoded.bitmap, destinationFile)
                        if (!isValidImageFile(destinationFile)) {
                            destinationFile.delete()
                            return@withContext ImageOperationResult.Failure(
                                ImageProcessingError.PROCESSING_FAILED,
                                "Normalized staging PNG failed post-write validation"
                            )
                        }
                        return@withContext ImageOperationResult.Success(
                            ImportedImageResult(
                                stagingFile = destinationFile,
                                info = decoded.info,
                                isTemporary = true
                            )
                        )
                    } finally {
                        if (!decoded.bitmap.isRecycled) {
                            decoded.bitmap.recycle()
                        }
                    }
                }
            }
        } catch (ce: CancellationException) {
            destinationFile.delete()
            throw ce
        } catch (oom: OutOfMemoryError) {
            destinationFile.delete()
            Log.e(TAG, "OutOfMemoryError during importUriToNormalizedPng", oom)
            return@withContext ImageOperationResult.Failure(
                ImageProcessingError.OUT_OF_MEMORY,
                "OutOfMemoryError"
            )
        } catch (t: Throwable) {
            destinationFile.delete()
            Log.e(TAG, "Unexpected error during importUriToNormalizedPng: ${t.javaClass.simpleName}", t)
            return@withContext ImageOperationResult.Failure(
                ImageProcessingError.PROCESSING_FAILED,
                t.javaClass.simpleName
            )
        } finally {
            rawTempFile.delete()
        }
    }

    internal fun copyUriStreamOnce(
        context: Context,
        sourceUri: Uri,
        rawTempFile: File
    ): ImageOperationResult<Long> {
        val scheme = sourceUri.scheme?.lowercase()
        if (scheme.isNullOrBlank()) {
            return ImageOperationResult.Failure(
                ImageProcessingError.INVALID_URI,
                "URI scheme is missing"
            )
        }

        val resolver = context.contentResolver
        return try {
            rawTempFile.parentFile?.mkdirs()
            var totalBytes = 0L
            val inputStream = resolver.openInputStream(sourceUri)
                ?: return ImageOperationResult.Failure(
                    ImageProcessingError.EMPTY_STREAM,
                    "ContentResolver.openInputStream returned null for scheme=$scheme"
                )

            inputStream.use { input ->
                FileOutputStream(rawTempFile).use { output ->
                    val buffer = ByteArray(COPY_BUFFER_BYTES)
                    while (true) {
                        val read = input.read(buffer)
                        if (read == -1) break
                        totalBytes += read
                        if (totalBytes > MAX_IMPORT_FILE_BYTES) {
                            return ImageOperationResult.Failure(
                                ImageProcessingError.OUT_OF_MEMORY,
                                "Source image exceeds safety limit ($MAX_IMPORT_FILE_BYTES bytes)"
                            )
                        }
                        output.write(buffer, 0, read)
                    }
                    output.flush()
                }
            }

            if (totalBytes <= 0L) {
                rawTempFile.delete()
                return ImageOperationResult.Failure(
                    ImageProcessingError.EMPTY_STREAM,
                    "Source image stream contained 0 bytes"
                )
            }
            ImageOperationResult.Success(totalBytes)
        } catch (se: SecurityException) {
            rawTempFile.delete()
            Log.w(TAG, "Permission denied opening URI: ${se.message}")
            ImageOperationResult.Failure(
                ImageProcessingError.PERMISSION_DENIED,
                "SecurityException"
            )
        } catch (fnf: FileNotFoundException) {
            rawTempFile.delete()
            Log.w(TAG, "URI target not found: ${fnf.message}")
            ImageOperationResult.Failure(
                ImageProcessingError.UNREADABLE,
                "FileNotFoundException"
            )
        } catch (ioe: IOException) {
            rawTempFile.delete()
            Log.w(TAG, "IO error copying URI stream: ${ioe.message}")
            ImageOperationResult.Failure(
                ImageProcessingError.UNREADABLE,
                "IOException"
            )
        } catch (iae: IllegalArgumentException) {
            rawTempFile.delete()
            Log.w(TAG, "Invalid URI argument: ${iae.message}")
            ImageOperationResult.Failure(
                ImageProcessingError.INVALID_URI,
                "IllegalArgumentException"
            )
        } catch (uoe: UnsupportedOperationException) {
            rawTempFile.delete()
            Log.w(TAG, "Content provider does not support reading URI: ${uoe.message}")
            ImageOperationResult.Failure(
                ImageProcessingError.UNREADABLE,
                "UnsupportedOperationException"
            )
        } catch (oom: OutOfMemoryError) {
            rawTempFile.delete()
            Log.e(TAG, "OOM copying URI stream", oom)
            ImageOperationResult.Failure(
                ImageProcessingError.OUT_OF_MEMORY,
                "OutOfMemoryError"
            )
        }
    }

    fun writeBitmapPngAtomically(bitmap: Bitmap, destination: File) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.${UUID.randomUUID()}.tmp")
        try {
            FileOutputStream(tempFile).use { output ->
                if (!bitmap.compress(Bitmap.CompressFormat.PNG, 100, output)) {
                    throw IOException("Bitmap.compress returned false")
                }
                output.flush()
            }
            if (!tempFile.exists() || tempFile.length() == 0L) {
                throw IOException("Encoded PNG temp file is empty")
            }
            replaceFileAtomically(tempFile, destination)
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun copyFileAtomically(source: File, destination: File) {
        destination.parentFile?.mkdirs()
        val tempFile = File(destination.parentFile, "${destination.name}.${UUID.randomUUID()}.tmp")
        try {
            source.copyTo(tempFile, overwrite = true)
            if (!tempFile.exists() || tempFile.length() == 0L) {
                throw IOException("Copied temp file is empty")
            }
            replaceFileAtomically(tempFile, destination)
        } catch (t: Throwable) {
            tempFile.delete()
            throw t
        }
    }

    fun replaceFileAtomically(tempFile: File, destination: File) {
        destination.parentFile?.mkdirs()
        if (tempFile.canonicalPath == destination.canonicalPath) return
        if (destination.exists()) {
            val backup = File(destination.parentFile, "${destination.name}.bak_${UUID.randomUUID()}")
            if (destination.renameTo(backup)) {
                if (tempFile.renameTo(destination)) {
                    backup.delete()
                    return
                }
                // Roll back
                backup.renameTo(destination)
            }
            // Fallback copy-then-delete if filesystem rejects rename across paths
            tempFile.copyTo(destination, overwrite = true)
            tempFile.delete()
            backup.delete()
        } else {
            if (!tempFile.renameTo(destination)) {
                tempFile.copyTo(destination, overwrite = true)
                tempFile.delete()
            }
        }
    }

    fun isValidImageFile(file: File): Boolean {
        if (!file.exists() || !file.isFile || file.length() == 0L) return false
        return ImageDecoderCompat.probeBounds(file) != null
    }

    private fun createRawTempFile(context: Context, destinationFile: File): File {
        val dir = destinationFile.parentFile ?: context.cacheDir
        dir.mkdirs()
        return File(dir, "raw_${UUID.randomUUID()}.img")
    }
}
