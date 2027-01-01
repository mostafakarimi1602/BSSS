package com.example

import android.app.Activity
import com.example.billing.AccountRecoveryResult
import com.example.billing.AnonymousAccountCreationResult
import com.example.billing.BarnamehSazProduct
import com.example.billing.BillingConnectionState
import com.example.billing.BillingFailureReason
import com.example.billing.BillingGateway
import com.example.billing.BillingOperationResult
import com.example.billing.BillingProductDetails
import com.example.billing.BillingPurchaseRecord
import com.example.billing.BuildAuthorizationOutcome
import com.example.billing.BuildFinalizationOutcome
import com.example.billing.BuildFinalizeResult
import com.example.billing.BuildReservationResult
import com.example.billing.ChallengeResponse
import com.example.billing.CoinLedgerEntry
import com.example.billing.DataStoreWalletSessionStore
import com.example.billing.EncryptedPayload
import com.example.billing.EntitlementCipher
import com.example.billing.MSG_OFFLINE_ERROR
import com.example.billing.PendingBuildFinalization
import com.example.billing.PendingWalletPurchase
import com.example.billing.RecoveryChallengeResponse
import com.example.billing.ServerApiResult
import com.example.billing.ServerErrorCategory
import com.example.billing.StoredWalletSession
import com.example.billing.SubscriptionStatus
import com.example.billing.WalletAccountInfo
import com.example.billing.WalletBackendApi
import com.example.billing.WalletPurchaseUiState
import com.example.billing.WalletPurchaseVerifyResult
import com.example.billing.WalletRepository
import com.example.billing.WalletSessionStore
import com.example.billing.WalletStartupState
import com.example.billing.WalletTransactionsPage
import com.example.models.PREMIUM_PRODUCT_ID
import android.util.Base64
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase101WalletBillingTest {

    private class InMemorySessionStore : WalletSessionStore {
        var session: StoredWalletSession? = null
        var pending: List<PendingWalletPurchase> = emptyList()
        var pendingFinalizations: List<PendingBuildFinalization> = emptyList()
        var cachedAccount: WalletAccountInfo? = null

        override suspend fun readSession(): StoredWalletSession? = session
        override suspend fun saveSession(session: StoredWalletSession) {
            this.session = session
        }
        override suspend fun markRecoveryConfirmed() {
            session = session?.copy(recoveryConfirmed = true)
        }
        override suspend fun clearSession() {
            session = null
            cachedAccount = null
        }
        override suspend fun readPendingPurchases(): List<PendingWalletPurchase> = pending
        override suspend fun savePendingPurchases(items: List<PendingWalletPurchase>) {
            pending = items
        }
        override suspend fun readPendingBuildFinalizations(): List<PendingBuildFinalization> = pendingFinalizations
        override suspend fun savePendingBuildFinalizations(items: List<PendingBuildFinalization>) {
            pendingFinalizations = items
        }
        override suspend fun readLastKnownAccount(): WalletAccountInfo? = cachedAccount
        override suspend fun saveLastKnownAccount(account: WalletAccountInfo) {
            cachedAccount = account
        }
    }

    private class FakeBillingGateway : BillingGateway {
        private val state = MutableStateFlow(BillingConnectionState.CONNECTED)
        override val connectionState: StateFlow<BillingConnectionState> = state
        var consumeCalls = mutableListOf<String>()
        var launchPurchaseCalls = mutableListOf<Pair<String, String>>()
        var launchSubsCalls = mutableListOf<String>()
        var queriedSubsSkus = mutableListOf<List<String>>()
        var nextPurchaseResult: BillingOperationResult<BillingPurchaseRecord>? = null
        var nextConsumeResult: BillingOperationResult<Unit> = BillingOperationResult.Success(Unit)
        var ownedPurchases: List<BillingPurchaseRecord> = emptyList()

        override suspend fun connect(): BillingOperationResult<Unit> = BillingOperationResult.Success(Unit)
        override suspend fun queryProductDetails(sku: String): BillingOperationResult<BillingProductDetails?> =
            BillingOperationResult.Success(null)
        override suspend fun queryOwnedPurchase(sku: String): BillingOperationResult<BillingPurchaseRecord?> =
            BillingOperationResult.Success(ownedPurchases.firstOrNull { it.sku == sku })
        override suspend fun queryProductDetailsBatch(
            inappSkus: List<String>,
            subsSkus: List<String>
        ): BillingOperationResult<Map<String, BillingProductDetails>> {
            queriedSubsSkus.add(subsSkus)
            return BillingOperationResult.Success(
                BarnamehSazProduct.entries.associate {
                    it.sku to BillingProductDetails(it.sku, it.titleFa, it.descriptionFa, "50000 تومان", "inapp")
                }
            )
        }
        override suspend fun queryOwnedPurchases(
            inappSkus: List<String>,
            subsSkus: List<String>
        ): BillingOperationResult<List<BillingPurchaseRecord>> {
            queriedSubsSkus.add(subsSkus)
            return BillingOperationResult.Success(ownedPurchases)
        }
        override suspend fun launchPurchase(
            activity: Activity,
            sku: String,
            developerPayload: String
        ): BillingOperationResult<BillingPurchaseRecord> {
            launchPurchaseCalls.add(sku to developerPayload)
            return nextPurchaseResult ?: BillingOperationResult.Failure(BillingFailureReason.CANCELLED)
        }
        override suspend fun launchSubscriptionPurchase(
            activity: Activity,
            sku: String,
            developerPayload: String
        ): BillingOperationResult<BillingPurchaseRecord> {
            launchSubsCalls.add(sku)
            return BillingOperationResult.Failure(BillingFailureReason.PRODUCT_UNAVAILABLE)
        }
        override suspend fun consumePurchase(record: BillingPurchaseRecord): BillingOperationResult<Unit> {
            consumeCalls.add(record.token)
            return nextConsumeResult
        }
        override fun release() {}
    }

    private class FakeWalletBackendApi : WalletBackendApi {
        override var isConfigured: Boolean = true
        var coinBalance = 3
        var reservedBalance = 0
        var subActive = false
        var activeToken = "bsz_at_initial_token_0001"
        var recoveryCode = "BSZ-AAAA-BBBB-CCCC-DDDD-EEEE"
        var verifyCalls = 0
        var lastVerifyChallenge: String? = null
        var nextVerifyFailure: ServerApiResult.Failure? = null
        var nextChallengeFailure: ServerApiResult.Failure? = null
        var recoveryCalls = 0
        var nextRecoveryResponse: RecoveryChallengeResponse? = null
        var nextRecoveryFailure: ServerApiResult.Failure? = null
        var createCalls = 0
        var reserveCalls = 0
        var completeCalls = 0
        var cancelCalls = 0
        var lastCompleteKey: String? = null
        var lastCancelKey: String? = null
        var nextCompleteFailure: ServerApiResult.Failure? = null
        var nextCancelFailure: ServerApiResult.Failure? = null
        private val usedTokens = mutableSetOf<String>()

        private fun snapshot() = WalletAccountInfo(
            userId = "usr_test_12345678",
            coinBalance = coinBalance,
            reservedBalance = reservedBalance,
            subscriptionStatus = if (subActive) SubscriptionStatus.ACTIVE else SubscriptionStatus.NONE,
            subscriptionEnd = if (subActive) "2027-02-01T00:00:00Z" else null,
            unlimitedBuilds = subActive,
            accountCreationDate = "2026-12-31T00:00:00Z"
        )

        override suspend fun createAnonymousAccount(): ServerApiResult<AnonymousAccountCreationResult> {
            createCalls++
            return ServerApiResult.Success(
                AnonymousAccountCreationResult(
                    account = snapshot(),
                    authToken = activeToken,
                    sessionExpiresAt = "2027-01-30T00:00:00Z",
                    recoveryCode = recoveryCode
                )
            )
        }

        override suspend fun recoverAccount(
            recoveryCode: String,
            optionalUserId: String?
        ): ServerApiResult<AccountRecoveryResult> {
            if (recoveryCode.trim().equals(this.recoveryCode, ignoreCase = true)) {
                activeToken = "bsz_at_rotated_token_0002"
                return ServerApiResult.Success(
                    AccountRecoveryResult(
                        account = snapshot(),
                        authToken = activeToken,
                        sessionExpiresAt = "2027-02-28T00:00:00Z"
                    )
                )
            }
            return ServerApiResult.Failure(
                category = ServerErrorCategory.REJECTED_BY_SERVER,
                httpStatus = 401,
                errorCode = "INVALID_RECOVERY_CODE"
            )
        }

        override suspend fun getAccountMe(authToken: String): ServerApiResult<WalletAccountInfo> {
            if (authToken != activeToken) {
                return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, 401, "UNAUTHORIZED")
            }
            return ServerApiResult.Success(snapshot())
        }

        override suspend fun getWallet(authToken: String): ServerApiResult<WalletAccountInfo> =
            getAccountMe(authToken)

        override suspend fun getWalletTransactions(
            authToken: String,
            limit: Int,
            offset: Int
        ): ServerApiResult<WalletTransactionsPage> = ServerApiResult.Success(
            WalletTransactionsPage(
                total = 1,
                limit = limit,
                offset = offset,
                entries = listOf(
                    CoinLedgerEntry(
                        id = 1L,
                        transactionType = "INITIAL_GRANT",
                        amount = 3,
                        balanceAfter = 3,
                        referenceId = "usr_test",
                        createdAt = "2026-12-31T00:00:00Z"
                    )
                )
            )
        )

        override suspend fun requestChallenge(
            authToken: String?,
            productId: String?
        ): ServerApiResult<ChallengeResponse> {
            nextChallengeFailure?.let { return it }
            return ServerApiResult.Success(ChallengeResponse("bsz_ch_test_123456", "2027-01-01T00:00:00Z"))
        }

        override suspend fun requestRecoveryChallenge(
            authToken: String,
            record: BillingPurchaseRecord
        ): ServerApiResult<RecoveryChallengeResponse> {
            recoveryCalls++
            nextRecoveryFailure?.let { return it }
            return ServerApiResult.Success(
                nextRecoveryResponse ?: RecoveryChallengeResponse(
                    challenge = "bsz_ch_recovery_999999",
                    expiresAt = "2027-01-01T00:15:00Z",
                    alreadyProcessed = false,
                    safeToConsume = false
                )
            )
        }

        override suspend fun verifyPurchase(
            authToken: String,
            record: BillingPurchaseRecord,
            challenge: String?
        ): ServerApiResult<WalletPurchaseVerifyResult> {
            verifyCalls++
            lastVerifyChallenge = challenge
            nextVerifyFailure?.let { return it }
            val duplicate = !usedTokens.add(record.token)
            val product = BarnamehSazProduct.fromSku(record.sku)
                ?: return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, 400, "INVALID_PRODUCT_ID")
            val granted = if (duplicate) 0 else product.coinAmount
            if (!duplicate) {
                if (product.isSubscription) {
                    subActive = true
                } else {
                    coinBalance += product.coinAmount
                }
            }
            return ServerApiResult.Success(
                WalletPurchaseVerifyResult(
                    account = snapshot(),
                    productId = record.sku,
                    transactionId = "tx_${record.sku}",
                    coinsGranted = granted,
                    alreadyProcessed = duplicate,
                    safeToConsume = true
                )
            )
        }

        override suspend fun restorePurchase(
            authToken: String,
            record: BillingPurchaseRecord?,
            challenge: String?
        ): ServerApiResult<WalletAccountInfo> = ServerApiResult.Success(snapshot())

        override suspend fun reserveBuild(
            authToken: String,
            idempotencyKey: String
        ): ServerApiResult<BuildReservationResult> {
            reserveCalls++
            if (subActive) {
                return ServerApiResult.Success(
                    BuildReservationResult("res_sub_0001", "SUBSCRIPTION", 0, "2027-01-01T00:00:00Z", coinBalance, reservedBalance, false)
                )
            }
            if (coinBalance < 1) {
                return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, 402, "INSUFFICIENT_COINS")
            }
            coinBalance -= 1
            reservedBalance += 1
            return ServerApiResult.Success(
                BuildReservationResult("res_coin_0001", "COIN", 1, "2027-01-01T00:00:00Z", coinBalance, reservedBalance, false)
            )
        }

        override suspend fun completeBuild(
            authToken: String,
            reservationId: String,
            idempotencyKey: String
        ): ServerApiResult<BuildFinalizeResult> {
            completeCalls++
            lastCompleteKey = idempotencyKey
            nextCompleteFailure?.let { return it }
            if (reservationId.startsWith("res_coin") && reservedBalance > 0) reservedBalance -= 1
            return ServerApiResult.Success(BuildFinalizeResult(reservationId, "COMPLETED", false, coinBalance, reservedBalance))
        }

        override suspend fun cancelBuild(
            authToken: String,
            reservationId: String,
            idempotencyKey: String
        ): ServerApiResult<BuildFinalizeResult> {
            cancelCalls++
            lastCancelKey = idempotencyKey
            nextCancelFailure?.let { return it }
            var refunded = false
            if (reservationId.startsWith("res_coin") && reservedBalance > 0) {
                reservedBalance -= 1
                coinBalance += 1
                refunded = true
            }
            return ServerApiResult.Success(BuildFinalizeResult(reservationId, "CANCELLED", refunded, coinBalance, reservedBalance))
        }
    }

    @Test
    fun `first online startup creates anonymous account with 3 coins and one-time recovery code`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })

        val state = repo.initializeOrRefreshOnStartup()
        assertTrue(state is WalletStartupState.Ready)
        val ready = state as WalletStartupState.Ready
        assertEquals(3, ready.account.coinBalance)
        assertEquals(api.recoveryCode, ready.oneTimeRecoveryCode)
        assertNotNull(store.session)
        assertFalse(store.session!!.toString().contains(api.activeToken))

        // Confirming clears one-time code from UI state.
        repo.confirmRecoveryCodeSaved()
        assertTrue(store.session!!.recoveryConfirmed)
        assertNull((repo.startupState.value as WalletStartupState.Ready).oneTimeRecoveryCode)
    }

    @Test
    fun `offline startup blocks access with exact Persian error message`() = runBlocking {
        val repo = WalletRepository(
            FakeWalletBackendApi(),
            InMemorySessionStore(),
            FakeBillingGateway(),
            isOnline = { false }
        )
        val state = repo.initializeOrRefreshOnStartup()
        assertTrue(state is WalletStartupState.OfflineError)
        assertEquals("خطا در اتصال به اینترنت", MSG_OFFLINE_ERROR)
        assertEquals("خطا در اتصال به اینترنت", (state as WalletStartupState.OfflineError).message)
    }

    @Test
    fun `account recovery validates code and rotates stored token while failed recovery preserves error`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })

        val fail = repo.recoverAccount("BSZ-0000-0000-0000-0000-0000")
        assertTrue(fail is ServerApiResult.Failure)

        val ok = repo.recoverAccount(api.recoveryCode)
        assertTrue(ok is ServerApiResult.Success)
        assertEquals("bsz_at_rotated_token_0002", store.session?.authToken)
    }

    @Test
    fun `consumable coin purchase NEVER consumes before server confirms and retries pending safely`() = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val repo = WalletRepository(api, store, billing, isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        val record = BillingPurchaseRecord(
            sku = "BUY_COINS9",
            itemType = "inapp",
            orderId = "ord_001",
            packageName = "com.barnamehsaz.app",
            purchaseTimeMillis = 1000L,
            purchaseState = 0,
            developerPayload = "bsz_ch_test_123456",
            originalJson = """{"productId":"BUY_COINS9","purchaseToken":"tok_coins9_xyz"}""",
            signature = "sig_abc",
            token = "tok_coins9_xyz"
        )
        billing.nextPurchaseResult = BillingOperationResult.Success(record)

        // Simulate transient backend failure: MUST keep pending and MUST NOT consume!
        api.nextVerifyFailure = ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503)
        val pendingState = repo.purchaseProduct(activity, BarnamehSazProduct.COINS_9)
        assertTrue(pendingState is WalletPurchaseUiState.PendingRetry)
        assertTrue(billing.consumeCalls.isEmpty())
        assertEquals(1, store.readPendingPurchases().size)
        assertEquals(3, repo.account.value.coinBalance)

        // Retry after backend recovers: credits +9 (total 12), THEN consumes, THEN clears pending!
        api.nextVerifyFailure = null
        val retryState = repo.retryPendingPurchases()
        assertTrue(retryState is WalletPurchaseUiState.Success)
        assertEquals(12, repo.account.value.coinBalance)
        assertEquals(listOf("tok_coins9_xyz"), billing.consumeCalls)
        assertTrue(store.readPendingPurchases().isEmpty())
    }

    @Test
    fun `build authorization deducts on complete, refunds on cancel, costs 0 under active subscription, and blocks when empty`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        // Reserve & cancel refunds back to 3.
        val r1 = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        assertEquals(2, repo.account.value.coinBalance)
        assertTrue(repo.cancelBuildAuthorization(r1.reservation.reservationId))
        assertEquals(3, repo.account.value.coinBalance)

        // Complete keeps deducted coin.
        val r2 = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        assertTrue(repo.completeBuildAuthorization(r2.reservation.reservationId))
        assertEquals(2, repo.account.value.coinBalance)

        // Exhaust balance -> InsufficientCoins.
        api.coinBalance = 0
        val empty = repo.reserveBuildAuthorization()
        assertTrue(empty is BuildAuthorizationOutcome.InsufficientCoins)

        // Active BUY_MONTH subscription authorizes with 0 coins deducted.
        api.subActive = true
        val subAuth = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        assertEquals(0, subAuth.reservation.costCoins)
        assertEquals("SUBSCRIPTION", subAuth.reservation.authorizationType)
    }

    @Test
    fun `generated app BUY_VIP remains completely independent from BarnamehSaz wallet SKUs`() {
        assertEquals("BUY_VIP", PREMIUM_PRODUCT_ID)
        assertFalse(BarnamehSazProduct.allSkus.contains("BUY_VIP"))
        assertEquals(
            setOf("BUY_COINS5", "BUY_COINS9", "BUY_COINS12", "BUY_COINS16", "BUY_MONTH"),
            BarnamehSazProduct.allSkus.toSet()
        )
    }

    @Test
    fun `purchase aborts immediately without launching Myket when server challenge fails`() = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val repo = WalletRepository(api, store, billing, isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        api.nextChallengeFailure = ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503)
        val res = repo.purchaseProduct(activity, BarnamehSazProduct.COINS_5)
        assertTrue(res is WalletPurchaseUiState.Error)
        assertEquals(MSG_OFFLINE_ERROR, (res as WalletPurchaseUiState.Error).message)
        assertTrue("Myket launch MUST NOT happen when challenge fails", billing.launchPurchaseCalls.isEmpty())
        assertTrue(billing.launchSubsCalls.isEmpty())
        assertEquals(0, api.verifyCalls)
    }

    @Test
    fun `BUY_MONTH strictly uses inapp flow, rejects subs receipts, and never calls launchSubscriptionPurchase`() = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val repo = WalletRepository(api, store, billing, isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        repo.loadMyketProductPrices()
        assertTrue(billing.queriedSubsSkus.all { it.isEmpty() })

        // Server/Myket returning itemType="subs" MUST be rejected before persisting or verifying.
        billing.nextPurchaseResult = BillingOperationResult.Success(
            BillingPurchaseRecord(
                sku = "BUY_MONTH",
                itemType = "subs",
                orderId = "ord_bad_subs",
                packageName = "com.barnamehsaz.app",
                purchaseTimeMillis = 1000L,
                purchaseState = 0,
                developerPayload = "bsz_ch_test_123456",
                originalJson = """{"productId":"BUY_MONTH","purchaseToken":"tok_bad_subs"}""",
                signature = "sig",
                token = "tok_bad_subs"
            )
        )
        val badRes = repo.purchaseProduct(activity, BarnamehSazProduct.MONTHLY_SUBSCRIPTION)
        assertTrue(badRes is WalletPurchaseUiState.Error)
        assertTrue(billing.launchSubsCalls.isEmpty())
        assertEquals(0, api.verifyCalls)
        assertTrue(store.readPendingPurchases().isEmpty())

        // Valid BUY_MONTH as `inapp` succeeds via launchPurchase and consumes after server verification.
        billing.nextPurchaseResult = BillingOperationResult.Success(
            BillingPurchaseRecord(
                sku = "BUY_MONTH",
                itemType = "inapp",
                orderId = "ord_month_ok",
                packageName = "com.barnamehsaz.app",
                purchaseTimeMillis = 1000L,
                purchaseState = 0,
                developerPayload = "bsz_ch_test_123456",
                originalJson = """{"productId":"BUY_MONTH","purchaseToken":"tok_month_ok"}""",
                signature = "sig",
                token = "tok_month_ok"
            )
        )
        val okRes = repo.purchaseProduct(activity, BarnamehSazProduct.MONTHLY_SUBSCRIPTION)
        assertTrue(okRes is WalletPurchaseUiState.Success)
        assertTrue(billing.launchSubsCalls.isEmpty())
        assertEquals("bsz_ch_test_123456", billing.launchPurchaseCalls.last().second)
        assertTrue(repo.account.value.hasActiveSubscription)
        assertEquals(listOf("tok_month_ok"), billing.consumeCalls)
    }

    @Test
    fun `failed consume keeps pending purchase for safe idempotent retry without double crediting`() = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val repo = WalletRepository(api, store, billing, isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        billing.nextPurchaseResult = BillingOperationResult.Success(
            BillingPurchaseRecord(
                sku = "BUY_COINS5",
                itemType = "inapp",
                orderId = "ord_c_retry",
                packageName = "com.barnamehsaz.app",
                purchaseTimeMillis = 1000L,
                purchaseState = 0,
                developerPayload = "bsz_ch_test_123456",
                originalJson = """{"productId":"BUY_COINS5","purchaseToken":"tok_c_retry"}""",
                signature = "sig",
                token = "tok_c_retry"
            )
        )
        billing.nextConsumeResult = BillingOperationResult.Failure(BillingFailureReason.NETWORK_OR_TIMEOUT)

        val first = repo.purchaseProduct(activity, BarnamehSazProduct.COINS_5)
        assertTrue(first is WalletPurchaseUiState.PendingRetry)
        assertEquals(8, repo.account.value.coinBalance) // credited once on server
        assertEquals(1, store.readPendingPurchases().size)

        billing.nextConsumeResult = BillingOperationResult.Success(Unit)
        val retry = repo.retryPendingPurchases()
        assertTrue(retry is WalletPurchaseUiState.Success)
        assertEquals(8, repo.account.value.coinBalance) // NOT double-credited on retry!
        assertTrue(store.readPendingPurchases().isEmpty())
        assertEquals(2, billing.consumeCalls.size)
    }

    @Test
    fun `expired pending purchase triggers recovery challenge, verifies with fresh challenge, and consumes only after credit`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val repo = WalletRepository(api, store, billing, isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        // Seed an unverified paid purchase whose original challenge expired while offline.
        store.savePendingPurchases(
            listOf(
                PendingWalletPurchase(
                    sku = "BUY_COINS9",
                    itemType = "inapp",
                    orderId = "ord_exp_01",
                    packageName = "com.barnamehsaz.app",
                    purchaseTimeMillis = 1000L,
                    originalJson = """{"productId":"BUY_COINS9","purchaseToken":"tok_exp_01"}""",
                    signature = "sig_exp_01",
                    token = "tok_exp_01",
                    challenge = "bsz_ch_expired_old",
                    createdAtEpochMillis = 1000L
                )
            )
        )

        var firstVerify = true
        val dynamicApi = object : WalletBackendApi by api {
            override suspend fun verifyPurchase(
                authToken: String,
                record: BillingPurchaseRecord,
                challenge: String?
            ): ServerApiResult<WalletPurchaseVerifyResult> {
                if (firstVerify) {
                    firstVerify = false
                    return ServerApiResult.Failure(ServerErrorCategory.CHALLENGE_INVALID, 409, "CHALLENGE_EXPIRED")
                }
                return api.verifyPurchase(authToken, record, challenge)
            }
        }
        val recoveringRepo = WalletRepository(dynamicApi, store, billing, isOnline = { true })
        val res = recoveringRepo.retryPendingPurchases()

        assertTrue(res is WalletPurchaseUiState.Success)
        assertEquals(1, api.recoveryCalls)
        assertEquals("bsz_ch_recovery_999999", api.lastVerifyChallenge)
        assertEquals(12, recoveringRepo.account.value.coinBalance)
        assertEquals(listOf("tok_exp_01"), billing.consumeCalls)
        assertTrue(store.readPendingPurchases().isEmpty())
    }

    @Test
    fun `unverifiable recovery ownership and transient S2S outage preserve pending purchase without consuming`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val initRepo = WalletRepository(api, store, billing, isOnline = { true })
        initRepo.initializeOrRefreshOnStartup()

        store.savePendingPurchases(
            listOf(
                PendingWalletPurchase(
                    sku = "BUY_COINS5",
                    itemType = "inapp",
                    orderId = "ord_unv_01",
                    packageName = "com.barnamehsaz.app",
                    purchaseTimeMillis = 1000L,
                    originalJson = """{"productId":"BUY_COINS5","purchaseToken":"tok_unv_01"}""",
                    signature = "sig_unv_01",
                    token = "tok_unv_01",
                    challenge = "bsz_ch_expired_unv",
                    createdAtEpochMillis = 1000L
                )
            )
        )
        api.nextVerifyFailure = ServerApiResult.Failure(ServerErrorCategory.CHALLENGE_INVALID, 409, "CHALLENGE_EXPIRED")
        api.nextRecoveryFailure = ServerApiResult.Failure(
            ServerErrorCategory.REJECTED_BY_SERVER,
            403,
            "RECOVERY_OWNERSHIP_UNVERIFIABLE"
        )

        val res1 = initRepo.retryPendingPurchases()
        assertTrue(res1 is WalletPurchaseUiState.PendingRetry)
        assertEquals(1, store.readPendingPurchases().size)
        assertTrue(billing.consumeCalls.isEmpty())

        api.nextRecoveryFailure = ServerApiResult.Failure(
            ServerErrorCategory.SERVER_UNAVAILABLE,
            503,
            "MYKET_API_UNAVAILABLE"
        )
        val res2 = initRepo.retryPendingPurchases()
        assertTrue(res2 is WalletPurchaseUiState.PendingRetry)
        assertEquals(1, store.readPendingPurchases().size)
        assertTrue(billing.consumeCalls.isEmpty())
    }

    @Test
    fun `durable build finalization queue survives process restart for both COMPLETE and CANCEL with deterministic keys`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val billing = FakeBillingGateway()
        val repoBeforeDeath = WalletRepository(api, store, billing, isOnline = { true })
        repoBeforeDeath.initializeOrRefreshOnStartup()

        // Reserve & fail COMPLETE due to network timeout.
        val rComplete = repoBeforeDeath.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        api.nextCompleteFailure = ServerApiResult.Failure(ServerErrorCategory.TIMEOUT, null, "TIMEOUT")
        assertFalse(repoBeforeDeath.completeBuildAuthorization(rComplete.reservation.reservationId, projectId = 7L, apkOutputPath = "/tmp/app.apk"))
        assertEquals(1, store.readPendingBuildFinalizations().size)
        assertEquals("cmp_${rComplete.reservation.reservationId}", api.lastCompleteKey)

        // Simulate process restart with a brand-new WalletRepository sharing the same persistent store.
        api.nextCompleteFailure = null
        val repoAfterRestart = WalletRepository(api, store, billing, isOnline = { true })
        repoAfterRestart.initializeOrRefreshOnStartup()

        assertTrue(store.readPendingBuildFinalizations().isEmpty())
        assertEquals(2, api.completeCalls)
        assertEquals("cmp_${rComplete.reservation.reservationId}", api.lastCompleteKey)
        assertEquals(2, repoAfterRestart.account.value.coinBalance)
        assertEquals(0, repoAfterRestart.account.value.reservedBalance)

        // Now verify durable CANCEL refunds cleanly after restart.
        val rCancel = repoAfterRestart.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        api.nextCancelFailure = ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503, "SERVICE_UNAVAILABLE")
        assertFalse(repoAfterRestart.cancelBuildAuthorization(rCancel.reservation.reservationId, projectId = 8L))
        assertEquals(1, store.readPendingBuildFinalizations().size)
        assertEquals("cxl_${rCancel.reservation.reservationId}", api.lastCancelKey)

        api.nextCancelFailure = null
        val repoAfterRestart2 = WalletRepository(api, store, billing, isOnline = { true })
        repoAfterRestart2.initializeOrRefreshOnStartup()

        assertTrue(store.readPendingBuildFinalizations().isEmpty())
        assertEquals(2, api.cancelCalls)
        assertEquals("cxl_${rCancel.reservation.reservationId}", api.lastCancelKey)
        assertEquals(2, repoAfterRestart2.account.value.coinBalance)
        assertEquals(0, repoAfterRestart2.account.value.reservedBalance)
    }

    @Test
    fun `pending build finalization blocks new build reservations until flushed`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        val r1 = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        api.nextCompleteFailure = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET, null, "OFFLINE")
        assertFalse(repo.completeBuildAuthorization(r1.reservation.reservationId))
        assertEquals(1, store.readPendingBuildFinalizations().size)

        val blocked = repo.reserveBuildAuthorization()
        assertTrue(blocked is BuildAuthorizationOutcome.Error)
        assertEquals(1, api.reserveCalls) // MUST NOT call reserveBuild while finalization is pending!
    }

    @Test
    fun `expired reservation during pending COMPLETE clears queue, notifies user, refreshes wallet, and never cancels`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        val r1 = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        // Simulate server already expired & refunded the reservation while client was offline.
        api.coinBalance = 3
        api.reservedBalance = 0
        api.nextCompleteFailure = ServerApiResult.Failure(
            ServerErrorCategory.REJECTED_BY_SERVER,
            409,
            "RESERVATION_EXPIRED"
        )

        val finalized = repo.completeBuildAuthorization(r1.reservation.reservationId, projectId = 12L, apkOutputPath = "/tmp/kept.apk")
        assertTrue(finalized)
        assertTrue(store.readPendingBuildFinalizations().isEmpty())
        assertEquals(0, api.cancelCalls)
        assertEquals(3, repo.account.value.coinBalance)
        assertNotNull(repo.buildFinalizationNotice.value)
        assertTrue(repo.buildFinalizationNotice.value!!.contains("APK"))
    }

    @Test
    fun `queued COMPLETE is never overwritten by a later CANCEL for the same reservation`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        val r1 = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        api.nextCompleteFailure = ServerApiResult.Failure(ServerErrorCategory.TIMEOUT, null, "TIMEOUT")
        assertFalse(repo.completeBuildAuthorization(r1.reservation.reservationId, apkOutputPath = "/tmp/success.apk"))

        // Attempt to cancel the same reservation afterwards: MUST keep COMPLETE outcome and never call cancelBuild.
        assertFalse(repo.cancelBuildAuthorization(r1.reservation.reservationId))
        val queued = store.readPendingBuildFinalizations()
        assertEquals(1, queued.size)
        assertEquals(BuildFinalizationOutcome.COMPLETE, queued.first().outcome)
        assertEquals("cmp_${r1.reservation.reservationId}", queued.first().idempotencyKey)
        assertEquals(0, api.cancelCalls)
    }

    @Test
    fun `DataStoreWalletSessionStore encrypts pending build finalization queue with AES-256-GCM and fails closed on wrong key`() = runBlocking {
        fun makeJvmAesGcmCipher(alias: String): EntitlementCipher {
            val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()
            return object : EntitlementCipher {
                override fun encrypt(plainBytes: ByteArray): EncryptedPayload {
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    c.init(Cipher.ENCRYPT_MODE, key)
                    return EncryptedPayload(
                        ivBase64 = Base64.encodeToString(c.iv, Base64.NO_WRAP),
                        ciphertextBase64 = Base64.encodeToString(c.doFinal(plainBytes), Base64.NO_WRAP),
                        keyAlias = alias
                    )
                }
                override fun decrypt(payload: EncryptedPayload): ByteArray {
                    val c = Cipher.getInstance("AES/GCM/NoPadding")
                    val iv = Base64.decode(payload.ivBase64, Base64.NO_WRAP)
                    val ct = Base64.decode(payload.ciphertextBase64, Base64.NO_WRAP)
                    c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, iv))
                    return c.doFinal(ct)
                }
            }
        }

        val ctx = RuntimeEnvironment.getApplication()
        val cipher = makeJvmAesGcmCipher("test_wallet_aes256_gcm")
        val store = DataStoreWalletSessionStore(ctx, cipher)
        val entry = PendingBuildFinalization(
            reservationId = "res_0123456789abcdef",
            idempotencyKey = "cmp_res_0123456789abcdef",
            outcome = BuildFinalizationOutcome.COMPLETE,
            projectId = 42L,
            apkOutputPath = "/data/user/0/com.barnamehsaz.app/files/out_app.apk",
            expiresAtIso = "2027-01-01T00:15:00Z",
            createdAtEpochMillis = 1767225600000L,
            attemptCount = 2,
            lastErrorCode = "TIMEOUT"
        )

        store.savePendingBuildFinalizations(listOf(entry))

        // Confirm raw DataStore file on disk does NOT contain plaintext reservationId or APK path.
        val dsFile = File(ctx.filesDir, "datastore/barnamehsaz_wallet_session_secure.preferences_pb")
        assertTrue("Expected DataStore file to exist on disk", dsFile.exists())
        val rawBytesText = dsFile.readBytes().toString(Charsets.ISO_8859_1)
        assertFalse("Plaintext reservationId must NOT be stored", rawBytesText.contains("res_0123456789abcdef"))
        assertFalse("Plaintext APK path must NOT be stored", rawBytesText.contains("out_app.apk"))

        // Round-trip via a fresh DataStoreWalletSessionStore sharing the same cipher key (process restart).
        val restartedStore = DataStoreWalletSessionStore(ctx, cipher)
        val loaded = restartedStore.readPendingBuildFinalizations()
        assertEquals(1, loaded.size)
        assertEquals(entry, loaded.first())
        assertFalse(loaded.first().toString().contains("res_0123456789abcdef"))

        // Wrong/tampered key MUST fail closed (emptyList) rather than crashing or returning plaintext.
        val wrongKeyStore = DataStoreWalletSessionStore(ctx, makeJvmAesGcmCipher("wrong_key"))
        assertTrue(wrongKeyStore.readPendingBuildFinalizations().isEmpty())

        // Clearing queue removes persisted entries cleanly.
        restartedStore.savePendingBuildFinalizations(emptyList())
        assertTrue(restartedStore.readPendingBuildFinalizations().isEmpty())
    }

    @Test
    fun `generated APK file on disk is preserved during offline finalization outage and RESERVATION_EXPIRED`() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        val tempApk = File(ctx.cacheDir, "phase1021_preserved_${System.nanoTime()}.apk")
        tempApk.writeText("fake-apk-binary-content-for-preservation-check")
        try {
            val store = InMemorySessionStore()
            val api = FakeWalletBackendApi()
            val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })
            repo.initializeOrRefreshOnStartup()

            val r1 = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
            api.nextCompleteFailure = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET, null, "OFFLINE")
            assertFalse(
                repo.completeBuildAuthorization(
                    reservationId = r1.reservation.reservationId,
                    projectId = 99L,
                    apkOutputPath = tempApk.absolutePath
                )
            )
            assertTrue("APK file must survive offline outage", tempApk.exists())
            assertEquals("fake-apk-binary-content-for-preservation-check", tempApk.readText())

            // Next retry gets 409 RESERVATION_EXPIRED: queue clears, notice appears, APK still intact.
            api.nextCompleteFailure = ServerApiResult.Failure(
                ServerErrorCategory.REJECTED_BY_SERVER,
                409,
                "RESERVATION_EXPIRED"
            )
            assertTrue(repo.flushPendingBuildFinalizations())
            assertTrue("APK file must survive RESERVATION_EXPIRED", tempApk.exists())
            assertNotNull(repo.buildFinalizationNotice.value)
        } finally {
            tempApk.delete()
        }
    }

    @Test
    fun `debug BuildConfig injects development Worker URL cleanly and allows wallet ops without legacy VIP public keys`() {
        val url = BuildConfig.VIP_BACKEND_URL
        assertEquals("https://barnamehsaz-vip-worker-dev.karimimostafa414.workers.dev", url)
        val cfg = com.example.billing.VipBackendConfig(
            baseUrl = url,
            trustedPublicKeys = com.example.billing.VipBackendConfig.parseTrustedPublicKeysJson(
                BuildConfig.VIP_ENTITLEMENT_PUBLIC_KEYS_JSON
            ),
            requireServerVerification = true
        )
        assertTrue("Expected HTTPS development Worker URL to be valid", cfg.isValidBaseUrl)
        val walletApi = com.example.billing.CloudflareWalletBackendApi(cfg, com.example.billing.SecureHttpClient())
        assertTrue("Wallet API must work with VIP_BACKEND_URL even without legacy VIP public keys", walletApi.isConfigured)
    }

    @Test
    fun `refreshWallet and recoverAccount always return exact Persian offline message on network, timeout, or 5xx errors`() = runBlocking {
        val store = InMemorySessionStore()
        val api = FakeWalletBackendApi()
        val repo = WalletRepository(api, store, FakeBillingGateway(), isOnline = { true })
        repo.initializeOrRefreshOnStartup()

        val failingApi = object : WalletBackendApi by api {
            var nextError: ServerApiResult.Failure =
                ServerApiResult.Failure(ServerErrorCategory.TIMEOUT, null, null, "Connection or read timed out")
            override suspend fun getWallet(authToken: String): ServerApiResult<WalletAccountInfo> = nextError
            override suspend fun recoverAccount(
                recoveryCode: String,
                optionalUserId: String?
            ): ServerApiResult<AccountRecoveryResult> = nextError
        }
        val failingRepo = WalletRepository(failingApi, store, FakeBillingGateway(), isOnline = { true })

        for (cat in listOf(ServerErrorCategory.NO_INTERNET, ServerErrorCategory.TIMEOUT, ServerErrorCategory.SERVER_UNAVAILABLE)) {
            failingApi.nextError = ServerApiResult.Failure(cat, if (cat == ServerErrorCategory.SERVER_UNAVAILABLE) 503 else null, null, "RawEnglishError")
            val rWallet = failingRepo.refreshWallet() as ServerApiResult.Failure
            assertEquals("خطا در اتصال به اینترنت", rWallet.message)
            val rRecover = failingRepo.recoverAccount("BSZ-AAAA-BBBB-CCCC-DDDD-EEEE") as ServerApiResult.Failure
            assertEquals("خطا در اتصال به اینترنت", rRecover.message)
        }
    }
}
