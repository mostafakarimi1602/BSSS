package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.models.AppIconLibrary
import com.example.models.BackgroundGradientStyle
import com.example.models.ButtonIconKey
import com.example.models.ButtonWidthMode
import com.example.models.ColorHexUtils
import com.example.models.ProjectButton
import com.example.models.ProjectList
import com.example.storage.ProjectIconProcessor

@Composable
fun RenderedProjectButton(
    displayText: String,
    backgroundColorHex: String,
    textColorHex: String,
    textSizeSp: Int,
    widthMode: ButtonWidthMode,
    customWidthDp: Int,
    heightDp: Int,
    cornerRadiusDp: Int,
    iconKey: ButtonIconKey,
    isEnabled: Boolean,
    modifier: Modifier = Modifier,
    gradientStyle: BackgroundGradientStyle? = null,
    customIconKey: String? = null,
    iconColorHex: String? = null,
    isPremium: Boolean = false,
    lockedBgColorHex: String? = null,
    lockedTextColorHex: String? = null
) {
    val effectiveFgHex = if (isPremium && !lockedTextColorHex.isNullOrBlank()) {
        lockedTextColorHex
    } else {
        textColorHex
    }
    val fgColor = Color(ProjectIconProcessor.parseColorSafe(effectiveFgHex))
    val effectiveGradient = when {
        isPremium && !lockedBgColorHex.isNullOrBlank() -> BackgroundGradientStyle.solid(lockedBgColorHex)
        gradientStyle != null -> gradientStyle.normalized(backgroundColorHex)
        else -> BackgroundGradientStyle.solid(backgroundColorHex)
    }
    val effectiveIconKey = customIconKey?.takeIf { it.isNotBlank() && it != "none" }
        ?: iconKey.key.takeIf { it != "none" }
    val resolvedIcon = effectiveIconKey?.let { key ->
        AppIconLibrary.findByKey(key)?.imageVector ?: iconKey.toMeta().icon
    }
    val iconTint = if (!iconColorHex.isNullOrBlank() && !(isPremium && !lockedTextColorHex.isNullOrBlank())) {
        Color(ColorHexUtils.parseColorIntSafe(iconColorHex, ProjectIconProcessor.parseColorSafe(effectiveFgHex)))
    } else {
        fgColor
    }
    val resolvedText = displayText.ifBlank { stringResource(R.string.preview_default_button_text) }
    val shape = RoundedCornerShape(
        cornerRadiusDp.coerceIn(
            ProjectButton.MIN_CORNER_RADIUS_DP,
            ProjectButton.MAX_CORNER_RADIUS_DP
        ).dp
    )

    val widthModifier = when (widthMode) {
        ButtonWidthMode.FULL_WIDTH -> Modifier.fillMaxWidth()
        ButtonWidthMode.WRAP_CONTENT -> Modifier.wrapContentWidth()
        ButtonWidthMode.CUSTOM -> Modifier.width(
            customWidthDp.coerceIn(
                ProjectButton.MIN_CUSTOM_WIDTH_DP,
                ProjectButton.MAX_CUSTOM_WIDTH_DP
            ).dp
        )
    }

    Surface(
        modifier = modifier
            .then(widthModifier)
            .height(heightDp.coerceIn(ProjectButton.MIN_HEIGHT_DP, ProjectButton.MAX_HEIGHT_DP).dp)
            .alpha(if (isEnabled) 1f else 0.45f),
        shape = shape,
        color = Color.Transparent,
        shadowElevation = if (isEnabled) 2.dp else 0.dp
    ) {
        Box(
            modifier = Modifier
                .clip(shape)
                .background(effectiveGradient.toComposeBrush(backgroundColorHex))
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.Center
            ) {
                if (isPremium) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "عنصر ویژه قفل‌شده",
                        tint = fgColor,
                        modifier = Modifier.size((textSizeSp + 2).coerceIn(15, 24).dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                } else if (resolvedIcon != null) {
                    Icon(
                        imageVector = resolvedIcon,
                        contentDescription = null,
                        tint = iconTint,
                        modifier = Modifier.size((textSizeSp + 4).coerceIn(16, 28).dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(
                    text = resolvedText,
                    color = fgColor,
                    style = MaterialTheme.typography.labelLarge.copy(
                        fontSize = textSizeSp.coerceIn(
                            ProjectButton.MIN_TEXT_SIZE_SP,
                            ProjectButton.MAX_TEXT_SIZE_SP
                        ).sp,
                        fontWeight = FontWeight.SemiBold,
                        lineHeight = (textSizeSp + 6).sp
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
fun RenderedProjectList(
    title: String,
    backgroundColorHex: String,
    textColorHex: String,
    textSizeSp: Int,
    itemSpacingDp: Int,
    isEnabled: Boolean,
    itemTitlesAndSubtitles: List<Pair<String, String>>,
    modifier: Modifier = Modifier,
    gradientStyle: BackgroundGradientStyle? = null,
    isPremium: Boolean = false,
    lockedBgColorHex: String? = null,
    lockedTextColorHex: String? = null
) {
    val effectiveFgHex = if (isPremium && !lockedTextColorHex.isNullOrBlank()) {
        lockedTextColorHex
    } else {
        textColorHex
    }
    val fgColor = Color(ProjectIconProcessor.parseColorSafe(effectiveFgHex))
    val effectiveGradient = when {
        isPremium && !lockedBgColorHex.isNullOrBlank() -> BackgroundGradientStyle.solid(lockedBgColorHex, "#ECEFF1")
        gradientStyle != null -> gradientStyle.normalized(backgroundColorHex)
        else -> BackgroundGradientStyle.solid(backgroundColorHex, "#FFFFFF")
    }
    val resolvedTitle = title.ifBlank { stringResource(R.string.preview_default_list_title) }
    val clampedTextSize = textSizeSp.coerceIn(
        ProjectList.MIN_TEXT_SIZE_SP,
        ProjectList.MAX_TEXT_SIZE_SP
    )
    val shape = MaterialTheme.shapes.large

    Surface(
        modifier = modifier
            .fillMaxWidth()
            .alpha(if (isEnabled) 1f else 0.45f),
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(effectiveGradient.toComposeBrush(backgroundColorHex))
                .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                if (isPremium) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "فهرست ویژه قفل‌شده",
                        tint = fgColor,
                        modifier = Modifier.size(18.dp)
                    )
                }
                Text(
                    text = resolvedTitle,
                    color = fgColor,
                    style = MaterialTheme.typography.titleMedium.copy(
                        fontSize = (clampedTextSize + 2).sp,
                        fontWeight = FontWeight.Bold
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (itemTitlesAndSubtitles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(
                            fgColor.copy(alpha = 0.06f),
                            MaterialTheme.shapes.small
                        )
                        .padding(horizontal = 12.dp, vertical = 14.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = stringResource(R.string.editor_list_empty_items),
                        color = fgColor.copy(alpha = 0.65f),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            } else {
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(
                        itemSpacingDp.coerceIn(
                            ProjectList.MIN_SPACING_DP,
                            ProjectList.MAX_SPACING_DP
                        ).dp
                    )
                ) {
                    itemTitlesAndSubtitles.forEach { (itemTitle, itemSubtitle) ->
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = MaterialTheme.shapes.small,
                            color = fgColor.copy(alpha = 0.06f),
                            border = BorderStroke(1.dp, fgColor.copy(alpha = 0.12f))
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(2.dp)
                            ) {
                                Text(
                                    text = itemTitle,
                                    color = fgColor,
                                    style = MaterialTheme.typography.bodyMedium.copy(
                                        fontSize = clampedTextSize.sp,
                                        fontWeight = FontWeight.Medium
                                    ),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                if (itemSubtitle.isNotBlank()) {
                                    Text(
                                        text = itemSubtitle,
                                        color = fgColor.copy(alpha = 0.72f),
                                        style = MaterialTheme.typography.bodySmall.copy(
                                            fontSize = (clampedTextSize - 2).coerceAtLeast(10).sp
                                        ),
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
