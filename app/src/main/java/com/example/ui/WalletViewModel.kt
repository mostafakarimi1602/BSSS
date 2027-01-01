package com.example.ui

import android.app.Activity
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.billing.BarnamehSazProduct
import com.example.billing.BillingProductDetails
import com.example.billing.CoinLedgerEntry
import com.example.billing.MSG_OFFLINE_ERROR
import com.example.billing.PendingWalletPurchase
import com.example.billing.ServerApiResult
import com.example.billing.WalletAccountInfo
import com.example.billing.WalletPurchaseUiState
import com.example.billing.WalletStartupState
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

sealed interface WalletUiEvent {
    data class ShowMessage(val text: String) : WalletUiEvent
    data object AccountRecovered : WalletUiEvent
}

data class WalletUiState(
    val startupState: WalletStartupState = WalletStartupState.Checking,
    val account: WalletAccountInfo = WalletAccountInfo(),
    val productDetails: Map<String, BillingProductDetails> = emptyMap(),
    val pendingPurchases: List<PendingWalletPurchase> = emptyList(),
    val transactions: List<CoinLedgerEntry> = emptyList(),
    val transactionsTotal: Int = 0,
    val isLoadingTransactions: Boolean = false,
    val isLoadingProducts: Boolean = false,
    val isRefreshing: Boolean = false,
    val isRecovering: Boolean = false,
    val recoveryError: String? = null,
    val showRecoverDialog: Boolean = false,
    val oneTimeRecoveryCode: String? = null,
    val purchaseState: WalletPurchaseUiState = WalletPurchaseUiState.Idle
) {
    val hasMoreTransactions: Boolean
        get() = transactions.size < transactionsTotal
}

