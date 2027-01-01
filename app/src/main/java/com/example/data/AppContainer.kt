package com.example.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import com.example.BuildConfig
import com.example.apk.ApkBuildEngine
import com.example.apk.ApkKeystoreManager
import com.example.apk.ApkOutputExporter
import com.example.billing.AndroidKeystoreEntitlementCipher
import com.example.billing.BARNAMEHSAZ_VIP_SKU
import com.example.billing.BillingConfiguration
import com.example.billing.CloudflareVipBackendApi
import com.example.billing.DataStoreEntitlementStorage
import com.example.billing.DefaultMyketSignatureVerifier
import com.example.billing.EntitlementRepository
import com.example.billing.MyketBillingManager
import com.example.billing.MyketBillingRepository
import com.example.billing.MyketPurchaseVerifier
import com.example.billing.ProtectedEntitlementCodec
import com.example.billing.SecureHttpClient
import com.example.billing.ServerEntitlementVerifier
import com.example.billing.VipBackendConfig
import com.example.billing.VipBackendRepository
import com.example.settings.DataStoreSettingsStore
import com.example.settings.SettingsStore
import com.example.storage.AppDatabase
import com.example.storage.MediaIntegrityChecker
import com.example.storage.ProjectArchiveManager
import com.example.storage.ProjectBackupManager
import com.example.storage.ProjectDraftRecoveryStore
import com.example.storage.ProjectFileStorage
import com.example.storage.ProjectMediaStorage
import com.example.storage.ProjectStorageAnalyzer

class AppContainer(context: Context) {
    private val appContext = context.applicationContext
    val database: AppDatabase by lazy { AppDatabase.getInstance(appContext) }

    val projectFileStorage: ProjectFileStorage by lazy {
        ProjectFileStorage(appContext)
    }

    val imageProcessingRepository: com.example.image.ImageProcessingRepository by lazy {
        com.example.image.ImageProcessingRepository(projectFileStorage)
    }

    val mediaStorage: ProjectMediaStorage by lazy {
        ProjectMediaStorage(appContext, projectFileStorage)
    }

    val backupManager: ProjectBackupManager by lazy {
        ProjectBackupManager(projectFileStorage)
    }

    val archiveManager: ProjectArchiveManager by lazy {
        ProjectArchiveManager(appContext, projectFileStorage)
    }

    val draftRecoveryStore: ProjectDraftRecoveryStore by lazy {
        ProjectDraftRecoveryStore(appContext)
    }

    val mediaIntegrityChecker: MediaIntegrityChecker by lazy {
        MediaIntegrityChecker(
            context = appContext,
            fileStorage = projectFileStorage,
            projectDao = database.projectDao(),
            actionDao = database.actionDao()
        )
    }

    val storageAnalyzer: ProjectStorageAnalyzer by lazy {
        ProjectStorageAnalyzer(appContext, projectFileStorage)
    }

