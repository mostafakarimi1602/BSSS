package com.example.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import kotlin.math.min

/**
 * Mode 1: Automatic square image conversion.
 *
 * Fits the complete EXIF-corrected image centered inside a square [outputSizePx]x[outputSizePx]
 * canvas (default **1024×1024**) without stretching or silently cropping any subject content.
 * Preserves alpha transparency when [backgroundHex] is [TRANSPARENT_BG_HEX] (or when
 * [preserveTransparencyIfAlpha] is true and the source carries transparency).
 */
object AutomaticImageConverter {

    const val DEFAULT_NEUTRAL_BG_HEX = "#F4F6F9"

    fun convertToSquare(
        source: Bitmap,
        outputSizePx: Int = MASTER_OUTPUT_SIZE_PX,
        backgroundHex: String = TRANSPARENT_BG_HEX,
        preserveTransparencyIfAlpha: Boolean = true,
        paddingFraction: Float = 0f,
        rotationDegrees: Int = 0
    ): Bitmap {
        val safeSize = outputSizePx.coerceAtLeast(1)
        val normalizedRotation = ((rotationDegrees % 360) + 360) % 360
        val oriented = if (normalizedRotation != 0) {
            val rotMatrix = Matrix().apply { postRotate(normalizedRotation.toFloat()) }
            Bitmap.createBitmap(source, 0, 0, source.width, source.height, rotMatrix, true)
        } else {
            source
        }

        return try {
            val output = Bitmap.createBitmap(safeSize, safeSize, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(output)

            val shouldStayTransparent =
                backgroundHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true) ||
                    (preserveTransparencyIfAlpha && oriented.hasAlpha())

            if (shouldStayTransparent && backgroundHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)) {
                canvas.drawColor(Color.TRANSPARENT)
            } else if (!backgroundHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)) {
                canvas.drawColor(parseColorSafe(backgroundHex))
            } else {
                canvas.drawColor(Color.TRANSPARENT)
            }

            val safePadding = paddingFraction.coerceIn(0f, 0.25f)
            val usableSize = safeSize.toFloat() * (1f - safePadding * 2f)
            val srcW = oriented.width.toFloat().coerceAtLeast(1f)
            val srcH = oriented.height.toFloat().coerceAtLeast(1f)

            // Fit complete image inside square without distortion or cropping
            val scale = min(usableSize / srcW, usableSize / srcH)
            val dispW = srcW * scale
            val dispH = srcH * scale
            val left = (safeSize.toFloat() - dispW) / 2f
            val top = (safeSize.toFloat() - dispH) / 2f

            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(left, top)
            }
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(oriented, matrix, paint)
            output
        } finally {
            if (oriented !== source && !oriented.isRecycled) {
                oriented.recycle()
            }
        }
    }

    fun parseColorSafe(hex: String, fallbackHex: String = "#0F4C81"): Int {
        if (hex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)) return Color.TRANSPARENT
        return try {
            Color.parseColor(hex.trim())
        } catch (_: IllegalArgumentException) {
            try {
                Color.parseColor(fallbackHex)
            } catch (_: IllegalArgumentException) {
                Color.parseColor("#0F4C81")
            }
        }
    }
}
