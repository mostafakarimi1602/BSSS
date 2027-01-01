package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import com.example.R
import com.example.models.ProjectIconKey
import com.example.ui.theme.CobaltPrimary
import com.example.ui.theme.IconTileAmber
import com.example.ui.theme.IconTileEmerald
import com.example.ui.theme.IconTileIndigo
import com.example.ui.theme.IconTileSlate
import com.example.ui.theme.TealSecondary

data class ProjectIconVisual(
    val icon: ImageVector,
    val tintBackground: Color,
    @StringRes val labelRes: Int
)

fun ProjectIconKey.toVisual(): ProjectIconVisual = when (this) {
    ProjectIconKey.BLOCKS -> ProjectIconVisual(
        icon = Icons.Rounded.GridView,
        tintBackground = CobaltPrimary,
        labelRes = R.string.icon_placeholder_label_1
    )
    ProjectIconKey.TOOLS -> ProjectIconVisual(
        icon = Icons.Rounded.Build,
        tintBackground = TealSecondary,
        labelRes = R.string.icon_placeholder_label_2
    )
    ProjectIconKey.NOTES -> ProjectIconVisual(
        icon = Icons.Rounded.Description,
        tintBackground = IconTileIndigo,
        labelRes = R.string.icon_placeholder_label_3
    )
    ProjectIconKey.SHOP -> ProjectIconVisual(
        icon = Icons.Rounded.Storefront,
        tintBackground = IconTileEmerald,
        labelRes = R.string.icon_placeholder_label_4
    )
    ProjectIconKey.SETTINGS -> ProjectIconVisual(
        icon = Icons.Rounded.Settings,
        tintBackground = IconTileSlate,
        labelRes = R.string.icon_placeholder_label_5
    )
    ProjectIconKey.STAR -> ProjectIconVisual(
        icon = Icons.Rounded.AutoAwesome,
        tintBackground = IconTileAmber,
        labelRes = R.string.icon_placeholder_label_6
    )
}
