package com.example.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.models.BackgroundGradientStyle
import com.example.models.ColorHexUtils
import com.example.models.GradientDirection
import com.example.models.SplashAnimationPreset
import com.example.models.SplashBackgroundType
import com.example.models.SplashImageScale
import com.example.models.SplashLogoSource
import com.example.models.SplashScreenConfig
import com.example.models.SplashTextAlign
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

@Composable
fun SplashPreviewPhoneFrame(
    config: SplashScreenConfig,
    appName: String,
    appIconFile: File?,
    bgImageFile: File?,
    customLogoFile: File?,
    replayToken: Int,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(30.dp),
        color = Color(0xFF0F172A),
        border = BorderStroke(3.dp, Color(0xFF334155)),
        shadowElevation = 8.dp,
        modifier = modifier
            .width(210.dp)
            .height(380.dp)
            .testTag("splash_preview_phone")
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(5.dp)
                .clip(RoundedCornerShape(25.dp))
        ) {
            SplashPreviewCanvas(
                config = config,
                appName = appName,
                appIconFile = appIconFile,
                bgImageFile = bgImageFile,
                customLogoFile = customLogoFile,
                replayToken = replayToken,
                scaleFactor = 0.62f,
                modifier = Modifier.fillMaxSize()
            )
            // Subtle speaker notch bar
            Box(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .padding(top = 8.dp)
                    .width(56.dp)
                    .height(5.dp)
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.42f))
            )
        }
    }
}

