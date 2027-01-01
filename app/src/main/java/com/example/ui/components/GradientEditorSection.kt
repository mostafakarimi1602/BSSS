package com.example.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.models.BackgroundGradientStyle
import com.example.models.ColorHexUtils
import com.example.models.GradientDirection

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GradientEditorSection(
    title: String,
    gradientStyle: BackgroundGradientStyle,
    defaultColorHex: String,
    recentColors: List<String>,
    favoriteColors: List<String>,
    onToggleFavoriteColor: (String) -> Unit,
    onRecordRecentColor: (String) -> Unit,
    onGradientChanged: (BackgroundGradientStyle) -> Unit
) {
    var editingStopIndex by remember { mutableIntStateOf(-1) }
    var showPicker by remember { mutableStateOf(false) }

    val safeColors = remember(gradientStyle, defaultColorHex) {
        gradientStyle.normalized(defaultColorHex).colors
    }

    val defaultPalette = remember {
        listOf("#0F4C81", "#00796B", "#7B1FA2", "#E65100")
    }

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold
            )

            // Live gradient/solid preview bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(40.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(gradientStyle.toComposeBrush(defaultColorHex))
                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                    .testTag("gradient_preview_bar")
            )

            // Color count selector (1 to 4)
            Text(
                text = "تعداد رنگ پس‌زمینه",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                (BackgroundGradientStyle.MIN_STOPS..BackgroundGradientStyle.MAX_STOPS).forEach { count ->
                    FilterChip(
                        selected = safeColors.size == count,
                        onClick = {
                            val next = when {
                                count < safeColors.size -> safeColors.take(count)
                                count > safeColors.size -> safeColors + List(count - safeColors.size) { idx ->
                                    defaultPalette.getOrElse(safeColors.size + idx) { defaultColorHex }
                                }
                                else -> safeColors
                            }
                            onGradientChanged(gradientStyle.copy(colors = next))
                        },
                        label = { Text(if (count == 1) "۱ (ثابت)" else count.toString()) },
                        modifier = Modifier.testTag("gradient_count_$count")
                    )
                }
            }

            // Stop editors
            safeColors.forEachIndexed { idx, hex ->
                val stopColor = Color(ColorHexUtils.parseColorIntSafe(hex, 0xFF0F4C81.toInt()))
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(MaterialTheme.colorScheme.surface)
                        .clickable {
                            editingStopIndex = idx
                            showPicker = true
                        }
                        .padding(horizontal = 10.dp, vertical = 6.dp)
                        .testTag("gradient_stop_row_$idx"),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(stopColor)
                            .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (safeColors.size == 1) "رنگ پس‌زمینه" else "رنگ شماره ${idx + 1}",
                            style = MaterialTheme.typography.bodyMedium
                        )
                        Text(
                            text = hex,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    if (safeColors.size > BackgroundGradientStyle.MIN_STOPS) {
                        IconButton(
                            onClick = {
                                val next = safeColors.filterIndexed { i, _ -> i != idx }
                                onGradientChanged(gradientStyle.copy(colors = next))
                            },
                            modifier = Modifier.testTag("gradient_remove_stop_$idx")
                        ) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "حذف رنگ ${idx + 1}",
                                tint = MaterialTheme.colorScheme.error
                            )
                        }
                    }
                }
            }

            if (safeColors.size < BackgroundGradientStyle.MAX_STOPS) {
                OutlinedButton(
                    onClick = {
                        val nextColor = defaultPalette.getOrElse(safeColors.size) { "#00796B" }
                        onGradientChanged(gradientStyle.copy(colors = safeColors + nextColor))
                    },
                    modifier = Modifier.testTag("gradient_add_stop_button")
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("افزودن رنگ بعدی")
                }
            }

            // Direction picker (only meaningful when >= 2 colors)
            if (safeColors.size >= 2) {
                Text(
                    text = "جهت گرادیان",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    GradientDirection.entries.forEach { dir ->
                        FilterChip(
                            selected = gradientStyle.direction == dir,
                            onClick = { onGradientChanged(gradientStyle.copy(direction = dir)) },
                            label = { Text(dir.persianLabel()) },
                            modifier = Modifier.testTag("gradient_dir_${dir.key}")
                        )
                    }
                }
            }
        }
    }

    if (showPicker && editingStopIndex in safeColors.indices) {
        val currentHex = safeColors[editingStopIndex]
        ColorPickerDialog(
            title = if (safeColors.size == 1) "انتخاب رنگ پس‌زمینه" else "انتخاب رنگ شماره ${editingStopIndex + 1}",
            initialHex = currentHex,
            defaultHex = defaultColorHex,
            recentColors = recentColors,
            favoriteColors = favoriteColors,
            onToggleFavorite = onToggleFavoriteColor,
            onColorSelected = { selectedHex ->
                onRecordRecentColor(selectedHex)
                val updated = safeColors.toMutableList().apply { set(editingStopIndex, selectedHex) }
                onGradientChanged(gradientStyle.copy(colors = updated))
                showPicker = false
            },
            onDismiss = { showPicker = false }
        )
    }
}

fun GradientDirection.persianLabel(): String = when (this) {
    GradientDirection.LEFT_TO_RIGHT -> "چپ به راست"
    GradientDirection.RIGHT_TO_LEFT -> "راست به چپ"
    GradientDirection.TOP_TO_BOTTOM -> "بالا به پایین"
    GradientDirection.BOTTOM_TO_TOP -> "پایین به بالا"
    GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT -> "مورب ↘"
    GradientDirection.BOTTOM_LEFT_TO_TOP_RIGHT -> "مورب ↗"
}

fun BackgroundGradientStyle.toComposeBrush(fallbackHex: String = "#0F4C81"): Brush {
    val norm = normalized(fallbackHex)
    val composeColors = norm.colors.map {
        Color(ColorHexUtils.parseColorIntSafe(it, 0xFF0F4C81.toInt()))
    }
    if (composeColors.size == 1) {
        return Brush.linearGradient(colors = listOf(composeColors.first(), composeColors.first()))
    }
    val (start, end) = when (direction) {
        GradientDirection.LEFT_TO_RIGHT -> Offset(0f, 0f) to Offset(Float.POSITIVE_INFINITY, 0f)
        GradientDirection.RIGHT_TO_LEFT -> Offset(Float.POSITIVE_INFINITY, 0f) to Offset(0f, 0f)
        GradientDirection.TOP_TO_BOTTOM -> Offset(0f, 0f) to Offset(0f, Float.POSITIVE_INFINITY)
        GradientDirection.BOTTOM_TO_TOP -> Offset(0f, Float.POSITIVE_INFINITY) to Offset(0f, 0f)
        GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT -> Offset(0f, 0f) to Offset(Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY)
        GradientDirection.BOTTOM_LEFT_TO_TOP_RIGHT -> Offset(0f, Float.POSITIVE_INFINITY) to Offset(Float.POSITIVE_INFINITY, 0f)
    }
    return Brush.linearGradient(colors = composeColors, start = start, end = end)
}
