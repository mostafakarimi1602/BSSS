package com.example.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.example.R
import com.example.models.ActionFormState
import com.example.models.ActionType
import com.example.models.ActionValidationError
import com.example.models.ElementAction
import com.example.models.MediaKind
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.models.ProjectPage
import com.example.storage.ImportedMediaAsset
import java.io.File

@Composable
fun ActionConfigSection(
    actionState: ActionFormState,
    pages: List<ProjectPage>,
    lists: List<ProjectList>,
    resolveMediaFile: (String?) -> File?,
    onActionStateChange: (ActionFormState) -> Unit,
    onImportMedia: (MediaKind, Uri, (ImportedMediaAsset) -> Unit, () -> Unit) -> Unit,
    onPreviewAction: (ActionFormState) -> Unit,
    modifier: Modifier = Modifier,
    compact: Boolean = false
) {
    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onActionStateChange(actionState.copy(isImportingMedia = true, validationError = ActionValidationError.NONE))
            onImportMedia(
                MediaKind.IMAGE,
                uri,
                { asset ->
                    onActionStateChange(
                        actionState.copy(
                            actionType = ActionType.SHOW_IMAGE,
                            mediaRelativePath = asset.relativePath,
                            mediaDisplayName = asset.displayName,
                            mediaMimeType = asset.mimeType,
                            mediaSha256 = asset.sha256,
                            isImportingMedia = false,
                            validationError = ActionValidationError.NONE
                        )
                    )
                },
                { onActionStateChange(actionState.copy(isImportingMedia = false)) }
            )
        }
    }

    val videoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onActionStateChange(actionState.copy(isImportingMedia = true, validationError = ActionValidationError.NONE))
            onImportMedia(
                MediaKind.VIDEO,
                uri,
                { asset ->
                    onActionStateChange(
                        actionState.copy(
                            actionType = ActionType.SHOW_VIDEO,
                            mediaRelativePath = asset.relativePath,
                            mediaDisplayName = asset.displayName,
                            mediaMimeType = asset.mimeType,
                            mediaSha256 = asset.sha256,
                            isImportingMedia = false,
                            validationError = ActionValidationError.NONE
                        )
                    )
                },
                { onActionStateChange(actionState.copy(isImportingMedia = false)) }
            )
        }
    }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onActionStateChange(actionState.copy(isImportingMedia = true, validationError = ActionValidationError.NONE))
            onImportMedia(
                MediaKind.AUDIO,
                uri,
                { asset ->
                    onActionStateChange(
                        actionState.copy(
                            actionType = ActionType.PLAY_MUSIC,
                            mediaRelativePath = asset.relativePath,
                            mediaDisplayName = asset.displayName,
                            mediaMimeType = asset.mimeType,
                            mediaSha256 = asset.sha256,
                            isImportingMedia = false,
                            validationError = ActionValidationError.NONE
                        )
                    )
                },
                { onActionStateChange(actionState.copy(isImportingMedia = false)) }
            )
        }
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
            .fillMaxWidth()
            .testTag("action_config_section")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(if (compact) 12.dp else 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.action_section_title),
                        style = if (compact) MaterialTheme.typography.titleSmall else MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    if (!compact) {
                        Text(
                            text = stringResource(R.string.action_section_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                if (actionState.actionType != null) {
                    TextButton(
                        onClick = { onActionStateChange(ActionFormState()) },
                        modifier = Modifier.testTag("action_clear_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.DeleteOutline,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_remove_action))
                    }
                }
            }

            // Action type selector row
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                FilterChip(
                    selected = actionState.actionType == null,
                    onClick = { onActionStateChange(ActionFormState()) },
                    label = { Text(stringResource(R.string.action_type_none)) },
                    modifier = Modifier.testTag("action_type_chip_none")
                )
                ActionType.entries.forEach { type ->
                    FilterChip(
                        selected = actionState.actionType == type,
                        onClick = {
                            if (actionState.actionType != type) {
                                // Clear incompatible fields when switching action types
                                val preserveMedia = actionState.actionType?.mediaKind == type.mediaKind &&
                                    type.isMediaAction
                                onActionStateChange(
                                    ActionFormState(
                                        actionType = type,
                                        mediaRelativePath = if (preserveMedia) actionState.mediaRelativePath else "",
                                        mediaDisplayName = if (preserveMedia) actionState.mediaDisplayName else "",
                                        mediaMimeType = if (preserveMedia) actionState.mediaMimeType else null,
                                        mediaSha256 = if (preserveMedia) actionState.mediaSha256 else null,
                                        messageTitle = if (type == ActionType.SHOW_MESSAGE) actionState.messageTitle else "",
                                        messageBody = if (type == ActionType.SHOW_MESSAGE) actionState.messageBody else "",
                                        targetListId = if (type == ActionType.OPEN_LIST) actionState.targetListId ?: lists.firstOrNull()?.id else null,
                                        targetPageId = if (type == ActionType.OPEN_PAGE) actionState.targetPageId ?: pages.firstOrNull()?.id else null,
                                        targetPageKey = if (type == ActionType.OPEN_PAGE) actionState.targetPageKey ?: pages.firstOrNull()?.pageKey else null,
                                        url = if (type == ActionType.OPEN_URL) actionState.url else "",
                                        contactRecipientEmail = if (type == ActionType.CONTACT_US) actionState.contactRecipientEmail else "",
                                        contactSubject = if (type == ActionType.CONTACT_US) actionState.contactSubject else "",
                                        contactIntroMessage = if (type == ActionType.CONTACT_US) actionState.contactIntroMessage else ""
                                    )
                                )
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = type.iconVector(),
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text(stringResource(type.labelRes())) },
                        modifier = Modifier.testTag("action_type_chip_${type.key}")
                    )
                }
            }

            val selectedType = actionState.actionType
            if (selectedType != null) {
                when (selectedType) {
                    ActionType.SHOW_VIDEO -> MediaActionFields(
                        kind = MediaKind.VIDEO,
                        actionState = actionState,
                        resolvedFile = resolveMediaFile(actionState.mediaRelativePath),
                        pickButtonLabel = stringResource(R.string.action_select_video),
                        onPickMedia = {
                            videoPicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly)
                            )
                        }
                    )

                    ActionType.SHOW_IMAGE -> MediaActionFields(
                        kind = MediaKind.IMAGE,
                        actionState = actionState,
                        resolvedFile = resolveMediaFile(actionState.mediaRelativePath),
                        pickButtonLabel = stringResource(R.string.action_select_image),
                        onPickMedia = {
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        }
                    )

                    ActionType.PLAY_MUSIC -> MediaActionFields(
                        kind = MediaKind.AUDIO,
                        actionState = actionState,
                        resolvedFile = resolveMediaFile(actionState.mediaRelativePath),
                        pickButtonLabel = stringResource(R.string.action_select_audio),
                        onPickMedia = { audioPicker.launch(arrayOf("audio/*")) }
                    )

                    ActionType.SHOW_MESSAGE -> {
                        OutlinedTextField(
                            value = actionState.messageTitle,
                            onValueChange = {
                                onActionStateChange(
                                    actionState.copy(
                                        messageTitle = it,
                                        validationError = ActionValidationError.NONE
                                    )
                                )
                            },
                            label = { Text(stringResource(R.string.label_message_title)) },
                            placeholder = { Text(stringResource(R.string.placeholder_message_title)) },
                            singleLine = true,
                            isError = actionState.validationError == ActionValidationError.MESSAGE_TITLE_EMPTY,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("action_message_title_input")
                        )
                        OutlinedTextField(
                            value = actionState.messageBody,
                            onValueChange = {
                                onActionStateChange(
                                    actionState.copy(
                                        messageBody = it,
                                        validationError = ActionValidationError.NONE
                                    )
                                )
                            },
                            label = { Text(stringResource(R.string.label_message_body)) },
                            placeholder = { Text(stringResource(R.string.placeholder_message_body)) },
                            minLines = 2,
                            maxLines = 4,
                            isError = actionState.validationError == ActionValidationError.MESSAGE_BODY_EMPTY,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("action_message_body_input")
                        )
                    }

                    ActionType.OPEN_LIST -> {
                        Text(
                            text = stringResource(R.string.label_destination_list),
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (lists.isEmpty()) {
                            InfoBanner(
                                text = stringResource(R.string.label_no_lists_available),
                                isWarning = true
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                lists.forEach { list ->
                                    FilterChip(
                                        selected = actionState.targetListId == list.id,
                                        onClick = {
                                            onActionStateChange(
                                                actionState.copy(
                                                    targetListId = list.id,
                                                    validationError = ActionValidationError.NONE
                                                )
                                            )
                                        },
                                        label = { Text(list.title.ifBlank { list.name }) },
                                        modifier = Modifier.testTag("action_target_list_chip_${list.id}")
                                    )
                                }
                            }
                        }
                    }

                    ActionType.OPEN_PAGE -> {
                        Text(
                            text = stringResource(R.string.label_destination_page),
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (pages.isEmpty()) {
                            InfoBanner(
                                text = stringResource(R.string.label_no_pages_available),
                                isWarning = true
                            )
                        } else {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .horizontalScroll(rememberScrollState()),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                pages.forEach { page ->
                                    FilterChip(
                                        selected = actionState.targetPageId == page.id,
                                        onClick = {
                                            onActionStateChange(
                                                actionState.copy(
                                                    targetPageId = page.id,
                                                    targetPageKey = page.pageKey,
                                                    validationError = ActionValidationError.NONE
                                                )
                                            )
                                        },
                                        leadingIcon = page.iconKey.toMeta().icon?.let { iconVec ->
                                            {
                                                Icon(
                                                    imageVector = iconVec,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(16.dp)
                                                )
                                            }
                                        },
                                        label = { Text(page.title.ifBlank { page.name }) },
                                        modifier = Modifier.testTag("action_target_page_chip_${page.id}")
                                    )
                                }
                            }
                        }
                    }

                    ActionType.OPEN_URL -> {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = actionState.url,
                                onValueChange = {
                                    onActionStateChange(
                                        actionState.copy(
                                            url = it,
                                            validationError = ActionValidationError.NONE
                                        )
                                    )
                                },
                                label = { Text(stringResource(R.string.label_external_url)) },
                                placeholder = { Text(stringResource(R.string.placeholder_external_url)) },
                                supportingText = { Text(stringResource(R.string.helper_external_url)) },
                                singleLine = true,
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                        contentDescription = null
                                    )
                                },
                                isError = actionState.validationError == ActionValidationError.URL_INVALID,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("action_url_input")
                            )
                        }
                        InfoBanner(
                            text = stringResource(R.string.notice_url_requires_internet),
                            isWarning = false
                        )
                    }

                    ActionType.CONTACT_US -> {
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = actionState.contactRecipientEmail,
                                onValueChange = {
                                    onActionStateChange(
                                        actionState.copy(
                                            contactRecipientEmail = it,
                                            validationError = ActionValidationError.NONE
                                        )
                                    )
                                },
                                label = { Text(stringResource(R.string.label_contact_recipient_email)) },
                                placeholder = { Text("support@example.com") },
                                singleLine = true,
                                isError = actionState.validationError == ActionValidationError.EMAIL_INVALID,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("action_contact_email_input")
                            )
                        }
                        OutlinedTextField(
                            value = actionState.contactSubject,
                            onValueChange = {
                                onActionStateChange(
                                    actionState.copy(
                                        contactSubject = it,
                                        validationError = ActionValidationError.NONE
                                    )
                                )
                            },
                            label = { Text(stringResource(R.string.label_contact_subject)) },
                            singleLine = true,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("action_contact_subject_input")
                        )
                        OutlinedTextField(
                            value = actionState.contactIntroMessage,
                            onValueChange = {
                                onActionStateChange(
                                    actionState.copy(
                                        contactIntroMessage = it,
                                        validationError = ActionValidationError.NONE
                                    )
                                )
                            },
                            label = { Text(stringResource(R.string.label_contact_intro)) },
                            minLines = 2,
                            maxLines = 4,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("action_contact_intro_input")
                        )
                        InfoBanner(
                            text = stringResource(R.string.helper_contact_us_flow),
                            isWarning = false
                        )
                    }
                }

                // Inline validation error message
                actionState.validationError.messageRes()?.let { errorRes ->
                    Text(
                        text = stringResource(errorRes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.testTag("action_validation_error")
                    )
                }

                // Preview button
                OutlinedButton(
                    onClick = { onPreviewAction(actionState) },
                    enabled = !actionState.isImportingMedia,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("action_preview_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(stringResource(R.string.action_preview_action))
                }
            }
        }
    }
}

