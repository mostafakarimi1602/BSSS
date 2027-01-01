package com.barnamehsaz.runtime

import org.json.JSONArray
import org.json.JSONObject

const val RUNTIME_PREMIUM_PRODUCT_ID = "BUY_VIP"

data class RuntimeGradientStyle(
    val colors: List<String>,
    val direction: String = "ltr"
)

data class RuntimeProject(
    val schemaVersion: Int,
    val appName: String,
    val packageName: String,
    val versionName: String,
    val versionCode: Int,
    val homePageId: Long,
    val adaptiveBgHex: String,
    val profileImageAssetPath: String?,
    val premiumProductId: String,
    val pages: List<RuntimePage>,
    val lists: Map<Long, RuntimeList>,
    val splash: RuntimeSplashConfig? = null
) {
    fun findPageById(id: Long): RuntimePage? = pages.firstOrNull { it.id == id }
    fun findPageByKey(key: String?): RuntimePage? =
        if (key.isNullOrBlank()) null else pages.firstOrNull { it.pageKey == key }
    fun findHomePage(): RuntimePage? =
        findPageById(homePageId) ?: pages.firstOrNull { it.isHomePage } ?: pages.firstOrNull()
}

data class RuntimePage(
    val id: Long,
    val pageKey: String,
    val elementId: String,
    val name: String,
    val title: String,
    val iconKey: String,
    val displayOrder: Int,
    val isHomePage: Boolean,
    val buttons: List<RuntimeButton>,
    val lists: List<RuntimeList>
)

data class RuntimeButton(
    val id: Long,
    val elementId: String,
    val pageId: Long,
    val name: String,
    val displayText: String,
    val backgroundColorHex: String,
    val gradient: RuntimeGradientStyle,
    val textColorHex: String,
    val textSizeSp: Int,
    val widthDp: Int,
    val heightDp: Int,
    val cornerRadiusDp: Int,
    val iconKey: String,
    val iconColorHex: String?,
    val iconPathData: String?,
    val isPremium: Boolean,
    val premiumProductId: String,
    val lockedBgColorHex: String?,
    val lockedTextColorHex: String?,
    val lockedMessage: String?,
    val displayOrder: Int,
    val isEnabled: Boolean,
    val action: RuntimeAction?
)

data class RuntimeList(
    val id: Long,
    val elementId: String,
    val pageId: Long,
    val name: String,
    val title: String,
    val backgroundColorHex: String,
    val gradient: RuntimeGradientStyle,
    val textColorHex: String,
    val textSizeSp: Int,
    val itemSpacingDp: Int,
    val isPremium: Boolean,
    val premiumProductId: String,
    val lockedBgColorHex: String?,
    val lockedTextColorHex: String?,
    val lockedMessage: String?,
    val hiddenByDefault: Boolean,
    val displayOrder: Int,
    val isEnabled: Boolean,
    val items: List<RuntimeListItem>
)

data class RuntimeListItem(
    val id: Long,
    val elementId: String,
    val listId: Long,
    val title: String,
    val subtitle: String,
    val displayOrder: Int,
    val action: RuntimeAction?
)

data class RuntimeAction(
    val type: String,
    val assetPath: String?,
    val displayName: String,
    val messageTitle: String,
    val messageBody: String,
    val targetListId: Long,
    val targetPageId: Long,
    val targetPageKey: String?,
    val url: String,
    val recipientEmail: String = "",
    val subject: String = "",
    val introMessage: String = ""
) {
    companion object {
        const val SHOW_VIDEO = "show_video"
        const val SHOW_IMAGE = "show_image"
        const val PLAY_MUSIC = "play_music"
        const val SHOW_MESSAGE = "show_message"
        const val OPEN_LIST = "open_list"
        const val OPEN_PAGE = "open_page"
        const val OPEN_URL = "open_url"
        const val CONTACT_US = "contact_us"
    }
}

