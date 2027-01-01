package com.example.apk

import androidx.compose.runtime.Immutable
import com.example.models.MediaKind
import java.io.File

@Immutable
data class BuildConfigSpec(
    val projectId: Long,
    val appName: String,
    val packageName: String,
    val versionName: String = "1.0.0",
    val versionCode: Int = 1
)

enum class BuildStage {
    IDLE,
    VALIDATING,
    PREPARING_WORKSPACE,
    PACKAGING_PROJECT,
    PATCHING_MANIFEST,
    PACKAGING_ICONS,
    PACKAGING_MEDIA,
    ALIGNING_ARCHIVE,
    PREPARING_KEYSTORE,
    SIGNING_APK,
    VERIFYING_APK,
    EXPORTING_OUTPUT,
    COMPLETED,
    FAILED,
    CANCELLED
}

enum class BuildLogLevel {
    INFO,
    SUCCESS,
    WARNING,
    ERROR
}

@Immutable
data class BuildLogEntry(
    val timestampMillis: Long = System.currentTimeMillis(),
    val stage: BuildStage,
    val message: String,
    val level: BuildLogLevel = BuildLogLevel.INFO
)

enum class BuildValidationErrorCode {
    APP_NAME_EMPTY,
    APP_NAME_TOO_LONG,
    PACKAGE_NAME_INVALID,
    PACKAGE_NAME_RESERVED,
    PACKAGE_NAME_COLLIDES_BUILDER,
    VERSION_NAME_EMPTY,
    VERSION_NAME_INVALID,
    VERSION_CODE_INVALID,
    NO_PAGES,
    HOME_PAGE_INVALID,
    MISSING_MEDIA,
    CORRUPTED_MEDIA,
    INVALID_ACTION_REFERENCE,
    INVALID_URL,
    TEMPLATE_MISSING,
    INSUFFICIENT_STORAGE
}

@Immutable
data class BuildValidationIssue(
    val code: BuildValidationErrorCode,
    val message: String,
    val isBlocking: Boolean = true
)

data class MediaPackagingItem(
    val localFile: File,
    val relativeProjectPath: String,
    val assetPath: String,
    val kind: MediaKind,
    val sizeBytes: Long,
    val sha256: String?
)

@Immutable
data class BuildValidationReport(
    val isValid: Boolean,
    val issues: List<BuildValidationIssue>,
    val totalMediaCount: Int,
    val validMediaCount: Int,
    val missingMediaCount: Int,
    val totalMediaBytes: Long,
    val pageCount: Int,
    val buttonCount: Int,
    val listCount: Int,
    val actionCount: Int,
    val templateAvailable: Boolean,
    val availableStorageBytes: Long?
) {
    val blockingIssues: List<BuildValidationIssue>
        get() = issues.filter { it.isBlocking }
}

@Immutable
data class SigningIdentityInfo(
    val projectId: Long,
    val alias: String,
    val subjectDn: String,
    val sha256Fingerprint: String,
    val createdAtEpochMillis: Long,
    val validUntilEpochMillis: Long,
    val storageProtectionMode: String,
    val exists: Boolean
)

data class ParsedManifestInfo(
    val packageName: String?,
    val versionCode: Int?,
    val versionName: String?,
    val appLabel: String?,
    val hasLauncherActivity: Boolean,
    val isDebuggable: Boolean
)

data class SignatureVerificationResult(
    val v2Valid: Boolean,
    val v1Valid: Boolean,
    val signerSha256: String?,
    val errorMessage: String? = null
) {
    val isValid: Boolean get() = v2Valid
}

data class ApkValidationReport(
    val isValid: Boolean,
    val fileExists: Boolean,
    val validZip: Boolean,
    val manifestInfo: ParsedManifestInfo?,
    val manifestMatches: Boolean,
    val hasClassesDex: Boolean,
    val hasResourcesArsc: Boolean,
    val resourcesArscAlignedAndStored: Boolean,
    val hasLauncherIcons: Boolean,
    val hasProjectJson: Boolean,
    val allMediaAssetsPresent: Boolean,
    val signatureResult: SignatureVerificationResult,
    val errors: List<String>
)

