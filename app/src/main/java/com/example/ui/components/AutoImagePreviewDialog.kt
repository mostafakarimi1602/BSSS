package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.image.AutomaticImageConverter
import com.example.image.ImageDecoderCompat
import com.example.image.ImageOperationResult
import com.example.image.ImageProcessingTarget
import com.example.image.LauncherIconGenerator
import com.example.image.TRANSPARENT_BG_HEX
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun AutoImagePreviewDialog(
    target: ImageProcessingTarget,
    originalImageFile: File,
    initialBackgroundHex: String,
    onSwitchToManual: (String) -> Unit,
    onConfirm: (backgroundHex: String) -> Unit,
    onDismiss: () -> Unit
) {
    var selectedBgHex by remember(originalImageFile, initialBackgroundHex) {
        mutableStateOf(initialBackgroundHex)
    }

    val decodedState by produceState<ImageOperationResult<Bitmap>?>(
        initialValue = null,
        key1 = originalImageFile.absolutePath
    ) {
        value = withContext(Dispatchers.IO) {
            when (val res = ImageDecoderCompat.decodeFile(originalImageFile, maxDimensionPx = 1024, applyExif = true)) {
                is ImageOperationResult.Success -> ImageOperationResult.Success(res.data.bitmap)
                is ImageOperationResult.Failure -> res
            }
        }
    }

    val previewBitmap = remember(decodedState, selectedBgHex) {
        val src = (decodedState as? ImageOperationResult.Success)?.data ?: return@remember null
        runCatching {
            AutomaticImageConverter.convertToSquare(
                source = src,
                outputSizePx = 512,
                backgroundHex = selectedBgHex,
                preserveTransparencyIfAlpha = selectedBgHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)
            )
        }.getOrNull()
    }

    val titleRes = if (target == ImageProcessingTarget.LAUNCHER_ICON) {
        R.string.image_auto_preview_title_icon
    } else {
        R.string.image_auto_preview_title_profile
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 500.dp)
                .testTag("auto_image_preview_dialog"),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 6.dp
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(titleRes),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = stringResource(R.string.image_auto_preview_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("auto_preview_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(20.dp))
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(20.dp)),
                    contentAlignment = Alignment.Center
                ) {
                    CheckerboardBackground(modifier = Modifier.fillMaxSize())
                    when (val state = decodedState) {
                        null -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = stringResource(R.string.image_status_preparing),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        is ImageOperationResult.Failure -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(36.dp)
                            )
                            Text(
                                text = stringResource(state.error.messageRes),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        is ImageOperationResult.Success -> {
                            previewBitmap?.let { bmp ->
                                Image(
                                    bitmap = bmp.asImageBitmap(),
                                    contentDescription = stringResource(titleRes),
                                    contentScale = ContentScale.Fit,
                                    modifier = Modifier.fillMaxSize()
                                )
                            }
                        }
                    }
                }

                if (previewBitmap != null) {
                    val img = remember(previewBitmap) { previewBitmap.asImageBitmap() }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(4.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(4.dp))
                            ) {
                                CheckerboardBackground(Modifier.fillMaxSize())
                                Image(img, stringResource(R.string.icon_mask_square), Modifier.fillMaxSize())
                            }
                            Text(stringResource(R.string.icon_mask_square), style = MaterialTheme.typography.labelSmall)
                        }
                        if (target == ImageProcessingTarget.LAUNCHER_ICON) {
                            Spacer(Modifier.width(20.dp))
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                Box(
                                    modifier = Modifier
                                        .size(56.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(14.dp))
                                ) {
                                    CheckerboardBackground(Modifier.fillMaxSize())
                                    Image(img, stringResource(R.string.icon_mask_squircle), Modifier.fillMaxSize())
                                }
                                Text(stringResource(R.string.icon_mask_squircle), style = MaterialTheme.typography.labelSmall)
                            }
                        }
                        Spacer(Modifier.width(20.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            ) {
                                CheckerboardBackground(Modifier.fillMaxSize())
                                Image(img, stringResource(R.string.icon_mask_circle), Modifier.fillMaxSize())
                            }
                            Text(stringResource(R.string.icon_mask_circle), style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Background swatches including transparent option
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.icon_editor_bg_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LauncherIconGenerator.ADAPTIVE_BACKGROUND_OPTIONS.forEach { hex ->
                            BackgroundSwatchChip(
                                hex = hex,
                                selected = selectedBgHex.equals(hex, ignoreCase = true),
                                onClick = { selectedBgHex = hex },
                                testTag = "auto_bg_${hex.removePrefix("#").lowercase()}"
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = { onSwitchToManual(selectedBgHex) },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("auto_preview_manual_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Crop,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.image_auto_switch_manual))
                    }

                    Button(
                        onClick = { onConfirm(selectedBgHex) },
                        enabled = previewBitmap != null,
                        modifier = Modifier
                            .weight(1.2f)
                            .heightIn(min = 48.dp)
                            .testTag("auto_preview_confirm_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(stringResource(R.string.image_auto_confirm_save))
                    }
                }
            }
        }
    }
}

@Composable
internal fun BackgroundSwatchChip(
    hex: String,
    selected: Boolean,
    onClick: () -> Unit,
    testTag: String
) {
    val isTransparent = hex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)
    val swatchColor = if (isTransparent) {
        Color.Transparent
    } else {
        Color(AutomaticImageConverter.parseColorSafe(hex))
    }
    val checkTint = if (isTransparent || hex.equals("#FFFFFF", ignoreCase = true)) {
        Color(0xFF1A1C1E)
    } else {
        Color.White
    }

    Box(
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .size(38.dp)
            .clip(CircleShape)
            .border(
                width = if (selected) 3.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant
                },
                shape = CircleShape
            )
            .clickable(onClick = onClick)
            .testTag(testTag),
        contentAlignment = Alignment.Center
    ) {
        if (isTransparent) {
            CheckerboardBackground(modifier = Modifier.fillMaxSize())
            if (!selected) {
                Icon(
                    imageVector = Icons.Rounded.LayersClear,
                    contentDescription = stringResource(R.string.image_bg_transparent),
                    tint = Color(0xFF555B62),
                    modifier = Modifier.size(16.dp)
                )
            }
        } else {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(swatchColor)
            )
        }
        if (selected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = if (isTransparent) stringResource(R.string.image_bg_transparent) else hex,
                tint = checkTint,
                modifier = Modifier.size(18.dp)
            )
        }
    }
}

@Composable
internal fun CheckerboardBackground(modifier: Modifier = Modifier) {
    Canvas(modifier = modifier) {
        val tile = 10.dp.toPx()
        val light = Color(0xFFF1F3F5)
        val dark = Color(0xFFDEE2E6)
        var y = 0f
        var row = 0
        while (y < size.height) {
            var x = 0f
            var col = 0
            while (x < size.width) {
                val color = if ((row + col) % 2 == 0) light else dark
                drawRect(color = color, topLeft = Offset(x, y), size = Size(tile, tile))
                x += tile
                col++
            }
            y += tile
            row++
        }
    }
}
