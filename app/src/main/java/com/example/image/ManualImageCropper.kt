package com.example.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import kotlin.math.max
import kotlin.math.min

/**
 * Mode 2: Shared manual crop/transform renderer for both launcher icons and profile images.
 *
 * Guarantees identical math between the live preview and the final saved 1024×1024 master.
 * Supports zoom (1x–4x), horizontal/vertical pan (-1..1), 90° rotation increments,
 * auto-fit vs edge-to-edge fill, and solid or transparent background.
 */
object ManualImageCropper {

    fun renderIcon(
        source: Bitmap,
        cropParams: IconCropParams,
        outputSizePx: Int = MASTER_OUTPUT_SIZE_PX
    ): Bitmap = renderSquare(
        source = source,
        zoom = cropParams.zoom,
        offsetXFraction = cropParams.offsetXFraction,
        offsetYFraction = cropParams.offsetYFraction,
        rotationDegrees = cropParams.rotationDegrees,
        autoFit = cropParams.autoFit,
        backgroundHex = if (cropParams.preserveTransparency) TRANSPARENT_BG_HEX else cropParams.backgroundColorHex,
        outputSizePx = outputSizePx
    )

    fun renderProfile(
        source: Bitmap,
        cropParams: ProfileImageCropParams,
        outputSizePx: Int = MASTER_OUTPUT_SIZE_PX
    ): Bitmap = renderSquare(
        source = source,
        zoom = cropParams.zoom,
        offsetXFraction = cropParams.offsetXFraction,
        offsetYFraction = cropParams.offsetYFraction,
        rotationDegrees = cropParams.rotationDegrees,
        autoFit = cropParams.autoFit,
        backgroundHex = cropParams.backgroundColorHex,
        outputSizePx = outputSizePx
    )

    fun renderSquare(
        source: Bitmap,
        zoom: Float,
        offsetXFraction: Float,
        offsetYFraction: Float,
        rotationDegrees: Int,
        autoFit: Boolean,
        backgroundHex: String,
        outputSizePx: Int = MASTER_OUTPUT_SIZE_PX
    ): Bitmap {
        val safeSize = outputSizePx.coerceAtLeast(1)
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val rotated = if (normalizedRotation != 0) {
            val rotMatrix = Matrix().apply { postRotate(normalizedRotation.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, rotMatrix, true)
        } else {
            source
        }

        return try {
            val safeZoom = zoom.coerceIn(1f, 4f)
            val safeOffsetX = offsetXFraction.coerceIn(-1f, 1f)
            val safeOffsetY = offsetYFraction.coerceIn(-1f, 1f)

            val srcW = rotated.width.toFloat().coerceAtLeast(1f)
            val srcH = rotated.height.toFloat().coerceAtLeast(1f)
            val target = safeSize.toFloat()

            val baseScale = if (autoFit) {
                min(target / srcW, target / srcH)
            } else {
                max(target / srcW, target / srcH)
            }
            val totalScale = baseScale * safeZoom
            val dispW = srcW * totalScale
            val dispH = srcH * totalScale

            // Clamp offsets so fill mode never pulls edges inward leaving empty gaps
            val maxOffsetX = max(0f, (dispW - target) / 2f)
            val maxOffsetY = max(0f, (dispH - target) / 2f)
            val left = (target - dispW) / 2f + safeOffsetX * maxOffsetX
            val top = (target - dispH) / 2f + safeOffsetY * maxOffsetY

            val output = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)
            if (backgroundHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)) {
                canvas.drawColor(Color.TRANSPARENT)
            } else {
                canvas.drawColor(AutomaticImageConverter.parseColorSafe(backgroundHex))
            }

            val matrix = Matrix().apply {
                postScale(totalScale, totalScale)
                postTranslate(left, top)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(rotated, matrix, paint)
            output
        } finally {
            if (rotated !== source && !rotated.isRecycled) {
                rotated.recycle()
            }
        }
    }
}
