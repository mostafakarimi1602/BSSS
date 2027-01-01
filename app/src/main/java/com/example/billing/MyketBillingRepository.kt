package com.example.billing

import android.app.Activity
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID

/**
 * Coordinates the single shared Myket billing connection, local RSA + optional server-side
 * Cloudflare Worker verification, non-consumable VIP activation, restoration, and encrypted
 * offline entitlement caching.
 *
 * `BUY_VIP` is NEVER consumed.
 */
class MyketBillingRepository(
    val config: BillingConfiguration,
    private val gateway: BillingGateway,
    private val verifier: MyketPurchaseVerifier,
    val entitlementRepository: EntitlementRepository,
    private val backendRepository: VipBackendRepository? = null,
    private val requireServerVerification: Boolean = false
) {
    private val operationMutex = Mutex()
    private val fingerprintMutex = Mutex()
    private val processedFingerprints = HashSet<String>()

    val isServerVerificationConfigured: Boolean
        get() = !requireServerVerification || backendRepository?.isConfigured == true

    val isFullyConfigured: Boolean
        get() = config.isConfigured && isServerVerificationConfigured

    val connectionState: StateFlow<BillingConnectionState> = gateway.connectionState
    val entitlement: StateFlow<BarnamehSazEntitlement> = entitlementRepository.entitlement

    private val _productDetails = MutableStateFlow<BillingProductDetails?>(null)
    val productDetails: StateFlow<BillingProductDetails?> = _productDetails.asStateFlow()

    private val _purchaseState = MutableStateFlow<PurchaseState>(
        if (isFullyConfigured) PurchaseState.Idle else PurchaseState.NotConfigured
    )
    val purchaseState: StateFlow<PurchaseState> = _purchaseState.asStateFlow()

    suspend fun initializeOfflineState() {
        entitlementRepository.loadCachedEntitlement()
        if (!isFullyConfigured) {
            _purchaseState.value = PurchaseState.NotConfigured
        } else if (entitlementRepository.entitlement.value.hasPendingVerification &&
            !entitlementRepository.entitlement.value.isVipActive
        ) {
            _purchaseState.value = PurchaseState.PendingVerification(MSG_PENDING_VERIFICATION)
        }
    }

    /**
     * Non-blocking background refresh when internet/Myket may be available.
     * Never revokes cached verified VIP on temporary connection failures or server outages.
     */
    suspend fun refreshSilently() {
        entitlementRepository.ensureLoaded()
        if (!isFullyConfigured) {
            _purchaseState.value = PurchaseState.NotConfigured
            return
        }
        if (backendRepository != null && !backendRepository.isOnline()) {
            return
        }
        if (!operationMutex.tryLock()) return
        try {
            val currentEnvelope = entitlementRepository.getCurrentSignedEnvelope()
            if (backendRepository != null && backendRepository.isConfigured && currentEnvelope != null) {
                when (val statusRes = backendRepository.checkEntitlementOnline(currentEnvelope)) {
                    is ServerApiResult.Success -> {
                        if (statusRes.data.active && statusRes.data.envelope != null) {
                            // Keep offline-verified VIP active; server confirmed it.
                        }
                    }
                    is ServerApiResult.Failure -> {
                        // Never revoke offline VIP on outage, timeout, 5xx, or rate limiting.
                    }
                }
            }

            val connectResult = gateway.connect()
            if (connectResult is BillingOperationResult.Failure) {
                entitlementRepository.markTemporarilyUnavailable()
                return
            }

            // Refresh real store price when reachable.
            when (val skuRes = gateway.queryProductDetails(BARNAMEHSAZ_VIP_SKU)) {
                is BillingOperationResult.Success -> _productDetails.value = skuRes.data
                is BillingOperationResult.Failure -> Unit
            }

            // Authoritative inventory check.
            when (val invRes = gateway.queryOwnedPurchase(BARNAMEHSAZ_VIP_SKU)) {
                is BillingOperationResult.Success -> {
                    val owned = invRes.data
                    if (owned == null) {
                        entitlementRepository.confirmNotOwnedByStore()
                    } else {
                        val state = restoreRecordWithVerification(owned)
                        if (state is PurchaseState.Verified) {
                            _purchaseState.value = state
                        } else if (!entitlement.value.isVipActive) {
                            _purchaseState.value = state
                        }
                    }
                }
                is BillingOperationResult.Failure -> {
                    entitlementRepository.markTemporarilyUnavailable()
                }
            }
        } finally {
            operationMutex.unlock()
        }
    }

    suspend fun loadProductDetails(): BillingOperationResult<BillingProductDetails?> {
        entitlementRepository.ensureLoaded()
        if (!isFullyConfigured) {
            _purchaseState.value = PurchaseState.NotConfigured
            return BillingOperationResult.Failure(BillingFailureReason.NOT_CONFIGURED)
        }
        return operationMutex.withLock {
            _purchaseState.value = PurchaseState.Connecting
            val conn = gateway.connect()
            if (conn is BillingOperationResult.Failure) {
                entitlementRepository.markTemporarilyUnavailable()
                _purchaseState.value = PurchaseState.TemporarilyUnavailable(MSG_CONNECTION_FAILED)
                return@withLock conn
            }
            _purchaseState.value = PurchaseState.Checking
            val skuRes = gateway.queryProductDetails(BARNAMEHSAZ_VIP_SKU)
            when (skuRes) {
                is BillingOperationResult.Success -> {
                    _productDetails.value = skuRes.data
                    _purchaseState.value = if (skuRes.data == null) {
                        PurchaseState.ProductUnavailable
                    } else {
                        PurchaseState.Idle
                    }
                }
                is BillingOperationResult.Failure -> {
                    entitlementRepository.markTemporarilyUnavailable()
                    _purchaseState.value = PurchaseState.TemporarilyUnavailable(MSG_CHECK_UNAVAILABLE)
                }
            }
            skuRes
        }
    }

    /**
     * Executes the complete official Myket purchase flow for non-consumable `BUY_VIP`.
     * When server verification is enabled, requires online verification against the Cloudflare
     * Worker before activating VIP, and preserves an encrypted pending record on transient outage.
     */
    suspend fun purchaseVip(activity: Activity): PurchaseState {
        entitlementRepository.ensureLoaded()
        if (!isFullyConfigured) {
            val state = PurchaseState.NotConfigured
            _purchaseState.value = state
            return state
        }
        if (config.productId != BARNAMEHSAZ_VIP_SKU) {
            val state = PurchaseState.Error(MSG_PRODUCT_INVALID)
            _purchaseState.value = state
            return state
        }
        if (backendRepository != null && requireServerVerification && !backendRepository.isOnline()) {
            val state = PurchaseState.TemporarilyUnavailable(MSG_NO_INTERNET)
            _purchaseState.value = state
            return state
        }
        if (!operationMutex.tryLock()) {
            return _purchaseState.value
        }

        return try {
            _purchaseState.value = PurchaseState.Connecting
            val conn = gateway.connect()
            if (conn is BillingOperationResult.Failure) {
                entitlementRepository.markTemporarilyUnavailable()
                val state = PurchaseState.TemporarilyUnavailable(MSG_CONNECTION_FAILED)
                _purchaseState.value = state
                return state
            }

            // Ensure SKU exists and is available before opening store checkout.
            _purchaseState.value = PurchaseState.Checking
            val skuRes = gateway.queryProductDetails(BARNAMEHSAZ_VIP_SKU)
            if (skuRes is BillingOperationResult.Failure) {
                entitlementRepository.markTemporarilyUnavailable()
                val state = PurchaseState.TemporarilyUnavailable(MSG_CHECK_UNAVAILABLE)
                _purchaseState.value = state
                return state
            }
            val details = (skuRes as BillingOperationResult.Success).data
            _productDetails.value = details
            if (details == null || details.sku != BARNAMEHSAZ_VIP_SKU) {
                val state = PurchaseState.ProductUnavailable
                _purchaseState.value = state
                return state
            }

            // Check if already owned before initiating a duplicate charge.
            val existingRes = gateway.queryOwnedPurchase(BARNAMEHSAZ_VIP_SKU)
            if (existingRes is BillingOperationResult.Success && existingRes.data != null) {
                val restoredState = restoreRecordWithVerification(existingRes.data)
                _purchaseState.value = restoredState
                return restoredState
            }

            // Request a fresh server-side anti-replay challenge if backend is available.
            val serverChallenge = backendRepository?.fetchChallengeIfAvailable()
            val payloadNonce = serverChallenge ?: "bsz_${UUID.randomUUID()}"

            _purchaseState.value = PurchaseState.Purchasing
            val purchaseRes = gateway.launchPurchase(activity, BARNAMEHSAZ_VIP_SKU, payloadNonce)

            when (purchaseRes) {
                is BillingOperationResult.Failure -> {
                    val state = when (purchaseRes.reason) {
                        BillingFailureReason.CANCELLED -> PurchaseState.Cancelled
                        BillingFailureReason.PRODUCT_UNAVAILABLE -> PurchaseState.ProductUnavailable
                        BillingFailureReason.ALREADY_OWNED -> restoreInternalAfterAlreadyOwned()
                        BillingFailureReason.CONNECTION_FAILED,
                        BillingFailureReason.NETWORK_OR_TIMEOUT -> {
                            entitlementRepository.markTemporarilyUnavailable()
                            PurchaseState.TemporarilyUnavailable(MSG_CONNECTION_FAILED)
                        }
                        BillingFailureReason.INVALID_SIGNATURE -> PurchaseState.Error(MSG_VERIFY_FAILED)
                        else -> PurchaseState.Error(MSG_PURCHASE_FAILED)
                    }
                    _purchaseState.value = state
                    state
                }
                is BillingOperationResult.Success -> {
                    val record = purchaseRes.data
                    val fp = verifier.fingerprint(record)
                    val isNewCallback = fingerprintMutex.withLock {
                        processedFingerprints.add(fp)
                    }
                    if (!isNewCallback) {
                        return _purchaseState.value
                    }

                    _purchaseState.value = PurchaseState.Checking
                    val state = verifyNewPurchaseRecord(
                        record = record,
                        expectedPayload = payloadNonce,
                        challenge = serverChallenge
                    )
                    _purchaseState.value = state
                    state
                }
            }
        } finally {
            operationMutex.unlock()
        }
    }

    /**
     * Retries server verification for a previously completed Myket payment that could not
     * reach the Cloudflare Worker due to a temporary network or server outage.
     */
    suspend fun retryPendingVerification(): PurchaseState {
        entitlementRepository.ensureLoaded()
        if (!isFullyConfigured) {
            val state = PurchaseState.NotConfigured
            _purchaseState.value = state
            return state
        }
        val backend = backendRepository ?: run {
            val state = PurchaseState.NotConfigured
            _purchaseState.value = state
            return state
        }
        if (!operationMutex.tryLock()) {
            return _purchaseState.value
        }

        return try {
            val pending = entitlementRepository.loadPendingVerification()
            if (pending == null) {
                val state = if (entitlementRepository.entitlement.value.isVipActive) {
                    PurchaseState.Verified(entitlementRepository.entitlement.value.verifiedOrderIdRedacted)
                } else {
                    PurchaseState.NotFound
                }
                _purchaseState.value = state
                return state
            }

            if (!backend.isOnline()) {
                val state = PurchaseState.PendingVerification(MSG_NO_INTERNET)
                _purchaseState.value = state
                return state
            }

            _purchaseState.value = PurchaseState.Checking
            val record = rebuildPurchaseRecord(pending)
            val verifiedRes = verifier.verify(record, expectedPayload = null)
            if (verifiedRes !is BillingOperationResult.Success) {
                entitlementRepository.clearPendingVerification()
                val state = PurchaseState.Error(MSG_VERIFY_FAILED)
                _purchaseState.value = state
                return state
            }

            var serverRes = backend.verifyPurchaseOnServer(record, pending.challenge)
            if (serverRes is ServerApiResult.Failure &&
                serverRes.category == ServerErrorCategory.CHALLENGE_INVALID
            ) {
                // Single-use challenge may have expired during a long outage; fall back to restore endpoint.
                serverRes = backend.restorePurchaseOnServer(record)
            }

            val state = when (serverRes) {
                is ServerApiResult.Success -> {
                    entitlementRepository.activateServerVerifiedVip(verifiedRes.data, serverRes.data.envelope)
                    if (entitlementRepository.entitlement.value.isVipActive) {
                        PurchaseState.Verified(redactIdentifier(verifiedRes.data.orderId))
                    } else {
                        PurchaseState.Error(MSG_VERIFY_FAILED)
                    }
                }
                is ServerApiResult.Failure -> {
                    if (isTransientServerError(serverRes.category)) {
                        PurchaseState.PendingVerification(MSG_PENDING_VERIFICATION)
                    } else {
                        entitlementRepository.clearPendingVerification()
                        PurchaseState.Error(VipBackendRepository.toUserFacingMessage(serverRes.category))
                    }
                }
            }
            _purchaseState.value = state
            state
        } finally {
            operationMutex.unlock()
        }
    }

    /**
     * Explicit user-triggered "بازیابی خرید" flow.
     * Queries official Myket inventory, verifies owned `BUY_VIP` locally and via server when enabled,
     * and updates the encrypted offline cache without revoking an existing valid VIP on outages.
     */
    suspend fun restoreVip(): PurchaseState {
        entitlementRepository.ensureLoaded()
        if (!isFullyConfigured) {
            val state = PurchaseState.NotConfigured
            _purchaseState.value = state
            return state
        }
        if (backendRepository != null && requireServerVerification && !backendRepository.isOnline()) {
            entitlementRepository.markTemporarilyUnavailable()
            val state = PurchaseState.TemporarilyUnavailable(MSG_NO_INTERNET)
            _purchaseState.value = state
            return state
        }
        if (!operationMutex.tryLock()) {
            return _purchaseState.value
        }

        return try {
            _purchaseState.value = PurchaseState.Connecting
            val conn = gateway.connect()
            if (conn is BillingOperationResult.Failure) {
                entitlementRepository.markTemporarilyUnavailable()
                val state = PurchaseState.TemporarilyUnavailable(MSG_CONNECTION_FAILED)
                _purchaseState.value = state
                return state
            }

            _purchaseState.value = PurchaseState.Checking
            entitlementRepository.markChecking()

            // Opportunistically fetch latest product price too
            when (val skuRes = gateway.queryProductDetails(BARNAMEHSAZ_VIP_SKU)) {
                is BillingOperationResult.Success -> _productDetails.value = skuRes.data
                is BillingOperationResult.Failure -> Unit
            }

            val invRes = gateway.queryOwnedPurchase(BARNAMEHSAZ_VIP_SKU)
            when (invRes) {
                is BillingOperationResult.Failure -> {
                    entitlementRepository.markTemporarilyUnavailable()
                    val state = PurchaseState.TemporarilyUnavailable(MSG_CHECK_UNAVAILABLE)
                    _purchaseState.value = state
                    state
                }
                is BillingOperationResult.Success -> {
                    val owned = invRes.data
                    if (owned == null) {
                        entitlementRepository.confirmNotOwnedByStore()
                        val state = PurchaseState.NotFound
                        _purchaseState.value = state
                        state
                    } else {
                        val state = restoreRecordWithVerification(owned)
                        _purchaseState.value = state
                        state
                    }
                }
            }
        } finally {
            operationMutex.unlock()
        }
    }

    fun clearTransientStatus() {
        if (!isFullyConfigured) {
            _purchaseState.value = PurchaseState.NotConfigured
            return
        }
        val curr = _purchaseState.value
        if (curr !is PurchaseState.Connecting &&
            curr !is PurchaseState.Checking &&
            curr !is PurchaseState.Purchasing &&
            curr !is PurchaseState.PendingVerification
        ) {
            _purchaseState.value = PurchaseState.Idle
        }
    }

    fun release() {
        gateway.release()
    }

    private suspend fun verifyNewPurchaseRecord(
        record: BillingPurchaseRecord,
        expectedPayload: String,
        challenge: String?
    ): PurchaseState {
        val verifiedRes = verifier.verify(record, expectedPayload = expectedPayload)
        if (verifiedRes !is BillingOperationResult.Success) {
            return PurchaseState.Error(
                when ((verifiedRes as BillingOperationResult.Failure).reason) {
                    BillingFailureReason.INVALID_SKU -> MSG_PRODUCT_INVALID
                    BillingFailureReason.INVALID_SIGNATURE -> MSG_VERIFY_FAILED
                    else -> MSG_CHECK_UNAVAILABLE
                }
            )
        }

        val backend = backendRepository
        if (backend == null) {
            if (requireServerVerification) {
                return PurchaseState.NotConfigured
            }
            // Legacy Phase 8 compatibility mode (used only when no backendRepository is supplied).
            entitlementRepository.activateVerifiedVip(verifiedRes.data)
            return PurchaseState.Verified(redactIdentifier(verifiedRes.data.orderId))
        }

        return when (val serverRes = backend.verifyPurchaseOnServer(record, challenge)) {
            is ServerApiResult.Success -> {
                entitlementRepository.activateServerVerifiedVip(verifiedRes.data, serverRes.data.envelope)
                if (entitlementRepository.entitlement.value.isVipActive) {
                    PurchaseState.Verified(redactIdentifier(verifiedRes.data.orderId))
                } else {
                    PurchaseState.Error(MSG_VERIFY_FAILED)
                }
            }
            is ServerApiResult.Failure -> {
                if (isTransientServerError(serverRes.category)) {
                    entitlementRepository.savePendingVerification(
                        PendingPurchaseVerification(
                            originalJson = record.originalJson,
                            signature = record.signature,
                            itemType = record.itemType,
                            packageName = record.packageName,
                            productId = record.sku,
                            orderId = record.orderId,
                            challenge = challenge,
                            createdAtEpochMillis = System.currentTimeMillis()
                        )
                    )
                    PurchaseState.PendingVerification(MSG_PENDING_VERIFICATION)
                } else {
                    PurchaseState.Error(VipBackendRepository.toUserFacingMessage(serverRes.category))
                }
            }
        }
    }

    private suspend fun restoreRecordWithVerification(record: BillingPurchaseRecord): PurchaseState {
        val verifiedRes = verifier.verify(record, expectedPayload = null)
        if (verifiedRes !is BillingOperationResult.Success) {
            return PurchaseState.Error(MSG_VERIFY_FAILED)
        }

        val backend = backendRepository
        if (backend == null) {
            if (requireServerVerification) {
                return PurchaseState.NotConfigured
            }
            entitlementRepository.activateVerifiedVip(verifiedRes.data)
            return PurchaseState.Verified(redactIdentifier(verifiedRes.data.orderId))
        }

        return when (val serverRes = backend.restorePurchaseOnServer(record)) {
            is ServerApiResult.Success -> {
                entitlementRepository.activateServerVerifiedVip(verifiedRes.data, serverRes.data.envelope)
                if (entitlementRepository.entitlement.value.isVipActive) {
                    PurchaseState.Verified(redactIdentifier(verifiedRes.data.orderId))
                } else {
                    PurchaseState.Error(MSG_VERIFY_FAILED)
                }
            }
            is ServerApiResult.Failure -> {
                if (isTransientServerError(serverRes.category)) {
                    entitlementRepository.markTemporarilyUnavailable()
                    PurchaseState.TemporarilyUnavailable(VipBackendRepository.toUserFacingMessage(serverRes.category))
                } else {
                    PurchaseState.Error(VipBackendRepository.toUserFacingMessage(serverRes.category))
                }
            }
        }
    }

    private suspend fun restoreInternalAfterAlreadyOwned(): PurchaseState {
        val inv = gateway.queryOwnedPurchase(BARNAMEHSAZ_VIP_SKU)
        return when (inv) {
            is BillingOperationResult.Success -> {
                val owned = inv.data ?: return PurchaseState.NotFound
                restoreRecordWithVerification(owned)
            }
            is BillingOperationResult.Failure -> {
                entitlementRepository.markTemporarilyUnavailable()
                PurchaseState.TemporarilyUnavailable(MSG_CHECK_UNAVAILABLE)
            }
        }
    }

    private fun isTransientServerError(category: ServerErrorCategory): Boolean =
        category == ServerErrorCategory.NO_INTERNET ||
            category == ServerErrorCategory.TIMEOUT ||
            category == ServerErrorCategory.SERVER_UNAVAILABLE ||
            category == ServerErrorCategory.RATE_LIMITED

    private fun rebuildPurchaseRecord(pending: PendingPurchaseVerification): BillingPurchaseRecord {
        val json = try {
            JSONObject(pending.originalJson)
        } catch (_: Throwable) {
            JSONObject()
        }
        return BillingPurchaseRecord(
            sku = json.optString("productId", pending.productId),
            itemType = pending.itemType.ifBlank { MYKET_ITEM_TYPE_INAPP },
            orderId = json.optString("orderId", pending.orderId),
            packageName = json.optString("packageName", pending.packageName),
            purchaseTimeMillis = json.optLong("purchaseTime", pending.createdAtEpochMillis),
            purchaseState = json.optInt("purchaseState", -1),
            developerPayload = json.optString("developerPayload", ""),
            originalJson = pending.originalJson,
            signature = pending.signature,
            token = json.optString("purchaseToken", json.optString("token", ""))
        )
    }

    companion object {
        const val MSG_CONNECTION_FAILED = "اتصال به مایکت برقرار نشد."
        const val MSG_CHECK_UNAVAILABLE = "امکان بررسی خرید در حال حاضر وجود ندارد."
        const val MSG_VERIFY_FAILED = "تأیید اصالت خرید ناموفق بود."
        const val MSG_PURCHASE_FAILED = "تکمیل خرید انجام نشد."
        const val MSG_PRODUCT_INVALID = "شناسه محصول نامعتبر است."
        const val MSG_NO_INTERNET = "برای تأیید یا بازیابی خرید، اتصال اینترنت لازم است."
        const val MSG_PENDING_VERIFICATION =
            "پرداخت در مایکت ثبت شد اما تأیید سرور موقتاً انجام نشد. پس از اتصال به اینترنت، دکمه «تلاش مجدد تأیید» را بزنید."
    }
}
