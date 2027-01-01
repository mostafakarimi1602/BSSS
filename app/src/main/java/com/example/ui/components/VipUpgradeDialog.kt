package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AllInclusive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudOff
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.billing.EntitlementStatus
import com.example.billing.PurchaseState
import com.example.ui.VipUiState

@Composable
fun VipUpgradeCard(
    vipState: VipUiState,
    onPurchaseClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onRetryVerificationClick: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val entitlement = vipState.entitlement
    val isVip = entitlement.isVipActive
    val borderColor = if (isVip) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.outlineVariant
    }

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .testTag("vip_status_card"),
        shape = MaterialTheme.shapes.large,
        color = if (isVip) {
            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLowest
        },
        border = BorderStroke(if (isVip) 1.5.dp else 1.dp, borderColor)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (isVip) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    }
                ) {
                    Icon(
                        imageVector = if (isVip) Icons.Rounded.Verified else Icons.Rounded.WorkspacePremium,
                        contentDescription = null,
                        tint = if (isVip) {
                            MaterialTheme.colorScheme.onPrimary
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier
                            .padding(8.dp)
                            .size(22.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.vip_title),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (isVip) {
                            stringResource(R.string.vip_status_active)
                        } else {
                            stringResource(R.string.vip_status_free)
                        },
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.Medium,
                        color = if (isVip) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        modifier = Modifier.testTag("vip_status_badge")
                    )
                }
            }

            if (isVip && entitlement.isServerVerified) {
                Text(
                    text = stringResource(R.string.vip_server_verified_badge),
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.primary
                )
            }

            if (isVip && !entitlement.verifiedOrderIdRedacted.isNullOrBlank()) {
                Text(
                    text = stringResource(R.string.vip_order_ref, entitlement.verifiedOrderIdRedacted),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            VipBenefitsList()

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

            // Real price from Myket only — never hardcode/fabricate a price
            if (!isVip) {
                val realPrice = vipState.productDetails?.price?.takeIf { it.isNotBlank() }
                Text(
                    text = when {
                        !vipState.isConfigured && !vipState.isServerConfigured ->
                            stringResource(R.string.vip_server_not_configured)
                        !vipState.isConfigured -> stringResource(R.string.vip_not_configured)
                        realPrice != null -> stringResource(R.string.vip_price_label, realPrice)
                        vipState.purchaseState is PurchaseState.ProductUnavailable ->
                            stringResource(R.string.vip_product_unavailable)
                        else -> stringResource(R.string.vip_price_unavailable)
                    },
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = if (realPrice != null) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        !vipState.isConfigured -> MaterialTheme.colorScheme.error
                        realPrice != null -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier.testTag("vip_price_text")
                )
            }

            VipStatusFeedbackBanner(vipState = vipState)

            Text(
                text = if (isVip) {
                    stringResource(R.string.vip_export_vip_unlimited)
                } else if (entitlement.hasFreeExportRemaining) {
                    stringResource(R.string.vip_export_free_remaining)
                } else {
                    stringResource(R.string.vip_export_free_used)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (!isVip && entitlement.hasPendingVerification) {
                OutlinedButton(
                    onClick = onRetryVerificationClick,
                    enabled = vipState.isConfigured && !vipState.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vip_retry_verification_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.vip_button_retry_verification),
                        maxLines = 1
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (!isVip) {
                    Button(
                        onClick = onPurchaseClick,
                        enabled = vipState.isConfigured && !vipState.isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .testTag("vip_purchase_button")
                    ) {
                        if (vipState.isBusy) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.ShoppingCart,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(
                            text = stringResource(R.string.vip_button_purchase),
                            maxLines = 1
                        )
                    }
                }
                OutlinedButton(
                    onClick = onRestoreClick,
                    enabled = vipState.isConfigured && !vipState.isBusy,
                    modifier = Modifier
                        .weight(1f)
                        .testTag("vip_restore_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.vip_button_restore),
                        maxLines = 1
                    )
                }
            }

            Text(
                text = stringResource(R.string.vip_sku_note),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun VipUpgradeDialog(
    vipState: VipUiState,
    onPurchaseClick: () -> Unit,
    onRestoreClick: () -> Unit,
    onDismiss: () -> Unit,
    onRetryVerificationClick: () -> Unit = {}
) {
    AlertDialog(
        onDismissRequest = {
            if (!vipState.isBusy) onDismiss()
        },
        modifier = Modifier.testTag("vip_upgrade_dialog"),
        icon = {
            Icon(
                imageVector = if (vipState.entitlement.isVipActive) {
                    Icons.Rounded.Verified
                } else {
                    Icons.Rounded.WorkspacePremium
                },
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = {
            Text(
                text = stringResource(R.string.vip_title),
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
                    text = if (vipState.entitlement.isVipActive) {
                        stringResource(R.string.vip_status_active)
                    } else {
                        stringResource(R.string.vip_export_free_used)
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (vipState.entitlement.isVipActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    }
                )

                VipBenefitsList()

                val realPrice = vipState.productDetails?.price?.takeIf { it.isNotBlank() }
                if (!vipState.entitlement.isVipActive) {
                    Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.surfaceContainerHigh
                    ) {
                        Text(
                            text = when {
                                !vipState.isConfigured && !vipState.isServerConfigured ->
                                    stringResource(R.string.vip_server_not_configured)
                                !vipState.isConfigured -> stringResource(R.string.vip_not_configured)
                                realPrice != null -> stringResource(R.string.vip_price_label, realPrice)
                                vipState.purchaseState is PurchaseState.ProductUnavailable ->
                                    stringResource(R.string.vip_product_unavailable)
                                else -> stringResource(R.string.vip_price_unavailable)
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }

                VipStatusFeedbackBanner(vipState = vipState)

                if (!vipState.entitlement.isVipActive && vipState.entitlement.hasPendingVerification) {
                    OutlinedButton(
                        onClick = onRetryVerificationClick,
                        enabled = vipState.isConfigured && !vipState.isBusy,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("vip_dialog_retry_verification_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Restore,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text(stringResource(R.string.vip_button_retry_verification))
                    }
                }

                Text(
                    text = stringResource(R.string.vip_offline_note),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedButton(
                    onClick = onRestoreClick,
                    enabled = vipState.isConfigured && !vipState.isBusy,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("vip_dialog_restore_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Restore,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(stringResource(R.string.vip_button_restore))
                }
            }
        },
        confirmButton = {
            if (!vipState.entitlement.isVipActive) {
                Button(
                    onClick = onPurchaseClick,
                    enabled = vipState.isConfigured && !vipState.isBusy,
                    modifier = Modifier.testTag("vip_dialog_purchase_button")
                ) {
                    if (vipState.isBusy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                    }
                    Text(stringResource(R.string.vip_button_purchase))
                }
            } else {
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("vip_dialog_done_button")
                ) {
                    Text(stringResource(R.string.vip_close))
                }
            }
        },
        dismissButton = {
            if (!vipState.entitlement.isVipActive) {
                TextButton(
                    onClick = onDismiss,
                    enabled = !vipState.isBusy,
                    modifier = Modifier.testTag("vip_dialog_cancel_button")
                ) {
                    Text(stringResource(R.string.vip_close))
                }
            }
        }
    )
}

@Composable
private fun VipBenefitsList() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        VipBenefitRow(Icons.Rounded.AllInclusive, stringResource(R.string.vip_benefit_unlimited))
        VipBenefitRow(Icons.Rounded.CheckCircle, stringResource(R.string.vip_benefit_onetime))
        VipBenefitRow(Icons.Rounded.Restore, stringResource(R.string.vip_benefit_restore))
        VipBenefitRow(Icons.Rounded.CloudOff, stringResource(R.string.vip_benefit_offline))
    }
}

@Composable
private fun VipBenefitRow(
    icon: ImageVector,
    text: String
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp)
        )
        Text(
            text = text,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurface
        )
    }
}

@Composable
private fun VipStatusFeedbackBanner(vipState: VipUiState) {
    val purchase = vipState.purchaseState
    val statusText: String?
    val isError: Boolean
    when {
        purchase is PurchaseState.Connecting -> {
            statusText = stringResource(R.string.vip_status_connecting)
            isError = false
        }
        purchase is PurchaseState.Checking -> {
            statusText = stringResource(R.string.vip_status_checking)
            isError = false
        }
        purchase is PurchaseState.Purchasing -> {
            statusText = stringResource(R.string.vip_status_purchasing)
            isError = false
        }
        purchase is PurchaseState.Verified -> {
            statusText = stringResource(R.string.vip_status_verified)
            isError = false
        }
        purchase is PurchaseState.PendingVerification -> {
            statusText = purchase.message
            isError = true
        }
        purchase is PurchaseState.Cancelled -> {
            statusText = stringResource(R.string.vip_status_cancelled)
            isError = true
        }
        purchase is PurchaseState.NotFound -> {
            statusText = stringResource(R.string.vip_status_not_found)
            isError = false
        }
        purchase is PurchaseState.ProductUnavailable -> {
            statusText = stringResource(R.string.vip_product_unavailable)
            isError = true
        }
        purchase is PurchaseState.TemporarilyUnavailable -> {
            statusText = purchase.message
            isError = true
        }
        purchase is PurchaseState.Error -> {
            statusText = purchase.message
            isError = true
        }
        vipState.entitlement.hasPendingVerification && !vipState.entitlement.isVipActive -> {
            statusText = stringResource(R.string.vip_status_pending_verification)
            isError = true
        }
        vipState.entitlement.status == EntitlementStatus.RESTORE_REQUIRED -> {
            statusText = stringResource(R.string.vip_status_restore_required)
            isError = true
        }
        else -> {
            statusText = null
            isError = false
        }
    }

    if (statusText != null) {
        Surface(
            shape = MaterialTheme.shapes.small,
            color = if (isError) {
                MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.65f)
            } else {
                MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
            }
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (vipState.isBusy) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp
                    )
                } else {
                    Icon(
                        imageVector = if (isError) Icons.Rounded.ErrorOutline else Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = if (isError) {
                            MaterialTheme.colorScheme.onErrorContainer
                        } else {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        },
                        modifier = Modifier.size(16.dp)
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isError) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    }
                )
            }
        }
    }
}
