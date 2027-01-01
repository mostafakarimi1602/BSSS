package com.example.billing

import android.app.Activity
import android.content.Context
import android.util.Log
import ir.myket.billingclient.IabHelper
import ir.myket.billingclient.util.IabResult
import ir.myket.billingclient.util.Purchase
import ir.myket.billingclient.util.Security
import ir.myket.billingclient.util.SkuDetails
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume

/**
 * Official Myket Billing Client SDK v2.2 RSA signature verifier.
 */
object DefaultMyketSignatureVerifier : PurchaseSignatureVerifier {
    override fun verifyPurchase(
        base64PublicKey: String,
        signedData: String,
        signature: String
    ): Boolean {
        return try {
            Security.verifyPurchase(base64PublicKey, signedData, signature)
        } catch (_: Throwable) {
            false
        }
    }
}

/**
 * Single-instance billing gateway backed by the official Myket Billing Client SDK (`ir.myket:billing:2.2`).
 *
 * Uses `IabHelper`'s documented v2.2 async API (`startSetup`, `queryInventoryAsync`, `launchPurchaseFlow`,
 * `dispose`). All blocking work happens off the main thread inside the SDK.
 * Does NOT require `onActivityResult` forwarding (SDK v2.2 handles results internally via `ProxyBillingActivity`).
 */
