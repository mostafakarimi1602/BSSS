package com.example.ui.screens

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Android
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.InstallMobile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.apk.ApkKeystoreManager
import com.example.apk.BuildLogLevel
import com.example.apk.BuildOutputSummary
import com.example.apk.BuildStage
import com.example.ui.ApkBuilderUiState
import com.example.ui.BuildUiEvent
import com.example.ui.BuildViewModel
import com.example.ui.VipUiState
import com.example.ui.components.ProjectIconAvatar
import com.example.ui.theme.PackageNameTextStyle
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.MonetizationOn
import com.example.billing.WalletAccountInfo
import com.example.data.PersianDateFormatter

@Composable
fun ApkBuilderScreen(
    uiState: ApkBuilderUiState,
    viewModel: BuildViewModel,
    onBackClick: () -> Unit,
    onShowSnackbar: (String) -> Unit,
    vipState: VipUiState = VipUiState(),
    onOpenVipUpgrade: () -> Unit = {},
    walletAccount: WalletAccountInfo = WalletAccountInfo(),
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var pendingExportPassphrase by remember { mutableStateOf("") }
    var showUnknownAppsDialog by remember { mutableStateOf<Intent?>(null) }

    val exportKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri ->
        if (uri != null && pendingExportPassphrase.length >= ApkKeystoreManager.MIN_BACKUP_PASSPHRASE_LEN) {
            viewModel.exportSigningKeyToUri(context, uri, pendingExportPassphrase)
            pendingExportPassphrase = ""
        }
    }

    val importKeyLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.onKeyImportUriSelected(uri)
        }
    }

    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is BuildUiEvent.ShowMessage -> onShowSnackbar(event.text)
                is BuildUiEvent.LaunchIntent -> {
                    try {
                        context.startActivity(event.intent)
                    } catch (_: Throwable) {
                        onShowSnackbar("برنامه‌ای برای انجام این عملیات یافت نشد.")
                    }
                }
                is BuildUiEvent.RequestUnknownAppsPermission -> {
                    showUnknownAppsDialog = event.intent
                }
                BuildUiEvent.RequireVipUpgrade -> {
                    onOpenVipUpgrade()
                }
            }
        }
    }

    showUnknownAppsDialog?.let { permIntent ->
        AlertDialog(
            onDismissRequest = { showUnknownAppsDialog = null },
            title = { Text(stringResource(R.string.build_install_permission_title)) },
            text = { Text(stringResource(R.string.build_install_permission_body)) },
            confirmButton = {
                TextButton(
                    onClick = {
                        showUnknownAppsDialog = null
                        try {
                            context.startActivity(permIntent)
                        } catch (_: Throwable) {
                            onShowSnackbar("امکان باز کردن تنظیمات نصب وجود ندارد.")
                        }
                    }
                ) {
                    Text(stringResource(R.string.action_open_settings))
                }
            },
            dismissButton = {
                TextButton(onClick = { showUnknownAppsDialog = null }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    if (uiState.showKeyExportDialog) {
        KeyPassphraseDialog(
            title = stringResource(R.string.build_key_export_dialog_title),
            subtitle = stringResource(R.string.build_key_export_dialog_body),
            confirmLabel = stringResource(R.string.build_key_export_action),
            onDismiss = viewModel::dismissExportDialog,
            onConfirm = { pass ->
                pendingExportPassphrase = pass
                val slug = uiState.packageName.replace('.', '_').ifBlank { "app" }
                exportKeyLauncher.launch("barnamehsaz_${slug}.bskey")
            }
        )
    }

    if (uiState.showKeyImportDialog) {
        KeyPassphraseDialog(
            title = stringResource(R.string.build_key_import_dialog_title),
            subtitle = stringResource(R.string.build_key_import_dialog_body),
            confirmLabel = stringResource(R.string.build_key_import_action),
            onDismiss = viewModel::dismissKeyImportDialog,
            onConfirm = { pass -> viewModel.importSigningKey(context, pass, allowOverwrite = false) }
        )
    }

    if (uiState.showOverwriteKeyConfirm) {
        AlertDialog(
            onDismissRequest = viewModel::dismissKeyImportDialog,
            icon = {
                Icon(
                    imageVector = Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error
                )
            },
            title = { Text(stringResource(R.string.build_key_overwrite_title)) },
            text = { Text(stringResource(R.string.build_key_overwrite_body)) },
            confirmButton = {
                TextButton(
                    onClick = { viewModel.confirmOverwriteSigningKey(context) },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text(stringResource(R.string.build_key_overwrite_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = viewModel::dismissKeyImportDialog) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }

    Column(
        modifier = modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Header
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
                    modifier = Modifier.testTag("build_back_button")
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                        contentDescription = stringResource(R.string.cd_back_button)
                    )
                }
                Spacer(modifier = Modifier.width(4.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.build_screen_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = stringResource(R.string.build_screen_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        if (uiState.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return
        }

        val project = uiState.project
        if (project == null) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(stringResource(R.string.error_project_not_found))
            }
            return
        }

        LazyColumn(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .widthIn(max = 720.dp)
                .testTag("apk_builder_list"),
            contentPadding = PaddingValues(horizontal = 20.dp, vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // 0. Server Coin Wallet / Monthly Subscription Build Cost Card
            item(key = "wallet_build_cost_status") {
                val hasSub = walletAccount.hasActiveSubscription
                val hasCoins = walletAccount.coinBalance >= 1
                val bgColor = when {
                    hasSub -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
                    hasCoins -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    else -> MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                }
                val fgColor = when {
                    hasSub -> MaterialTheme.colorScheme.onSecondaryContainer
                    hasCoins -> MaterialTheme.colorScheme.onPrimaryContainer
                    else -> MaterialTheme.colorScheme.onErrorContainer
                }
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = bgColor,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    modifier = Modifier.testTag("build_wallet_status_card")
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = if (hasSub) Icons.Rounded.AllInclusive else Icons.Rounded.MonetizationOn,
                            contentDescription = null,
                            tint = fgColor
                        )
                        Text(
                            text = when {
                                walletAccount.isBalanceCachedOffline || walletAccount.userId.isBlank() ->
                                    stringResource(R.string.wallet_build_offline_hint)
                                hasSub -> stringResource(R.string.wallet_build_cost_sub)
                                hasCoins -> stringResource(
                                    R.string.wallet_build_cost_coin,
                                    PersianDateFormatter.formatInt(walletAccount.coinBalance)
                                )
                                else -> stringResource(R.string.wallet_build_insufficient)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = fgColor,
                            modifier = Modifier.weight(1f)
                        )
                        if (!hasSub) {
                            FilledTonalButton(
                                onClick = onOpenVipUpgrade,
                                modifier = Modifier.testTag("build_open_wallet_button")
                            ) {
                                Text(stringResource(R.string.wallet_open_button), maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 1. Project & Build Config Card
            item(key = "build_config") {
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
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
                                iconFile = uiState.iconFile,
                                iconVersion = project.iconVersion,
                                size = 56.dp,
                                shape = MaterialTheme.shapes.medium
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = stringResource(R.string.build_config_section_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = stringResource(R.string.build_offline_engine_badge),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }

                        OutlinedTextField(
                            value = uiState.appName,
                            onValueChange = viewModel::updateAppName,
                            label = { Text(stringResource(R.string.label_app_name)) },
                            singleLine = true,
                            enabled = !uiState.buildProgress.isRunning,
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("build_app_name_input")
                        )

                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            OutlinedTextField(
                                value = uiState.packageName,
                                onValueChange = viewModel::updatePackageName,
                                label = { Text(stringResource(R.string.label_package_name)) },
                                textStyle = PackageNameTextStyle,
                                singleLine = true,
                                enabled = !uiState.buildProgress.isRunning,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("build_package_name_input")
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                OutlinedTextField(
                                    value = uiState.versionName,
                                    onValueChange = viewModel::updateVersionName,
                                    label = { Text(stringResource(R.string.build_label_version_name)) },
                                    singleLine = true,
                                    enabled = !uiState.buildProgress.isRunning,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("build_version_name_input")
                                )
                                OutlinedTextField(
                                    value = uiState.versionCodeText,
                                    onValueChange = viewModel::updateVersionCode,
                                    label = { Text(stringResource(R.string.build_label_version_code)) },
                                    singleLine = true,
                                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                                    enabled = !uiState.buildProgress.isRunning,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("build_version_code_input")
                                )
                            }
                        }

                        if (uiState.configIssues.isNotEmpty()) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                uiState.configIssues.forEach { issue ->
                                    Text(
                                        text = "• ${issue.message}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                }
            }

            // 2. Validation Summary Card
            item(key = "validation_card") {
                val report = uiState.validationReport
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = if (report?.isValid == true) {
                                    Icons.Rounded.CheckCircle
                                } else {
                                    Icons.Rounded.WarningAmber
                                },
                                contentDescription = null,
                                tint = if (report?.isValid == true) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            Text(
                                text = stringResource(R.string.build_validation_section_title),
                                style = MaterialTheme.typography.titleMedium,
                                modifier = Modifier.weight(1f)
                            )
                            if (uiState.isValidating) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp
                                )
                            }
                        }

                        if (report != null) {
                            Text(
                                text = stringResource(
                                    R.string.build_validation_counts,
                                    report.pageCount.toString(),
                                    report.buttonCount.toString(),
                                    report.listCount.toString(),
                                    report.actionCount.toString()
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Text(
                                text = stringResource(
                                    R.string.build_media_status_summary,
                                    report.validMediaCount.toString(),
                                    report.totalMediaCount.toString(),
                                    formatSize(report.totalMediaBytes)
                                ),
                                style = MaterialTheme.typography.bodySmall,
                                color = if (report.missingMediaCount == 0) {
                                    MaterialTheme.colorScheme.secondary
                                } else {
                                    MaterialTheme.colorScheme.error
                                }
                            )
                            report.blockingIssues.forEach { issue ->
                                Text(
                                    text = "• ${issue.message}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.error
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            OutlinedButton(
                                onClick = viewModel::runValidation,
                                enabled = !uiState.isValidating && !uiState.buildProgress.isRunning,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("build_validate_button")
                            ) {
                                Text(stringResource(R.string.build_action_validate))
                            }

                            if (uiState.buildProgress.isRunning) {
                                Button(
                                    onClick = viewModel::cancelBuild,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = MaterialTheme.colorScheme.error
                                    ),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("build_cancel_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Cancel,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.build_action_cancel))
                                }
                            } else {
                                Button(
                                    onClick = viewModel::startBuild,
                                    enabled = uiState.configIssues.isEmpty(),
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("build_start_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Android,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Text(stringResource(R.string.build_action_start))
                                }
                            }
                        }
                    }
                }
            }

            // 3. Signing Identity & Security Card
            item(key = "signing_card") {
                val info = uiState.signingIdentity
                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.VerifiedUser,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Text(
                                text = stringResource(R.string.build_signing_section_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }

                        if (info != null) {
                            Text(
                                text = stringResource(R.string.build_signing_ready_status, info.storageProtectionMode),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.secondary
                            )
                            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                                Text(
                                    text = "SHA-256: ${info.sha256Fingerprint.take(47)}…",
                                    style = PackageNameTextStyle,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        } else {
                            Text(
                                text = stringResource(R.string.build_signing_will_create),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Surface(
                            shape = MaterialTheme.shapes.small,
                            color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)
                        ) {
                            Row(
                                modifier = Modifier.padding(10.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.onErrorContainer,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = stringResource(R.string.build_signing_key_loss_warning),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onErrorContainer
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            FilledTonalButton(
                                onClick = viewModel::openExportDialog,
                                enabled = !uiState.keyOperationInProgress && !uiState.buildProgress.isRunning,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("build_export_key_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Key,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text(stringResource(R.string.build_key_export_action), maxLines = 1)
                            }
                            OutlinedButton(
                                onClick = { importKeyLauncher.launch(arrayOf("*/*")) },
                                enabled = !uiState.keyOperationInProgress && !uiState.buildProgress.isRunning,
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("build_import_key_button")
                            ) {
                                Text(stringResource(R.string.build_key_import_action), maxLines = 1)
                            }
                        }
                    }
                }
            }

            // 4. Progress & Logs Card
            val progress = uiState.buildProgress
            if (progress.stage != BuildStage.IDLE || progress.logs.isNotEmpty()) {
                item(key = "build_progress") {
                    Surface(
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
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val icon = when (progress.stage) {
                                    BuildStage.COMPLETED -> Icons.Rounded.CheckCircle
                                    BuildStage.FAILED -> Icons.Rounded.ErrorOutline
                                    BuildStage.CANCELLED -> Icons.Rounded.Cancel
                                    else -> Icons.Rounded.Download
                                }
                                val tint = when (progress.stage) {
                                    BuildStage.COMPLETED -> MaterialTheme.colorScheme.secondary
                                    BuildStage.FAILED -> MaterialTheme.colorScheme.error
                                    else -> MaterialTheme.colorScheme.primary
                                }
                                Icon(imageVector = icon, contentDescription = null, tint = tint)
                                Text(
                                    text = progress.statusText.ifBlank { stringResource(R.string.build_logs_title) },
                                    style = MaterialTheme.typography.titleSmall,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            if (progress.isRunning || progress.progress > 0f) {
                                LinearProgressIndicator(
                                    progress = { progress.progress.coerceIn(0f, 1f) },
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }

                            if (progress.logs.isNotEmpty()) {
                                HorizontalDivider()
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    progress.logs.takeLast(12).forEach { entry ->
                                        val color = when (entry.level) {
                                            BuildLogLevel.SUCCESS -> MaterialTheme.colorScheme.secondary
                                            BuildLogLevel.ERROR -> MaterialTheme.colorScheme.error
                                            BuildLogLevel.WARNING -> MaterialTheme.colorScheme.tertiary
                                            BuildLogLevel.INFO -> MaterialTheme.colorScheme.onSurfaceVariant
                                        }
                                        Text(
                                            text = "• ${entry.message}",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = color
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // 5. Result Card with Open/Share/Install actions
            progress.output?.let { output ->
                item(key = "build_result") {
                    BuildResultCard(
                        output = output,
                        onOpenLocation = { viewModel.openOutputLocation(context) },
                        onShareApk = { viewModel.shareApk(context, output) },
                        onInstallApk = { viewModel.installApk(context, output) }
                    )
                }
            }

            // 6. Build History
            if (uiState.buildHistory.isNotEmpty()) {
                item(key = "history_header") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(top = 4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.History,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = stringResource(R.string.build_history_title),
                            style = MaterialTheme.typography.titleSmall
                        )
                    }
                }
                items(uiState.buildHistory, key = { "rec_${it.id}" }) { rec ->
                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (rec.status == "SUCCESS") Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = if (rec.status == "SUCCESS") MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "${rec.appName} — v${rec.versionName} (${rec.versionCode})",
                                    style = MaterialTheme.typography.labelLarge
                                )
                                Text(
                                    text = rec.outputLocation ?: rec.errorMessage ?: rec.status,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            if (rec.sizeBytes > 0L) {
                                Text(
                                    text = formatSize(rec.sizeBytes),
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
}

@Composable
private fun BuildResultCard(
    output: BuildOutputSummary,
    onOpenLocation: () -> Unit,
    onShareApk: () -> Unit,
    onInstallApk: () -> Unit
) {
    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.secondary)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.CheckCircle,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.secondary
                )
                Text(
                    text = stringResource(R.string.build_result_success_title),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
            }
            Text(
                text = stringResource(R.string.build_result_path, output.displayLocation),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = stringResource(
                    R.string.build_result_size_and_ver,
                    formatSize(output.sizeBytes),
                    output.versionName,
                    output.versionCode.toString()
                ),
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                text = stringResource(R.string.build_result_time, formatBuildTime(output.builtAtEpochMillis)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Button(
                    onClick = onInstallApk,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("build_install_apk_button")
                ) {
                    Icon(Icons.Rounded.InstallMobile, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.build_action_install), maxLines = 1)
                }
                FilledTonalButton(
                    onClick = onShareApk,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("build_share_apk_button")
                ) {
                    Icon(Icons.Rounded.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(stringResource(R.string.build_action_share), maxLines = 1)
                }
            }
            OutlinedButton(
                onClick = onOpenLocation,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("build_open_location_button")
            ) {
                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text(stringResource(R.string.build_action_open_folder))
            }
        }
    }
}

@Composable
private fun KeyPassphraseDialog(
    title: String,
    subtitle: String,
    confirmLabel: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var passphrase by remember { mutableStateOf("") }
    val valid = passphrase.length >= ApkKeystoreManager.MIN_BACKUP_PASSPHRASE_LEN

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(subtitle, style = MaterialTheme.typography.bodySmall)
                OutlinedTextField(
                    value = passphrase,
                    onValueChange = { passphrase = it },
                    label = { Text(stringResource(R.string.build_key_passphrase_label)) },
                    visualTransformation = PasswordVisualTransformation(),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                if (passphrase.isNotEmpty() && !valid) {
                    Text(
                        text = stringResource(R.string.build_key_passphrase_min_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onConfirm(passphrase) },
                enabled = valid
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

private fun formatSize(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> "%.2f مگابایت".format(bytes / (1024.0 * 1024.0))
    bytes >= 1024L -> "%.1f کیلوبایت".format(bytes / 1024.0)
    else -> "$bytes بایت"
}

private fun formatBuildTime(epochMillis: Long): String {
    val fmt = SimpleDateFormat("yyyy/MM/dd HH:mm", Locale.getDefault())
    return fmt.format(Date(epochMillis))
}