@Composable
private fun MediaActionFields(
    kind: MediaKind,
    actionState: ActionFormState,
    resolvedFile: File?,
    pickButtonLabel: String,
    onPickMedia: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (actionState.isImportingMedia) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(12.dp)
            ) {
                CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(
                    text = stringResource(R.string.action_importing_media),
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        if (actionState.mediaRelativePath.isNotBlank()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (kind == MediaKind.IMAGE && resolvedFile != null) {
                        AsyncImage(
                            model = resolvedFile,
                            contentDescription = actionState.mediaDisplayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(52.dp)
                                .clip(RoundedCornerShape(8.dp))
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(MaterialTheme.colorScheme.primaryContainer),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(
                                imageVector = when (kind) {
                                    MediaKind.VIDEO -> Icons.Rounded.VideoLibrary
                                    MediaKind.IMAGE -> Icons.Rounded.Image
                                    MediaKind.AUDIO -> Icons.Rounded.AudioFile
                                },
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = actionState.mediaDisplayName.ifBlank {
                                actionState.mediaRelativePath.substringAfterLast('/')
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.Medium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = if (resolvedFile != null) {
                                stringResource(R.string.action_media_saved_hint)
                            } else {
                                stringResource(R.string.action_error_media_missing)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (resolvedFile != null) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else {
                                MaterialTheme.colorScheme.error
                            }
                        )
                    }
                }
            }

            OutlinedButton(
                onClick = onPickMedia,
                enabled = !actionState.isImportingMedia,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("action_replace_media_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(stringResource(R.string.action_replace_media))
            }
        } else {
            Text(
                text = stringResource(R.string.action_no_media_selected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = onPickMedia,
                enabled = !actionState.isImportingMedia,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("action_pick_media_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.UploadFile,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(pickButtonLabel)
            }
        }
    }
}

@Composable
private fun InfoBanner(
    text: String,
    isWarning: Boolean
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (isWarning) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.6f)
        } else {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f)
        },
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Icon(
                imageVector = if (isWarning) Icons.Rounded.WarningAmber else Icons.Rounded.Info,
                contentDescription = null,
                tint = if (isWarning) {
                    MaterialTheme.colorScheme.error
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                modifier = Modifier.size(18.dp)
            )
            Text(
                text = text,
                style = MaterialTheme.typography.bodySmall,
                color = if (isWarning) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                }
            )
        }
    }
}

