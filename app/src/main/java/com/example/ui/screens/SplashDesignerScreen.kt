package com.example.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.ScrollableTabRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PersianDateFormatter
import com.example.models.ColorHexUtils
import com.example.models.SplashAnimationPreset
import com.example.models.SplashBackgroundType
import com.example.models.SplashImageScale
import com.example.models.SplashLogoSource
import com.example.models.SplashScreenConfig
import com.example.models.SplashTemplateId
import com.example.models.SplashTemplates
import com.example.models.SplashTextAlign
import com.example.ui.components.ColorPickerDialog
import com.example.ui.components.GradientEditorSection
import com.example.ui.components.SplashPreviewPhoneFrame
import com.example.ui.splash.SplashDesignerUiState
import java.io.File
import java.util.Locale

private enum class SplashDesignerTab(val labelRes: Int, val testTag: String) {
    TEMPLATES(R.string.splash_tab_templates, "splash_tab_templates"),
    BACKGROUND(R.string.splash_tab_background, "splash_tab_background"),
    LOGO(R.string.splash_tab_logo, "splash_tab_logo"),
    TEXT(R.string.splash_tab_text, "splash_tab_text"),
    ANIMATION(R.string.splash_tab_animation, "splash_tab_animation")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SplashDesignerScreen(
    uiState: SplashDesignerUiState,
    recentColors: List<String>,
    favoriteColors: List<String>,
    onRecordRecentColor: (String) -> Unit,
    onToggleFavoriteColor: (String) -> Unit,
    resolveFile: (String?) -> File?,
    onBackClick: () -> Unit,
    onUpdateConfig: ((SplashScreenConfig) -> SplashScreenConfig) -> Unit,
    onApplyTemplate: (SplashTemplateId) -> Unit,
    onReplayClick: () -> Unit,
    onPickBackgroundUri: (android.content.Context, android.net.Uri) -> Unit,
    onRemoveBackgroundImage: () -> Unit,
    onPickLogoUri: (android.content.Context, android.net.Uri) -> Unit,
    onRemoveLogoImage: () -> Unit,
    onSaveClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var activeTab by remember { mutableStateOf(SplashDesignerTab.TEMPLATES) }
    var showBgColorPicker by remember { mutableStateOf(false) }
    var showTextColorPicker by remember { mutableStateOf(false) }

    val bgPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickBackgroundUri(context, uri) }
    val bgDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onPickBackgroundUri(context, uri) }

    val logoPhotoLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri -> if (uri != null) onPickLogoUri(context, uri) }
    val logoDocLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onPickLogoUri(context, uri) }

    val config = uiState.config
    val project = uiState.project

    if (showBgColorPicker) {
        ColorPickerDialog(
            title = stringResource(R.string.splash_bg_pick_color),
            initialHex = config.bgColorHex,
            defaultHex = "#0B2540",
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavorite = onToggleFavoriteColor,
            onColorSelected = { hex ->
                onRecordRecentColor(hex)
                onUpdateConfig { it.copy(bgColorHex = hex) }
                showBgColorPicker = false
            },
            onDismiss = { showBgColorPicker = false }
        )
    }

    if (showTextColorPicker) {
        ColorPickerDialog(
            title = stringResource(R.string.splash_text_color_label),
            initialHex = config.textColorHex,
            defaultHex = "#FFFFFF",
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavorite = onToggleFavoriteColor,
            onColorSelected = { hex ->
                onRecordRecentColor(hex)
                onUpdateConfig { it.copy(textColorHex = hex) }
                showTextColorPicker = false
            },
            onDismiss = { showTextColorPicker = false }
        )
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Header bar
        Surface(
            color = MaterialTheme.colorScheme.surface,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onBackClick,
                    modifier = Modifier.testTag("splash_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.splash_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (project != null) {
                        Text(
                            text = project.name,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                Button(
                    onClick = onSaveClick,
                    enabled = !uiState.isSaving && !uiState.isImportingImage && project != null,
                    modifier = Modifier
                        .padding(end = 4.dp)
                        .testTag("splash_save_button")
                ) {
                    if (uiState.isSaving) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.splash_action_save))
                }
            }
        }

        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .testTag("splash_designer_list"),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Enable / disable switch card
            item(key = "enable_card") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
                            Text(
                                text = stringResource(R.string.splash_enable_title),
                                style = MaterialTheme.typography.titleSmall
                            )
                            Text(
                                text = stringResource(R.string.splash_enable_desc),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Switch(
                            checked = config.enabled,
                            onCheckedChange = { enabled -> onUpdateConfig { it.copy(enabled = enabled) } },
                            modifier = Modifier.testTag("splash_enable_switch")
                        )
                    }
                }
            }

            // Live phone preview + replay button
            item(key = "preview") {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 16.dp, horizontal = 12.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        SplashPreviewPhoneFrame(
                            config = config,
                            appName = project?.name.orEmpty(),
                            appIconFile = resolveFile(project?.iconFilePath),
                            bgImageFile = resolveFile(config.bgImageRelativePath),
                            customLogoFile = resolveFile(config.customLogoRelativePath),
                            replayToken = uiState.replayToken
                        )
                        if (uiState.isImportingImage) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                Text(
                                    text = stringResource(R.string.splash_importing_image),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = onReplayClick,
                            modifier = Modifier.testTag("splash_replay_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Replay,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(stringResource(R.string.splash_action_replay))
                        }
                    }
                }
            }

            // Category Tabs
            item(key = "tabs") {
                ScrollableTabRow(
                    selectedTabIndex = activeTab.ordinal,
                    edgePadding = 0.dp,
                    containerColor = Color.Transparent
                ) {
                    SplashDesignerTab.entries.forEach { tab ->
                        Tab(
                            selected = activeTab == tab,
                            onClick = { activeTab = tab },
                            text = { Text(stringResource(tab.labelRes)) },
                            modifier = Modifier.testTag(tab.testTag)
                        )
                    }
                }
            }

            // Active Tab Controls
            item(key = "tab_content_${activeTab.name}") {
                when (activeTab) {
                    SplashDesignerTab.TEMPLATES -> TemplatesTabContent(
                        selectedId = config.templateId,
                        onSelectTemplate = onApplyTemplate
                    )

                    SplashDesignerTab.BACKGROUND -> BackgroundTabContent(
                        config = config,
                        recentColors = recentColors,
                        favoriteColors = favoriteColors,
                        onRecordRecentColor = onRecordRecentColor,
                        onToggleFavoriteColor = onToggleFavoriteColor,
                        onUpdateConfig = onUpdateConfig,
                        onOpenSolidColorPicker = { showBgColorPicker = true },
                        onPickImage = {
                            bgPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onPickFromFiles = { bgDocLauncher.launch(arrayOf("image/*")) },
                        onRemoveImage = onRemoveBackgroundImage
                    )

                    SplashDesignerTab.LOGO -> LogoTabContent(
                        config = config,
                        onUpdateConfig = onUpdateConfig,
                        onPickLogo = {
                            logoPhotoLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        onPickFromFiles = { logoDocLauncher.launch(arrayOf("image/*")) },
                        onRemoveLogo = onRemoveLogoImage
                    )

                    SplashDesignerTab.TEXT -> TextTabContent(
                        config = config,
                        onUpdateConfig = onUpdateConfig,
                        onOpenTextColorPicker = { showTextColorPicker = true }
                    )

                    SplashDesignerTab.ANIMATION -> AnimationTabContent(
                        config = config,
                        onUpdateConfig = onUpdateConfig,
                        onReplay = onReplayClick
                    )
                }
            }

            item(key = "bottom_space") { Spacer(modifier = Modifier.height(24.dp)) }
        }
    }
}

