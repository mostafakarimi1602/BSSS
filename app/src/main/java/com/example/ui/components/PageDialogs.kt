package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PersianDateFormatter
import com.example.models.CanvasElement
import com.example.models.DeletePageElementStrategy
import com.example.models.IdentifierValidationError
import com.example.models.PageFormState
import com.example.models.PageIconKey
import com.example.models.PendingPageDeletion
import com.example.models.Phase75Copy
import com.example.models.ProjectPage

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageEditorDialog(
    formState: PageFormState,
    onNameChange: (String) -> Unit,
    onTitleChange: (String) -> Unit,
    onIconSelect: (PageIconKey) -> Unit,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
    onElementIdChange: (String) -> Unit = {}
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(
                    if (formState.isEditMode) R.string.dialog_edit_page_title
                    else R.string.dialog_create_page_title
                ),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                OutlinedTextField(
                    value = formState.name,
                    onValueChange = onNameChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("page_name_input"),
                    label = { Text(stringResource(R.string.label_page_name)) },
                    placeholder = { Text(stringResource(R.string.placeholder_page_name)) },
                    isError = formState.nameError,
                    supportingText = if (formState.nameError) {
                        { Text(stringResource(R.string.error_page_name_empty)) }
                    } else null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                OutlinedTextField(
                    value = formState.title,
                    onValueChange = onTitleChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("page_title_input"),
                    label = { Text(stringResource(R.string.label_page_title)) },
                    placeholder = { Text(stringResource(R.string.placeholder_page_title)) },
                    isError = formState.titleError,
                    supportingText = if (formState.titleError) {
                        { Text(stringResource(R.string.error_page_title_empty)) }
                    } else null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium
                )

                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = formState.elementId,
                        onValueChange = onElementIdChange,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("page_element_id_input"),
                        label = { Text(stringResource(R.string.phase75_identifier_label)) },
                        placeholder = { Text("home_page") },
                        isError = formState.elementIdError != IdentifierValidationError.NONE,
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium
                    )
                }
                Text(
                    text = when (formState.elementIdError) {
                        IdentifierValidationError.DUPLICATE -> stringResource(R.string.phase75_identifier_duplicate)
                        IdentifierValidationError.INVALID_FORMAT -> Phase75Copy.IDENTIFIER_HELPER_FA
                        else -> Phase75Copy.IDENTIFIER_HELPER_FA
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (formState.elementIdError != IdentifierValidationError.NONE) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                Text(
                    text = stringResource(R.string.label_page_icon),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    PageIconKey.entries.forEach { iconKey ->
                        val meta = iconKey.toMeta()
                        FilterChip(
                            selected = formState.iconKey == iconKey,
                            onClick = { onIconSelect(iconKey) },
                            leadingIcon = {
                                Icon(
                                    imageVector = meta.icon ?: Icons.Rounded.Block,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = {
                                Text(
                                    text = stringResource(meta.labelRes),
                                    style = MaterialTheme.typography.labelSmall
                                )
                            },
                            modifier = Modifier.testTag("page_icon_chip_${iconKey.key}")
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("page_dialog_cancel")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                onClick = onConfirm,
                modifier = Modifier.testTag("page_dialog_confirm")
            ) {
                Text(stringResource(R.string.action_confirm))
            }
        }
    )
}

@Composable
fun DeletePageDialog(
    pendingDeletion: PendingPageDeletion,
    onDismiss: () -> Unit,
    onConfirm: (
        replacementHomePageId: Long?,
        strategy: DeletePageElementStrategy,
        destinationPageId: Long?
    ) -> Unit
) {
    val page = pendingDeletion.page
    val otherPages = pendingDeletion.otherPages
    val defaultOtherId = otherPages.firstOrNull()?.id

    var replacementHomeId by remember(page.id) {
        mutableStateOf(if (page.isHomePage) defaultOtherId else null)
    }
    var elementStrategy by remember(page.id) {
        mutableStateOf(DeletePageElementStrategy.MOVE_TO_PAGE)
    }
    var destinationPageId by remember(page.id) {
        mutableStateOf(defaultOtherId)
    }

    val needsReplacementHome = page.isHomePage
    val hasElements = pendingDeletion.assignedElementsCount > 0
    val confirmEnabled = (!needsReplacementHome || replacementHomeId != null) &&
        (!hasElements || elementStrategy == DeletePageElementStrategy.DELETE_ELEMENTS || destinationPageId != null)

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
                text = stringResource(R.string.dialog_delete_page_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.dialog_delete_page_message, page.name),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )

                if (needsReplacementHome) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(R.string.delete_page_home_replacement_label),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary
                    )
                    otherPages.forEach { candidate ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 48.dp)
                                .clickable {
                                    replacementHomeId = candidate.id
                                    if (destinationPageId == null) {
                                        destinationPageId = candidate.id
                                    }
                                }
                                .padding(horizontal = 4.dp)
                                .testTag("delete_page_replacement_${candidate.id}"),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(
                                selected = replacementHomeId == candidate.id,
                                onClick = null
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = candidate.name,
                                style = MaterialTheme.typography.bodyMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                if (hasElements) {
                    HorizontalDivider()
                    Text(
                        text = stringResource(
                            R.string.delete_page_elements_label,
                            PersianDateFormatter.formatInt(pendingDeletion.assignedElementsCount)
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { elementStrategy = DeletePageElementStrategy.MOVE_TO_PAGE }
                            .padding(horizontal = 4.dp)
                            .testTag("delete_page_strategy_move"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = elementStrategy == DeletePageElementStrategy.MOVE_TO_PAGE,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.delete_page_move_elements),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }

                    if (elementStrategy == DeletePageElementStrategy.MOVE_TO_PAGE && otherPages.isNotEmpty()) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 24.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.delete_page_destination_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            otherPages.forEach { candidate ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .clickable { destinationPageId = candidate.id }
                                        .testTag("delete_page_dest_${candidate.id}"),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(
                                        selected = destinationPageId == candidate.id,
                                        onClick = null
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(
                                        text = candidate.name,
                                        style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .clickable { elementStrategy = DeletePageElementStrategy.DELETE_ELEMENTS }
                            .padding(horizontal = 4.dp)
                            .testTag("delete_page_strategy_delete"),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(
                            selected = elementStrategy == DeletePageElementStrategy.DELETE_ELEMENTS,
                            onClick = null
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text(
                            text = stringResource(R.string.delete_page_remove_elements),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        dismissButton = {
            TextButton(
                onClick = onDismiss,
                modifier = Modifier.testTag("delete_page_cancel")
            ) {
                Text(stringResource(R.string.action_cancel))
            }
        },
        confirmButton = {
            TextButton(
                enabled = confirmEnabled,
                onClick = {
                    onConfirm(
                        if (needsReplacementHome) replacementHomeId else null,
                        elementStrategy,
                        if (hasElements && elementStrategy == DeletePageElementStrategy.MOVE_TO_PAGE) {
                            destinationPageId
                        } else null
                    )
                },
                colors = ButtonDefaults.textButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                modifier = Modifier.testTag("delete_page_confirm")
            ) {
                Text(stringResource(R.string.action_delete_project))
            }
        }
    )
}

@Composable
fun MoveToPageDialog(
    targetPages: List<ProjectPage>,
    onDismiss: () -> Unit,
    onSelectPage: (ProjectPage) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.dialog_move_to_page_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                targetPages.forEach { targetPage ->
                    val pageIcon = targetPage.iconKey.toMeta().icon ?: Icons.Rounded.Layers
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 52.dp)
                            .clickable { onSelectPage(targetPage) }
                            .testTag("move_target_page_${targetPage.id}"),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = pageIcon,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = targetPage.name,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = targetPage.title,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (targetPage.isHomePage) {
                                Icon(
                                    imageVector = Icons.Rounded.Home,
                                    contentDescription = stringResource(R.string.badge_home_page),
                                    tint = MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

@Composable
fun ImportExistingElementDialog(
    candidates: List<Pair<CanvasElement, String>>,
    onDismiss: () -> Unit,
    onSelectElement: (CanvasElement) -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = stringResource(R.string.dialog_import_element_title),
                style = MaterialTheme.typography.titleLarge
            )
        },
        text = {
            if (candidates.isEmpty()) {
                Text(
                    text = stringResource(R.string.dialog_import_element_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    candidates.forEach { (element, sourcePageName) ->
                        val isButton = element is CanvasElement.ButtonElement
                        val elementName = when (element) {
                            is CanvasElement.ButtonElement -> element.button.name
                            is CanvasElement.ListElement -> element.list.name
                        }
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 52.dp)
                                .clickable { onSelectElement(element) }
                                .testTag("import_element_${element.key}"),
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = if (isButton) Icons.Rounded.SmartButton
                                    else Icons.AutoMirrored.Rounded.FormatListBulleted,
                                    contentDescription = null,
                                    tint = if (isButton) MaterialTheme.colorScheme.primary
                                    else MaterialTheme.colorScheme.secondary,
                                    modifier = Modifier.size(20.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = elementName,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${stringResource(if (isButton) R.string.editor_element_type_button else R.string.editor_element_type_list)} • $sourcePageName",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}
