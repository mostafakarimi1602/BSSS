package com.example

import android.app.Activity
import android.content.Context
import android.util.Base64
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.apk.ApkOutputExporter
import com.example.apk.BuildConfigSpec
import com.example.apk.RuntimeProjectSerializer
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
import com.example.billing.BuildAuthorizationVerifier
import com.example.billing.BuildFinalizationOutcome
import com.example.billing.BuildFinalizeResult
import com.example.billing.BuildReservationResult
import com.example.billing.ChallengeResponse
import com.example.billing.CloudflareWalletBackendApi
import com.example.billing.HttpClientTransport
import com.example.billing.HttpExecutionResult
import com.example.billing.HttpResponseData
import com.example.billing.MSG_BUILD_OFFLINE_ERROR
import com.example.billing.MSG_OFFLINE_ERROR
import com.example.billing.PendingBuildFinalization
import com.example.billing.PendingWalletPurchase
import com.example.billing.RecoveryChallengeResponse
import com.example.billing.SERVER_SIGNATURE_ALGORITHM
import com.example.billing.ServerApiResult
import com.example.billing.ServerErrorCategory
import com.example.billing.SignedBuildAuthorization
import com.example.billing.StoredWalletSession
import com.example.billing.SubscriptionStatus
import com.example.billing.VipBackendConfig
import com.example.billing.WalletAccountInfo
import com.example.billing.WalletBackendApi
import com.example.billing.WalletPurchaseUiState
import com.example.billing.WalletPurchaseVerifyResult
import com.example.billing.WalletRepository
import com.example.billing.WalletSessionStore
import com.example.billing.WalletStartupState
import com.example.billing.WalletTransactionsPage
import com.example.data.CreateProjectRequest
import com.example.data.LocalProjectRepository
import com.example.data.ProjectOperationResult
import com.example.data.UpdateProjectRequest
import com.example.models.ProjectIconKey
import com.example.models.ProjectIconType
import com.example.storage.AppDatabase
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.time.Instant

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class OfflineFirstArchitectureTest {

    private class InMemorySessionStore : WalletSessionStore {
        var session: StoredWalletSession? = null
        var pendingPurchases: List<PendingWalletPurchase> = emptyList()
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
        override suspend fun readPendingPurchases(): List<PendingWalletPurchase> = pendingPurchases
        override suspend fun savePendingPurchases(items: List<PendingWalletPurchase>) {
            pendingPurchases = items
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

    private class RecordingBillingGateway : BillingGateway {
        private val state = MutableStateFlow(BillingConnectionState.DISCONNECTED)
        override val connectionState: StateFlow<BillingConnectionState> = state
        var launchPurchaseCount = 0

        override suspend fun connect(): BillingOperationResult<Unit> = BillingOperationResult.Success(Unit)
        override suspend fun queryProductDetails(sku: String): BillingOperationResult<BillingProductDetails?> =
            BillingOperationResult.Success(null)
        override suspend fun queryOwnedPurchase(sku: String): BillingOperationResult<BillingPurchaseRecord?> =
            BillingOperationResult.Success(null)
        override suspend fun queryProductDetailsBatch(
            inappSkus: List<String>,
            subsSkus: List<String>
        ): BillingOperationResult<Map<String, BillingProductDetails>> = BillingOperationResult.Success(emptyMap())
        override suspend fun queryOwnedPurchases(
            inappSkus: List<String>,
            subsSkus: List<String>
        ): BillingOperationResult<List<BillingPurchaseRecord>> = BillingOperationResult.Success(emptyList())
        override suspend fun launchPurchase(
            activity: Activity,
            sku: String,
            developerPayload: String
        ): BillingOperationResult<BillingPurchaseRecord> {
            launchPurchaseCount++
            return BillingOperationResult.Failure(BillingFailureReason.CANCELLED)
        }
        override suspend fun launchSubscriptionPurchase(
            activity: Activity,
            sku: String,
            developerPayload: String
        ): BillingOperationResult<BillingPurchaseRecord> =
            BillingOperationResult.Failure(BillingFailureReason.PRODUCT_UNAVAILABLE)
        override suspend fun consumePurchase(record: BillingPurchaseRecord): BillingOperationResult<Unit> =
            BillingOperationResult.Success(Unit)
        override fun release() {}
    }

    private class ConfigurableBackendApi : WalletBackendApi {
        override var isConfigured: Boolean = true
        var coinBalance = 3
        var reservedBalance = 0
        var subActive = false
        var reserveCalls = 0
        var completeCalls = 0
        var cancelCalls = 0
        var nextReservationAuth: SignedBuildAuthorization? = null
        var nextCompleteFailure: ServerApiResult.Failure? = null

        private fun accountSnapshot() = WalletAccountInfo(
            userId = "usr_offline_test_01",
            coinBalance = coinBalance,
            reservedBalance = reservedBalance,
            subscriptionStatus = if (subActive) SubscriptionStatus.ACTIVE else SubscriptionStatus.NONE,
            unlimitedBuilds = subActive
        )

        override suspend fun createAnonymousAccount(): ServerApiResult<AnonymousAccountCreationResult> =
            ServerApiResult.Success(
                AnonymousAccountCreationResult(
                    account = accountSnapshot(),
                    authToken = "bsz_at_offline_test",
                    sessionExpiresAt = "2027-02-01T00:00:00Z",
                    recoveryCode = "BSZ-TEST-TEST-TEST-TEST-TEST"
                )
            )

        override suspend fun recoverAccount(
            recoveryCode: String,
            optionalUserId: String?
        ): ServerApiResult<AccountRecoveryResult> = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)

        override suspend fun getAccountMe(authToken: String): ServerApiResult<WalletAccountInfo> =
            ServerApiResult.Success(accountSnapshot())

        override suspend fun getWallet(authToken: String): ServerApiResult<WalletAccountInfo> =
            ServerApiResult.Success(accountSnapshot())

        override suspend fun getWalletTransactions(
            authToken: String,
            limit: Int,
            offset: Int
        ): ServerApiResult<WalletTransactionsPage> =
            ServerApiResult.Success(WalletTransactionsPage(0, limit, offset, emptyList()))

        override suspend fun requestChallenge(
            authToken: String?,
            productId: String?
        ): ServerApiResult<ChallengeResponse> = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)

        override suspend fun requestRecoveryChallenge(
            authToken: String,
            record: BillingPurchaseRecord
        ): ServerApiResult<RecoveryChallengeResponse> = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)

        override suspend fun verifyPurchase(
            authToken: String,
            record: BillingPurchaseRecord,
            challenge: String?
        ): ServerApiResult<WalletPurchaseVerifyResult> = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET)

        override suspend fun restorePurchase(
            authToken: String,
            record: BillingPurchaseRecord?,
            challenge: String?
        ): ServerApiResult<WalletAccountInfo> = ServerApiResult.Success(accountSnapshot())

        override suspend fun reserveBuild(
            authToken: String,
            idempotencyKey: String
        ): ServerApiResult<BuildReservationResult> {
            reserveCalls++
            if (!subActive && coinBalance < 1) {
                return ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, 402, "INSUFFICIENT_COINS")
            }
            val cost = if (subActive) 0 else 1
            if (cost == 1) {
                coinBalance -= 1
                reservedBalance += 1
            }
            return ServerApiResult.Success(
                BuildReservationResult(
                    reservationId = "res_signed_test_$reserveCalls",
                    authorizationType = if (subActive) "SUBSCRIPTION" else "COIN",
                    costCoins = cost,
                    expiresAt = Instant.now().plusSeconds(900).toString(),
                    coinBalance = coinBalance,
                    reservedBalance = reservedBalance,
                    alreadyExisted = false,
                    buildAuthorization = nextReservationAuth
                )
            )
        }

        override suspend fun completeBuild(
            authToken: String,
            reservationId: String,
            idempotencyKey: String
        ): ServerApiResult<BuildFinalizeResult> {
            nextCompleteFailure?.let { return it }
            completeCalls++
            if (reservedBalance > 0) reservedBalance -= 1
            return ServerApiResult.Success(
                BuildFinalizeResult(
                    reservationId = reservationId,
                    status = "COMPLETED",
                    refunded = false,
                    coinBalance = coinBalance,
                    reservedBalance = reservedBalance
                )
            )
        }

        override suspend fun cancelBuild(
            authToken: String,
            reservationId: String,
            idempotencyKey: String
        ): ServerApiResult<BuildFinalizeResult> {
            cancelCalls++
            if (reservedBalance > 0) {
                reservedBalance -= 1
                coinBalance += 1
            }
            return ServerApiResult.Success(
                BuildFinalizeResult(
                    reservationId = reservationId,
                    status = "CANCELLED",
                    refunded = true,
                    coinBalance = coinBalance,
                    reservedBalance = reservedBalance
                )
            )
        }
    }

    private fun generateEcKeyPair(): Pair<String, PrivateKey> {
        val kpg = KeyPairGenerator.getInstance("EC")
        kpg.initialize(ECGenParameterSpec("secp256r1"))
        val kp = kpg.generateKeyPair()
        val spkiB64 = Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)
        return spkiB64 to kp.private
    }

    private fun signAuthPayload(
        privateKey: PrivateKey,
        keyId: String,
        reservationId: String,
        userId: String,
        authType: String = "COIN",
        costCoins: Int = 1,
        expiresAt: String = Instant.now().plusSeconds(900).toString()
    ): SignedBuildAuthorization {
        val json = JSONObject().apply {
            put("schema_version", 1)
            put("reservation_id", reservationId)
            put("user_id", userId)
            put("authorization_type", authType)
            put("cost_coins", costCoins)
            put("issued_at", Instant.now().toString())
            put("expires_at", expiresAt)
            put("signature_algorithm", SERVER_SIGNATURE_ALGORITHM)
            put("key_id", keyId)
        }
        val payloadB64 = Base64.encodeToString(
            json.toString().toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        val sig = Signature.getInstance("SHA256withECDSA").run {
            initSign(privateKey)
            update(payloadB64.toByteArray(Charsets.UTF_8))
            sign()
        }
        val sigB64 = Base64.encodeToString(sig, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)
        return SignedBuildAuthorization(
            payloadB64 = payloadB64,
            signatureB64Url = sigB64,
            signatureAlgorithm = SERVER_SIGNATURE_ALGORITHM,
            keyId = keyId
        )
    }

    @Test
    fun `offline startup loads cached account marked non-authoritative and refreshes cleanly when online`() = runBlocking {
        val store = InMemorySessionStore()
        store.session = StoredWalletSession("usr_offline_test_01", "bsz_at_offline_test", "2027-02-01T00:00:00Z", true)
        store.cachedAccount = WalletAccountInfo(
            userId = "usr_offline_test_01",
            coinBalance = 9,
            subscriptionStatus = SubscriptionStatus.ACTIVE,
            unlimitedBuilds = true,
            isBalanceCachedOffline = false
        )
        val api = ConfigurableBackendApi().apply { coinBalance = 2; subActive = false }
        var online = false
        val repo = WalletRepository(api, store, RecordingBillingGateway(), isOnline = { online })

        val offlineState = repo.initializeOrRefreshOnStartup()
        assertTrue(offlineState is WalletStartupState.OfflineError)
        assertEquals(MSG_OFFLINE_ERROR, (offlineState as WalletStartupState.OfflineError).message)
        assertEquals("خطا در اتصال به اینترنت", offlineState.message)
        // Cached balance is visible for display ONLY and explicitly flagged as non-authoritative.
        assertEquals(9, repo.account.value.coinBalance)
        assertTrue(repo.account.value.isBalanceCachedOffline)
        assertTrue(repo.isBalanceCachedOffline.value)
        assertFalse("Cached balance must never grant build capability offline", repo.account.value.canStartBuild)
        assertFalse("Cached subscription must not appear authoritative offline", repo.account.value.hasActiveSubscription)

        // When connectivity returns, server state replaces cached state authoritatively.
        online = true
        val onlineState = repo.initializeOrRefreshOnStartup()
        assertTrue(onlineState is WalletStartupState.Ready)
        assertEquals(2, repo.account.value.coinBalance)
        assertFalse(repo.account.value.isBalanceCachedOffline)
        assertFalse(repo.isBalanceCachedOffline.value)
        assertTrue(repo.account.value.canStartBuild)
    }

    @Test
    fun `offline build authorization rejects cached coins and explains online wallet requirement`() = runBlocking {
        val store = InMemorySessionStore()
        store.session = StoredWalletSession("usr_offline_test_01", "bsz_at_offline_test", "2027-02-01T00:00:00Z", true)
        store.cachedAccount = WalletAccountInfo(
            userId = "usr_offline_test_01",
            coinBalance = 15,
            subscriptionStatus = SubscriptionStatus.ACTIVE,
            unlimitedBuilds = true
        )
        val api = ConfigurableBackendApi()
        val repo = WalletRepository(api, store, RecordingBillingGateway(), isOnline = { false })

        repo.initializeOrRefreshOnStartup()
        val outcome = repo.reserveBuildAuthorization()
        assertTrue(outcome is BuildAuthorizationOutcome.Offline)
        val msg = (outcome as BuildAuthorizationOutcome.Offline).message
        assertEquals(MSG_BUILD_OFFLINE_ERROR, msg)
        assertTrue(msg.contains("خطا در اتصال به اینترنت"))
        assertTrue(msg.contains("مجوز ساخت APK"))
        assertEquals(0, api.reserveCalls)
    }

    @Test
    fun `unconfigured backend emits non-blocking ServiceError on startup and rejects online build cleanly`() = runBlocking {
        val api = ConfigurableBackendApi().apply { isConfigured = false }
        val repo = WalletRepository(api, InMemorySessionStore(), RecordingBillingGateway(), isOnline = { true })

        val state = repo.initializeOrRefreshOnStartup()
        assertTrue(state is WalletStartupState.ServiceError)

        val buildOutcome = repo.reserveBuildAuthorization()
        assertTrue(buildOutcome is BuildAuthorizationOutcome.Error)
        assertEquals(0, api.reserveCalls)
    }

    @Test
    fun `signed build_authorization ECDSA P-256 verification enforces valid signature, claims, and expiry`() = runBlocking {
        val (pubSpki, privKey) = generateEcKeyPair()
        val verifier = BuildAuthorizationVerifier(mapOf("dev_k1" to pubSpki))
        val store = InMemorySessionStore()
        val api = ConfigurableBackendApi()
        val repo = WalletRepository(
            backendApi = api,
            sessionStore = store,
            billingGateway = RecordingBillingGateway(),
            isOnline = { true },
            buildAuthorizationVerifier = verifier
        )
        repo.initializeOrRefreshOnStartup()

        // 1. Missing signature when trusted key configured -> FAIL CLOSED and cancel reservation.
        api.nextReservationAuth = null
        val missingRes = repo.reserveBuildAuthorization()
        assertTrue(missingRes is BuildAuthorizationOutcome.Error)
        assertEquals(1, api.cancelCalls)

        // 2. Wrong user_id -> FAIL CLOSED and cancel reservation.
        api.nextReservationAuth = signAuthPayload(
            privateKey = privKey,
            keyId = "dev_k1",
            reservationId = "res_signed_test_2",
            userId = "usr_attacker_999"
        )
        val wrongUser = repo.reserveBuildAuthorization()
        assertTrue(wrongUser is BuildAuthorizationOutcome.Error)
        assertEquals(2, api.cancelCalls)

        // 3. Expired timestamp -> FAIL CLOSED and cancel reservation.
        api.nextReservationAuth = signAuthPayload(
            privateKey = privKey,
            keyId = "dev_k1",
            reservationId = "res_signed_test_3",
            userId = "usr_offline_test_01",
            expiresAt = Instant.now().minusSeconds(60).toString()
        )
        val expired = repo.reserveBuildAuthorization()
        assertTrue(expired is BuildAuthorizationOutcome.Error)
        assertEquals(3, api.cancelCalls)

        // 4. Tampered payload -> FAIL CLOSED and cancel reservation.
        val validForTamper = signAuthPayload(
            privateKey = privKey,
            keyId = "dev_k1",
            reservationId = "res_signed_test_4",
            userId = "usr_offline_test_01"
        )
        val tamperedPayload = Base64.encodeToString(
            """{"schema_version":1,"reservation_id":"res_signed_test_4","user_id":"usr_offline_test_01","authorization_type":"SUBSCRIPTION","cost_coins":0}"""
                .toByteArray(Charsets.UTF_8),
            Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        )
        api.nextReservationAuth = validForTamper.copy(payloadB64 = tamperedPayload)
        val tampered = repo.reserveBuildAuthorization()
        assertTrue(tampered is BuildAuthorizationOutcome.Error)
        assertEquals(4, api.cancelCalls)

        // 5. Valid signed envelope -> AUTHORIZED!
        api.nextReservationAuth = signAuthPayload(
            privateKey = privKey,
            keyId = "dev_k1",
            reservationId = "res_signed_test_5",
            userId = "usr_offline_test_01"
        )
        val validOutcome = repo.reserveBuildAuthorization()
        assertTrue(validOutcome is BuildAuthorizationOutcome.Authorized)
        assertEquals(2, repo.account.value.coinBalance)
        assertFalse(repo.account.value.isBalanceCachedOffline)
    }

    @Test
    fun `disconnect during local build queues completion durably and completes once when online`() = runBlocking {
        val store = InMemorySessionStore()
        val api = ConfigurableBackendApi()
        var online = true
        val repo = WalletRepository(api, store, RecordingBillingGateway(), isOnline = { online })
        repo.initializeOrRefreshOnStartup()

        // Reserve online before disconnecting.
        val res = repo.reserveBuildAuthorization() as BuildAuthorizationOutcome.Authorized
        assertEquals(1, api.reserveCalls)
        assertEquals(2, api.coinBalance)
        assertEquals(1, api.reservedBalance)

        // Internet drops during local compilation; build still finishes locally and queues COMPLETE.
        online = false
        api.nextCompleteFailure = ServerApiResult.Failure(ServerErrorCategory.NO_INTERNET, null, "OFFLINE")
        val immediateFinalize = repo.completeBuildAuthorization(
            reservationId = res.reservation.reservationId,
            projectId = 7L,
            apkOutputPath = "/tmp/offline_built.apk"
        )
        assertFalse(immediateFinalize)
        assertEquals(1, store.readPendingBuildFinalizations().size)
        assertEquals(BuildFinalizationOutcome.COMPLETE, store.readPendingBuildFinalizations().first().outcome)
        assertEquals("cmp_${res.reservation.reservationId}", store.readPendingBuildFinalizations().first().idempotencyKey)

        // Duplicate reservation MUST be blocked while completion is unresolved.
        online = true
        val blocked = repo.reserveBuildAuthorization()
        assertTrue(blocked is BuildAuthorizationOutcome.Error)
        assertEquals(1, api.reserveCalls)

        // Connectivity restores: pending completion flushes cleanly once; zero duplicate debit/refund!
        api.nextCompleteFailure = null
        val flushed = repo.flushPendingBuildFinalizations()
        assertTrue(flushed)
        assertTrue(store.readPendingBuildFinalizations().isEmpty())
        assertEquals(1, api.completeCalls)
        assertEquals(0, api.cancelCalls)
        assertEquals(2, api.coinBalance)
        assertEquals(0, api.reservedBalance)
    }

    @Test
    fun `offline Myket purchase rejects with exact Persian offline message without launching billing`() = runBlocking {
        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val billing = RecordingBillingGateway()
        val repo = WalletRepository(ConfigurableBackendApi(), InMemorySessionStore(), billing, isOnline = { false })

        val result = repo.purchaseProduct(activity, BarnamehSazProduct.COINS_5)
        assertTrue(result is WalletPurchaseUiState.Error)
        assertEquals(MSG_OFFLINE_ERROR, (result as WalletPurchaseUiState.Error).message)
        assertEquals(0, billing.launchPurchaseCount)
    }

    @Test
    fun `reserveBuild payload contains zero project data and parses signed build_authorization`() = runBlocking {
        var capturedBody: String? = null
        var capturedUrl: String? = null
        val fakeTransport = object : HttpClientTransport {
            override suspend fun execute(
                url: String,
                method: String,
                headers: Map<String, String>,
                jsonBody: String?
            ): HttpExecutionResult {
                capturedUrl = url
                capturedBody = jsonBody
                return HttpExecutionResult.Response(
                    HttpResponseData(
                        statusCode = 200,
                        body = """
                            {
                              "ok": true,
                              "reservation_id": "res_abc_123",
                              "authorization_type": "COIN",
                              "cost_coins": 1,
                              "expires_at": "2027-01-02T00:00:00Z",
                              "coin_balance": 2,
                              "reserved_balance": 1,
                              "already_existed": false,
                              "build_authorization": {
                                "payload_b64": "eyJzY2hlbWFfdmVyc2lvbiI6MX0",
                                "signature": "MEUCIQDummySig",
                                "signature_algorithm": "ECDSA_P256_SHA256",
                                "key_id": "dev_k1"
                              }
                            }
                        """.trimIndent()
                    )
                )
            }
        }
        val api = CloudflareWalletBackendApi(
            config = VipBackendConfig("https://example.workers.dev", emptyMap(), true),
            httpClient = fakeTransport
        )
        val res = api.reserveBuild("bsz_at_token", "bld_idem_1") as ServerApiResult.Success
        assertEquals("https://example.workers.dev/v1/build/reserve", capturedUrl)
        val parsedReq = JSONObject(capturedBody!!)
        assertEquals(listOf("idempotency_key"), parsedReq.keys().asSequence().toList())
        assertNotNull(res.data.buildAuthorization)
        assertEquals("dev_k1", res.data.buildAuthorization!!.keyId)
        assertEquals("ECDSA_P256_SHA256", res.data.buildAuthorization!!.signatureAlgorithm)
    }

    @Test
    fun `projects create edit persist across database reopen and serialize for offline preview without internet`() = runBlocking {
        val ctx: Context = ApplicationProvider.getApplicationContext()
        val dbName = "offline_first_persistence_${System.nanoTime()}.db"
        val fileStorage = ProjectFileStorage(ctx)
        val mediaStorage = ProjectMediaStorage(ctx, fileStorage)

        var db = Room.databaseBuilder(ctx, AppDatabase::class.java, dbName)
            .allowMainThreadQueries()
            .build()
        try {
            val repo = LocalProjectRepository(db, db.projectDao(), fileStorage)
            val created = repo.createProject(
                CreateProjectRequest(
                    name = "برنامه آفلاین",
                    packageName = "com.example.offlineapp",
                    iconKey = ProjectIconKey.BLOCKS,
                    iconType = ProjectIconType.PRESET,
                    adaptiveBgHex = "#1E3A8A"
                )
            )
            assertTrue(created is ProjectOperationResult.Success)
            val project = (created as ProjectOperationResult.Success).data

            val updated = repo.updateProject(
                UpdateProjectRequest(
                    projectId = project.id,
                    name = "برنامه آفلاین ویرایش‌شده",
                    packageName = "com.example.offlineapp",
                    iconKey = ProjectIconKey.BLOCKS,
                    iconType = ProjectIconType.PRESET,
                    adaptiveBgHex = "#0F766E",
                    iconChanged = false
                )
            )
            assertTrue(updated is ProjectOperationResult.Success)
            db.close()

            // Reopen database cleanly to prove durability across app restarts offline.
            db = Room.databaseBuilder(ctx, AppDatabase::class.java, dbName)
                .allowMainThreadQueries()
                .build()
            val reloadedRepo = LocalProjectRepository(db, db.projectDao(), fileStorage)
            val allProjects = reloadedRepo.observeProjects().first()
            assertEquals(1, allProjects.size)
            assertEquals("برنامه آفلاین ویرایش‌شده", allProjects.first().name)

            // Verify offline preview serialization works locally with zero network calls.
            val serialized = RuntimeProjectSerializer.serialize(
                project = allProjects.first(),
                config = BuildConfigSpec(
                    projectId = allProjects.first().id,
                    appName = allProjects.first().name,
                    packageName = allProjects.first().packageName,
                    versionName = "1.0.0",
                    versionCode = 1
                ),
                pages = emptyList(),
                buttons = emptyList(),
                lists = emptyList(),
                actions = emptyList(),
                mediaStorage = mediaStorage
            )
            assertTrue(serialized.jsonText.contains("com.example.offlineapp"))
            assertEquals("Download/Barnameh Saz", ApkOutputExporter(ctx).getPublicFolderDisplayName())
        } finally {
            db.close()
            ctx.deleteDatabase(dbName)
            File(ctx.filesDir, ProjectFileStorage.PROJECTS_DIR_NAME).deleteRecursively()
            File(ctx.cacheDir, ProjectFileStorage.STAGING_DIR_NAME).deleteRecursively()
        }
    }
}