class MyketBillingManager(
    context: Context,
    private val config: BillingConfiguration
) : BillingGateway {

    private val appContext: Context = context.applicationContext
    private val lifecycleMutex = Mutex()
    private var iabHelper: IabHelper? = null

    private val _connectionState = MutableStateFlow(
        if (config.isConfigured) BillingConnectionState.DISCONNECTED else BillingConnectionState.NOT_CONFIGURED
    )
    override val connectionState: StateFlow<BillingConnectionState> = _connectionState.asStateFlow()

    override suspend fun connect(): BillingOperationResult<Unit> = lifecycleMutex.withLock {
        if (!config.isConfigured) {
            _connectionState.value = BillingConnectionState.NOT_CONFIGURED
            return@withLock BillingOperationResult.Failure(
                reason = BillingFailureReason.NOT_CONFIGURED,
                debugMessage = "Myket RSA public key is not configured"
            )
        }

        if (_connectionState.value == BillingConnectionState.CONNECTED && iabHelper != null) {
            return@withLock BillingOperationResult.Success(Unit)
        }

        _connectionState.value = BillingConnectionState.CONNECTING

        return@withLock withContext(Dispatchers.Main.immediate) {
            disposeInternal()
            val helper = try {
                IabHelper(appContext, config.publicKeyBase64.trim()).apply {
                    enableDebugLogging(config.debugMode, TAG)
                }
            } catch (t: Throwable) {
                Log.w(TAG, "Failed to instantiate IabHelper: ${t.javaClass.simpleName}")
                _connectionState.value = BillingConnectionState.UNAVAILABLE
                return@withContext BillingOperationResult.Failure(
                    reason = BillingFailureReason.CONNECTION_FAILED,
                    debugMessage = t.javaClass.simpleName
                )
            }
            iabHelper = helper

            suspendCancellableCoroutine<BillingOperationResult<Unit>> { cont ->
                val resumed = AtomicBoolean(false)
                try {
                    helper.startSetup(
                        IabHelper.OnIabSetupFinishedListener { result: IabResult ->
                            if (!resumed.compareAndSet(false, true)) return@OnIabSetupFinishedListener
                            if (result.isSuccess) {
                                _connectionState.value = BillingConnectionState.CONNECTED
                                cont.resume(BillingOperationResult.Success(Unit))
                            } else {
                                _connectionState.value = BillingConnectionState.UNAVAILABLE
                                disposeInternal()
                                cont.resume(
                                    BillingOperationResult.Failure(
                                        reason = mapResponseToFailure(result.response),
                                        responseCode = result.response,
                                        debugMessage = "IAB setup failed (${result.response})"
                                    )
                                )
                            }
                        }
                    )
                } catch (t: Throwable) {
                    if (resumed.compareAndSet(false, true)) {
                        _connectionState.value = BillingConnectionState.UNAVAILABLE
                        disposeInternal()
                        cont.resume(
                            BillingOperationResult.Failure(
                                reason = BillingFailureReason.CONNECTION_FAILED,
                                debugMessage = t.javaClass.simpleName
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun queryProductDetails(sku: String): BillingOperationResult<BillingProductDetails?> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }

        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                try {
                    helper.queryInventoryAsync(
                        true,
                        listOf(sku),
                        IabHelper.QueryInventoryFinishedListener { result, inventory ->
                            if (!resumed.compareAndSet(false, true)) return@QueryInventoryFinishedListener
                            if (result.isFailure || inventory == null) {
                                val mapped = mapResponseToFailure(result.response)
                                if (mapped == BillingFailureReason.CONNECTION_FAILED) {
                                    _connectionState.value = BillingConnectionState.UNAVAILABLE
                                }
                                cont.resume(
                                    BillingOperationResult.Failure(
                                        reason = mapped,
                                        responseCode = result.response,
                                        debugMessage = "SKU query failed (${result.response})"
                                    )
                                )
                                return@QueryInventoryFinishedListener
                            }
                            val details = inventory.getSkuDetails(sku)?.toDomain()
                            cont.resume(BillingOperationResult.Success(details))
                        }
                    )
                } catch (t: Throwable) {
                    if (resumed.compareAndSet(false, true)) {
                        cont.resume(
                            BillingOperationResult.Failure(
                                reason = mapExceptionToFailure(t),
                                debugMessage = t.javaClass.simpleName
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun queryOwnedPurchase(sku: String): BillingOperationResult<BillingPurchaseRecord?> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }

        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                try {
                    helper.queryInventoryAsync(
                        false,
                        listOf(sku),
                        IabHelper.QueryInventoryFinishedListener { result, inventory ->
                            if (!resumed.compareAndSet(false, true)) return@QueryInventoryFinishedListener
                            if (result.isFailure || inventory == null) {
                                val mapped = mapResponseToFailure(result.response)
                                if (mapped == BillingFailureReason.CONNECTION_FAILED) {
                                    _connectionState.value = BillingConnectionState.UNAVAILABLE
                                }
                                cont.resume(
                                    BillingOperationResult.Failure(
                                        reason = mapped,
                                        responseCode = result.response,
                                        debugMessage = "Owned purchase query failed (${result.response})"
                                    )
                                )
                                return@QueryInventoryFinishedListener
                            }
                            val owned = inventory.getPurchase(sku)?.toDomain()
                            cont.resume(BillingOperationResult.Success(owned))
                        }
                    )
                } catch (t: Throwable) {
                    if (resumed.compareAndSet(false, true)) {
                        cont.resume(
                            BillingOperationResult.Failure(
                                reason = mapExceptionToFailure(t),
                                debugMessage = t.javaClass.simpleName
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun launchPurchase(
        activity: Activity,
        sku: String,
        developerPayload: String
    ): BillingOperationResult<BillingPurchaseRecord> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }
        if (activity.isFinishing || activity.isDestroyed) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Activity is no longer active"
            )
        }

        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                try {
                    helper.launchPurchaseFlow(
                        activity,
                        sku,
                        IabHelper.OnIabPurchaseFinishedListener { result: IabResult, purchase: Purchase? ->
                            if (!resumed.compareAndSet(false, true)) return@OnIabPurchaseFinishedListener
                            if (result.isFailure || purchase == null) {
                                cont.resume(
                                    BillingOperationResult.Failure(
                                        reason = mapResponseToFailure(result.response),
                                        responseCode = result.response,
                                        debugMessage = "Purchase finished with code (${result.response})"
                                    )
                                )
                                return@OnIabPurchaseFinishedListener
                            }
                            cont.resume(BillingOperationResult.Success(purchase.toDomain()))
                        },
                        developerPayload
                    )
                } catch (t: Throwable) {
                    if (resumed.compareAndSet(false, true)) {
                        cont.resume(
                            BillingOperationResult.Failure(
                                reason = mapExceptionToFailure(t),
                                debugMessage = t.javaClass.simpleName
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun queryProductDetailsBatch(
        inappSkus: List<String>,
        subsSkus: List<String>
    ): BillingOperationResult<Map<String, BillingProductDetails>> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }
        return withContext(Dispatchers.IO) {
            try {
                val inventory = helper.queryInventory(true, inappSkus, subsSkus)
                val out = LinkedHashMap<String, BillingProductDetails>()
                (inappSkus + subsSkus).distinct().forEach { sku ->
                    inventory?.getSkuDetails(sku)?.toDomain()?.let { out[sku] = it }
                }
                BillingOperationResult.Success(out)
            } catch (t: Throwable) {
                BillingOperationResult.Failure(
                    reason = mapExceptionToFailure(t),
                    debugMessage = t.javaClass.simpleName
                )
            }
        }
    }

    override suspend fun queryOwnedPurchases(
        inappSkus: List<String>,
        subsSkus: List<String>
    ): BillingOperationResult<List<BillingPurchaseRecord>> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }
        return withContext(Dispatchers.IO) {
            try {
                val inventory = helper.queryInventory(false, inappSkus, subsSkus)
                val out = ArrayList<BillingPurchaseRecord>()
                (inappSkus + subsSkus).distinct().forEach { sku ->
                    inventory?.getPurchase(sku)?.toDomain()?.let { out.add(it) }
                }
                BillingOperationResult.Success(out)
            } catch (t: Throwable) {
                BillingOperationResult.Failure(
                    reason = mapExceptionToFailure(t),
                    debugMessage = t.javaClass.simpleName
                )
            }
        }
    }

    override suspend fun launchSubscriptionPurchase(
        activity: Activity,
        sku: String,
        developerPayload: String
    ): BillingOperationResult<BillingPurchaseRecord> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }
        if (activity.isFinishing || activity.isDestroyed) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Activity is no longer active"
            )
        }

        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                try {
                    helper.launchSubscriptionPurchaseFlow(
                        activity,
                        sku,
                        IabHelper.OnIabPurchaseFinishedListener { result: IabResult, purchase: Purchase? ->
                            if (!resumed.compareAndSet(false, true)) return@OnIabPurchaseFinishedListener
                            if (result.isFailure || purchase == null) {
                                cont.resume(
                                    BillingOperationResult.Failure(
                                        reason = mapResponseToFailure(result.response),
                                        responseCode = result.response,
                                        debugMessage = "Subscription purchase finished with code (${result.response})"
                                    )
                                )
                                return@OnIabPurchaseFinishedListener
                            }
                            cont.resume(BillingOperationResult.Success(purchase.toDomain()))
                        },
                        developerPayload
                    )
                } catch (t: Throwable) {
                    if (resumed.compareAndSet(false, true)) {
                        cont.resume(
                            BillingOperationResult.Failure(
                                reason = mapExceptionToFailure(t),
                                debugMessage = t.javaClass.simpleName
                            )
                        )
                    }
                }
            }
        }
    }

    override suspend fun consumePurchase(
        record: BillingPurchaseRecord
    ): BillingOperationResult<Unit> {
        val helper = iabHelper
            ?: return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing helper is not connected"
            )
        if (_connectionState.value != BillingConnectionState.CONNECTED) {
            return BillingOperationResult.Failure(
                reason = BillingFailureReason.CONNECTION_FAILED,
                debugMessage = "Billing service is not connected"
            )
        }

        return withContext(Dispatchers.Main.immediate) {
            suspendCancellableCoroutine { cont ->
                val resumed = AtomicBoolean(false)
                try {
                    val purchase = Purchase(
                        record.itemType.ifBlank { IabHelper.ITEM_TYPE_INAPP },
                        record.originalJson,
                        record.signature
                    )
                    helper.consumeAsync(
                        purchase,
                        IabHelper.OnConsumeFinishedListener { _: Purchase?, result: IabResult ->
                            if (!resumed.compareAndSet(false, true)) return@OnConsumeFinishedListener
                            if (result.isSuccess) {
                                cont.resume(BillingOperationResult.Success(Unit))
                            } else {
                                cont.resume(
                                    BillingOperationResult.Failure(
                                        reason = mapResponseToFailure(result.response),
                                        responseCode = result.response,
                                        debugMessage = "Consume failed (${result.response})"
                                    )
                                )
                            }
                        }
                    )
                } catch (t: Throwable) {
                    if (resumed.compareAndSet(false, true)) {
                        cont.resume(
                            BillingOperationResult.Failure(
                                reason = mapExceptionToFailure(t),
                                debugMessage = t.javaClass.simpleName
                            )
                        )
                    }
                }
            }
        }
    }

    override fun release() {
        disposeInternal()
        _connectionState.value = if (config.isConfigured) {
            BillingConnectionState.DISCONNECTED
        } else {
            BillingConnectionState.NOT_CONFIGURED
        }
    }

    private fun disposeInternal() {
        val current = iabHelper
        iabHelper = null
        if (current != null) {
            runCatching { current.dispose() }
                .onFailure { Log.w(TAG, "Error disposing IabHelper: ${it.javaClass.simpleName}") }
        }
    }

    private fun SkuDetails.toDomain(): BillingProductDetails = BillingProductDetails(
        sku = sku.orEmpty(),
        title = title.orEmpty(),
        description = description.orEmpty(),
        price = price.orEmpty(),
        type = type.orEmpty()
    )

    private fun Purchase.toDomain(): BillingPurchaseRecord = BillingPurchaseRecord(
        sku = sku.orEmpty(),
        itemType = itemType.orEmpty(),
        orderId = orderId.orEmpty(),
        packageName = packageName.orEmpty(),
        purchaseTimeMillis = purchaseTime,
        purchaseState = purchaseState,
        developerPayload = developerPayload.orEmpty(),
        originalJson = originalJson.orEmpty(),
        signature = signature.orEmpty(),
        token = token.orEmpty()
    )

    private fun mapResponseToFailure(code: Int): BillingFailureReason = when (code) {
        IabHelper.BILLING_RESPONSE_RESULT_USER_CANCELED,
        IabHelper.IABHELPER_USER_CANCELLED -> BillingFailureReason.CANCELLED
        IabHelper.BILLING_RESPONSE_RESULT_ITEM_UNAVAILABLE -> BillingFailureReason.PRODUCT_UNAVAILABLE
        IabHelper.BILLING_RESPONSE_RESULT_ITEM_ALREADY_OWNED -> BillingFailureReason.ALREADY_OWNED
        IabHelper.IABHELPER_VERIFICATION_FAILED -> BillingFailureReason.INVALID_SIGNATURE
        IabHelper.BILLING_RESPONSE_RESULT_TIMEOUT,
        IabHelper.IABHELPER_REMOTE_EXCEPTION -> BillingFailureReason.NETWORK_OR_TIMEOUT
        IabHelper.IABHELPER_ASYNC_OPERATION_IN_PROGRESS -> BillingFailureReason.DUPLICATE_REQUEST
        IabHelper.IABHELPER_BAD_RESPONSE,
        IabHelper.IABHELPER_UNKNOWN_PURCHASE_RESPONSE,
        IabHelper.IABHELPER_MISSING_TOKEN -> BillingFailureReason.MALFORMED_DATA
        IabHelper.BILLING_RESPONSE_RESULT_BILLING_UNAVAILABLE,
        IabHelper.IABHELPER_IPC_CONNECT_FAILED,
        IabHelper.IABHELPER_BROADCAST_RECEIVER_CONNECT_FAILED,
        IabHelper.IABHELPER_NO_BROADCAST_RECEIVER_SUPPORT,
        IabHelper.IABHELPER_NO_WEB_SUPPORT -> BillingFailureReason.CONNECTION_FAILED
        else -> BillingFailureReason.UNKNOWN
    }

    private fun mapExceptionToFailure(t: Throwable): BillingFailureReason = when (t) {
        is IllegalStateException -> BillingFailureReason.DUPLICATE_REQUEST
        else -> BillingFailureReason.CONNECTION_FAILED
    }

    companion object {
        private const val TAG = "MyketBillingManager"
    }
}
