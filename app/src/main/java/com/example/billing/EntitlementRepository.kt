package com.example.billing

import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

enum class ExportGateDecision {
    ALLOWED_VIP,
    ALLOWED_FREE_TRIAL,
    BLOCKED_VIP_REQUIRED,
    BLOCKED_EXPORT_IN_PROGRESS
}

/**
 * Centralized entitlement state & free-export allowance repository for BarnamehSaz itself.
 *
 * Guarantees:
 * - Never grants VIP without a verified [VerifiedVipPurchase].
 * - Keeps cached verified VIP active while offline or during temporary billing outages.
 * - Handles corrupted envelopes and Keystore unavailability safely without crashing.
 * - Prevents concurrent APK exports from consuming the free allowance more than once.
 * - Consumes the free allowance ONLY after a successful APK export completes.
 */
class EntitlementRepository(
    private val storage: EntitlementStorage,
    private val codec: ProtectedEntitlementCodec,
    private val maxFreeExports: Int = FREE_EXPORT_ALLOWANCE_COUNT,
    private val clock: () -> Long = System::currentTimeMillis,
    private val serverVerifier: ServerEntitlementVerifier? = null
) {
    private val stateMutex = Mutex()
    private val exportMutex = Mutex()
    private var loaded = false
    private var exportInFlight = false

    // Retained in memory if local persistence temporarily fails after a verified purchase.
    private var sessionVerifiedPurchase: VerifiedVipPurchase? = null
    private var sessionSignedEnvelope: SignedEntitlementEnvelope? = null
    private var sessionEntitlementPayload: ServerEntitlementPayload? = null
    private var pendingPersistPurchase: VerifiedVipPurchase? = null
    private var pendingPersistEnvelope: SignedEntitlementEnvelope? = null
    private var cachedHasPendingVerification: Boolean = false

    private val _entitlement = MutableStateFlow(
        BarnamehSazEntitlement(
            status = EntitlementStatus.NOT_PURCHASED,
            isVipActive = false,
            freeExportsUsed = 0,
            maxFreeExports = maxFreeExports
        )
    )
    val entitlement: StateFlow<BarnamehSazEntitlement> = _entitlement.asStateFlow()

    suspend fun loadCachedEntitlement(): BarnamehSazEntitlement = stateMutex.withLock {
        val freeRead = try {
            codec.decodeFreeExportRecord(storage.readFreeExportEnvelope())
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to read free export envelope: ${t.javaClass.simpleName}")
            CachedRecordReadResult.Corrupted
        }
        val usedCount = when (freeRead) {
            CachedRecordReadResult.Missing -> 0
            is CachedRecordReadResult.Valid -> freeRead.data.coerceAtLeast(0)
            // Conservative on tampering/unreadable present envelope; verified VIP still exports freely.
            CachedRecordReadResult.Corrupted,
            CachedRecordReadResult.KeystoreUnavailable -> maxFreeExports
        }

        val pendingRead = try {
            codec.decodePendingPurchase(storage.readPendingPurchaseEnvelope())
        } catch (_: Throwable) {
            CachedRecordReadResult.Missing
        }
        cachedHasPendingVerification = pendingRead is CachedRecordReadResult.Valid

        val next = if (serverVerifier != null) {
            loadServerSignedStateLocked(usedCount)
        } else {
            loadLegacyOrTestStateLocked(usedCount)
        }

        loaded = true
        _entitlement.value = next
        next
    }

    private suspend fun loadServerSignedStateLocked(usedCount: Int): BarnamehSazEntitlement {
        val verifier = serverVerifier!!
        // In-memory already verified during this session
        val memEnv = sessionSignedEnvelope
        val memPayload = sessionEntitlementPayload
        if (memEnv != null && memPayload != null) {
            return BarnamehSazEntitlement(
                status = EntitlementStatus.VERIFIED_VIP,
                isVipActive = true,
                freeExportsUsed = usedCount,
                maxFreeExports = maxFreeExports,
                verifiedOrderIdRedacted = sessionVerifiedPurchase?.orderId?.let(::redactIdentifier),
                verifiedAtEpochMillis = sessionVerifiedPurchase?.verifiedAtEpochMillis,
                lastStoreCheckEpochMillis = _entitlement.value.lastStoreCheckEpochMillis,
                isOfflineCached = false,
                isServerVerified = true,
                entitlementIdRedacted = redactIdentifier(memPayload.entitlementId),
                hasPendingVerification = cachedHasPendingVerification
            )
        }

        val read = try {
            codec.decodeServerEntitlement(storage.readServerEntitlementEnvelope())
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to read server entitlement envelope: ${t.javaClass.simpleName}")
            CachedRecordReadResult.Corrupted
        }

        return when (read) {
            is CachedRecordReadResult.Valid -> {
                val stored = read.data
                when (val check = verifier.verify(stored.envelope)) {
                    is EntitlementSignatureCheckResult.Valid -> {
                        sessionSignedEnvelope = stored.envelope
                        sessionEntitlementPayload = check.payload
                        BarnamehSazEntitlement(
                            status = EntitlementStatus.VERIFIED_VIP,
                            isVipActive = true,
                            freeExportsUsed = usedCount,
                            maxFreeExports = maxFreeExports,
                            verifiedOrderIdRedacted = stored.orderIdRedacted,
                            verifiedAtEpochMillis = stored.verifiedAtEpochMillis,
                            lastStoreCheckEpochMillis = _entitlement.value.lastStoreCheckEpochMillis,
                            isOfflineCached = true,
                            isServerVerified = true,
                            entitlementIdRedacted = redactIdentifier(check.payload.entitlementId),
                            hasPendingVerification = cachedHasPendingVerification
                        )
                    }
                    is EntitlementSignatureCheckResult.Invalid -> {
                        Log.w(TAG, "Cached server entitlement failed offline verification")
                        runCatching { storage.clearServerEntitlementEnvelope() }
                        BarnamehSazEntitlement(
                            status = EntitlementStatus.RESTORE_REQUIRED,
                            isVipActive = false,
                            freeExportsUsed = usedCount,
                            maxFreeExports = maxFreeExports,
                            hasPendingVerification = cachedHasPendingVerification
                        )
                    }
                }
            }
            CachedRecordReadResult.Corrupted -> {
                runCatching { storage.clearServerEntitlementEnvelope() }
                BarnamehSazEntitlement(
                    status = EntitlementStatus.RESTORE_REQUIRED,
                    isVipActive = false,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
            CachedRecordReadResult.KeystoreUnavailable -> {
                BarnamehSazEntitlement(
                    status = EntitlementStatus.RESTORE_REQUIRED,
                    isVipActive = false,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
            CachedRecordReadResult.Missing -> {
                // If an older local-only Phase 8 envelope exists without server signature, prompt restore cleanly.
                val legacyPresent = try {
                    !storage.readVipEnvelope().isNullOrBlank()
                } catch (_: Throwable) {
                    false
                }
                BarnamehSazEntitlement(
                    status = if (legacyPresent) EntitlementStatus.RESTORE_REQUIRED else EntitlementStatus.NOT_PURCHASED,
                    isVipActive = false,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
        }
    }

    private suspend fun loadLegacyOrTestStateLocked(usedCount: Int): BarnamehSazEntitlement {
        val vipRead = try {
            codec.decodeVipRecord(storage.readVipEnvelope())
        } catch (t: Throwable) {
            Log.w(TAG, "Unable to read VIP envelope: ${t.javaClass.simpleName}")
            CachedRecordReadResult.Corrupted
        }

        return when {
            sessionVerifiedPurchase != null -> {
                val active = sessionVerifiedPurchase!!
                BarnamehSazEntitlement(
                    status = EntitlementStatus.VERIFIED_VIP,
                    isVipActive = true,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    verifiedOrderIdRedacted = redactIdentifier(active.orderId),
                    verifiedAtEpochMillis = active.verifiedAtEpochMillis,
                    lastStoreCheckEpochMillis = _entitlement.value.lastStoreCheckEpochMillis,
                    isOfflineCached = false,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
            vipRead is CachedRecordReadResult.Valid -> {
                val cached = vipRead.data
                sessionVerifiedPurchase = cached
                BarnamehSazEntitlement(
                    status = EntitlementStatus.VERIFIED_VIP,
                    isVipActive = true,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    verifiedOrderIdRedacted = redactIdentifier(cached.orderId),
                    verifiedAtEpochMillis = cached.verifiedAtEpochMillis,
                    lastStoreCheckEpochMillis = _entitlement.value.lastStoreCheckEpochMillis,
                    isOfflineCached = true,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
            vipRead is CachedRecordReadResult.Corrupted -> {
                runCatching { storage.clearVipEnvelope() }
                BarnamehSazEntitlement(
                    status = EntitlementStatus.RESTORE_REQUIRED,
                    isVipActive = false,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
            vipRead is CachedRecordReadResult.KeystoreUnavailable -> {
                BarnamehSazEntitlement(
                    status = EntitlementStatus.RESTORE_REQUIRED,
                    isVipActive = false,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
            else -> {
                BarnamehSazEntitlement(
                    status = EntitlementStatus.NOT_PURCHASED,
                    isVipActive = false,
                    freeExportsUsed = usedCount,
                    maxFreeExports = maxFreeExports,
                    hasPendingVerification = cachedHasPendingVerification
                )
            }
        }
    }

    suspend fun ensureLoaded(): BarnamehSazEntitlement {
        return if (loaded) _entitlement.value else loadCachedEntitlement()
    }

    suspend fun markChecking() {
        ensureLoaded()
        stateMutex.withLock {
            val current = _entitlement.value
            // Keep isVipActive=true if previously verified so offline/checking never locks out VIP users.
            _entitlement.value = current.copy(
                status = if (current.isVipActive) EntitlementStatus.VERIFIED_VIP else EntitlementStatus.CHECKING
            )
        }
    }

    /**
     * Activates VIP strictly from a server-verified, cryptographically signed permanent entitlement.
     * Re-verifies the ECDSA P-256 signature before accepting and encrypting with Android Keystore.
     */
    suspend fun activateServerVerifiedVip(
        verified: VerifiedVipPurchase,
        signedEnvelope: SignedEntitlementEnvelope
    ): Boolean {
        val verifier = serverVerifier
            ?: throw IllegalStateException("ServerEntitlementVerifier is required for server-verified activation")
        val check = verifier.verify(signedEnvelope)
        if (check !is EntitlementSignatureCheckResult.Valid) {
            return false
        }
        ensureLoaded()
        return stateMutex.withLock {
            sessionVerifiedPurchase = verified
            sessionSignedEnvelope = signedEnvelope
            sessionEntitlementPayload = check.payload
            cachedHasPendingVerification = false
            runCatching { storage.clearPendingPurchaseEnvelope() }
            runCatching { storage.clearVipEnvelope() }

            val now = clock()
            val persisted = try {
                val envJson = codec.encodeServerEntitlement(
                    signedEnvelope = signedEnvelope,
                    orderIdRedacted = redactIdentifier(verified.orderId).ifBlank { null },
                    verifiedAtEpochMillis = verified.verifiedAtEpochMillis
                )
                storage.writeServerEntitlementEnvelope(envJson)
                pendingPersistEnvelope = null
                pendingPersistPurchase = null
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Server VIP verified in memory; encrypted persistence failed: ${t.javaClass.simpleName}")
                pendingPersistEnvelope = signedEnvelope
                pendingPersistPurchase = verified
                false
            }
            val current = _entitlement.value
            _entitlement.value = current.copy(
                status = EntitlementStatus.VERIFIED_VIP,
                isVipActive = true,
                verifiedOrderIdRedacted = redactIdentifier(verified.orderId).ifBlank { null },
                verifiedAtEpochMillis = verified.verifiedAtEpochMillis,
                lastStoreCheckEpochMillis = now,
                isOfflineCached = false,
                isServerVerified = true,
                entitlementIdRedacted = redactIdentifier(check.payload.entitlementId),
                hasPendingVerification = false
            )
            persisted
        }
    }

    fun getCurrentSignedEnvelope(): SignedEntitlementEnvelope? = sessionSignedEnvelope

    suspend fun savePendingVerification(pending: PendingPurchaseVerification): Boolean {
        ensureLoaded()
        return stateMutex.withLock {
            val saved = try {
                storage.writePendingPurchaseEnvelope(codec.encodePendingPurchase(pending))
                true
            } catch (t: Throwable) {
                Log.w(TAG, "Unable to persist pending purchase verification: ${t.javaClass.simpleName}")
                false
            }
            if (saved) {
                cachedHasPendingVerification = true
                _entitlement.value = _entitlement.value.copy(hasPendingVerification = true)
            }
            saved
        }
    }

    suspend fun loadPendingVerification(): PendingPurchaseVerification? {
        return try {
            when (val res = codec.decodePendingPurchase(storage.readPendingPurchaseEnvelope())) {
                is CachedRecordReadResult.Valid -> res.data
                else -> null
            }
        } catch (_: Throwable) {
            null
        }
    }

    suspend fun clearPendingVerification() {
        ensureLoaded()
        stateMutex.withLock {
            runCatching { storage.clearPendingPurchaseEnvelope() }
            cachedHasPendingVerification = false
            _entitlement.value = _entitlement.value.copy(hasPendingVerification = false)
        }
    }

    /**
     * Activates VIP from an already-verified [VerifiedVipPurchase] (Phase 8 compatibility / local-verifier unit tests).
     * Production `AppContainer` ALWAYS configures [serverVerifier] and uses [activateServerVerifiedVip].
     */
    suspend fun activateVerifiedVip(verified: VerifiedVipPurchase): Boolean {
        if (serverVerifier != null) {
            Log.w(TAG, "Refusing local-only VIP activation when server verification is required")
            return false
        }
        ensureLoaded()
        return stateMutex.withLock {
            sessionVerifiedPurchase = verified
            val persisted = try {
                val envelope = codec.encodeVipRecord(verified)
                storage.writeVipEnvelope(envelope)
                pendingPersistPurchase = null
                true
            } catch (t: Throwable) {
                Log.w(TAG, "VIP verified in memory; encrypted persistence failed: ${t.javaClass.simpleName}")
                pendingPersistPurchase = verified
                false
            }
            val now = clock()
            val current = _entitlement.value
            _entitlement.value = current.copy(
                status = EntitlementStatus.VERIFIED_VIP,
                isVipActive = true,
                verifiedOrderIdRedacted = redactIdentifier(verified.orderId),
                verifiedAtEpochMillis = verified.verifiedAtEpochMillis,
                lastStoreCheckEpochMillis = now,
                isOfflineCached = false
            )
            persisted
        }
    }

    fun hasPendingPersistenceRetry(): Boolean =
        pendingPersistPurchase != null || pendingPersistEnvelope != null

    /**
     * Called when an authoritative Myket inventory query explicitly succeeded and returned no
     * owned `BUY_VIP` purchase. Clears any stale local cache cleanly.
     */
    suspend fun confirmNotOwnedByStore() {
        ensureLoaded()
        stateMutex.withLock {
            sessionVerifiedPurchase = null
            sessionSignedEnvelope = null
            sessionEntitlementPayload = null
            pendingPersistPurchase = null
            pendingPersistEnvelope = null
            runCatching { storage.clearVipEnvelope() }
            runCatching { storage.clearServerEntitlementEnvelope() }
            val current = _entitlement.value
            _entitlement.value = current.copy(
                status = EntitlementStatus.NOT_PURCHASED,
                isVipActive = false,
                verifiedOrderIdRedacted = null,
                verifiedAtEpochMillis = null,
                lastStoreCheckEpochMillis = clock(),
                isOfflineCached = false,
                isServerVerified = false,
                entitlementIdRedacted = null
            )
        }
    }

    /**
     * Called when Myket or the verification backend cannot be reached temporarily.
     * NEVER revokes a previously verified VIP entitlement.
     */
    suspend fun markTemporarilyUnavailable() {
        ensureLoaded()
        stateMutex.withLock {
            val current = _entitlement.value
            _entitlement.value = if (current.isVipActive) {
                current.copy(
                    status = EntitlementStatus.VERIFIED_VIP,
                    isVipActive = true,
                    isOfflineCached = true
                )
            } else {
                current.copy(
                    status = EntitlementStatus.TEMPORARILY_UNAVAILABLE,
                    isVipActive = false
                )
            }
        }
    }

    /**
     * Atomically checks whether an APK export may begin and locks the export slot.
     * Does NOT consume the free allowance yet.
     */
    suspend fun tryAcquireExportSlot(): ExportGateDecision {
        ensureLoaded()
        return exportMutex.withLock {
            if (exportInFlight) {
                return@withLock ExportGateDecision.BLOCKED_EXPORT_IN_PROGRESS
            }
            val current = _entitlement.value
            when {
                current.isVipActive -> {
                    exportInFlight = true
                    ExportGateDecision.ALLOWED_VIP
                }
                current.freeExportsUsed < current.maxFreeExports -> {
                    exportInFlight = true
                    ExportGateDecision.ALLOWED_FREE_TRIAL
                }
                else -> ExportGateDecision.BLOCKED_VIP_REQUIRED
            }
        }
    }

    /**
     * Releases the export slot and, if [succeeded] and the export used the free allowance
     * (i.e. non-VIP), atomically increments and persists the free-export counter.
     * Failed or cancelled exports NEVER consume the free allowance.
     */
    suspend fun completeExportSlot(
        decision: ExportGateDecision,
        succeeded: Boolean
    ) {
        exportMutex.withLock {
            try {
                if (succeeded && decision == ExportGateDecision.ALLOWED_FREE_TRIAL) {
                    stateMutex.withLock {
                        val current = _entitlement.value
                        if (!current.isVipActive) {
                            val nextUsed = (current.freeExportsUsed + 1).coerceAtMost(current.maxFreeExports)
                            runCatching {
                                val envelope = codec.encodeFreeExportRecord(nextUsed, clock())
                                storage.writeFreeExportEnvelope(envelope)
                            }.onFailure { t ->
                                Log.w(TAG, "Unable to persist free export counter: ${t.javaClass.simpleName}")
                            }
                            _entitlement.value = current.copy(freeExportsUsed = nextUsed)
                        }
                    }
                }
            } finally {
                exportInFlight = false
            }
        }
    }

    companion object {
        private const val TAG = "EntitlementRepository"
    }
}
