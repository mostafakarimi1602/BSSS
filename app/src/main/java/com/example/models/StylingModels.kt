package com.example.models

import androidx.compose.runtime.Immutable
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Fixed, non-editable in-app purchase product identifier reserved for Phase 8 Myket integration.
 */
const val PREMIUM_PRODUCT_ID = "BUY_VIP"

/**
 * Exact Persian helper/explanation strings required across Phase 7.5.
 */
object Phase75Copy {
    const val IDENTIFIER_HELPER_FA =
        "شناسه باید با حروف انگلیسی شروع شود و فقط شامل حروف انگلیسی، اعداد و زیرخط (_) باشد."
    const val PREMIUM_ELEMENT_EXPLANATION_FA =
        "این عنصر پولی است و کاربران برای استفاده از آن باید خرید درون‌برنامه‌ای انجام دهند."
    const val BUY_VIP_HELP_FA =
        "شناسه محصول خرید ویژه برنامه شما BUY_VIP است. این شناسه ثابت است و قابل تغییر نیست. برای فعال شدن پرداخت، باید محصولی با همین شناسه در پنل توسعه‌دهندگان مایکت تعریف کنید."
    const val PREMIUM_PAYMENT_PENDING_FA =
        "پرداخت درون‌برنامه‌ای مایکت در نسخه بعدی (فاز ۸) فعال خواهد شد. هم‌اکنون این عنصر صرفاً برای پیکربندی قفل ویژه علامت‌گذاری شده است."
}

enum class GradientDirection(val key: String) {
    LEFT_TO_RIGHT("ltr"),
    RIGHT_TO_LEFT("rtl"),
    TOP_TO_BOTTOM("ttb"),
    BOTTOM_TO_TOP("btt"),
    TOP_LEFT_TO_BOTTOM_RIGHT("tl_br"),
    BOTTOM_LEFT_TO_TOP_RIGHT("bl_tr");

    companion object {
        fun fromKey(value: String?): GradientDirection =
            entries.firstOrNull { it.key == value } ?: LEFT_TO_RIGHT
    }
}

@Immutable
data class BackgroundGradientStyle(
    val colors: List<String>,
    val direction: GradientDirection = GradientDirection.LEFT_TO_RIGHT
) {
    fun normalized(fallbackHex: String = "#0F4C81"): BackgroundGradientStyle {
        val cleaned = colors
            .mapNotNull { ColorHexUtils.normalizeHexOrNull(it) }
            .take(MAX_STOPS)
            .ifEmpty { listOf(ColorHexUtils.normalizeHex(fallbackHex, "#0F4C81")) }
        return copy(colors = cleaned)
    }

    val isGradient: Boolean
        get() = colors.size >= 2

    val primaryColorHex: String
        get() = colors.firstOrNull()?.let { ColorHexUtils.normalizeHex(it, "#0F4C81") } ?: "#0F4C81"

    companion object {
        const val MIN_STOPS = 1
        const val MAX_STOPS = 4

        fun solid(hex: String, fallback: String = "#0F4C81"): BackgroundGradientStyle =
            BackgroundGradientStyle(
                colors = listOf(ColorHexUtils.normalizeHex(hex, fallback)),
                direction = GradientDirection.LEFT_TO_RIGHT
            )
    }
}

object GradientStyleCodec {
    fun encode(style: BackgroundGradientStyle?): String? {
        if (style == null) return null
        val norm = style.normalized()
        val obj = JSONObject()
        obj.put("version", 1)
        obj.put("direction", norm.direction.key)
        val arr = JSONArray()
        norm.colors.forEach { arr.put(it) }
        obj.put("colors", arr)
        return obj.toString()
    }

    fun decode(rawJson: String?): BackgroundGradientStyle? {
        if (rawJson.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(rawJson)
            val direction = GradientDirection.fromKey(obj.optString("direction", GradientDirection.LEFT_TO_RIGHT.key))
            val arr = obj.optJSONArray("colors") ?: return null
            val colors = ArrayList<String>(arr.length())
            for (i in 0 until arr.length()) {
                val c = ColorHexUtils.normalizeHexOrNull(arr.optString(i, ""))
                if (c != null) colors.add(c)
            }
            if (colors.isEmpty()) null
            else BackgroundGradientStyle(
                colors = colors.take(BackgroundGradientStyle.MAX_STOPS),
                direction = direction
            )
        } catch (_: Throwable) {
            null
        }
    }

    fun toJsonObject(style: BackgroundGradientStyle): JSONObject {
        val norm = style.normalized()
        return JSONObject().apply {
            put("version", 1)
            put("direction", norm.direction.key)
            put("colors", JSONArray().apply { norm.colors.forEach { put(it) } })
        }
    }
}

