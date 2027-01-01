package com.example.image

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import com.example.storage.ProjectFileStorage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.coroutines.coroutineContext

/**
 * Shared offline repository facade orchestrating image import, automatic conversion,
 * manual crop rendering, preview decoding, and safe temp cleanup.
 */
class ImageProcessingRepository(
    private val fileStorage: ProjectFileStorage
) {
    private val tag = "ImageProcessingRepo"

    suspend fun importImageFromUri(
        context: Context,
        sourceUri: Uri,
        stagingPrefix: String
    ): ImageOperationResult<ImportedImageResult> {
        val stagingFile = fileStorage.createStagingFile(prefix = stagingPrefix, extension = "png")
        val result = ImageImportManager.importUriToNormalizedPng(
            context = context.applicationContext,
            sourceUri = sourceUri,
            destinationFile = stagingFile,
            maxDimensionPx = MAX_IMPORT_DIMENSION_PX
        )
        if (result is ImageOperationResult.Failure) {
            stagingFile.delete()
        }
        return result
    }

    suspend fun renderAutomaticPreview(
        originalFile: File,
        backgroundHex: String,
        previewOutputPrefix: String
    ): ImageOperationResult<File> = withContext(Dispatchers.IO) {
        val outputFile = fileStorage.createStagingFile(prefix = previewOutputPrefix, extension = "png")
        try {
            coroutineContext.ensureActive()
            val decodeResult = ImageDecoderCompat.decodeFile(
                file = originalFile,
                maxDimensionPx = MAX_IMPORT_DIMENSION_PX,
                applyExif = true
            )
            when (decodeResult) {
                is ImageOperationResult.Failure -> {
                    outputFile.delete()
                    decodeResult
                }
                is ImageOperationResult.Success -> {
                    val src = decodeResult.data.bitmap
                    try {
                        coroutineContext.ensureActive()
                        val converted = AutomaticImageConverter.convertToSquare(
                            source = src,
                            outputSizePx = MASTER_OUTPUT_SIZE_PX,
                            backgroundHex = backgroundHex,
                            preserveTransparencyIfAlpha = backgroundHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)
                        )
                        try {
                            ImageImportManager.writeBitmapPngAtomically(converted, outputFile)
                        } finally {
                            if (!converted.isRecycled) converted.recycle()
                        }
                        if (!ImageImportManager.isValidImageFile(outputFile)) {
                            outputFile.delete()
                            return@withContext ImageOperationResult.Failure(
                                ImageProcessingError.PROCESSING_FAILED,
                                "Automatic preview output failed validation"
                            )
                        }
                        ImageOperationResult.Success(outputFile)
                    } finally {
                        if (!src.isRecycled) src.recycle()
                    }
                }
            }
        } catch (ce: CancellationException) {
            outputFile.delete()
            throw ce
        } catch (oom: OutOfMemoryError) {
            outputFile.delete()
            Log.e(tag, "OOM during renderAutomaticPreview", oom)
            ImageOperationResult.Failure(ImageProcessingError.OUT_OF_MEMORY, "OutOfMemoryError")
        } catch (t: Throwable) {
            outputFile.delete()
            Log.e(tag, "renderAutomaticPreview failed: ${t.javaClass.simpleName}", t)
            ImageOperationResult.Failure(ImageProcessingError.PROCESSING_FAILED, t.javaClass.simpleName)
        }
    }

    suspend fun renderManualIconPreview(
        originalFile: File,
        cropParams: IconCropParams,
        previewOutputPrefix: String = "preview"
    ): ImageOperationResult<File> = withContext(Dispatchers.IO) {
        val outputFile = fileStorage.createStagingFile(prefix = previewOutputPrefix, extension = "png")
        try {
            coroutineContext.ensureActive()
            val decodeResult = ImageDecoderCompat.decodeFile(
                file = originalFile,
                maxDimensionPx = MAX_IMPORT_DIMENSION_PX,
                applyExif = true
            )
            when (decodeResult) {
                is ImageOperationResult.Failure -> {
                    outputFile.delete()
                    decodeResult
                }
                is ImageOperationResult.Success -> {
                    val src = decodeResult.data.bitmap
                    try {
                        coroutineContext.ensureActive()
                        val rendered = ManualImageCropper.renderIcon(
                            source = src,
                            cropParams = cropParams,
                            outputSizePx = MASTER_OUTPUT_SIZE_PX
                        )
                        try {
                            ImageImportManager.writeBitmapPngAtomically(rendered, outputFile)
                        } finally {
                            if (!rendered.isRecycled) rendered.recycle()
                        }
                        if (!ImageImportManager.isValidImageFile(outputFile)) {
                            outputFile.delete()
                            return@withContext ImageOperationResult.Failure(
                                ImageProcessingError.PROCESSING_FAILED,
                                "Manual icon preview failed validation"
                            )
                        }
                        ImageOperationResult.Success(outputFile)
                    } finally {
                        if (!src.isRecycled) src.recycle()
                    }
                }
            }
        } catch (ce: CancellationException) {
            outputFile.delete()
            throw ce
        } catch (oom: OutOfMemoryError) {
            outputFile.delete()
            Log.e(tag, "OOM during renderManualIconPreview", oom)
            ImageOperationResult.Failure(ImageProcessingError.OUT_OF_MEMORY, "OutOfMemoryError")
        } catch (t: Throwable) {
            outputFile.delete()
            Log.e(tag, "renderManualIconPreview failed: ${t.javaClass.simpleName}", t)
            ImageOperationResult.Failure(ImageProcessingError.PROCESSING_FAILED, t.javaClass.simpleName)
        }
    }

    suspend fun renderManualProfilePreview(
        originalFile: File,
        cropParams: ProfileImageCropParams,
        previewOutputPrefix: String = "prof_preview"
    ): ImageOperationResult<File> = withContext(Dispatchers.IO) {
        val outputFile = fileStorage.createStagingFile(prefix = previewOutputPrefix, extension = "png")
        try {
            coroutineContext.ensureActive()
            val decodeResult = ImageDecoderCompat.decodeFile(
                file = originalFile,
                maxDimensionPx = MAX_IMPORT_DIMENSION_PX,
                applyExif = true
            )
            when (decodeResult) {
                is ImageOperationResult.Failure -> {
                    outputFile.delete()
                    decodeResult
                }
                is ImageOperationResult.Success -> {
                    val src = decodeResult.data.bitmap
                    try {
                        coroutineContext.ensureActive()
                        val rendered = ManualImageCropper.renderProfile(
                            source = src,
                            cropParams = cropParams,
                            outputSizePx = MASTER_OUTPUT_SIZE_PX
                        )
                        try {
                            ImageImportManager.writeBitmapPngAtomically(rendered, outputFile)
                        } finally {
                            if (!rendered.isRecycled) rendered.recycle()
                        }
                        if (!ImageImportManager.isValidImageFile(outputFile)) {
                            outputFile.delete()
                            return@withContext ImageOperationResult.Failure(
                                ImageProcessingError.PROCESSING_FAILED,
                                "Manual profile preview failed validation"
                            )
                        }
                        ImageOperationResult.Success(outputFile)
                    } finally {
                        if (!src.isRecycled) src.recycle()
                    }
                }
            }
        } catch (ce: CancellationException) {
            outputFile.delete()
            throw ce
        } catch (oom: OutOfMemoryError) {
            outputFile.delete()
            Log.e(tag, "OOM during renderManualProfilePreview", oom)
            ImageOperationResult.Failure(ImageProcessingError.OUT_OF_MEMORY, "OutOfMemoryError")
        } catch (t: Throwable) {
            outputFile.delete()
            Log.e(tag, "renderManualProfilePreview failed: ${t.javaClass.simpleName}", t)
            ImageOperationResult.Failure(ImageProcessingError.PROCESSING_FAILED, t.javaClass.simpleName)
        }
    }

    suspend fun decodePreviewBitmap(
        file: File,
        maxDimensionPx: Int = MASTER_OUTPUT_SIZE_PX
    ): ImageOperationResult<Bitmap> = withContext(Dispatchers.IO) {
        when (val result = ImageDecoderCompat.decodeFile(file, maxDimensionPx = maxDimensionPx, applyExif = true)) {
            is ImageOperationResult.Success -> ImageOperationResult.Success(result.data.bitmap)
            is ImageOperationResult.Failure -> result
        }
    }

    fun cleanupTempFile(path: String?) {
        fileStorage.cleanupStagingFile(path)
    }

    fun cleanupTempFile(file: File?) {
        if (file != null) {
            fileStorage.cleanupStagingFile(file.absolutePath)
        }
    }
}
