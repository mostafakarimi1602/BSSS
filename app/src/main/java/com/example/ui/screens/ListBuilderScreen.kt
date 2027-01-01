package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PersianDateFormatter
import android.net.Uri
import com.example.models.ActionFormState
import com.example.models.BackgroundGradientStyle
import com.example.models.ColorHexUtils
import com.example.models.IdentifierValidationError
import com.example.models.ListFormState
import com.example.models.ListItemDraft
import com.example.models.MediaKind
import com.example.models.MoveDirection
import com.example.models.PREMIUM_PRODUCT_ID
import com.example.models.Phase75Copy
import com.example.models.ProjectList
import com.example.models.ProjectPage
import com.example.storage.ImportedMediaAsset
import com.example.ui.components.ColorPickerDialog
import com.example.ui.components.DeleteElementDialog
import com.example.ui.components.GradientEditorSection
import com.example.ui.components.ListItemEditorDialog
import com.example.ui.components.RenderedProjectList
import com.example.ui.components.iconVector
import com.example.ui.components.labelRes
import java.io.File
import kotlin.math.roundToInt

@Composable
fun ListBuilderScreen(
    formState: ListFormState,
    parentPageName: String?,
    projectPages: List<ProjectPage>,
    projectLists: List<ProjectList>,
    resolveMediaFile: (String?) -> File?,
    onImportMedia: (MediaKind, Uri, (ImportedMediaAsset) -> Unit, () -> Unit) -> Unit,
    onPreviewAction: (ActionFormState) -> Unit,
    onBackClick: () -> Unit,
    onNameChange: (String) -> Unit,
    onTitleChange: (String) -> Unit,
    onBgColorChange: (String) -> Unit,
    onTextColorChange: (String) -> Unit,
    onTextSizeChange: (Int) -> Unit,
    onItemSpacingChange: (Int) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onAddItem: (title: String, subtitle: String, action: ActionFormState) -> Unit,
    onUpdateItem: (tempId: Long, title: String, subtitle: String, action: ActionFormState) -> Unit,
    onMoveItem: (tempId: Long, direction: MoveDirection) -> Unit,
    onDeleteItem: (tempId: Long) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
    recentColors: List<String> = emptyList(),
    favoriteColors: List<String> = emptyList(),
    onRecordRecentColor: (String) -> Unit = {},
    onToggleFavoriteColor: (String) -> Unit = {},
    onElementIdChange: (String) -> Unit = {},
    onGradientStyleChange: (BackgroundGradientStyle) -> Unit = {},
    onPremiumChange: (Boolean) -> Unit = {},
    onLockedBgColorChange: (String) -> Unit = {},
    onLockedTextColorChange: (String) -> Unit = {},
    onLockedMessageChange: (String) -> Unit = {},
    onAddItemWithElementId: ((title: String, subtitle: String, elementId: String, action: ActionFormState) -> Unit)? = null,
    onUpdateItemWithElementId: ((tempId: Long, title: String, subtitle: String, elementId: String, action: ActionFormState) -> Unit)? = null
) {
    var showAddItemDialog by remember { mutableStateOf(false) }
    var editingItem by remember { mutableStateOf<ListItemDraft?>(null) }
    var pendingDeleteItem by remember { mutableStateOf<ListItemDraft?>(null) }
    var showTextColorPicker by remember { mutableStateOf(false) }
    var showLockedBgPicker by remember { mutableStateOf(false) }
    var showLockedTextPicker by remember { mutableStateOf(false) }

    if (showTextColorPicker) {
        ColorPickerDialog(
            title = stringResource(R.string.label_text_color),
            initialHex = formState.textColorHex,
            defaultHex = "#141C24",
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavorite = onToggleFavoriteColor,
            onColorSelected = { hex ->
                onRecordRecentColor(hex)
                onTextColorChange(hex)
                showTextColorPicker = false
            },
            onDismiss = { showTextColorPicker = false }
        )
    }

    if (showLockedBgPicker) {
        ColorPickerDialog(
            title = stringResource(R.string.phase75_locked_bg_color),
            initialHex = formState.lockedBgColorHex,
            defaultHex = "#ECEFF1",
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavorite = onToggleFavoriteColor,
            onColorSelected = { hex ->
                onRecordRecentColor(hex)
                onLockedBgColorChange(hex)
                showLockedBgPicker = false
            },
            onDismiss = { showLockedBgPicker = false }
        )
    }

    if (showLockedTextPicker) {
        ColorPickerDialog(
            title = stringResource(R.string.phase75_locked_text_color),
            initialHex = formState.lockedTextColorHex,
            defaultHex = "#37474F",
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavorite = onToggleFavoriteColor,
            onColorSelected = { hex ->
                onRecordRecentColor(hex)
                onLockedTextColorChange(hex)
                showLockedTextPicker = false
            },
            onDismiss = { showLockedTextPicker = false }
        )
    }

    if (showAddItemDialog) {
        ListItemEditorDialog(
            isEditMode = false,
            initialTitle = "",
            initialSubtitle = "",
            initialElementId = "",
            initialAction = ActionFormState(),
            projectPages = projectPages,
            projectLists = projectLists,
            resolveMediaFile = resolveMediaFile,
            onImportMedia = onImportMedia,
            onPreviewAction = onPreviewAction,
            onDismiss = { showAddItemDialog = false },
            onConfirm = { title, subtitle, action ->
                onAddItem(title, subtitle, action)
                showAddItemDialog = false
            },
            onConfirmWithElementId = { title, subtitle, elementId, action ->
                if (onAddItemWithElementId != null) {
                    onAddItemWithElementId(title, subtitle, elementId, action)
                } else {
                    onAddItem(title, subtitle, action)
                }
                showAddItemDialog = false
            }
        )
    }

    editingItem?.let { item ->
        ListItemEditorDialog(
            isEditMode = true,
            initialTitle = item.title,
            initialSubtitle = item.subtitle,
            initialElementId = item.elementId,
            initialAction = item.action,
            projectPages = projectPages,
            projectLists = projectLists,
            resolveMediaFile = resolveMediaFile,
            onImportMedia = onImportMedia,
            onPreviewAction = onPreviewAction,
            onDismiss = { editingItem = null },
            onConfirm = { title, subtitle, action ->
                onUpdateItem(item.tempId, title, subtitle, action)
                editingItem = null
            },
            onConfirmWithElementId = { title, subtitle, elementId, action ->
                if (onUpdateItemWithElementId != null) {
                    onUpdateItemWithElementId(item.tempId, title, subtitle, elementId, action)
                } else {
                    onUpdateItem(item.tempId, title, subtitle, action)
                }
                editingItem = null
            }
        )
    }

    pendingDeleteItem?.let { item ->
        DeleteElementDialog(
            elementName = item.title,
            titleRes = R.string.dialog_delete_item_title,
            messageRes = R.string.dialog_delete_item_message,
            onDismiss = { pendingDeleteItem = null },
            onConfirmDelete = {
                onDeleteItem(item.tempId)
                pendingDeleteItem = null
            }
        )
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = MaterialTheme.colorScheme.surface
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
                    modifier = Modifier.testTag("list_builder_back")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column {
                    Text(
                        text = stringResource(
                            if (formState.isEditMode) R.string.list_builder_edit_title
                            else R.string.list_builder_create_title
                        ),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    if (!parentPageName.isNullOrBlank()) {
                        Text(
                            text = stringResource(R.string.label_parent_page, parentPageName),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp)
        ) {
            item(key = "live_preview") {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.label_live_preview),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    RenderedProjectList(
                        title = formState.title,
                        backgroundColorHex = formState.backgroundColorHex,
                        textColorHex = formState.textColorHex,
                        textSizeSp = formState.textSizeSp,
                        itemSpacingDp = formState.itemSpacingDp,
                        isEnabled = formState.isEnabled,
                        itemTitlesAndSubtitles = formState.items.map { it.title to it.subtitle },
                        gradientStyle = formState.gradientStyle,
                        isPremium = formState.isPremium,
                        lockedBgColorHex = formState.lockedBgColorHex,
                        lockedTextColorHex = formState.lockedTextColorHex,
                        modifier = Modifier.testTag("list_live_preview")
                    )
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.6f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = stringResource(R.string.phase75_list_hidden_badge),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }

            item(key = "name_field") {
                OutlinedTextField(
                    value = formState.name,
                    onValueChange = onNameChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("list_name_input"),
                    label = { Text(stringResource(R.string.label_list_name)) },
                    placeholder = { Text(stringResource(R.string.placeholder_list_name)) },
                    isError = formState.nameError,
                    supportingText = if (formState.nameError) {
                        { Text(stringResource(R.string.error_list_name_empty)) }
                    } else null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                )
            }

            item(key = "title_field") {
                OutlinedTextField(
                    value = formState.title,
                    onValueChange = onTitleChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("list_title_input"),
                    label = { Text(stringResource(R.string.label_list_title)) },
                    placeholder = { Text(stringResource(R.string.placeholder_list_title)) },
                    isError = formState.titleError,
                    supportingText = if (formState.titleError) {
                        { Text(stringResource(R.string.error_list_title_empty)) }
                    } else null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                )
            }

            item(key = "element_id_field") {
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        OutlinedTextField(
                            value = formState.elementId,
                            onValueChange = onElementIdChange,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("list_element_id_input"),
                            label = { Text(stringResource(R.string.phase75_identifier_label)) },
                            placeholder = { Text("list_lessons") },
                            isError = formState.elementIdError != IdentifierValidationError.NONE,
                            singleLine = true,
                            shape = MaterialTheme.shapes.medium,
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                            )
                        )
                    }
                    Text(
                        text = when (formState.elementIdError) {
                            IdentifierValidationError.DUPLICATE -> stringResource(R.string.phase75_identifier_duplicate)
                            else -> Phase75Copy.IDENTIFIER_HELPER_FA
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (formState.elementIdError != IdentifierValidationError.NONE) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.padding(horizontal = 4.dp)
                    )
                }
            }

            item(key = "enabled_toggle") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable { onEnabledChange(!formState.isEnabled) }
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(
                            text = stringResource(R.string.label_enabled_state),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Switch(
                            checked = formState.isEnabled,
                            onCheckedChange = onEnabledChange,
                            modifier = Modifier.testTag("list_enabled_switch")
                        )
                    }
                }
            }

            item(key = "bg_color") {
                GradientEditorSection(
                    title = stringResource(R.string.label_bg_color),
                    gradientStyle = formState.gradientStyle,
                    defaultColorHex = formState.backgroundColorHex,
                    recentColors = recentColors,
                    favoriteColors = favoriteColors,
                    onToggleFavoriteColor = onToggleFavoriteColor,
                    onRecordRecentColor = onRecordRecentColor,
                    onGradientChanged = onGradientStyleChange
                )
            }

            item(key = "text_color") {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { showTextColorPicker = true }
                        .testTag("list_fg_picker_row")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(MaterialTheme.shapes.small)
                                    .background(Color(ColorHexUtils.parseColorIntSafe(formState.textColorHex, 0xFF141C24.toInt())))
                            )
                            Column {
                                Text(
                                    text = stringResource(R.string.label_text_color),
                                    style = MaterialTheme.typography.titleSmall
                                )
                                Text(
                                    text = formState.textColorHex,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Icon(
                            imageVector = Icons.Rounded.Palette,
                            contentDescription = stringResource(R.string.phase75_text_color_pick),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }

            item(key = "premium_config") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(
                        1.dp,
                        if (formState.isPremium) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onPremiumChange(!formState.isPremium) },
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Lock,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = stringResource(R.string.phase75_premium_toggle_title),
                                    style = MaterialTheme.typography.titleSmall
                                )
                            }
                            Switch(
                                checked = formState.isPremium,
                                onCheckedChange = onPremiumChange,
                                modifier = Modifier.testTag("list_premium_switch")
                            )
                        }

                        if (formState.isPremium) {
                            Text(
                                text = Phase75Copy.PREMIUM_ELEMENT_EXPLANATION_FA,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = PREMIUM_PRODUCT_ID,
                                    onValueChange = {},
                                    readOnly = true,
                                    enabled = false,
                                    label = { Text(stringResource(R.string.phase75_buy_vip_label)) },
                                    singleLine = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("list_premium_product_id_field")
                                )
                            }
                            Text(
                                text = Phase75Copy.BUY_VIP_HELP_FA,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { showLockedBgPicker = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("list_locked_bg_picker")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(MaterialTheme.shapes.extraSmall)
                                            .background(Color(ColorHexUtils.parseColorIntSafe(formState.lockedBgColorHex, 0xFFECEFF1.toInt())))
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.phase75_locked_bg_color), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { showLockedTextPicker = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("list_locked_text_picker")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(MaterialTheme.shapes.extraSmall)
                                            .background(Color(ColorHexUtils.parseColorIntSafe(formState.lockedTextColorHex, 0xFF37474F.toInt())))
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.phase75_locked_text_color), maxLines = 1)
                                }
                            }
                            OutlinedTextField(
                                value = formState.lockedMessage,
                                onValueChange = onLockedMessageChange,
                                label = { Text(stringResource(R.string.phase75_locked_message_label)) },
                                minLines = 2,
                                maxLines = 3,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("list_locked_message_input")
                            )
                        }
                    }
                }
            }

            item(key = "sliders") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    BuilderSliderRow(
                        label = stringResource(R.string.label_text_size),
                        valueText = stringResource(
                            R.string.unit_sp_value,
                            PersianDateFormatter.formatInt(formState.textSizeSp)
                        ),
                        value = formState.textSizeSp.toFloat(),
                        valueRange = ProjectList.MIN_TEXT_SIZE_SP.toFloat()..ProjectList.MAX_TEXT_SIZE_SP.toFloat(),
                        onValueChange = { onTextSizeChange(it.roundToInt()) },
                        testTag = "list_text_size_slider"
                    )

                    BuilderSliderRow(
                        label = stringResource(R.string.label_item_spacing),
                        valueText = stringResource(
                            R.string.unit_dp_value,
                            PersianDateFormatter.formatInt(formState.itemSpacingDp)
                        ),
                        value = formState.itemSpacingDp.toFloat(),
                        valueRange = ProjectList.MIN_SPACING_DP.toFloat()..ProjectList.MAX_SPACING_DP.toFloat(),
                        onValueChange = { onItemSpacingChange(it.roundToInt()) },
                        testTag = "list_spacing_slider"
                    )
                }
            }

            item(key = "items_header") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = stringResource(R.string.label_list_items_section),
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    FilledTonalButton(
                        onClick = { showAddItemDialog = true },
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("add_list_item_button"),
                        shape = MaterialTheme.shapes.medium
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(text = stringResource(R.string.action_add_list_item))
                    }
                }
            }

            if (formState.items.isEmpty()) {
                item(key = "items_empty") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Text(
                            text = stringResource(R.string.editor_list_empty_items),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(16.dp)
                        )
                    }
                }
            } else {
                itemsIndexed(
                    items = formState.items,
                    key = { _, item -> item.tempId }
                ) { index, item ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 14.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = item.title,
                                    style = MaterialTheme.typography.bodyLarge,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (item.subtitle.isNotBlank()) {
                                    Text(
                                        text = item.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                item.action.actionType?.let { actionType ->
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                                    ) {
                                        Icon(
                                            imageVector = actionType.iconVector(),
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(13.dp)
                                        )
                                        Text(
                                            text = stringResource(
                                                R.string.action_badge_assigned,
                                                stringResource(actionType.labelRes())
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                            }

                            IconButton(
                                onClick = { onMoveItem(item.tempId, MoveDirection.UP) },
                                enabled = index > 0
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowUpward,
                                    contentDescription = stringResource(R.string.action_move_up),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(
                                onClick = { onMoveItem(item.tempId, MoveDirection.DOWN) },
                                enabled = index < formState.items.lastIndex
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ArrowDownward,
                                    contentDescription = stringResource(R.string.action_move_down),
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { editingItem = item }) {
                                Icon(
                                    imageVector = Icons.Outlined.Edit,
                                    contentDescription = stringResource(R.string.action_edit_project),
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            IconButton(onClick = { pendingDeleteItem = item }) {
                                Icon(
                                    imageVector = Icons.Outlined.Delete,
                                    contentDescription = stringResource(R.string.action_delete_project),
                                    tint = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        }
                    }
                }
            }

            item(key = "save_action") {
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onSaveClick,
                    enabled = !formState.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("save_list_element"),
                    shape = MaterialTheme.shapes.medium
                ) {
                    if (formState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        text = stringResource(R.string.action_save_list),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}
