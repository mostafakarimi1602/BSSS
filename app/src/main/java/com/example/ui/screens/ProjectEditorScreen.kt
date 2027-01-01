package com.example.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.outlined.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.FolderZip
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.LibraryAdd
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.SmartButton
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.PersianDateFormatter
import com.example.models.ActionSourceType
import com.example.models.AppProject
import com.example.models.CanvasElement
import com.example.models.ElementAction
import com.example.models.MoveDirection
import com.example.models.ProjectIconType
import com.example.models.ProjectPage
import com.example.models.UnsavedDraftSnapshot
import com.example.storage.ProjectDraftRecoveryStore
import com.example.ui.components.ImportExistingElementDialog
import com.example.ui.components.MoveToPageDialog
import com.example.ui.components.ProjectIconAvatar
import com.example.ui.components.RenderedProjectButton
import com.example.ui.components.RenderedProjectList
import com.example.ui.components.iconVector
import com.example.ui.components.labelRes
import com.example.ui.components.toMeta
import com.example.ui.theme.PackageNameTextStyle
import android.content.Context
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material.icons.rounded.AccountCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.OutlinedButton
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.example.models.ProfileImageCropParams
import com.example.ui.components.ProfileImageCropDialog
import java.io.File
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

private enum class EditorTab {
    PREVIEW,
    ELEMENTS
}

