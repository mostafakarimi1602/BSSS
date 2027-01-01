package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.models.ColorHexUtils
import androidx.compose.runtime.CompositionLocalProvider

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ColorPickerDialog(
    title: String,
    initialHex: String,
    defaultHex: String,
    recentColors: List<String>,
    favoriteColors: List<String>,
    onToggleFavorite: (String) -> Unit,
    onColorSelected: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val safeInitial = remember(initialHex, defaultHex) {
        ColorHexUtils.normalizeHex(initialHex, defaultHex)
    }
    val initialHsv = remember(safeInitial) { ColorHexUtils.hexToHsv(safeInitial) }
    var hue by remember(safeInitial) { mutableFloatStateOf(initialHsv[0]) }
    var saturation by remember(safeInitial) { mutableFloatStateOf(initialHsv[1]) }
    var value by remember(safeInitial) { mutableFloatStateOf(initialHsv[2]) }
    var hexInput by remember(safeInitial) { mutableStateOf(safeInitial) }
    var hexError by remember(safeInitial) { mutableStateOf(false) }

    val currentHex = ColorHexUtils.hsvToHex(hue, saturation, value)
    val (r, g, b) = ColorHexUtils.hexToRgb(currentHex)
    val currentColor = Color(ColorHexUtils.parseColorIntSafe(currentHex, 0xFF0F4C81.toInt()))
    val isFavorite = favoriteColors.any { it.equals(currentHex, ignoreCase = true) }

    fun applyHexFromControls(newHex: String) {
        val norm = ColorHexUtils.normalizeHex(newHex, currentHex)
        val hsv = ColorHexUtils.hexToHsv(norm)
        hue = hsv[0]
        saturation = hsv[1]
        value = hsv[2]
        hexInput = norm
        hexError = false
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth(0.95f)
                .heightIn(max = 760.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("color_picker_close_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "بستن")
                    }
                }

                // Live preview + favorite + reset
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .size(56.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .background(currentColor)
                            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(14.dp))
                            .semantics { contentDescription = "پیش‌نمایش رنگ $currentHex" }
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "رنگ انتخاب‌شده",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                            Text(
                                text = currentHex,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                    IconButton(
                        onClick = { onToggleFavorite(currentHex) },
                        modifier = Modifier.testTag("color_picker_favorite_toggle")
                    ) {
                        Icon(
                            imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
                            contentDescription = if (isFavorite) "حذف از علاقه‌مندی‌ها" else "افزودن به علاقه‌مندی‌ها",
                            tint = if (isFavorite) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = { applyHexFromControls(defaultHex) },
                        modifier = Modifier.testTag("color_picker_reset_button")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "بازنشانی به رنگ پیش‌فرض")
                    }
                }

                // Interactive Saturation-Value spectrum canvas
                val pureHueColor = Color(ColorHexUtils.parseColorIntSafe(ColorHexUtils.hsvToHex(hue, 1f, 1f), 0xFFFF0000.toInt()))
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(170.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .testTag("color_picker_sv_canvas")
                    ) {
                        Canvas(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(170.dp)
                                .pointerInput(hue) {
                                    detectTapGestures { offset ->
                                        val s = (offset.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        val v = (1f - (offset.y / size.height.toFloat())).coerceIn(0f, 1f)
                                        saturation = s
                                        value = v
                                        hexInput = ColorHexUtils.hsvToHex(hue, s, v)
                                        hexError = false
                                    }
                                }
                                .pointerInput(hue) {
                                    detectDragGestures { change, _ ->
                                        change.consume()
                                        val s = (change.position.x / size.width.toFloat()).coerceIn(0f, 1f)
                                        val v = (1f - (change.position.y / size.height.toFloat())).coerceIn(0f, 1f)
                                        saturation = s
                                        value = v
                                        hexInput = ColorHexUtils.hsvToHex(hue, s, v)
                                        hexError = false
                                    }
                                }
                        ) {
                            drawRect(
                                brush = Brush.horizontalGradient(
                                    colors = listOf(Color.White, pureHueColor)
                                )
                            )
                            drawRect(
                                brush = Brush.verticalGradient(
                                    colors = listOf(Color.Transparent, Color.Black)
                                )
                            )
                            val indicator = Offset(saturation * size.width, (1f - value) * size.height)
                            drawCircle(Color.Black, radius = 12f, center = indicator, style = Stroke(width = 4f))
                            drawCircle(Color.White, radius = 10f, center = indicator, style = Stroke(width = 3f))
                        }
                    }

                    // Hue spectrum bar
                    val rainbow = remember {
                        listOf(
                            Color(0xFFFF0000), Color(0xFFFFFF00), Color(0xFF00FF00),
                            Color(0xFF00FFFF), Color(0xFF0000FF), Color(0xFFFF00FF),
                            Color(0xFFFF0000)
                        )
                    }
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(28.dp)
                            .clip(RoundedCornerShape(14.dp))
                            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                            .pointerInput(Unit) {
                                detectTapGestures { offset ->
                                    hue = ((offset.x / size.width.toFloat()) * 360f).coerceIn(0f, 360f)
                                    hexInput = ColorHexUtils.hsvToHex(hue, saturation, value)
                                    hexError = false
                                }
                            }
                            .pointerInput(Unit) {
                                detectDragGestures { change, _ ->
                                    change.consume()
                                    hue = ((change.position.x / size.width.toFloat()) * 360f).coerceIn(0f, 360f)
                                    hexInput = ColorHexUtils.hsvToHex(hue, saturation, value)
                                    hexError = false
                                }
                            }
                            .testTag("color_picker_hue_bar")
                    ) {
                        drawRect(brush = Brush.horizontalGradient(rainbow))
                        val x = (hue / 360f) * size.width
                        drawCircle(Color.White, radius = size.height / 2.2f, center = Offset(x, size.height / 2f), style = Stroke(width = 5f))
                        drawCircle(Color.Black, radius = size.height / 2.2f, center = Offset(x, size.height / 2f), style = Stroke(width = 2f))
                    }
                }

                // RGB sliders
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    RgbSliderRow("قرمز (R)", r) { newR ->
                        applyHexFromControls(ColorHexUtils.rgbToHex(newR, g, b))
                    }
                    RgbSliderRow("سبز (G)", g) { newG ->
                        applyHexFromControls(ColorHexUtils.rgbToHex(r, newG, b))
                    }
                    RgbSliderRow("آبی (B)", b) { newB ->
                        applyHexFromControls(ColorHexUtils.rgbToHex(r, g, newB))
                    }
                }

                // HEX input
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Ltr) {
                    OutlinedTextField(
                        value = hexInput,
                        onValueChange = { raw ->
                            hexInput = raw
                            val norm = ColorHexUtils.normalizeHexOrNull(raw)
                            if (norm != null) {
                                val hsv = ColorHexUtils.hexToHsv(norm)
                                hue = hsv[0]
                                saturation = hsv[1]
                                value = hsv[2]
                                hexError = false
                            } else {
                                hexError = true
                            }
                        },
                        label = { Text("کد رنگ HEX") },
                        singleLine = true,
                        isError = hexError,
                        supportingText = {
                            if (hexError) {
                                Text("کد HEX باید به شکل #RRGGBB باشد.")
                            }
                        },
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("color_picker_hex_input")
                    )
                }

                // Favorite colors
                if (favoriteColors.isNotEmpty()) {
                    Text(
                        text = "رنگ‌های مورد علاقه",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        favoriteColors.forEach { fav ->
                            ColorSwatchDot(fav, fav.equals(currentHex, ignoreCase = true)) {
                                applyHexFromControls(fav)
                            }
                        }
                    }
                }

                // Recent colors
                if (recentColors.isNotEmpty()) {
                    Text(
                        text = "رنگ‌های اخیر",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        recentColors.forEach { rec ->
                            ColorSwatchDot(rec, rec.equals(currentHex, ignoreCase = true)) {
                                applyHexFromControls(rec)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("color_picker_cancel_button")
                    ) {
                        Text("انصراف")
                    }
                    Button(
                        onClick = { onColorSelected(currentHex) },
                        enabled = !hexError,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("color_picker_confirm_button")
                    ) {
                        Text("انتخاب رنگ")
                    }
                }
            }
        }
    }
}

@Composable
private fun RgbSliderRow(label: String, value: Int, onChange: (Int) -> Unit) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(56.dp)
        )
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(it.toInt().coerceIn(0, 255)) },
            valueRange = 0f..255f,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = value.toString(),
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.width(28.dp)
        )
    }
}

@Composable
private fun ColorSwatchDot(hex: String, selected: Boolean, onClick: () -> Unit) {
    val color = Color(ColorHexUtils.parseColorIntSafe(hex, 0xFF0F4C81.toInt()))
    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(34.dp)
            .clip(CircleShape)
            .background(color)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .semantics { contentDescription = "انتخاب رنگ $hex" }
    )
}
