package com.example.models

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject

enum class SplashBackgroundType(val key: String) {
    SOLID("solid"),
    GRADIENT("gradient"),
    IMAGE("image");

    companion object {
        fun fromKey(value: String?): SplashBackgroundType =
            entries.firstOrNull { it.key.equals(value, ignoreCase = true) } ?: SOLID
    }
}

enum class SplashImageScale(val key: String) {
    CROP("crop"),
    FIT("fit"),
    FILL("fill");

    companion object {
        fun fromKey(value: String?): SplashImageScale =
            entries.firstOrNull { it.key.equals(value, ignoreCase = true) } ?: CROP
    }
}

enum class SplashLogoSource(val key: String) {
    APP_ICON("app_icon"),
    CUSTOM_IMAGE("custom_image"),
    NONE("none");

    companion object {
        fun fromKey(value: String?): SplashLogoSource =
            entries.firstOrNull { it.key.equals(value, ignoreCase = true) } ?: APP_ICON
    }
}

enum class SplashTextAlign(val key: String) {
    CENTER("center"),
    START("start"),
    END("end");

    companion object {
        fun fromKey(value: String?): SplashTextAlign =
            entries.firstOrNull { it.key.equals(value, ignoreCase = true) } ?: CENTER
    }
}

enum class SplashAnimationPreset(
    val key: String,
    val defaultDurationMs: Int
) {
    FADE_IN_OUT("fade_in_out", 2200),
    ZOOM_IN("zoom_in", 2000),
    ZOOM_OUT("zoom_out", 2000),
    SLIDE_IN("slide_in", 2100),
    ROTATE("rotate", 2200),
    PULSE("pulse", 2400),
    FLOATING("floating", 2600),
    GLOW("glow", 2500),
    TYPEWRITER("typewriter", 2600),
    PARTICLES("particles", 2700);

    companion object {
        fun fromKey(value: String?): SplashAnimationPreset =
            entries.firstOrNull { it.key.equals(value, ignoreCase = true) } ?: FADE_IN_OUT
    }
}

enum class SplashTemplateId(val key: String) {
    MINIMAL("minimal"),
    MODERN_TECH("modern_tech"),
    GRADIENT("gradient"),
    DARK_PREMIUM("dark_premium"),
    COLORFUL("colorful"),
    ELEGANT("elegant");

    companion object {
        fun fromKey(value: String?): SplashTemplateId? =
            entries.firstOrNull { it.key.equals(value, ignoreCase = true) }
    }
}

