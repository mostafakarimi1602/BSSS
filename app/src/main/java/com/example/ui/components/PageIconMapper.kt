package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Book
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.models.PageIconKey

data class PageIconMeta(
    val icon: ImageVector?,
    @StringRes val labelRes: Int
)

fun PageIconKey.toMeta(): PageIconMeta = when (this) {
    PageIconKey.NONE -> PageIconMeta(null, R.string.icon_page_none)
    PageIconKey.HOME -> PageIconMeta(Icons.Rounded.Home, R.string.icon_page_home)
    PageIconKey.DASHBOARD -> PageIconMeta(Icons.Rounded.Dashboard, R.string.icon_page_dashboard)
    PageIconKey.LIST -> PageIconMeta(Icons.AutoMirrored.Rounded.ListAlt, R.string.icon_page_list)
    PageIconKey.STAR -> PageIconMeta(Icons.Rounded.Star, R.string.icon_page_star)
    PageIconKey.INFO -> PageIconMeta(Icons.Rounded.Info, R.string.icon_page_info)
    PageIconKey.SHOP -> PageIconMeta(Icons.Rounded.Storefront, R.string.icon_page_shop)
    PageIconKey.PERSON -> PageIconMeta(Icons.Rounded.Person, R.string.icon_page_person)
    PageIconKey.HEART -> PageIconMeta(Icons.Rounded.Favorite, R.string.icon_page_heart)
    PageIconKey.BOOK -> PageIconMeta(Icons.Rounded.Book, R.string.icon_page_book)
    PageIconKey.SETTINGS -> PageIconMeta(Icons.Rounded.Settings, R.string.icon_page_settings)
}
