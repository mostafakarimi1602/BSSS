package com.example.image

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.example.storage.DensitySpec
import com.example.storage.ProjectFileStorage
import java.io.File
import java.io.IOException

/**
 * Generates the complete Android launcher icon asset suite from a **1024×1024** master square bitmap:
 * - `icon_512.png` (for UI/backup/compatibility)
 * - `icon_1024.png` (high-res master)
 * - `adaptive/foreground_432.png` (108dp @ 4x with **264px** safe zone, preserving transparency)
 * - `adaptive/ic_launcher_background.xml`
 * - `adaptive/ic_launcher.xml`
 * - `mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/ic_launcher.png` & `ic_launcher_round.png`
 */
object LauncherIconGenerator {

    const val ADAPTIVE_CANVAS_PX = 432 // 108dp @ 4x
    const val ADAPTIVE_SAFE_ZONE_PX = 264 // 66dp @ 4x
    const val ICON_1024_FILENAME = "icon_1024.png"

    val LAUNCHER_DENSITIES: List<DensitySpec> = listOf(
        DensitySpec("mipmap-mdpi", 48),
        DensitySpec("mipmap-hdpi", 72),
        DensitySpec("mipmap-xhdpi", 96),
        DensitySpec("mipmap-xxhdpi", 144),
        DensitySpec("mipmap-xxxhdpi", 192)
    )

    val ADAPTIVE_BACKGROUND_OPTIONS: List<String> = listOf(
        "#0F4C81",
        "#00796B",
        "#3949AB",
        "#C27803",
        "#2E7D32",
        "#455A64",
        "#FFFFFF",
        TRANSPARENT_BG_HEX
    )

