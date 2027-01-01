package com.example.image

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.media.ExifInterface
import android.os.Build
import android.util.Log
import java.io.File
import java.io.FileInputStream
import kotlin.math.max
import kotlin.math.roundToInt

data class DecodedBitmapResult(
    val bitmap: Bitmap,
    val info: DecodedImageInfo
)

object ImageDecoderCompat {

    private const val TAG = "ImageDecoderCompat"

    private val SUPPORTED_IMAGE_MIME_TYPES = setOf(
        "image/jpeg",
        "image/jpg",
        "image/png",
        "image/webp",
        "image/heif",
        "image/heic",
        "image/bmp",
        "image/x-ms-bmp",
        "image/gif"
    )

    private val UNSUPPORTED_CONTAINER_SIGNATURES = listOf(
        "image/svg+xml",
        "application/pdf",
        "image/tiff"
    )

    /**
     * Inspects image header bytes to differentiate unsupported formats (e.g. SVG, PDF, TIFF)
     * from completely corrupted/non-image streams.
     */
    fun sniffMimeType(file: File): String? {
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        val header = ByteArray(64)
        val read = try {
            FileInputStream(file).use { it.read(header) }
        } catch (_: Throwable) {
            return null
        }
        if (read <= 0) return null
        return sniffMimeType(header, read)
    }

    internal fun sniffMimeType(header: ByteArray, length: Int): String? {
        if (length >= 3 &&
            header[0] == 0xFF.toByte() &&
            header[1] == 0xD8.toByte() &&
            header[2] == 0xFF.toByte()
        ) {
            return "image/jpeg"
        }
        if (length >= 8 &&
            header[0] == 0x89.toByte() &&
            header[1] == 0x50.toByte() &&
            header[2] == 0x4E.toByte() &&
            header[3] == 0x47.toByte() &&
            header[4] == 0x0D.toByte() &&
            header[5] == 0x0A.toByte() &&
            header[6] == 0x1A.toByte() &&
            header[7] == 0x0A.toByte()
        ) {
            return "image/png"
        }
        if (length >= 12 &&
            header[0] == 'R'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == 'F'.code.toByte() &&
            header[8] == 'W'.code.toByte() &&
            header[9] == 'E'.code.toByte() &&
            header[10] == 'B'.code.toByte() &&
            header[11] == 'P'.code.toByte()
        ) {
            return "image/webp"
        }
        if (length >= 6 &&
            header[0] == 'G'.code.toByte() &&
            header[1] == 'I'.code.toByte() &&
            header[2] == 'F'.code.toByte() &&
            header[3] == '8'.code.toByte()
        ) {
            return "image/gif"
        }
        if (length >= 2 && header[0] == 'B'.code.toByte() && header[1] == 'M'.code.toByte()) {
            return "image/bmp"
        }
        if (length >= 12 &&
            header[4] == 'f'.code.toByte() &&
            header[5] == 't'.code.toByte() &&
            header[6] == 'y'.code.toByte() &&
            header[7] == 'p'.code.toByte()
        ) {
            val brand = String(header, 8, 4, Charsets.US_ASCII).lowercase()
            return when (brand) {
                "heic", "heix", "hevc", "hevx", "heim", "heis", "hevm", "hevs" -> "image/heic"
                "mif1", "msf1", "heif" -> "image/heif"
                "avif", "avis" -> "image/avif"
                else -> null
            }
        }
        if (length >= 4 &&
            ((header[0] == 'I'.code.toByte() && header[1] == 'I'.code.toByte() && header[2] == 42.toByte()) ||
                (header[0] == 'M'.code.toByte() && header[1] == 'M'.code.toByte() && header[3] == 42.toByte()))
        ) {
            return "image/tiff"
        }
        if (length >= 4 &&
            header[0] == '%'.code.toByte() &&
            header[1] == 'P'.code.toByte() &&
            header[2] == 'D'.code.toByte() &&
            header[3] == 'F'.code.toByte()
        ) {
            return "application/pdf"
        }
        val textPreview = String(header, 0, length, Charsets.UTF_8).trimStart().lowercase()
        if (textPreview.startsWith("<svg") ||
            (textPreview.startsWith("<?xml") && textPreview.contains("svg"))
        ) {
            return "image/svg+xml"
        }
        return null
    }

