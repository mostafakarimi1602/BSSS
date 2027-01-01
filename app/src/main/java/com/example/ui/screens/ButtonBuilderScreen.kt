package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Slider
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
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PersianDateFormatter
import android.net.Uri
import com.example.models.ActionFormState
import com.example.models.AppIconLibrary
import com.example.models.BackgroundGradientStyle
import com.example.models.ButtonFormState
import com.example.models.ButtonIconKey
import com.example.models.ButtonWidthMode
import com.example.models.ColorHexUtils
import com.example.models.IdentifierValidationError
import com.example.models.MediaKind
import com.example.models.PREMIUM_PRODUCT_ID
import com.example.models.Phase75Copy
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.models.ProjectPage
import com.example.storage.ImportedMediaAsset
import com.example.ui.components.ActionConfigSection
import com.example.ui.components.ColorPickerDialog
import com.example.ui.components.GradientEditorSection
import com.example.ui.components.IconPickerDialog
import com.example.ui.components.RenderedProjectButton
import com.example.ui.components.toMeta
import java.io.File
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ButtonBuilderScreen(
    formState: ButtonFormState,
    parentPageName: String?,
    projectPages: List<ProjectPage>,
    projectLists: List<ProjectList>,
    resolveMediaFile: (String?) -> File?,
    onBackClick: () -> Unit,
    onNameChange: (String) -> Unit,
    onDisplayTextChange: (String) -> Unit,
    onBgColorChange: (String) -> Unit,
    onTextColorChange: (String) -> Unit,
    onTextSizeChange: (Int) -> Unit,
    onWidthModeChange: (ButtonWidthMode) -> Unit,
    onCustomWidthChange: (Int) -> Unit,
    onHeightChange: (Int) -> Unit,
    onCornerRadiusChange: (Int) -> Unit,
    onIconSelect: (ButtonIconKey) -> Unit,
    onActionChange: (ActionFormState) -> Unit,
    onImportMedia: (MediaKind, Uri, (ImportedMediaAsset) -> Unit, () -> Unit) -> Unit,
    onPreviewAction: (ActionFormState) -> Unit,
    onEnabledChange: (Boolean) -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier,
    recentColors: List<String> = emptyList(),
    favoriteColors: List<String> = emptyList(),
    onRecordRecentColor: (String) -> Unit = {},
    onToggleFavoriteColor: (String) -> Unit = {},
    onElementIdChange: (String) -> Unit = {},
    onGradientStyleChange: (BackgroundGradientStyle) -> Unit = {},
    onCustomIconSelect: (String?, String?) -> Unit = { _, _ -> },
    onPremiumChange: (Boolean) -> Unit = {},
    onLockedBgColorChange: (String) -> Unit = {},
    onLockedTextColorChange: (String) -> Unit = {},
    onLockedMessageChange: (String) -> Unit = {}
) {
    var showIconPickerDialog by remember { mutableStateOf(false) }
    var showTextColorPicker by remember { mutableStateOf(false) }
    var showLockedBgPicker by remember { mutableStateOf(false) }
    var showLockedTextPicker by remember { mutableStateOf(false) }

    if (showIconPickerDialog) {
        IconPickerDialog(
            initialIconKey = formState.effectiveIconKey.takeIf { it != "none" },
            initialIconColorHex = formState.iconColorHex,
            fallbackTintHex = formState.textColorHex,
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavoriteColor = onToggleFavoriteColor,
            onRecordRecentColor = onRecordRecentColor,
            onConfirm = { key, colorHex ->
                onCustomIconSelect(key, colorHex)
                showIconPickerDialog = false
            },
            onDismiss = { showIconPickerDialog = false }
        )
    }

    if (showTextColorPicker) {
        ColorPickerDialog(
            title = stringResource(R.string.label_text_color),
            initialHex = formState.textColorHex,
            defaultHex = "#FFFFFF",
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
            defaultHex = "#455A64",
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
            defaultHex = "#FFFFFF",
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
                    modifier = Modifier.testTag("button_builder_back")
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
                            if (formState.isEditMode) R.string.button_builder_edit_title
                            else R.string.button_builder_create_title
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

        // Live Preview pinned near top for immediate feedback
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .padding(horizontal = 20.dp, vertical = 8.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    text = stringResource(R.string.label_live_preview),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.align(Alignment.Start)
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 6.dp),
                    contentAlignment = Alignment.Center
                ) {
                    RenderedProjectButton(
                        displayText = formState.displayText,
                        backgroundColorHex = formState.backgroundColorHex,
                        textColorHex = formState.textColorHex,
                        textSizeSp = formState.textSizeSp,
                        widthMode = formState.widthMode,
                        customWidthDp = formState.customWidthDp,
                        heightDp = formState.heightDp,
                        cornerRadiusDp = formState.cornerRadiusDp,
                        iconKey = formState.iconKey,
                        isEnabled = formState.isEnabled,
                        gradientStyle = formState.gradientStyle,
                        customIconKey = formState.customIconKey,
                        iconColorHex = formState.iconColorHex,
                        isPremium = formState.isPremium,
                        lockedBgColorHex = formState.lockedBgColorHex,
                        lockedTextColorHex = formState.lockedTextColorHex,
                        modifier = Modifier.testTag("button_live_preview")
                    )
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
            item(key = "name_field") {
                OutlinedTextField(
                    value = formState.name,
                    onValueChange = onNameChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("button_name_input"),
                    label = { Text(stringResource(R.string.label_button_name)) },
                    placeholder = { Text(stringResource(R.string.placeholder_button_name)) },
                    isError = formState.nameError,
                    supportingText = if (formState.nameError) {
                        { Text(stringResource(R.string.error_button_name_empty)) }
                    } else null,
                    singleLine = true,
                    shape = MaterialTheme.shapes.medium,
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest,
                        unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLowest
                    )
                )
            }

            item(key = "text_field") {
                OutlinedTextField(
                    value = formState.displayText,
                    onValueChange = onDisplayTextChange,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("button_text_input"),
                    label = { Text(stringResource(R.string.label_button_text)) },
                    placeholder = { Text(stringResource(R.string.placeholder_button_text)) },
                    isError = formState.displayTextError,
                    supportingText = if (formState.displayTextError) {
                        { Text(stringResource(R.string.error_button_text_empty)) }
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
                                .testTag("button_element_id_input"),
                            label = { Text(stringResource(R.string.phase75_identifier_label)) },
                            placeholder = { Text("btn_home") },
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
                            modifier = Modifier.testTag("button_enabled_switch")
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
                        .testTag("btn_fg_picker_row")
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
                                    .background(Color(ColorHexUtils.parseColorIntSafe(formState.textColorHex, 0xFFFFFFFF.toInt())))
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

            item(key = "dimensions") {
                Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                    BuilderSliderRow(
                        label = stringResource(R.string.label_text_size),
                        valueText = stringResource(
                            R.string.unit_sp_value,
                            PersianDateFormatter.formatInt(formState.textSizeSp)
                        ),
                        value = formState.textSizeSp.toFloat(),
                        valueRange = ProjectButton.MIN_TEXT_SIZE_SP.toFloat()..ProjectButton.MAX_TEXT_SIZE_SP.toFloat(),
                        onValueChange = { onTextSizeChange(it.roundToInt()) },
                        testTag = "button_text_size_slider"
                    )

                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = stringResource(R.string.label_button_width),
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            FilterChip(
                                selected = formState.widthMode == ButtonWidthMode.FULL_WIDTH,
                                onClick = { onWidthModeChange(ButtonWidthMode.FULL_WIDTH) },
                                label = { Text(stringResource(R.string.width_mode_full)) },
                                modifier = Modifier.testTag("button_width_full")
                            )
                            FilterChip(
                                selected = formState.widthMode == ButtonWidthMode.WRAP_CONTENT,
                                onClick = { onWidthModeChange(ButtonWidthMode.WRAP_CONTENT) },
                                label = { Text(stringResource(R.string.width_mode_wrap)) },
                                modifier = Modifier.testTag("button_width_wrap")
                            )
                            FilterChip(
                                selected = formState.widthMode == ButtonWidthMode.CUSTOM,
                                onClick = { onWidthModeChange(ButtonWidthMode.CUSTOM) },
                                label = { Text(stringResource(R.string.width_mode_custom)) },
                                modifier = Modifier.testTag("button_width_custom")
                            )
                        }
                    }

                    if (formState.widthMode == ButtonWidthMode.CUSTOM) {
                        BuilderSliderRow(
                            label = stringResource(R.string.label_custom_width),
                            valueText = stringResource(
                                R.string.unit_dp_value,
                                PersianDateFormatter.formatInt(formState.customWidthDp)
                            ),
                            value = formState.customWidthDp.toFloat(),
                            valueRange = ProjectButton.MIN_CUSTOM_WIDTH_DP.toFloat()..ProjectButton.MAX_CUSTOM_WIDTH_DP.toFloat(),
                            onValueChange = { onCustomWidthChange(it.roundToInt()) },
                            testTag = "button_custom_width_slider"
                        )
                    }

                    BuilderSliderRow(
                        label = stringResource(R.string.label_button_height),
                        valueText = stringResource(
                            R.string.unit_dp_value,
                            PersianDateFormatter.formatInt(formState.heightDp)
                        ),
                        value = formState.heightDp.toFloat(),
                        valueRange = ProjectButton.MIN_HEIGHT_DP.toFloat()..ProjectButton.MAX_HEIGHT_DP.toFloat(),
                        onValueChange = { onHeightChange(it.roundToInt()) },
                        testTag = "button_height_slider"
                    )

                    BuilderSliderRow(
                        label = stringResource(R.string.label_corner_radius),
                        valueText = stringResource(
                            R.string.unit_dp_value,
                            PersianDateFormatter.formatInt(formState.cornerRadiusDp)
                        ),
                        value = formState.cornerRadiusDp.toFloat(),
                        valueRange = ProjectButton.MIN_CORNER_RADIUS_DP.toFloat()..ProjectButton.MAX_CORNER_RADIUS_DP.toFloat(),
                        onValueChange = { onCornerRadiusChange(it.roundToInt()) },
                        testTag = "button_corner_slider"
                    )
                }
            }

            item(key = "icon_picker") {
                val activeDef = AppIconLibrary.findByKey(formState.customIconKey)
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(MaterialTheme.shapes.small)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                    contentAlignment = Alignment.Center
                                ) {
                                    val previewVec = activeDef?.imageVector ?: formState.iconKey.toMeta().icon
                                    if (previewVec != null) {
                                        Icon(
                                            imageVector = previewVec,
                                            contentDescription = activeDef?.labelFa,
                                            tint = Color(
                                                ColorHexUtils.parseColorIntSafe(
                                                    formState.iconColorHex ?: formState.textColorHex,
                                                    0xFFFFFFFF.toInt()
                                                )
                                            ),
                                            modifier = Modifier.size(22.dp)
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Block,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                }
                                Column {
                                    Text(
                                        text = stringResource(R.string.label_optional_icon),
                                        style = MaterialTheme.typography.titleSmall
                                    )
                                    Text(
                                        text = activeDef?.labelFa
                                            ?: stringResource(formState.iconKey.toMeta().labelRes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            OutlinedButton(
                                onClick = { showIconPickerDialog = true },
                                modifier = Modifier.testTag("button_open_icon_library")
                            ) {
                                Icon(Icons.Rounded.Widgets, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(stringResource(R.string.phase75_choose_icon_library))
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            ButtonIconKey.entries.take(6).forEach { iconKey ->
                                val meta = iconKey.toMeta()
                                val selected = formState.customIconKey == null && formState.iconKey == iconKey ||
                                    formState.customIconKey == iconKey.key
                                FilterChip(
                                    selected = selected,
                                    onClick = { onIconSelect(iconKey) },
                                    leadingIcon = {
                                        Icon(
                                            imageVector = meta.icon ?: Icons.Rounded.Block,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    },
                                    label = { Text(stringResource(meta.labelRes)) },
                                    modifier = Modifier.testTag("button_icon_chip_${iconKey.key}")
                                )
                            }
                        }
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
                                modifier = Modifier.testTag("button_premium_switch")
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
                                        .testTag("button_premium_product_id_field")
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
                                        .testTag("button_locked_bg_picker")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(MaterialTheme.shapes.extraSmall)
                                            .background(Color(ColorHexUtils.parseColorIntSafe(formState.lockedBgColorHex, 0xFF455A64.toInt())))
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.phase75_locked_bg_color), maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = { showLockedTextPicker = true },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("button_locked_text_picker")
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(14.dp)
                                            .clip(MaterialTheme.shapes.extraSmall)
                                            .background(Color(ColorHexUtils.parseColorIntSafe(formState.lockedTextColorHex, 0xFFFFFFFF.toInt())))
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
                                    .testTag("button_locked_message_input")
                            )
                        }
                    }
                }
            }

            item(key = "action_configuration") {
                ActionConfigSection(
                    actionState = formState.action,
                    pages = projectPages,
                    lists = projectLists,
                    resolveMediaFile = resolveMediaFile,
                    onActionStateChange = onActionChange,
                    onImportMedia = onImportMedia,
                    onPreviewAction = onPreviewAction
                )
            }

            item(key = "save_action") {
                Spacer(modifier = Modifier.height(6.dp))
                Button(
                    onClick = onSaveClick,
                    enabled = !formState.isSaving,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("save_button_element"),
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
                        text = stringResource(R.string.action_save_button),
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold)
                    )
                }
                Spacer(modifier = Modifier.height(20.dp))
            }
        }
    }
}

@Composable
fun BuilderSliderRow(
    label: String,
    valueText: String,
    value: Float,
    valueRange: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
    testTag: String
) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface
            )
            Box(
                modifier = Modifier
                    .clip(MaterialTheme.shapes.small)
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 10.dp, vertical = 3.dp)
            ) {
                Text(
                    text = valueText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimaryContainer
                )
            }
        }
        Slider(
            value = value,
            onValueChange = onValueChange,
            valueRange = valueRange,
            modifier = Modifier
                .fillMaxWidth()
                .testTag(testTag)
        )
    }
}