    val backupRepository: BackupRepository by lazy {
        LocalBackupRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            actionDao = database.actionDao(),
            fileStorage = projectFileStorage,
            archiveManager = archiveManager
        )
    }

    val projectRepository: ProjectRepository by lazy {
        LocalProjectRepository(
            database = database,
            projectDao = database.projectDao(),
            fileStorage = projectFileStorage
        )
    }

    val builderRepository: BuilderRepository by lazy {
        LocalBuilderRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            backupManager = backupManager,
            actionDao = database.actionDao(),
            mediaStorage = mediaStorage
        )
    }

    val actionRepository: ActionRepository by lazy {
        LocalActionRepository(
            database = database,
            projectDao = database.projectDao(),
            builderDao = database.builderDao(),
            actionDao = database.actionDao(),
            mediaStorage = mediaStorage
        )
    }

    val keystoreManager: ApkKeystoreManager by lazy {
        ApkKeystoreManager(appContext)
    }

    val apkOutputExporter: ApkOutputExporter by lazy {
        ApkOutputExporter(appContext)
    }

    val apkBuildEngine: ApkBuildEngine by lazy {
        ApkBuildEngine(
            context = appContext,
            fileStorage = projectFileStorage,
            mediaStorage = mediaStorage,
            keystoreManager = keystoreManager,
            outputExporter = apkOutputExporter
        )
    }

    val settingsStore: SettingsStore by lazy {
        DataStoreSettingsStore(appContext)
    }

    val billingConfiguration: BillingConfiguration by lazy {
        BillingConfiguration(
            publicKeyBase64 = BuildConfig.MYKET_PUBLIC_KEY,
            productId = BuildConfig.MYKET_VIP_PRODUCT_ID.ifBlank { BARNAMEHSAZ_VIP_SKU },
            debugMode = BuildConfig.MYKET_BILLING_DEBUG
        )
    }

    val vipBackendConfig: VipBackendConfig by lazy {
        VipBackendConfig(
            baseUrl = BuildConfig.VIP_BACKEND_URL,
            trustedPublicKeys = VipBackendConfig.parseTrustedPublicKeysJson(
                BuildConfig.VIP_ENTITLEMENT_PUBLIC_KEYS_JSON
            ),
            requireServerVerification = true
        )
    }

    val serverEntitlementVerifier: ServerEntitlementVerifier by lazy {
        ServerEntitlementVerifier(
            trustedPublicKeys = vipBackendConfig.trustedPublicKeys,
            expectedPackageName = BuildConfig.APPLICATION_ID,
            expectedProductId = billingConfiguration.productId
        )
    }

    val vipBackendRepository: VipBackendRepository by lazy {
        val httpClient = SecureHttpClient()
        val api = CloudflareVipBackendApi(
            config = vipBackendConfig,
            httpClient = httpClient,
            entitlementVerifier = serverEntitlementVerifier
        )
        VipBackendRepository(
            config = vipBackendConfig,
            api = api,
            entitlementVerifier = serverEntitlementVerifier,
            connectivityChecker = { hasValidatedInternetConnection(appContext) }
        )
    }

    val entitlementRepository: EntitlementRepository by lazy {
        val cipher = AndroidKeystoreEntitlementCipher()
        val codec = ProtectedEntitlementCodec(
            cipher = cipher,
            expectedPackageName = BuildConfig.APPLICATION_ID
        )
        EntitlementRepository(
            storage = DataStoreEntitlementStorage(appContext),
            codec = codec,
            serverVerifier = serverEntitlementVerifier
        )
    }

    val walletSessionStore: com.example.billing.WalletSessionStore by lazy {
        com.example.billing.DataStoreWalletSessionStore(appContext)
    }

    val walletBackendApi: com.example.billing.WalletBackendApi by lazy {
        com.example.billing.CloudflareWalletBackendApi(
            config = vipBackendConfig,
            httpClient = SecureHttpClient()
        )
    }

    val walletRepository: com.example.billing.WalletRepository by lazy {
        val gateway = MyketBillingManager(
            context = appContext,
            config = billingConfiguration
        )
        com.example.billing.WalletRepository(
            backendApi = walletBackendApi,
            sessionStore = walletSessionStore,
            billingGateway = gateway,
            isOnline = { hasValidatedInternetConnection(appContext) },
            buildAuthorizationVerifier = com.example.billing.BuildAuthorizationVerifier(
                trustedPublicKeys = vipBackendConfig.trustedPublicKeys
            )
        )
    }

    val billingRepository: MyketBillingRepository by lazy {
        val gateway = MyketBillingManager(
            context = appContext,
            config = billingConfiguration
        )
        val verifier = MyketPurchaseVerifier(
            config = billingConfiguration,
            signatureVerifier = DefaultMyketSignatureVerifier,
            expectedPackageName = BuildConfig.APPLICATION_ID
        )
        MyketBillingRepository(
            config = billingConfiguration,
            gateway = gateway,
            verifier = verifier,
            entitlementRepository = entitlementRepository,
            backendRepository = vipBackendRepository,
            requireServerVerification = true
        )
    }

    private fun hasValidatedInternetConnection(context: Context): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java) ?: return false
        val network = cm.activeNetwork ?: return false
        val caps = cm.getNetworkCapabilities(network) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
    }
}
