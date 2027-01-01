package com.example.billing

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.UUID

sealed interface BuildAuthorizationOutcome {
    data class Authorized(val reservation: BuildReservationResult) : BuildAuthorizationOutcome
    data class InsufficientCoins(val coinBalance: Int) : BuildAuthorizationOutcome
    data class Offline(val message: String = MSG_OFFLINE_ERROR) : BuildAuthorizationOutcome
    data class Error(val message: String) : BuildAuthorizationOutcome
}

/**
 * Authoritative client-side coordinator for BarnamehSaz Phase 10.2:
 * - Anonymous account creation on first online startup (+3 server-granted coins + one-time recovery code)
 * - Account recovery via recovery code (with server-side session token rotation)
 * - Myket consumable (`BUY_COINS5/9/12/16`) and 30-day manual `inapp` (`BUY_MONTH`, NO auto-renewal) purchasing
 * - Mandatory server-issued single-use challenge before launching any purchase (no local nonce fallback)
 * - Strict verify-before-consume invariant: NEVER calls `consumeAsync` before server verification succeeds
 * - Encrypted pending-purchase retry queue so transient backend outages never lose user payments
 * - Reservation-based APK build authorization (`reserve` -> build locally -> `complete` or `cancel`)
 */
class WalletRepository(
    private val backendApi: WalletBackendApi,
    private val sessionStore: WalletSessionStore,
    private val billingGateway: BillingGateway,
    private val isOnline: () -> Boolean,
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val buildAuthorizationVerifier: BuildAuthorizationVerifier? = null
) {
    private val operationMutex = Mutex()
    private val purchaseInFlight = Mutex()
    private val finalizationMutex = Mutex()

    private val _startupState = MutableStateFlow<WalletStartupState>(WalletStartupState.Checking)
    val startupState: StateFlow<WalletStartupState> = _startupState.asStateFlow()

    private val _account = MutableStateFlow(WalletAccountInfo())
    val account: StateFlow<WalletAccountInfo> = _account.asStateFlow()

    private val _isBalanceCachedOffline = MutableStateFlow(false)
    val isBalanceCachedOffline: StateFlow<Boolean> = _isBalanceCachedOffline.asStateFlow()

    private val _productDetails = MutableStateFlow<Map<String, BillingProductDetails>>(emptyMap())
    val productDetails: StateFlow<Map<String, BillingProductDetails>> = _productDetails.asStateFlow()

    private val _pendingPurchases = MutableStateFlow<List<PendingWalletPurchase>>(emptyList())
    val pendingPurchases: StateFlow<List<PendingWalletPurchase>> = _pendingPurchases.asStateFlow()

    private val _pendingBuildFinalizations = MutableStateFlow<List<PendingBuildFinalization>>(emptyList())
    val pendingBuildFinalizations: StateFlow<List<PendingBuildFinalization>> = _pendingBuildFinalizations.asStateFlow()

    private val _buildFinalizationNotice = MutableStateFlow<String?>(null)
    val buildFinalizationNotice: StateFlow<String?> = _buildFinalizationNotice.asStateFlow()

    private val _transactions = MutableStateFlow<List<CoinLedgerEntry>>(emptyList())
    val transactions: StateFlow<List<CoinLedgerEntry>> = _transactions.asStateFlow()

    private val _transactionsTotal = MutableStateFlow(0)
    val transactionsTotal: StateFlow<Int> = _transactionsTotal.asStateFlow()

    private val _purchaseState = MutableStateFlow<WalletPurchaseUiState>(WalletPurchaseUiState.Idle)
    val purchaseState: StateFlow<WalletPurchaseUiState> = _purchaseState.asStateFlow()

    /**
     * Non-blocking offline-first wallet sync:
     * 1. Immediately loads any locally cached account marked `isBalanceCachedOffline = true`
     *    (clearly non-authoritative — never used to authorize builds or purchases).
     * 2. If offline or unreachable, keeps cached info visible and emits `OfflineError(MSG_OFFLINE_ERROR)`
     *    without blocking the user from creating, editing, saving, or previewing local projects.
     * 3. When online, refreshes the existing session OR creates a new anonymous account (+3 free coins)
     *    and flushes pending build finalizations and Myket purchases.
     */
    suspend fun initializeOrRefreshOnStartup(): WalletStartupState = operationMutex.withLock {
        _startupState.value = WalletStartupState.Checking
        _pendingPurchases.value = sessionStore.readPendingPurchases()
        _pendingBuildFinalizations.value = sessionStore.readPendingBuildFinalizations()

        val cachedAccount = sessionStore.readLastKnownAccount()?.copy(isBalanceCachedOffline = true)
        if (cachedAccount != null) {
            _account.value = cachedAccount
            _isBalanceCachedOffline.value = true
        }

        if (!isOnline()) {
            val offline = WalletStartupState.OfflineError(MSG_OFFLINE_ERROR, cachedAccount = cachedAccount)
            _startupState.value = offline
            return@withLock offline
        }
        if (!backendApi.isConfigured) {
            val err = WalletStartupState.ServiceError(
                message = "آدرس سرور کیف پول تنظیم نشده است. لطفاً مقدار VIP_BACKEND_URL را تنظیم کنید.",
                cachedAccount = cachedAccount
            )
            _startupState.value = err
            return@withLock err
        }

        val existingSession = sessionStore.readSession()
        if (existingSession != null) {
            when (val meRes = backendApi.getAccountMe(existingSession.authToken)) {
                is ServerApiResult.Success -> {
                    val authoritative = meRes.data.copy(isBalanceCachedOffline = false)
                    _account.value = authoritative
                    _isBalanceCachedOffline.value = false
                    sessionStore.saveLastKnownAccount(authoritative)
                    // Flush any durable build finalizations from prior sessions / process deaths first.
                    if (_pendingBuildFinalizations.value.isNotEmpty()) {
                        flushPendingBuildFinalizationsLocked(existingSession.authToken)
                    }
                    // Retry any pending purchases silently after session is confirmed.
                    if (_pendingPurchases.value.isNotEmpty()) {
                        retryPendingPurchasesLocked(existingSession.authToken)
                    }
                    val ready = WalletStartupState.Ready(account = _account.value)
                    _startupState.value = ready
                    return@withLock ready
                }
                is ServerApiResult.Failure -> {
                    if (meRes.category == ServerErrorCategory.NO_INTERNET ||
                        meRes.category == ServerErrorCategory.TIMEOUT ||
                        meRes.category == ServerErrorCategory.SERVER_UNAVAILABLE
                    ) {
                        val offline = WalletStartupState.OfflineError(MSG_OFFLINE_ERROR, cachedAccount = cachedAccount)
                        _startupState.value = offline
                        return@withLock offline
                    }
                    // Invalid/revoked/expired session (401): clear it so user can recover or start fresh cleanly.
                    if (meRes.httpStatus == 401) {
                        sessionStore.clearSession()
                        _account.value = WalletAccountInfo()
                        _isBalanceCachedOffline.value = false
                    } else {
                        val err = WalletStartupState.ServiceError(MSG_OFFLINE_ERROR, cachedAccount = cachedAccount)
                        _startupState.value = err
                        return@withLock err
                    }
                }
            }
        }

        // First launch (or revoked session after clearing): create a brand-new anonymous account.
        return@withLock when (val createRes = backendApi.createAnonymousAccount()) {
            is ServerApiResult.Success -> {
                val created = createRes.data
                val authoritative = created.account.copy(isBalanceCachedOffline = false)
                sessionStore.saveSession(
                    StoredWalletSession(
                        userId = authoritative.userId,
                        authToken = created.authToken,
                        sessionExpiresAt = created.sessionExpiresAt,
                        recoveryConfirmed = false,
                        accountCreationDate = authoritative.accountCreationDate
                    )
                )
                sessionStore.saveLastKnownAccount(authoritative)
                _account.value = authoritative
                _isBalanceCachedOffline.value = false
                val ready = WalletStartupState.Ready(
                    account = authoritative,
                    oneTimeRecoveryCode = created.recoveryCode
                )
                _startupState.value = ready
                ready
            }
            is ServerApiResult.Failure -> {
                val offline = WalletStartupState.OfflineError(MSG_OFFLINE_ERROR, cachedAccount = cachedAccount)
                _startupState.value = offline
                offline
            }
        }
    }

    suspend fun confirmRecoveryCodeSaved() {
        sessionStore.markRecoveryConfirmed()
        val current = _startupState.value
        if (current is WalletStartupState.Ready && current.oneTimeRecoveryCode != null) {
            _startupState.value = current.copy(oneTimeRecoveryCode = null)
        }
    }

    suspend fun recoverAccount(recoveryCode: String): ServerApiResult<WalletAccountInfo> =
        operationMutex.withLock {
            if (!isOnline()) {
                return@withLock ServerApiResult.Failure(
                    category = ServerErrorCategory.NO_INTERNET,
                    message = MSG_OFFLINE_ERROR
                )
            }
            if (!backendApi.isConfigured) {
                return@withLock ServerApiResult.Failure(
                    category = ServerErrorCategory.NOT_CONFIGURED,
                    message = "آدرس سرور کیف پول تنظیم نشده است. لطفاً مقدار VIP_BACKEND_URL را تنظیم کنید."
                )
            }
            val cleaned = recoveryCode.trim()
            if (cleaned.length < 16) {
                return@withLock ServerApiResult.Failure(
                    category = ServerErrorCategory.REJECTED_BY_SERVER,
                    errorCode = "INVALID_RECOVERY_CODE",
                    message = "کد بازیابی معتبر نیست."
                )
            }
            when (val res = backendApi.recoverAccount(cleaned)) {
                is ServerApiResult.Success -> {
                    val data = res.data
                    val authoritative = data.account.copy(isBalanceCachedOffline = false)
                    sessionStore.saveSession(
                        StoredWalletSession(
                            userId = authoritative.userId,
                            authToken = data.authToken,
                            sessionExpiresAt = data.sessionExpiresAt,
                            recoveryConfirmed = true,
                            accountCreationDate = authoritative.accountCreationDate
                        )
                    )
                    sessionStore.saveLastKnownAccount(authoritative)
                    _account.value = authoritative
                    _isBalanceCachedOffline.value = false
                    _transactions.value = emptyList()
                    _transactionsTotal.value = 0
                    _startupState.value = WalletStartupState.Ready(account = authoritative, oneTimeRecoveryCode = null)
                    ServerApiResult.Success(authoritative)
                }
                is ServerApiResult.Failure -> {
                    val msg = when {
                        res.errorCode == "INVALID_RECOVERY_CODE" -> "کد بازیابی اشتباه است یا حسابی با این کد یافت نشد."
                        res.category == ServerErrorCategory.RATE_LIMITED -> "تعداد تلاش‌ها زیاد است. کمی صبر کنید و دوباره امتحان کنید."
                        res.category == ServerErrorCategory.NO_INTERNET ||
                            res.category == ServerErrorCategory.TIMEOUT ||
                            res.category == ServerErrorCategory.SERVER_UNAVAILABLE -> MSG_OFFLINE_ERROR
                        else -> "بازیابی حساب انجام نشد."
                    }
                    ServerApiResult.Failure(res.category, res.httpStatus, res.errorCode, msg)
                }
            }
        }

    suspend fun refreshWallet(): ServerApiResult<WalletAccountInfo> {
        if (!isOnline()) return ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET, message = MSG_OFFLINE_ERROR)
        if (!backendApi.isConfigured) {
            return ServerApiResult.Failure(
                category = ServerErrorCategory.NOT_CONFIGURED,
                message = "آدرس سرور کیف پول تنظیم نشده است. لطفاً مقدار VIP_BACKEND_URL را تنظیم کنید."
            )
        }
        val session = sessionStore.readSession()
            ?: return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, httpStatus = 401, message = "نشست فعال نیست.")
        return when (val res = backendApi.getWallet(session.authToken)) {
            is ServerApiResult.Success -> {
                val authoritative = res.data.copy(isBalanceCachedOffline = false)
                _account.value = authoritative
                _isBalanceCachedOffline.value = false
                sessionStore.saveLastKnownAccount(authoritative)
                _startupState.value = WalletStartupState.Ready(account = authoritative)
                ServerApiResult.Success(authoritative)
            }
            is ServerApiResult.Failure -> {
                val msg = when (res.category) {
                    ServerErrorCategory.NO_INTERNET,
                    ServerErrorCategory.TIMEOUT,
                    ServerErrorCategory.SERVER_UNAVAILABLE -> MSG_OFFLINE_ERROR
                    ServerErrorCategory.RATE_LIMITED -> "تعداد درخواست‌ها زیاد است. کمی صبر کنید."
                    else -> if (res.httpStatus == 401) "نشست کاربری معتبر نیست. لطفاً دوباره متصل شوید." else MSG_OFFLINE_ERROR
                }
                ServerApiResult.Failure(res.category, res.httpStatus, res.errorCode, msg)
            }
        }
    }

    suspend fun loadTransactions(limit: Int = 25, offset: Int = 0, append: Boolean = false): ServerApiResult<WalletTransactionsPage> {
        if (!isOnline()) return ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET, message = MSG_OFFLINE_ERROR)
        val session = sessionStore.readSession()
            ?: return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, httpStatus = 401)
        return when (val res = backendApi.getWalletTransactions(session.authToken, limit, offset)) {
            is ServerApiResult.Success -> {
                _transactionsTotal.value = res.data.total
                _transactions.value = if (append) {
                    (_transactions.value + res.data.entries).distinctBy { it.id }
                } else {
                    res.data.entries
                }
                res
            }
            is ServerApiResult.Failure -> res
        }
    }

    suspend fun loadMyketProductPrices(): BillingOperationResult<Map<String, BillingProductDetails>> {
        val connected = billingGateway.connect()
        if (connected is BillingOperationResult.Failure) return connected
        // Phase 10.2: ALL 5 wallet SKUs including BUY_MONTH are strictly `inapp` (no `subs` queries).
        val res = billingGateway.queryProductDetailsBatch(
            inappSkus = BarnamehSazProduct.allSkus,
            subsSkus = emptyList()
        )
        if (res is BillingOperationResult.Success) {
            _productDetails.value = res.data
        }
        return res
    }

    /**
     * Purchases any of the 5 BarnamehSaz wallet/subscription SKUs through Myket:
     * 1. Obtains a mandatory single-use server-issued challenge bound to (user_id, product_id, package_name).
     *    If challenge creation fails, ABORTS the purchase immediately (NEVER falls back to local nonce).
     * 2. Launches standard `inapp` Myket purchase flow for ALL SKUs including BUY_MONTH (NO `launchSubscriptionPurchase`).
     * 3. Rejects any unexpected `"subs"` receipt type before persisting or verifying.
     * 4. Immediately persists the purchase record encrypted in DataStore BEFORE network verification.
     * 5. Calls `POST /v1/billing/verify` on the Cloudflare Worker.
     * 6. ONLY after the server responds `ok = true && safe_to_consume = true` does it call `consumeAsync`
     *    for the `inapp` purchase and clear the pending record.
     */
    suspend fun purchaseProduct(
        activity: Activity,
        product: BarnamehSazProduct
    ): WalletPurchaseUiState {
        if (!purchaseInFlight.tryLock()) {
            return WalletPurchaseUiState.Error("یک خرید در حال انجام است. لطفاً منتظر بمانید.")
        }
        try {
            if (!isOnline()) {
                val err = WalletPurchaseUiState.Error(MSG_OFFLINE_ERROR)
                _purchaseState.value = err
                return err
            }
            val session = sessionStore.readSession()
            if (session == null) {
                val err = WalletPurchaseUiState.Error("نشست حساب کاربری فعال نیست. لطفاً دوباره متصل شوید.")
                _purchaseState.value = err
                return err
            }

            _purchaseState.value = WalletPurchaseUiState.Purchasing(product.sku)

            val connectRes = billingGateway.connect()
            if (connectRes is BillingOperationResult.Failure) {
                val msg = when (connectRes.reason) {
                    BillingFailureReason.NOT_CONFIGURED -> "کلید عمومی مایکت تنظیم نشده است."
                    else -> "ارتباط با مایکت برقرار نشد."
                }
                return WalletPurchaseUiState.Error(msg).also { _purchaseState.value = it }
            }

            // Phase 10.2: Server-issued challenge is MANDATORY. Abort immediately if unavailable.
            val challenge = when (val chRes = backendApi.requestChallenge(session.authToken, product.sku)) {
                is ServerApiResult.Success -> chRes.data.challenge.trim()
                is ServerApiResult.Failure -> {
                    val msg = when (chRes.category) {
                        ServerErrorCategory.NO_INTERNET,
                        ServerErrorCategory.TIMEOUT,
                        ServerErrorCategory.SERVER_UNAVAILABLE -> MSG_OFFLINE_ERROR
                        else -> "دریافت شناسه امن خرید از سرور انجام نشد. لطفاً دوباره تلاش کنید."
                    }
                    return WalletPurchaseUiState.Error(msg).also { _purchaseState.value = it }
                }
            }
            if (!challenge.startsWith("bsz_ch_")) {
                return WalletPurchaseUiState.Error("شناسه امن خرید دریافت‌شده معتبر نیست.")
                    .also { _purchaseState.value = it }
            }

            // Strictly use `inapp` purchase flow for ALL 5 SKUs including BUY_MONTH (no auto-renewal subs).
            val launchRes = billingGateway.launchPurchase(activity, product.sku, challenge)

            val record = when (launchRes) {
                is BillingOperationResult.Success -> launchRes.data
                is BillingOperationResult.Failure -> {
                    val state = when (launchRes.reason) {
                        BillingFailureReason.CANCELLED -> WalletPurchaseUiState.Cancelled
                        BillingFailureReason.PRODUCT_UNAVAILABLE ->
                            WalletPurchaseUiState.Error("این محصول در مایکت در دسترس نیست.")
                        BillingFailureReason.ALREADY_OWNED ->
                            WalletPurchaseUiState.Error("یک خرید قبلی این محصول هنوز مصرف نشده است. از دکمه «بررسی خریدهای معلق / بازیابی» استفاده کنید.")
                        else -> WalletPurchaseUiState.Error("تراکنش مایکت تکمیل نشد.")
                    }
                    _purchaseState.value = state
                    return state
                }
            }

            if (record.itemType.isNotBlank() && !record.itemType.equals(MYKET_ITEM_TYPE_INAPP, ignoreCase = true)) {
                return WalletPurchaseUiState.Error("نوع محصول دریافتی معتبر نیست. فقط خرید درون‌برنامه‌ای مجاز است.")
                    .also { _purchaseState.value = it }
            }

            val pendingItem = PendingWalletPurchase(
                sku = record.sku.ifBlank { product.sku },
                itemType = MYKET_ITEM_TYPE_INAPP,
                orderId = record.orderId,
                packageName = record.packageName,
                purchaseTimeMillis = record.purchaseTimeMillis,
                originalJson = record.originalJson,
                signature = record.signature,
                token = record.token,
                challenge = challenge,
                createdAtEpochMillis = nowMillis()
            )
            addPendingPurchase(pendingItem)

            return verifyAndConsumePendingPurchase(session.authToken, pendingItem)
        } finally {
            purchaseInFlight.unlock()
        }
    }

    suspend fun retryPendingPurchases(): WalletPurchaseUiState {
        if (!isOnline()) {
            return WalletPurchaseUiState.Error(MSG_OFFLINE_ERROR).also { _purchaseState.value = it }
        }
        val session = sessionStore.readSession()
            ?: return WalletPurchaseUiState.Error("نشست حساب کاربری فعال نیست.").also { _purchaseState.value = it }
        return retryPendingPurchasesLocked(session.authToken)
    }

    private suspend fun retryPendingPurchasesLocked(authToken: String): WalletPurchaseUiState {
        val current = sessionStore.readPendingPurchases()
        if (current.isEmpty()) {
            _pendingPurchases.value = emptyList()
            return WalletPurchaseUiState.Idle
        }
        var lastState: WalletPurchaseUiState = WalletPurchaseUiState.Idle
        for (item in current) {
            lastState = verifyAndConsumePendingPurchase(authToken, item)
            if (lastState is WalletPurchaseUiState.PendingRetry) break
        }
        return lastState
    }

    private suspend fun verifyAndConsumePendingPurchase(
        authToken: String,
        pendingItem: PendingWalletPurchase,
        allowRecovery: Boolean = true
    ): WalletPurchaseUiState {
        if (pendingItem.itemType.isNotBlank() && !pendingItem.itemType.equals(MYKET_ITEM_TYPE_INAPP, ignoreCase = true)) {
            removePendingPurchase(pendingItem)
            return WalletPurchaseUiState.Error("نوع محصول نامعتبر است (فقط inapp مجاز است).")
                .also { _purchaseState.value = it }
        }

        _purchaseState.value = WalletPurchaseUiState.Verifying(pendingItem.sku)
        val record = pendingItem.toBillingPurchaseRecord().copy(itemType = MYKET_ITEM_TYPE_INAPP)
        val activeChallenge = pendingItem.recoveryChallenge?.takeIf { it.startsWith("bsz_ch_") }
            ?: pendingItem.challenge

        return when (val verifyRes = backendApi.verifyPurchase(authToken, record, activeChallenge)) {
            is ServerApiResult.Success -> {
                val data = verifyRes.data
                _account.value = data.account
                sessionStore.saveLastKnownAccount(data.account)

                // CRITICAL: ONLY consume in Myket AFTER server verification succeeded and wallet is durably credited!
                if (data.safeToConsume) {
                    val consumeRes = billingGateway.consumePurchase(record)
                    if (consumeRes is BillingOperationResult.Failure) {
                        // Keep record so next retry finishes consumption safely (server is idempotent).
                        val msg = if (pendingItem.sku == BarnamehSazProduct.MONTHLY_SUBSCRIPTION.sku) {
                            "اشتراک فعال شد اما نهایی‌سازی در مایکت نیازمند تلاش مجدد است."
                        } else {
                            "سکه به کیف پول اضافه شد اما نهایی‌سازی در مایکت نیازمند تلاش مجدد است."
                        }
                        return WalletPurchaseUiState.PendingRetry(msg).also { _purchaseState.value = it }
                    }
                }

                removePendingPurchase(pendingItem)
                val successMsg = if (pendingItem.sku == BarnamehSazProduct.MONTHLY_SUBSCRIPTION.sku) {
                    "اشتراک ماهانه ساخت نامحدود با موفقیت فعال شد."
                } else {
                    val granted = if (data.coinsGranted > 0) data.coinsGranted else (BarnamehSazProduct.fromSku(pendingItem.sku)?.coinAmount ?: 0)
                    "$granted سکه با موفقیت به کیف پول شما اضافه شد."
                }
                WalletPurchaseUiState.Success(successMsg).also { _purchaseState.value = it }
            }
            is ServerApiResult.Failure -> {
                val state = when {
                    verifyRes.errorCode == "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT" -> {
                        removePendingPurchase(pendingItem)
                        WalletPurchaseUiState.Error("این خرید قبلاً برای حساب دیگری ثبت شده است.")
                    }
                    verifyRes.errorCode == "INVALID_ITEM_TYPE" -> {
                        removePendingPurchase(pendingItem)
                        WalletPurchaseUiState.Error("نوع محصول خریداری‌شده با سیاست سرور همخوانی ندارد.")
                    }
                    verifyRes.category == ServerErrorCategory.CHALLENGE_INVALID -> {
                        if (allowRecovery && (verifyRes.errorCode == "CHALLENGE_EXPIRED" || verifyRes.errorCode == "INVALID_CHALLENGE")) {
                            return recoverExpiredPendingPurchase(authToken, pendingItem, record)
                        }
                        // NEVER discard an unverified paid purchase on challenge expiry or mismatch;
                        // do NOT consume in Myket so the user never loses a paid receipt.
                        WalletPurchaseUiState.PendingRetry(
                            "شناسه امن خرید منقضی یا نیازمند بازیابی است. خرید در مایکت حفظ شده و مصرف نشده است."
                        )
                    }
                    verifyRes.category == ServerErrorCategory.INVALID_SIGNATURE ||
                        verifyRes.category == ServerErrorCategory.ENTITLEMENT_REVOKED -> {
                        removePendingPurchase(pendingItem)
                        WalletPurchaseUiState.Error("امضای خرید توسط سرور تأیید نشد.")
                    }
                    else -> {
                        // Keep encrypted pending purchase intact for safe retry without charging again!
                        WalletPurchaseUiState.PendingRetry(
                            "پرداخت در مایکت ثبت شده است اما تأیید سرور موقتاً انجام نشد. بدون پرداخت مجدد می‌توانید دوباره بررسی کنید."
                        )
                    }
                }
                _purchaseState.value = state
                state
            }
        }
    }

    /**
     * Phase 10.2.1 secure recovery for a genuinely paid Myket purchase whose original server-issued
     * `developerPayload` challenge expired while offline.
     *
     * Never discards the pending purchase on transient errors or unverifiable ownership, and never
     * calls `consumePurchase` before durable server credit.
     */
    private suspend fun recoverExpiredPendingPurchase(
        authToken: String,
        pendingItem: PendingWalletPurchase,
        record: BillingPurchaseRecord
    ): WalletPurchaseUiState {
        return when (val recRes = backendApi.requestRecoveryChallenge(authToken, record)) {
            is ServerApiResult.Success -> {
                val data = recRes.data
                if (data.alreadyProcessed && data.safeToConsume) {
                    val consumeRes = billingGateway.consumePurchase(record)
                    if (consumeRes is BillingOperationResult.Failure) {
                        return WalletPurchaseUiState.PendingRetry(
                            "خرید قبلاً در سرور ثبت شده است اما نهایی‌سازی در مایکت نیازمند تلاش مجدد است."
                        ).also { _purchaseState.value = it }
                    }
                    removePendingPurchase(pendingItem)
                    refreshWallet()
                    return WalletPurchaseUiState.Success("خرید قبلی شما با موفقیت تأیید و نهایی شد.")
                        .also { _purchaseState.value = it }
                }

                val freshChallenge = data.challenge?.trim().orEmpty()
                if (!freshChallenge.startsWith("bsz_ch_")) {
                    return WalletPurchaseUiState.PendingRetry(
                        "بازیابی شناسه امن خرید هنوز کامل نشده است. خرید شما محفوظ مانده و مصرف نشده است."
                    ).also { _purchaseState.value = it }
                }

                val updatedItem = pendingItem.copy(recoveryChallenge = freshChallenge)
                addPendingPurchase(updatedItem)
                verifyAndConsumePendingPurchase(authToken, updatedItem, allowRecovery = false)
            }
            is ServerApiResult.Failure -> {
                val state = when {
                    recRes.errorCode == "PURCHASE_ALREADY_OWNED_BY_OTHER_ACCOUNT" -> {
                        removePendingPurchase(pendingItem)
                        WalletPurchaseUiState.Error("این خرید قبلاً برای حساب دیگری ثبت شده است.")
                    }
                    recRes.errorCode == "INVALID_ITEM_TYPE" -> {
                        removePendingPurchase(pendingItem)
                        WalletPurchaseUiState.Error("نوع محصول خریداری‌شده با سیاست سرور همخوانی ندارد.")
                    }
                    recRes.category == ServerErrorCategory.INVALID_SIGNATURE ||
                        recRes.category == ServerErrorCategory.ENTITLEMENT_REVOKED -> {
                        removePendingPurchase(pendingItem)
                        WalletPurchaseUiState.Error("امضای خرید توسط سرور تأیید نشد.")
                    }
                    recRes.errorCode == "RECOVERY_OWNERSHIP_UNVERIFIABLE" -> {
                        // Do NOT bypass ownership checks and do NOT discard or consume the paid purchase.
                        WalletPurchaseUiState.PendingRetry(
                            "مالکیت این خرید معلق به‌صورت خودکار قابل اثبات نیست. خرید شما محفوظ مانده و مصرف نشده است؛ با پشتیبانی تماس بگیرید."
                        )
                    }
                    recRes.errorCode == "INVALID_CHALLENGE" -> {
                        // Keep encrypted record intact (e.g., user may need to recover the owning account).
                        WalletPurchaseUiState.PendingRetry(
                            "این خرید با حساب فعلی مطابقت ندارد یا شناسه امن آن قبلاً استفاده شده است. خرید در مایکت حفظ شده است."
                        )
                    }
                    else -> {
                        // Network error / timeout / Myket API unavailable -> keep pending purchase intact!
                        WalletPurchaseUiState.PendingRetry(
                            "پرداخت در مایکت ثبت شده است اما بازیابی تأیید سرور موقتاً انجام نشد. بدون پرداخت مجدد دوباره تلاش کنید."
                        )
                    }
                }
                _purchaseState.value = state
                state
            }
        }
    }

    /**
     * Checks Myket owned `inapp` purchases for any unconsumed wallet items (including BUY_MONTH),
     * verifies them via the server with their bound challenge, and refreshes authoritative wallet state.
     */
    suspend fun restorePurchasesFromStoreAndServer(): WalletPurchaseUiState {
        if (!isOnline()) {
            return WalletPurchaseUiState.Error(MSG_OFFLINE_ERROR).also { _purchaseState.value = it }
        }
        val session = sessionStore.readSession()
            ?: return WalletPurchaseUiState.Error("نشست حساب کاربری فعال نیست.").also { _purchaseState.value = it }

        _purchaseState.value = WalletPurchaseUiState.Verifying("RESTORE")

        // First retry any encrypted pending purchases (which retain their server-issued challenge).
        if (sessionStore.readPendingPurchases().isNotEmpty()) {
            val pendingRes = retryPendingPurchasesLocked(session.authToken)
            if (pendingRes is WalletPurchaseUiState.Success) {
                return pendingRes
            }
        }

        // Query Myket store for owned unconsumed `inapp` wallet items only (no `subs`).
        val conn = billingGateway.connect()
        if (conn is BillingOperationResult.Success) {
            val owned = billingGateway.queryOwnedPurchases(
                inappSkus = BarnamehSazProduct.allSkus,
                subsSkus = emptyList()
            )
            if (owned is BillingOperationResult.Success) {
                for (record in owned.data) {
                    if (BarnamehSazProduct.fromSku(record.sku) == null) continue
                    if (record.itemType.isNotBlank() && !record.itemType.equals(MYKET_ITEM_TYPE_INAPP, ignoreCase = true)) {
                        return WalletPurchaseUiState.Error("نوع محصول خریداری‌شده معتبر نیست (فقط inapp مجاز است).")
                            .also { _purchaseState.value = it }
                    }
                    val existingPending = sessionStore.readPendingPurchases()
                        .firstOrNull { it.token.isNotBlank() && it.token == record.token }
                    val boundChallenge = existingPending?.challenge
                        ?: record.developerPayload.takeIf { it.startsWith("bsz_ch_") }
                    val p = PendingWalletPurchase(
                        sku = record.sku,
                        itemType = MYKET_ITEM_TYPE_INAPP,
                        orderId = record.orderId,
                        packageName = record.packageName,
                        purchaseTimeMillis = record.purchaseTimeMillis,
                        originalJson = record.originalJson,
                        signature = record.signature,
                        token = record.token,
                        challenge = boundChallenge,
                        createdAtEpochMillis = existingPending?.createdAtEpochMillis ?: nowMillis()
                    )
                    addPendingPurchase(p)
                    val res = verifyAndConsumePendingPurchase(session.authToken, p)
                    if (res is WalletPurchaseUiState.Error || res is WalletPurchaseUiState.PendingRetry) {
                        return res
                    }
                }
            }
        }

        // Refresh authoritative wallet & subscription from server.
        return when (val restoreRes = backendApi.restorePurchase(session.authToken, null, null)) {
            is ServerApiResult.Success -> {
                _account.value = restoreRes.data
                sessionStore.saveLastKnownAccount(restoreRes.data)
                WalletPurchaseUiState.Success("وضعیت کیف پول و اشتراک با موفقیت به‌روزرسانی شد.")
                    .also { _purchaseState.value = it }
            }
            is ServerApiResult.Failure -> {
                WalletPurchaseUiState.Error(MSG_OFFLINE_ERROR).also { _purchaseState.value = it }
            }
        }
    }

    /**
     * Step 1 of APK build:
     * - ALWAYS requires live internet connectivity (NEVER trusts cached balances).
     * - Flushes any pending durable finalizations first; NEVER creates a new reservation
     *   while an existing reservation is still awaiting finalization.
     * - Verifies the Worker's ECDSA P-256 `build_authorization` envelope when trusted public keys
     *   are configured (fail-closed: cancels reservation and aborts build if invalid).
     */
    suspend fun reserveBuildAuthorization(
        idempotencyKey: String = "bld_${UUID.randomUUID().toString().replace("-", "")}"
    ): BuildAuthorizationOutcome {
        if (!isOnline()) return BuildAuthorizationOutcome.Offline(MSG_BUILD_OFFLINE_ERROR)
        if (!backendApi.isConfigured) {
            return BuildAuthorizationOutcome.Error(
                "آدرس سرور کیف پول تنظیم نشده است. لطفاً مقدار VIP_BACKEND_URL را تنظیم کنید."
            )
        }
        val session = sessionStore.readSession()
            ?: return BuildAuthorizationOutcome.Error(
                "برای دریافت مجوز ساخت APK، ابتدا در حالت آنلاین حساب کاربری خود را ایجاد یا بازیابی کنید."
            )

        val pendingBefore = sessionStore.readPendingBuildFinalizations()
        if (pendingBefore.isNotEmpty()) {
            flushPendingBuildFinalizationsLocked(session.authToken)
            val stillPending = sessionStore.readPendingBuildFinalizations()
            if (stillPending.isNotEmpty()) {
                return BuildAuthorizationOutcome.Error(
                    "نتیجه ساخت قبلی هنوز با سرور نهایی نشده است. پس از برقراری ارتباط پایدار دوباره تلاش کنید."
                )
            }
        }

        return when (val res = backendApi.reserveBuild(session.authToken, idempotencyKey)) {
            is ServerApiResult.Success -> {
                val r = res.data
                val verifier = buildAuthorizationVerifier
                if (verifier != null && verifier.isConfigured) {
                    val verifyResult = verifier.verify(
                        envelope = r.buildAuthorization,
                        expectedReservationId = r.reservationId,
                        expectedUserId = session.userId,
                        expectedAuthorizationType = r.authorizationType,
                        expectedCostCoins = r.costCoins
                    )
                    if (verifyResult is BuildAuthorizationVerificationResult.Invalid) {
                        // Fail closed: immediately queue cancellation so any reserved coin is refunded.
                        cancelBuildAuthorization(
                            reservationId = r.reservationId,
                            expiresAtIso = r.expiresAt
                        )
                        return BuildAuthorizationOutcome.Error(
                            "امضای مجوز ساخت APK توسط سرور معتبر نیست."
                        )
                    }
                }
                _account.value = _account.value.copy(
                    coinBalance = r.coinBalance,
                    reservedBalance = r.reservedBalance,
                    isBalanceCachedOffline = false
                )
                _isBalanceCachedOffline.value = false
                sessionStore.saveLastKnownAccount(_account.value)
                BuildAuthorizationOutcome.Authorized(r)
            }
            is ServerApiResult.Failure -> when {
                res.httpStatus == 402 || res.errorCode == "INSUFFICIENT_COINS" -> {
                    _account.value = _account.value.copy(
                        coinBalance = 0,
                        isBalanceCachedOffline = false
                    )
                    _isBalanceCachedOffline.value = false
                    BuildAuthorizationOutcome.InsufficientCoins(0)
                }
                res.category == ServerErrorCategory.NO_INTERNET ||
                    res.category == ServerErrorCategory.TIMEOUT ||
                    res.category == ServerErrorCategory.SERVER_UNAVAILABLE ->
                    BuildAuthorizationOutcome.Offline(MSG_BUILD_OFFLINE_ERROR)
                else -> BuildAuthorizationOutcome.Error("امکان دریافت مجوز ساخت از سرور وجود ندارد.")
            }
        }
    }

    /**
     * Step 2a (build succeeded): durably enqueue COMPLETE (deterministic idempotency key)
     * BEFORE attempting the server request so process death or outage can never lose finalization.
     * NEVER switches a successful build to CANCEL.
     */
    suspend fun completeBuildAuthorization(
        reservationId: String,
        projectId: Long = 0L,
        apkOutputPath: String? = null,
        expiresAtIso: String = ""
    ): Boolean {
        enqueueBuildFinalization(
            PendingBuildFinalization(
                reservationId = reservationId,
                idempotencyKey = "cmp_$reservationId",
                outcome = BuildFinalizationOutcome.COMPLETE,
                projectId = projectId,
                apkOutputPath = apkOutputPath,
                expiresAtIso = expiresAtIso,
                createdAtEpochMillis = nowMillis()
            )
        )
        val session = sessionStore.readSession() ?: return false
        flushPendingBuildFinalizationsLocked(session.authToken)
        return sessionStore.readPendingBuildFinalizations().none { it.reservationId == reservationId }
    }

    /**
     * Step 2b (build failed/cancelled): durably enqueue CANCEL (deterministic idempotency key)
     * BEFORE attempting the server request so refunds retry safely across process death/restart.
     */
    suspend fun cancelBuildAuthorization(
        reservationId: String,
        projectId: Long = 0L,
        expiresAtIso: String = ""
    ): Boolean {
        enqueueBuildFinalization(
            PendingBuildFinalization(
                reservationId = reservationId,
                idempotencyKey = "cxl_$reservationId",
                outcome = BuildFinalizationOutcome.CANCEL,
                projectId = projectId,
                apkOutputPath = null,
                expiresAtIso = expiresAtIso,
                createdAtEpochMillis = nowMillis()
            )
        )
        val session = sessionStore.readSession() ?: return false
        flushPendingBuildFinalizationsLocked(session.authToken)
        return sessionStore.readPendingBuildFinalizations().none { it.reservationId == reservationId }
    }

    suspend fun flushPendingBuildFinalizations(): Boolean {
        val session = sessionStore.readSession() ?: return false
        if (!isOnline()) return false
        flushPendingBuildFinalizationsLocked(session.authToken)
        return sessionStore.readPendingBuildFinalizations().isEmpty()
    }

    private suspend fun enqueueBuildFinalization(entry: PendingBuildFinalization) = finalizationMutex.withLock {
        val current = sessionStore.readPendingBuildFinalizations()
        val existing = current.firstOrNull { it.reservationId == entry.reservationId }
        if (existing != null) {
            // Never overwrite a recorded outcome (e.g., COMPLETE must never turn into CANCEL).
            _pendingBuildFinalizations.value = current
            return@withLock
        }
        val updated = current + entry
        sessionStore.savePendingBuildFinalizations(updated)
        _pendingBuildFinalizations.value = updated
    }

    private suspend fun flushPendingBuildFinalizationsLocked(authToken: String) = finalizationMutex.withLock {
        val current = sessionStore.readPendingBuildFinalizations()
        if (current.isEmpty()) {
            _pendingBuildFinalizations.value = emptyList()
            return@withLock
        }

        val remaining = mutableListOf<PendingBuildFinalization>()
        var shouldRefreshWallet = false

        for (item in current) {
            val res = when (item.outcome) {
                BuildFinalizationOutcome.COMPLETE ->
                    backendApi.completeBuild(authToken, item.reservationId, item.idempotencyKey)
                BuildFinalizationOutcome.CANCEL ->
                    backendApi.cancelBuild(authToken, item.reservationId, item.idempotencyKey)
            }
            when (res) {
                is ServerApiResult.Success -> {
                    _account.value = _account.value.copy(
                        coinBalance = res.data.coinBalance,
                        reservedBalance = res.data.reservedBalance
                    )
                    sessionStore.saveLastKnownAccount(_account.value)
                }
                is ServerApiResult.Failure -> {
                    val isExpiredOnComplete =
                        item.outcome == BuildFinalizationOutcome.COMPLETE &&
                            res.httpStatus == 409 &&
                            res.errorCode == "RESERVATION_EXPIRED"
                    val isTerminalState =
                        res.httpStatus == 404 ||
                            res.errorCode == "RESERVATION_NOT_FOUND" ||
                            res.errorCode == "RESERVATION_STATE_CONFLICT"

                    when {
                        isExpiredOnComplete -> {
                            // Server already refunded held coin after 15-min TTL.
                            // Local APK file is NEVER deleted; notify clearly and clear queue item.
                            shouldRefreshWallet = true
                            _buildFinalizationNotice.value =
                                "مهلت ۱۵ دقیقه‌ای رزرو ساخت به پایان رسیده و سکه رزروشده به کیف پول بازگردانده شد. فایل APK ساخته‌شده حفظ شده است."
                        }
                        isTerminalState -> {
                            shouldRefreshWallet = true
                        }
                        else -> {
                            // Transient network/timeout/5xx error: keep in durable queue for retry.
                            remaining.add(
                                item.copy(
                                    attemptCount = item.attemptCount + 1,
                                    lastErrorCode = res.errorCode ?: res.category.name
                                )
                            )
                        }
                    }
                }
            }
        }

        sessionStore.savePendingBuildFinalizations(remaining)
        _pendingBuildFinalizations.value = remaining
        if (shouldRefreshWallet) {
            when (val wRes = backendApi.getWallet(authToken)) {
                is ServerApiResult.Success -> {
                    _account.value = wRes.data
                    sessionStore.saveLastKnownAccount(wRes.data)
                }
                is ServerApiResult.Failure -> Unit
            }
        }
    }

    fun clearBuildFinalizationNotice() {
        _buildFinalizationNotice.value = null
    }

    fun clearPurchaseFeedback() {
        _purchaseState.value = WalletPurchaseUiState.Idle
    }

    private suspend fun addPendingPurchase(item: PendingWalletPurchase) {
        val current = sessionStore.readPendingPurchases().filterNot {
            it.token.isNotBlank() && it.token == item.token
        }
        val updated = current + item
        sessionStore.savePendingPurchases(updated)
        _pendingPurchases.value = updated
    }

    private suspend fun removePendingPurchase(item: PendingWalletPurchase) {
        val updated = sessionStore.readPendingPurchases().filterNot {
            (item.token.isNotBlank() && it.token == item.token) ||
                (it.originalJson == item.originalJson && it.signature == item.signature)
        }
        sessionStore.savePendingPurchases(updated)
        _pendingPurchases.value = updated
    }
}
