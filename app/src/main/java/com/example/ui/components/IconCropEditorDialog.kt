package com.example.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.image.ImageDecoderCompat
import com.example.image.ImageOperationResult
import com.example.image.LauncherIconGenerator
import com.example.image.ManualImageCropper
import com.example.image.TRANSPARENT_BG_HEX
import com.example.models.IconCropParams
import com.example.models.IconPreviewMask
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max

@Composable
fun IconCropEditorDialog(
    originalImageFile: File,
    initialCropParams: IconCropParams,
    onDismiss: () -> Unit,
    onConfirm: (IconCropParams) -> Unit
) {
    var zoom by remember(initialCropParams) { mutableFloatStateOf(initialCropParams.zoom.coerceIn(1f, 4f)) }
    var offsetXFraction by remember(initialCropParams) {
        mutableFloatStateOf(initialCropParams.offsetXFraction.coerceIn(-1f, 1f))
    }
    var offsetYFraction by remember(initialCropParams) {
        mutableFloatStateOf(initialCropParams.offsetYFraction.coerceIn(-1f, 1f))
    }
    var rotationDegrees by remember(initialCropParams) {
        mutableIntStateOf(((initialCropParams.rotationDegrees % 360) + 360) % 360)
    }
    var autoFit by remember(initialCropParams) {
        mutableStateOf(initialCropParams.autoFit)
    }
    var selectedBgHex by remember(initialCropParams) {
        mutableStateOf(
            if (initialCropParams.preserveTransparency) TRANSPARENT_BG_HEX
            else initialCropParams.backgroundColorHex
        )
    }
    var previewMask by remember { mutableStateOf(IconPreviewMask.SQUIRCLE) }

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

    val loadedBitmap = (decodedState as? ImageOperationResult.Success)?.data
    val currentParams = remember(zoom, offsetXFraction, offsetYFraction, rotationDegrees, autoFit, selectedBgHex) {
        val isTransparent = selectedBgHex.equals(TRANSPARENT_BG_HEX, ignoreCase = true)
        IconCropParams(
            zoom = zoom,
            offsetXFraction = offsetXFraction,
            offsetYFraction = offsetYFraction,
            backgroundColorHex = if (isTransparent) "#0F4C81" else selectedBgHex,
            rotationDegrees = rotationDegrees,
            autoFit = autoFit,
            preserveTransparency = isTransparent
        )
    }

    val livePreviewBitmap = remember(loadedBitmap, currentParams) {
        val src = loadedBitmap ?: return@remember null
        runCatching {
            ManualImageCropper.renderIcon(
                source = src,
                cropParams = currentParams,
                outputSizePx = 384
            )
        }.getOrNull()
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
                .testTag("icon_crop_editor_dialog"),
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 4.dp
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
                    Text(
                        text = stringResource(R.string.icon_editor_title),
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("icon_editor_close_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = stringResource(R.string.action_cancel)
                        )
                    }
                }

                Text(
                    text = stringResource(R.string.icon_editor_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                val previewDesc = stringResource(R.string.cd_icon_crop_preview)
                val gridColor = Color.White.copy(alpha = 0.35f)
                val maskBorderColor = MaterialTheme.colorScheme.primary

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .semantics { contentDescription = previewDesc }
                        .testTag("icon_crop_canvas_container"),
                    contentAlignment = Alignment.Center
                ) {
                    CheckerboardBackground(modifier = Modifier.fillMaxSize())
                    when (val state = decodedState) {
                        null -> CircularProgressIndicator()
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
                            val bmp = state.data
                            val density = LocalDensity.current
                            val containerPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
                            val previewImg = livePreviewBitmap?.asImageBitmap()

                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(bmp, containerPx, rotationDegrees, autoFit) {
                                        detectTransformGestures { _, pan, gestureZoom, _ ->
                                            val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                            val swapped = rotationDegrees == 90 || rotationDegrees == 270
                                            val srcW = (if (swapped) bmp.height else bmp.width).toFloat().coerceAtLeast(1f)
                                            val srcH = (if (swapped) bmp.width else bmp.height).toFloat().coerceAtLeast(1f)
                                            val baseScale = if (autoFit) {
                                                kotlin.math.min(containerPx / srcW, containerPx / srcH)
                                            } else {
                                                max(containerPx / srcW, containerPx / srcH)
                                            }
                                            val oldTotal = baseScale * zoom
                                            val newTotal = baseScale * nextZoom

                                            val oldMaxX = max(0f, (srcW * oldTotal - containerPx) / 2f)
                                            val oldMaxY = max(0f, (srcH * oldTotal - containerPx) / 2f)
                                            val newMaxX = max(0f, (srcW * newTotal - containerPx) / 2f)
                                            val newMaxY = max(0f, (srcH * newTotal - containerPx) / 2f)

                                            val currentPxX = offsetXFraction * oldMaxX + pan.x
                                            val currentPxY = offsetYFraction * oldMaxY + pan.y

                                            offsetXFraction = if (newMaxX > 0f) {
                                                (currentPxX / newMaxX).coerceIn(-1f, 1f)
                                            } else 0f
                                            offsetYFraction = if (newMaxY > 0f) {
                                                (currentPxY / newMaxY).coerceIn(-1f, 1f)
                                            } else 0f
                                            zoom = nextZoom
                                        }
                                    }
                            ) {
                                if (previewImg != null) {
                                    Image(
                                        bitmap = previewImg,
                                        contentDescription = previewDesc,
                                        contentScale = ContentScale.FillBounds,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val target = size.minDimension
                                    val cornerPx = when (previewMask) {
                                        IconPreviewMask.SQUARE -> 0f
                                        IconPreviewMask.SQUIRCLE -> target * 0.22f
                                        IconPreviewMask.CIRCLE -> target / 2f
                                    }
                                    val maskPath = Path().apply {
                                        addRoundRect(
                                            RoundRect(
                                                left = 0f,
                                                top = 0f,
                                                right = target,
                                                bottom = target,
                                                radiusX = cornerPx,
                                                radiusY = cornerPx
                                            )
                                        )
                                    }
                                    val overlayPath = Path().apply {
                                        addRect(Rect(0f, 0f, target, target))
                                        addPath(maskPath)
                                        fillType = PathFillType.EvenOdd
                                    }
                                    drawPath(path = overlayPath, color = Color.Black.copy(alpha = 0.56f))
                                    clipPath(maskPath) {
                                        val third = target / 3f
                                        drawLine(gridColor, Offset(third, 0f), Offset(third, target), 1.5f)
                                        drawLine(gridColor, Offset(third * 2, 0f), Offset(third * 2, target), 1.5f)
                                        drawLine(gridColor, Offset(0f, third), Offset(target, third), 1.5f)
                                        drawLine(gridColor, Offset(0f, third * 2), Offset(target, third * 2), 1.5f)
                                    }
                                    drawPath(
                                        path = maskPath,
                                        color = maskBorderColor,
                                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
                                    )
                                }
                            }
                        }
                    }
                }

                // Controls: Auto-fit / Fill, Rotate 90°, Reset
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = autoFit,
                        onClick = { autoFit = !autoFit },
                        label = {
                            Text(
                                text = stringResource(
                                    if (autoFit) R.string.image_editor_autofit
                                    else R.string.image_editor_fill
                                ),
                                maxLines = 1
                            )
                        },
                        leadingIcon = {
                            Icon(Icons.Rounded.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp))
                        },
                        modifier = Modifier.testTag("icon_editor_autofit_chip")
                    )
                    OutlinedButton(
                        onClick = { rotationDegrees = (rotationDegrees + 90) % 360 },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("icon_editor_rotate_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = stringResource(R.string.image_editor_rotate_90),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.image_editor_rotate_90), maxLines = 1)
                    }
                    TextButton(
                        onClick = {
                            zoom = 1f
                            offsetXFraction = 0f
                            offsetYFraction = 0f
                            rotationDegrees = 0
                            autoFit = false
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("icon_editor_reset_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.icon_editor_reset),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                // Zoom Slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ZoomIn,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp)
                            )
                            Text(
                                text = stringResource(R.string.icon_editor_zoom_label),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                        Text(
                            text = "${"%.1f".format(zoom)}x",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Slider(
                        value = zoom,
                        onValueChange = { zoom = it.coerceIn(1f, 4f) },
                        valueRange = 1f..4f,
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("icon_editor_zoom_slider")
                    )
                }

                // Preview mask selector
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = stringResource(R.string.icon_editor_mask_label),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        FilterChip(
                            selected = previewMask == IconPreviewMask.SQUARE,
                            onClick = { previewMask = IconPreviewMask.SQUARE },
                            label = { Text(stringResource(R.string.icon_mask_square)) },
                            modifier = Modifier.testTag("mask_chip_square")
                        )
                        FilterChip(
                            selected = previewMask == IconPreviewMask.SQUIRCLE,
                            onClick = { previewMask = IconPreviewMask.SQUIRCLE },
                            label = { Text(stringResource(R.string.icon_mask_squircle)) },
                            modifier = Modifier.testTag("mask_chip_squircle")
                        )
                        FilterChip(
                            selected = previewMask == IconPreviewMask.CIRCLE,
                            onClick = { previewMask = IconPreviewMask.CIRCLE },
                            label = { Text(stringResource(R.string.icon_mask_circle)) },
                            modifier = Modifier.testTag("mask_chip_circle")
                        )
                    }
                }

                // Adaptive background color chips (including transparent)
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
                                testTag = "adaptive_bg_${hex.removePrefix("#").lowercase()}"
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        onClick = onDismiss,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("icon_editor_cancel_button"),
                        shape = RoundedCornerShape(14.dp),
                        color = MaterialTheme.colorScheme.surfaceContainer,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = stringResource(R.string.action_cancel),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }

                    Button(
                        onClick = { onConfirm(currentParams) },
                        enabled = loadedBitmap != null,
                        modifier = Modifier
                            .weight(1.4f)
                            .heightIn(min = 48.dp)
                            .testTag("icon_editor_confirm_button"),
                        shape = RoundedCornerShape(14.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.icon_editor_confirm),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }
                }
            }
        }
    }
}