@Composable
fun SplashPreviewCanvas(
    config: SplashScreenConfig,
    appName: String,
    appIconFile: File?,
    bgImageFile: File?,
    customLogoFile: File?,
    replayToken: Int,
    scaleFactor: Float = 1f,
    modifier: Modifier = Modifier
) {
    val norm = remember(config) { config.normalized() }
    val animProgress = remember { Animatable(0f) }

    LaunchedEffect(replayToken, norm.animationPreset, norm.durationMs) {
        animProgress.snapTo(0f)
        animProgress.animateTo(
            targetValue = 1f,
            animationSpec = tween(
                durationMillis = norm.durationMs.coerceIn(600, 6000),
                easing = if (norm.animationPreset == SplashAnimationPreset.TYPEWRITER) {
                    LinearEasing
                } else {
                    FastOutSlowInEasing
                }
            )
        )
    }

    val p = animProgress.value
    val enterP = (p / 0.55f).coerceIn(0f, 1f)
    val smoothEnter = FastOutSlowInEasing.transform(enterP)

    val textColor = Color(ColorHexUtils.parseColorIntSafe(norm.textColorHex, 0xFFFFFFFF.toInt()))
    val solidBgColor = Color(ColorHexUtils.parseColorIntSafe(norm.bgColorHex, 0xFF0B2540.toInt()))

    val logoScale = when (norm.animationPreset) {
        SplashAnimationPreset.ZOOM_IN -> 0.45f + 0.55f * smoothEnter
        SplashAnimationPreset.ZOOM_OUT -> 1.45f - 0.45f * smoothEnter
        SplashAnimationPreset.PULSE -> 1f + 0.08f * sin(p * 4f * PI).toFloat()
        SplashAnimationPreset.GLOW -> 0.85f + 0.15f * smoothEnter
        else -> 0.92f + 0.08f * smoothEnter
    }
    val logoAlpha = when (norm.animationPreset) {
        SplashAnimationPreset.FADE_IN_OUT -> {
            when {
                p < 0.25f -> (p / 0.25f).coerceIn(0f, 1f)
                p > 0.88f -> ((1f - p) / 0.12f).coerceIn(0.35f, 1f)
                else -> 1f
            }
        }
        SplashAnimationPreset.ZOOM_OUT -> (p / 0.3f).coerceIn(0f, 1f)
        else -> (p / 0.32f).coerceIn(0f, 1f)
    }
    val logoRotation = if (norm.animationPreset == SplashAnimationPreset.ROTATE) {
        -180f * (1f - smoothEnter)
    } else {
        0f
    }
    val logoSlideY = when (norm.animationPreset) {
        SplashAnimationPreset.SLIDE_IN -> (1f - smoothEnter) * 90f * scaleFactor
        SplashAnimationPreset.FLOATING -> sin(p * 3f * PI).toFloat() * 14f * scaleFactor
        else -> 0f
    }

    val rawTitle = norm.title.ifBlank { appName }
    val shownTitle = if (norm.animationPreset == SplashAnimationPreset.TYPEWRITER) {
        val count = (rawTitle.length * (p / 0.65f).coerceIn(0f, 1f)).roundToInt()
        rawTitle.take(count.coerceAtLeast(if (rawTitle.isNotEmpty() && p > 0.02f) 1 else 0))
    } else {
        rawTitle
    }
    val textAlpha = when (norm.animationPreset) {
        SplashAnimationPreset.TYPEWRITER -> 1f
        SplashAnimationPreset.FADE_IN_OUT -> logoAlpha
        else -> ((p - 0.14f) / 0.38f).coerceIn(0f, 1f)
    }

    val particles = remember {
        listOf(
            Triple(0.18f, 0.22f, 0.1f),
            Triple(0.82f, 0.19f, 1.2f),
            Triple(0.14f, 0.68f, 2.3f),
            Triple(0.86f, 0.64f, 3.1f),
            Triple(0.50f, 0.14f, 4.0f),
            Triple(0.28f, 0.84f, 5.1f),
            Triple(0.73f, 0.81f, 2.8f),
            Triple(0.64f, 0.36f, 1.7f)
        )
    }

    val contentScale = when (norm.bgImageScale) {
        SplashImageScale.CROP -> ContentScale.Crop
        SplashImageScale.FIT -> ContentScale.Fit
        SplashImageScale.FILL -> ContentScale.FillBounds
    }

    val horizontalAlign = when (norm.textAlign) {
        SplashTextAlign.CENTER -> Alignment.CenterHorizontally
        SplashTextAlign.START -> Alignment.Start
        SplashTextAlign.END -> Alignment.End
    }
    val textAlign = when (norm.textAlign) {
        SplashTextAlign.CENTER -> TextAlign.Center
        SplashTextAlign.START -> TextAlign.Start
        SplashTextAlign.END -> TextAlign.End
    }

    val density = LocalDensity.current

    BoxWithConstraints(
        modifier = modifier
            .background(solidBgColor),
        contentAlignment = Alignment.Center
    ) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }

        // Background layer
        when (norm.backgroundType) {
            SplashBackgroundType.SOLID -> Unit
            SplashBackgroundType.GRADIENT -> {
                val brush = remember(norm.bgGradient) { buildSplashGradientBrush(norm.bgGradient) }
                Box(modifier = Modifier.fillMaxSize().background(brush))
            }
            SplashBackgroundType.IMAGE -> {
                if (bgImageFile != null && bgImageFile.exists()) {
                    AsyncImage(
                        model = "${bgImageFile.absolutePath}?v=${bgImageFile.lastModified()}",
                        contentDescription = null,
                        contentScale = contentScale,
                        modifier = Modifier
                            .fillMaxSize()
                            .offset {
                                IntOffset(
                                    x = (norm.bgOffsetX * widthPx * 0.25f).roundToInt(),
                                    y = (norm.bgOffsetY * heightPx * 0.25f).roundToInt()
                                )
                            }
                    )
                    // Subtle scrim for text contrast on bright images
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.16f))
                    )
                } else {
                    val fallbackBrush = remember(norm.bgGradient) { buildSplashGradientBrush(norm.bgGradient) }
                    Box(modifier = Modifier.fillMaxSize().background(fallbackBrush))
                }
            }
        }

        // Glow / Particle ambient canvas
        if (norm.animationPreset == SplashAnimationPreset.GLOW ||
            norm.animationPreset == SplashAnimationPreset.PARTICLES
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(
                    x = size.width / 2f + norm.logoOffsetX * size.width,
                    y = size.height / 2f + norm.logoOffsetY * size.height
                )
                if (norm.animationPreset == SplashAnimationPreset.GLOW) {
                    val pulse = 0.55f + 0.45f * sin(p * 3f * PI).toFloat()
                    val radius = size.minDimension * (0.34f + 0.08f * pulse)
                    drawCircle(
                        brush = Brush.radialGradient(
                            colors = listOf(
                                Color.White.copy(alpha = 0.34f * pulse),
                                Color(0xFF38BDF8).copy(alpha = 0.18f * pulse),
                                Color.Transparent
                            ),
                            center = center,
                            radius = radius
                        ),
                        center = center,
                        radius = radius
                    )
                } else {
                    particles.forEach { (xf, yf, phase) ->
                        val dx = cos(p * 2f * PI + phase).toFloat() * 14f * scaleFactor
                        val dy = sin(p * 2f * PI + phase).toFloat() * 18f * scaleFactor
                        drawCircle(
                            color = textColor.copy(alpha = 0.45f * smoothEnter),
                            radius = (3.5f * scaleFactor).dp.toPx(),
                            center = Offset(size.width * xf + dx, size.height * yf + dy)
                        )
                    }
                }
            }
        }

        // Foreground logo + text
        val effectiveLogoFile = when (norm.logoSource) {
            SplashLogoSource.APP_ICON -> appIconFile
            SplashLogoSource.CUSTOM_IMAGE -> customLogoFile ?: appIconFile
            SplashLogoSource.NONE -> null
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = (22 * scaleFactor).dp)
                .offset {
                    IntOffset(
                        x = (norm.logoOffsetX * widthPx).roundToInt(),
                        y = (norm.logoOffsetY * heightPx).roundToInt()
                    )
                },
            horizontalAlignment = horizontalAlign,
            verticalArrangement = Arrangement.Center
        ) {
            if (norm.logoSource != SplashLogoSource.NONE) {
                Box(
                    modifier = Modifier
                        .size((norm.logoSizeDp * scaleFactor).dp)
                        .offset { IntOffset(0, logoSlideY.roundToInt()) }
                        .scale(logoScale)
                        .rotate(logoRotation)
                        .alpha(logoAlpha),
                    contentAlignment = Alignment.Center
                ) {
                    if (effectiveLogoFile != null && effectiveLogoFile.exists()) {
                        AsyncImage(
                            model = "${effectiveLogoFile.absolutePath}?v=${effectiveLogoFile.lastModified()}",
                            contentDescription = null,
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .clip(RoundedCornerShape((18 * scaleFactor).dp))
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape((20 * scaleFactor).dp),
                            color = Color.White.copy(alpha = 0.18f),
                            modifier = Modifier.fillMaxSize()
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Rounded.Apps,
                                    contentDescription = null,
                                    tint = textColor,
                                    modifier = Modifier.size((norm.logoSizeDp * 0.55f * scaleFactor).dp)
                                )
                            }
                        }
                    }
                }
                Spacer(modifier = Modifier.height((16 * scaleFactor).dp))
            }

            if (norm.showTitle && rawTitle.isNotBlank()) {
                Text(
                    text = shownTitle,
                    color = textColor,
                    fontSize = (norm.titleSizeSp * scaleFactor).coerceAtLeast(11f).sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = textAlign,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(textAlpha)
                )
            }

            if (norm.showSubtitle && norm.subtitle.isNotBlank()) {
                Spacer(modifier = Modifier.height((6 * scaleFactor).dp))
                Text(
                    text = norm.subtitle,
                    color = textColor.copy(alpha = 0.84f),
                    fontSize = (norm.subtitleSizeSp * scaleFactor).coerceAtLeast(9f).sp,
                    textAlign = textAlign,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .fillMaxWidth()
                        .alpha(textAlpha)
                )
            }
        }
    }
}

