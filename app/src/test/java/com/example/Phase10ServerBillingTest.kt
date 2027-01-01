package com.example

import android.app.Activity
import android.util.Base64
import com.example.billing.BARNAMEHSAZ_VIP_SKU
import com.example.billing.BillingConfiguration
import com.example.billing.BillingConnectionState
import com.example.billing.BillingGateway
import com.example.billing.BillingOperationResult
import com.example.billing.BillingProductDetails
import com.example.billing.BillingPurchaseRecord
import com.example.billing.ChallengeResponse
import com.example.billing.CloudflareVipBackendApi
import com.example.billing.EncryptedPayload
import com.example.billing.EntitlementCipher
import com.example.billing.EntitlementRepository
import com.example.billing.EntitlementSignatureCheckResult
import com.example.billing.EntitlementStatus
import com.example.billing.EntitlementStorage
import com.example.billing.ExportGateDecision
import com.example.billing.HttpClientTransport
import com.example.billing.HttpExecutionResult
import com.example.billing.HttpResponseData
import com.example.billing.KeystoreUnavailableException
import com.example.billing.MYKET_ITEM_TYPE_INAPP
import com.example.billing.MyketBillingRepository
import com.example.billing.MyketPurchaseVerifier
import com.example.billing.ProtectedEntitlementCodec
import com.example.billing.PurchaseSignatureVerifier
import com.example.billing.PurchaseState
import com.example.billing.SERVER_SIGNATURE_ALGORITHM
import com.example.billing.SecureHttpClient
import com.example.billing.ServerApiResult
import com.example.billing.ServerEntitlementStatusResponse
import com.example.billing.ServerEntitlementVerifier
import com.example.billing.ServerErrorCategory
import com.example.billing.ServerVerifyResponse
import com.example.billing.SignedEntitlementEnvelope
import com.example.billing.VipBackendApi
import com.example.billing.VipBackendConfig
import com.example.billing.VipBackendRepository
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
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
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.Signature
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase10ServerBillingTest {

    private companion object {
        const val APP_PACKAGE = "com.barnamehsaz.app"
        const val KEY_ID_1 = "bsz-k1"
        const val KEY_ID_2 = "bsz-k2"
        const val TEST_BACKEND_URL = "https://billing.barnamehsaz.example"
    }

    private class InMemoryFullEntitlementStorage : EntitlementStorage {
        var vipEnvelope: String? = null
        var serverEnvelope: String? = null
        var pendingEnvelope: String? = null
        var freeEnvelope: String? = null

        override suspend fun readVipEnvelope(): String? = vipEnvelope
        override suspend fun writeVipEnvelope(envelopeJson: String) { vipEnvelope = envelopeJson }
        override suspend fun clearVipEnvelope() { vipEnvelope = null }

        override suspend fun readFreeExportEnvelope(): String? = freeEnvelope
        override suspend fun writeFreeExportEnvelope(envelopeJson: String) { freeEnvelope = envelopeJson }

        override suspend fun readServerEntitlementEnvelope(): String? = serverEnvelope
        override suspend fun writeServerEntitlementEnvelope(envelopeJson: String) { serverEnvelope = envelopeJson }
        override suspend fun clearServerEntitlementEnvelope() { serverEnvelope = null }

        override suspend fun readPendingPurchaseEnvelope(): String? = pendingEnvelope
        override suspend fun writePendingPurchaseEnvelope(envelopeJson: String) { pendingEnvelope = envelopeJson }
        override suspend fun clearPendingPurchaseEnvelope() { pendingEnvelope = null }
    }

    private class SoftwareAesGcmCipher(
        private val keyAlias: String = "phase10_test_alias"
    ) : EntitlementCipher {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        override fun encrypt(plainBytes: ByteArray): EncryptedPayload {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return EncryptedPayload(
                ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
                ciphertextBase64 = Base64.encodeToString(cipher.doFinal(plainBytes), Base64.NO_WRAP),
                keyAlias = keyAlias
            )
        }

        override fun decrypt(payload: EncryptedPayload): ByteArray {
            if (payload.keyAlias != keyAlias) throw KeystoreUnavailableException("Alias mismatch")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, Base64.decode(payload.ivBase64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            return cipher.doFinal(Base64.decode(payload.ciphertextBase64, Base64.NO_WRAP))
        }
    }

    private class FakeBillingGateway(
        var ownedRecord: BillingPurchaseRecord? = null,
        var launchHandler: (String, String) -> BillingOperationResult<BillingPurchaseRecord> =
            { _, _ -> BillingOperationResult.Failure(com.example.billing.BillingFailureReason.UNKNOWN) }
    ) : BillingGateway {
        private val _connectionState = MutableStateFlow(BillingConnectionState.CONNECTED)
        override val connectionState: StateFlow<BillingConnectionState> = _connectionState.asStateFlow()
        var launchCount = 0

        override suspend fun connect(): BillingOperationResult<Unit> = BillingOperationResult.Success(Unit)

        override suspend fun queryProductDetails(sku: String): BillingOperationResult<BillingProductDetails?> =
            BillingOperationResult.Success(
                BillingProductDetails(
                    sku = BARNAMEHSAZ_VIP_SKU,
                    title = "برنامه‌ساز VIP",
                    description = "انتشار نامحدود",
                    price = "۴۹٬۰۰۰ تومان",
                    type = MYKET_ITEM_TYPE_INAPP
                )
            )

        override suspend fun queryOwnedPurchase(sku: String): BillingOperationResult<BillingPurchaseRecord?> =
            BillingOperationResult.Success(ownedRecord)

        override suspend fun launchPurchase(
            activity: Activity,
            sku: String,
            developerPayload: String
        ): BillingOperationResult<BillingPurchaseRecord> {
            launchCount++
            return launchHandler(sku, developerPayload)
        }

        override fun release() = Unit
    }

    private class FakeVipBackendApi : VipBackendApi {
        var challengeResult: ServerApiResult<ChallengeResponse> =
            ServerApiResult.Success(ChallengeResponse("bsz_ch_test_nonce_123456", "2030-01-01T00:00:00Z"))
        var verifyHandler: (BillingPurchaseRecord, String?) -> ServerApiResult<ServerVerifyResponse> =
            { _, _ -> ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503) }
        var restoreHandler: (BillingPurchaseRecord) -> ServerApiResult<ServerVerifyResponse> =
            { _ -> ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503) }
        var statusResult: ServerApiResult<ServerEntitlementStatusResponse> =
            ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503)

        var verifyCalls = 0
        var restoreCalls = 0

        override suspend fun requestChallenge(): ServerApiResult<ChallengeResponse> = challengeResult

        override suspend fun verifyPurchase(
            record: BillingPurchaseRecord,
            challenge: String?
        ): ServerApiResult<ServerVerifyResponse> {
            verifyCalls++
            return verifyHandler(record, challenge)
        }

        override suspend fun restorePurchase(
            record: BillingPurchaseRecord
        ): ServerApiResult<ServerVerifyResponse> {
            restoreCalls++
            return restoreHandler(record)
        }

        override suspend fun getEntitlementStatus(
            compactToken: String
        ): ServerApiResult<ServerEntitlementStatusResponse> = statusResult
    }

    private fun generateEcKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("EC").apply { initialize(256) }.generateKeyPair()

    private fun generateRsaKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun spkiBase64(keyPair: KeyPair): String =
        Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)

    private fun b64Url(bytes: ByteArray): String =
        Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING)

    private fun signEntitlement(
        keyPair: KeyPair,
        keyId: String = KEY_ID_1,
        packageName: String = APP_PACKAGE,
        productId: String = BARNAMEHSAZ_VIP_SKU,
        vipStatus: String = "ACTIVE",
        permanent: Boolean = true,
        entitlementId: String = "ent_1234567890abcdef"
    ): SignedEntitlementEnvelope {
        val payloadJson = JSONObject().apply {
            put("schema_version", 1)
            put("entitlement_id", entitlementId)
            put("package_name", packageName)
            put("product_id", productId)
            put("vip_status", vipStatus)
            put("issued_at", "2026-01-01T12:00:00Z")
            put("permanent", permanent)
            put("signature_algorithm", SERVER_SIGNATURE_ALGORITHM)
            put("key_id", keyId)
        }.toString()

        val payloadB64 = b64Url(payloadJson.toByteArray(Charsets.UTF_8))
        val sig = Signature.getInstance("SHA256withECDSA")
        sig.initSign(keyPair.private)
        sig.update(payloadB64.toByteArray(Charsets.UTF_8))
        val derSig = sig.sign()

        return SignedEntitlementEnvelope(
            payloadB64 = payloadB64,
            signatureB64Url = b64Url(derSig),
            signatureAlgorithm = SERVER_SIGNATURE_ALGORITHM,
            keyId = keyId
        )
    }

    private fun createSignedMyketPurchase(
        rsaKeyPair: KeyPair,
        payload: String,
        orderId: String = "MK-ORDER-987654",
        sku: String = BARNAMEHSAZ_VIP_SKU,
        packageName: String = APP_PACKAGE,
        purchaseState: Int = 0
    ): BillingPurchaseRecord {
        val originalJson = JSONObject().apply {
            put("orderId", orderId)
            put("packageName", packageName)
            put("productId", sku)
            put("purchaseTime", 1735689600000L)
            put("purchaseState", purchaseState)
            put("developerPayload", payload)
            put("purchaseToken", "tok_secret_${orderId}_never_stored")
        }.toString()
        val sig = Signature.getInstance("SHA1withRSA").apply {
            initSign(rsaKeyPair.private)
            update(originalJson.toByteArray(Charsets.UTF_8))
        }.sign()
        return BillingPurchaseRecord(
            sku = sku,
            itemType = MYKET_ITEM_TYPE_INAPP,
            orderId = orderId,
            packageName = packageName,
            purchaseTimeMillis = 1735689600000L,
            purchaseState = purchaseState,
            developerPayload = payload,
            originalJson = originalJson,
            signature = Base64.encodeToString(sig, Base64.NO_WRAP),
            token = "tok_secret_${orderId}_never_stored"
        )
    }

    private fun rsaSignatureVerifier(): PurchaseSignatureVerifier =
        PurchaseSignatureVerifier { base64PublicKey, signedData, signature ->
            try {
                val decodedKey = Base64.decode(base64PublicKey, Base64.DEFAULT)
                val pub = java.security.KeyFactory.getInstance("RSA")
                    .generatePublic(java.security.spec.X509EncodedKeySpec(decodedKey))
                val verifier = Signature.getInstance("SHA1withRSA")
                verifier.initVerify(pub)
                verifier.update(signedData.toByteArray(Charsets.UTF_8))
                verifier.verify(Base64.decode(signature, Base64.DEFAULT))
            } catch (_: Throwable) {
                false
            }
        }

    private fun buildServerVerifyResponse(
        verifier: ServerEntitlementVerifier,
        envelope: SignedEntitlementEnvelope,
        restored: Boolean = false
    ): ServerVerifyResponse {
        val check = verifier.verify(envelope) as EntitlementSignatureCheckResult.Valid
        return ServerVerifyResponse(
            active = true,
            permanent = true,
            restored = restored,
            verificationMethod = "rsa+myket_api",
            envelope = envelope,
            verifiedPayload = check.payload
        )
    }

    @Test
    fun `01 valid server signed entitlement verifies locally`() {
        val ecKey = generateEcKeyPair()
        val verifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(KEY_ID_1 to spkiBase64(ecKey)),
            expectedPackageName = APP_PACKAGE
        )
        val env = signEntitlement(ecKey)
        val res = verifier.verify(env)
        assertTrue(res is EntitlementSignatureCheckResult.Valid)
        val payload = (res as EntitlementSignatureCheckResult.Valid).payload
        assertEquals(APP_PACKAGE, payload.packageName)
        assertEquals(BARNAMEHSAZ_VIP_SKU, payload.productId)
        assertEquals("ACTIVE", payload.vipStatus)
        assertTrue(payload.permanent)
    }

    @Test
    fun `02 invalid server signature is rejected`() {
        val ecKey = generateEcKeyPair()
        val wrongKey = generateEcKeyPair()
        val verifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(KEY_ID_1 to spkiBase64(ecKey)),
            expectedPackageName = APP_PACKAGE
        )
        val forged = signEntitlement(wrongKey, keyId = KEY_ID_1)
        assertTrue(verifier.verify(forged) is EntitlementSignatureCheckResult.Invalid)
    }

    @Test
    fun `03 modified entitlement payload is rejected`() {
        val ecKey = generateEcKeyPair()
        val verifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(KEY_ID_1 to spkiBase64(ecKey)),
            expectedPackageName = APP_PACKAGE
        )
        val valid = signEntitlement(ecKey)
        val tamperedPayload = b64Url(
            JSONObject().apply {
                put("schema_version", 1)
                put("entitlement_id", "ent_tampered_12345")
                put("package_name", APP_PACKAGE)
                put("product_id", BARNAMEHSAZ_VIP_SKU)
                put("vip_status", "ACTIVE")
                put("issued_at", "2026-01-01T12:00:00Z")
                put("permanent", true)
                put("signature_algorithm", SERVER_SIGNATURE_ALGORITHM)
                put("key_id", KEY_ID_1)
            }.toString().toByteArray(Charsets.UTF_8)
        )
        val tampered = valid.copy(payloadB64 = tamperedPayload)
        assertTrue(verifier.verify(tampered) is EntitlementSignatureCheckResult.Invalid)
    }

    @Test
    fun `04 wrong package name is rejected`() {
        val ecKey = generateEcKeyPair()
        val verifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(KEY_ID_1 to spkiBase64(ecKey)),
            expectedPackageName = APP_PACKAGE
        )
        val env = signEntitlement(ecKey, packageName = "com.other.evilapp")
        assertTrue(verifier.verify(env) is EntitlementSignatureCheckResult.Invalid)
    }

    @Test
    fun `05 wrong product id is rejected`() {
        val ecKey = generateEcKeyPair()
        val verifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(KEY_ID_1 to spkiBase64(ecKey)),
            expectedPackageName = APP_PACKAGE
        )
        val env = signEntitlement(ecKey, productId = "OTHER_SKU")
        assertTrue(verifier.verify(env) is EntitlementSignatureCheckResult.Invalid)
    }

    @Test
    fun `06 unknown key id rejected and key rotation with multiple keys succeeds`() {
        val key1 = generateEcKeyPair()
        val key2 = generateEcKeyPair()

        val oldVerifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(KEY_ID_1 to spkiBase64(key1)),
            expectedPackageName = APP_PACKAGE
        )
        assertTrue(oldVerifier.verify(signEntitlement(key2, keyId = KEY_ID_2)) is EntitlementSignatureCheckResult.Invalid)

        val rotatedVerifier = ServerEntitlementVerifier(
            trustedPublicKeys = mapOf(
                KEY_ID_1 to spkiBase64(key1),
                KEY_ID_2 to spkiBase64(key2)
            ),
            expectedPackageName = APP_PACKAGE
        )
        assertTrue(rotatedVerifier.verify(signEntitlement(key1, keyId = KEY_ID_1)) is EntitlementSignatureCheckResult.Valid)
        assertTrue(rotatedVerifier.verify(signEntitlement(key2, keyId = KEY_ID_2)) is EntitlementSignatureCheckResult.Valid)
    }

    @Test
    fun `07 corrupted local encrypted server entitlement fails safely`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val storage = InMemoryFullEntitlementStorage().apply {
            serverEnvelope = "{\"corrupted\":true}"
        }
        val verifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val repo = EntitlementRepository(storage, ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE), serverVerifier = verifier)

        val loaded = repo.loadCachedEntitlement()
        assertFalse(loaded.isVipActive)
        assertEquals(EntitlementStatus.RESTORE_REQUIRED, loaded.status)
        assertNull(storage.serverEnvelope)
    }

    @Test
    fun `08 legacy unsigned local phase 8 envelope cannot bypass server verification`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val storage = InMemoryFullEntitlementStorage().apply {
            vipEnvelope = "{\"legacy\":\"phase8\"}"
        }
        val verifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val repo = EntitlementRepository(storage, ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE), serverVerifier = verifier)

        val loaded = repo.loadCachedEntitlement()
        assertFalse(loaded.isVipActive)
        assertEquals(EntitlementStatus.RESTORE_REQUIRED, loaded.status)
    }

    @Test
    fun `09 offline VIP access survives app restart after server verification`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val rsaKey = generateRsaKeyPair()
        val storage = InMemoryFullEntitlementStorage()
        val cipher = SoftwareAesGcmCipher()
        val codec = ProtectedEntitlementCodec(cipher, APP_PACKAGE)
        val serverVerifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val config = BillingConfiguration(spkiBase64(rsaKey), BARNAMEHSAZ_VIP_SKU)
        val backendConfig = VipBackendConfig(TEST_BACKEND_URL, mapOf(KEY_ID_1 to spkiBase64(ecKey)))
        val api = FakeVipBackendApi()
        val envelope = signEntitlement(ecKey)
        api.verifyHandler = { _, _ ->
            ServerApiResult.Success(buildServerVerifyResponse(serverVerifier, envelope))
        }
        val gateway = FakeBillingGateway(
            launchHandler = { _, payload ->
                BillingOperationResult.Success(createSignedMyketPurchase(rsaKey, payload))
            }
        )
        val entRepo1 = EntitlementRepository(storage, codec, serverVerifier = serverVerifier)
        val billing1 = MyketBillingRepository(
            config = config,
            gateway = gateway,
            verifier = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE),
            entitlementRepository = entRepo1,
            backendRepository = VipBackendRepository(backendConfig, api, serverVerifier, connectivityChecker = { true }),
            requireServerVerification = true
        )

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val result = billing1.purchaseVip(activity)
        assertTrue(result is PurchaseState.Verified)
        assertTrue(entRepo1.entitlement.value.isVipActive)
        assertTrue(entRepo1.entitlement.value.isServerVerified)
        assertNotNull(storage.serverEnvelope)

        // Simulate cold restart completely offline.
        val entRepo2 = EntitlementRepository(storage, codec, serverVerifier = serverVerifier)
        val offlineLoaded = entRepo2.loadCachedEntitlement()
        assertTrue(offlineLoaded.isVipActive)
        assertTrue(offlineLoaded.isServerVerified)
        assertTrue(offlineLoaded.isOfflineCached)
        assertEquals(ExportGateDecision.ALLOWED_VIP, entRepo2.tryAcquireExportSlot())
    }

    @Test
    fun `10 failed online purchase verification does not activate VIP`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val rsaKey = generateRsaKeyPair()
        val storage = InMemoryFullEntitlementStorage()
        val codec = ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE)
        val serverVerifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val config = BillingConfiguration(spkiBase64(rsaKey), BARNAMEHSAZ_VIP_SKU)
        val backendConfig = VipBackendConfig(TEST_BACKEND_URL, mapOf(KEY_ID_1 to spkiBase64(ecKey)))
        val api = FakeVipBackendApi().apply {
            verifyHandler = { _, _ ->
                ServerApiResult.Failure(ServerErrorCategory.REJECTED_BY_SERVER, 403, "PURCHASE_NOT_CONFIRMED")
            }
        }
        val gateway = FakeBillingGateway(
            launchHandler = { _, payload ->
                BillingOperationResult.Success(createSignedMyketPurchase(rsaKey, payload))
            }
        )
        val entRepo = EntitlementRepository(storage, codec, serverVerifier = serverVerifier)
        val billing = MyketBillingRepository(
            config = config,
            gateway = gateway,
            verifier = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE),
            entitlementRepository = entRepo,
            backendRepository = VipBackendRepository(backendConfig, api, serverVerifier, connectivityChecker = { true }),
            requireServerVerification = true
        )

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val state = billing.purchaseVip(activity)
        assertTrue(state is PurchaseState.Error)
        assertFalse(entRepo.entitlement.value.isVipActive)
        assertNull(storage.serverEnvelope)
    }

    @Test
    fun `11 failed restore never revokes existing valid offline VIP`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val rsaKey = generateRsaKeyPair()
        val storage = InMemoryFullEntitlementStorage()
        val codec = ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE)
        val serverVerifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val config = BillingConfiguration(spkiBase64(rsaKey), BARNAMEHSAZ_VIP_SKU)
        val backendConfig = VipBackendConfig(TEST_BACKEND_URL, mapOf(KEY_ID_1 to spkiBase64(ecKey)))
        val entRepo = EntitlementRepository(storage, codec, serverVerifier = serverVerifier)

        val validRecord = createSignedMyketPurchase(rsaKey, "payload_1")
        val env = signEntitlement(ecKey)
        val verifiedLocal = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE)
            .verify(validRecord, null) as BillingOperationResult.Success
        entRepo.activateServerVerifiedVip(verifiedLocal.data, env)
        assertTrue(entRepo.entitlement.value.isVipActive)

        val api = FakeVipBackendApi().apply {
            restoreHandler = { ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503) }
        }
        val billing = MyketBillingRepository(
            config = config,
            gateway = FakeBillingGateway(ownedRecord = validRecord),
            verifier = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE),
            entitlementRepository = entRepo,
            backendRepository = VipBackendRepository(backendConfig, api, serverVerifier, connectivityChecker = { true }),
            requireServerVerification = true
        )

        val restoreState = billing.restoreVip()
        assertTrue(restoreState is PurchaseState.TemporarilyUnavailable)
        assertTrue(entRepo.entitlement.value.isVipActive)
        assertNotNull(storage.serverEnvelope)
    }

    @Test
    fun `12 timeout after Myket payment saves encrypted pending verification and retries cleanly`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val rsaKey = generateRsaKeyPair()
        val storage = InMemoryFullEntitlementStorage()
        val codec = ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE)
        val serverVerifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val config = BillingConfiguration(spkiBase64(rsaKey), BARNAMEHSAZ_VIP_SKU)
        val backendConfig = VipBackendConfig(TEST_BACKEND_URL, mapOf(KEY_ID_1 to spkiBase64(ecKey)))
        val envelope = signEntitlement(ecKey)

        var serverUp = false
        val api = FakeVipBackendApi().apply {
            verifyHandler = { _, _ ->
                if (!serverUp) {
                    ServerApiResult.Failure(ServerErrorCategory.TIMEOUT)
                } else {
                    ServerApiResult.Success(buildServerVerifyResponse(serverVerifier, envelope))
                }
            }
        }
        val gateway = FakeBillingGateway(
            launchHandler = { _, payload ->
                BillingOperationResult.Success(createSignedMyketPurchase(rsaKey, payload))
            }
        )
        val entRepo = EntitlementRepository(storage, codec, serverVerifier = serverVerifier)
        val billing = MyketBillingRepository(
            config = config,
            gateway = gateway,
            verifier = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE),
            entitlementRepository = entRepo,
            backendRepository = VipBackendRepository(backendConfig, api, serverVerifier, connectivityChecker = { true }),
            requireServerVerification = true
        )

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        val firstState = billing.purchaseVip(activity)
        assertTrue(firstState is PurchaseState.PendingVerification)
        assertFalse(entRepo.entitlement.value.isVipActive)
        assertTrue(entRepo.entitlement.value.hasPendingVerification)
        assertNotNull(storage.pendingEnvelope)
        assertFalse(storage.pendingEnvelope!!.contains("tok_secret_"))

        // Server recovers: retry WITHOUT launching Myket payment again!
        serverUp = true
        val retryState = billing.retryPendingVerification()
        assertTrue(retryState is PurchaseState.Verified)
        assertTrue(entRepo.entitlement.value.isVipActive)
        assertFalse(entRepo.entitlement.value.hasPendingVerification)
        assertNull(storage.pendingEnvelope)
        assertEquals(1, gateway.launchCount)
    }

    @Test
    fun `13 retry falls back to restore endpoint when single use challenge expired`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val rsaKey = generateRsaKeyPair()
        val storage = InMemoryFullEntitlementStorage()
        val codec = ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE)
        val serverVerifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val config = BillingConfiguration(spkiBase64(rsaKey), BARNAMEHSAZ_VIP_SKU)
        val backendConfig = VipBackendConfig(TEST_BACKEND_URL, mapOf(KEY_ID_1 to spkiBase64(ecKey)))
        val envelope = signEntitlement(ecKey)

        var firstAttempt = true
        val api = FakeVipBackendApi().apply {
            verifyHandler = { _, _ ->
                if (firstAttempt) {
                    firstAttempt = false
                    ServerApiResult.Failure(ServerErrorCategory.SERVER_UNAVAILABLE, 503)
                } else {
                    ServerApiResult.Failure(ServerErrorCategory.CHALLENGE_INVALID, 409, "INVALID_CHALLENGE")
                }
            }
            restoreHandler = {
                ServerApiResult.Success(buildServerVerifyResponse(serverVerifier, envelope, restored = true))
            }
        }
        val gateway = FakeBillingGateway(
            launchHandler = { _, payload ->
                BillingOperationResult.Success(createSignedMyketPurchase(rsaKey, payload))
            }
        )
        val entRepo = EntitlementRepository(storage, codec, serverVerifier = serverVerifier)
        val billing = MyketBillingRepository(
            config = config,
            gateway = gateway,
            verifier = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE),
            entitlementRepository = entRepo,
            backendRepository = VipBackendRepository(backendConfig, api, serverVerifier, connectivityChecker = { true }),
            requireServerVerification = true
        )

        val activity = Robolectric.buildActivity(Activity::class.java).setup().get()
        assertTrue(billing.purchaseVip(activity) is PurchaseState.PendingVerification)

        val retryState = billing.retryPendingVerification()
        assertTrue(retryState is PurchaseState.Verified)
        assertEquals(1, api.restoreCalls)
        assertTrue(entRepo.entitlement.value.isVipActive)
    }

    @Test
    fun `14 SecureHttpClient rejects non-HTTPS URLs and oversized payloads`() = runBlocking {
        val client = SecureHttpClient(maxRequestBytes = 128, maxRetries = 0)
        val httpRes = client.execute("http://insecure.example.com/v1/health", "GET", emptyMap())
        assertTrue(httpRes is HttpExecutionResult.NetworkError)
        assertEquals("HTTPS is required", (httpRes as HttpExecutionResult.NetworkError).reason)

        val bigBody = "a".repeat(256)
        val sizeRes = client.execute("https://billing.barnamehsaz.example/v1/billing/verify", "POST", emptyMap(), bigBody)
        assertTrue(sizeRes is HttpExecutionResult.NetworkError)
        assertEquals("Request payload too large", (sizeRes as HttpExecutionResult.NetworkError).reason)
    }

    @Test
    fun `15 CloudflareVipBackendApi rejects spoofed HTTP 200 without valid server signature`() = runBlocking {
        val trustedKey = generateEcKeyPair()
        val attackerKey = generateEcKeyPair()
        val verifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(trustedKey)), APP_PACKAGE)
        val attackerEnv = signEntitlement(attackerKey, keyId = KEY_ID_1)
        val fakeTransport = object : HttpClientTransport {
            override suspend fun execute(
                url: String,
                method: String,
                headers: Map<String, String>,
                jsonBody: String?
            ): HttpExecutionResult = HttpExecutionResult.Response(
                HttpResponseData(
                    statusCode = 200,
                    body = JSONObject().apply {
                        put("ok", true)
                        put("vip_status", "ACTIVE")
                        put("permanent", true)
                        put("entitlement", attackerEnv.toJsonObject())
                    }.toString()
                )
            )
        }
        val config = VipBackendConfig(TEST_BACKEND_URL, mapOf(KEY_ID_1 to spkiBase64(trustedKey)))
        val api = CloudflareVipBackendApi(config, fakeTransport, verifier)
        val rsaKey = generateRsaKeyPair()
        val record = createSignedMyketPurchase(rsaKey, "nonce")
        val res = api.verifyPurchase(record, "nonce")
        assertTrue(res is ServerApiResult.Failure)
        assertEquals(ServerErrorCategory.INVALID_SIGNATURE, (res as ServerApiResult.Failure).category)
    }

    @Test
    fun `16 ordinary free export allowance remains offline and unlimited after server VIP`() = runBlocking {
        val ecKey = generateEcKeyPair()
        val rsaKey = generateRsaKeyPair()
        val storage = InMemoryFullEntitlementStorage()
        val codec = ProtectedEntitlementCodec(SoftwareAesGcmCipher(), APP_PACKAGE)
        val verifier = ServerEntitlementVerifier(mapOf(KEY_ID_1 to spkiBase64(ecKey)), APP_PACKAGE)
        val repo = EntitlementRepository(storage, codec, serverVerifier = verifier)

        // First export is allowed offline for free.
        val slot1 = repo.tryAcquireExportSlot()
        assertEquals(ExportGateDecision.ALLOWED_FREE_TRIAL, slot1)
        repo.completeExportSlot(slot1, succeeded = true)

        // Second export is blocked until VIP.
        assertEquals(ExportGateDecision.BLOCKED_VIP_REQUIRED, repo.tryAcquireExportSlot())

        // After server-signed VIP activation, unlimited offline exports are allowed.
        val config = BillingConfiguration(spkiBase64(rsaKey), BARNAMEHSAZ_VIP_SKU)
        val localVerified = MyketPurchaseVerifier(config, rsaSignatureVerifier(), APP_PACKAGE)
            .verify(createSignedMyketPurchase(rsaKey, "ok"), null) as BillingOperationResult.Success
        repo.activateServerVerifiedVip(localVerified.data, signEntitlement(ecKey))

        repeat(3) {
            val slot = repo.tryAcquireExportSlot()
            assertEquals(ExportGateDecision.ALLOWED_VIP, slot)
            repo.completeExportSlot(slot, succeeded = true)
        }
    }
}