@Composable
fun ProjectEditorScreen(
    project: AppProject?,
    pages: List<ProjectPage>,
    selectedPage: ProjectPage?,
    allElements: List<CanvasElement>,
    actions: List<ElementAction>,
    iconFile: File?,
    hasVerifiedAssets: Boolean,
    lastBackupEpochMillis: Long?,
    isBackingUp: Boolean,
    onBackClick: () -> Unit,
    onRunPreviewClick: (projectId: Long, pageId: Long) -> Unit,
    onEditProjectClick: (AppProject) -> Unit,
    onDeleteProjectClick: (AppProject) -> Unit,
    onSelectPage: (Long) -> Unit,
    onCreatePageClick: (Long) -> Unit,
    onManagePagesClick: (Long) -> Unit,
    onCreateButtonClick: (projectId: Long, pageId: Long) -> Unit,
    onCreateListClick: (projectId: Long, pageId: Long) -> Unit,
    onEditElementClick: (CanvasElement) -> Unit,
    onDuplicateElementClick: (CanvasElement) -> Unit,
    onDeleteElementClick: (CanvasElement) -> Unit,
    onMoveElementClick: (pageId: Long, elementKey: String, direction: MoveDirection) -> Unit,
    onMoveElementToPageClick: (elementKey: String, targetPageId: Long, targetPageName: String) -> Unit,
    onToggleElementEnabled: (CanvasElement, Boolean) -> Unit,
    onManualBackupClick: (Long) -> Unit,
    onOpenBackupManagerClick: (Long) -> Unit = {},
    onOpenApkBuilderClick: (Long) -> Unit = {},
    onOpenSplashDesignerClick: (Long) -> Unit = {},
    pendingDraftRecovery: UnsavedDraftSnapshot? = null,
    onRecoverDraftClick: () -> Unit = {},
    onDiscardDraftClick: () -> Unit = {},
    modifier: Modifier = Modifier,
    profileImageFile: File? = null,
    directProfileCropFile: File? = null,
    onPickProfileImage: (Context, Uri) -> Unit = { _, _ -> },
    onEditProfileCrop: (AppProject) -> Unit = {},
    onDismissDirectProfileCrop: () -> Unit = {},
    onConfirmDirectProfileCrop: (Long, ProfileImageCropParams) -> Unit = { _, _ -> },
    onRemoveProfileImage: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val profilePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) {
            onPickProfileImage(context, uri)
        }
    }
    val profileDocumentLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onPickProfileImage(context, uri)
        }
    }
    var activeTab by remember { mutableStateOf(EditorTab.PREVIEW) }
    var selectedKey by remember(selectedPage?.id) { mutableStateOf<String?>(null) }
    var elementPendingMove by remember { mutableStateOf<CanvasElement?>(null) }
    var showImportDialog by remember { mutableStateOf(false) }

    val pageElements = remember(allElements, selectedPage?.id) {
        val currentId = selectedPage?.id ?: return@remember emptyList()
        allElements.filter { it.pageId == currentId }
            .sortedWith(compareBy<CanvasElement> { it.displayOrder }.thenBy { it.key })
    }
    val selectedElement = pageElements.firstOrNull { it.key == selectedKey }

    val buttonActionsById = remember(actions) {
        actions.filter { it.sourceType == ActionSourceType.BUTTON }.associateBy { it.sourceElementId }
    }

    val otherPagesElements = remember(allElements, pages, selectedPage?.id) {
        val currentId = selectedPage?.id ?: return@remember emptyList()
        val pageNameMap = pages.associate { it.id to it.name }
        allElements
            .filter { it.pageId != currentId }
            .map { el -> el to (pageNameMap[el.pageId] ?: "") }
    }

    elementPendingMove?.let { element ->
        val destinations = pages.filter { it.id != element.pageId }
        if (destinations.isNotEmpty()) {
            MoveToPageDialog(
                targetPages = destinations,
                onDismiss = { elementPendingMove = null },
                onSelectPage = { targetPage ->
                    elementPendingMove = null
                    selectedKey = null
                    onMoveElementToPageClick(element.key, targetPage.id, targetPage.name)
                }
            )
        } else {
            elementPendingMove = null
        }
    }

    if (showImportDialog && selectedPage != null) {
        ImportExistingElementDialog(
            candidates = otherPagesElements,
            onDismiss = { showImportDialog = false },
            onSelectElement = { element ->
                showImportDialog = false
                onMoveElementToPageClick(element.key, selectedPage.id, selectedPage.name)
            }
        )
    }

    if (directProfileCropFile != null && project != null) {
        ProfileImageCropDialog(
            originalImageFile = directProfileCropFile,
            initialParams = ProfileImageCropParams(),
            onDismissCancel = onDismissDirectProfileCrop,
            onConfirm = { params -> onConfirmDirectProfileCrop(project.id, params) }
        )
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Header Bar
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
                    modifier = Modifier.testTag("editor_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button)
                    )
                }

                Spacer(modifier = Modifier.width(4.dp))

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(1.dp)
                ) {
                    Text(
                        text = project?.name ?: stringResource(R.string.editor_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(R.string.editor_screen_title),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (project != null) {
                    IconButton(
                        onClick = { onOpenBackupManagerClick(project.id) },
                        modifier = Modifier.testTag("editor_open_backup_manager_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.FolderZip,
                            contentDescription = stringResource(R.string.action_open_backup_manager),
                            tint = MaterialTheme.colorScheme.secondary
                        )
                    }
                    IconButton(
                        onClick = { onEditProjectClick(project) },
                        modifier = Modifier.testTag("editor_edit_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Edit,
                            contentDescription = stringResource(R.string.action_edit_project),
                            tint = MaterialTheme.colorScheme.primary
                        )
                    }
                    IconButton(
                        onClick = { onDeleteProjectClick(project) },
                        modifier = Modifier.testTag("editor_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Delete,
                            contentDescription = stringResource(R.string.action_delete_project),
                            tint = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        }

        if (project == null) {
            Box(
                modifier = Modifier.fillMaxSize(),
                contentAlignment = Alignment.Center
            ) {
                CircularProgressIndicator()
            }
            return
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .testTag("project_editor_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Crash-recovery draft banner if unsaved changes remain from a previous session
            if (pendingDraftRecovery != null && pendingDraftRecovery.projectId == project.id) {
                item(key = "draft_recovery_banner") {
                    val draftTypeLabel = stringResource(
                        if (pendingDraftRecovery.formType == ProjectDraftRecoveryStore.FORM_TYPE_BUTTON) {
                            R.string.draft_type_button
                        } else {
                            R.string.draft_type_list
                        }
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("draft_recovery_banner"),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.tertiaryContainer
                    ) {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Restore,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onTertiaryContainer
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.draft_recovery_banner_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.draft_recovery_banner_body,
                                            draftTypeLabel
                                        ),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onTertiaryContainer
                                    )
                                }
                            }
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End
                            ) {
                                TextButton(
                                    onClick = onDiscardDraftClick,
                                    modifier = Modifier.testTag("draft_recovery_discard_button")
                                ) {
                                    Text(stringResource(R.string.action_discard_draft))
                                }
                                TextButton(
                                    onClick = onRecoverDraftClick,
                                    modifier = Modifier.testTag("draft_recovery_restore_button")
                                ) {
                                    Text(stringResource(R.string.action_recover_draft))
                                }
                            }
                        }
                    }
                }
            }

            // Compact Project Info Strip
            item(key = "project_summary") {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            ProjectIconAvatar(
                                projectName = project.name,
                                iconType = project.iconType,
                                iconKey = project.iconKey,
                                adaptiveBgHex = project.adaptiveBgHex,
                                iconFile = iconFile,
                                iconVersion = project.iconVersion,
                                size = 48.dp,
                                shape = MaterialTheme.shapes.medium
                            )

                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = project.name,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                    Text(
                                        text = project.packageName,
                                        style = PackageNameTextStyle,
                                        color = MaterialTheme.colorScheme.primary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }

                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Text(
                                    text = stringResource(
                                        if (project.iconType == ProjectIconType.CUSTOM) {
                                            R.string.editor_icon_custom_badge
                                        } else {
                                            R.string.editor_icon_preset_badge
                                        }
                                    ),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                )
                            }
                        }

                        // Autosave & 5-minute backup bar
                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 10.dp, end = 4.dp, top = 2.dp, bottom = 2.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    modifier = Modifier.weight(1f),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.secondary,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Column {
                                        Text(
                                            text = stringResource(R.string.editor_autosave_active),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        if (lastBackupEpochMillis != null) {
                                            Text(
                                                text = stringResource(
                                                    R.string.editor_last_backup_label,
                                                    formatBackupTime(lastBackupEpochMillis)
                                                ),
                                                style = MaterialTheme.typography.labelSmall,
                                                color = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }

                                TextButton(
                                    onClick = { onManualBackupClick(project.id) },
                                    enabled = !isBackingUp,
                                    modifier = Modifier.testTag("editor_backup_now_button")
                                ) {
                                    if (isBackingUp) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(14.dp),
                                            strokeWidth = 2.dp
                                        )
                                    } else {
                                        Icon(
                                            imageVector = Icons.Rounded.Backup,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp)
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text(
                                        text = stringResource(R.string.editor_backup_now),
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }

                        Button(
                            onClick = { onOpenApkBuilderClick(project.id) },
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_build_apk_button")
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Android,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(stringResource(R.string.action_open_apk_builder))
                        }

                        // Splash Screen Designer entry card
                        val projectSplash = remember(project.splashConfigJson) { project.splashConfig }
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = if (projectSplash.enabled) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerLow
                            },
                            border = BorderStroke(
                                1.dp,
                                if (projectSplash.enabled) {
                                    MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
                                } else {
                                    MaterialTheme.colorScheme.outlineVariant
                                }
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { onOpenSplashDesignerClick(project.id) }
                                .testTag("editor_splash_designer_card")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.AutoAwesome,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(22.dp)
                                )
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.editor_splash_card_title),
                                        style = MaterialTheme.typography.labelLarge,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (projectSplash.enabled) {
                                            stringResource(
                                                R.string.editor_splash_card_enabled,
                                                stringResource(animationLabelRes(projectSplash.animationPreset))
                                            )
                                        } else {
                                            stringResource(R.string.editor_splash_card_disabled)
                                        },
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                Text(
                                    text = stringResource(R.string.action_open_splash_designer),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        // Profile Image Card (distinct from launcher icon)
                        Surface(
                            shape = MaterialTheme.shapes.medium,
                            color = MaterialTheme.colorScheme.surfaceContainerLow,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("editor_profile_image_card")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(12.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(48.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        if (profileImageFile != null && profileImageFile.exists()) {
                                            AsyncImage(
                                                model = "${profileImageFile.absolutePath}?v=${profileImageFile.lastModified()}",
                                                contentDescription = stringResource(R.string.phase75_profile_image_section_title),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.AccountCircle,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                                modifier = Modifier.size(28.dp)
                                            )
                                        }
                                    }
                                    Column(
                                        modifier = Modifier.weight(1f),
                                        verticalArrangement = Arrangement.spacedBy(2.dp)
                                    ) {
                                        Text(
                                            text = stringResource(R.string.phase75_profile_image_section_title),
                                            style = MaterialTheme.typography.labelLarge,
                                            color = MaterialTheme.colorScheme.onSurface
                                        )
                                        Text(
                                            text = stringResource(R.string.phase75_profile_image_section_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    OutlinedButton(
                                        onClick = {
                                            profilePickerLauncher.launch(
                                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                            )
                                        },
                                        modifier = Modifier
                                            .weight(1f)
                                            .testTag("editor_pick_profile_image_button")
                                    ) {
                                        Text(
                                            text = stringResource(R.string.phase75_profile_image_pick),
                                            style = MaterialTheme.typography.labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                    if (!project.profileImagePath.isNullOrBlank()) {
                                        TextButton(
                                            onClick = { onEditProfileCrop(project) },
                                            modifier = Modifier.testTag("editor_edit_profile_crop_button")
                                        ) {
                                            Text(
                                                text = stringResource(R.string.phase75_profile_image_edit),
                                                style = MaterialTheme.typography.labelMedium
                                            )
                                        }
                                        IconButton(
                                            onClick = { onRemoveProfileImage(project.id) },
                                            modifier = Modifier.testTag("editor_remove_profile_image_button")
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = stringResource(R.string.phase75_profile_image_remove),
                                                tint = MaterialTheme.colorScheme.error
                                            )
                                        }
                                    }
                                }
                                OutlinedButton(
                                    onClick = { profileDocumentLauncher.launch(arrayOf("image/*")) },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .testTag("editor_pick_file_profile_button")
                                ) {
                                    Text(
                                        text = stringResource(R.string.image_pick_from_files),
                                        style = MaterialTheme.typography.labelMedium
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // Multi-Page Switcher & Management Section
            item(key = "pages_strip") {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Layers,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.editor_pages_section_label),
                                style = MaterialTheme.typography.titleSmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }

                        TextButton(
                            onClick = { onManagePagesClick(project.id) },
                            modifier = Modifier.testTag("editor_manage_pages_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_manage_pages),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    LazyRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_pages_row")
                    ) {
                        items(items = pages, key = { it.id }) { page ->
                            val isSelected = selectedPage?.id == page.id
                            val pageIcon = when {
                                page.iconKey.toMeta().icon != null -> page.iconKey.toMeta().icon
                                page.isHomePage -> Icons.Rounded.Home
                                else -> Icons.Rounded.Layers
                            }
                            FilterChip(
                                selected = isSelected,
                                onClick = { onSelectPage(page.id) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = pageIcon!!,
                                        contentDescription = if (page.isHomePage) {
                                            stringResource(R.string.badge_home_page)
                                        } else null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = {
                                    Text(
                                        text = "${page.name} (${PersianDateFormatter.formatInt(page.elementCount)})",
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.testTag("editor_page_chip_${page.id}")
                            )
                        }

                        item(key = "add_page_chip") {
                            AssistChip(
                                onClick = { onCreatePageClick(project.id) },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.Add,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(stringResource(R.string.action_create_page)) },
                                modifier = Modifier.testTag("editor_add_page_chip")
                            )
                        }
                    }
                }
            }

            // Primary Creation Actions (bound to currently selected page)
            item(key = "create_actions") {
                val activePageId = selectedPage?.id ?: 0L
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Button(
                            onClick = { onCreateButtonClick(project.id, activePageId) },
                            enabled = activePageId > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("editor_create_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.SmartButton,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.editor_create_button),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }

                        FilledTonalButton(
                            onClick = { onCreateListClick(project.id, activePageId) },
                            enabled = activePageId > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .height(52.dp)
                                .testTag("editor_create_list"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.editor_create_list),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { onRunPreviewClick(project.id, activePageId) },
                            enabled = activePageId > 0L,
                            modifier = Modifier
                                .weight(1f)
                                .height(48.dp)
                                .testTag("editor_run_preview_button"),
                            shape = MaterialTheme.shapes.medium
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayArrow,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = stringResource(R.string.action_run_preview),
                                style = MaterialTheme.typography.labelLarge,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (otherPagesElements.isNotEmpty() && selectedPage != null) {
                            AssistChip(
                                onClick = { showImportDialog = true },
                                leadingIcon = {
                                    Icon(
                                        imageVector = Icons.Rounded.LibraryAdd,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                },
                                label = {
                                    Text(stringResource(R.string.action_import_existing_element))
                                },
                                modifier = Modifier.testTag("editor_import_existing_element")
                            )
                        }
                    }
                }
            }

            // View Mode Tabs (Visual Phone Preview / Elements List)
            item(key = "view_tabs") {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    FilterChip(
                        selected = activeTab == EditorTab.PREVIEW,
                        onClick = { activeTab = EditorTab.PREVIEW },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.PhoneAndroid,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = { Text(stringResource(R.string.editor_mode_preview)) },
                        modifier = Modifier.testTag("editor_tab_preview")
                    )

                    FilterChip(
                        selected = activeTab == EditorTab.ELEMENTS,
                        onClick = { activeTab = EditorTab.ELEMENTS },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ViewList,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        label = {
                            Text(
                                text = "${stringResource(R.string.editor_mode_elements)} (${
                                    PersianDateFormatter.formatInt(pageElements.size)
                                })"
                            )
                        },
                        modifier = Modifier.testTag("editor_tab_elements")
                    )
                }
            }

            if (activeTab == EditorTab.PREVIEW) {
                item(key = "phone_preview") {
                    PhoneScreenPreviewFrame(
                        pageTitle = selectedPage?.title ?: project.name,
                        pageIcon = selectedPage?.iconKey?.toMeta()?.icon,
                        profileImageFile = profileImageFile,
                        profileImageVersion = profileImageFile?.lastModified() ?: 0L,
                        elements = pageElements,
                        selectedKey = selectedKey,
                        onSelectElement = { key ->
                            selectedKey = if (selectedKey == key) null else key
                        }
                    )
                }

                if (selectedElement != null && selectedPage != null) {
                    item(key = "selected_action_bar") {
                        val selectedIndex = pageElements.indexOfFirst { it.key == selectedElement.key }
                        SelectedElementActionBar(
                            element = selectedElement,
                            canMoveUp = selectedIndex > 0,
                            canMoveDown = selectedIndex in 0 until pageElements.lastIndex,
                            canMoveToPage = pages.size > 1,
                            onEdit = { onEditElementClick(selectedElement) },
                            onMoveUp = {
                                onMoveElementClick(selectedPage.id, selectedElement.key, MoveDirection.UP)
                            },
                            onMoveDown = {
                                onMoveElementClick(selectedPage.id, selectedElement.key, MoveDirection.DOWN)
                            },
                            onMoveToPage = { elementPendingMove = selectedElement },
                            onDuplicate = { onDuplicateElementClick(selectedElement) },
                            onDelete = {
                                selectedKey = null
                                onDeleteElementClick(selectedElement)
                            }
                        )
                    }
                }
            } else {
                if (pageElements.isEmpty()) {
                    item(key = "elements_empty") {
                        EmptyCanvasCard()
                    }
                } else {
                    itemsIndexed(
                        items = pageElements,
                        key = { _, element -> element.key }
                    ) { index, element ->
                        val assignedAction = when (element) {
                            is CanvasElement.ButtonElement -> buttonActionsById[element.button.id]
                            is CanvasElement.ListElement -> null
                        }
                        ElementManagementCard(
                            element = element,
                            assignedAction = assignedAction,
                            canMoveUp = index > 0,
                            canMoveDown = index < pageElements.lastIndex,
                            canMoveToPage = pages.size > 1,
                            onEdit = { onEditElementClick(element) },
                            onMoveUp = {
                                onMoveElementClick(element.pageId, element.key, MoveDirection.UP)
                            },
                            onMoveDown = {
                                onMoveElementClick(element.pageId, element.key, MoveDirection.DOWN)
                            },
                            onMoveToPage = { elementPendingMove = element },
                            onDuplicate = { onDuplicateElementClick(element) },
                            onDelete = { onDeleteElementClick(element) },
                            onToggleEnabled = { enabled -> onToggleElementEnabled(element, enabled) }
                        )
                    }
                }
            }

            if (hasVerifiedAssets) {
                item(key = "storage_info") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = MaterialTheme.shapes.large,
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FolderZip,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                Text(
                                    text = stringResource(R.string.editor_storage_section_title),
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.editor_storage_summary),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            item(key = "bottom_spacer") {
                Spacer(modifier = Modifier.height(16.dp))
            }
        }
    }
}

@Composable
private fun PhoneScreenPreviewFrame(
    pageTitle: String,
    pageIcon: androidx.compose.ui.graphics.vector.ImageVector?,
    profileImageFile: File?,
    profileImageVersion: Long,
    elements: List<CanvasElement>,
    selectedKey: String?,
    onSelectElement: (String) -> Unit
) {
    val visibleButtons = remember(elements) {
        elements.filterIsInstance<CanvasElement.ButtonElement>()
    }
    val hiddenListsCount = remember(elements) {
        elements.count { it is CanvasElement.ListElement }
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("editor_phone_preview_frame"),
        shape = RoundedCornerShape(28.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(6.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.45f)),
        shadowElevation = 3.dp
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // Mock Generated App Top Bar inside phone preview showing active page title, profile image & icon
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f))
                    .padding(horizontal = 16.dp, vertical = 12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(width = 48.dp, height = 5.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.2f))
                        .align(Alignment.TopCenter)
                )
                Row(
                    modifier = Modifier
                        .padding(top = 12.dp)
                        .align(Alignment.CenterStart),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    if (profileImageFile != null && profileImageFile.exists()) {
                        AsyncImage(
                            model = "${profileImageFile.absolutePath}?v=$profileImageVersion",
                            contentDescription = stringResource(R.string.phase75_profile_image_section_title),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .size(28.dp)
                                .clip(CircleShape)
                        )
                    } else if (pageIcon != null) {
                        Icon(
                            imageVector = pageIcon,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Text(
                        text = pageTitle,
                        style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.testTag("preview_page_title")
                    )
                }
            }

            // Generated Screen Body (lists are hidden by default and only open via OPEN_LIST action)
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                if (visibleButtons.isEmpty()) {
                    EmptyCanvasCard()
                } else {
                    visibleButtons.forEach { element ->
                        val isSelected = selectedKey == element.key
                        val borderColor = if (isSelected) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            Color.Transparent
                        }

                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(MaterialTheme.shapes.large)
                                .border(
                                    width = if (isSelected) 2.dp else 0.dp,
                                    color = borderColor,
                                    shape = MaterialTheme.shapes.large
                                )
                                .clickable { onSelectElement(element.key) }
                                .padding(if (isSelected) 4.dp else 0.dp)
                                .testTag("preview_element_${element.key}"),
                            contentAlignment = Alignment.Center
                        ) {
                            val b = element.button
                            RenderedProjectButton(
                                displayText = b.displayText,
                                backgroundColorHex = b.backgroundColorHex,
                                textColorHex = b.textColorHex,
                                textSizeSp = b.textSizeSp,
                                widthMode = b.widthMode,
                                customWidthDp = b.widthDp,
                                heightDp = b.heightDp,
                                cornerRadiusDp = b.cornerRadiusDp,
                                iconKey = b.iconKey,
                                isEnabled = b.isEnabled,
                                gradientStyle = b.effectiveGradientStyle,
                                customIconKey = b.customIconKey,
                                iconColorHex = b.iconColorHex,
                                isPremium = b.isPremium,
                                lockedBgColorHex = b.lockedBgColorHex,
                                lockedTextColorHex = b.lockedTextColorHex
                            )
                        }
                    }
                }

                if (hiddenListsCount > 0) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("editor_hidden_lists_note")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VisibilityOff,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.phase75_lists_hidden_canvas_note,
                                    PersianDateFormatter.formatInt(hiddenListsCount)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectedElementActionBar(
    element: CanvasElement,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canMoveToPage: Boolean,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToPage: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit
) {
    val name = when (element) {
        is CanvasElement.ButtonElement -> element.button.name
        is CanvasElement.ListElement -> element.list.name
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("selected_element_action_bar"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.primaryContainer,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.3f))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Text(
                text = stringResource(R.string.editor_selected_hint, name),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 4.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = onEdit,
                    modifier = Modifier.testTag("selected_action_edit")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.action_edit_project),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(
                    onClick = onMoveUp,
                    enabled = canMoveUp,
                    modifier = Modifier.testTag("selected_action_up")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = stringResource(R.string.action_move_up)
                    )
                }
                IconButton(
                    onClick = onMoveDown,
                    enabled = canMoveDown,
                    modifier = Modifier.testTag("selected_action_down")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = stringResource(R.string.action_move_down)
                    )
                }
                IconButton(
                    onClick = onMoveToPage,
                    enabled = canMoveToPage,
                    modifier = Modifier.testTag("selected_action_move_page")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                        contentDescription = stringResource(R.string.action_move_to_page)
                    )
                }
                IconButton(
                    onClick = onDuplicate,
                    modifier = Modifier.testTag("selected_action_duplicate")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.action_duplicate)
                    )
                }
                IconButton(
                    onClick = onDelete,
                    modifier = Modifier.testTag("selected_action_delete")
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete_project),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun ElementManagementCard(
    element: CanvasElement,
    assignedAction: ElementAction?,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    canMoveToPage: Boolean,
    onEdit: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onMoveToPage: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
    onToggleEnabled: (Boolean) -> Unit
) {
    val isButton = element is CanvasElement.ButtonElement
    val name = when (element) {
        is CanvasElement.ButtonElement -> element.button.name
        is CanvasElement.ListElement -> element.list.name
    }
    val subtitle = when (element) {
        is CanvasElement.ButtonElement -> element.button.displayText
        is CanvasElement.ListElement -> "${element.list.title} • ${
            stringResource(
                R.string.editor_element_items_count,
                PersianDateFormatter.formatInt(element.list.items.size)
            )
        }"
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .testTag("element_card_${element.key}"),
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .clip(MaterialTheme.shapes.small)
                        .background(
                            if (isButton) {
                                MaterialTheme.colorScheme.primaryContainer
                            } else {
                                MaterialTheme.colorScheme.secondaryContainer
                            }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isButton) {
                            Icons.Rounded.SmartButton
                        } else {
                            Icons.AutoMirrored.Rounded.FormatListBulleted
                        },
                        contentDescription = null,
                        tint = if (isButton) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.secondary
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }

                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Text(
                            text = name,
                            style = MaterialTheme.typography.titleSmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Surface(
                            shape = MaterialTheme.shapes.extraSmall,
                            color = MaterialTheme.colorScheme.surfaceContainerHigh
                        ) {
                            Text(
                                text = stringResource(
                                    if (isButton) R.string.editor_element_type_button
                                    else R.string.editor_element_type_list
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                        if (!isButton) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.tertiaryContainer
                            ) {
                                Text(
                                    text = stringResource(R.string.phase75_list_hidden_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onTertiaryContainer,
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                )
                            }
                        }
                        val isElementPremium = when (element) {
                            is CanvasElement.ButtonElement -> element.button.isPremium
                            is CanvasElement.ListElement -> element.list.isPremium
                        }
                        if (isElementPremium) {
                            Surface(
                                shape = MaterialTheme.shapes.extraSmall,
                                color = MaterialTheme.colorScheme.primaryContainer
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(3.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Lock,
                                        contentDescription = stringResource(R.string.phase75_premium_locked_title),
                                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                        modifier = Modifier.size(11.dp)
                                    )
                                    Text(
                                        text = stringResource(R.string.phase75_premium_badge),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimaryContainer
                                    )
                                }
                            }
                        }
                    }
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val elementIdText = when (element) {
                        is CanvasElement.ButtonElement -> element.button.effectiveElementId
                        is CanvasElement.ListElement -> element.list.effectiveElementId
                    }
                    CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                        Text(
                            text = elementIdText,
                            style = PackageNameTextStyle,
                            color = MaterialTheme.colorScheme.outline,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (assignedAction != null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = assignedAction.actionType.iconVector(),
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = stringResource(
                                    R.string.action_badge_assigned,
                                    stringResource(assignedAction.actionType.labelRes())
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                Switch(
                    checked = element.isEnabled,
                    onCheckedChange = onToggleEnabled,
                    modifier = Modifier.testTag("element_switch_${element.key}")
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onEdit) {
                    Icon(
                        imageVector = Icons.Outlined.Edit,
                        contentDescription = stringResource(R.string.action_edit_project),
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
                IconButton(onClick = onMoveUp, enabled = canMoveUp) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowUpward,
                        contentDescription = stringResource(R.string.action_move_up)
                    )
                }
                IconButton(onClick = onMoveDown, enabled = canMoveDown) {
                    Icon(
                        imageVector = Icons.Rounded.ArrowDownward,
                        contentDescription = stringResource(R.string.action_move_down)
                    )
                }
                IconButton(
                    onClick = onMoveToPage,
                    enabled = canMoveToPage,
                    modifier = Modifier.testTag("element_move_page_${element.key}")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.DriveFileMove,
                        contentDescription = stringResource(R.string.action_move_to_page)
                    )
                }
                IconButton(onClick = onDuplicate) {
                    Icon(
                        imageVector = Icons.Rounded.ContentCopy,
                        contentDescription = stringResource(R.string.action_duplicate)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Outlined.Delete,
                        contentDescription = stringResource(R.string.action_delete_project),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyCanvasCard() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 28.dp, horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Rounded.PhoneAndroid,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(36.dp)
        )
        Text(
            text = stringResource(R.string.editor_empty_canvas_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center
        )
        Text(
            text = stringResource(R.string.editor_empty_canvas_subtitle),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

private fun formatBackupTime(epochMillis: Long): String {
    val time = Instant.ofEpochMilli(epochMillis)
        .atZone(ZoneId.systemDefault())
        .toLocalTime()
    val formatted = time.format(DateTimeFormatter.ofPattern("HH:mm"))
    return PersianDateFormatter.toPersianDigits(formatted)
}
