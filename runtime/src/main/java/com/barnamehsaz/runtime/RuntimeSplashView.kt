package com.barnamehsaz.runtime

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Pure Android SDK splash overlay for generated standalone APKs.
 * Zero third-party dependencies, 100% offline, supports all 10 animation presets,
 * reduced-motion accessibility, tap-to-skip, and guaranteed timeout dismissal.
 */
@SuppressLint("ViewConstructor")
class RuntimeSplashView(
    context: Context,
    private val config: RuntimeSplashConfig,
    private val appName: String,
    private val onDismissed: () -> Unit
) : FrameLayout(context) {

    private val handler = Handler(Looper.getMainLooper())
    private var animator: ValueAnimator? = null
    private var dismissed = false
    private val loadedBitmaps = mutableListOf<Bitmap>()

    private var ambientOverlay: AmbientEffectsView? = null
    private var logoView: ImageView? = null
    private var titleView: TextView? = null
    private var subtitleView: TextView? = null
    private var contentGroup: LinearLayout? = null
    private var fullTitleText: String = ""

    private val dismissRunnable = Runnable { finishAndFadeOut() }

    init {
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        isClickable = true
        isFocusable = true
        contentDescription = "صفحه شروع برنامه"

        buildBackgroundLayer()
        buildAmbientLayer()
        buildContentLayer()

        setOnClickListener { finishAndFadeOut() }
    }

    private fun buildBackgroundLayer() {
        val solidColor = parseColor(config.bgColorHex, Color.parseColor("#0B2540"))
        setBackgroundColor(solidColor)

        when (config.backgroundType) {
            "gradient" -> {
                background = buildGradientDrawable(config.bgGradient, solidColor)
            }
            "image" -> {
                val bmp = decodeAssetBitmap(config.bgImageAssetPath)
                if (bmp != null) {
                    loadedBitmaps.add(bmp)
                    val img = ImageView(context).apply {
                        setImageBitmap(bmp)
                        scaleType = when (config.bgImageScale) {
                            "fit" -> ImageView.ScaleType.FIT_CENTER
                            "fill" -> ImageView.ScaleType.FIT_XY
                            else -> ImageView.ScaleType.CENTER_CROP
                        }
                        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO
                    }
                    addView(img, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
                    img.post {
                        img.translationX = config.bgOffsetX * width * 0.25f
                        img.translationY = config.bgOffsetY * height * 0.25f
                    }
                    // Subtle dark scrim for text contrast on light/busy images
                    addView(
                        View(context).apply {
                            setBackgroundColor(Color.argb(42, 0, 0, 0))
                        },
                        LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
                    )
                } else {
                    background = buildGradientDrawable(config.bgGradient, solidColor)
                }
            }
        }
    }

    private fun buildAmbientLayer() {
        if (config.animationPreset == "glow" || config.animationPreset == "particles") {
            val textColor = parseColor(config.textColorHex, Color.WHITE)
            val overlay = AmbientEffectsView(
                context = context,
                mode = config.animationPreset,
                tintColor = textColor,
                logoOffsetX = config.logoOffsetX,
                logoOffsetY = config.logoOffsetY
            )
            ambientOverlay = overlay
            addView(overlay, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        }
    }

    private fun buildContentLayer() {
        val textColor = parseColor(config.textColorHex, Color.WHITE)
        val groupGravity = when (config.textAlign) {
            "start" -> Gravity.START or Gravity.CENTER_VERTICAL
            "end" -> Gravity.END or Gravity.CENTER_VERTICAL
            else -> Gravity.CENTER
        }
        val textGravity = when (config.textAlign) {
            "start" -> Gravity.START
            "end" -> Gravity.END
            else -> Gravity.CENTER_HORIZONTAL
        }

        val group = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            gravity = groupGravity
            setPadding(dp(28), dp(24), dp(28), dp(24))
        }

        if (config.logoSource != "none") {
            val logoBmp = decodeAssetBitmap(config.logoAssetPath)
            val img = ImageView(context).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                adjustViewBounds = true
                contentDescription = appName
                if (logoBmp != null) {
                    loadedBitmaps.add(logoBmp)
                    setImageBitmap(logoBmp)
                } else {
                    val resId = context.applicationInfo.icon
                    if (resId != 0) setImageResource(resId)
                }
            }
            val sizePx = dp(config.logoSizeDp.coerceIn(48, 220))
            logoView = img
            group.addView(
                img,
                LinearLayout.LayoutParams(sizePx, sizePx).apply {
                    bottomMargin = dp(18)
                }
            )
        }

        fullTitleText = config.title.ifBlank { appName }
        if (config.showTitle && fullTitleText.isNotBlank()) {
            val tv = TextView(context).apply {
                text = if (config.animationPreset == "typewriter") "" else fullTitleText
                setTextColor(textColor)
                setTextSize(TypedValue.COMPLEX_UNIT_SP, config.titleSizeSp.toFloat().coerceIn(14f, 42f))
                typeface = Typeface.DEFAULT_BOLD
                gravity = textGravity
            }
            titleView = tv
            group.addView(
                tv,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }

        if (config.showSubtitle && config.subtitle.isNotBlank()) {
            val sub = TextView(context).apply {
                text = config.subtitle
                setTextColor(Color.argb(215, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, config.subtitleSizeSp.toFloat().coerceIn(10f, 24f))
                gravity = textGravity
            }
            subtitleView = sub
            group.addView(
                sub,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = dp(8)
                }
            )
        }

        contentGroup = group
        addView(
            group,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER)
        )

        group.post {
            group.translationX = config.logoOffsetX * width
            group.translationY = config.logoOffsetY * height
        }
    }

    fun startAnimation() {
        val duration = config.durationMs.toLong().coerceIn(600L, 6000L)
        val animationsEnabled = areSystemAnimationsEnabled()

        if (!animationsEnabled) {
            titleView?.text = fullTitleText
            handler.postDelayed(dismissRunnable, minOf(duration, 650L))
            return
        }

        val interp = AccelerateDecelerateInterpolator()
        val anim = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = duration
            addUpdateListener { va ->
                val p = va.animatedValue as Float
                applyAnimationFrame(p, interp)
            }
        }
        animator = anim
        anim.start()
        handler.postDelayed(dismissRunnable, duration + 120L)
    }

    private fun applyAnimationFrame(p: Float, interp: AccelerateDecelerateInterpolator) {
        val enterP = (p / 0.55f).coerceIn(0f, 1f)
        val e = interp.getInterpolation(enterP)
        val preset = config.animationPreset

        logoView?.let { logo ->
            when (preset) {
                "fade_in_out" -> {
                    logo.alpha = when {
                        p < 0.28f -> (p / 0.28f).coerceIn(0f, 1f)
                        p > 0.85f -> ((1f - p) / 0.15f).coerceIn(0f, 1f)
                        else -> 1f
                    }
                    logo.scaleX = 0.94f + 0.06f * e
                    logo.scaleY = 0.94f + 0.06f * e
                }
                "zoom_in" -> {
                    logo.alpha = (p / 0.30f).coerceIn(0f, 1f)
                    val s = 0.45f + 0.55f * e
                    logo.scaleX = s
                    logo.scaleY = s
                }
                "zoom_out" -> {
                    logo.alpha = (p / 0.30f).coerceIn(0f, 1f)
                    val s = 1.45f - 0.45f * e
                    logo.scaleX = s
                    logo.scaleY = s
                }
                "slide_in" -> {
                    logo.alpha = (p / 0.30f).coerceIn(0f, 1f)
                    logo.translationY = (1f - e) * dp(64)
                }
                "rotate" -> {
                    logo.alpha = (p / 0.30f).coerceIn(0f, 1f)
                    logo.rotation = -180f * (1f - e)
                    val s = 0.82f + 0.18f * e
                    logo.scaleX = s
                    logo.scaleY = s
                }
                "pulse" -> {
                    logo.alpha = (p / 0.25f).coerceIn(0f, 1f)
                    val s = 1f + 0.08f * sin(p * 4f * PI).toFloat()
                    logo.scaleX = s
                    logo.scaleY = s
                }
                "floating" -> {
                    logo.alpha = (p / 0.28f).coerceIn(0f, 1f)
                    logo.translationY = sin(p * 3f * PI).toFloat() * dp(12)
                }
                "glow" -> {
                    logo.alpha = (p / 0.30f).coerceIn(0f, 1f)
                    val s = 0.86f + 0.14f * e
                    logo.scaleX = s
                    logo.scaleY = s
                }
                else -> {
                    logo.alpha = (p / 0.32f).coerceIn(0f, 1f)
                }
            }
        }

        titleView?.let { tv ->
            if (preset == "typewriter") {
                val reveal = (p / 0.65f).coerceIn(0f, 1f)
                val count = (fullTitleText.length * reveal).roundToInt()
                    .coerceIn(0, fullTitleText.length)
                tv.text = fullTitleText.take(count)
                tv.alpha = 1f
            } else if (preset == "fade_in_out") {
                tv.alpha = when {
                    p < 0.32f -> (p / 0.32f).coerceIn(0f, 1f)
                    p > 0.85f -> ((1f - p) / 0.15f).coerceIn(0f, 1f)
                    else -> 1f
                }
            } else {
                tv.alpha = ((p - 0.14f) / 0.38f).coerceIn(0f, 1f)
            }
        }

        subtitleView?.alpha = if (preset == "fade_in_out") {
            titleView?.alpha ?: 1f
        } else {
            ((p - 0.24f) / 0.38f).coerceIn(0f, 1f)
        }

        ambientOverlay?.updateProgress(p, e)
    }

    fun finishAndFadeOut() {
        if (dismissed) return
        dismissed = true
        handler.removeCallbacks(dismissRunnable)
        animator?.cancel()
        animator = null

        val fade = if (areSystemAnimationsEnabled()) 240L else 0L
        if (fade == 0L) {
            release()
            onDismissed()
            return
        }
        animate()
            .alpha(0f)
            .setDuration(fade)
            .withEndAction {
                release()
                onDismissed()
            }
            .start()
    }

    fun release() {
        handler.removeCallbacks(dismissRunnable)
        animator?.cancel()
        animator = null
        logoView?.setImageDrawable(null)
        loadedBitmaps.forEach { if (!it.isRecycled) it.recycle() }
        loadedBitmaps.clear()
    }

    override fun onDetachedFromWindow() {
        release()
        super.onDetachedFromWindow()
    }

    private fun decodeAssetBitmap(assetPath: String?): Bitmap? {
        if (assetPath.isNullOrBlank()) return null
        return try {
            context.assets.open(assetPath).use { input ->
                BitmapFactory.decodeStream(input)
            }
        } catch (_: Throwable) {
            null
        }
    }

    private fun buildGradientDrawable(style: RuntimeGradientStyle, fallback: Int): GradientDrawable {
        val colors = style.colors.map { parseColor(it, fallback) }.toIntArray()
        val finalColors = when {
            colors.size >= 2 -> colors
            colors.size == 1 -> intArrayOf(colors[0], colors[0])
            else -> intArrayOf(fallback, fallback)
        }
        val orientation = when (style.direction) {
            "rtl" -> GradientDrawable.Orientation.RIGHT_LEFT
            "ttb" -> GradientDrawable.Orientation.TOP_BOTTOM
            "btt" -> GradientDrawable.Orientation.BOTTOM_TOP
            "tl_br" -> GradientDrawable.Orientation.TL_BR
            "bl_tr" -> GradientDrawable.Orientation.BL_TR
            else -> GradientDrawable.Orientation.LEFT_RIGHT
        }
        return GradientDrawable(orientation, finalColors)
    }

    private fun areSystemAnimationsEnabled(): Boolean = try {
        val scale = Settings.Global.getFloat(
            context.contentResolver,
            Settings.Global.ANIMATOR_DURATION_SCALE,
            1f
        )
        scale > 0f && ValueAnimator.areAnimatorsEnabled()
    } catch (_: Throwable) {
        true
    }

    private fun parseColor(hex: String, fallback: Int): Int = try {
        Color.parseColor(hex)
    } catch (_: Throwable) {
        fallback
    }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    private class AmbientEffectsView(
        context: Context,
        private val mode: String,
        private val tintColor: Int,
        private val logoOffsetX: Float,
        private val logoOffsetY: Float
    ) : View(context) {
        private var progress = 0f
        private var enter = 0f
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val particles = listOf(
            floatArrayOf(0.18f, 0.22f, 0.1f),
            floatArrayOf(0.82f, 0.19f, 1.2f),
            floatArrayOf(0.14f, 0.68f, 2.3f),
            floatArrayOf(0.86f, 0.64f, 3.1f),
            floatArrayOf(0.50f, 0.14f, 4.0f),
            floatArrayOf(0.28f, 0.84f, 5.1f),
            floatArrayOf(0.73f, 0.81f, 2.8f),
            floatArrayOf(0.64f, 0.36f, 1.7f)
        )

        fun updateProgress(p: Float, e: Float) {
            progress = p
            enter = e
            invalidate()
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            if (w <= 0f || h <= 0f) return

            if (mode == "glow") {
                val cx = w / 2f + logoOffsetX * w
                val cy = h / 2f + logoOffsetY * h
                val pulse = 0.55f + 0.45f * sin(progress * 3f * PI).toFloat()
                val radius = minOf(w, h) * (0.34f + 0.08f * pulse)
                paint.shader = RadialGradient(
                    cx,
                    cy,
                    radius,
                    intArrayOf(
                        Color.argb((90 * pulse).toInt(), 255, 255, 255),
                        Color.argb((52 * pulse).toInt(), 56, 189, 248),
                        Color.TRANSPARENT
                    ),
                    null,
                    Shader.TileMode.CLAMP
                )
                canvas.drawCircle(cx, cy, radius, paint)
                paint.shader = null
            } else {
                val density = resources.displayMetrics.density
                paint.color = Color.argb(
                    (130 * enter).toInt(),
                    Color.red(tintColor),
                    Color.green(tintColor),
                    Color.blue(tintColor)
                )
                particles.forEach { p ->
                    val dx = cos(progress * 2f * PI + p[2]).toFloat() * 14f * density
                    val dy = sin(progress * 2f * PI + p[2]).toFloat() * 18f * density
                    canvas.drawCircle(w * p[0] + dx, h * p[1] + dy, 3.5f * density, paint)
                }
            }
        }
    }
}