@Immutable
data class PremiumConfig(
    val isPremium: Boolean = false,
    val lockedBgColorHex: String? = null,
    val lockedTextColorHex: String? = null,
    val lockedMessage: String? = null
) {
    val productId: String get() = PREMIUM_PRODUCT_ID
}

enum class IdentifierValidationError {
    NONE,
    EMPTY,
    INVALID_FORMAT,
    DUPLICATE
}

object IdentifierValidator {
    private val REGEX = Regex("^[A-Za-z][A-Za-z0-9_]*$")

    fun isValid(raw: String): Boolean {
        val trimmed = raw.trim()
        return trimmed.isNotEmpty() && REGEX.matches(trimmed)
    }

    fun validate(raw: String, existingNormalized: Set<String> = emptySet()): IdentifierValidationError {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return IdentifierValidationError.EMPTY
        if (!REGEX.matches(trimmed)) return IdentifierValidationError.INVALID_FORMAT
        if (trimmed.lowercase() in existingNormalized.map { it.lowercase() }) {
            return IdentifierValidationError.DUPLICATE
        }
        return IdentifierValidationError.NONE
    }

    fun sanitizeInput(raw: String): String =
        raw.replace("\n", "").replace("\r", "")

    fun defaultFor(prefix: String, id: Long): String {
        val safePrefix = prefix.filter { it in 'A'..'Z' || it in 'a'..'z' }.ifEmpty { "el" }
        val suffix = id.coerceAtLeast(1L)
        return "${safePrefix}_$suffix"
    }
}

object EmailValidator {
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+\\-]+@[A-Za-z0-9.\\-]+\\.[A-Za-z]{2,}$")

    fun isValid(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 254 || trimmed.contains(" ")) return false
        return EMAIL_REGEX.matches(trimmed)
    }
}

object ColorHexUtils {
    private val HEX_6_REGEX = Regex("^#[0-9A-Fa-f]{6}$")

    fun isValidHex(raw: String): Boolean = HEX_6_REGEX.matches(raw.trim())

    fun normalizeHexOrNull(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        val t = raw.trim()
        val withHash = if (t.startsWith("#")) t else "#$t"
        return if (HEX_6_REGEX.matches(withHash)) withHash.uppercase() else null
    }

    fun normalizeHex(raw: String?, fallback: String): String =
        normalizeHexOrNull(raw) ?: fallback.uppercase()

    fun hexToRgb(hex: String): Triple<Int, Int, Int> {
        val safe = normalizeHex(hex, "#0F4C81").removePrefix("#")
        val r = safe.substring(0, 2).toInt(16)
        val g = safe.substring(2, 4).toInt(16)
        val b = safe.substring(4, 6).toInt(16)
        return Triple(r, g, b)
    }

    fun rgbToHex(r: Int, g: Int, b: Int): String =
        "#%02X%02X%02X".format(
            r.coerceIn(0, 255),
            g.coerceIn(0, 255),
            b.coerceIn(0, 255)
        )

    fun hexToHsv(hex: String): FloatArray {
        val (rInt, gInt, bInt) = hexToRgb(hex)
        val r = rInt / 255f
        val g = gInt / 255f
        val b = bInt / 255f
        val cMax = max(r, max(g, b))
        val cMin = min(r, min(g, b))
        val delta = cMax - cMin

        val h = when {
            delta == 0f -> 0f
            cMax == r -> 60f * (((g - b) / delta) % 6f)
            cMax == g -> 60f * (((b - r) / delta) + 2f)
            else -> 60f * (((r - g) / delta) + 4f)
        }.let { if (it < 0f) it + 360f else it }

        val s = if (cMax == 0f) 0f else delta / cMax
        val v = cMax
        return floatArrayOf(h, s, v)
    }

    fun hsvToHex(hue: Float, saturation: Float, value: Float): String {
        val h = ((hue % 360f) + 360f) % 360f
        val s = saturation.coerceIn(0f, 1f)
        val v = value.coerceIn(0f, 1f)
        val c = v * s
        val x = c * (1f - abs((h / 60f) % 2f - 1f))
        val m = v - c
        val (r1, g1, b1) = when {
            h < 60f -> Triple(c, x, 0f)
            h < 120f -> Triple(x, c, 0f)
            h < 180f -> Triple(0f, c, x)
            h < 240f -> Triple(0f, x, c)
            h < 300f -> Triple(x, 0f, c)
            else -> Triple(c, 0f, x)
        }
        return rgbToHex(
            ((r1 + m) * 255f).roundToInt(),
            ((g1 + m) * 255f).roundToInt(),
            ((b1 + m) * 255f).roundToInt()
        )
    }

    fun parseColorIntSafe(hex: String, fallback: Int): Int {
        val norm = normalizeHexOrNull(hex) ?: return fallback
        val clean = norm.removePrefix("#")
        return (0xFF000000.toInt()) or clean.toInt(16)
    }
}