@Immutable
data class BuildOutputSummary(
    val projectId: Long,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val outputFileName: String,
    val displayLocation: String,
    val exportedUriString: String?,
    val internalApkPath: String,
    val sizeBytes: Long,
    val signatureSha256: String,
    val builtAtEpochMillis: Long,
    val validationPassed: Boolean
)

@Immutable
data class BuildRecord(
    val id: Long,
    val projectId: Long,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val status: String,
    val outputFileName: String?,
    val outputLocation: String?,
    val sizeBytes: Long,
    val signatureSha256: String?,
    val errorMessage: String?,
    val createdAtEpochMillis: Long
)

@Immutable
data class BuildProgressState(
    val stage: BuildStage = BuildStage.IDLE,
    val progress: Float = 0f,
    val statusText: String = "",
    val logs: List<BuildLogEntry> = emptyList(),
    val isRunning: Boolean = false,
    val output: BuildOutputSummary? = null,
    val errorMessage: String? = null
)

object BuildConfigValidator {
    private val PACKAGE_REGEX = Regex("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$")
    private val VERSION_NAME_REGEX = Regex("^[0-9A-Za-z][0-9A-Za-z._\\-+]{0,31}$")
    private val JAVA_KEYWORDS = setOf(
        "abstract", "assert", "boolean", "break", "byte", "case", "catch", "char",
        "class", "const", "continue", "default", "do", "double", "else", "enum",
        "extends", "final", "finally", "float", "for", "goto", "if", "implements",
        "import", "instanceof", "int", "interface", "long", "native", "new", "package",
        "private", "protected", "public", "return", "short", "static", "strictfp",
        "super", "switch", "synchronized", "this", "throw", "throws", "transient",
        "try", "void", "volatile", "while", "true", "false", "null"
    )
    const val BUILDER_PACKAGE_ID = "com.barnamehsaz.app"
    const val MAX_APP_NAME_LENGTH = 40

    fun validate(config: BuildConfigSpec): List<BuildValidationIssue> {
        val issues = mutableListOf<BuildValidationIssue>()
        val trimmedName = config.appName.trim()
        if (trimmedName.isEmpty()) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.APP_NAME_EMPTY,
                    "نام برنامه نمی‌تواند خالی باشد."
                )
            )
        } else if (trimmedName.length > MAX_APP_NAME_LENGTH) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.APP_NAME_TOO_LONG,
                    "نام برنامه باید حداکثر $MAX_APP_NAME_LENGTH نویسه باشد."
                )
            )
        }

        val pkg = config.packageName.trim()
        if (!PACKAGE_REGEX.matches(pkg)) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.PACKAGE_NAME_INVALID,
                    "شناسه بسته باید حداقل دو بخش انگلیسی با نقطه باشد (مثال: com.example.myapp)."
                )
            )
        } else {
            val segments = pkg.split('.')
            if (segments.any { it in JAVA_KEYWORDS }) {
                issues.add(
                    BuildValidationIssue(
                        BuildValidationErrorCode.PACKAGE_NAME_RESERVED,
                        "شناسه بسته نباید شامل کلمات کلیدی رزروشده جاوا باشد."
                    )
                )
            }
            if (pkg.equals(BUILDER_PACKAGE_ID, ignoreCase = true)) {
                issues.add(
                    BuildValidationIssue(
                        BuildValidationErrorCode.PACKAGE_NAME_COLLIDES_BUILDER,
                        "شناسه بسته نمی‌تواند با شناسه برنامه برنامه‌ساز ($BUILDER_PACKAGE_ID) یکسان باشد."
                    )
                )
            }
        }

        val verName = config.versionName.trim()
        if (verName.isEmpty()) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.VERSION_NAME_EMPTY,
                    "نام نسخه نمی‌تواند خالی باشد."
                )
            )
        } else if (!VERSION_NAME_REGEX.matches(verName)) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.VERSION_NAME_INVALID,
                    "نام نسخه فقط می‌تواند شامل حروف انگلیسی، عدد، نقطه، خط تیره و + باشد."
                )
            )
        }

        if (config.versionCode < 1) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.VERSION_CODE_INVALID,
                    "کد نسخه باید عدد صحیح مثبت (۱ یا بیشتر) باشد."
                )
            )
        }
        return issues
    }
}
