package com.example.image

import android.graphics.Bitmap
import com.example.models.ProfileImageCropParams
import com.example.storage.ProjectFileStorage
import java.io.File
import java.io.IOException

/**
 * Generates profile image outputs strictly separate from launcher icons inside `media/profile/`.
 * Builds from a **1024×1024** square master bitmap and writes `profile_1024.png`,
 * `profile_512.png` (for UI/runtime compatibility), and preserves `profile_original.png`.
 */
object ProfileImageProcessor {

    const val PROFILE_1024_FILENAME = "profile_1024.png"

    fun renderMasterBitmap(
        source: Bitmap,
        cropParams: ProfileImageCropParams,
        outputSizePx: Int = MASTER_OUTPUT_SIZE_PX
    ): Bitmap = ManualImageCropper.renderProfile(
        source = source,
        cropParams = cropParams,
        outputSizePx = outputSizePx
    )

    fun writeProfileAssets(
        profileDir: File,
        originalImageFile: File,
        sourceBitmap: Bitmap,
        cropParams: ProfileImageCropParams
    ) {
        profileDir.mkdirs()

        val destOriginal = File(profileDir, ProjectFileStorage.PROFILE_ORIGINAL_FILENAME)
        val destProfile1024 = File(profileDir, PROFILE_1024_FILENAME)
        val destProfile512 = File(profileDir, ProjectFileStorage.PROFILE_512_FILENAME)

        val master1024 = renderMasterBitmap(
            source = sourceBitmap,
            cropParams = cropParams,
            outputSizePx = MASTER_OUTPUT_SIZE_PX
        )
        try {
            val profile512 = Bitmap.createScaledBitmap(
                master1024,
                LEGACY_OUTPUT_SIZE_PX,
                LEGACY_OUTPUT_SIZE_PX,
                true
            )
            try {
                // Write and validate both outputs atomically before replacing original
                val temp1024 = File(profileDir, "${PROFILE_1024_FILENAME}.pending")
                val temp512 = File(profileDir, "${ProjectFileStorage.PROFILE_512_FILENAME}.pending")
                try {
                    ImageImportManager.writeBitmapPngAtomically(master1024, temp1024)
                    ImageImportManager.writeBitmapPngAtomically(profile512, temp512)
                    if (!ImageImportManager.isValidImageFile(temp512) ||
                        !ImageImportManager.isValidImageFile(temp1024)
                    ) {
                        throw IOException("Processed profile image failed validation")
                    }
                    if (originalImageFile.canonicalPath != destOriginal.canonicalPath) {
                        ImageImportManager.copyFileAtomically(originalImageFile, destOriginal)
                    }
                    ImageImportManager.replaceFileAtomically(temp1024, destProfile1024)
                    ImageImportManager.replaceFileAtomically(temp512, destProfile512)
                } finally {
                    temp1024.delete()
                    temp512.delete()
                }
            } finally {
                if (profile512 !== master1024 && !profile512.isRecycled) {
                    profile512.recycle()
                }
            }
        } finally {
            if (!master1024.isRecycled) {
                master1024.recycle()
            }
        }
    }
}