data class RuntimeSplashConfig(
    val enabled: Boolean = false,
    val backgroundType: String = "gradient",
    val bgColorHex: String = "#0B2540",
    val bgGradient: RuntimeGradientStyle = RuntimeGradientStyle(listOf("#0B2540", "#1E40AF"), "ttb"),
    val bgImageAssetPath: String? = null,
    val bgImageScale: String = "crop",
    val bgOffsetX: Float = 0f,
    val bgOffsetY: Float = 0f,
    val logoSource: String = "app_icon",
    val logoAssetPath: String? = null,
    val logoSizeDp: Int = 108,
    val logoOffsetX: Float = 0f,
    val logoOffsetY: Float = -0.06f,
    val title: String = "",
    val showTitle: Boolean = true,
    val subtitle: String = "",
    val showSubtitle: Boolean = true,
    val textColorHex: String = "#FFFFFF",
    val titleSizeSp: Int = 26,
    val subtitleSizeSp: Int = 14,
    val textAlign: String = "center",
    val animationPreset: String = "fade_in_out",
    val durationMs: Int = 2200
)

object RuntimeProjectParser {
    fun parse(jsonText: String): RuntimeProject {
        val root = JSONObject(jsonText)
        val schemaVersion = root.optInt("schemaVersion", 1)
        val appName = root.optString("appName", "برنامه")
        val packageName = root.optString("packageName", "com.example.app")
        val versionName = root.optString("versionName", "1.0.0")
        val versionCode = root.optInt("versionCode", 1)
        val homePageId = root.optLong("homePageId", -1L)
        val adaptiveBgHex = root.optString("adaptiveBgHex", "#0F4C81")
        val profileImageAssetPath = optNullableString(root, "profileImageAssetPath")
        val premiumProductId = root.optString("premiumProductId", RUNTIME_PREMIUM_PRODUCT_ID)
            .ifBlank { RUNTIME_PREMIUM_PRODUCT_ID }

        val allListsMap = LinkedHashMap<Long, RuntimeList>()
        val pagesArray = root.optJSONArray("pages") ?: JSONArray()
        val pages = ArrayList<RuntimePage>(pagesArray.length())

        for (i in 0 until pagesArray.length()) {
            val pObj = pagesArray.getJSONObject(i)
            val buttons = parseButtons(pObj.optJSONArray("buttons"))
            val lists = parseLists(pObj.optJSONArray("lists"))
            lists.forEach { allListsMap[it.id] = it }
            val pageId = pObj.getLong("id")
            pages.add(
                RuntimePage(
                    id = pageId,
                    pageKey = pObj.optString("pageKey", ""),
                    elementId = pObj.optString("elementId", "page_$pageId"),
                    name = pObj.optString("name", ""),
                    title = pObj.optString("title", ""),
                    iconKey = pObj.optString("iconKey", "none"),
                    displayOrder = pObj.optInt("displayOrder", i),
                    isHomePage = pObj.optBoolean("isHomePage", false),
                    buttons = buttons.sortedBy { it.displayOrder },
                    lists = lists.sortedBy { it.displayOrder }
                )
            )
        }

        return RuntimeProject(
            schemaVersion = schemaVersion,
            appName = appName,
            packageName = packageName,
            versionName = versionName,
            versionCode = versionCode,
            homePageId = homePageId,
            adaptiveBgHex = adaptiveBgHex,
            profileImageAssetPath = profileImageAssetPath,
            premiumProductId = premiumProductId,
            pages = pages.sortedBy { it.displayOrder },
            lists = allListsMap,
            splash = parseSplash(root.optJSONObject("splash"), appName)
        )
    }