    /**
     * Decodes an image file safely off the main thread using ImageDecoder on API 28+ with
     * BitmapFactory bounds-first fallback on API 26–27 (or if ImageDecoder cannot handle a
     * provider/test runtime environment). Always applies EXIF orientation and returns a software
     * ARGB_8888 bitmap downsampled to fit [maxDimensionPx].
     */
    fun decodeFile(
        file: File,
        maxDimensionPx: Int = MAX_IMPORT_DIMENSION_PX,
        applyExif: Boolean = true
    ): ImageOperationResult<DecodedBitmapResult> {
        if (!file.exists() || !file.isFile) {
            return ImageOperationResult.Failure(
                ImageProcessingError.UNREADABLE,
                "Source image file does not exist or is not a file"
            )
        }
        if (file.length() == 0L) {
            return ImageOperationResult.Failure(
                ImageProcessingError.EMPTY_STREAM,
                "Source image file is empty (0 bytes)"
            )
        }

        val sniffedMime = sniffMimeType(file)
        if (sniffedMime in UNSUPPORTED_CONTAINER_SIGNATURES || sniffedMime == "image/avif") {
            return ImageOperationResult.Failure(
                ImageProcessingError.UNSUPPORTED_FORMAT,
                "Unsupported image container: $sniffedMime"
            )
        }

        // Try ImageDecoder on API 28+ first for HEIF/HEIC, modern WebP, and color-space handling.
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            when (val modern = decodeWithImageDecoder(file, maxDimensionPx, sniffedMime)) {
                is ImageOperationResult.Success -> return modern
                is ImageOperationResult.Failure -> {
                    if (modern.error == ImageProcessingError.OUT_OF_MEMORY) {
                        return modern
                    }
                    Log.w(
                        TAG,
                        "ImageDecoder failed (${modern.error}: ${modern.debugDetail}); attempting BitmapFactory fallback"
                    )
                }
            }
        }