private fun buildSplashGradientBrush(style: BackgroundGradientStyle): Brush {
    val safe = style.normalized("#0B2540")
    val colors = if (safe.colors.size >= 2) {
        safe.colors.map { Color(ColorHexUtils.parseColorIntSafe(it, 0xFF0B2540.toInt())) }
    } else {
        val c = Color(ColorHexUtils.parseColorIntSafe(safe.primaryColorHex, 0xFF0B2540.toInt()))
        listOf(c, c)
    }
    return when (safe.direction) {
        GradientDirection.LEFT_TO_RIGHT -> Brush.horizontalGradient(colors)
        GradientDirection.RIGHT_TO_LEFT -> Brush.horizontalGradient(colors.reversed())
        GradientDirection.TOP_TO_BOTTOM -> Brush.verticalGradient(colors)
        GradientDirection.BOTTOM_TO_TOP -> Brush.verticalGradient(colors.reversed())
        GradientDirection.TOP_LEFT_TO_BOTTOM_RIGHT -> Brush.linearGradient(
            colors = colors,
            start = Offset.Zero,
            end = Offset.Infinite
        )
        GradientDirection.BOTTOM_LEFT_TO_TOP_RIGHT -> Brush.linearGradient(
            colors = colors.reversed(),
            start = Offset.Zero,
            end = Offset.Infinite
        )
    }
}