@Immutable
data class SplashScreenConfig(
    val enabled: Boolean = false,
    val templateId: SplashTemplateId? = null,
    val backgroundType: SplashBackgroundType = SplashBackgroundType.GRADIENT,
    val bgColorHex: String = "#0B2540",
    val bgGradient: BackgroundGradientStyle = BackgroundGradientStyle(
        colors = listOf("#0B2540", "#1E40AF"),
        direction = GradientDirection.TOP_TO_BOTTOM
    ),
    val bgImageRelativePath: String? = null,
    val bgImageScale: SplashImageScale = SplashImageScale.CROP,
    val bgOffsetX: Float = 0f,
    val bgOffsetY: Float = 0f,
    val logoSource: SplashLogoSource = SplashLogoSource.APP_ICON,
    val customLogoRelativePath: String? = null,
    val logoSizeDp: Int = DEFAULT_LOGO_SIZE_DP,
    val logoOffsetX: Float = 0f,
    val logoOffsetY: Float = -0.06f,
    val title: String = "",
    val showTitle: Boolean = true,
    val subtitle: String = "",
    val showSubtitle: Boolean = true,
    val textColorHex: String = "#FFFFFF",
    val titleSizeSp: Int = DEFAULT_TITLE_SIZE_SP,
    val subtitleSizeSp: Int = DEFAULT_SUBTITLE_SIZE_SP,
    val textAlign: SplashTextAlign = SplashTextAlign.CENTER,
    val animationPreset: SplashAnimationPreset = SplashAnimationPreset.FADE_IN_OUT,
    val durationMs: Int = DEFAULT_DURATION_MS
) {
    fun normalized(): SplashScreenConfig = copy(
        bgColorHex = ColorHexUtils.normalizeHex(bgColorHex, "#0B2540"),
        bgGradient = bgGradient.normalized("#0B2540"),
        bgOffsetX = bgOffsetX.coerceIn(-1f, 1f),
        bgOffsetY = bgOffsetY.coerceIn(-1f, 1f),
        logoSizeDp = logoSizeDp.coerceIn(MIN_LOGO_SIZE_DP, MAX_LOGO_SIZE_DP),
        logoOffsetX = logoOffsetX.coerceIn(-0.45f, 0.45f),
        logoOffsetY = logoOffsetY.coerceIn(-0.45f, 0.45f),
        title = title.trim().take(MAX_TITLE_LENGTH),
        subtitle = subtitle.trim().take(MAX_SUBTITLE_LENGTH),
        textColorHex = ColorHexUtils.normalizeHex(textColorHex, "#FFFFFF"),
        titleSizeSp = titleSizeSp.coerceIn(MIN_TITLE_SIZE_SP, MAX_TITLE_SIZE_SP),
        subtitleSizeSp = subtitleSizeSp.coerceIn(MIN_SUBTITLE_SIZE_SP, MAX_SUBTITLE_SIZE_SP),
        durationMs = durationMs.coerceIn(MIN_DURATION_MS, MAX_DURATION_MS)
    )

    fun referencedMediaPaths(): List<String> = buildList {
        bgImageRelativePath?.takeIf { it.isNotBlank() }?.let(::add)
        customLogoRelativePath?.takeIf { it.isNotBlank() }?.let(::add)
    }.distinct()

    companion object {
        const val MIN_DURATION_MS = 600
        const val MAX_DURATION_MS = 6000
        const val DEFAULT_DURATION_MS = 2200

        const val MIN_LOGO_SIZE_DP = 48
        const val MAX_LOGO_SIZE_DP = 220
        const val DEFAULT_LOGO_SIZE_DP = 108

        const val MIN_TITLE_SIZE_SP = 14
        const val MAX_TITLE_SIZE_SP = 42
        const val DEFAULT_TITLE_SIZE_SP = 26

        const val MIN_SUBTITLE_SIZE_SP = 10
        const val MAX_SUBTITLE_SIZE_SP = 24
        const val DEFAULT_SUBTITLE_SIZE_SP = 14

        const val MAX_TITLE_LENGTH = 80
        const val MAX_SUBTITLE_LENGTH = 140
    }
}

object SplashConfigCodec {
    private const val SCHEMA_VERSION = 1

    fun encode(config: SplashScreenConfig?): String? {
        if (config == null) return null
        val norm = config.normalized()
        return JSONObject().apply {
            put("version", SCHEMA_VERSION)
            put("enabled", norm.enabled)
            put("templateId", norm.templateId?.key ?: JSONObject.NULL)
            put("backgroundType", norm.backgroundType.key)
            put("bgColorHex", norm.bgColorHex)
            put("bgGradient", GradientStyleCodec.toJsonObject(norm.bgGradient))
            put("bgImageRelativePath", norm.bgImageRelativePath ?: JSONObject.NULL)
            put("bgImageScale", norm.bgImageScale.key)
            put("bgOffsetX", norm.bgOffsetX.toDouble())
            put("bgOffsetY", norm.bgOffsetY.toDouble())
            put("logoSource", norm.logoSource.key)
            put("customLogoRelativePath", norm.customLogoRelativePath ?: JSONObject.NULL)
            put("logoSizeDp", norm.logoSizeDp)
            put("logoOffsetX", norm.logoOffsetX.toDouble())
            put("logoOffsetY", norm.logoOffsetY.toDouble())
            put("title", norm.title)
            put("showTitle", norm.showTitle)
            put("subtitle", norm.subtitle)
            put("showSubtitle", norm.showSubtitle)
            put("textColorHex", norm.textColorHex)
            put("titleSizeSp", norm.titleSizeSp)
            put("subtitleSizeSp", norm.subtitleSizeSp)
            put("textAlign", norm.textAlign.key)
            put("animationPreset", norm.animationPreset.key)
            put("durationMs", norm.durationMs)
        }.toString()
    }

