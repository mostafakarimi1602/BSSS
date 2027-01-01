package com.example.ui.components

import android.graphics.Bitmap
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FitScreen
import androidx.compose.material.icons.rounded.RestartAlt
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.R
import com.example.image.ImageDecoderCompat
import com.example.image.ImageOperationResult
import com.example.image.LauncherIconGenerator
import com.example.image.ManualImageCropper
import com.example.models.ProfileImageCropParams
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.max
import kotlin.math.min

@Composable
fun ProfileImageCropDialog(
    originalImageFile: File,
    initialParams: ProfileImageCropParams,
    onDismissCancel: () -> Unit,
    onConfirm: (ProfileImageCropParams) -> Unit
) {
    var params by remember(originalImageFile, initialParams) { mutableStateOf(initialParams) }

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

    val sourceBitmap = (decodedState as? ImageOperationResult.Success)?.data
    val livePreviewBitmap = remember(sourceBitmap, params) {
        val src = sourceBitmap ?: return@remember null
        runCatching {
            ManualImageCropper.renderProfile(
                source = src,
                cropParams = params,
                outputSizePx = 384
            )
        }.getOrNull()
    }

    Dialog(
        onDismissRequest = onDismissCancel,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp)
                .widthIn(max = 500.dp)
                .heightIn(max = 820.dp)
                .testTag("profile_crop_editor_dialog"),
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
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "ویرایش تصویر پروفایل برنامه",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "این تصویر جدا از آیکون لانچر اندروید ذخیره می‌شود.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(
                        onClick = onDismissCancel,
                        modifier = Modifier.testTag("profile_crop_cancel_icon_button")
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "بستن")
                    }
                }

                BoxWithConstraints(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(18.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(18.dp))
                        .testTag("profile_crop_canvas"),
                    contentAlignment = Alignment.Center
                ) {
                    CheckerboardBackground(modifier = Modifier.fillMaxSize())
                    val density = LocalDensity.current
                    val containerPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)

                    when (val state = decodedState) {
                        null -> CircularProgressIndicator()
                        is ImageOperationResult.Failure -> Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Icon(
                                Icons.Rounded.ErrorOutline,
                                contentDescription = stringResource(state.error.messageRes),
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
                            Box(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(bmp, containerPx, params.rotationDegrees, params.autoFit) {
                                        detectTransformGestures { _, pan, gestureZoom, _ ->
                                            val nextZoom = (params.zoom * gestureZoom).coerceIn(1f, 4f)
                                            val normRot = ((params.rotationDegrees % 360) + 360) % 360
                                            val swapped = normRot == 90 || normRot == 270
                                            val srcW = (if (swapped) bmp.height else bmp.width).toFloat().coerceAtLeast(1f)
                                            val srcH = (if (swapped) bmp.width else bmp.height).toFloat().coerceAtLeast(1f)
                                            val baseScale = if (params.autoFit) {
                                                min(containerPx / srcW, containerPx / srcH)
                                            } else {
                                                max(containerPx / srcW, containerPx / srcH)
                                            }
                                            val oldTotal = baseScale * params.zoom
                                            val newTotal = baseScale * nextZoom

                                            val oldMaxX = max(0f, (srcW * oldTotal - containerPx) / 2f)
                                            val oldMaxY = max(0f, (srcH * oldTotal - containerPx) / 2f)
                                            val newMaxX = max(0f, (srcW * newTotal - containerPx) / 2f)
                                            val newMaxY = max(0f, (srcH * newTotal - containerPx) / 2f)

                                            val currentPxX = params.offsetXFraction * oldMaxX + pan.x
                                            val currentPxY = params.offsetYFraction * oldMaxY + pan.y

                                            params = params.copy(
                                                zoom = nextZoom,
                                                offsetXFraction = if (newMaxX > 0f) (currentPxX / newMaxX).coerceIn(-1f, 1f) else 0f,
                                                offsetYFraction = if (newMaxY > 0f) (currentPxY / newMaxY).coerceIn(-1f, 1f) else 0f
                                            )
                                        }
                                    }
                            ) {
                                livePreviewBitmap?.let { preview ->
                                    Image(
                                        bitmap = preview.asImageBitmap(),
                                        contentDescription = "پیش‌نمایش برش تصویر پروفایل",
                                        contentScale = ContentScale.FillBounds,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                }
                                Canvas(modifier = Modifier.fillMaxSize()) {
                                    val guide = Color.White.copy(alpha = 0.35f)
                                    val thirdW = size.width / 3f
                                    val thirdH = size.height / 3f
                                    drawLine(guide, Offset(thirdW, 0f), Offset(thirdW, size.height), 1f)
                                    drawLine(guide, Offset(thirdW * 2f, 0f), Offset(thirdW * 2f, size.height), 1f)
                                    drawLine(guide, Offset(0f, thirdH), Offset(size.width, thirdH), 1f)
                                    drawLine(guide, Offset(0f, thirdH * 2f), Offset(size.width, thirdH * 2f), 1f)
                                }
                            }
                        }
                    }
                }

                // Live square + circular preview strip
                if (livePreviewBitmap != null) {
                    val img = remember(livePreviewBitmap) { livePreviewBitmap.asImageBitmap() }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(12.dp))
                            ) {
                                CheckerboardBackground(Modifier.fillMaxSize())
                                Image(img, "پیش‌نمایش مربعی", Modifier.fillMaxSize())
                            }
                            Text("مربعی", style = MaterialTheme.typography.labelSmall)
                        }
                        Spacer(modifier = Modifier.width(24.dp))
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
                            ) {
                                CheckerboardBackground(Modifier.fillMaxSize())
                                Image(img, "پیش‌نمایش دایره‌ای", Modifier.fillMaxSize())
                            }
                            Text("دایره‌ای", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }

                // Controls: Auto-fit, Rotate 90, Reset
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    FilterChip(
                        selected = params.autoFit,
                        onClick = { params = params.copy(autoFit = !params.autoFit) },
                        label = {
                            Text(
                                text = stringResource(
                                    if (params.autoFit) R.string.image_editor_autofit
                                    else R.string.image_editor_fill
                                ),
                                maxLines = 1
                            )
                        },
                        leadingIcon = { Icon(Icons.Rounded.FitScreen, contentDescription = null, modifier = Modifier.size(18.dp)) },
                        modifier = Modifier.testTag("profile_crop_autofit_chip")
                    )
                    OutlinedButton(
                        onClick = {
                            params = params.copy(rotationDegrees = (params.rotationDegrees + 90) % 360)
                        },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("profile_crop_rotate_button")
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = stringResource(R.string.image_editor_rotate_90),
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text(stringResource(R.string.image_editor_rotate_90), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { params = ProfileImageCropParams() },
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("profile_crop_reset_button")
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "بازنشانی", modifier = Modifier.size(18.dp))
                    }
                }

                // Zoom slider
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text("بزرگ‌نمایی", style = MaterialTheme.typography.labelMedium)
                        Text("${"%.1f".format(params.zoom)}x", style = MaterialTheme.typography.labelMedium)
                    }
                    Slider(
                        value = params.zoom,
                        onValueChange = { params = params.copy(zoom = it) },
                        valueRange = 1f..4f,
                        modifier = Modifier.testTag("profile_crop_zoom_slider")
                    )
                }

                // Accessible pan sliders
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text("جابجایی افقی", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = params.offsetXFraction,
                        onValueChange = { params = params.copy(offsetXFraction = it) },
                        valueRange = -1f..1f,
                        modifier = Modifier.testTag("profile_crop_offset_x_slider")
                    )
                    Text("جابجایی عمودی", style = MaterialTheme.typography.labelSmall)
                    Slider(
                        value = params.offsetYFraction,
                        onValueChange = { params = params.copy(offsetYFraction = it) },
                        valueRange = -1f..1f,
                        modifier = Modifier.testTag("profile_crop_offset_y_slider")
                    )
                }

                // Background swatches (including transparent & neutral white)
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
                            selected = params.backgroundColorHex.equals(hex, ignoreCase = true),
                            onClick = { params = params.copy(backgroundColorHex = hex) },
                            testTag = "profile_bg_${hex.removePrefix("#").lowercase()}"
                        )
                    }
                }

                Spacer(modifier = Modifier.height(4.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    OutlinedButton(
                        onClick = onDismissCancel,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("profile_crop_cancel_button")
                    ) {
                        Text("انصراف")
                    }
                    Button(
                        onClick = { onConfirm(params) },
                        enabled = sourceBitmap != null,
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 48.dp)
                            .testTag("profile_crop_confirm_button")
                    ) {
                        Text("تأیید و ذخیره")
                    }
                }
            }
        }
    }
}