@Composable
private fun TemplatesTabContent(
    selectedId: SplashTemplateId?,
    onSelectTemplate: (SplashTemplateId) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            text = stringResource(R.string.splash_templates_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        SplashTemplates.all.chunked(2).forEach { pair ->
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                pair.forEach { preset ->
                    val isSelected = selectedId == preset.id
                    val brush = remember(preset.previewColors) {
                        Brush.linearGradient(
                            preset.previewColors.map {
                                Color(ColorHexUtils.parseColorIntSafe(it, 0xFF0B2540.toInt()))
                            }
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            width = if (isSelected) 2.5.dp else 1.dp,
                            color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .clickable { onSelectTemplate(preset.id) }
                            .testTag("splash_template_${preset.id.key}")
                    ) {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(74.dp)
                                    .background(brush),
                                contentAlignment = Alignment.Center
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(28.dp)
                                        .clip(CircleShape)
                                        .background(
                                            Color(ColorHexUtils.parseColorIntSafe(preset.accentHex, 0xFFFFFFFF.toInt()))
                                                .copy(alpha = 0.85f)
                                        )
                                )
                                if (isSelected) {
                                    Surface(
                                        shape = CircleShape,
                                        color = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier
                                            .align(Alignment.TopEnd)
                                            .padding(6.dp)
                                            .size(22.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Check,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimary,
                                            modifier = Modifier.padding(3.dp)
                                        )
                                    }
                                }
                            }
                            Text(
                                text = stringResource(templateLabelRes(preset.id)),
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(start = 10.dp, end = 10.dp, bottom = 10.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BackgroundTabContent(
    config: SplashScreenConfig,
    recentColors: List<String>,
    favoriteColors: List<String>,
    onRecordRecentColor: (String) -> Unit,
    onToggleFavoriteColor: (String) -> Unit,
    onUpdateConfig: ((SplashScreenConfig) -> SplashScreenConfig) -> Unit,
    onOpenSolidColorPicker: () -> Unit,
    onPickImage: () -> Unit,
    onPickFromFiles: () -> Unit,
    onRemoveImage: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.splash_bg_type_label), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = config.backgroundType == SplashBackgroundType.SOLID,
                onClick = { onUpdateConfig { it.copy(backgroundType = SplashBackgroundType.SOLID) } },
                label = { Text(stringResource(R.string.splash_bg_solid)) },
                modifier = Modifier.testTag("splash_bg_solid_chip")
            )
            FilterChip(
                selected = config.backgroundType == SplashBackgroundType.GRADIENT,
                onClick = { onUpdateConfig { it.copy(backgroundType = SplashBackgroundType.GRADIENT) } },
                label = { Text(stringResource(R.string.splash_bg_gradient)) },
                modifier = Modifier.testTag("splash_bg_gradient_chip")
            )
            FilterChip(
                selected = config.backgroundType == SplashBackgroundType.IMAGE,
                onClick = { onUpdateConfig { it.copy(backgroundType = SplashBackgroundType.IMAGE) } },
                label = { Text(stringResource(R.string.splash_bg_image)) },
                modifier = Modifier.testTag("splash_bg_image_chip")
            )
        }

        when (config.backgroundType) {
            SplashBackgroundType.SOLID -> {
                ColorSwatchButton(
                    label = stringResource(R.string.splash_bg_pick_color),
                    hex = config.bgColorHex,
                    onClick = onOpenSolidColorPicker,
                    testTag = "splash_bg_color_button"
                )
            }
            SplashBackgroundType.GRADIENT -> {
                GradientEditorSection(
                    title = stringResource(R.string.splash_bg_gradient_title),
                    gradientStyle = config.bgGradient,
                    defaultColorHex = config.bgColorHex,
                    recentColors = recentColors,
                    favoriteColors = favoriteColors,
                    onToggleFavoriteColor = onToggleFavoriteColor,
                    onRecordRecentColor = onRecordRecentColor,
                    onGradientChanged = { style -> onUpdateConfig { it.copy(bgGradient = style) } }
                )
            }
            SplashBackgroundType.IMAGE -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = onPickImage,
                        modifier = Modifier.weight(1f).testTag("splash_bg_pick_image_button")
                    ) {
                        Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.splash_bg_pick_image), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = onPickFromFiles,
                        modifier = Modifier.testTag("splash_bg_pick_file_button")
                    ) {
                        Icon(Icons.Rounded.FolderOpen, contentDescription = stringResource(R.string.image_pick_from_files))
                    }
                }
                if (!config.bgImageRelativePath.isNullOrBlank()) {
                    TextButton(
                        onClick = onRemoveImage,
                        modifier = Modifier.testTag("splash_bg_remove_image_button")
                    ) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.splash_bg_remove_image))
                    }
                }
                Text(stringResource(R.string.splash_bg_scale_label), style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        SplashImageScale.CROP to R.string.splash_bg_scale_crop,
                        SplashImageScale.FIT to R.string.splash_bg_scale_fit,
                        SplashImageScale.FILL to R.string.splash_bg_scale_fill
                    ).forEach { (scale, labelRes) ->
                        FilterChip(
                            selected = config.bgImageScale == scale,
                            onClick = { onUpdateConfig { it.copy(bgImageScale = scale) } },
                            label = { Text(stringResource(labelRes)) }
                        )
                    }
                }
                Text(stringResource(R.string.splash_position_x), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = config.bgOffsetX,
                    onValueChange = { x -> onUpdateConfig { it.copy(bgOffsetX = x) } },
                    valueRange = -1f..1f
                )
                Text(stringResource(R.string.splash_position_y), style = MaterialTheme.typography.labelMedium)
                Slider(
                    value = config.bgOffsetY,
                    onValueChange = { y -> onUpdateConfig { it.copy(bgOffsetY = y) } },
                    valueRange = -1f..1f
                )
                TextButton(onClick = { onUpdateConfig { it.copy(bgOffsetX = 0f, bgOffsetY = 0f) } }) {
                    Text(stringResource(R.string.splash_reset_position))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun LogoTabContent(
    config: SplashScreenConfig,
    onUpdateConfig: ((SplashScreenConfig) -> SplashScreenConfig) -> Unit,
    onPickLogo: () -> Unit,
    onPickFromFiles: () -> Unit,
    onRemoveLogo: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.splash_logo_source_label), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = config.logoSource == SplashLogoSource.APP_ICON,
                onClick = { onUpdateConfig { it.copy(logoSource = SplashLogoSource.APP_ICON) } },
                label = { Text(stringResource(R.string.splash_logo_app_icon)) },
                modifier = Modifier.testTag("splash_logo_app_icon_chip")
            )
            FilterChip(
                selected = config.logoSource == SplashLogoSource.CUSTOM_IMAGE,
                onClick = { onUpdateConfig { it.copy(logoSource = SplashLogoSource.CUSTOM_IMAGE) } },
                label = { Text(stringResource(R.string.splash_logo_custom)) },
                modifier = Modifier.testTag("splash_logo_custom_chip")
            )
            FilterChip(
                selected = config.logoSource == SplashLogoSource.NONE,
                onClick = { onUpdateConfig { it.copy(logoSource = SplashLogoSource.NONE) } },
                label = { Text(stringResource(R.string.splash_logo_none)) },
                modifier = Modifier.testTag("splash_logo_none_chip")
            )
        }

        if (config.logoSource == SplashLogoSource.CUSTOM_IMAGE) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onPickLogo,
                    modifier = Modifier.weight(1f).testTag("splash_logo_pick_button")
                ) {
                    Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.splash_logo_pick_image), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onPickFromFiles,
                    modifier = Modifier.testTag("splash_logo_pick_file_button")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = stringResource(R.string.image_pick_from_files))
                }
            }
            if (!config.customLogoRelativePath.isNullOrBlank()) {
                TextButton(onClick = onRemoveLogo) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.splash_logo_remove_image))
                }
            }
        }

        if (config.logoSource != SplashLogoSource.NONE) {
            Text(
                text = stringResource(R.string.splash_logo_aspect_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = stringResource(R.string.splash_logo_size_label, PersianDateFormatter.formatInt(config.logoSizeDp)),
                style = MaterialTheme.typography.labelLarge
            )
            Slider(
                value = config.logoSizeDp.toFloat(),
                onValueChange = { v -> onUpdateConfig { it.copy(logoSizeDp = v.toInt()) } },
                valueRange = SplashScreenConfig.MIN_LOGO_SIZE_DP.toFloat()..SplashScreenConfig.MAX_LOGO_SIZE_DP.toFloat()
            )
        }

        Text(stringResource(R.string.splash_position_x), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = config.logoOffsetX,
            onValueChange = { x -> onUpdateConfig { it.copy(logoOffsetX = x) } },
            valueRange = -0.35f..0.35f
        )
        Text(stringResource(R.string.splash_position_y), style = MaterialTheme.typography.labelMedium)
        Slider(
            value = config.logoOffsetY,
            onValueChange = { y -> onUpdateConfig { it.copy(logoOffsetY = y) } },
            valueRange = -0.35f..0.35f
        )
        TextButton(onClick = { onUpdateConfig { it.copy(logoOffsetX = 0f, logoOffsetY = -0.06f) } }) {
            Text(stringResource(R.string.splash_reset_position))
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TextTabContent(
    config: SplashScreenConfig,
    onUpdateConfig: ((SplashScreenConfig) -> SplashScreenConfig) -> Unit,
    onOpenTextColorPicker: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(R.string.splash_show_title), style = MaterialTheme.typography.titleSmall)
            Switch(
                checked = config.showTitle,
                onCheckedChange = { show -> onUpdateConfig { it.copy(showTitle = show) } }
            )
        }
        OutlinedTextField(
            value = config.title,
            onValueChange = { txt -> onUpdateConfig { it.copy(title = txt) } },
            label = { Text(stringResource(R.string.splash_title_label)) },
            placeholder = { Text(stringResource(R.string.splash_title_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("splash_title_input")
        )

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(stringResource(R.string.splash_show_subtitle), style = MaterialTheme.typography.titleSmall)
            Switch(
                checked = config.showSubtitle,
                onCheckedChange = { show -> onUpdateConfig { it.copy(showSubtitle = show) } }
            )
        }
        OutlinedTextField(
            value = config.subtitle,
            onValueChange = { txt -> onUpdateConfig { it.copy(subtitle = txt) } },
            label = { Text(stringResource(R.string.splash_subtitle_label)) },
            placeholder = { Text(stringResource(R.string.splash_subtitle_placeholder)) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("splash_subtitle_input")
        )

        ColorSwatchButton(
            label = stringResource(R.string.splash_text_color_label),
            hex = config.textColorHex,
            onClick = onOpenTextColorPicker,
            testTag = "splash_text_color_button"
        )

        Text(
            text = stringResource(R.string.splash_title_size_label, PersianDateFormatter.formatInt(config.titleSizeSp)),
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            value = config.titleSizeSp.toFloat(),
            onValueChange = { v -> onUpdateConfig { it.copy(titleSizeSp = v.toInt()) } },
            valueRange = SplashScreenConfig.MIN_TITLE_SIZE_SP.toFloat()..SplashScreenConfig.MAX_TITLE_SIZE_SP.toFloat()
        )

        Text(
            text = stringResource(R.string.splash_subtitle_size_label, PersianDateFormatter.formatInt(config.subtitleSizeSp)),
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            value = config.subtitleSizeSp.toFloat(),
            onValueChange = { v -> onUpdateConfig { it.copy(subtitleSizeSp = v.toInt()) } },
            valueRange = SplashScreenConfig.MIN_SUBTITLE_SIZE_SP.toFloat()..SplashScreenConfig.MAX_SUBTITLE_SIZE_SP.toFloat()
        )

        Text(stringResource(R.string.splash_text_align_label), style = MaterialTheme.typography.titleSmall)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                SplashTextAlign.CENTER to R.string.splash_align_center,
                SplashTextAlign.START to R.string.splash_align_start,
                SplashTextAlign.END to R.string.splash_align_end
            ).forEach { (align, labelRes) ->
                FilterChip(
                    selected = config.textAlign == align,
                    onClick = { onUpdateConfig { it.copy(textAlign = align) } },
                    label = { Text(stringResource(labelRes)) }
                )
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AnimationTabContent(
    config: SplashScreenConfig,
    onUpdateConfig: ((SplashScreenConfig) -> SplashScreenConfig) -> Unit,
    onReplay: () -> Unit
) {
    val secondsText = remember(config.durationMs) {
        String.format(Locale.US, "%.1f", config.durationMs / 1000f)
    }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(stringResource(R.string.splash_animation_label), style = MaterialTheme.typography.titleSmall)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            SplashAnimationPreset.entries.forEach { preset ->
                FilterChip(
                    selected = config.animationPreset == preset,
                    onClick = {
                        onUpdateConfig {
                            it.copy(
                                animationPreset = preset,
                                durationMs = preset.defaultDurationMs
                            )
                        }
                        onReplay()
                    },
                    label = { Text(stringResource(animationLabelRes(preset))) },
                    modifier = Modifier.testTag("splash_anim_${preset.key}")
                )
            }
        }
        Text(
            text = stringResource(R.string.splash_duration_label, secondsText),
            style = MaterialTheme.typography.labelLarge
        )
        Slider(
            value = config.durationMs.toFloat(),
            onValueChange = { ms -> onUpdateConfig { it.copy(durationMs = ms.toInt()) } },
            valueRange = SplashScreenConfig.MIN_DURATION_MS.toFloat()..SplashScreenConfig.MAX_DURATION_MS.toFloat(),
            steps = 26,
            modifier = Modifier.testTag("splash_duration_slider")
        )
    }
}

@Composable
private fun ColorSwatchButton(
    label: String,
    hex: String,
    onClick: () -> Unit,
    testTag: String
) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .testTag(testTag)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(30.dp)
                    .clip(CircleShape)
                    .background(Color(ColorHexUtils.parseColorIntSafe(hex, 0xFF0B2540.toInt())))
                    .padding(2.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(label, style = MaterialTheme.typography.bodyMedium)
                Text(hex.uppercase(), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.Rounded.Palette, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        }
    }
}

fun templateLabelRes(id: SplashTemplateId): Int = when (id) {
    SplashTemplateId.MINIMAL -> R.string.splash_template_minimal
    SplashTemplateId.MODERN_TECH -> R.string.splash_template_modern_tech
    SplashTemplateId.GRADIENT -> R.string.splash_template_gradient
    SplashTemplateId.DARK_PREMIUM -> R.string.splash_template_dark_premium
    SplashTemplateId.COLORFUL -> R.string.splash_template_colorful
    SplashTemplateId.ELEGANT -> R.string.splash_template_elegant
}

fun animationLabelRes(preset: SplashAnimationPreset): Int = when (preset) {
    SplashAnimationPreset.FADE_IN_OUT -> R.string.splash_anim_fade_in_out
    SplashAnimationPreset.ZOOM_IN -> R.string.splash_anim_zoom_in
    SplashAnimationPreset.ZOOM_OUT -> R.string.splash_anim_zoom_out
    SplashAnimationPreset.SLIDE_IN -> R.string.splash_anim_slide_in
    SplashAnimationPreset.ROTATE -> R.string.splash_anim_rotate
    SplashAnimationPreset.PULSE -> R.string.splash_anim_pulse
    SplashAnimationPreset.FLOATING -> R.string.splash_anim_floating
    SplashAnimationPreset.GLOW -> R.string.splash_anim_glow
    SplashAnimationPreset.TYPEWRITER -> R.string.splash_anim_typewriter
    SplashAnimationPreset.PARTICLES -> R.string.splash_anim_particles
}