@Composable
fun RuntimeActionHost(
    resolution: com.example.data.RuntimeActionResolution?,
    itemActionsById: Map<Long, ElementAction>,
    onListItemActivated: (ProjectListItem) -> Unit,
    onExternalUrlResult: (UrlLaunchResult) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    when (resolution) {
        null -> Unit
        is com.example.data.RuntimeActionResolution.OpenVideo -> {
            VideoPlayerDialog(
                videoFile = resolution.file,
                title = resolution.displayName,
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.OpenImage -> {
            ImageViewerDialog(
                imageFile = resolution.file,
                title = resolution.displayName,
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.PlayAudio -> {
            AudioPlayerDialog(
                audioFile = resolution.file,
                title = resolution.displayName,
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.ShowMessageDialog -> {
            RuntimeMessageDialog(
                title = resolution.title,
                body = resolution.body,
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.NavigateToList -> {
            RuntimeListDialog(
                list = resolution.list,
                itemActionsById = itemActionsById,
                onItemClick = onListItemActivated,
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.OpenExternalUrl -> {
            ExternalUrlConfirmDialog(
                url = resolution.url,
                onConfirmOpen = {
                    val result = openUrlSafely(context, resolution.url)
                    onDismiss()
                    onExternalUrlResult(result)
                },
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.OpenContactUs -> {
            ContactUsDialog(
                recipientEmail = resolution.recipientEmail,
                subject = resolution.subject,
                introMessage = resolution.introMessage,
                onDismiss = onDismiss
            )
        }
        is com.example.data.RuntimeActionResolution.NavigateToPage -> {
            // Handled directly by RuntimePreviewScreen / editor preview
            onDismiss()
        }
        is com.example.data.RuntimeActionResolution.Error -> {
            androidx.compose.material3.AlertDialog(
                onDismissRequest = onDismiss,
                title = { Text(stringResource(R.string.runtime_preview_error_title)) },
                text = { Text(stringResource(resolution.reason.messageRes())) },
                confirmButton = {
                    TextButton(onClick = onDismiss) {
                        Text(stringResource(R.string.action_ok))
                    }
                }
            )
        }
    }
}