class WalletViewModel(
    private val walletRepository: com.example.billing.WalletRepository
) : ViewModel() {

    private val _uiState = MutableStateFlow(WalletUiState())
    val uiState: StateFlow<WalletUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<WalletUiEvent>()
    val events: SharedFlow<WalletUiEvent> = _events.asSharedFlow()

    init {
        viewModelScope.launch {
            walletRepository.startupState.collect { st ->
                _uiState.update { curr ->
                    curr.copy(
                        startupState = st,
                        oneTimeRecoveryCode = (st as? WalletStartupState.Ready)?.oneTimeRecoveryCode
                            ?: curr.oneTimeRecoveryCode
                    )
                }
            }
        }
        viewModelScope.launch {
            walletRepository.account.collect { acct ->
                _uiState.update { it.copy(account = acct) }
            }
        }
        viewModelScope.launch {
            walletRepository.productDetails.collect { details ->
                _uiState.update { it.copy(productDetails = details) }
            }
        }
        viewModelScope.launch {
            walletRepository.pendingPurchases.collect { pending ->
                _uiState.update { it.copy(pendingPurchases = pending) }
            }
        }
        viewModelScope.launch {
            walletRepository.transactions.collect { txs ->
                _uiState.update { it.copy(transactions = txs) }
            }
        }
        viewModelScope.launch {
            walletRepository.transactionsTotal.collect { total ->
                _uiState.update { it.copy(transactionsTotal = total) }
            }
        }
        viewModelScope.launch {
            walletRepository.purchaseState.collect { ps ->
                _uiState.update { it.copy(purchaseState = ps) }
            }
        }

        // Kick off online-first account/wallet startup gate immediately.
        retryStartupSync()
    }

    fun retryStartupSync() {
        viewModelScope.launch {
            walletRepository.initializeOrRefreshOnStartup()
        }
    }

    fun confirmRecoveryCodeSaved() {
        viewModelScope.launch {
            walletRepository.confirmRecoveryCodeSaved()
            _uiState.update { it.copy(oneTimeRecoveryCode = null) }
            _events.emit(WalletUiEvent.ShowMessage("کد بازیابی شما تأیید شد. لطفاً آن را در جای امن نگه دارید."))
        }
    }

    fun openRecoverDialog() {
        _uiState.update { it.copy(showRecoverDialog = true, recoveryError = null) }
    }

    fun dismissRecoverDialog() {
        _uiState.update { it.copy(showRecoverDialog = false, recoveryError = null) }
    }

    fun submitRecoveryCode(code: String) {
        if (_uiState.value.isRecovering) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRecovering = true, recoveryError = null) }
            when (val res = walletRepository.recoverAccount(code)) {
                is ServerApiResult.Success -> {
                    _uiState.update {
                        it.copy(
                            isRecovering = false,
                            showRecoverDialog = false,
                            recoveryError = null,
                            oneTimeRecoveryCode = null
                        )
                    }
                    _events.emit(WalletUiEvent.AccountRecovered)
                    _events.emit(WalletUiEvent.ShowMessage("حساب کاربری با موفقیت بازیابی شد."))
                    loadTransactions(reset = true)
                }
                is ServerApiResult.Failure -> {
                    _uiState.update {
                        it.copy(
                            isRecovering = false,
                            recoveryError = res.message ?: MSG_OFFLINE_ERROR
                        )
                    }
                }
            }
        }
    }

    fun openWalletScreen() {
        refreshWallet()
        loadProducts()
        loadTransactions(reset = true)
    }

    fun refreshWallet() {
        if (_uiState.value.isRefreshing) return
        viewModelScope.launch {
            _uiState.update { it.copy(isRefreshing = true) }
            val currentStartup = _uiState.value.startupState
            if (currentStartup !is WalletStartupState.Ready) {
                val res = walletRepository.initializeOrRefreshOnStartup()
                _uiState.update { it.copy(isRefreshing = false) }
                when (res) {
                    is WalletStartupState.OfflineError -> _events.emit(WalletUiEvent.ShowMessage(res.message))
                    is WalletStartupState.ServiceError -> _events.emit(WalletUiEvent.ShowMessage(res.message))
                    is WalletStartupState.Ready -> {
                        loadProducts()
                        loadTransactions(reset = true)
                    }
                    WalletStartupState.Checking -> Unit
                }
                return@launch
            }
            val res = walletRepository.refreshWallet()
            _uiState.update { it.copy(isRefreshing = false) }
            if (res is ServerApiResult.Failure) {
                _events.emit(WalletUiEvent.ShowMessage(res.message ?: MSG_OFFLINE_ERROR))
            }
        }
    }

    fun loadProducts() {
        if (_uiState.value.isLoadingProducts) return
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingProducts = true) }
            walletRepository.loadMyketProductPrices()
            _uiState.update { it.copy(isLoadingProducts = false) }
        }
    }

    fun loadTransactions(reset: Boolean = false) {
        if (_uiState.value.isLoadingTransactions) return
        val offset = if (reset) 0 else _uiState.value.transactions.size
        viewModelScope.launch {
            _uiState.update { it.copy(isLoadingTransactions = true) }
            walletRepository.loadTransactions(limit = 20, offset = offset, append = !reset)
            _uiState.update { it.copy(isLoadingTransactions = false) }
        }
    }

    fun purchaseProduct(activity: Activity, product: BarnamehSazProduct) {
        viewModelScope.launch {
            val result = walletRepository.purchaseProduct(activity, product)
            handlePurchaseResult(result)
        }
    }

    fun retryPendingPurchases() {
        viewModelScope.launch {
            val result = walletRepository.retryPendingPurchases()
            handlePurchaseResult(result)
        }
    }

    fun restorePurchases() {
        viewModelScope.launch {
            val result = walletRepository.restorePurchasesFromStoreAndServer()
            handlePurchaseResult(result)
        }
    }

    fun clearPurchaseFeedback() {
        walletRepository.clearPurchaseFeedback()
    }

    private suspend fun handlePurchaseResult(state: WalletPurchaseUiState) {
        when (state) {
            is WalletPurchaseUiState.Success -> {
                _events.emit(WalletUiEvent.ShowMessage(state.message))
                loadTransactions(reset = true)
            }
            is WalletPurchaseUiState.PendingRetry -> _events.emit(WalletUiEvent.ShowMessage(state.message))
            is WalletPurchaseUiState.Error -> _events.emit(WalletUiEvent.ShowMessage(state.message))
            WalletPurchaseUiState.Cancelled -> _events.emit(WalletUiEvent.ShowMessage("خرید لغو شد."))
            else -> Unit
        }
    }
}

class WalletViewModelFactory(
    private val container: com.example.data.AppContainer
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(WalletViewModel::class.java)) {
            return WalletViewModel(container.walletRepository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
