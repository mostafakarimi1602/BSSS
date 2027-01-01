package com.example

import android.app.Activity
import android.util.Base64
import com.example.billing.BARNAMEHSAZ_VIP_SKU
import com.example.billing.BillingConfiguration
import com.example.billing.BillingConnectionState
import com.example.billing.BillingFailureReason
import com.example.billing.BillingGateway
import com.example.billing.BillingOperationResult
import com.example.billing.BillingProductDetails
import com.example.billing.BillingPurchaseRecord
import com.example.billing.DefaultMyketSignatureVerifier
import com.example.billing.EncryptedPayload
import com.example.billing.EntitlementCipher
import com.example.billing.EntitlementRepository
import com.example.billing.EntitlementStatus
import com.example.billing.EntitlementStorage
import com.example.billing.ExportGateDecision
import com.example.billing.KeystoreUnavailableException
import com.example.billing.MYKET_ITEM_TYPE_INAPP
import com.example.billing.MyketBillingRepository
import com.example.billing.MyketPurchaseVerifier
import com.example.billing.ProtectedEntitlementCodec
import com.example.billing.PurchaseSignatureVerifier
import com.example.billing.PurchaseState
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class Phase8MyketBillingTest {

    private class InMemoryEntitlementStorage(
        var vipEnvelope: String? = null,
        var freeEnvelope: String? = null,
        var throwOnWriteVip: Boolean = false
    ) : EntitlementStorage {
        override suspend fun readVipEnvelope(): String? = vipEnvelope
        override suspend fun writeVipEnvelope(envelopeJson: String) {
            if (throwOnWriteVip) throw RuntimeException("Simulated storage write failure")
            vipEnvelope = envelopeJson
        }
        override suspend fun clearVipEnvelope() {
            vipEnvelope = null
        }
        override suspend fun readFreeExportEnvelope(): String? = freeEnvelope
        override suspend fun writeFreeExportEnvelope(envelopeJson: String) {
            freeEnvelope = envelopeJson
        }
    }

    private class SoftwareAesGcmCipher(
        private val keyAlias: String = "test_alias",
        var failMode: Boolean = false
    ) : EntitlementCipher {
        private val key: SecretKey = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

        override fun encrypt(plainBytes: ByteArray): EncryptedPayload {
            if (failMode) throw KeystoreUnavailableException("Keystore unavailable")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, key)
            return EncryptedPayload(
                ivBase64 = Base64.encodeToString(cipher.iv, Base64.NO_WRAP),
                ciphertextBase64 = Base64.encodeToString(cipher.doFinal(plainBytes), Base64.NO_WRAP),
                keyAlias = keyAlias
            )
        }

        override fun decrypt(payload: EncryptedPayload): ByteArray {
            if (failMode) throw KeystoreUnavailableException("Keystore unavailable")
            if (payload.keyAlias != keyAlias) throw KeystoreUnavailableException("Alias mismatch")
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            val spec = GCMParameterSpec(128, Base64.decode(payload.ivBase64, Base64.NO_WRAP))
            cipher.init(Cipher.DECRYPT_MODE, key, spec)
            return cipher.doFinal(Base64.decode(payload.ciphertextBase64, Base64.NO_WRAP))
        }
    }

    private class FakeBillingGateway : BillingGateway {
        private val _connectionState = MutableStateFlow(BillingConnectionState.DISCONNECTED)
        override val connectionState: StateFlow<BillingConnectionState> = _connectionState.asStateFlow()

        var connectResult: BillingOperationResult<Unit> = BillingOperationResult.Success(Unit)
        var productDetailsResult: BillingOperationResult<BillingProductDetails?> =
            BillingOperationResult.Success(
                BillingProductDetails(
                    sku = BARNAMEHSAZ_VIP_SKU,
                    title = "برنامه‌ساز VIP",
                    description = "انتشار نامحدود",
                    price = "۴۹٬۰۰۰ تومان",
                    type = MYKET_ITEM_TYPE_INAPP
                )
            )
        var ownedPurchaseResult: BillingOperationResult<BillingPurchaseRecord?> =
            BillingOperationResult.Success(null)
        var launchPurchaseHandler: (sku: String, payload: String) -> BillingOperationResult<BillingPurchaseRecord> =
            { _, _ -> BillingOperationResult.Failure(BillingFailureReason.UNKNOWN) }

        var launchCount = 0
        var lastLaunchedPayload: String? = null
        var releaseCount = 0

        override suspend fun connect(): BillingOperationResult<Unit> {
            return if (connectResult is BillingOperationResult.Success) {
                _connectionState.value = BillingConnectionState.CONNECTED
                connectResult
            } else {
                _connectionState.value = BillingConnectionState.UNAVAILABLE
                connectResult
            }
        }

        override suspend fun queryProductDetails(sku: String): BillingOperationResult<BillingProductDetails?> =
            productDetailsResult

        override suspend fun queryOwnedPurchase(sku: String): BillingOperationResult<BillingPurchaseRecord?> =
            ownedPurchaseResult

        override suspend fun launchPurchase(
            activity: Activity,
            sku: String,
            developerPayload: String
        ): BillingOperationResult<BillingPurchaseRecord> {
            launchCount++
            lastLaunchedPayload = developerPayload
            return launchPurchaseHandler(sku, developerPayload)
        }

        override fun release() {
            releaseCount++
            _connectionState.value = BillingConnectionState.DISCONNECTED
        }
    }

    private fun generateRsaKeyPair(): KeyPair =
        KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()

    private fun base64PublicKey(kp: KeyPair): String =
        Base64.encodeToString(kp.public.encoded, Base64.NO_WRAP)

    private fun signJson(kp: KeyPair, json: String): String {
        val signer = Signature.getInstance("SHA1withRSA")
        signer.initSign(kp.private)
        signer.update(json.toByteArray(Charsets.UTF_8))
        return Base64.encodeToString(signer.sign(), Base64.NO_WRAP)
    }

    private fun createSignedPurchase(
        kp: KeyPair,
        sku: String = BARNAMEHSAZ_VIP_SKU,
        itemType: String = MYKET_ITEM_TYPE_INAPP,
        packageName: String = "com.barnamehsaz.app",
        orderId: String = "MKT-ORDER-987654",
        purchaseState: Int = 0,
        payload: String = "",
        tamperSignature: Boolean = false
    ): BillingPurchaseRecord {
        val json = JSONObject().apply {
            put("orderId", orderId)
            put("packageName", packageName)
            put("productId", sku)
            put("purchaseTime", 1735550000000L)
            put("purchaseState", purchaseState)
            put("developerPayload", payload)
            put("purchaseToken", "secret_token_should_never_be_logged_123456")
        }.toString()
        val sig = if (tamperSignature) {
            Base64.encodeToString("invalid_signature_bytes".toByteArray(), Base64.NO_WRAP)
        } else {
            signJson(kp, json)
        }
        return BillingPurchaseRecord(
            sku = sku,
            itemType = itemType,
            orderId = orderId,
            packageName = packageName,
            purchaseTimeMillis = 1735550000000L,
            purchaseState = purchaseState,
            developerPayload = payload,
            originalJson = json,
            signature = sig,
            token = "secret_token_should_never_be_logged_123456"
        )
    }

    private fun newFixture(
        kp: KeyPair = generateRsaKeyPair(),
        publicKeyOverride: String? = null,
        storage: InMemoryEntitlementStorage = InMemoryEntitlementStorage(),
        cipher: SoftwareAesGcmCipher = SoftwareAesGcmCipher(),
        gateway: FakeBillingGateway = FakeBillingGateway(),
        verifierOverride: PurchaseSignatureVerifier = DefaultMyketSignatureVerifier
    ): Triple<MyketBillingRepository, FakeBillingGateway, Pair<InMemoryEntitlementStorage, SoftwareAesGcmCipher>> {
        val config = BillingConfiguration(
            publicKeyBase64 = publicKeyOverride ?: base64PublicKey(kp),
            productId = BARNAMEHSAZ_VIP_SKU,
            debugMode = true
        )
        val codec = ProtectedEntitlementCodec(cipher, "com.barnamehsaz.app")
        val entRepo = EntitlementRepository(storage, codec)
        val verifier = MyketPurchaseVerifier(config, verifierOverride, "com.barnamehsaz.app")
        val repo = MyketBillingRepository(config, gateway, verifier, entRepo)
        return Triple(repo, gateway, storage to cipher)
    }

    private fun createActivity(): Activity =
        Robolectric.buildActivity(Activity::class.java).setup().get()

    @Test
    fun billingConfig_rejectsBlankPlaceholderAndMalformedKeys() {
        assertFalse(BillingConfiguration("").isConfigured)
        assertFalse(BillingConfiguration("YOUR_MYKET_PUBLIC_KEY").isConfigured)
        assertFalse(BillingConfiguration("not-base64!!!").isConfigured)
        val kp = generateRsaKeyPair()
        val valid = BillingConfiguration(base64PublicKey(kp))
        assertTrue(valid.isConfigured)
        assertFalse(valid.copy(productId = "OTHER_SKU").isConfigured)
        // Public key must never appear in toString() logs
        val encoded = base64PublicKey(kp)
        val asText = valid.toString()
        assertFalse(asText.contains(encoded))
        assertTrue(asText.contains("[REDACTED]"))
        // Fixed SKU constant and BuildConfig match
        assertEquals("BUY_VIP", BuildConfig.MYKET_VIP_PRODUCT_ID)
        assertEquals("com.barnamehsaz.app", BuildConfig.APPLICATION_ID)
        // Debug builds default to billing debug logging off unless explicitly requested
        assertFalse(BuildConfig.MYKET_BILLING_DEBUG)
    }

    @Test
    fun purchaseVerifier_rejectsMissingOrMismatchedPackageName() {
        val kp = generateRsaKeyPair()
        val config = BillingConfiguration(base64PublicKey(kp))
        val verifier = MyketPurchaseVerifier(config, DefaultMyketSignatureVerifier, "com.barnamehsaz.app")

        val blankPkgRecord = createSignedPurchase(kp, packageName = "")
        val blankRes = verifier.verify(blankPkgRecord)
        assertTrue(blankRes is BillingOperationResult.Failure)
        assertEquals(BillingFailureReason.MALFORMED_DATA, (blankRes as BillingOperationResult.Failure).reason)

        val wrongPkgRecord = createSignedPurchase(kp, packageName = "com.other.spoofed")
        val wrongRes = verifier.verify(wrongPkgRecord)
        assertTrue(wrongRes is BillingOperationResult.Failure)
        assertEquals(BillingFailureReason.MALFORMED_DATA, (wrongRes as BillingOperationResult.Failure).reason)
    }

    @Test
    fun purchaseRecord_toStringRedactsSensitiveTransactionData() {
        val kp = generateRsaKeyPair()
        val rec = createSignedPurchase(kp)
        val text = rec.toString()
        assertFalse(text.contains("secret_token_should_never_be_logged"))
        assertFalse(text.contains(rec.signature))
        assertTrue(text.contains("[REDACTED]"))
        assertTrue(text.contains("****7654"))
    }

    @Test
    fun billingInitSuccessFailureAndConnectionInterruption() = runBlocking {
        val kp = generateRsaKeyPair()
        val (repo, gateway, _) = newFixture(kp)

        // Init success
        val okRes = repo.loadProductDetails()
        assertTrue(okRes is BillingOperationResult.Success)
        assertEquals(BillingConnectionState.CONNECTED, repo.connectionState.value)
        assertEquals("۴۹٬۰۰۰ تومان", repo.productDetails.value?.price)

        // Connection interruption / init failure
        gateway.connectResult = BillingOperationResult.Failure(BillingFailureReason.CONNECTION_FAILED)
        gateway.release()
        val failRes = repo.loadProductDetails()
        assertTrue(failRes is BillingOperationResult.Failure)
        assertEquals(BillingConnectionState.UNAVAILABLE, repo.connectionState.value)
        assertTrue(repo.purchaseState.value is PurchaseState.TemporarilyUnavailable)
        assertEquals(EntitlementStatus.TEMPORARILY_UNAVAILABLE, repo.entitlement.value.status)
    }

    @Test
    fun productUnavailable_blocksPurchaseLaunchCleanly() = runBlocking {
        val kp = generateRsaKeyPair()
        val (repo, gateway, _) = newFixture(kp)
        gateway.productDetailsResult = BillingOperationResult.Success(null)

        val state = repo.purchaseVip(createActivity())
        assertEquals(PurchaseState.ProductUnavailable, state)
        assertEquals(0, gateway.launchCount)
        assertFalse(repo.entitlement.value.isVipActive)
    }

    @Test
    fun purchaseSuccess_verifiesRealRsaSignatureAndPersistsEncryptedEntitlement() = runBlocking {
        val kp = generateRsaKeyPair()
        val (repo, gateway, pair) = newFixture(kp)
        val (storage, _) = pair

        gateway.launchPurchaseHandler = { sku, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, sku = sku, payload = payload))
        }

        val state = repo.purchaseVip(createActivity())
        assertTrue("Expected Verified state, got $state", state is PurchaseState.Verified)
        assertTrue(repo.entitlement.value.isVipActive)
        assertEquals(EntitlementStatus.VERIFIED_VIP, repo.entitlement.value.status)
        // Must be stored encrypted (no plaintext BUY_VIP or orderId in envelope!)
        val env = storage.vipEnvelope!!
        assertFalse(env.contains("BUY_VIP"))
        assertFalse(env.contains("MKT-ORDER-987654"))
    }

    @Test
    fun purchaseCancelAndFailure_doNotActivateVip() = runBlocking {
        val kp = generateRsaKeyPair()
        val (repo, gateway, _) = newFixture(kp)
        val activity = createActivity()

        gateway.launchPurchaseHandler = { _, _ ->
            BillingOperationResult.Failure(BillingFailureReason.CANCELLED)
        }
        assertEquals(PurchaseState.Cancelled, repo.purchaseVip(activity))
        assertFalse(repo.entitlement.value.isVipActive)

        gateway.launchPurchaseHandler = { _, _ ->
            BillingOperationResult.Failure(BillingFailureReason.UNKNOWN)
        }
        assertTrue(repo.purchaseVip(activity) is PurchaseState.Error)
        assertFalse(repo.entitlement.value.isVipActive)
    }

    @Test
    fun invalidSkuAndInvalidSignatureAndDuplicateCallback_areRejectedSafely() = runBlocking {
        val kp = generateRsaKeyPair()
        val (repo, gateway, _) = newFixture(kp)
        val activity = createActivity()

        // Invalid SKU
        gateway.launchPurchaseHandler = { _, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, sku = "SPOOFED_SKU", payload = payload))
        }
        assertTrue(repo.purchaseVip(activity) is PurchaseState.Error)
        assertFalse(repo.entitlement.value.isVipActive)

        // Subscription item type rejected
        gateway.launchPurchaseHandler = { _, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, itemType = "subs", payload = payload))
        }
        assertTrue(repo.purchaseVip(activity) is PurchaseState.Error)
        assertFalse(repo.entitlement.value.isVipActive)

        // Tampered RSA signature rejected
        gateway.launchPurchaseHandler = { _, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, payload = payload, tamperSignature = true))
        }
        assertTrue(repo.purchaseVip(activity) is PurchaseState.Error)
        assertFalse(repo.entitlement.value.isVipActive)

        // Duplicate identical callback ignored cleanly (no crash or double activation)
        val fixedPurchase = createSignedPurchase(kp, payload = "fixed_nonce")
        val verifier = MyketPurchaseVerifier(BillingConfiguration(base64PublicKey(kp)), DefaultMyketSignatureVerifier, "com.barnamehsaz.app")
        val fp1 = verifier.fingerprint(fixedPurchase)
        val fp2 = verifier.fingerprint(fixedPurchase)
        assertEquals(fp1, fp2)
        // Also verify payload mismatch is rejected
        gateway.launchPurchaseHandler = { _, _ -> BillingOperationResult.Success(fixedPurchase) }
        assertTrue(repo.purchaseVip(activity) is PurchaseState.Error)
        assertFalse(repo.entitlement.value.isVipActive)
    }

    @Test
    fun inventoryQuerySuccessAndFailure_andOfflineCachedVipSurvivesRestartAndOutage() = runBlocking {
        val kp = generateRsaKeyPair()
        val storage = InMemoryEntitlementStorage()
        val cipher = SoftwareAesGcmCipher()
        val gateway1 = FakeBillingGateway()
        val (repo1, _, _) = newFixture(kp, storage = storage, cipher = cipher, gateway = gateway1)

        // Simulate successful purchase in session 1
        gateway1.launchPurchaseHandler = { _, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, payload = payload))
        }
        assertTrue(repo1.purchaseVip(createActivity()) is PurchaseState.Verified)

        // Simulate app restart offline (new repo instance, same storage & Keystore key, Myket unreachable)
        val gatewayOffline = FakeBillingGateway().apply {
            connectResult = BillingOperationResult.Failure(BillingFailureReason.CONNECTION_FAILED)
        }
        val (repo2, _, _) = newFixture(kp, storage = storage, cipher = cipher, gateway = gatewayOffline)
        repo2.initializeOfflineState()
        assertTrue("Cached verified VIP must survive restart", repo2.entitlement.value.isVipActive)
        assertTrue(repo2.entitlement.value.isOfflineCached)

        // Temporary network/inventory failure must NEVER revoke cached VIP
        repo2.refreshSilently()
        assertTrue("Temporary outage must NOT revoke verified VIP", repo2.entitlement.value.isVipActive)

        // Explicit inventory failure during restore keeps cached VIP intact
        gatewayOffline.connectResult = BillingOperationResult.Success(Unit)
        gatewayOffline.ownedPurchaseResult = BillingOperationResult.Failure(BillingFailureReason.NETWORK_OR_TIMEOUT)
        assertTrue(repo2.restoreVip() is PurchaseState.TemporarilyUnavailable)
        assertTrue(repo2.entitlement.value.isVipActive)
    }

    @Test
    fun corruptedLocalEntitlementAndKeystoreUnavailableAndNewDeviceRequireRestore() = runBlocking {
        val kp = generateRsaKeyPair()

        // 1. Corrupted local envelope
        val corruptStorage = InMemoryEntitlementStorage(vipEnvelope = "{corrupt-json}")
        val (repoCorrupt, _, _) = newFixture(kp, storage = corruptStorage)
        repoCorrupt.initializeOfflineState()
        assertFalse(repoCorrupt.entitlement.value.isVipActive)
        assertEquals(EntitlementStatus.RESTORE_REQUIRED, repoCorrupt.entitlement.value.status)

        // 2. Copied envelope onto another device (different Keystore key cannot decrypt!)
        val storageOrigin = InMemoryEntitlementStorage()
        val (repoOrigin, gwOrigin, _) = newFixture(kp, storage = storageOrigin, cipher = SoftwareAesGcmCipher())
        gwOrigin.launchPurchaseHandler = { _, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, payload = payload))
        }
        assertTrue(repoOrigin.purchaseVip(createActivity()) is PurchaseState.Verified)

        val copiedStorage = InMemoryEntitlementStorage(vipEnvelope = storageOrigin.vipEnvelope)
        val (repoNewDevice, gwNewDevice, _) = newFixture(kp, storage = copiedStorage, cipher = SoftwareAesGcmCipher())
        repoNewDevice.initializeOfflineState()
        assertFalse("Copied local entitlement must NOT unlock VIP on another device", repoNewDevice.entitlement.value.isVipActive)
        assertEquals(EntitlementStatus.RESTORE_REQUIRED, repoNewDevice.entitlement.value.status)

        // 3. Keystore unavailable does not crash
        val brokenKsStorage = InMemoryEntitlementStorage(vipEnvelope = storageOrigin.vipEnvelope)
        val brokenCipher = SoftwareAesGcmCipher(failMode = true)
        val (repoBrokenKs, _, _) = newFixture(kp, storage = brokenKsStorage, cipher = brokenCipher)
        repoBrokenKs.initializeOfflineState()
        assertFalse(repoBrokenKs.entitlement.value.isVipActive)
        assertEquals(EntitlementStatus.RESTORE_REQUIRED, repoBrokenKs.entitlement.value.status)

        // 4. Restore with no owned product
        gwNewDevice.ownedPurchaseResult = BillingOperationResult.Success(null)
        assertEquals(PurchaseState.NotFound, repoNewDevice.restoreVip())
        assertFalse(repoNewDevice.entitlement.value.isVipActive)

        // 5. Restore succeeds with owned signed BUY_VIP
        gwNewDevice.ownedPurchaseResult = BillingOperationResult.Success(createSignedPurchase(kp))
        assertTrue(repoNewDevice.restoreVip() is PurchaseState.Verified)
        assertTrue(repoNewDevice.entitlement.value.isVipActive)
    }

    @Test
    fun persistenceFailureAfterVerifiedPurchase_keepsSessionVipAndSignalsRetry() = runBlocking {
        val kp = generateRsaKeyPair()
        val storage = InMemoryEntitlementStorage(throwOnWriteVip = true)
        val (repo, gateway, _) = newFixture(kp, storage = storage)

        gateway.launchPurchaseHandler = { _, payload ->
            BillingOperationResult.Success(createSignedPurchase(kp, payload = payload))
        }
        assertTrue(repo.purchaseVip(createActivity()) is PurchaseState.Verified)
        assertTrue(repo.entitlement.value.isVipActive)
        assertTrue(repo.entitlementRepository.hasPendingPersistenceRetry())
    }

    @Test
    fun freeExportAllowance_enforcesExactBusinessRulesAndConcurrencySafety() = runBlocking {
        val kp = generateRsaKeyPair()
        val storage = InMemoryEntitlementStorage()
        val cipher = SoftwareAesGcmCipher()
        val gateway = FakeBillingGateway()
        val (repo, _, _) = newFixture(kp, storage = storage, cipher = cipher, gateway = gateway)
        val entRepo = repo.entitlementRepository
        entRepo.loadCachedEntitlement()

        // 1. Failed export must NOT consume free allowance
        val attempt1 = entRepo.tryAcquireExportSlot()
        assertEquals(ExportGateDecision.ALLOWED_FREE_TRIAL, attempt1)
        entRepo.completeExportSlot(attempt1, succeeded = false)
        assertEquals(0, entRepo.entitlement.value.freeExportsUsed)
        assertTrue(entRepo.entitlement.value.hasFreeExportRemaining)

        // 2. Concurrent exports cannot consume free allowance twice
        val concurrent = (1..5).map {
            async { entRepo.tryAcquireExportSlot() }
        }.awaitAll()
        assertEquals(1, concurrent.count { it == ExportGateDecision.ALLOWED_FREE_TRIAL })
        assertEquals(4, concurrent.count { it == ExportGateDecision.BLOCKED_EXPORT_IN_PROGRESS })

        // Complete the winning free export successfully -> consumes the single free allowance
        entRepo.completeExportSlot(ExportGateDecision.ALLOWED_FREE_TRIAL, succeeded = true)
        assertEquals(1, entRepo.entitlement.value.freeExportsUsed)
        assertFalse(entRepo.entitlement.value.hasFreeExportRemaining)

        // 3. Second export without VIP is blocked
        assertEquals(ExportGateDecision.BLOCKED_VIP_REQUIRED, entRepo.tryAcquireExportSlot())

        // 4. After restore of valid VIP, unlimited exports are permitted even offline
        gateway.ownedPurchaseResult = BillingOperationResult.Success(createSignedPurchase(kp))
        assertTrue(repo.restoreVip() is PurchaseState.Verified)

        val vipExport1 = entRepo.tryAcquireExportSlot()
        assertEquals(ExportGateDecision.ALLOWED_VIP, vipExport1)
        entRepo.completeExportSlot(vipExport1, succeeded = true)

        // Simulate offline restart
        val offlineGw = FakeBillingGateway().apply {
            connectResult = BillingOperationResult.Failure(BillingFailureReason.CONNECTION_FAILED)
        }
        val (repoOffline, _, _) = newFixture(kp, storage = storage, cipher = cipher, gateway = offlineGw)
        repoOffline.initializeOfflineState()
        repoOffline.refreshSilently()

        val vipExport2 = repoOffline.entitlementRepository.tryAcquireExportSlot()
        assertEquals(ExportGateDecision.ALLOWED_VIP, vipExport2)
        repoOffline.entitlementRepository.completeExportSlot(vipExport2, succeeded = true)
    }
}
