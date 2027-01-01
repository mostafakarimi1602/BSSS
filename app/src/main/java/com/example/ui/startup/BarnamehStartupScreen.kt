package com.example.ui.startup

import android.animation.ValueAnimator
import android.content.Context
import android.provider.Settings
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.scale
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.models.AppThemeMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private data class StartupParticle(
    val xFraction: Float,
    val yFraction: Float,
    val radiusDp: Float,
    val phase: Float,
    val speed: Float,
    val color: Color
)

@Composable
fun BarnamehStartupScreen(
    themeMode: AppThemeMode,
    illustration: StartupIllustration?,
    onFinished: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val animationsEnabled = remember(context) { areSystemAnimationsEnabled(context) }
    val useDarkPalette = when (themeMode) {
        AppThemeMode.DARK -> true
        AppThemeMode.LIGHT -> false
        AppThemeMode.SYSTEM -> isSystemInDarkTheme()
    }

    var exiting by remember { mutableStateOf(false) }

    val logoScale = remember { Animatable(if (animationsEnabled) 0.72f else 1f) }
    val logoAlpha = remember { Animatable(if (animationsEnabled) 0f else 1f) }
    val contentAlpha = remember { Animatable(if (animationsEnabled) 0f else 1f) }
    val artworkScale = remember { Animatable(if (animationsEnabled) 1.07f else 1f) }
    val progress = remember { Animatable(0f) }

    val infiniteTransition = rememberInfiniteTransition(label = "startup_ambient")
    val ambientPhase by if (animationsEnabled) {
        infiniteTransition.animateFloat(
            initialValue = 0f,
            targetValue = (2f * PI).toFloat(),
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 4800, easing = LinearEasing),
                repeatMode = RepeatMode.Restart
            ),
            label = "startup_phase"
        )
    } else {
        remember { mutableFloatStateOf(0f) }
    }

    val pulseAlpha by if (animationsEnabled) {
        infiniteTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.65f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 1500, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "startup_glow"
        )
    } else {
        remember { mutableFloatStateOf(0.35f) }
    }

    LaunchedEffect(animationsEnabled) {
        if (!animationsEnabled) {
            delay(450L)
            exiting = true
            delay(60L)
            onFinished()
            return@LaunchedEffect
        }

        launch {
            logoAlpha.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
        }
        launch {
            logoScale.animateTo(
                1f,
                spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            )
        }
        launch {
            artworkScale.animateTo(1f, tween(1650, easing = FastOutSlowInEasing))
        }
        launch {
            delay(180L)
            contentAlpha.animateTo(1f, tween(450, easing = FastOutSlowInEasing))
        }
        launch {
            progress.animateTo(1f, tween(1650, easing = FastOutSlowInEasing))
        }

        delay(1750L)
        exiting = true
        delay(280L)
        onFinished()
    }

    val particles = remember(useDarkPalette) {
        val primaryGlow = if (useDarkPalette) Color(0xFF38BDF8) else Color(0xFF2563EB)
        val tealGlow = if (useDarkPalette) Color(0xFF2DD4BF) else Color(0xFF0D9488)
        val goldGlow = Color(0xFFF59E0B)
        listOf(
            StartupParticle(0.14f, 0.18f, 3.0f, 0.2f, 1.0f, primaryGlow),
            StartupParticle(0.84f, 0.14f, 2.5f, 1.4f, 0.8f, goldGlow),
            StartupParticle(0.22f, 0.72f, 3.5f, 2.1f, 1.2f, tealGlow),
            StartupParticle(0.78f, 0.68f, 2.8f, 3.5f, 0.9f, primaryGlow),
            StartupParticle(0.46f, 0.11f, 2.2f, 4.1f, 1.1f, tealGlow),
            StartupParticle(0.89f, 0.42f, 3.2f, 5.0f, 0.7f, primaryGlow),
            StartupParticle(0.10f, 0.48f, 2.4f, 0.9f, 1.3f, goldGlow),
            StartupParticle(0.62f, 0.84f, 2.6f, 2.8f, 1.0f, goldGlow),
            StartupParticle(0.32f, 0.86f, 3.0f, 4.6f, 0.8f, primaryGlow)
        )
    }

    val backgroundBrush = remember(useDarkPalette) {
        if (useDarkPalette) {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFF071326),
                    Color(0xFF0B2540),
                    Color(0xFF071A30)
                )
            )
        } else {
            Brush.verticalGradient(
                colors = listOf(
                    Color(0xFFEFF5FC),
                    Color(0xFFDCEAFE),
                    Color(0xFFF8FAFC)
                )
            )
        }
    }

    val titleColor = if (useDarkPalette) Color(0xFFF8FAFC) else Color(0xFF0B2540)
    val subtitleColor = if (useDarkPalette) Color(0xFFBDD3EB) else Color(0xFF33557A)
    val badgeBg = if (useDarkPalette) Color(0x2B38BDF8) else Color(0x1A0F4C81)
    val badgeText = if (useDarkPalette) Color(0xFFBAE6FD) else Color(0xFF0F4C81)
    val progressTrack = if (useDarkPalette) Color(0x26FFFFFF) else Color(0x1F0F4C81)
    val progressFill = Brush.horizontalGradient(
        colors = listOf(Color(0xFF2563EB), Color(0xFF06B6D4), Color(0xFFF59E0B))
    )

    val skipLabel = stringResource(R.string.startup_skip_cd)

    AnimatedVisibility(
        visible = !exiting,
        exit = fadeOut(tween(if (animationsEnabled) 260 else 0)) +
            scaleOut(tween(if (animationsEnabled) 260 else 0), targetScale = 1.04f),
        modifier = modifier
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(backgroundBrush)
                .semantics {
                    contentDescription = skipLabel
                }
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    role = Role.Button
                ) {
                    exiting = true
                    onFinished()
                }
                .testTag("barnameh_startup_screen"),
            contentAlignment = Alignment.Center
        ) {
            if (illustration != null) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .alpha(if (useDarkPalette) 0.42f else 0.16f)
                        .scale(artworkScale.value)
                ) {
                    Image(
                        painter = painterResource(id = illustration.drawableRes),
                        contentDescription = null,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.verticalGradient(
                                    colors = if (useDarkPalette) {
                                        listOf(
                                            Color(0xAA071326),
                                            Color(0x660B2540),
                                            Color(0xDD071326)
                                        )
                                    } else {
                                        listOf(
                                            Color(0xDDEFF5FC),
                                            Color(0xB3DCEAFE),
                                            Color(0xEEF8FAFC)
                                        )
                                    }
                                )
                            )
                    )
                }
            }

            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width / 2f, size.height * 0.43f)
                val ringBaseRadius = size.minDimension * 0.30f

                drawCircle(
                    brush = Brush.radialGradient(
                        colors = listOf(
                            Color(0xFF2563EB).copy(alpha = (if (useDarkPalette) 0.30f else 0.14f) * pulseAlpha),
                            Color(0xFF06B6D4).copy(alpha = (if (useDarkPalette) 0.12f else 0.06f) * pulseAlpha),
                            Color.Transparent
                        ),
                        center = center,
                        radius = ringBaseRadius * 1.45f
                    ),
                    center = center,
                    radius = ringBaseRadius * 1.45f
                )

                drawCircle(
                    color = (if (useDarkPalette) Color(0xFF38BDF8) else Color(0xFF2563EB)).copy(alpha = 0.18f),
                    radius = ringBaseRadius + sin(ambientPhase) * 6f,
                    center = center,
                    style = Stroke(width = 1.5.dp.toPx())
                )

                particles.forEach { p ->
                    val dx = cos(ambientPhase * p.speed + p.phase) * 10.dp.toPx()
                    val dy = sin(ambientPhase * p.speed + p.phase) * 14.dp.toPx()
                    drawCircle(
                        color = p.color.copy(alpha = if (useDarkPalette) 0.55f else 0.35f),
                        radius = p.radiusDp.dp.toPx(),
                        center = Offset(
                            x = size.width * p.xFraction + dx,
                            y = size.height * p.yFraction + dy
                        )
                    )
                }
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .widthIn(max = 420.dp)
                    .padding(horizontal = 32.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Box(
                    modifier = Modifier
                        .offset {
                            val floatY = if (animationsEnabled) (sin(ambientPhase) * 6f).roundToInt() else 0
                            IntOffset(0, floatY)
                        }
                        .scale(logoScale.value)
                        .alpha(logoAlpha.value),
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(134.dp)
                            .clip(RoundedCornerShape(34.dp))
                            .background(
                                Brush.radialGradient(
                                    colors = listOf(
                                        Color(0xFF22D3EE).copy(alpha = 0.42f * pulseAlpha),
                                        Color(0xFF2563EB).copy(alpha = 0.18f * pulseAlpha),
                                        Color.Transparent
                                    )
                                )
                            )
                    )
                    Surface(
                        shape = RoundedCornerShape(28.dp),
                        border = BorderStroke(
                            width = 1.5.dp,
                            brush = Brush.linearGradient(
                                colors = listOf(
                                    Color(0xFF38BDF8).copy(alpha = 0.65f),
                                    Color(0xFFF59E0B).copy(alpha = 0.50f)
                                )
                            )
                        ),
                        shadowElevation = 18.dp,
                        color = Color(0xFF0B2540),
                        modifier = Modifier.size(108.dp)
                    ) {
                        Image(
                            painter = painterResource(id = R.drawable.ic_barnamehsaz_mark),
                            contentDescription = stringResource(R.string.app_name),
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }

                Spacer(modifier = Modifier.height(28.dp))

                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.alpha(contentAlpha.value)
                ) {
                    Text(
                        text = stringResource(R.string.app_name),
                        style = MaterialTheme.typography.headlineLarge.copy(fontWeight = FontWeight.Bold),
                        color = titleColor,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.startup_tagline),
                        style = MaterialTheme.typography.bodyMedium,
                        color = subtitleColor,
                        textAlign = TextAlign.Center
                    )

                    Spacer(modifier = Modifier.height(6.dp))

                    Surface(
                        shape = CircleShape,
                        color = badgeBg,
                        border = BorderStroke(
                            1.dp,
                            badgeText.copy(alpha = 0.22f)
                        )
                    ) {
                        Text(
                            text = stringResource(R.string.startup_offline_pill),
                            style = MaterialTheme.typography.labelMedium,
                            color = badgeText,
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                        )
                    }
                }

                Spacer(modifier = Modifier.height(42.dp))

                Box(
                    modifier = Modifier
                        .widthIn(max = 180.dp)
                        .fillMaxWidth()
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(progressTrack)
                        .alpha(contentAlpha.value)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(fraction = progress.value.coerceIn(0f, 1f))
                            .height(4.dp)
                            .clip(CircleShape)
                            .background(progressFill)
                    )
                }
            }
        }
    }
}

internal fun areSystemAnimationsEnabled(context: Context): Boolean {
    return try {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        scale > 0f && ValueAnimator.areAnimatorsEnabled()
    } catch (_: Throwable) {
        true
    }
}