        return decodeWithBitmapFactory(file, maxDimensionPx, applyExif, sniffedMime)
    }

    /**
     * Lightweight bounds inspection without allocating full pixel memory.
     */
    fun probeBounds(file: File): DecodedImageInfo? {
        if (!file.exists() || !file.isFile || file.length() == 0L) return null
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, options)
        if (options.outWidth <= 0 || options.outHeight <= 0) return null
        val orientation = ImageOrientationHandler.readOrientation(file)
        val swapped = ImageOrientationHandler.swapsDimensions(orientation)
        val w = if (swapped) options.outHeight else options.outWidth
        val h = if (swapped) options.outWidth else options.outHeight
        return DecodedImageInfo(
            width = w,
            height = h,
            mimeType = options.outMimeType ?: sniffMimeType(file),
            hasAlpha = false,
            exifOrientation = orientation
        )
    }

    private fun decodeWithImageDecoder(
        file: File,
        maxDimensionPx: Int,
        sniffedMime: String?
    ): ImageOperationResult<DecodedBitmapResult> {
        return try {
            var reportedMime: String? = sniffedMime
            var sourceW = 0
            var sourceH = 0
            val source = ImageDecoder.createSource(file)
            val bitmap = ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
                decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                decoder.isMutableRequired = true
                reportedMime = info.mimeType.ifBlank { sniffedMime }
                sourceW = info.size.width
                sourceH = info.size.height
                if (sourceW > maxDimensionPx || sourceH > maxDimensionPx) {
                    val ratio = maxDimensionPx.toFloat() / max(sourceW, sourceH).toFloat()
                    val targetW = (sourceW * ratio).roundToInt().coerceAtLeast(1)
                    val targetH = (sourceH * ratio).roundToInt().coerceAtLeast(1)
                    decoder.setTargetSize(targetW, targetH)
                }
            }

            if (bitmap.width <= 0 || bitmap.height <= 0) {
                bitmap.recycle()
                return ImageOperationResult.Failure(
                    ImageProcessingError.UNREADABLE,
                    "ImageDecoder returned empty bitmap"
                )
            }

            val orientation = ImageOrientationHandler.readOrientation(file)
            val hasAlpha = bitmap.hasAlpha()
            val normalized = if (bitmap.config != Bitmap.Config.ARGB_8888) {
                val copy = bitmap.copy(Bitmap.Config.ARGB_8888, true)
                if (copy != null) {
                    bitmap.recycle()
                    copy
                } else {
                    bitmap
                }
            } else {
                bitmap
            }

            val finalBitmap = scaleDownIfNeeded(normalized, maxDimensionPx)
            if (finalBitmap !== normalized) {
                normalized.recycle()
            }

            ImageOperationResult.Success(
                DecodedBitmapResult(
                    bitmap = finalBitmap,
                    info = DecodedImageInfo(
                        width = finalBitmap.width,
                        height = finalBitmap.height,
                        mimeType = reportedMime,
                        hasAlpha = hasAlpha || finalBitmap.hasAlpha(),
                        exifOrientation = orientation
                    )
                )
            )
        } catch (oom: OutOfMemoryError) {
            Log.e(TAG, "OOM in ImageDecoder", oom)
            ImageOperationResult.Failure(
                ImageProcessingError.OUT_OF_MEMORY,
                "OutOfMemoryError during ImageDecoder decode"
            )
        } catch (t: ImageDecoder.DecodeException) {
            val errorType = when (t.error) {
                ImageDecoder.DecodeException.SOURCE_INCOMPLETE -> ImageProcessingError.UNREADABLE
                ImageDecoder.DecodeException.SOURCE_MALFORMED_DATA -> {
                    if (sniffedMime != null && sniffedMime !in SUPPORTED_IMAGE_MIME_TYPES) {
                        ImageProcessingError.UNSUPPORTED_FORMAT
                    } else {
                        ImageProcessingError.UNREADABLE
                    }
                }
                else -> {
                    if (sniffedMime == "image/heic" || sniffedMime == "image/heif") {
                        ImageProcessingError.UNSUPPORTED_FORMAT
                    } else {
                        ImageProcessingError.UNREADABLE
                    }
                }
            }
            Log.w(TAG, "ImageDecoder.DecodeException error=${t.error} mime=$sniffedMime")
            ImageOperationResult.Failure(errorType, "DecodeException(${t.error})")
        } catch (t: Throwable) {
            Log.w(TAG, "ImageDecoder unexpected failure: ${t.javaClass.simpleName}: ${t.message}")
            ImageOperationResult.Failure(
                ImageProcessingError.UNREADABLE,
                t.javaClass.simpleName
            )
        }
    }

    private fun decodeWithBitmapFactory(
        file: File,
        maxDimensionPx: Int,
        applyExif: Boolean,
        sniffedMime: String?
    ): ImageOperationResult<DecodedBitmapResult> {
        return try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                val error = if (sniffedMime == "image/heic" || sniffedMime == "image/heif") {
                    ImageProcessingError.UNSUPPORTED_FORMAT
                } else if (sniffedMime != null && sniffedMime !in SUPPORTED_IMAGE_MIME_TYPES) {
                    ImageProcessingError.UNSUPPORTED_FORMAT
                } else {
                    ImageProcessingError.UNREADABLE
                }
                return ImageOperationResult.Failure(
                    error,
                    "BitmapFactory bounds decode failed (mime=$sniffedMime, outMime=${bounds.outMimeType})"
                )
            }

            val sampleSize = calculateInSampleSize(
                bounds.outWidth,
                bounds.outHeight,
                maxDimensionPx,
                maxDimensionPx
            )
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            val raw = BitmapFactory.decodeFile(file.absolutePath, decodeOptions)
                ?: return ImageOperationResult.Failure(
                    if (sniffedMime == "image/heic" || sniffedMime == "image/heif") {
                        ImageProcessingError.UNSUPPORTED_FORMAT
                    } else {
                        ImageProcessingError.UNREADABLE
                    },
                    "BitmapFactory decode returned null"
                )

            val orientation = if (applyExif) {
                ImageOrientationHandler.readOrientation(file)
            } else {
                ExifInterface.ORIENTATION_NORMAL
            }

            val oriented = if (applyExif) {
                val transformed = ImageOrientationHandler.applyOrientation(raw, orientation)
                if (transformed !== raw) raw.recycle()
                transformed
            } else {
                raw
            }

            val scaled = scaleDownIfNeeded(oriented, maxDimensionPx)
            if (scaled !== oriented) oriented.recycle()

            ImageOperationResult.Success(
                DecodedBitmapResult(
                    bitmap = scaled,
                    info = DecodedImageInfo(
                        width = scaled.width,
                        height = scaled.height,
                        mimeType = bounds.outMimeType ?: sniffedMime,
                        hasAlpha = scaled.hasAlpha(),
                        exifOrientation = orientation
                    )
                )
            )
        } catch (oom: OutOfMemoryError) {
            Log.e(TAG, "OOM in BitmapFactory", oom)
            ImageOperationResult.Failure(
                ImageProcessingError.OUT_OF_MEMORY,
                "OutOfMemoryError during BitmapFactory decode"
            )
        } catch (t: Throwable) {
            Log.e(TAG, "BitmapFactory decode failed: ${t.javaClass.simpleName}", t)
            ImageOperationResult.Failure(
                ImageProcessingError.UNREADABLE,
                t.javaClass.simpleName
            )
        }
    }

    fun calculateInSampleSize(
        width: Int,
        height: Int,
        reqWidth: Int,
        reqHeight: Int
    ): Int {
        var inSampleSize = 1
        if (height > reqHeight || width > reqWidth) {
            var halfHeight = height / 2
            var halfWidth = width / 2
            while (halfHeight / inSampleSize >= reqHeight && halfWidth / inSampleSize >= reqWidth) {
                inSampleSize *= 2
            }
        }
        return inSampleSize.coerceAtLeast(1)
    }

    fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
        val largest = max(bitmap.width, bitmap.height)
        if (largest <= maxDim) return bitmap
        val ratio = maxDim.toFloat() / largest.toFloat()
        val newW = (bitmap.width * ratio).roundToInt().coerceAtLeast(1)
        val newH = (bitmap.height * ratio).roundToInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}
