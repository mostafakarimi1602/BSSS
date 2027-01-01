package com.example.models

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Article
import androidx.compose.material.icons.automirrored.rounded.Chat
import androidx.compose.material.icons.automirrored.rounded.DirectionsBike
import androidx.compose.material.icons.automirrored.rounded.HelpOutline
import androidx.compose.material.icons.automirrored.rounded.LibraryBooks
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.Message
import androidx.compose.material.icons.automirrored.rounded.ReceiptLong
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.*
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.vector.ImageVector

enum class IconCategory(val key: String, val labelFa: String) {
    GENERAL("general", "عمومی"),
    COMMUNICATION("communication", "ارتباطات"),
    SOCIAL("social", "شبکه‌های اجتماعی"),
    SHOPPING("shopping", "فروشگاه"),
    BUSINESS("business", "کسب‌وکار"),
    EDUCATION("education", "آموزش"),
    MEDIA("media", "رسانه"),
    NAVIGATION("navigation", "مسیریابی"),
    SETTINGS("settings", "تنظیمات"),
    FILES("files", "فایل‌ها"),
    FINANCE("finance", "مالی"),
    FOOD("food", "غذا و نوشیدنی"),
    TRAVEL("travel", "سفر"),
    TOOLS("tools", "ابزارها")
}

@Immutable
data class AppIconDefinition(
    val key: String,
    val labelFa: String,
    val keywordsEn: String,
    val category: IconCategory,
    val imageVector: ImageVector,
    val vectorPathData: String
)

/**
 * Offline, bundled icon library covering all 14 categories.
 * Every icon includes a compact 24x24 SVG pathData string serialized directly into generated APKs
 * so the independent :runtime module renders the exact icon offline with custom color tinting.
 */
object AppIconLibrary {
    const val KEY_NONE = "none"

