package com.example.ui

import android.app.Activity
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.billing.BarnamehSazEntitlement
import com.example.billing.BillingConnectionState
import com.example.billing.BillingProductDetails
import com.example.billing.PurchaseState
import com.example.data.AppContainer
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

@Immutable
data class VipUiState(
    val entitlement: BarnamehSazEntitlement = BarnamehSazEntitlement(),
    val connectionState: BillingConnectionState = BillingConnectionState.DISCONNECTED,
    val purchaseState: PurchaseState = PurchaseState.Idle,
    val productDetails: BillingProductDetails? = null,
    val isConfigured: Boolean = false,
    val isServerConfigured: Boolean = false,
    val showUpgradeDialog: Boolean = false
) {
    val isBusy: Boolean
        get() = purchaseState is PurchaseState.Connecting ||
            purchaseState is PurchaseState.Checking ||
            purchaseState is PurchaseState.Purchasing
}

sealed interface VipUiEvent {
    data class ShowMessage(val message: String) : VipUiEvent
    data object VipActivated : VipUiEvent
}

class VipPurchaseViewModel(
    private val container: AppContainer
) : ViewModel() {

    private val billingRepo = container.billingRepository

    private val _showUpgradeDialog = MutableStateFlow(false)
    private val _uiState = MutableStateFlow(
        VipUiState(
            isConfigured = billingRepo.isFullyConfigured,
            isServerConfigured = billingRepo.isServerVerificationConfigured,
            purchaseState = billingRepo.purchaseState.value
        )
    )
    val uiState: StateFlow<VipUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<VipUiEvent>()
    val events: SharedFlow<VipUiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            billingRepo.initializeOfflineState()
            if (billingRepo.isFullyConfigured) {
                billingRepo.refreshSilently()
            }
        }
        viewModelScope.launch {
            combine(
                billingRepo.entitlement,
                billingRepo.connectionState,
                billingRepo.purchaseState,
                billingRepo.productDetails,
                _showUpgradeDialog
            ) { entitlement, connection, purchase, details, showDialog ->
                VipUiState(
                    entitlement = entitlement,
                    connectionState = connection,
                    purchaseState = purchase,
                    productDetails = details,
                    isConfigured = billingRepo.isFullyConfigured,
                    isServerConfigured = billingRepo.isServerVerificationConfigured,
                    showUpgradeDialog = showDialog
                )
            }.collect { combined ->
                _uiState.value = combined
            }
        }
    }

    fun openUpgradeDialog() {
        _showUpgradeDialog.value = true
        if (billingRepo.isFullyConfigured && billingRepo.productDetails.value == null) {
            viewModelScope.launch {
                billingRepo.loadProductDetails()
            }
        }
    }

    fun dismissUpgradeDialog() {
        _showUpgradeDialog.value = false
        billingRepo.clearTransientStatus()
    }

    fun startVipPurchase(activity: Activity) {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            when (val result = billingRepo.purchaseVip(activity)) {
                is PurchaseState.Verified -> {
                    _events.emit(VipUiEvent.ShowMessage("خرید با موفقیت توسط سرور تأیید شد."))
                    _events.emit(VipUiEvent.VipActivated)
                }
                is PurchaseState.PendingVerification -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                PurchaseState.Cancelled -> {
                    _events.emit(VipUiEvent.ShowMessage("خرید لغو شد."))
                }
                PurchaseState.NotConfigured -> {
                    val msg = if (!billingRepo.config.isConfigured) {
                        "کلید عمومی مایکت هنوز تنظیم نشده است."
                    } else {
                        "سرور تأیید خرید هنوز پیکربندی نشده است."
                    }
                    _events.emit(VipUiEvent.ShowMessage(msg))
                }
                PurchaseState.ProductUnavailable -> {
                    _events.emit(VipUiEvent.ShowMessage("محصول BUY_VIP در مایکت در دسترس نیست."))
                }
                is PurchaseState.TemporarilyUnavailable -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                is PurchaseState.Error -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                else -> Unit
            }
        }
    }

    fun retryPendingVerification() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            when (val result = billingRepo.retryPendingVerification()) {
                is PurchaseState.Verified -> {
                    _events.emit(VipUiEvent.ShowMessage("خرید با موفقیت توسط سرور تأیید شد."))
                    _events.emit(VipUiEvent.VipActivated)
                }
                is PurchaseState.PendingVerification -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                PurchaseState.NotFound -> {
                    _events.emit(VipUiEvent.ShowMessage("خریدی در انتظار تأیید یافت نشد."))
                }
                PurchaseState.NotConfigured -> {
                    _events.emit(VipUiEvent.ShowMessage("سرور تأیید خرید هنوز پیکربندی نشده است."))
                }
                is PurchaseState.TemporarilyUnavailable -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                is PurchaseState.Error -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                else -> Unit
            }
        }
    }

    fun restorePurchases() {
        if (_uiState.value.isBusy) return
        viewModelScope.launch {
            when (val result = billingRepo.restoreVip()) {
                is PurchaseState.Verified -> {
                    _events.emit(VipUiEvent.ShowMessage("خرید با موفقیت بازیابی و تأیید شد."))
                    _events.emit(VipUiEvent.VipActivated)
                }
                PurchaseState.NotFound -> {
                    _events.emit(VipUiEvent.ShowMessage("خریدی برای بازیابی پیدا نشد."))
                }
                PurchaseState.NotConfigured -> {
                    val msg = if (!billingRepo.config.isConfigured) {
                        "کلید عمومی مایکت هنوز تنظیم نشده است."
                    } else {
                        "سرور تأیید خرید هنوز پیکربندی نشده است."
                    }
                    _events.emit(VipUiEvent.ShowMessage(msg))
                }
                is PurchaseState.TemporarilyUnavailable -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                is PurchaseState.Error -> {
                    _events.emit(VipUiEvent.ShowMessage(result.message))
                }
                else -> Unit
            }
        }
    }

    fun refreshInBackground() {
        if (_uiState.value.isBusy || !billingRepo.isFullyConfigured) return
        viewModelScope.launch {
            billingRepo.refreshSilently()
        }
    }

    override fun onCleared() {
        super.onCleared()
        // Shared billing connection is released safely by MainActivity lifecycle owner,
        // never prematurely torn down by a secondary screen.
    }
}

class VipPurchaseViewModelFactory(
    private val container: AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(VipPurchaseViewModel::class.java)) {
            return VipPurchaseViewModel(container) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
