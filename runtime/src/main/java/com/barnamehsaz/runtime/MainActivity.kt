package com.barnamehsaz.runtime

import android.app.Activity
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

class MainActivity : Activity() {

    private var project: RuntimeProject? = null
    private lateinit var actionExecutor: RuntimeActionExecutor
    private val pageBackStack = ArrayDeque<Long>()
    private var currentPage: RuntimePage? = null

    private lateinit var titleTextView: TextView
    private lateinit var backButton: Button
    private lateinit var profileImageView: ImageView
    private lateinit var contentContainer: LinearLayout
    private var profileBitmap: Bitmap? = null
    private var splashView: RuntimeSplashView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        val loaded = try {
            val json = assets.open(PROJECT_ASSET_PATH).bufferedReader(Charsets.UTF_8).use {
                it.readText()
            }
            RuntimeProjectParser.parse(json)
        } catch (_: Throwable) {
            null
        }
        project = loaded

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setBackgroundColor(Color.parseColor("#F4F6F9"))
        }

        // Top app bar
        val headerBg = parseColor(loaded?.adaptiveBgHex ?: "#0F4C81", Color.parseColor("#0F4C81"))
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(headerBg)
            setPadding(dp(12), dp(10), dp(16), dp(10))
            minimumHeight = dp(56)
        }

        backButton = Button(this).apply {
            text = "بازگشت"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            background = roundRect(Color.argb(60, 255, 255, 255), dp(12))
            minimumHeight = dp(48)
            minWidth = dp(48)
            visibility = View.GONE
            setOnClickListener { navigateBack() }
        }
        topBar.addView(
            backButton,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(48)
            ).apply {
                marginEnd = dp(8)
            }
        )

        profileImageView = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            visibility = View.GONE
            contentDescription = "تصویر پروفایل برنامه"
        }
        loaded?.profileImageAssetPath?.let { assetPath ->
            runCatching {
                assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
            }.getOrNull()?.let { decoded ->
                val circular = RuntimeIconRenderer.createCircularBitmap(decoded, dp(36))
                decoded.recycle()
                profileBitmap = circular
                profileImageView.setImageBitmap(circular)
                profileImageView.visibility = View.VISIBLE
            }
        }
        topBar.addView(
            profileImageView,
            LinearLayout.LayoutParams(dp(36), dp(36)).apply {
                marginEnd = dp(10)
            }
        )

        titleTextView = TextView(this).apply {
            text = loaded?.appName ?: "برنامه"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 19f)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
        }
        topBar.addView(
            titleTextView,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        root.addView(
            topBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val scrollView = ScrollView(this).apply {
            isFillViewport = true
        }
        contentContainer = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(16), dp(16), dp(28))
        }
        scrollView.addView(
            contentContainer,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        root.addView(
            scrollView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1f
            )
        )

        val hostFrame = FrameLayout(this).apply {
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        hostFrame.addView(
            root,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        setContentView(hostFrame)

        val splashCfg = loaded?.splash
        if (splashCfg != null && splashCfg.enabled && savedInstanceState == null) {
            val sv = RuntimeSplashView(
                context = this,
                config = splashCfg,
                appName = loaded.appName,
                onDismissed = {
                    splashView?.let { active ->
                        hostFrame.removeView(active)
                    }
                    splashView = null
                }
            )
            splashView = sv
            hostFrame.addView(
                sv,
                FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
                )
            )
            sv.startAnimation()
        }

        if (loaded == null) {
            renderErrorState("اطلاعات برنامه یافت نشد یا فایل پروژه آسیب دیده است.")
            return
        }

        actionExecutor = RuntimeActionExecutor(
            activity = this,
            project = loaded,
            onNavigateToPage = { nextPage -> navigateToPage(nextPage) }
        )

        val initialPage = loaded.findHomePage()
        if (initialPage == null) {
            renderErrorState("هیچ صفحه‌ای برای نمایش تعریف نشده است.")
        } else {
            val savedPageId = savedInstanceState?.getLong(KEY_CURRENT_PAGE_ID, -1L) ?: -1L
            val restored = loaded.findPageById(savedPageId) ?: initialPage
            renderPage(restored)
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        currentPage?.id?.let { outState.putLong(KEY_CURRENT_PAGE_ID, it) }
    }

    @Deprecated("Platform back navigation for standalone minSdk 26 runtime")
    override fun onBackPressed() {
        if (!navigateBack()) {
            super.onBackPressed()
        }
    }

    override fun onPause() {
        super.onPause()
        if (::actionExecutor.isInitialized) {
            actionExecutor.releaseActiveMedia()
        }
    }

    override fun onDestroy() {
        if (::actionExecutor.isInitialized) {
            actionExecutor.releaseActiveMedia()
        }
        splashView?.release()
        splashView = null
        profileBitmap?.recycle()
        profileBitmap = null
        super.onDestroy()
    }

    private fun navigateToPage(nextPage: RuntimePage) {
        val current = currentPage
        if (current != null && current.id != nextPage.id) {
            pageBackStack.addLast(current.id)
        }
        renderPage(nextPage)
    }

    private fun navigateBack(): Boolean {
        val proj = project ?: return false
        while (pageBackStack.isNotEmpty()) {
            val prevId = pageBackStack.removeLast()
            val prev = proj.findPageById(prevId)
            if (prev != null) {
                renderPage(prev)
                return true
            }
        }
        return false
    }

    private fun renderPage(page: RuntimePage) {
        currentPage = page
        val proj = project
        titleTextView.text = page.title.ifBlank { proj?.appName ?: page.name }
        backButton.visibility = if (pageBackStack.isNotEmpty()) View.VISIBLE else View.GONE
        profileImageView.visibility =
            if (pageBackStack.isEmpty() && profileBitmap != null) View.VISIBLE else View.GONE
        contentContainer.removeAllViews()

        // Lists are hidden by default on Home and ordinary pages; they open only via OPEN_LIST action.
        val buttons = page.buttons.sortedBy { it.displayOrder }
        if (buttons.isEmpty()) {
            val empty = TextView(this).apply {
                text = "این صفحه هنوز دکمه‌ای ندارد."
                setTextColor(Color.parseColor("#64748B"))
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
                gravity = Gravity.CENTER
                setPadding(dp(24), dp(48), dp(24), dp(48))
            }
            contentContainer.addView(empty)
            return
        }

        for (btn in buttons) {
            contentContainer.addView(buildButtonView(btn))
        }
    }

    private fun buildButtonView(btn: RuntimeButton): View {
        val effectiveTextHex = if (btn.isPremium && !btn.lockedTextColorHex.isNullOrBlank()) {
            btn.lockedTextColorHex
        } else {
            btn.textColorHex
        }
        val txtColor = parseColor(effectiveTextHex, Color.WHITE)
        val defaultBgColor = parseColor(btn.backgroundColorHex, Color.parseColor("#0F4C81"))
        val effectiveGradient = if (btn.isPremium && !btn.lockedBgColorHex.isNullOrBlank()) {
            RuntimeGradientStyle(listOf(btn.lockedBgColorHex), "ltr")
        } else {
            btn.gradient
        }
        val radiusPx = dp(btn.cornerRadiusDp.coerceIn(0, 40))

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            background = if (btn.isEnabled) {
                RuntimeIconRenderer.createBackgroundDrawable(effectiveGradient, defaultBgColor, radiusPx)
            } else {
                roundRect(Color.parseColor("#B0BEC5"), radiusPx)
            }
            isEnabled = btn.isEnabled
            isClickable = btn.isEnabled
            isFocusable = btn.isEnabled
            alpha = if (btn.isEnabled) 1f else 0.6f
            setPadding(dp(18), dp(8), dp(18), dp(8))
            setOnClickListener {
                if (btn.isPremium) {
                    actionExecutor.showPremiumLockedDialog(btn.lockedMessage)
                } else {
                    actionExecutor.execute(btn.action)
                }
            }
        }

        val iconSizePx = dp((btn.textSizeSp + 4).coerceIn(16, 26))
        if (btn.isPremium) {
            val lockDrawable = RuntimeIconRenderer.renderTintedIcon(
                resources = resources,
                pathData = RuntimeIconRenderer.LOCK_ICON_PATH,
                sizePx = iconSizePx,
                tintColor = txtColor
            )
            if (lockDrawable != null) {
                container.addView(
                    ImageView(this).apply {
                        setImageDrawable(lockDrawable)
                        contentDescription = "عنصر ویژه قفل‌شده"
                    },
                    LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                        marginEnd = dp(8)
                    }
                )
            }
        } else if (!btn.iconPathData.isNullOrBlank()) {
            val iconTint = if (!btn.iconColorHex.isNullOrBlank()) {
                parseColor(btn.iconColorHex, txtColor)
            } else {
                txtColor
            }
            val iconDrawable = RuntimeIconRenderer.renderTintedIcon(
                resources = resources,
                pathData = btn.iconPathData,
                sizePx = iconSizePx,
                tintColor = iconTint
            )
            if (iconDrawable != null) {
                container.addView(
                    ImageView(this).apply {
                        setImageDrawable(iconDrawable)
                        contentDescription = null
                    },
                    LinearLayout.LayoutParams(iconSizePx, iconSizePx).apply {
                        marginEnd = dp(8)
                    }
                )
            }
        }

        val labelView = TextView(this).apply {
            text = btn.displayText.ifBlank { btn.name }
            setTextColor(txtColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, btn.textSizeSp.coerceIn(11, 30).toFloat())
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            maxLines = 2
        }
        container.addView(
            labelView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val widthPx = when (btn.widthDp) {
            -1 -> ViewGroup.LayoutParams.MATCH_PARENT
            0 -> ViewGroup.LayoutParams.WRAP_CONTENT
            else -> dp(btn.widthDp.coerceIn(80, 360))
        }
        val heightPx = dp(btn.heightDp.coerceIn(48, 120))
        return container.apply {
            layoutParams = LinearLayout.LayoutParams(widthPx, heightPx).apply {
                gravity = Gravity.CENTER_HORIZONTAL
                bottomMargin = dp(12)
            }
        }
    }

    private fun renderErrorState(message: String) {
        contentContainer.removeAllViews()
        val tv = TextView(this).apply {
            text = message
            setTextColor(Color.parseColor("#B91C1C"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 15f)
            gravity = Gravity.CENTER
            setPadding(dp(24), dp(64), dp(24), dp(64))
        }
        contentContainer.addView(tv)
    }

    private fun parseColor(hex: String, fallback: Int): Int = try {
        Color.parseColor(hex)
    } catch (_: Throwable) {
        fallback
    }

    private fun roundRect(color: Int, radiusPx: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = radiusPx.toFloat()
        }

    private fun dp(value: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        value.toFloat(),
        resources.displayMetrics
    ).toInt()

    companion object {
        const val PROJECT_ASSET_PATH = "barnamehsaz_project.json"
        private const val KEY_CURRENT_PAGE_ID = "current_page_id"
    }
}