    fun writeLauncherSuite(
        targetIconDir: File,
        master1024: Bitmap,
        adaptiveBgHex: String
    ) {
        targetIconDir.mkdirs()

        // Ensure we render from an exact 1024x1024 square master
        val normalizedMaster = if (master1024.width == MASTER_OUTPUT_SIZE_PX &&
            master1024.height == MASTER_OUTPUT_SIZE_PX
        ) {
            master1024
        } else {
            Bitmap.createScaledBitmap(master1024, MASTER_OUTPUT_SIZE_PX, MASTER_OUTPUT_SIZE_PX, true)
        }

        try {
            // High-resolution master
            val masterFile = File(targetIconDir, ICON_1024_FILENAME)
            ImageImportManager.writeBitmapPngAtomically(normalizedMaster, masterFile)

            // Backward-compatible 512px icon used by DB/UI/backups
            val square512 = Bitmap.createScaledBitmap(
                normalizedMaster,
                LEGACY_OUTPUT_SIZE_PX,
                LEGACY_OUTPUT_SIZE_PX,
                true
            )
            try {
                ImageImportManager.writeBitmapPngAtomically(
                    square512,
                    File(targetIconDir, ProjectFileStorage.ICON_512_FILENAME)
                )
            } finally {
                if (square512 !== normalizedMaster && !square512.isRecycled) {
                    square512.recycle()
                }
            }

            // Adaptive icon foreground (432px canvas, content centered in 264px safe zone)
            val adaptiveDir = File(targetIconDir, ProjectFileStorage.ADAPTIVE_DIR_NAME).apply { mkdirs() }
            val foreground = renderAdaptiveForegroundBitmap(normalizedMaster)
            try {
                ImageImportManager.writeBitmapPngAtomically(
                    foreground,
                    File(adaptiveDir, "foreground_432.png")
                )
            } finally {
                if (!foreground.isRecycled) foreground.recycle()
            }

            val fillColorXml = if (adaptiveBgHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)) {
                "#00000000"
            } else {
                normalizeHex(adaptiveBgHex)
            }
            val backgroundXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <vector xmlns:android="http://schemas.android.com/apk/res/android"
                    android:width="108dp"
                    android:height="108dp"
                    android:viewportWidth="108"
                    android:viewportHeight="108">
                    <path
                        android:fillColor="$fillColorXml"
                        android:pathData="M0,0h108v108h-108z" />
                </vector>
            """.trimIndent()
            File(adaptiveDir, "ic_launcher_background.xml").writeText(backgroundXml, Charsets.UTF_8)

            val adaptiveXml = """
                <?xml version="1.0" encoding="utf-8"?>
                <adaptive-icon xmlns:android="http://schemas.android.com/apk/res/android">
                    <background android:drawable="@drawable/ic_launcher_background" />
                    <foreground android:drawable="@drawable/ic_launcher_foreground" />
                </adaptive-icon>
            """.trimIndent()
            File(adaptiveDir, "ic_launcher.xml").writeText(adaptiveXml, Charsets.UTF_8)

            // Density buckets: mdpi (48) through xxxhdpi (192), square & round
            for (density in LAUNCHER_DENSITIES) {
                val densityDir = File(targetIconDir, density.folderName).apply { mkdirs() }
                val squareScaled = Bitmap.createScaledBitmap(
                    normalizedMaster,
                    density.sizePx,
                    density.sizePx,
                    true
                )
                try {
                    ImageImportManager.writeBitmapPngAtomically(
                        squareScaled,
                        File(densityDir, "ic_launcher.png")
                    )
                } finally {
                    if (squareScaled !== normalizedMaster && !squareScaled.isRecycled) {
                        squareScaled.recycle()
                    }
                }

                val roundScaled = renderRoundLauncherBitmap(normalizedMaster, density.sizePx)
                try {
                    ImageImportManager.writeBitmapPngAtomically(
                        roundScaled,
                        File(densityDir, "ic_launcher_round.png")
                    )
                } finally {
                    if (!roundScaled.isRecycled) roundScaled.recycle()
                }
            }

            // Validate core outputs before caller swaps staging directory
            val icon512 = File(targetIconDir, ProjectFileStorage.ICON_512_FILENAME)
            if (!ImageImportManager.isValidImageFile(icon512)) {
                throw IOException("Generated icon_512.png failed validation")
            }
            if (!ImageImportManager.isValidImageFile(File(adaptiveDir, "foreground_432.png"))) {
                throw IOException("Generated adaptive foreground_432.png failed validation")
            }
        } finally {
            if (normalizedMaster !== master1024 && !normalizedMaster.isRecycled) {
                normalizedMaster.recycle()
            }
        }
    }

    fun renderAdaptiveForegroundBitmap(squareIcon: Bitmap): Bitmap {
        val output = Bitmap.createBitmap(
            ADAPTIVE_CANVAS_PX,
            ADAPTIVE_CANVAS_PX,
            Bitmap.Config.ARGB_8888
        )
        val canvas = Canvas(output)
        canvas.drawColor(Color.TRANSPARENT)

        val margin = (ADAPTIVE_CANVAS_PX - ADAPTIVE_SAFE_ZONE_PX) / 2f
        val destRect = RectF(
            margin,
            margin,
            margin + ADAPTIVE_SAFE_ZONE_PX,
            margin + ADAPTIVE_SAFE_ZONE_PX
        )
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)

        // Preserve full alpha transparency when source carries transparent pixels.
        if (squareIcon.hasAlpha()) {
            canvas.drawBitmap(squareIcon, null, destRect, paint)
        } else {
            val cornerRadius = ADAPTIVE_SAFE_ZONE_PX * 0.16f
            val clipPath = Path().apply {
                addRoundRect(destRect, cornerRadius, cornerRadius, Path.Direction.CW)
            }
            canvas.save()
            canvas.clipPath(clipPath)
            canvas.drawBitmap(squareIcon, null, destRect, paint)
            canvas.restore()
        }
        return output
    }

    fun renderRoundLauncherBitmap(squareIcon: Bitmap, sizePx: Int): Bitmap {
        val scaled = if (squareIcon.width == sizePx && squareIcon.height == sizePx) {
            squareIcon
        } else {
            Bitmap.createScaledBitmap(squareIcon, sizePx, sizePx, true)
        }
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val radius = sizePx / 2f
        canvas.drawARGB(0, 0, 0, 0)
        canvas.drawCircle(radius, radius, radius, paint)
        paint.xfermode = PorterDuffXfermode(PorterDuff.Mode.SRC_IN)
        canvas.drawBitmap(scaled, 0f, 0f, paint)
        if (scaled !== squareIcon && !scaled.isRecycled) {
            scaled.recycle()
        }
        return output
    }

    private fun normalizeHex(hex: String): String {
        val trimmed = hex.trim()
        return if (trimmed.matches(Regex("^#[0-9A-Fa-f]{6}$"))) trimmed.uppercase() else "#0F4C81"
    }
}
