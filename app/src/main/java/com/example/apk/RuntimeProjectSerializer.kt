package com.example.apk

import com.example.models.ActionConfig
import com.example.models.ActionSourceType
import com.example.models.ActionType
import com.example.models.ActionValidator
import com.example.models.AppIconLibrary
import com.example.models.AppProject
import com.example.models.ElementAction
import com.example.models.EmailValidator
import com.example.models.GradientStyleCodec
import com.example.models.MediaKind
import com.example.models.PREMIUM_PRODUCT_ID
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.models.ProjectPage
import com.example.models.SplashConfigCodec
import com.example.models.SplashLogoSource
import com.example.models.SplashBackgroundType
import com.example.storage.ProjectMediaStorage
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

data class SerializedRuntimeProject(
    val jsonText: String,
    val mediaItems: List<MediaPackagingItem>,
    val issues: List<BuildValidationIssue>,
    val totalMediaCount: Int,
    val validMediaCount: Int,
    val missingMediaCount: Int,
    val totalMediaBytes: Long
)

object RuntimeProjectSerializer {
    const val RUNTIME_JSON_ASSET_PATH = "assets/barnamehsaz_project.json"
    const val RUNTIME_MEDIA_ASSET_ROOT = "project_media"
    private const val RUNTIME_SCHEMA_VERSION = 3

