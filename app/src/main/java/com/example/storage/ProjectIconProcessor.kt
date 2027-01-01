package com.example.storage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import com.example.image.AutomaticImageConverter
import com.example.image.ImageDecoderCompat
import com.example.image.ImageImportManager
import com.example.image.ImageOperationResult
import com.example.image.ImageProcessingException
import com.example.image.LauncherIconGenerator
import com.example.image.LEGACY_OUTPUT_SIZE_PX
import com.example.image.ManualImageCropper
import com.example.image.MASTER_OUTPUT_SIZE_PX
import com.example.image.MAX_IMPORT_DIMENSION_PX
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectIconKey
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException

data class DensitySpec(
    val folderName: String,
    val sizePx: Int
)

/**
 * Compatibility facade delegating to the shared Phase 7.6 `com.example.image` pipeline.
 */
object ProjectIconProcessor {

    const val MAX_ORIGINAL_DIMENSION_PX = MAX_IMPORT_DIMENSION_PX
    const val OUTPUT_ICON_SIZE_PX = LEGACY_OUTPUT_SIZE_PX
    const val MASTER_ICON_SIZE_PX = MASTER_OUTPUT_SIZE_PX
    const val ADAPTIVE_CANVAS_PX = LauncherIconGenerator.ADAPTIVE_CANVAS_PX
    const val ADAPTIVE_SAFE_ZONE_PX = LauncherIconGenerator.ADAPTIVE_SAFE_ZONE_PX

    val LAUNCHER_DENSITIES: List<DensitySpec> = LauncherIconGenerator.LAUNCHER_DENSITIES

    val ADAPTIVE_BACKGROUND_OPTIONS: List<String> = LauncherIconGenerator.ADAPTIVE_BACKGROUND_OPTIONS

    suspend fun importUriToStagingFile(
        context: Context,
        sourceUri: Uri,
        destinationFile: File
    ): Result<File> = when (
        val result = ImageImportManager.importUriToNormalizedPng(
            context = context,
            sourceUri = sourceUri,
            destinationFile = destinationFile,
            maxDimensionPx = MAX_ORIGINAL_DIMENSION_PX
        )
    ) {
        is ImageOperationResult.Success -> Result.success(result.data.stagingFile)
        is ImageOperationResult.Failure -> Result.failure(
            ImageProcessingException(
                error = result.error,
                detail = result.debugDetail ?: result.error.name
            )
        )
    }

