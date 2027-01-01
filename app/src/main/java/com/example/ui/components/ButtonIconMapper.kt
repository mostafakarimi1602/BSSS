package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Email
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.ShoppingCart
import androidx.compose.material.icons.rounded.Star
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.models.ButtonIconKey

data class ButtonIconMeta(
    val icon: ImageVector?,
    @StringRes val labelRes: Int
)

fun ButtonIconKey.toMeta(): ButtonIconMeta = when (this) {
    ButtonIconKey.NONE -> ButtonIconMeta(null, R.string.icon_btn_none)
    ButtonIconKey.ADD -> ButtonIconMeta(Icons.Rounded.Add, R.string.icon_btn_add)
    ButtonIconKey.CHECK -> ButtonIconMeta(Icons.Rounded.Check, R.string.icon_btn_check)
    ButtonIconKey.STAR -> ButtonIconMeta(Icons.Rounded.Star, R.string.icon_btn_star)
    ButtonIconKey.PHONE -> ButtonIconMeta(Icons.Rounded.Phone, R.string.icon_btn_phone)
    ButtonIconKey.EMAIL -> ButtonIconMeta(Icons.Rounded.Email, R.string.icon_btn_email)
    ButtonIconKey.INFO -> ButtonIconMeta(Icons.Rounded.Info, R.string.icon_btn_info)
    ButtonIconKey.HOME -> ButtonIconMeta(Icons.Rounded.Home, R.string.icon_btn_home)
    ButtonIconKey.SHARE -> ButtonIconMeta(Icons.Rounded.Share, R.string.icon_btn_share)
    ButtonIconKey.HEART -> ButtonIconMeta(Icons.Rounded.Favorite, R.string.icon_btn_heart)
    ButtonIconKey.CART -> ButtonIconMeta(Icons.Rounded.ShoppingCart, R.string.icon_btn_cart)
    ButtonIconKey.SETTINGS -> ButtonIconMeta(Icons.Rounded.Settings, R.string.icon_btn_settings)
}
