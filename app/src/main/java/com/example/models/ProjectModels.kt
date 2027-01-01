package com.example.models

import androidx.compose.runtime.Immutable

enum class AppThemeMode(val key: String) {
    SYSTEM("system"),
    LIGHT("light"),
    DARK("dark");

    companion object {
        fun fromKey(value: String?): AppThemeMode =
            entries.firstOrNull { it.key == value } ?: SYSTEM
    }
}

enum class ProjectIconKey(val key: String) {
    BLOCKS("blocks"),
    TOOLS("tools"),
    NOTES("notes"),
    SHOP("shop"),
    SETTINGS("settings"),
    STAR("star");

    companion object {
        fun fromKey(value: String?): ProjectIconKey =
            entries.firstOrNull { it.key == value } ?: BLOCKS
    }
}

enum class ProjectIconType(val key: String) {
    PRESET("preset"),
    CUSTOM("custom");

    companion object {
        fun fromKey(value: String?): ProjectIconType =
            entries.firstOrNull { it.key == value } ?: PRESET
    }
}

enum class AppNameValidationError {
    NONE,
    EMPTY,
    TOO_LONG
}

enum class PackageNameValidationError {
    NONE,
    INVALID_FORMAT,
    DUPLICATE
}

enum class IconPreviewMask {
    SQUARE,
    SQUIRCLE,
    CIRCLE
}

@Immutable
data class IconCropParams(
    val zoom: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val backgroundColorHex: String = "#0F4C81",
    val rotationDegrees: Int = 0,
    val autoFit: Boolean = false,
    val preserveTransparency: Boolean = false
)

@Immutable
data class ProfileImageCropParams(
    val zoom: Float = 1f,
    val offsetXFraction: Float = 0f,
    val offsetYFraction: Float = 0f,
    val rotationDegrees: Int = 0,
    val autoFit: Boolean = true,
    val backgroundColorHex: String = "#FFFFFF"
)

@Immutable
data class AppProject(
    val id: Long,
    val storageId: String,
    val name: String,
    val packageName: String,
    val iconKey: ProjectIconKey,
    val iconType: ProjectIconType = ProjectIconType.PRESET,
    val iconFilePath: String? = null,
    val originalIconPath: String? = null,
    val adaptiveBgHex: String = "#0F4C81",
    val createdAtEpochMillis: Long,
    val lastModifiedEpochMillis: Long,
    val iconVersion: Int = 1,
    val profileImagePath: String? = null,
    val profileImageOriginalPath: String? = null,
    val splashConfigJson: String? = null
) {
    val splashConfig: SplashScreenConfig
        get() = SplashConfigCodec.decode(splashConfigJson)
}

@Immutable
data class ProjectFormState(
    val editingProjectId: Long? = null,
    val appName: String = "",
    val packageName: String = "",
    val selectedIconKey: ProjectIconKey = ProjectIconKey.BLOCKS,
    val iconType: ProjectIconType = ProjectIconType.PRESET,
    val adaptiveBgHex: String = "#0F4C81",
    val existingIconPath: String? = null,
    val existingOriginalIconPath: String? = null,
    val existingIconVersion: Int = 1,
    val stagedOriginalPath: String? = null,
    val stagedPreviewPath: String? = null,
    val stagedCropParams: IconCropParams = IconCropParams(),
    val existingProfileImagePath: String? = null,
    val existingProfileOriginalPath: String? = null,
    val stagedProfileOriginalPath: String? = null,
    val stagedProfilePreviewPath: String? = null,
    val stagedProfileCropParams: ProfileImageCropParams = ProfileImageCropParams(),
    val profileImageRemoved: Boolean = false,
    val profileImageChanged: Boolean = false,
    val isProcessingProfileImage: Boolean = false,
    val appNameError: AppNameValidationError = AppNameValidationError.NONE,
    val packageNameError: PackageNameValidationError = PackageNameValidationError.NONE,
    val isSaving: Boolean = false,
    val isProcessingIcon: Boolean = false,
    val formErrorMessageRes: Int? = null
) {
    val isEditMode: Boolean get() = editingProjectId != null
}