    suspend fun renderCroppedPreviewFile(
        originalFile: File,
        cropParams: IconCropParams,
        outputFile: File,
        sizePx: Int = OUTPUT_ICON_SIZE_PX
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = decodeSafeBitmap(originalFile)
                ?: throw IOException("Original icon image could not be decoded")
            try {
                val cropped = renderCroppedSquareBitmap(source, cropParams, sizePx)
                try {
                    writeBitmapPngAtomically(cropped, outputFile)
                } finally {
                    if (!cropped.isRecycled) cropped.recycle()
                }
            } finally {
                if (!source.isRecycled) source.recycle()
            }
            outputFile
        }
    }

    fun renderCroppedSquareBitmap(
        source: Bitmap,
        cropParams: IconCropParams,
        outputSizePx: Int = OUTPUT_ICON_SIZE_PX
    ): Bitmap = ManualImageCropper.renderIcon(
        source = source,
        cropParams = cropParams,
        outputSizePx = outputSizePx
    )

    suspend fun renderProfilePreviewFile(
        originalFile: File,
        cropParams: ProfileImageCropParams,
        outputFile: File,
        sizePx: Int = OUTPUT_ICON_SIZE_PX
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val source = decodeSafeBitmap(originalFile)
                ?: throw IOException("Profile image could not be decoded")
            try {
                val rendered = renderProfileSquareBitmap(source, cropParams, sizePx)
                try {
                    writeBitmapPngAtomically(rendered, outputFile)
                } finally {
                    if (!rendered.isRecycled) rendered.recycle()
                }
            } finally {
                if (!source.isRecycled) source.recycle()
            }
            outputFile
        }
    }

    fun renderProfileSquareBitmap(
        source: Bitmap,
        cropParams: ProfileImageCropParams,
        outputSizePx: Int = OUTPUT_ICON_SIZE_PX
    ): Bitmap = ManualImageCropper.renderProfile(
        source = source,
        cropParams = cropParams,
        outputSizePx = outputSizePx
    )

    fun renderAdaptiveForegroundBitmap(squareIcon: Bitmap): Bitmap =
        LauncherIconGenerator.renderAdaptiveForegroundBitmap(squareIcon)

    fun renderRoundLauncherBitmap(squareIcon: Bitmap, sizePx: Int): Bitmap =
        LauncherIconGenerator.renderRoundLauncherBitmap(squareIcon, sizePx)

    fun renderPresetIconBitmap(
        iconKey: ProjectIconKey,
        backgroundHex: String,
        sizePx: Int = OUTPUT_ICON_SIZE_PX
    ): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val bgColor = parseColorSafe(backgroundHex)
        canvas.drawColor(bgColor)

        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val s = sizePx.toFloat()
        val unit = s / 100f

        when (iconKey) {
            ProjectIconKey.BLOCKS -> {
                val r = 5f * unit
                canvas.drawRoundRect(24f * unit, 24f * unit, 47f * unit, 47f * unit, r, r, paint)
                canvas.drawRoundRect(53f * unit, 24f * unit, 76f * unit, 47f * unit, r, r, paint)
                canvas.drawRoundRect(24f * unit, 53f * unit, 47f * unit, 76f * unit, r, r, paint)
                paint.color = Color.parseColor("#F5B942")
                canvas.drawRoundRect(53f * unit, 53f * unit, 76f * unit, 76f * unit, r, r, paint)
            }
            ProjectIconKey.TOOLS -> {
                val path = Path().apply {
                    moveTo(30f * unit, 70f * unit)
                    lineTo(64f * unit, 36f * unit)
                    lineTo(72f * unit, 44f * unit)
                    lineTo(38f * unit, 78f * unit)
                    close()
                }
                canvas.drawPath(path, paint)
                canvas.drawCircle(66f * unit, 34f * unit, 13f * unit, paint)
            }
            ProjectIconKey.NOTES -> {
                val r = 6f * unit
                canvas.drawRoundRect(26f * unit, 20f * unit, 74f * unit, 80f * unit, r, r, paint)
                paint.color = bgColor
                canvas.drawRoundRect(35f * unit, 35f * unit, 65f * unit, 41f * unit, 3f * unit, 3f * unit, paint)
                canvas.drawRoundRect(35f * unit, 48f * unit, 65f * unit, 54f * unit, 3f * unit, 3f * unit, paint)
                canvas.drawRoundRect(35f * unit, 61f * unit, 55f * unit, 67f * unit, 3f * unit, 3f * unit, paint)
            }
            ProjectIconKey.SHOP -> {
                val r = 5f * unit
                canvas.drawRoundRect(24f * unit, 42f * unit, 76f * unit, 78f * unit, r, r, paint)
                val awning = Path().apply {
                    moveTo(20f * unit, 40f * unit)
                    lineTo(28f * unit, 24f * unit)
                    lineTo(72f * unit, 24f * unit)
                    lineTo(80f * unit, 40f * unit)
                    close()
                }
                canvas.drawPath(awning, paint)
                paint.color = bgColor
                canvas.drawRoundRect(41f * unit, 54f * unit, 59f * unit, 78f * unit, 3f * unit, 3f * unit, paint)
            }
            ProjectIconKey.SETTINGS -> {
                canvas.drawCircle(50f * unit, 50f * unit, 24f * unit, paint)
                for (i in 0 until 8) {
                    canvas.save()
                    canvas.rotate(i * 45f, 50f * unit, 50f * unit)
                    canvas.drawRoundRect(44f * unit, 17f * unit, 56f * unit, 30f * unit, 3f * unit, 3f * unit, paint)
                    canvas.restore()
                }
                paint.color = bgColor
                canvas.drawCircle(50f * unit, 50f * unit, 11f * unit, paint)
            }
            ProjectIconKey.STAR -> {
                val path = Path().apply {
                    moveTo(50f * unit, 20f * unit)
                    lineTo(58f * unit, 42f * unit)
                    lineTo(80f * unit, 50f * unit)
                    lineTo(58f * unit, 58f * unit)
                    lineTo(50f * unit, 80f * unit)
                    lineTo(42f * unit, 58f * unit)
                    lineTo(20f * unit, 50f * unit)
                    lineTo(42f * unit, 42f * unit)
                    close()
                }
                canvas.drawPath(path, paint)
            }
        }
        return output
    }

    fun decodeSafeBitmap(file: File, maxDimensionPx: Int = MAX_ORIGINAL_DIMENSION_PX): Bitmap? =
        when (val result = ImageDecoderCompat.decodeFile(file, maxDimensionPx, applyExif = true)) {
            is ImageOperationResult.Success -> result.data.bitmap
            is ImageOperationResult.Failure -> null
        }

    fun writeBitmapPngAtomically(bitmap: Bitmap, destination: File) {
        ImageImportManager.writeBitmapPngAtomically(bitmap, destination)
    }

    fun parseColorSafe(hex: String): Int = AutomaticImageConverter.parseColorSafe(hex)
}