    fun decode(rawJson: String?): SplashScreenConfig {
        if (rawJson.isNullOrBlank()) return SplashScreenConfig()
        return try {
            val obj = JSONObject(rawJson)
            val gradObj = obj.optJSONObject("bgGradient")
            val decodedGradient = if (gradObj != null) {
                GradientStyleCodec.decode(gradObj.toString())
            } else {
                null
            } ?: BackgroundGradientStyle(
                colors = listOf("#0B2540", "#1E40AF"),
                direction = GradientDirection.TOP_TO_BOTTOM
            )

            SplashScreenConfig(
                enabled = obj.optBoolean("enabled", false),
                templateId = obj.optNullableString("templateId")?.let(SplashTemplateId::fromKey),
                backgroundType = SplashBackgroundType.fromKey(obj.optString("backgroundType", "gradient")),
                bgColorHex = obj.optString("bgColorHex", "#0B2540"),
                bgGradient = decodedGradient,
                bgImageRelativePath = obj.optNullableString("bgImageRelativePath"),
                bgImageScale = SplashImageScale.fromKey(obj.optString("bgImageScale", "crop")),
                bgOffsetX = obj.optDouble("bgOffsetX", 0.0).toFloat(),
                bgOffsetY = obj.optDouble("bgOffsetY", 0.0).toFloat(),
                logoSource = SplashLogoSource.fromKey(obj.optString("logoSource", "app_icon")),
                customLogoRelativePath = obj.optNullableString("customLogoRelativePath"),
                logoSizeDp = obj.optInt("logoSizeDp", SplashScreenConfig.DEFAULT_LOGO_SIZE_DP),
                logoOffsetX = obj.optDouble("logoOffsetX", 0.0).toFloat(),
                logoOffsetY = obj.optDouble("logoOffsetY", -0.06).toFloat(),
                title = obj.optString("title", ""),
                showTitle = obj.optBoolean("showTitle", true),
                subtitle = obj.optString("subtitle", ""),
                showSubtitle = obj.optBoolean("showSubtitle", true),
                textColorHex = obj.optString("textColorHex", "#FFFFFF"),
                titleSizeSp = obj.optInt("titleSizeSp", SplashScreenConfig.DEFAULT_TITLE_SIZE_SP),
                subtitleSizeSp = obj.optInt("subtitleSizeSp", SplashScreenConfig.DEFAULT_SUBTITLE_SIZE_SP),
                textAlign = SplashTextAlign.fromKey(obj.optString("textAlign", "center")),
                animationPreset = SplashAnimationPreset.fromKey(obj.optString("animationPreset", "fade_in_out")),
                durationMs = obj.optInt("durationMs", SplashScreenConfig.DEFAULT_DURATION_MS)
            ).normalized()
        } catch (_: Throwable) {
            SplashScreenConfig()
        }
    }

    /**
     * Converts project-rooted paths (projects/<storageId>/media/splash/...) to
     * archive-relative paths (media/splash/...) for portable .bsz exports.
     */
    fun toArchiveJson(rawJson: String?, storageId: String): String? {
        if (rawJson.isNullOrBlank()) return null
        val config = decode(rawJson)
        val projectPrefix = "projects/$storageId/"
        val rewritten = config.copy(
            bgImageRelativePath = config.bgImageRelativePath?.let { path ->
                if (path.startsWith(projectPrefix)) path.removePrefix(projectPrefix) else path
            },
            customLogoRelativePath = config.customLogoRelativePath?.let { path ->
                if (path.startsWith(projectPrefix)) path.removePrefix(projectPrefix) else path
            }
        )
        return encode(rewritten)
    }

    /**
     * Rewrites archive-relative paths (media/splash/...) back to target project-rooted
     * paths (projects/<targetStorageId>/media/splash/...) during import/restore.
     */
    fun fromArchiveJson(rawJson: String?, targetStorageId: String): String? {
        if (rawJson.isNullOrBlank()) return null
        val config = decode(rawJson)
        fun remap(path: String?): String? {
            if (path.isNullOrBlank()) return null
            val clean = path.trimStart('/')
            return when {
                clean.startsWith("media/") -> "projects/$targetStorageId/$clean"
                clean.startsWith("projects/") -> {
                    val idx = clean.indexOf("/media/")
                    if (idx >= 0) "projects/$targetStorageId${clean.substring(idx)}" else clean
                }
                else -> clean
            }
        }
        return encode(
            config.copy(
                bgImageRelativePath = remap(config.bgImageRelativePath),
                customLogoRelativePath = remap(config.customLogoRelativePath)
            )
        )
    }

