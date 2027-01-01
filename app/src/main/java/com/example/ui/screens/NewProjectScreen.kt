package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.models.AppNameValidationError
import com.example.models.AppProject
import com.example.models.IconCropParams
import com.example.models.PackageNameValidationError
import com.example.models.ProjectFormState
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.foundation.shape.CircleShape
import coil.compose.AsyncImage
import androidx.compose.ui.layout.ContentScale
import com.example.models.ProfileImageCropParams
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.ui.components.IconCropEditorDialog
import com.example.ui.components.ProfileImageCropDialog
import com.example.ui.components.ProjectCard
import com.example.ui.components.ProjectIconAvatar
import com.example.ui.components.toVisual
import com.example.ui.theme.PackageNameTextStyle
import java.io.File

@Composable
fun NewProjectScreen(
    formState: ProjectFormState,
    cropEditorFile: File?,
    resolveIconFile: (String?) -> File?,
    onBackClick: () -> Unit,
    onAppNameChange: (String) -> Unit,
    onPackageNameChange: (String) -> Unit,
    onSelectPresetIcon: (ProjectIconKey) -> Unit,
    onImagePicked: (android.content.Context, android.net.Uri) -> Unit,
    onOpenCropEditor: () -> Unit,
    onDismissCropEditor: () -> Unit,
    onConfirmIconCrop: (IconCropParams) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
    profileCropEditorFile: File? = null,
    onProfileImagePicked: (android.content.Context, android.net.Uri) -> Unit = { _, _ -> },
    onOpenProfileCropEditor: () -> Unit = {},
    onDismissProfileCropEditor: () -> Unit = {},
    onConfirmProfileCrop: (ProfileImageCropParams) -> Unit = {},
    onRemoveProfileImage: () -> Unit = {}
) {
    val context = LocalContext.current
    val photoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onImagePicked(context, uri)
        }
    }
    val iconDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImagePicked(context, uri)
        }
    }
    val profilePhotoPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onProfileImagePicked(context, uri)
        }
    }
    val profileDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onProfileImagePicked(context, uri)
        }
    }

    val defaultAppName = stringResource(R.string.preview_default_app_name)
    val defaultPackageName = stringResource(R.string.preview_default_package_name)
    val previewTimestamp = remember { System.currentTimeMillis() }

    val previewIconFile = remember(
        formState.iconType,
        formState.stagedPreviewPath,
        formState.existingIconPath
    ) {
        when {
            formState.iconType != ProjectIconType.CUSTOM -> null
            !formState.stagedPreviewPath.isNullOrBlank() -> File(formState.stagedPreviewPath)
            else -> resolveIconFile(formState.existingIconPath)
        }
    }

    val hasEditableOriginal = remember(
        formState.stagedOriginalPath,
        formState.existingOriginalIconPath
    ) {
        val stagedExists = !formState.stagedOriginalPath.isNullOrBlank() &&
            File(formState.stagedOriginalPath).exists()
        val existingExists = resolveIconFile(formState.existingOriginalIconPath)?.exists() == true
        stagedExists || existingExists
    }

    val previewProject = remember(
        formState.appName,
        formState.packageName,
        formState.selectedIconKey,
        formState.iconType,
        formState.adaptiveBgHex,
        formState.existingIconVersion,
        previewTimestamp
    ) {
        AppProject(
            id = formState.editingProjectId ?: 0L,
            storageId = "preview",
            name = formState.appName.trim().ifEmpty { defaultAppName },
            packageName = formState.packageName.trim().ifEmpty { defaultPackageName },
            iconKey = formState.selectedIconKey,
            iconType = formState.iconType,
            adaptiveBgHex = formState.adaptiveBgHex,
            createdAtEpochMillis = previewTimestamp,
            lastModifiedEpochMillis = previewTimestamp,
            iconVersion = if (formState.stagedPreviewPath != null) {
                formState.existingIconVersion + formState.stagedPreviewPath.hashCode()
            } else {
                formState.existingIconVersion
            }
        )
    }

    if (cropEditorFile != null) {
        IconCropEditorDialog(
            originalImageFile = cropEditorFile,
            initialCropParams = formState.stagedCropParams.copy(
                backgroundColorHex = formState.adaptiveBgHex
            ),
            onDismiss = onDismissCropEditor,
            onConfirm = onConfirmIconCrop
        )
    }

    if (profileCropEditorFile != null) {
        ProfileImageCropDialog(
            originalImageFile = profileCropEditorFile,
            initialParams = formState.stagedProfileCropParams,
            onDismissCancel = onDismissProfileCropEditor,
            onConfirm = onConfirmProfileCrop
        )
    }

    val previewProfileFile = remember(
        formState.stagedProfilePreviewPath,
        formState.existingProfileImagePath,
        formState.profileImageRemoved
    ) {
        when {
            formState.profileImageRemoved -> null
            !formState.stagedProfilePreviewPath.isNullOrBlank() -> File(formState.stagedProfilePreviewPath)
            else -> resolveIconFile(formState.existingProfileImagePath)
        }
    }
    val hasEditableProfileOriginal = remember(
        formState.stagedProfileOriginalPath,
        formState.existingProfileOriginalPath,
        formState.profileImageRemoved
    ) {
        if (formState.profileImageRemoved) false
        else (!formState.stagedProfileOriginalPath.isNullOrBlank() && File(formState.stagedProfileOriginalPath).exists()) ||
            resolveIconFile(formState.existingProfileOriginalPath)?.exists() == true
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    enabled = !formState.isSaving,
                    modifier = Modifier.testTag("new_project_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button),
                        tint = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = stringResource(
                            if (formState.isEditMode) R.string.edit_project_title
                            else R.string.new_project_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(
                            if (formState.isEditMode) R.string.edit_project_subtitle
                            else R.string.new_project_subtitle
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .testTag("new_project_form_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            if (formState.formErrorMessageRes != null) {
                item(key = "error_banner") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.errorContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.3f))
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Text(
                                text = stringResource(formState.formErrorMessageRes),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onErrorContainer
                            )
                        }
                    }
                }
            }

            item(key = "preview") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.label_preview_card),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    ProjectCard(
                        project = previewProject,
                        iconFile = previewIconFile
                    )
                }
            }

            item(key = "app_name_input") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.label_app_name),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val appNameErrorRes = when (formState.appNameError) {
                        AppNameValidationError.NONE -> null
                        AppNameValidationError.EMPTY -> R.string.error_app_name_empty
                        AppNameValidationError.TOO_LONG -> R.string.error_app_name_too_long
                    }
                    OutlinedTextField(
                        value = formState.appName,
                        onValueChange = onAppNameChange,
                        enabled = !formState.isSaving,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("app_name_input"),
                        placeholder = {
                            Text(
                                text = stringResource(R.string.placeholder_app_name),
                                style = MaterialTheme.typography.bodyMedium
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Apps,
                                contentDescription = null
                            )
                        },
                        isError = appNameErrorRes != null,
                        supportingText = {
                            Text(
                                text = stringResource(appNameErrorRes ?: R.string.helper_app_name),
                                style = MaterialTheme.typography.bodySmall
                            )
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Next),
                        shape = MaterialTheme.shapes.medium,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                        )
                    )
                }
            }

            item(key = "package_name_input") {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.label_package_name),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    val packageErrorRes = when (formState.packageNameError) {
                        PackageNameValidationError.NONE -> null
                        PackageNameValidationError.INVALID_FORMAT -> R.string.error_package_name_invalid
                        PackageNameValidationError.DUPLICATE -> R.string.error_package_name_duplicate
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = formState.packageName,
                            onValueChange = onPackageNameChange,
                            enabled = !formState.isSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("package_name_input"),
                            textStyle = PackageNameTextStyle.copy(
                                color = MaterialTheme.colorScheme.onSurface
                            ),
                            placeholder = {
                                Text(
                                    text = stringResource(R.string.placeholder_package_name),
                                    style = PackageNameTextStyle
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    imageVector = Icons.Rounded.Android,
                                    contentDescription = null
                                )
                            },
                            isError = packageErrorRes != null,
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(
                                keyboardType = KeyboardType.Ascii,
                                imeAction = ImeAction.Done
                            ),
                            shape = MaterialTheme.shapes.medium,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                            )
                        )
                    }
                    Text(
                        text = stringResource(packageErrorRes ?: R.string.helper_package_name),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (packageErrorRes != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 16.dp)
                    )
                }
            }

            item(key = "icon_selector") {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(
                        text = stringResource(R.string.label_app_icon_selection),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.subtitle_app_icon_selection),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    // Gallery Photo Picker card
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(
                            width = if (formState.iconType == ProjectIconType.CUSTOM) 2.dp else 1.dp,
                            color = if (formState.iconType == ProjectIconType.CUSTOM) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.outlineVariant
                            }
                        )
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (formState.iconType == ProjectIconType.CUSTOM && previewIconFile != null) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                                ) {
                                    ProjectIconAvatar(
                                        projectName = previewProject.name,
                                        iconType = ProjectIconType.CUSTOM,
                                        iconKey = formState.selectedIconKey,
                                        adaptiveBgHex = formState.adaptiveBgHex,
                                        iconFile = previewIconFile,
                                        iconVersion = previewProject.iconVersion,
                                        size = 56.dp
                                    )
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.custom_icon_selected_title),
                                            style = MaterialTheme.typography.titleSmall,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.custom_icon_selected_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        photoPickerLauncher.launch(
                                            PickVisualMediaRequest(
                                                ActivityResultContracts.PickVisualMedia.ImageOnly
                                            )
                                        )
                                    },
                                    enabled = !formState.isProcessingIcon && !formState.isSaving,
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .testTag("pick_gallery_icon_button"),
                                    shape = MaterialTheme.shapes.medium
                                ) {
                                    if (formState.isProcessingIcon) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(18.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.AddPhotoAlternate,
                                            contentDescription = null,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(
                                            if (formState.iconType == ProjectIconType.CUSTOM) {
                                                R.string.action_change_gallery_icon
                                            } else {
                                                R.string.action_pick_gallery_icon
                                            }
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                if (hasEditableOriginal && formState.iconType == ProjectIconType.CUSTOM) {
                                    OutlinedButton(
                                        onClick = onOpenCropEditor,
                                        enabled = !formState.isProcessingIcon && !formState.isSaving,
                                        modifier = Modifier
                                            .height(48.dp)
                                            .testTag("edit_icon_crop_button"),
                                        shape = MaterialTheme.shapes.medium
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Crop,
                                            contentDescription = null,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Text(
                                            text = stringResource(R.string.action_edit_icon_crop),
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                            OutlinedButton(
                                onClick = { iconDocumentLauncher.launch(arrayOf("image/*")) },
                                enabled = !formState.isProcessingIcon && !formState.isSaving,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(48.dp)
                                    .testTag("pick_file_icon_button"),
                                shape = MaterialTheme.shapes.medium
                            ) {
                                Text(stringResource(R.string.image_pick_from_files))
                            }
                        }
                    }

                    Text(
                        text = stringResource(R.string.action_use_preset_icon),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    val rows = ProjectIconKey.entries.chunked(3)
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        rows.forEach { rowItems ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                rowItems.forEach { iconKey ->
                                    IconPresetTile(
                                        iconKey = iconKey,
                                        selected = formState.iconType == ProjectIconType.PRESET &&
                                            formState.selectedIconKey == iconKey,
                                        onClick = { onSelectPresetIcon(iconKey) },
                                        modifier = Modifier.weight(1f)
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item(key = "profile_image_selector") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            if (previewProfileFile != null && previewProfileFile.exists()) {
                                AsyncImage(
                                    model = previewProfileFile,
                                    contentDescription = stringResource(R.string.phase75_profile_image_section_title),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.AccountCircle,
                                        contentDescription = stringResource(R.string.phase75_profile_image_section_title),
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(32.dp)
                                    )
                                }
                            }
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.phase75_profile_image_section_title),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = stringResource(R.string.phase75_profile_image_section_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilledTonalButton(
                                onClick = {
                                    profilePhotoPickerLauncher.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                enabled = !formState.isProcessingProfileImage && !formState.isSaving,
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp)
                                    .testTag("pick_profile_image_button")
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.phase75_profile_image_pick), maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            if (hasEditableProfileOriginal) {
                                OutlinedButton(
                                    onClick = onOpenProfileCropEditor,
                                    enabled = !formState.isProcessingProfileImage && !formState.isSaving,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("edit_profile_image_crop_button")
                                ) {
                                    Icon(Icons.Rounded.Crop, contentDescription = stringResource(R.string.phase75_profile_image_edit), modifier = Modifier.size(18.dp))
                                }
                            }
                            if (previewProfileFile != null) {
                                OutlinedButton(
                                    onClick = onRemoveProfileImage,
                                    enabled = !formState.isProcessingProfileImage && !formState.isSaving,
                                    modifier = Modifier
                                        .height(48.dp)
                                        .testTag("remove_profile_image_button")
                                ) {
                                    Icon(
                                        Icons.Rounded.DeleteOutline,
                                        contentDescription = stringResource(R.string.phase75_profile_image_remove),
                                        tint = MaterialTheme.colorScheme.error,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                        OutlinedButton(
                            onClick = { profileDocumentLauncher.launch(arrayOf("image/*")) },
                            enabled = !formState.isProcessingProfileImage && !formState.isSaving,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("pick_file_profile_button")
                        ) {
                            Text(stringResource(R.string.image_pick_from_files))
                        }
                    }
                }
            }

            item(key = "save_button") {
                Spacer(modifier = Modifier.height(4.dp))
                Button(
                    onClick = onSaveClick,
                    enabled = !formState.isSaving && !formState.isProcessingIcon && !formState.isProcessingProfileImage,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("save_project_button"),
                    shape = MaterialTheme.shapes.medium,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.primary,
                        contentColor = MaterialTheme.colorScheme.onPrimary
                    )
                ) {
                    if (formState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                        Text(
                            text = stringResource(R.string.saving_project_progress),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(
                                if (formState.isEditMode) R.string.action_save_changes
                                else R.string.action_create_and_save
                            ),
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun IconPresetTile(
    iconKey: ProjectIconKey,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val visual = iconKey.toVisual()
    Surface(
        onClick = onClick,
        modifier = modifier.testTag("icon_option_${iconKey.key}"),
        shape = MaterialTheme.shapes.medium,
        color = if (selected) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(
            width = if (selected) 2.dp else 1.dp,
            color = if (selected) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.outlineVariant
            }
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 14.dp)
        ) {
            if (selected) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier
                        .size(16.dp)
                        .align(Alignment.TopEnd)
                )
            }
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(visual.tintBackground),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = visual.icon,
                        contentDescription = stringResource(visual.labelRes),
                        tint = Color.White,
                        modifier = Modifier.size(22.dp)
                    )
                }
                Text(
                    text = stringResource(visual.labelRes),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