    private fun parseSplash(o: JSONObject?, defaultAppName: String): RuntimeSplashConfig? {
        if (o == null) return null
        val enabled = o.optBoolean("enabled", false)
        if (!enabled) return RuntimeSplashConfig(enabled = false)
        val bgHex = o.optString("bgColorHex", "#0B2540").ifBlank { "#0B2540" }
        return RuntimeSplashConfig(
            enabled = true,
            backgroundType = o.optString("backgroundType", "gradient").ifBlank { "gradient" },
            bgColorHex = bgHex,
            bgGradient = parseGradient(o.optJSONObject("bgGradient"), bgHex),
            bgImageAssetPath = optNullableString(o, "bgImageAssetPath"),
            bgImageScale = o.optString("bgImageScale", "crop").ifBlank { "crop" },
            bgOffsetX = o.optDouble("bgOffsetX", 0.0).toFloat().coerceIn(-1f, 1f),
            bgOffsetY = o.optDouble("bgOffsetY", 0.0).toFloat().coerceIn(-1f, 1f),
            logoSource = o.optString("logoSource", "app_icon").ifBlank { "app_icon" },
            logoAssetPath = optNullableString(o, "logoAssetPath"),
            logoSizeDp = o.optInt("logoSizeDp", 108).coerceIn(48, 220),
            logoOffsetX = o.optDouble("logoOffsetX", 0.0).toFloat().coerceIn(-0.45f, 0.45f),
            logoOffsetY = o.optDouble("logoOffsetY", -0.06).toFloat().coerceIn(-0.45f, 0.45f),
            title = o.optString("title", defaultAppName),
            showTitle = o.optBoolean("showTitle", true),
            subtitle = o.optString("subtitle", ""),
            showSubtitle = o.optBoolean("showSubtitle", true),
            textColorHex = o.optString("textColorHex", "#FFFFFF").ifBlank { "#FFFFFF" },
            titleSizeSp = o.optInt("titleSizeSp", 26).coerceIn(14, 42),
            subtitleSizeSp = o.optInt("subtitleSizeSp", 14).coerceIn(10, 24),
            textAlign = o.optString("textAlign", "center").ifBlank { "center" },
            animationPreset = o.optString("animationPreset", "fade_in_out").ifBlank { "fade_in_out" },
            durationMs = o.optInt("durationMs", 2200).coerceIn(600, 6000)
        )
    }