    val allIcons: List<AppIconDefinition> = listOf(
        // 1. GENERAL (preserving legacy keys add, check, star, info, home, heart)
        AppIconDefinition("add", "افزودن", "add plus new create", IconCategory.GENERAL, Icons.Rounded.Add, "M19,13h-6v6h-2v-6H5v-2h6V5h2v6h6v2z"),
        AppIconDefinition("check", "تایید", "check done tick ok verify", IconCategory.GENERAL, Icons.Rounded.Check, "M9,16.17L4.83,12l-1.42,1.41L9,19 21,7l-1.41,-1.41z"),
        AppIconDefinition("star", "ستاره", "star favorite rating featured", IconCategory.GENERAL, Icons.Rounded.Star, "M12,17.27L18.18,21l-1.64,-7.03L22,9.24l-7.19,-0.61L12,2 9.19,8.63 2,9.24l5.46,4.73L5.82,21z"),
        AppIconDefinition("info", "اطلاعات", "info about help details", IconCategory.GENERAL, Icons.Rounded.Info, "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,17h-2v-6h2v6zM13,9h-2V7h2v2z"),
        AppIconDefinition("home", "خانه", "home main start dashboard", IconCategory.GENERAL, Icons.Rounded.Home, "M10,20v-6h4v6h5v-8h3L12,3 2,12h3v8z"),
        AppIconDefinition("heart", "علاقه‌مندی", "heart love favorite like", IconCategory.GENERAL, Icons.Rounded.Favorite, "M12,21.35l-1.45,-1.32C5.4,15.36 2,12.28 2,8.5 2,5.42 4.42,3 7.5,3c1.74,0 3.41,0.81 4.5,2.09C13.09,3.81 14.76,3 16.5,3 19.58,3 22,5.42 22,8.5c0,3.78 -3.4,6.86 -8.55,11.54L12,21.35z"),
        AppIconDefinition("bookmark", "نشانک", "bookmark save pin", IconCategory.GENERAL, Icons.Rounded.Bookmark, "M17,3H7c-1.1,0 -2,0.9 -2,2v16l7,-3 7,3V5c0,-1.1 -0.9,-2 -2,-2z"),
        AppIconDefinition("notifications", "اعلان", "bell notification alert", IconCategory.GENERAL, Icons.Rounded.Notifications, "M12,22c1.1,0 2,-0.9 2,-2h-4c0,1.1 0.89,2 2,2zM18,16v-5c0,-3.07 -1.64,-5.64 -4.5,-6.32V4c0,-0.83 -0.67,-1.5 -1.5,-1.5s-1.5,0.67 -1.5,1.5v0.68C7.63,5.36 6,7.92 6,11v5l-2,2v1h16v-1l-2,-2z"),
        AppIconDefinition("bolt", "سریع", "bolt flash lightning fast", IconCategory.GENERAL, Icons.Rounded.Bolt, "M11,21h-1l1,-7H7.5c-0.58,0 -0.57,-0.32 -0.38,-0.66 0.19,-0.34 0.05,-0.08 0.07,-0.12C8.48,10.94 10.42,7.54 13,3h1l-1,7h3.5c0.49,0 0.56,0.33 0.47,0.51l-0.07,0.15C12.96,17.55 11,21 11,21z"),
        AppIconDefinition("verified", "معتبر", "verified badge trust shield", IconCategory.GENERAL, Icons.Rounded.Verified, "M12,1L3,5v6c0,5.55 3.84,10.74 9,12 5.16,-1.26 9,-6.45 9,-12V5l-9,-4zM10,17l-4,-4 1.41,-1.41L10,14.17l6.59,-6.59L18,9l-8,8z"),
        AppIconDefinition("help", "راهنما", "help question faq support", IconCategory.GENERAL, Icons.AutoMirrored.Rounded.HelpOutline, "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13,19h-2v-2h2v2zM15.07,11.25l-0.9,0.92C13.45,12.9 13,13.5 13,15h-2v-0.5c0,-1.1 0.45,-2.1 1.17,-2.83l1.24,-1.26c0.37,-0.36 0.59,-0.86 0.59,-1.41 0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2H8c0,-2.21 1.79,-4 4,-4s4,1.79 4,4c0,0.88 -0.36,1.68 -0.93,2.25z"),
        AppIconDefinition("search", "جستجو", "search find magnifier lookup", IconCategory.GENERAL, Icons.Rounded.Search, "M15.5,14h-0.79l-0.28,-0.27C15.41,12.59 16,11.11 16,9.5 16,5.91 13.09,3 9.5,3S3,5.91 3,9.5 5.91,16 9.5,16c1.61,0 3.09,-0.59 4.23,-1.57l0.27,0.28v0.79l5,4.99L20.49,19l-4.99,-5zM9.5,14C7.01,14 5,11.99 5,9.5S7.01,5 9.5,5 14,7.01 14,9.5 11.99,14 9.5,14z"),

        // 2. COMMUNICATION
        AppIconDefinition("phone", "تماس", "phone call telephone support", IconCategory.COMMUNICATION, Icons.Rounded.Phone, "M6.62,10.79c1.44,2.83 3.76,5.14 6.59,6.59l2.2,-2.2c0.27,-0.27 0.67,-0.36 1.02,-0.24 1.12,0.37 2.33,0.57 3.57,0.57 0.55,0 1,0.45 1,1V20c0,0.55 -0.45,1 -1,1 -9.39,0 -17,-7.61 -17,-17 0,-0.55 0.45,-1 1,-1h3.5c0.55,0 1,0.45 1,1 0,1.25 0.2,2.45 0.57,3.57 0.11,0.35 0.03,0.74 -0.25,1.02l-2.2,2.2z"),
        AppIconDefinition("email", "ایمیل", "email mail message contact", IconCategory.COMMUNICATION, Icons.Rounded.Email, "M20,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM20,8l-8,5 -8,-5V6l8,5 8,-5v2z"),
        AppIconDefinition("chat", "گفتگو", "chat message bubble talk", IconCategory.COMMUNICATION, Icons.AutoMirrored.Rounded.Chat, "M20,2H4c-1.1,0 -2,0.9 -2,2v18l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM6,9h12v2H6V9zM14,14H6v-2h8v2zM18,8H6V6h12v2z"),
        AppIconDefinition("send", "ارسال", "send paper plane mail", IconCategory.COMMUNICATION, Icons.AutoMirrored.Rounded.Send, "M2.01,21L23,12 2.01,3 2,10l15,2 -15,2z"),
        AppIconDefinition("sms", "پیامک", "sms text message", IconCategory.COMMUNICATION, Icons.AutoMirrored.Rounded.Message, "M20,2H4c-1.1,0 -1.99,0.9 -1.99,2L2,22l4,-4h14c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM9,11H7V9h2v2zM13,11h-2V9h2v2zM17,11h-2V9h2v2z"),
        AppIconDefinition("support_agent", "پشتیبانی", "support headset agent helpdesk", IconCategory.COMMUNICATION, Icons.Rounded.SupportAgent, "M12,1c-4.97,0 -9,4.03 -9,9v7c0,1.66 1.34,3 3,3h3v-8H5v-2c0,-3.87 3.13,-7 7,-7s7,3.13 7,7v2h-4v8h3c1.66,0 3,-1.34 3,-3v-7c0,-4.97 -4.03,-9 -9,-9z"),

        // 3. SOCIAL
        AppIconDefinition("share", "اشتراک‌گذاری", "share social forward", IconCategory.SOCIAL, Icons.Rounded.Share, "M18,16.08c-0.76,0 -1.44,0.3 -1.96,0.77L8.91,12.7c0.05,-0.23 0.09,-0.46 0.09,-0.7s-0.04,-0.47 -0.09,-0.7l7.05,-4.11c0.54,0.5 1.25,0.81 2.04,0.81 1.66,0 3,-1.34 3,-3s-1.34,-3 -3,-3 -3,1.34 -3,3c0,0.24 0.04,0.47 0.09,0.7L8.04,9.81C7.5,9.31 6.79,9 6,9c-1.66,0 -3,1.34 -3,3s1.34,3 3,3c0.79,0 1.5,-0.31 2.04,-0.81l7.12,4.16c-0.05,0.21 -0.08,0.43 -0.08,0.65 0,1.61 1.31,2.92 2.92,2.92 1.61,0 2.92,-1.31 2.92,-2.92s-1.31,-2.92 -2.92,-2.92z"),
        AppIconDefinition("person", "کاربر", "person user profile account", IconCategory.SOCIAL, Icons.Rounded.Person, "M12,12c2.21,0 4,-1.79 4,-4s-1.79,-4 -4,-4 -4,1.79 -4,4 1.79,4 4,4zM12,14c-2.67,0 -8,1.34 -8,4v2h16v-2c0,-2.66 -5.33,-4 -8,-4z"),
        AppIconDefinition("group", "گروه", "group people community team", IconCategory.SOCIAL, Icons.Rounded.Group, "M16,11c1.66,0 2.99,-1.34 2.99,-3S17.66,5 16,5c-1.66,0 -3,1.34 -3,3s1.34,3 3,3zM8,11c1.66,0 2.99,-1.34 2.99,-3S9.66,5 8,5C6.34,5 5,6.34 5,8s1.34,3 3,3zM8,13c-2.33,0 -7,1.17 -7,3.5V19h14v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5zM16,13c-0.29,0 -0.62,0.02 -0.97,0.05 1.16,0.84 1.97,1.97 1.97,3.45V19h6v-2.5c0,-2.33 -4.67,-3.5 -7,-3.5z"),
        AppIconDefinition("thumb_up", "پسندیدن", "thumb up like approve", IconCategory.SOCIAL, Icons.Rounded.ThumbUp, "M1,21h4V9H1v12zM23,10c0,-1.1 -0.9,-2 -2,-2h-6.31l0.95,-4.57 0.03,-0.32c0,-0.41 -0.17,-0.79 -0.44,-1.06L14.17,1 7.59,7.59C7.22,7.95 7,8.45 7,9v10c0,1.1 0.9,2 2,2h9c0.83,0 1.54,-0.5 1.84,-1.22l3.02,-7.05c0.09,-0.23 0.14,-0.47 0.14,-0.73v-2z"),
        AppIconDefinition("public", "وب و شبکه", "public globe world social internet", IconCategory.SOCIAL, Icons.Rounded.Public, "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM11,19.93c-3.95,-0.49 -7,-3.85 -7,-7.93 0,-0.62 0.08,-1.21 0.21,-1.79L9,15v1c0,1.1 0.9,2 2,2v1.93zM17.9,17.39c-0.26,-0.81 -1,-1.39 -1.9,-1.39h-1v-3c0,-0.55 -0.45,-1 -1,-1H8v-2h2c0.55,0 1,-0.45 1,-1V7h2c1.1,0 2,-0.9 2,-2v-0.41c2.93,1.19 5,4.06 5,7.41 0,2.08 -0.8,3.97 -2.1,5.39z"),
        AppIconDefinition("campaign", "اعلان عمومی", "campaign megaphone channel news", IconCategory.SOCIAL, Icons.Rounded.Campaign, "M18,11v2h4v-2h-4zM16,17.61c0.96,0.71 2.21,1.65 3.2,2.39 0.4,-0.53 0.8,-1.07 1.2,-1.6 -0.99,-0.74 -2.24,-1.68 -3.2,-2.4 -0.4,0.54 -0.8,1.08 -1.2,1.61zM20.4,5.6c-0.4,-0.53 -0.8,-1.07 -1.2,-1.6 -0.99,0.74 -2.24,1.68 -3.2,2.4 0.4,0.53 0.8,1.07 1.2,1.6 0.96,-0.72 2.21,-1.65 3.2,-2.4zM4,9c-1.1,0 -2,0.9 -2,2v2c0,1.1 0.9,2 2,2h1v4h2v-4h1l5,3V6L8,9H4z"),

        // 4. SHOPPING
        AppIconDefinition("cart", "سبد خرید", "cart shopping buy basket", IconCategory.SHOPPING, Icons.Rounded.ShoppingCart, "M7,18c-1.1,0 -1.99,0.9 -1.99,2S5.9,22 7,22s2,-0.9 2,-2 -0.9,-2 -2,-2zM1,2v2h2l3.6,7.59 -1.35,2.45c-0.16,0.28 -0.25,0.61 -0.25,0.96 0,1.1 0.9,2 2,2h12v-2H7.42c-0.14,0 -0.25,-0.11 -0.25,-0.25l0.03,-0.12 0.9,-1.63h7.45c0.75,0 1.41,-0.41 1.75,-1.03l3.58,-6.49c0.08,-0.14 0.12,-0.31 0.12,-0.48 0,-0.55 -0.45,-1 -1,-1H5.21l-0.94,-2H1zM17,18c-1.1,0 -1.99,0.9 -1.99,2s0.89,2 1.99,2 2,-0.9 2,-2 -0.9,-2 -2,-2z"),
        AppIconDefinition("shop", "فروشگاه", "shop store market", IconCategory.SHOPPING, Icons.Rounded.Storefront, "M20,4H4v2h16V4zM21,14v-2l-1,-5H4l-1,5v2h1v6h10v-6h4v6h2v-6h1zM12,18H6v-4h6v4z"),
        AppIconDefinition("shopping_bag", "کیف خرید", "bag shopping order", IconCategory.SHOPPING, Icons.Rounded.ShoppingBag, "M18,6h-2c0,-2.21 -1.79,-4 -4,-4S8,3.79 8,6H6c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2zM12,4c1.1,0 2,0.9 2,2h-4c0,-1.1 0.9,-2 2,-2z"),
        AppIconDefinition("local_offer", "تخفیف", "offer tag discount price sale", IconCategory.SHOPPING, Icons.Rounded.LocalOffer, "M21.41,11.58l-9,-9C12.05,2.22 11.55,2 11,2H4c-1.1,0 -2,0.9 -2,2v7c0,0.55 0.22,1.05 0.59,1.42l9,9c0.36,0.36 0.86,0.58 1.41,0.58 0.55,0 1.05,-0.22 1.41,-0.59l7,-7c0.37,-0.36 0.59,-0.86 0.59,-1.41 0,-0.55 -0.23,-1.06 -0.59,-1.42zM5.5,7C4.67,7 4,6.33 4,5.5S4.67,4 5.5,4 7,4.67 7,5.5 6.33,7 5.5,7z"),
        AppIconDefinition("gift", "هدیه", "gift present reward bonus", IconCategory.SHOPPING, Icons.Rounded.CardGiftcard, "M20,6h-2.18c0.11,-0.31 0.18,-0.65 0.18,-1 0,-1.66 -1.34,-3 -3,-3 -1.05,0 -1.96,0.54 -2.5,1.35l-0.5,0.67 -0.5,-0.68C10.96,2.54 10.05,2 9,2 7.34,2 6,3.34 6,5c0,0.35 0.07,0.69 0.18,1H4c-1.11,0 -1.99,0.89 -1.99,2L2,19c0,1.11 0.89,2 2,2h16c1.11,0 2,-0.89 2,-2V8c0,-1.11 -0.89,-2 -2,-2zM11,19H4v-6h7v6zM20,19h-7v-6h7v6z"),
        AppIconDefinition("shipping", "ارسال کالا", "shipping delivery truck box", IconCategory.SHOPPING, Icons.Rounded.LocalShipping, "M20,8h-3V4H3c-1.1,0 -2,0.9 -2,2v11h2c0,1.66 1.34,3 3,3s3,-1.34 3,-3h6c0,1.66 1.34,3 3,3s3,-1.34 3,-3h2v-5l-3,-4zM6,18.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM18,18.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z"),

        // 5. BUSINESS
        AppIconDefinition("work", "کسب‌وکار", "work briefcase office job", IconCategory.BUSINESS, Icons.Rounded.Work, "M20,6h-4V4c0,-1.11 -0.89,-2 -2,-2h-4c-1.11,0 -2,0.89 -2,2v2H4c-1.11,0 -1.99,0.89 -1.99,2L2,19c0,1.11 0.89,2 2,2h16c1.11,0 2,-0.89 2,-2V8c0,-1.11 -0.89,-2 -2,-2zM14,6h-4V4h4v2z"),
        AppIconDefinition("business", "شرکت", "business building office company", IconCategory.BUSINESS, Icons.Rounded.Business, "M12,7V3H2v18h20V7H12zM6,19H4v-2h2v2zM6,15H4v-2h2v2zM6,11H4V9h2v2zM6,7H4V5h2v2zM10,19H8v-2h2v2zM10,15H8v-2h2v2zM10,11H8V9h2v2zM10,7H8V5h2v2zM20,19h-8v-2h2v-2h-2v-2h2v-2h-2V9h8v10z"),
        AppIconDefinition("trending_up", "رشد", "trending chart growth analytics", IconCategory.BUSINESS, Icons.AutoMirrored.Rounded.TrendingUp, "M16,6l2.29,2.29 -4.88,4.88 -4,-4L2,16.59 3.41,18l6,-6 4,4 6.3,-6.29L22,12V6z"),
        AppIconDefinition("bar_chart", "نمودار", "chart stats report analytics", IconCategory.BUSINESS, Icons.Rounded.BarChart, "M5,9.2h3V19H5zM10.6,5h2.8v14h-2.8zM16.2,13H19v6h-2.8z"),
        AppIconDefinition("calendar", "تقویم", "calendar date schedule event", IconCategory.BUSINESS, Icons.Rounded.CalendarMonth, "M19,4h-1V2h-2v2H8V2H6v2H5c-1.11,0 -1.99,0.9 -1.99,2L3,20c0,1.1 0.89,2 2,2h14c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2zM19,20H5V10h14v10z"),
        AppIconDefinition("handshake", "همکاری", "handshake deal partner contract", IconCategory.BUSINESS, Icons.Rounded.Badge, "M20,7h-5V4c0,-1.1 -0.9,-2 -2,-2h-2c-1.1,0 -2,0.9 -2,2v3H4c-1.1,0 -2,0.9 -2,2v11c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V9c0,-1.1 -0.9,-2 -2,-2zM11,4h2v5h-2V4zM11,16h-2v-2h2v2zM15,16h-2v-2h2v2z"),

        // 6. EDUCATION
        AppIconDefinition("school", "مدرسه", "school education graduation university", IconCategory.EDUCATION, Icons.Rounded.School, "M5,13.18v4L12,21l7,-3.82v-4L12,17l-7,-3.82zM12,3L1,9l11,6 9,-4.91V17h2V9L12,3z"),
        AppIconDefinition("book", "کتاب", "book read study course", IconCategory.EDUCATION, Icons.AutoMirrored.Rounded.MenuBook, "M18,2H6c-1.1,0 -2,0.9 -2,2v16c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM6,4h5v8l-2.5,-1.5L6,12V4z"),
        AppIconDefinition("library", "کتابخانه", "library books archive lessons", IconCategory.EDUCATION, Icons.AutoMirrored.Rounded.LibraryBooks, "M4,6H2v14c0,1.1 0.9,2 2,2h14v-2H4V6zM20,2H8c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM19,11H9V9h10v2zM15,15H9v-2h6v2zM19,7H9V5h10v2z"),
        AppIconDefinition("quiz", "آزمون", "quiz exam test question", IconCategory.EDUCATION, Icons.Rounded.Quiz, "M4,6H2v14c0,1.1 0.9,2 2,2h14v-2H4V6zM20,2H8c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V4c0,-1.1 -0.9,-2 -2,-2zM14.01,15H12v-2h2.01v2zM15.88,8.76l-0.9,0.92c-0.72,0.73 -1.17,1.33 -1.17,2.32h-2v-0.5c0,-1.1 0.45,-2.1 1.17,-2.83l1.24,-1.26c0.37,-0.36 0.59,-0.86 0.59,-1.41 0,-1.1 -0.9,-2 -2,-2s-2,0.9 -2,2H9c0,-2.21 1.79,-4 4,-4s4,1.79 4,4c0,0.88 -0.36,1.68 -0.93,2.25z"),
        AppIconDefinition("lightbulb", "ایده", "lightbulb idea tip hint", IconCategory.EDUCATION, Icons.Rounded.Lightbulb, "M9,21c0,0.55 0.45,1 1,1h4c0.55,0 1,-0.45 1,-1v-1H9v1zM12,2C8.14,2 5,5.14 5,9c0,2.38 1.19,4.47 3,5.74V17c0,0.55 0.45,1 1,1h6c0.55,0 1,-0.45 1,-1v-2.26c1.81,-1.27 3,-3.36 3,-5.74 0,-3.86 -3.14,-7 -7,-7z"),
        AppIconDefinition("science", "علم و آزمایش", "science lab chemistry", IconCategory.EDUCATION, Icons.Rounded.Science, "M19.8,18.4L14,10.67V6.5l1.35,-1.69c0.26,-0.33 0.03,-0.81 -0.39,-0.81H9.04c-0.42,0 -0.65,0.48 -0.39,0.81L10,6.5v4.17L4.2,18.4c-0.49,0.66 -0.02,1.6 0.8,1.6h14c0.82,0 1.29,-0.94 0.8,-1.6z"),

        // 7. MEDIA
        AppIconDefinition("play", "پخش", "play media start video", IconCategory.MEDIA, Icons.Rounded.PlayArrow, "M8,5v14l11,-7z"),
        AppIconDefinition("videocam", "ویدیو", "video camera movie film", IconCategory.MEDIA, Icons.Rounded.Videocam, "M17,10.5V7c0,-0.55 -0.45,-1 -1,-1H4c-0.55,0 -1,0.45 -1,1v10c0,0.55 0.45,1 1,1h12c0.55,0 1,-0.45 1,-1v-3.5l4,4v-11l-4,4z"),
        AppIconDefinition("music", "موسیقی", "music audio sound song", IconCategory.MEDIA, Icons.Rounded.MusicNote, "M12,3v10.55c-0.59,-0.34 -1.27,-0.55 -2,-0.55 -2.21,0 -4,1.79 -4,4s1.79,4 4,4 4,-1.79 4,-4V7h4V3h-6z"),
        AppIconDefinition("image", "تصویر", "image photo gallery picture", IconCategory.MEDIA, Icons.Rounded.Image, "M21,19V5c0,-1.1 -0.9,-2 -2,-2H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2zM8.5,13.5l2.5,3.01L14.5,12l4.5,6H5l3.5,-4.5z"),
        AppIconDefinition("camera", "دوربین", "camera photo snap", IconCategory.MEDIA, Icons.Rounded.PhotoCamera, "M12,15.2c1.77,0 3.2,-1.43 3.2,-3.2S13.77,8.8 12,8.8 8.8,10.23 8.8,12s1.43,3.2 3.2,3.2zM9,2L7.17,4H4c-1.1,0 -2,0.9 -2,2v12c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V6c0,-1.1 -0.9,-2 -2,-2h-3.17L15,2H9z"),
        AppIconDefinition("headphones", "پادکست", "headphones audio podcast listen", IconCategory.MEDIA, Icons.Rounded.Headphones, "M12,3c-4.97,0 -9,4.03 -9,9v7c0,1.1 0.9,2 2,2h4v-8H5v-1c0,-3.87 3.13,-7 7,-7s7,3.13 7,7v1h-4v8h4c1.1,0 2,-0.9 2,-2v-7c0,-4.97 -4.03,-9 -9,-9z"),

        // 8. NAVIGATION
        AppIconDefinition("list", "فهرست", "list menu items index", IconCategory.NAVIGATION, Icons.Rounded.FormatListBulleted, "M4,10.5c-0.83,0 -1.5,0.67 -1.5,1.5s0.67,1.5 1.5,1.5 1.5,-0.67 1.5,-1.5 -0.67,-1.5 -1.5,-1.5zM4,4.5c-0.83,0 -1.5,0.67 -1.5,1.5S3.17,7.5 4,7.5 5.5,6.83 5.5,6 4.83,4.5 4,4.5zM4,16.5c-0.83,0 -1.5,0.68 -1.5,1.5s0.68,1.5 1.5,1.5 1.5,-0.68 1.5,-1.5 -0.67,-1.5 -1.5,-1.5zM7,19h14v-2H7v2zM7,13h14v-2H7v2zM7,5v2h14V5H7z"),
        AppIconDefinition("dashboard", "پیشخوان", "dashboard grid widgets overview", IconCategory.NAVIGATION, Icons.Rounded.Dashboard, "M3,13h8V3H3v10zM3,21h8v-6H3v6zM13,21h8V11h-8v10zM13,3v6h8V3h-8z"),
        AppIconDefinition("menu", "منو", "menu hamburger nav drawer", IconCategory.NAVIGATION, Icons.Rounded.Menu, "M3,18h18v-2H3v2zM3,13h18v-2H3v2zM3,6v2h18V6H3z"),
        AppIconDefinition("explore", "کاوش", "explore compass discover map", IconCategory.NAVIGATION, Icons.Rounded.Explore, "M12,10.9c-0.61,0 -1.1,0.49 -1.1,1.1s0.49,1.1 1.1,1.1c0.61,0 1.1,-0.49 1.1,-1.1s-0.49,-1.1 -1.1,-1.1zM12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM14.19,14.19L6,18l3.81,-8.19L18,6l-3.81,8.19z"),
        AppIconDefinition("location", "مکان", "location pin map address", IconCategory.NAVIGATION, Icons.Rounded.LocationOn, "M12,2C8.13,2 5,5.13 5,9c0,5.25 7,13 7,13s7,-7.75 7,-13c0,-3.87 -3.13,-7 -7,-7zM12,11.5c-1.38,0 -2.5,-1.12 -2.5,-2.5s1.12,-2.5 2.5,-2.5 2.5,1.12 2.5,2.5 -1.12,2.5 -2.5,2.5z"),
        AppIconDefinition("layers", "صفحات", "layers pages stack", IconCategory.NAVIGATION, Icons.Rounded.Layers, "M11.99,18.54l-7.37,-5.73L3,14.07l9,7 9,-7 -1.63,-1.27 -7.38,5.74zM12,16l7.36,-5.73L21,9l-9,-7 -9,7 1.63,1.27L12,16z"),

        // 9. SETTINGS
        AppIconDefinition("settings", "تنظیمات", "settings gear config preferences", IconCategory.SETTINGS, Icons.Rounded.Settings, "M19.14,12.94c0.04,-0.3 0.06,-0.61 0.06,-0.94 0,-0.32 -0.02,-0.64 -0.07,-0.94l2.03,-1.58c0.18,-0.14 0.23,-0.41 0.12,-0.61l-1.92,-3.32c-0.12,-0.22 -0.37,-0.29 -0.59,-0.22l-2.39,0.96c-0.5,-0.38 -1.03,-0.7 -1.62,-0.94L14.4,2.81c-0.04,-0.24 -0.24,-0.41 -0.48,-0.41h-3.84c-0.24,0 -0.43,0.17 -0.47,0.41L9.25,5.35C8.66,5.59 8.12,5.92 7.63,6.29L5.24,5.33c-0.22,-0.08 -0.47,0 -0.59,0.22L2.74,8.87C2.62,9.08 2.66,9.34 2.86,9.48l2.03,1.58C4.84,11.36 4.8,11.69 4.8,12s0.02,0.64 0.07,0.94l-2.03,1.58c-0.18,0.14 -0.23,0.41 -0.12,0.61l1.92,3.32c0.12,0.22 0.37,0.29 0.59,0.22l2.39,-0.96c0.5,0.38 1.03,0.7 1.62,0.94l0.36,2.54c0.05,0.24 0.24,0.41 0.48,0.41h3.84c0.24,0 0.44,-0.17 0.47,-0.41l0.36,-2.54c0.59,-0.24 1.13,-0.56 1.62,-0.94l2.39,0.96c0.22,0.08 0.47,0 0.59,-0.22l1.92,-3.32c0.12,-0.22 0.07,-0.47 -0.12,-0.61l-2.01,-1.58zM12,15.6c-1.98,0 -3.6,-1.62 -3.6,-3.6s1.62,-3.6 3.6,-3.6 3.6,1.62 3.6,3.6 -1.62,3.6 -3.6,3.6z"),
        AppIconDefinition("tune", "تنظیم دقیق", "tune sliders filter options", IconCategory.SETTINGS, Icons.Rounded.Tune, "M3,17v2h6v-2H3zM3,5v2h10V5H3zM13,21v-2h8v-2h-8v-2h-2v6h2zM7,9v2H3v2h4v2h2V9H7zM21,13v-2H11v2h10zM15,9h2V7h4V5h-4V3h-2v6z"),
        AppIconDefinition("lock", "قفل", "lock security password private", IconCategory.SETTINGS, Icons.Rounded.Lock, "M18,8h-1V6c0,-2.76 -2.24,-5 -5,-5S7,3.24 7,6v2H6c-1.1,0 -2,0.9 -2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V10c0,-1.1 -0.9,-2 -2,-2zM12,17c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2zM15.1,8H8.9V6c0,-1.71 1.39,-3.1 3.1,-3.1 1.71,0 3.1,1.39 3.1,3.1v2z"),
        AppIconDefinition("palette", "رنگ و پوسته", "palette theme color design", IconCategory.SETTINGS, Icons.Rounded.Palette, "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9c0.83,0 1.5,-0.67 1.5,-1.5 0,-0.39 -0.15,-0.74 -0.39,-1.01 -0.23,-0.26 -0.38,-0.61 -0.38,-0.99 0,-0.83 0.67,-1.5 1.5,-1.5H16c2.76,0 5,-2.24 5,-5 0,-4.42 -4.03,-8 -9,-8z"),
        AppIconDefinition("security", "امنیت", "security shield protection", IconCategory.SETTINGS, Icons.Rounded.Security, "M12,1L3,5v6c0,5.55 3.84,10.74 9,12 5.16,-1.26 9,-6.45 9,-12V5l-9,-4z"),
        AppIconDefinition("dark_mode", "حالت شب", "dark mode moon night theme", IconCategory.SETTINGS, Icons.Rounded.DarkMode, "M12,3c-4.97,0 -9,4.03 -9,9s4.03,9 9,9 9,-4.03 9,-9c0,-0.46 -0.04,-0.92 -0.1,-1.36 -0.98,1.37 -2.58,2.26 -4.4,2.26 -2.98,0 -5.4,-2.42 -5.4,-5.4 0,-1.81 0.89,-3.42 2.26,-4.4 -0.44,-0.06 -0.9,-0.1 -1.36,-0.1z"),

        // 10. FILES
        AppIconDefinition("folder", "پوشه", "folder directory files", IconCategory.FILES, Icons.Rounded.Folder, "M10,4H4c-1.1,0 -1.99,0.9 -1.99,2L2,18c0,1.1 0.9,2 2,2h16c1.1,0 2,-0.9 2,-2V8c0,-1.1 -0.9,-2 -2,-2h-8l-2,-2z"),
        AppIconDefinition("article", "مقاله", "article document text page", IconCategory.FILES, Icons.AutoMirrored.Rounded.Article, "M19,3H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM14,17H7v-2h7v2zM17,13H7v-2h10v2zM17,9H7V7h10v2z"),
        AppIconDefinition("description", "فایل متنی", "file document pdf notes", IconCategory.FILES, Icons.Rounded.Description, "M14,2H6c-1.1,0 -1.99,0.9 -1.99,2L4,20c0,1.1 0.89,2 1.99,2H18c1.1,0 2,-0.9 2,-2V8l-6,-6zM16,18H8v-2h8v2zM16,14H8v-2h8v2zM13,9V3.5L18.5,9H13z"),
        AppIconDefinition("download", "دانلود", "download save file offline", IconCategory.FILES, Icons.Rounded.Download, "M19,9h-4V3H9v6H5l7,7 7,-7zM5,18v2h14v-2H5z"),
        AppIconDefinition("upload", "آپلود", "upload attach file export", IconCategory.FILES, Icons.Rounded.Upload, "M9,16h6v-6h4l-7,-7 -7,7h4zM5,18h14v2H5z"),
        AppIconDefinition("cloud", "پشتیبان", "cloud backup storage sync", IconCategory.FILES, Icons.Rounded.Cloud, "M19.35,10.04C18.67,6.59 15.64,4 12,4 9.11,4 6.6,5.64 5.35,8.04 2.34,8.36 0,10.91 0,14c0,3.31 2.69,6 6,6h13c2.76,0 5,-2.24 5,-5 0,-2.64 -2.05,-4.78 -4.65,-4.96z"),

        // 11. FINANCE
        AppIconDefinition("wallet", "کیف پول", "wallet money cash balance", IconCategory.FINANCE, Icons.Rounded.AccountBalanceWallet, "M21,18v1c0,1.1 -0.9,2 -2,2H5c-1.11,0 -2,-0.9 -2,-2V5c0,-1.1 0.89,-2 2,-2h14c1.1,0 2,0.9 2,2v1h-9c-1.11,0 -2,0.9 -2,2v8c0,1.1 0.89,2 2,2h9zM12,16h10V8H12v8zM16,13.5c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5z"),
        AppIconDefinition("credit_card", "کارت بانکی", "card credit bank payment", IconCategory.FINANCE, Icons.Rounded.CreditCard, "M20,4H4c-1.11,0 -1.99,0.89 -1.99,2L2,18c0,1.11 0.89,2 2,2h16c1.11,0 2,-0.89 2,-2V6c0,-1.11 -0.89,-2 -2,-2zM20,18H4v-6h16v6zM20,8H4V6h16v2z"),
        AppIconDefinition("bank", "بانک", "bank account finance", IconCategory.FINANCE, Icons.Rounded.AccountBalance, "M4,10v7h3v-7H4zM10,10v7h3v-7h-3zM2,22h19v-3H2v3zM16,10v7h3v-7h-3zM11.5,1L2,6v2h19V6l-9.5,-5z"),
        AppIconDefinition("receipt", "فاکتور", "receipt invoice bill payment", IconCategory.FINANCE, Icons.AutoMirrored.Rounded.ReceiptLong, "M19.5,3.5L18,2l-1.5,1.5L15,2l-1.5,1.5L12,2l-1.5,1.5L9,2 7.5,3.5 6,2v14H3v3c0,1.66 1.34,3 3,3h12c1.66,0 3,-1.34 3,-3V2l-1.5,1.5zM15,11H9V9h6v2zM15,15H9v-2h6v2z"),
        AppIconDefinition("savings", "پس‌انداز", "savings money deposit coin", IconCategory.FINANCE, Icons.Rounded.Savings, "M12,2C6.48,2 2,6.48 2,12s4.48,10 10,10 10,-4.48 10,-10S17.52,2 12,2zM13.41,18.09V20h-2.67v-1.93c-1.71,-0.36 -3.16,-1.46 -3.27,-3.4h1.96c0.1,1.05 0.82,1.87 2.65,1.87 1.96,0 2.4,-0.98 2.4,-1.59 0,-0.83 -0.44,-1.61 -2.67,-2.14 -2.48,-0.6 -4.18,-1.62 -4.18,-3.67 0,-1.72 1.39,-2.84 3.11,-3.21V4h2.67v1.95c1.86,0.45 2.79,1.86 2.85,3.39H14.3c-0.05,-1.11 -0.64,-1.87 -2.22,-1.87 -1.5,0 -2.4,0.68 -2.4,1.64 0,0.84 0.65,1.39 2.67,1.91s4.18,1.39 4.18,3.91c-0.01,1.83 -1.38,2.83 -3.12,3.16z"),
        AppIconDefinition("vip", "ویژه (VIP)", "vip premium diamond crown", IconCategory.FINANCE, Icons.Rounded.WorkspacePremium, "M9.68,13.69L12,11.93l2.31,1.76 -0.88,-2.85L15.75,9h-2.84L12,6.19 11.09,9H8.25l2.31,1.84 -0.88,2.85zM20,10c0,-4.42 -3.58,-8 -8,-8s-8,3.58 -8,8c0,2.03 0.76,3.87 2,5.28V23l6,-2 6,2v-7.72c1.24,-1.41 2,-3.25 2,-5.28z"),

        // 12. FOOD
        AppIconDefinition("restaurant", "رستوران", "restaurant food menu dinner", IconCategory.FOOD, Icons.Rounded.Restaurant, "M11,9H9V2H7v7H5V2H3v7c0,2.12 1.66,3.84 3.75,3.97V22h2.5v-9.03C11.34,12.84 13,11.12 13,9V2h-2v7zM16,6v8h2.5v8H21V2c-2.76,0 -5,2.24 -5,4z"),
        AppIconDefinition("cafe", "کافه", "coffee cafe tea cup drink", IconCategory.FOOD, Icons.Rounded.LocalCafe, "M20,3H4v10c0,2.21 1.79,4 4,4h6c2.21,0 4,-1.79 4,-4v-3h2c1.11,0 2,-0.89 2,-2V5c0,-1.11 -0.89,-2 -2,-2zM20,8h-2V5h2v3zM4,19h16v2H4z"),
        AppIconDefinition("pizza", "پیتزا", "pizza fastfood snack", IconCategory.FOOD, Icons.Rounded.LocalPizza, "M12,2C8.43,2 5.23,3.54 3.01,6L12,22l8.99,-16C18.78,3.55 15.57,2 12,2zM7,7c0,-1.1 0.9,-2 2,-2s2,0.9 2,2 -0.9,2 -2,2 -2,-0.9 -2,-2zM12,15c-1.1,0 -2,-0.9 -2,-2s0.9,-2 2,-2 2,0.9 2,2 -0.9,2 -2,2z"),
        AppIconDefinition("bakery", "شیرینی", "cake bakery dessert sweet", IconCategory.FOOD, Icons.Rounded.Cake, "M12,6c1.11,0 2,-0.9 2,-2 0,-0.38 -0.1,-0.73 -0.29,-1.03L12,0l-1.71,2.97c-0.19,0.3 -0.29,0.65 -0.29,1.03 0,1.1 0.9,2 2,2zM18,9h-5V7h-2v2H6c-1.66,0 -3,1.34 -3,3v9c0,0.55 0.45,1 1,1h16c0.55,0 1,-0.45 1,-1v-9c0,-1.66 -1.34,-3 -3,-3z"),
        AppIconDefinition("grocery", "خواربار", "grocery kitchen food basket", IconCategory.FOOD, Icons.Rounded.Fastfood, "M18.06,22.99h1.66c0.84,0 1.53,-0.64 1.63,-1.46L23,5.05h-5V1h-1.97v4.05h-4.97l0.3,2.34c1.71,0.47 3.31,1.32 4.27,2.26 1.44,1.42 2.43,2.89 2.43,5.29v8.05zM1,21.99V21h15.03v0.99c0,0.55 -0.45,1 -1.01,1H2.01c-0.56,0 -1.01,-0.45 -1.01,-1zM16.03,14.99c0,-8 -15.03,-8 -15.03,0h15.03z"),
        AppIconDefinition("icecream", "نوشیدنی", "icecream drink cold sweet", IconCategory.FOOD, Icons.Rounded.Icecream, "M16,7c0,-2.21 -1.79,-4 -4,-4S8,4.79 8,7c-1.66,0 -3,1.34 -3,3 0,1.31 0.84,2.41 2,2.82L12,22l5,-9.18c1.16,-0.41 2,-1.51 2,-2.82 0,-1.66 -1.34,-3 -3,-3z"),

        // 13. TRAVEL
        AppIconDefinition("flight", "پرواز", "flight airplane travel trip", IconCategory.TRAVEL, Icons.Rounded.Flight, "M21,16v-2l-8,-5V3.5c0,-0.83 -0.67,-1.5 -1.5,-1.5S10,2.67 10,3.5V9l-8,5v2l8,-2.5V19l-2,1.5V22l3.5,-1 3.5,1v-1.5L13,19v-5.5l8,2.5z"),
        AppIconDefinition("car", "خودرو", "car drive taxi auto", IconCategory.TRAVEL, Icons.Rounded.DirectionsCar, "M18.92,6.01C18.72,5.42 18.16,5 17.5,5h-11c-0.66,0 -1.21,0.42 -1.42,1.01L3,12v8c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-1h12v1c0,0.55 0.45,1 1,1h1c0.55,0 1,-0.45 1,-1v-8l-2.08,-5.99zM6.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5S5.67,13 6.5,13s1.5,0.67 1.5,1.5S7.33,16 6.5,16zM17.5,16c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM5,11l1.5,-4.5h11L19,11H5z"),
        AppIconDefinition("hotel", "هتل", "hotel stay bed booking", IconCategory.TRAVEL, Icons.Rounded.Hotel, "M7,13c1.66,0 3,-1.34 3,-3S8.66,7 7,7s-3,1.34 -3,3 1.34,3 3,3zM19,7h-8v7H3V5H1v15h2v-3h18v3h2v-9c0,-2.21 -1.79,-4 -4,-4z"),
        AppIconDefinition("map", "نقشه", "map route directions guide", IconCategory.TRAVEL, Icons.Rounded.Map, "M20.5,3l-0.16,0.03L15,5.1 9,3 3.36,4.9c-0.21,0.07 -0.36,0.25 -0.36,0.48V20.5c0,0.28 0.22,0.5 0.5,0.5l0.16,-0.03L9,18.9l6,2.1 5.64,-1.9c0.21,-0.07 0.36,-0.25 0.36,-0.48V3.5c0,-0.28 -0.22,-0.5 -0.5,-0.5zM15,19l-6,-2.11V5l6,2.11V19z"),
        AppIconDefinition("train", "قطار", "train metro subway rail", IconCategory.TRAVEL, Icons.Rounded.Train, "M12,2c-4,0 -8,0.5 -8,4v9.5C4,17.43 5.57,19 7.5,19L6,20.5v0.5h2.23l2,-2H14l2,2h2v-0.5L16.5,19c1.93,0 3.5,-1.57 3.5,-3.5V6c0,-3.5 -3.58,-4 -8,-4zM7.5,17c-0.83,0 -1.5,-0.67 -1.5,-1.5S6.67,14 7.5,14s1.5,0.67 1.5,1.5S8.33,17 7.5,17zM16.5,17c-0.83,0 -1.5,-0.67 -1.5,-1.5s0.67,-1.5 1.5,-1.5 1.5,0.67 1.5,1.5 -0.67,1.5 -1.5,1.5zM18,11H6V6h12v5z"),
        AppIconDefinition("bike", "دوچرخه", "bike cycling sport travel", IconCategory.TRAVEL, Icons.AutoMirrored.Rounded.DirectionsBike, "M15.5,5.5c1.1,0 2,-0.9 2,-2s-0.9,-2 -2,-2 -2,0.9 -2,2 0.9,2 2,2zM5,12c-2.8,0 -5,2.2 -5,5s2.2,5 5,5 5,-2.2 5,-5 -2.2,-5 -5,-5zM5,20.5c-1.9,0 -3.5,-1.6 -3.5,-3.5s1.6,-3.5 3.5,-3.5 3.5,1.6 3.5,3.5 -1.6,3.5 -3.5,3.5zM19,12c-2.8,0 -5,2.2 -5,5s2.2,5 5,5 5,-2.2 5,-5 -2.2,-5 -5,-5zM19,20.5c-1.9,0 -3.5,-1.6 -3.5,-3.5s1.6,-3.5 3.5,-3.5 3.5,1.6 3.5,3.5 -1.6,3.5 -3.5,3.5z"),

        // 14. TOOLS
        AppIconDefinition("build", "ابزار", "build wrench tool fix repair", IconCategory.TOOLS, Icons.Rounded.Build, "M22.7,19l-9.1,-9.1c0.9,-2.3 0.4,-5 -1.5,-6.9 -2,-2 -5,-2.4 -7.4,-1.3L9,6 6,9 1.6,4.7C0.4,7.1 0.9,10.1 2.9,12.1c1.9,1.9 4.6,2.4 6.9,1.5l9.1,9.1c0.4,0.4 1,0.4 1.4,0l2.3,-2.3c0.5,-0.4 0.5,-1.1 0.1,-1.4z"),
        AppIconDefinition("calculate", "ماشین‌حساب", "calculator math compute", IconCategory.TOOLS, Icons.Rounded.Calculate, "M19,3H5c-1.1,0 -2,0.9 -2,2v14c0,1.1 0.9,2 2,2h14c1.1,0 2,-0.9 2,-2V5c0,-1.1 -0.9,-2 -2,-2zM13.03,7.06L14.09,6l1.41,1.41L16.91,6l1.06,1.06 -1.41,1.41 1.41,1.41 -1.06,1.06 -1.41,-1.4 -1.41,1.41 -1.06,-1.06 1.41,-1.41 -1.41,-1.42zM6.25,7.72h5v1.5h-5v-1.5zM11.5,16h-2v2H8v-2H6v-1.5h2v-2h1.5v2h2V16zM18,17.25h-5v-1.5h5v1.5zM18,14.75h-5v-1.5h5v1.5z"),
        AppIconDefinition("qr_code", "بارکد", "qr code scan barcode", IconCategory.TOOLS, Icons.Rounded.QrCode, "M3,11h8V3H3v8zM5,5h4v4H5V5zM3,21h8v-8H3v8zM5,15h4v4H5v-4zM13,3v8h8V3h-8zM19,9h-4V5h4v4zM13,13h2v2h-2zM15,15h2v2h-2zM13,17h2v2h-2zM17,17h2v2h-2zM19,19h2v2h-2z"),
        AppIconDefinition("timer", "زمان‌سنج", "timer clock alarm stopwatch", IconCategory.TOOLS, Icons.Rounded.Timer, "M15,1H9v2h6V1zM11,14h2V8h-2v6zM19.03,7.39l1.42,-1.42c-0.43,-0.51 -0.9,-0.99 -1.41,-1.41l-1.42,1.42C16.07,4.74 14.12,4 12,4c-4.97,0 -9,4.03 -9,9s4.02,9 9,9 9,-4.03 9,-9c0,-2.12 -0.74,-4.07 -1.97,-5.61zM12,20c-3.87,0 -7,-3.13 -7,-7s3.13,-7 7,-7 7,3.13 7,7 -3.13,7 -7,7z"),
        AppIconDefinition("edit", "ویرایش", "edit pencil write note", IconCategory.TOOLS, Icons.Rounded.Edit, "M3,17.25V21h3.75L17.81,9.94l-3.75,-3.75L3,17.25zM20.71,7.04c0.39,-0.39 0.39,-1.02 0,-1.41l-2.34,-2.34c-0.39,-0.39 -1.02,-0.39 -1.41,0l-1.83,1.83 3.75,3.75 1.83,-1.83z"),
        AppIconDefinition("code", "کد", "code developer script terminal", IconCategory.TOOLS, Icons.Rounded.Code, "M9.4,16.6L4.8,12l4.6,-4.6L8,6l-6,6 6,6 1.4,-1.4zM14.6,16.6l4.6,-4.6 -4.6,-4.6L16,6l6,6 -6,6 -1.4,-1.4z")
    )

    private val byKey: Map<String, AppIconDefinition> = allIcons.associateBy { it.key }

    fun findByKey(key: String?): AppIconDefinition? {
        if (key.isNullOrBlank() || key == KEY_NONE) return null
        return byKey[key.trim().lowercase()]
    }

    fun vectorPathForKey(key: String?): String? = findByKey(key)?.vectorPathData

    fun search(query: String, category: IconCategory? = null): List<AppIconDefinition> {
        val q = query.trim().lowercase()
        return allIcons.filter { def ->
            val catOk = category == null || def.category == category
            val queryOk = q.isEmpty() ||
                def.labelFa.lowercase().contains(q) ||
                def.key.lowercase().contains(q) ||
                def.keywordsEn.lowercase().contains(q) ||
                def.category.labelFa.lowercase().contains(q)
            catOk && queryOk
        }
    }

    fun countByCategory(category: IconCategory): Int =
        allIcons.count { it.category == category }
}
