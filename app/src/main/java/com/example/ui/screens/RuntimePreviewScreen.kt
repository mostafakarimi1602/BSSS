package com.example.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.RuntimeActionResolution
import com.example.models.ActionSourceType
import com.example.models.AppProject
import com.example.models.ButtonWidthMode
import com.example.models.CanvasElement
import com.example.models.ElementAction
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.models.ProjectListItem
import com.example.models.ProjectPage
import com.example.ui.components.RuntimeActionHost
import com.example.ui.components.UrlLaunchResult
import com.example.ui.components.iconVector
import com.example.ui.components.labelRes
import com.example.ui.components.messageRes
import com.example.storage.ProjectIconProcessor
import com.example.ui.components.toMeta
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import coil.compose.AsyncImage
import com.example.models.AppIconLibrary
import com.example.models.ColorHexUtils
import com.example.ui.components.PremiumLockedDialog
import com.example.ui.components.toComposeBrush
import java.io.File
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RuntimePreviewScreen(
    project: AppProject?,
    pages: List<ProjectPage>,
    allElements: List<CanvasElement>,
    actions: List<ElementAction>,
    initialPageId: Long?,
    onResolveAction: suspend (ElementAction) -> RuntimeActionResolution,
    onExitPreview: () -> Unit,
    profileImageFile: File? = null
) {
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    val pageBackStack = remember { mutableStateListOf<Long>() }
    var activeResolution by remember { mutableStateOf<RuntimeActionResolution?>(null) }
    var pendingPremiumMessage by remember { mutableStateOf<String?>(null) }
    var showPremiumLockedDialog by remember { mutableStateOf(false) }

    val disabledNotice = stringResource(R.string.runtime_preview_disabled_notice)
    val noActionNotice = stringResource(R.string.runtime_preview_no_action_notice)
    val browserMissingNotice = stringResource(R.string.action_error_browser_missing)
    val invalidUrlNotice = stringResource(R.string.action_error_url_invalid)
    val pageMissingNotice = stringResource(R.string.action_error_page_missing)

    val startPage = remember(pages, initialPageId) {
        pages.firstOrNull { it.id == initialPageId }
            ?: pages.firstOrNull { it.isHomePage }
            ?: pages.firstOrNull()
    }

    LaunchedEffect(startPage?.id) {
        if (pageBackStack.isEmpty() && startPage != null) {
            pageBackStack.add(startPage.id)
        }
    }

    val currentPageId = pageBackStack.lastOrNull() ?: startPage?.id
    val currentPage = pages.firstOrNull { it.id == currentPageId } ?: startPage

    // Lists are hidden by default on Home and ordinary pages; opened only via OPEN_LIST action.
    val currentElements = remember(allElements, currentPage?.id) {
        if (currentPage == null) emptyList()
        else allElements
            .filter { it.pageId == currentPage.id && it is CanvasElement.ButtonElement }
            .sortedBy { it.displayOrder }
    }

    val buttonActionsById = remember(actions) {
        actions
            .filter { it.sourceType == ActionSourceType.BUTTON }
            .associateBy { it.sourceElementId }
    }

    val itemActionsById = remember(actions) {
        actions
            .filter { it.sourceType == ActionSourceType.LIST_ITEM }
            .associateBy { it.sourceElementId }
    }

    val handleBack: () -> Unit = {
        if (pageBackStack.size > 1) {
            pageBackStack.removeAt(pageBackStack.lastIndex)
        } else {
            onExitPreview()
        }
    }

    BackHandler(enabled = true) {
        handleBack()
    }

    val executeAction: (ElementAction?) -> Unit = { action ->
        if (action == null) {
            scope.launch { snackbarHostState.showSnackbar(noActionNotice) }
        } else {
            scope.launch {
                val resolved = onResolveAction(action)
                if (resolved is RuntimeActionResolution.NavigateToPage) {
                    if (pages.any { it.id == resolved.page.id }) {
                        // Dismiss any list dialog before navigating
                        activeResolution = null
                        if (pageBackStack.lastOrNull() != resolved.page.id) {
                            pageBackStack.add(resolved.page.id)
                        }
                    } else {
                        snackbarHostState.showSnackbar(pageMissingNotice)
                    }
                } else if (resolved is RuntimeActionResolution.NavigateToList && resolved.list.isPremium) {
                    pendingPremiumMessage = resolved.list.lockedMessage
                    showPremiumLockedDialog = true
                } else {
                    activeResolution = resolved
                }
            }
        }
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh
                ),
                navigationIcon = {
                    if (pageBackStack.size > 1) {
                        IconButton(
                            onClick = handleBack,
                            modifier = Modifier.testTag("runtime_back_page_button")
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = stringResource(R.string.runtime_preview_back)
                            )
                        }
                    } else {
                        Box(
                            modifier = Modifier.padding(start = 12.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            if (profileImageFile != null && profileImageFile.exists()) {
                                AsyncImage(
                                    model = "${profileImageFile.absolutePath}?v=${profileImageFile.lastModified()}",
                                    contentDescription = stringResource(R.string.phase75_profile_image_section_title),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                )
                            } else {
                                Icon(
                                    imageVector = currentPage?.iconKey?.toMeta()?.icon
                                        ?: Icons.Rounded.Home,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                },
                title = {
                    Column {
                        Text(
                            text = currentPage?.title?.ifBlank { currentPage.name }
                                ?: project?.name.orEmpty(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.PlayCircle,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(13.dp)
                            )
                            Text(
                                text = stringResource(R.string.runtime_preview_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                },
                actions = {
                    TextButton(
                        onClick = onExitPreview,
                        modifier = Modifier.testTag("runtime_exit_preview_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.runtime_preview_exit))
                    }
                }
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.surface)
                .padding(innerPadding)
                .testTag("runtime_preview_screen"),
            contentAlignment = Alignment.TopCenter
        ) {
            if (currentElements.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.TouchApp,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(48.dp)
                    )
                    Text(
                        text = stringResource(R.string.runtime_preview_empty_page),
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxSize()
                        .widthIn(max = 600.dp),
                    contentPadding = PaddingValues(16.dp),
                    verticalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    items(currentElements, key = { it.key }) { element ->
                        when (element) {
                            is CanvasElement.ButtonElement -> {
                                val btn = element.button
                                val action = buttonActionsById[btn.id]
                                RuntimeButtonView(
                                    button = btn,
                                    assignedAction = action,
                                    onClick = {
                                        if (!btn.isEnabled) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(disabledNotice)
                                            }
                                        } else if (btn.isPremium) {
                                            pendingPremiumMessage = btn.lockedMessage
                                            showPremiumLockedDialog = true
                                        } else {
                                            executeAction(action)
                                        }
                                    }
                                )
                            }

                            is CanvasElement.ListElement -> {
                                val list = element.list
                                RuntimeListView(
                                    list = list,
                                    itemActionsById = itemActionsById,
                                    onItemClick = { item ->
                                        if (!list.isEnabled) {
                                            scope.launch {
                                                snackbarHostState.showSnackbar(disabledNotice)
                                            }
                                        } else {
                                            executeAction(itemActionsById[item.id])
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    RuntimeActionHost(
        resolution = activeResolution,
        itemActionsById = itemActionsById,
        onListItemActivated = { item ->
            executeAction(itemActionsById[item.id])
        },
        onExternalUrlResult = { result ->
            scope.launch {
                when (result) {
                    UrlLaunchResult.OPENED -> Unit
                    UrlLaunchResult.NO_BROWSER_FOUND -> snackbarHostState.showSnackbar(browserMissingNotice)
                    UrlLaunchResult.INVALID_URL -> snackbarHostState.showSnackbar(invalidUrlNotice)
                }
            }
        },
        onDismiss = { activeResolution = null }
    )

    if (showPremiumLockedDialog) {
        PremiumLockedDialog(
            lockedMessage = pendingPremiumMessage,
            onDismiss = {
                showPremiumLockedDialog = false
                pendingPremiumMessage = null
            }
        )
    }
}

@Composable
private fun RuntimeButtonView(
    button: ProjectButton,
    assignedAction: ElementAction?,
    onClick: () -> Unit
) {
    val effectiveFgHex = if (button.isPremium && !button.lockedTextColorHex.isNullOrBlank()) {
        button.lockedTextColorHex
    } else {
        button.textColorHex
    }
    val textColor = Color(ProjectIconProcessor.parseColorSafe(effectiveFgHex))
    val effectiveGradient = if (button.isPremium && !button.lockedBgColorHex.isNullOrBlank()) {
        com.example.models.BackgroundGradientStyle.solid(button.lockedBgColorHex)
    } else {
        button.effectiveGradientStyle
    }
    val effectiveIconKey = button.customIconKey?.takeIf { it.isNotBlank() && it != "none" }
        ?: button.iconKey.key.takeIf { it != "none" }
    val resolvedIcon = effectiveIconKey?.let { key ->
        AppIconLibrary.findByKey(key)?.imageVector ?: button.iconKey.toMeta().icon
    }
    val iconTint = if (!button.iconColorHex.isNullOrBlank() && !(button.isPremium && !button.lockedTextColorHex.isNullOrBlank())) {
        Color(ColorHexUtils.parseColorIntSafe(button.iconColorHex, ProjectIconProcessor.parseColorSafe(effectiveFgHex)))
    } else {
        textColor
    }
    val widthModifier = when (button.widthMode) {
        ButtonWidthMode.FULL_WIDTH -> Modifier.fillMaxWidth()
        ButtonWidthMode.WRAP_CONTENT -> Modifier
        ButtonWidthMode.CUSTOM -> Modifier.width(button.widthDp.coerceIn(80, 360).dp)
    }
    val shape = RoundedCornerShape(button.cornerRadiusDp.coerceIn(0, 40).dp)

    Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Surface(
            onClick = onClick,
            shape = shape,
            color = Color.Transparent,
            shadowElevation = if (button.isEnabled) 2.dp else 0.dp,
            modifier = widthModifier
                .height(button.heightDp.coerceIn(48, 120).dp)
                .alpha(if (button.isEnabled) 1f else 0.5f)
                .testTag("runtime_button_${button.id}")
        ) {
            Box(
                modifier = Modifier
                    .clip(shape)
                    .background(effectiveGradient.toComposeBrush(button.backgroundColorHex))
                    .padding(horizontal = 18.dp),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (button.isPremium) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = stringResource(R.string.phase75_premium_locked_title),
                            tint = textColor,
                            modifier = Modifier.size((button.textSizeSp + 2).coerceIn(15, 24).dp)
                        )
                        Spacer(Modifier.width(6.dp))
                    } else if (resolvedIcon != null) {
                        Icon(
                            imageVector = resolvedIcon,
                            contentDescription = null,
                            tint = iconTint,
                            modifier = Modifier.size((button.textSizeSp + 4).coerceIn(16, 28).dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = button.displayText,
                        color = textColor,
                        fontSize = button.textSizeSp.coerceIn(12, 30).sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (!button.isPremium && assignedAction != null) {
                        Spacer(Modifier.width(8.dp))
                        Icon(
                            imageVector = assignedAction.actionType.iconVector(),
                            contentDescription = stringResource(assignedAction.actionType.labelRes()),
                            tint = textColor,
                            modifier = Modifier
                                .size(16.dp)
                                .alpha(0.8f)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun RuntimeListView(
    list: ProjectList,
    itemActionsById: Map<Long, ElementAction>,
    onItemClick: (ProjectListItem) -> Unit
) {
    val bgColor = Color(ProjectIconProcessor.parseColorSafe(list.backgroundColorHex))
    val textColor = Color(ProjectIconProcessor.parseColorSafe(list.textColorHex))

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .alpha(if (list.isEnabled) 1f else 0.5f),
        verticalArrangement = Arrangement.spacedBy(list.itemSpacingDp.coerceIn(4, 24).dp)
    ) {
        Text(
            text = list.title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = 4.dp)
        )

        if (list.items.isEmpty()) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.runtime_preview_list_empty),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(14.dp)
                )
            }
        } else {
            list.items.forEach { item ->
                val action = itemActionsById[item.id]
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = bgColor,
                    tonalElevation = 1.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { onItemClick(item) }
                        .testTag("runtime_list_item_${item.id}")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = item.title,
                                color = textColor,
                                fontSize = list.textSizeSp.coerceIn(12, 24).sp,
                                fontWeight = FontWeight.Medium
                            )
                            if (item.subtitle.isNotBlank()) {
                                Text(
                                    text = item.subtitle,
                                    color = textColor.copy(alpha = 0.72f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }
                        if (action != null) {
                            Spacer(Modifier.width(8.dp))
                            Surface(
                                shape = RoundedCornerShape(8.dp),
                                color = textColor.copy(alpha = 0.12f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        imageVector = action.actionType.iconVector(),
                                        contentDescription = stringResource(action.actionType.labelRes()),
                                        tint = textColor,
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Text(
                                        text = stringResource(action.actionType.labelRes()),
                                        color = textColor,
                                        style = MaterialTheme.typography.labelSmall
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