    private fun parseButtons(arr: JSONArray?): List<RuntimeButton> {
        if (arr == null) return emptyList()
        val out = ArrayList<RuntimeButton>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val id = o.getLong("id")
            val bgHex = o.optString("backgroundColorHex", "#0F4C81")
            out.add(
                RuntimeButton(
                    id = id,
                    elementId = o.optString("elementId", "btn_$id"),
                    pageId = o.optLong("pageId", 0L),
                    name = o.optString("name", ""),
                    displayText = o.optString("displayText", ""),
                    backgroundColorHex = bgHex,
                    gradient = parseGradient(o.optJSONObject("gradient"), bgHex),
                    textColorHex = o.optString("textColorHex", "#FFFFFF"),
                    textSizeSp = o.optInt("textSizeSp", 15),
                    widthDp = o.optInt("widthDp", -1),
                    heightDp = o.optInt("heightDp", 52),
                    cornerRadiusDp = o.optInt("cornerRadiusDp", 14),
                    iconKey = o.optString("iconKey", "none"),
                    iconColorHex = optNullableString(o, "iconColorHex"),
                    iconPathData = optNullableString(o, "iconPathData"),
                    isPremium = o.optBoolean("isPremium", false),
                    premiumProductId = o.optString("premiumProductId", RUNTIME_PREMIUM_PRODUCT_ID)
                        .ifBlank { RUNTIME_PREMIUM_PRODUCT_ID },
                    lockedBgColorHex = optNullableString(o, "lockedBgColorHex"),
                    lockedTextColorHex = optNullableString(o, "lockedTextColorHex"),
                    lockedMessage = optNullableString(o, "lockedMessage"),
                    displayOrder = o.optInt("displayOrder", i),
                    isEnabled = o.optBoolean("isEnabled", true),
                    action = parseAction(o.optJSONObject("action"))
                )
            )
        }
        return out
    }

    private fun parseLists(arr: JSONArray?): List<RuntimeList> {
        if (arr == null) return emptyList()
        val out = ArrayList<RuntimeList>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val listId = o.getLong("id")
            val bgHex = o.optString("backgroundColorHex", "#FFFFFF")
            val itemsArr = o.optJSONArray("items") ?: JSONArray()
            val items = ArrayList<RuntimeListItem>(itemsArr.length())
            for (j in 0 until itemsArr.length()) {
                val itemObj = itemsArr.getJSONObject(j)
                val itemId = itemObj.getLong("id")
                items.add(
                    RuntimeListItem(
                        id = itemId,
                        elementId = itemObj.optString("elementId", "item_$itemId"),
                        listId = itemObj.optLong("listId", listId),
                        title = itemObj.optString("title", ""),
                        subtitle = itemObj.optString("subtitle", ""),
                        displayOrder = itemObj.optInt("displayOrder", j),
                        action = parseAction(itemObj.optJSONObject("action"))
                    )
                )
            }
            out.add(
                RuntimeList(
                    id = listId,
                    elementId = o.optString("elementId", "list_$listId"),
                    pageId = o.optLong("pageId", 0L),
                    name = o.optString("name", ""),
                    title = o.optString("title", ""),
                    backgroundColorHex = bgHex,
                    gradient = parseGradient(o.optJSONObject("gradient"), bgHex),
                    textColorHex = o.optString("textColorHex", "#141C24"),
                    textSizeSp = o.optInt("textSizeSp", 15),
                    itemSpacingDp = o.optInt("itemSpacingDp", 8),
                    isPremium = o.optBoolean("isPremium", false),
                    premiumProductId = o.optString("premiumProductId", RUNTIME_PREMIUM_PRODUCT_ID)
                        .ifBlank { RUNTIME_PREMIUM_PRODUCT_ID },
                    lockedBgColorHex = optNullableString(o, "lockedBgColorHex"),
                    lockedTextColorHex = optNullableString(o, "lockedTextColorHex"),
                    lockedMessage = optNullableString(o, "lockedMessage"),
                    hiddenByDefault = o.optBoolean("hiddenByDefault", true),
                    displayOrder = o.optInt("displayOrder", i),
                    isEnabled = o.optBoolean("isEnabled", true),
                    items = items.sortedBy { it.displayOrder }
                )
            )
        }
        return out
    }

    private fun parseGradient(obj: JSONObject?, fallbackHex: String): RuntimeGradientStyle {
        if (obj == null) return RuntimeGradientStyle(listOf(fallbackHex), "ltr")
        val dir = obj.optString("direction", "ltr").ifBlank { "ltr" }
        val arr = obj.optJSONArray("colors") ?: return RuntimeGradientStyle(listOf(fallbackHex), dir)
        val colors = ArrayList<String>(arr.length())
        for (i in 0 until arr.length()) {
            val hex = arr.optString(i, "").trim()
            if (hex.isNotEmpty()) colors.add(hex)
        }
        return RuntimeGradientStyle(
            colors = colors.take(4).ifEmpty { listOf(fallbackHex) },
            direction = dir
        )
    }

    private fun parseAction(o: JSONObject?): RuntimeAction? {
        if (o == null) return null
        val type = o.optString("type", "").trim()
        if (type.isEmpty()) return null
        return RuntimeAction(
            type = type,
            assetPath = o.optString("assetPath", "").ifBlank { null },
            displayName = o.optString("displayName", ""),
            messageTitle = o.optString("title", ""),
            messageBody = o.optString("body", ""),
            targetListId = o.optLong("targetListId", -1L),
            targetPageId = o.optLong("targetPageId", -1L),
            targetPageKey = optNullableString(o, "targetPageKey"),
            url = o.optString("url", ""),
            recipientEmail = o.optString("recipientEmail", ""),
            subject = o.optString("subject", ""),
            introMessage = o.optString("introMessage", "")
        )
    }

    private fun optNullableString(obj: JSONObject, key: String): String? {
        if (!obj.has(key) || obj.isNull(key)) return null
        return obj.optString(key, "").takeIf { it.isNotBlank() && it != "null" }
    }
}
