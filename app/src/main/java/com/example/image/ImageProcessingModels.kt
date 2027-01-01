package com.example.image

import androidx.annotation.StringRes
import androidx.compose.runtime.Immutable
import com.example.R
import com.example.models.IconCropParams
import com.example.models.ProfileImageCropParams
import java.io.File

const val MASTER_OUTPUT_SIZE_PX = 1024
const val LEGACY_OUTPUT_SIZE_PX = 512
const val MAX_IMPORT_DIMENSION_PX = 2048
const val MAX_IMPORT_FILE_BYTES = 48L * 1024L * 1024L // 48 MiB sanity ceiling
const val TRANSPARENT_BG_HEX = "TRANSPARENT"

enum class ImageProcessingTarget {
    LAUNCHER_ICON,
    PROFILE_IMAGE
}

enum class ImageProcessingMode {
    AUTO,
    MANUAL
}

enum class ImageProcessingError(@StringRes val messageRes: Int) {
    UNREADABLE(R.string.image_error_unreadable),
    UNSUPPORTED_FORMAT(R.string.image_error_unsupported_format),
    OUT_OF_MEMORY(R.string.image_error_out_of_memory),
    PERMISSION_DENIED(R.string.image_error_unreadable),
    EMPTY_STREAM(R.string.image_error_unreadable),
    INVALID_URI(R.string.image_error_unreadable),
    CANCELLED(R.string.image_error_processing_failed),
    PROCESSING_FAILED(R.string.image_error_processing_failed)
}

class ImageProcessingException(
    val error: ImageProcessingError,
    detail: String,
    cause: Throwable? = null
) : Exception(detail, cause)

sealed interface ImageOperationResult<out T> {
    data class Success<T>(val data: T) : ImageOperationResult<T>
    data class Failure(
        val error: ImageProcessingError,
        val debugDetail: String? = null
    ) : ImageOperationResult<Nothing>
}

@Immutable
data class DecodedImageInfo(
    val width: Int,
    val height: Int,
    val mimeType: String?,
    val hasAlpha: Boolean,
    val exifOrientation: Int
)

@Immutable
data class ImportedImageResult(
    val stagingFile: File,
    val info: DecodedImageInfo,
    val isTemporary: Boolean = true
)

@Immutable
data class PreparedImageResult(
    val originalStagingFile: File,
    val previewFile: File,
    val masterFile: File,
    val widthPx: Int,
    val heightPx: Int,
    val hasAlpha: Boolean
)

@Immutable
data class PendingImageSelection(
    val target: ImageProcessingTarget,
    val stagingOriginalFile: File,
    val isTemporaryOriginal: Boolean,
    val projectId: Long? = null,
    val info: DecodedImageInfo? = null,
    val showModeChoice: Boolean = false,
    val showAutoPreview: Boolean = false,
    val showManualEditor: Boolean = false,
    val isProcessing: Boolean = false,
    val autoPreviewFile: File? = null,
    val autoBackgroundHex: String = "#0F4C81",
    val initialIconCrop: IconCropParams = IconCropParams(),
    val initialProfileCrop: ProfileImageCropParams = ProfileImageCropParams(),
    val errorRes: Int? = null
)

@Immutable
data class ImageProcessingBannerState(
    val isBusy: Boolean = false,
    @StringRes val statusMessageRes: Int? = null,
    @StringRes val errorMessageRes: Int? = null,
    @StringRes val successMessageRes: Int? = null
)
