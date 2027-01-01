package com.example.ui.components

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.models.ActionFormState
import com.example.models.ActionValidationError
import com.example.models.ActionValidator
import com.example.models.IdentifierValidator
import com.example.models.MediaKind
import com.example.models.Phase75Copy
import com.example.models.ProjectList
import com.example.models.ProjectPage
import com.example.storage.ImportedMediaAsset
import java.io.File

@Composable
fun DeleteElementDialog(
    elementName: String,
    titleRes: Int = R.string.dialog_delete_element_title,
    messageRes: Int = R.string.dialog_delete_element_message,
    onDismiss: () -> Unit,
    onConfirmDelete: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.Outlined.Delete,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.error
            )
        },
        title = {
            Text(
                text = stringResource(titleRes),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Text(
                text = stringResource(messageRes, elementName),
                style = MaterialTheme.typography.bodyMedium
            )
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("delete_element_cancel_button")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirmDelete,
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.testTag("delete_element_confirm_button")
            ) {
                Text(stringResource(R.string.action_delete_project))
            }
        }
    )
}

@Composable
fun ListItemEditorDialog(
    isEditMode: Boolean,
    initialTitle: String,
    initialSubtitle: String,
    initialAction: ActionFormState = ActionFormState(),
    projectPages: List<ProjectPage> = emptyList(),
    projectLists: List<ProjectList> = emptyList(),
    resolveMediaFile: (String?) -> File? = { null },
    onImportMedia: (MediaKind, Uri, (ImportedMediaAsset) -> Unit, () -> Unit) -> Unit = { _, _, _, _ -> },
    onPreviewAction: (ActionFormState) -> Unit = {},
    onDismiss: () -> Unit,
    onConfirm: (title: String, subtitle: String, action: ActionFormState) -> Unit,
    initialElementId: String = "",
    onConfirmWithElementId: ((title: String, subtitle: String, elementId: String, action: ActionFormState) -> Unit)? = null
) {
    var title by remember(initialTitle) { mutableStateOf(initialTitle) }
    var subtitle by remember(initialSubtitle) { mutableStateOf(initialSubtitle) }
    var elementId by remember(initialElementId) { mutableStateOf(initialElementId) }
    var elementIdInvalid by remember { mutableStateOf(false) }
    var actionState by remember(initialAction) { mutableStateOf(initialAction) }
    var titleError by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
        modifier = Modifier.fillMaxWidth(0.94f),
        title = {
            Text(
                text = stringResource(
                    if (isEditMode) R.string.dialog_edit_item_title
                    else R.string.dialog_add_item_title
                ),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = title,
                    onValueChange = {
                        title = it
                        titleError = false
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("list_item_title_input"),
                    label = { Text(stringResource(R.string.label_item_title)) },
                    placeholder = { Text(stringResource(R.string.placeholder_item_title)) },
                    isError = titleError,
                    supportingText = if (titleError) {
                        { Text(stringResource(R.string.error_item_title_empty)) }
                    } else {
                        null
                    },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("list_item_subtitle_input"),
                    label = { Text(stringResource(R.string.label_item_subtitle)) },
                    placeholder = { Text(stringResource(R.string.placeholder_item_subtitle)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = elementId,
                        onValueChange = {
                            elementId = IdentifierValidator.sanitizeInput(it)
                            elementIdInvalid = false
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("list_item_element_id_input"),
                        label = { Text(stringResource(R.string.phase75_identifier_label)) },
                        placeholder = { Text("item_intro") },
                        isError = elementIdInvalid,
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium
                    )
                }
                Text(
                    text = Phase75Copy.IDENTIFIER_HELPER_FA,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (elementIdInvalid) MaterialTheme.colorScheme.error
                    else MaterialTheme.colorScheme.onSurfaceVariant
                )

                ActionConfigSection(
                    actionState = actionState,
                    pages = projectPages,
                    lists = projectLists,
                    resolveMediaFile = resolveMediaFile,
                    onActionStateChange = { actionState = it },
                    onImportMedia = onImportMedia,
                    onPreviewAction = onPreviewAction,
                    compact = true
                )
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("list_item_dialog_cancel")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = {
                    val badTitle = title.trim().isEmpty()
                    val idTrimmed = elementId.trim()
                    val badId = idTrimmed.isNotEmpty() && !IdentifierValidator.isValid(idTrimmed)
                    val config = actionState.toActionConfigOrNull()
                    val actionError = if (config != null) {
                        ActionValidator.validate(config)
                    } else {
                        ActionValidationError.NONE
                    }
                    if (badTitle || badId || actionError != ActionValidationError.NONE) {
                        titleError = badTitle
                        elementIdInvalid = badId
                        actionState = actionState.copy(validationError = actionError)
                    } else {
                        if (onConfirmWithElementId != null) {
                            onConfirmWithElementId(title.trim(), subtitle.trim(), idTrimmed, actionState)
                        } else {
                            onConfirm(title.trim(), subtitle.trim(), actionState)
                        }
                    }
                },
                enabled = !actionState.isImportingMedia,
                modifier = Modifier.testTag("list_item_dialog_confirm")
            ) {
                Text(stringResource(R.string.action_confirm))
            }
        }
    )
}