    private fun JSONObject.optNullableString(key: String): String? {
        if (isNull(key)) return null
        return optString(key, "").takeIf { it.isNotBlank() }
    }
}

@Immutable
data class SplashTemplatePreset(
    val id: SplashTemplateId,
    val previewColors: List<String>,
    val accentHex: String,
    val defaultAnimation: SplashAnimationPreset,
    val build: (current: SplashScreenConfig, appName: String) -> SplashScreenConfig
)

object SplashTemplates {
    val all: List<SplashTemplatePreset> = listOf(
        SplashTemplatePreset(
            id = SplashTemplateId.MINIMAL,
            previewColors = listOf("#F8FAFC", "#E2E8F0"),
            accentHex = "#0F4C81",
            defaultAnimation = SplashAnimationPreset.FADE_IN_OUT
        ) { current, appName ->
            current.copy(
                enabled = true,
                templateId = SplashTemplateId.MINIMAL,
                backgroundType = SplashBackgroundType.SOLID,
                bgColorHex = "#F8FAFC",
                bgGradient = BackgroundGradientStyle(
                    listOf("#F8FAFC", "#E2E8F0"),
                    GradientDirection.TOP_TO_BOTTOM
                ),
                logoSource = if (current.customLogoRelativePath != null) current.logoSource else SplashLogoSource.APP_ICON,
                logoSizeDp = 96,
                logoOffsetX = 0f,
                logoOffsetY = -0.05f,
                title = current.title.ifBlank { appName },
                showTitle = true,
                subtitle = current.subtitle,
                showSubtitle = current.subtitle.isNotBlank(),
                textColorHex = "#0F172A",
                titleSizeSp = 24,
                subtitleSizeSp = 13,
                textAlign = SplashTextAlign.CENTER,
                animationPreset = SplashAnimationPreset.FADE_IN_OUT,
                durationMs = 1900
            )
        },
        SplashTemplatePreset(
            id = SplashTemplateId.MODERN_TECH,
            previewColors = listOf("#071529", "#0E3A66", "#06B6D4"),
            accentHex = "#22D3EE",
            defaultAnimation = SplashAnimationPreset.PARTICLES
        ) { current, appName ->
            current.copy(
                enabled = true,
                templateId = SplashTemplateId.MODERN_TECH,
                backgroundType = SplashBackgroundType.GRADIENT,
                bgColorHex = "#071529",
                bgGradient = BackgroundGradientStyle(
                    listOf("#071529", "#0E3A66", "#0B5F7A"),
                    GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT
                ),
                logoSource = if (current.customLogoRelativePath != null) current.logoSource else SplashLogoSource.APP_ICON,
                logoSizeDp = 112,
                logoOffsetX = 0f,
                logoOffsetY = -0.06f,
                title = current.title.ifBlank { appName },
                showTitle = true,
                subtitle = current.subtitle.ifBlank { "تجربه سریع و آفلاین" },
                showSubtitle = true,
                textColorHex = "#F0F9FF",
                titleSizeSp = 26,
                subtitleSizeSp = 14,
                textAlign = SplashTextAlign.CENTER,
                animationPreset = SplashAnimationPreset.PARTICLES,
                durationMs = 2600
            )
        },
        SplashTemplatePreset(
            id = SplashTemplateId.GRADIENT,
            previewColors = listOf("#1D4ED8", "#0EA5E9", "#14B8A6"),
            accentHex = "#FFFFFF",
            defaultAnimation = SplashAnimationPreset.ZOOM_IN
        ) { current, appName ->
            current.copy(
                enabled = true,
                templateId = SplashTemplateId.GRADIENT,
                backgroundType = SplashBackgroundType.GRADIENT,
                bgColorHex = "#1D4ED8",
                bgGradient = BackgroundGradientStyle(
                    listOf("#1D4ED8", "#0EA5E9", "#14B8A6"),
                    GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT
                ),
                logoSource = if (current.customLogoRelativePath != null) current.logoSource else SplashLogoSource.APP_ICON,
                logoSizeDp = 108,
                logoOffsetX = 0f,
                logoOffsetY = -0.06f,
                title = current.title.ifBlank { appName },
                showTitle = true,
                subtitle = current.subtitle,
                showSubtitle = current.subtitle.isNotBlank(),
                textColorHex = "#FFFFFF",
                titleSizeSp = 27,
                subtitleSizeSp = 14,
                textAlign = SplashTextAlign.CENTER,
                animationPreset = SplashAnimationPreset.ZOOM_IN,
                durationMs = 2100
            )
        },
        SplashTemplatePreset(
            id = SplashTemplateId.DARK_PREMIUM,
            previewColors = listOf("#090D16", "#182235", "#2B3850"),
            accentHex = "#F59E0B",
            defaultAnimation = SplashAnimationPreset.GLOW
        ) { current, appName ->
            current.copy(
                enabled = true,
                templateId = SplashTemplateId.DARK_PREMIUM,
                backgroundType = SplashBackgroundType.GRADIENT,
                bgColorHex = "#090D16",
                bgGradient = BackgroundGradientStyle(
                    listOf("#090D16", "#182235"),
                    GradientDirection.TOP_TO_BOTTOM
                ),
                logoSource = if (current.customLogoRelativePath != null) current.logoSource else SplashLogoSource.APP_ICON,
                logoSizeDp = 114,
                logoOffsetX = 0f,
                logoOffsetY = -0.07f,
                title = current.title.ifBlank { appName },
                showTitle = true,
                subtitle = current.subtitle.ifBlank { "طراحی حرفه‌ای" },
                showSubtitle = true,
                textColorHex = "#FEF3C7",
                titleSizeSp = 26,
                subtitleSizeSp = 13,
                textAlign = SplashTextAlign.CENTER,
                animationPreset = SplashAnimationPreset.GLOW,
                durationMs = 2500
            )
        },
        SplashTemplatePreset(
            id = SplashTemplateId.COLORFUL,
            previewColors = listOf("#7C3AED", "#EC4899", "#F59E0B"),
            accentHex = "#FFFFFF",
            defaultAnimation = SplashAnimationPreset.FLOATING
        ) { current, appName ->
            current.copy(
                enabled = true,
                templateId = SplashTemplateId.COLORFUL,
                backgroundType = SplashBackgroundType.GRADIENT,
                bgColorHex = "#7C3AED",
                bgGradient = BackgroundGradientStyle(
                    listOf("#7C3AED", "#EC4899", "#F59E0B"),
                    GradientDirection.BOTTOM_LEFT_TO_TOP_RIGHT
                ),
                logoSource = if (current.customLogoRelativePath != null) current.logoSource else SplashLogoSource.APP_ICON,
                logoSizeDp = 110,
                logoOffsetX = 0f,
                logoOffsetY = -0.06f,
                title = current.title.ifBlank { appName },
                showTitle = true,
                subtitle = current.subtitle.ifBlank { "خوش آمدید" },
                showSubtitle = true,
                textColorHex = "#FFFFFF",
                titleSizeSp = 28,
                subtitleSizeSp = 15,
                textAlign = SplashTextAlign.CENTER,
                animationPreset = SplashAnimationPreset.FLOATING,
                durationMs = 2500
            )
        },
        SplashTemplatePreset(
            id = SplashTemplateId.ELEGANT,
            previewColors = listOf("#0B2E2B", "#134E4A", "#1E6F68"),
            accentHex = "#FDE68A",
            defaultAnimation = SplashAnimationPreset.TYPEWRITER
        ) { current, appName ->
            current.copy(
                enabled = true,
                templateId = SplashTemplateId.ELEGANT,
                backgroundType = SplashBackgroundType.GRADIENT,
                bgColorHex = "#0B2E2B",
                bgGradient = BackgroundGradientStyle(
                    listOf("#0B2E2B", "#134E4A"),
                    GradientDirection.TOP_TO_BOTTOM
                ),
                logoSource = if (current.customLogoRelativePath != null) current.logoSource else SplashLogoSource.APP_ICON,
                logoSizeDp = 98,
                logoOffsetX = 0f,
                logoOffsetY = -0.05f,
                title = current.title.ifBlank { appName },
                showTitle = true,
                subtitle = current.subtitle,
                showSubtitle = current.subtitle.isNotBlank(),
                textColorHex = "#ECFDF5",
                titleSizeSp = 25,
                subtitleSizeSp = 13,
                textAlign = SplashTextAlign.CENTER,
                animationPreset = SplashAnimationPreset.TYPEWRITER,
                durationMs = 2600
            )
        }
    )

    fun byId(id: SplashTemplateId): SplashTemplatePreset =
        all.first { it.id == id }
}