    fun serialize(
        project: AppProject,
        config: BuildConfigSpec,
        pages: List<ProjectPage>,
        buttons: List<ProjectButton>,
        lists: List<ProjectList>,
        actions: List<ElementAction>,
        mediaStorage: ProjectMediaStorage
    ): SerializedRuntimeProject {
        val issues = mutableListOf<BuildValidationIssue>()
        issues.addAll(BuildConfigValidator.validate(config))

        if (pages.isEmpty()) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.NO_PAGES,
                    "پروژه باید حداقل یک صفحه داشته باشد."
                )
            )
        }
        val homePages = pages.filter { it.isHomePage }
        if (pages.isNotEmpty() && homePages.size != 1) {
            issues.add(
                BuildValidationIssue(
                    BuildValidationErrorCode.HOME_PAGE_INVALID,
                    "پروژه باید دقیقاً یک صفحه اصلی داشته باشد (تعداد فعلی: ${homePages.size})."
                )
            )
        }
        val pageIdSet = pages.map { it.id }.toSet()
        val listIdSet = lists.map { it.id }.toSet()
        val pageById = pages.associateBy { it.id }

        val buttonActions = actions
            .filter { it.sourceType == ActionSourceType.BUTTON }
            .associateBy { it.sourceElementId }
        val itemActions = actions
            .filter { it.sourceType == ActionSourceType.LIST_ITEM }
            .associateBy { it.sourceElementId }

        val mediaByRelativePath = LinkedHashMap<String, MediaPackagingItem>()
        val assetPathByRelativePath = LinkedHashMap<String, String>()
        var totalMediaRefs = 0
        var validMediaRefs = 0
        var missingMediaRefs = 0

        fun registerMedia(
            relativePath: String,
            kind: MediaKind,
            expectedSha256: String?,
            displayName: String
        ): String? {
            totalMediaRefs++
            val existingAsset = assetPathByRelativePath[relativePath]
            if (existingAsset != null) {
                validMediaRefs++
                return existingAsset
            }
            val file = mediaStorage.resolveSafeMediaFile(project.storageId, relativePath)
            if (file == null || !file.exists() || !file.isFile || file.length() <= 0L) {
                missingMediaRefs++
                issues.add(
                    BuildValidationIssue(
                        BuildValidationErrorCode.MISSING_MEDIA,
                        "فایل رسانه «${displayName.ifBlank { relativePath.substringAfterLast('/') }}» یافت نشد یا خالی است."
                    )
                )
                return null
            }
            if (!expectedSha256.isNullOrBlank()) {
                val actualHash = computeSha256(file)
                if (!actualHash.equals(expectedSha256, ignoreCase = true)) {
                    missingMediaRefs++
                    issues.add(
                        BuildValidationIssue(
                            BuildValidationErrorCode.CORRUPTED_MEDIA,
                            "فایل رسانه «${displayName.ifBlank { file.name }}» تغییر کرده یا آسیب دیده است."
                        )
                    )
                    return null
                }
            }
            val safeFileName = file.name.replace(Regex("[^A-Za-z0-9._-]"), "_")
            val assetRelPath = "$RUNTIME_MEDIA_ASSET_ROOT/${kind.folderName}/$safeFileName"
            assetPathByRelativePath[relativePath] = assetRelPath
            mediaByRelativePath[relativePath] = MediaPackagingItem(
                localFile = file,
                relativeProjectPath = relativePath,
                assetPath = assetRelPath,
                kind = kind,
                sizeBytes = file.length(),
                sha256 = expectedSha256
            )
            validMediaRefs++
            return assetRelPath
        }

        fun encodeAction(action: ElementAction?, sourceLabel: String): JSONObject? {
            if (action == null) return null
            val obj = JSONObject()
            obj.put("type", action.actionType.key)
            when (val c = action.config) {
                is ActionConfig.ShowImage -> {
                    val assetPath = registerMedia(c.mediaRelativePath, MediaKind.IMAGE, c.sha256, c.displayName)
                    obj.put("assetPath", assetPath ?: "")
                    obj.put("displayName", c.displayName)
                }
                is ActionConfig.ShowVideo -> {
                    val assetPath = registerMedia(c.mediaRelativePath, MediaKind.VIDEO, c.sha256, c.displayName)
                    obj.put("assetPath", assetPath ?: "")
                    obj.put("displayName", c.displayName)
                }
                is ActionConfig.PlayMusic -> {
                    val assetPath = registerMedia(c.mediaRelativePath, MediaKind.AUDIO, c.sha256, c.displayName)
                    obj.put("assetPath", assetPath ?: "")
                    obj.put("displayName", c.displayName)
                }
                is ActionConfig.ShowMessage -> {
                    obj.put("title", c.title)
                    obj.put("body", c.body)
                }
                is ActionConfig.OpenList -> {
                    if (c.targetListId !in listIdSet) {
                        issues.add(
                            BuildValidationIssue(
                                BuildValidationErrorCode.INVALID_ACTION_REFERENCE,
                                "عملیات «باز کردن فهرست» در «$sourceLabel» به فهرست ناموجود اشاره دارد."
                            )
                        )
                    }
                    obj.put("targetListId", c.targetListId)
                }
                is ActionConfig.OpenPage -> {
                    val resolvedPage = pageById[c.targetPageId]
                        ?: pages.firstOrNull { !c.targetPageKey.isNullOrBlank() && it.pageKey == c.targetPageKey }
                    if (resolvedPage == null || resolvedPage.id !in pageIdSet) {
                        issues.add(
                            BuildValidationIssue(
                                BuildValidationErrorCode.INVALID_ACTION_REFERENCE,
                                "عملیات «باز کردن صفحه» در «$sourceLabel» به صفحه ناموجود اشاره دارد."
                            )
                        )
                    }
                    obj.put("targetPageId", resolvedPage?.id ?: c.targetPageId)
                    obj.put("targetPageKey", resolvedPage?.pageKey ?: c.targetPageKey ?: JSONObject.NULL)
                }
                is ActionConfig.OpenUrl -> {
                    if (!ActionValidator.isValidHttpUrl(c.url)) {
                        issues.add(
                            BuildValidationIssue(
                                BuildValidationErrorCode.INVALID_URL,
                                "نشانی وب در «$sourceLabel» نامعتبر است: ${c.url}"
                            )
                        )
                    }
                    obj.put("url", c.url.trim())
                }
                is ActionConfig.ContactUs -> {
                    if (!EmailValidator.isValid(c.recipientEmail)) {
                        issues.add(
                            BuildValidationIssue(
                                BuildValidationErrorCode.INVALID_ACTION_REFERENCE,
                                "ایمیل گیرنده در «$sourceLabel» نامعتبر است: ${c.recipientEmail}"
                            )
                        )
                    }
                    obj.put("recipientEmail", c.recipientEmail.trim())
                    obj.put("subject", c.subject.trim())
                    obj.put("introMessage", c.introMessage.trim())
                }
            }
            return obj
        }

        val sortedPages = pages.sortedBy { it.displayOrder }
        val pagesArray = JSONArray()
        for (page in sortedPages) {
            val pageButtons = buttons
                .filter { it.pageId == page.id }
                .sortedBy { it.displayOrder }
            val pageLists = lists
                .filter { it.pageId == page.id }
                .sortedBy { it.displayOrder }

            val buttonsArray = JSONArray()
            for (btn in pageButtons) {
                val action = buttonActions[btn.id]
                val actionJson = encodeAction(action, btn.displayText.ifBlank { btn.name })
                // Preserve legacy Phase 4 targetPageKey fallback if no explicit action record exists
                val effectiveActionJson = actionJson ?: btn.targetPageKey?.takeIf { it.isNotBlank() }?.let { key ->
                    val target = pages.firstOrNull { it.pageKey == key }
                    if (target != null) {
                        JSONObject().apply {
                            put("type", ActionType.OPEN_PAGE.key)
                            put("targetPageId", target.id)
                            put("targetPageKey", target.pageKey)
                        }
                    } else null
                }
                val effectiveIconKey = btn.effectiveIconKey
                val iconDef = AppIconLibrary.findByKey(effectiveIconKey)
                val gradientObj = GradientStyleCodec.toJsonObject(btn.effectiveGradientStyle)
                buttonsArray.put(
                    JSONObject().apply {
                        put("id", btn.id)
                        put("elementId", btn.effectiveElementId)
                        put("pageId", btn.pageId)
                        put("name", btn.name)
                        put("displayText", btn.displayText)
                        put("backgroundColorHex", btn.effectiveGradientStyle.primaryColorHex)
                        put("gradient", gradientObj)
                        put("textColorHex", btn.textColorHex)
                        put("textSizeSp", btn.textSizeSp)
                        put("widthDp", btn.widthDp)
                        put("heightDp", btn.heightDp)
                        put("cornerRadiusDp", btn.cornerRadiusDp)
                        put("iconKey", effectiveIconKey)
                        put("iconColorHex", btn.iconColorHex ?: JSONObject.NULL)
                        put("iconPathData", iconDef?.vectorPathData ?: JSONObject.NULL)
                        put("isPremium", btn.isPremium)
                        put("premiumProductId", PREMIUM_PRODUCT_ID)
                        put("lockedBgColorHex", btn.lockedBgColorHex ?: JSONObject.NULL)
                        put("lockedTextColorHex", btn.lockedTextColorHex ?: JSONObject.NULL)
                        put("lockedMessage", btn.lockedMessage ?: JSONObject.NULL)
                        put("displayOrder", btn.displayOrder)
                        put("isEnabled", btn.isEnabled)
                        if (effectiveActionJson != null) {
                            put("action", effectiveActionJson)
                        }
                    }
                )
            }

            val listsArray = JSONArray()
            for (lst in pageLists) {
                val itemsArray = JSONArray()
                for (item in lst.items.sortedBy { it.displayOrder }) {
                    val itemActionJson = encodeAction(itemActions[item.id], item.title)
                    itemsArray.put(
                        JSONObject().apply {
                            put("id", item.id)
                            put("elementId", item.effectiveElementId)
                            put("listId", item.listId)
                            put("title", item.title)
                            put("subtitle", item.subtitle)
                            put("displayOrder", item.displayOrder)
                            if (itemActionJson != null) {
                                put("action", itemActionJson)
                            }
                        }
                    )
                }
                val listGradientObj = GradientStyleCodec.toJsonObject(lst.effectiveGradientStyle)
                listsArray.put(
                    JSONObject().apply {
                        put("id", lst.id)
                        put("elementId", lst.effectiveElementId)
                        put("pageId", lst.pageId)
                        put("name", lst.name)
                        put("title", lst.title)
                        put("backgroundColorHex", lst.effectiveGradientStyle.primaryColorHex)
                        put("gradient", listGradientObj)
                        put("textColorHex", lst.textColorHex)
                        put("textSizeSp", lst.textSizeSp)
                        put("itemSpacingDp", lst.itemSpacingDp)
                        put("isPremium", lst.isPremium)
                        put("premiumProductId", PREMIUM_PRODUCT_ID)
                        put("lockedBgColorHex", lst.lockedBgColorHex ?: JSONObject.NULL)
                        put("lockedTextColorHex", lst.lockedTextColorHex ?: JSONObject.NULL)
                        put("lockedMessage", lst.lockedMessage ?: JSONObject.NULL)
                        put("hiddenByDefault", true)
                        put("displayOrder", lst.displayOrder)
                        put("isEnabled", lst.isEnabled)
                        put("items", itemsArray)
                    }
                )
            }

            pagesArray.put(
                JSONObject().apply {
                    put("id", page.id)
                    put("pageKey", page.pageKey)
                    put("elementId", page.effectiveElementId)
                    put("name", page.name)
                    put("title", page.title)
                    put("iconKey", page.iconKey.key)
                    put("displayOrder", page.displayOrder)
                    put("isHomePage", page.isHomePage)
                    put("buttons", buttonsArray)
                    put("lists", listsArray)
                }
            )
        }

        // Package separate profile image into runtime APK assets if present
        val profileImageAssetPath = project.profileImagePath?.takeIf { it.isNotBlank() }?.let { rel ->
            val file = mediaStorage.resolveSafeMediaFile(project.storageId, rel)
            if (file != null && file.exists() && file.isFile && file.length() > 0L) {
                val assetRelPath = "$RUNTIME_MEDIA_ASSET_ROOT/profile/profile_512.png"
                mediaByRelativePath[rel] = MediaPackagingItem(
                    localFile = file,
                    relativeProjectPath = rel,
                    assetPath = assetRelPath,
                    kind = MediaKind.IMAGE,
                    sizeBytes = file.length(),
                    sha256 = null
                )
                assetRelPath
            } else {
                null
            }
        }

        // Package splash screen config and independent local image assets
        val splashConfig = SplashConfigCodec.decode(project.splashConfigJson)
        val splashJson = if (splashConfig.enabled) {
            fun packageSplashAsset(relativePath: String?, targetFileName: String): String? {
                if (relativePath.isNullOrBlank()) return null
                val candidate = if (relativePath.contains("/media/")) {
                    mediaStorage.resolveSafeMediaFile(project.storageId, relativePath)
                } else {
                    null
                } ?: return null
                if (!candidate.exists() || !candidate.isFile || candidate.length() <= 0L) return null
                val assetRelPath = "$RUNTIME_MEDIA_ASSET_ROOT/splash/$targetFileName"
                mediaByRelativePath[relativePath] = MediaPackagingItem(
                    localFile = candidate,
                    relativeProjectPath = relativePath,
                    assetPath = assetRelPath,
                    kind = MediaKind.IMAGE,
                    sizeBytes = candidate.length(),
                    sha256 = null
                )
                return assetRelPath
            }

            fun packageProjectIconForSplash(): String? {
                val iconRel = project.iconFilePath?.takeIf { it.isNotBlank() } ?: return null
                val projectDir = mediaStorage.getMediaDirectory(project.storageId, MediaKind.IMAGE).parentFile?.parentFile
                    ?: return null
                val iconFile = File(projectDir, "icon/icon_512.png").takeIf { it.exists() && it.isFile && it.length() > 0L }
                    ?: return null
                val assetRelPath = "$RUNTIME_MEDIA_ASSET_ROOT/splash/app_icon_512.png"
                mediaByRelativePath[iconRel] = MediaPackagingItem(
                    localFile = iconFile,
                    relativeProjectPath = iconRel,
                    assetPath = assetRelPath,
                    kind = MediaKind.IMAGE,
                    sizeBytes = iconFile.length(),
                    sha256 = null
                )
                return assetRelPath
            }

            val bgAssetPath = if (splashConfig.backgroundType == SplashBackgroundType.IMAGE) {
                packageSplashAsset(splashConfig.bgImageRelativePath, "splash_bg.jpg")
            } else null

            val logoAssetPath = when (splashConfig.logoSource) {
                SplashLogoSource.CUSTOM_IMAGE ->
                    packageSplashAsset(splashConfig.customLogoRelativePath, "splash_logo.png")
                        ?: packageProjectIconForSplash()
                SplashLogoSource.APP_ICON -> packageProjectIconForSplash()
                SplashLogoSource.NONE -> null
            }

            JSONObject().apply {
                put("enabled", true)
                put("backgroundType", splashConfig.backgroundType.key)
                put("bgColorHex", splashConfig.bgColorHex)
                put("bgGradient", GradientStyleCodec.toJsonObject(splashConfig.bgGradient))
                put("bgImageAssetPath", bgAssetPath ?: JSONObject.NULL)
                put("bgImageScale", splashConfig.bgImageScale.key)
                put("bgOffsetX", splashConfig.bgOffsetX.toDouble())
                put("bgOffsetY", splashConfig.bgOffsetY.toDouble())
                put("logoSource", splashConfig.logoSource.key)
                put("logoAssetPath", logoAssetPath ?: JSONObject.NULL)
                put("logoSizeDp", splashConfig.logoSizeDp)
                put("logoOffsetX", splashConfig.logoOffsetX.toDouble())
                put("logoOffsetY", splashConfig.logoOffsetY.toDouble())
                put("title", splashConfig.title.ifBlank { config.appName.trim() })
                put("showTitle", splashConfig.showTitle)
                put("subtitle", splashConfig.subtitle)
                put("showSubtitle", splashConfig.showSubtitle)
                put("textColorHex", splashConfig.textColorHex)
                put("titleSizeSp", splashConfig.titleSizeSp)
                put("subtitleSizeSp", splashConfig.subtitleSizeSp)
                put("textAlign", splashConfig.textAlign.key)
                put("animationPreset", splashConfig.animationPreset.key)
                put("durationMs", splashConfig.durationMs)
            }
        } else {
            JSONObject().apply {
                put("enabled", false)
            }
        }

        val root = JSONObject().apply {
            put("schemaVersion", RUNTIME_SCHEMA_VERSION)
            put("appName", config.appName.trim())
            put("packageName", config.packageName.trim())
            put("versionName", config.versionName.trim())
            put("versionCode", config.versionCode)
            put("homePageId", homePages.firstOrNull()?.id ?: -1L)
            put("adaptiveBgHex", project.adaptiveBgHex)
            put("profileImageAssetPath", profileImageAssetPath ?: JSONObject.NULL)
            put("premiumProductId", PREMIUM_PRODUCT_ID)
            put("splash", splashJson)
            put("pages", pagesArray)
        }

        val uniqueMedia = mediaByRelativePath.values.toList()
        return SerializedRuntimeProject(
            jsonText = root.toString(),
            mediaItems = uniqueMedia,
            issues = issues,
            totalMediaCount = totalMediaRefs,
            validMediaCount = validMediaRefs,
            missingMediaCount = missingMediaRefs,
            totalMediaBytes = uniqueMedia.sumOf { it.sizeBytes }
        )
    }

    private fun computeSha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val read = input.read(buf)
                if (read <= 0) break
                digest.update(buf, 0, read)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
