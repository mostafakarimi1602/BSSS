package com.barnamehsaz.runtime

import android.app.Activity
import android.app.AlertDialog
import android.app.Dialog
import android.content.Intent
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.drawable.GradientDrawable
import android.media.MediaPlayer
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.Window
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.MediaController
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import android.widget.VideoView
import java.io.File
import java.io.FileOutputStream
import java.net.URI

class RuntimeActionExecutor(
    private val activity: Activity,
    private val project: RuntimeProject,
    private val onNavigateToPage: (RuntimePage) -> Unit
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var activeDialog: Dialog? = null
    private var activeMediaPlayer: MediaPlayer? = null
    private var progressUpdater: Runnable? = null

    fun execute(action: RuntimeAction?) {
        if (action == null) return
        when (action.type) {
            RuntimeAction.SHOW_MESSAGE -> showMessage(action)
            RuntimeAction.SHOW_IMAGE -> showImage(action)
            RuntimeAction.SHOW_VIDEO -> showVideo(action)
            RuntimeAction.PLAY_MUSIC -> playMusic(action)
            RuntimeAction.OPEN_LIST -> openList(action)
            RuntimeAction.OPEN_PAGE -> openPage(action)
            RuntimeAction.OPEN_URL -> openUrl(action)
            RuntimeAction.CONTACT_US -> openContactUs(action)
            else -> showError("عملیات پشتیبانی نمی‌شود.")
        }
    }

    fun showPremiumLockedDialog(lockedMessage: String?) {
        val message = buildString {
            append(
                lockedMessage?.takeIf { it.isNotBlank() }
                    ?: "این عنصر پولی است و کاربران برای استفاده از آن باید خرید درون‌برنامه‌ای انجام دهند."
            )
            append("\n\nشناسه محصول: ")
            append(RUNTIME_PREMIUM_PRODUCT_ID)
            append("\n\nپرداخت درون‌برنامه‌ای مایکت در نسخه بعدی (فاز ۸) فعال خواهد شد. هم‌اکنون این عنصر قفل است.")
        }
        AlertDialog.Builder(activity)
            .setTitle("عنصر ویژه (قفل‌شده)")
            .setMessage(message)
            .setPositiveButton("متوجه شدم", null)
            .show()
    }

    fun releaseActiveMedia() {
        progressUpdater?.let { mainHandler.removeCallbacks(it) }
        progressUpdater = null
        try {
            activeMediaPlayer?.stop()
        } catch (_: Throwable) {
        }
        try {
            activeMediaPlayer?.release()
        } catch (_: Throwable) {
        }
        activeMediaPlayer = null
        try {
            if (activeDialog?.isShowing == true) {
                activeDialog?.dismiss()
            }
        } catch (_: Throwable) {
        }
        activeDialog = null
    }

    private fun showMessage(action: RuntimeAction) {
        val title = action.messageTitle.ifBlank { project.appName }
        val body = action.messageBody
        AlertDialog.Builder(activity)
            .setTitle(title)
            .setMessage(body)
            .setPositiveButton("بستن", null)
            .show()
    }

    private fun showImage(action: RuntimeAction) {
        val assetPath = action.assetPath ?: return showError("تصویر مورد نظر یافت نشد.")
        val bitmap = try {
            activity.assets.open(assetPath).use { BitmapFactory.decodeStream(it) }
        } catch (_: Throwable) {
            null
        } ?: return showError("امکان باز کردن تصویر وجود ندارد.")

        releaseActiveMedia()
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
        }

        val matrix = Matrix()
        var scaleFactor = 1f
        val imageView = ImageView(activity).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setImageBitmap(bitmap)
        }
        val scaleDetector = ScaleGestureDetector(
            activity,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    scaleFactor = (scaleFactor * detector.scaleFactor).coerceIn(1f, 4f)
                    imageView.scaleType = ImageView.ScaleType.MATRIX
                    matrix.reset()
                    val vw = imageView.width.toFloat().coerceAtLeast(1f)
                    val vh = imageView.height.toFloat().coerceAtLeast(1f)
                    val bw = bitmap.width.toFloat().coerceAtLeast(1f)
                    val bh = bitmap.height.toFloat().coerceAtLeast(1f)
                    val base = minOf(vw / bw, vh / bh)
                    val s = base * scaleFactor
                    matrix.postScale(s, s)
                    matrix.postTranslate((vw - bw * s) / 2f, (vh - bh * s) / 2f)
                    imageView.imageMatrix = matrix
                    return true
                }
            }
        )
        imageView.setOnTouchListener { _, event: MotionEvent ->
            scaleDetector.onTouchEvent(event)
            true
        }
        root.addView(
            imageView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        val closeBtn = Button(activity).apply {
            text = "بستن"
            setTextColor(Color.WHITE)
            background = roundRect(Color.argb(170, 15, 76, 129), dp(24))
            setPadding(dp(20), dp(8), dp(20), dp(8))
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(
            closeBtn,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(48),
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(dp(16), dp(20), dp(16), dp(16))
            }
        )

        dialog.setContentView(root)
        dialog.setOnDismissListener {
            bitmap.recycle()
            if (activeDialog === dialog) activeDialog = null
        }
        activeDialog = dialog
        dialog.show()
    }

    private fun showVideo(action: RuntimeAction) {
        val assetPath = action.assetPath ?: return showError("ویدیو مورد نظر یافت نشد.")
        val tempVideo = copyAssetToCache(assetPath, "video")
            ?: return showError("فایل ویدیو در بسته برنامه موجود نیست.")

        releaseActiveMedia()
        val dialog = Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen)
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE)

        val root = FrameLayout(activity).apply {
            setBackgroundColor(Color.BLACK)
        }
        val videoView = VideoView(activity)
        val mediaController = MediaController(activity)
        mediaController.setAnchorView(videoView)
        videoView.setMediaController(mediaController)
        videoView.setVideoURI(Uri.fromFile(tempVideo))
        videoView.setOnPreparedListener { mp ->
            mp.start()
        }
        videoView.setOnErrorListener { _, _, _ ->
            showError("امکان پخش این فایل ویدیویی وجود ندارد.")
            true
        }
        root.addView(
            videoView,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT,
                Gravity.CENTER
            )
        )

        val closeBtn = Button(activity).apply {
            text = "بستن"
            setTextColor(Color.WHITE)
            background = roundRect(Color.argb(180, 15, 76, 129), dp(24))
            setOnClickListener { dialog.dismiss() }
        }
        root.addView(
            closeBtn,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                dp(48),
                Gravity.TOP or Gravity.END
            ).apply {
                setMargins(dp(16), dp(20), dp(16), dp(16))
            }
        )

        dialog.setContentView(root)
        dialog.setOnDismissListener {
            try {
                videoView.stopPlayback()
            } catch (_: Throwable) {
            }
            tempVideo.delete()
            if (activeDialog === dialog) activeDialog = null
        }
        activeDialog = dialog
        dialog.show()
    }

    private fun playMusic(action: RuntimeAction) {
        val assetPath = action.assetPath ?: return showError("فایل صوتی یافت نشد.")
        releaseActiveMedia()

        val player = MediaPlayer()
        val tempAudio = try {
            val afd = activity.assets.openFd(assetPath)
            afd.use {
                player.setDataSource(it.fileDescriptor, it.startOffset, it.length)
            }
            null
        } catch (_: Throwable) {
            val copied = copyAssetToCache(assetPath, "audio")
                ?: run {
                    player.release()
                    return showError("فایل صوتی در بسته برنامه موجود نیست.")
                }
            try {
                player.setDataSource(copied.absolutePath)
            } catch (_: Throwable) {
                copied.delete()
                player.release()
                return showError("امکان پخش فایل صوتی وجود ندارد.")
            }
            copied
        }

        try {
            player.prepare()
        } catch (_: Throwable) {
            tempAudio?.delete()
            player.release()
            return showError("قالب فایل صوتی پشتیبانی نمی‌شود.")
        }

        activeMediaPlayer = player
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(16), dp(20), dp(12))
        }

        val titleView = TextView(activity).apply {
            text = action.displayName.ifBlank { "پخش صدا" }
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 16f)
            setTextColor(Color.parseColor("#141C24"))
            gravity = Gravity.START
        }
        container.addView(titleView)

        val timeView = TextView(activity).apply {
            text = "00:00 / ${formatMs(player.duration)}"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(Color.parseColor("#5A6878"))
            setPadding(0, dp(6), 0, dp(8))
        }
        container.addView(timeView)

        val seekBar = SeekBar(activity).apply {
            max = player.duration.coerceAtLeast(1)
        }
        container.addView(seekBar)

        val controls = LinearLayout(activity).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, 0)
        }

        val playPauseBtn = Button(activity).apply {
            text = "توقف"
            minimumHeight = dp(48)
            setTextColor(Color.WHITE)
            background = roundRect(Color.parseColor("#0F4C81"), dp(12))
        }
        controls.addView(playPauseBtn)
        container.addView(controls)

        var userSeeking = false
        seekBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(sb: SeekBar?, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    timeView.text = "${formatMs(progress)} / ${formatMs(player.duration)}"
                }
            }

            override fun onStartTrackingTouch(sb: SeekBar?) {
                userSeeking = true
            }

            override fun onStopTrackingTouch(sb: SeekBar?) {
                userSeeking = false
                sb?.progress?.let { pos ->
                    try {
                        player.seekTo(pos)
                    } catch (_: Throwable) {
                    }
                }
            }
        })

        playPauseBtn.setOnClickListener {
            if (player.isPlaying) {
                player.pause()
                playPauseBtn.text = "پخش"
            } else {
                player.start()
                playPauseBtn.text = "توقف"
            }
        }

        val dialog = AlertDialog.Builder(activity)
            .setTitle("پخش‌کننده صدا")
            .setView(container)
            .setNegativeButton("بستن", null)
            .create()

        val updater = object : Runnable {
            override fun run() {
                val mp = activeMediaPlayer ?: return
                if (mp === player) {
                    try {
                        if (!userSeeking) {
                            seekBar.progress = mp.currentPosition
                            timeView.text = "${formatMs(mp.currentPosition)} / ${formatMs(mp.duration)}"
                        }
                        if (mp.isPlaying) {
                            mainHandler.postDelayed(this, 300L)
                        }
                    } catch (_: Throwable) {
                    }
                }
            }
        }
        progressUpdater = updater

        player.setOnCompletionListener {
            playPauseBtn.text = "پخش دوباره"
            seekBar.progress = player.duration
            timeView.text = "${formatMs(player.duration)} / ${formatMs(player.duration)}"
        }

        dialog.setOnDismissListener {
            if (progressUpdater === updater) {
                mainHandler.removeCallbacks(updater)
                progressUpdater = null
            }
            if (activeMediaPlayer === player) {
                try {
                    player.stop()
                } catch (_: Throwable) {
                }
                player.release()
                activeMediaPlayer = null
            }
            tempAudio?.delete()
            if (activeDialog === dialog) activeDialog = null
        }

        activeDialog = dialog
        player.start()
        mainHandler.post(updater)
        dialog.show()
    }

    private fun openList(action: RuntimeAction) {
        val list = project.lists[action.targetListId]
            ?: return showError("فهرست مورد نظر یافت نشد.")
        if (list.isPremium) {
            showPremiumLockedDialog(list.lockedMessage)
            return
        }
        val scroll = ScrollView(activity)
        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }
        if (list.items.isEmpty()) {
            val empty = TextView(activity).apply {
                text = "این فهرست خالی است."
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(Color.parseColor("#5A6878"))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(24), dp(12), dp(24))
            }
            container.addView(empty)
        } else {
            val dialogRef = arrayOfNulls<AlertDialog>(1)
            val fallbackBg = parseColor(list.backgroundColorHex, Color.WHITE)
            val textColor = parseColor(list.textColorHex, Color.parseColor("#141C24"))
            for (item in list.items) {
                val card = LinearLayout(activity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(14), dp(12), dp(14), dp(12))
                    background = RuntimeIconRenderer.createBackgroundDrawable(
                        style = list.gradient,
                        fallbackColor = fallbackBg,
                        radiusPx = dp(12)
                    )
                    minimumHeight = dp(48)
                    isClickable = list.isEnabled && item.action != null
                    isFocusable = list.isEnabled && item.action != null
                    alpha = if (list.isEnabled) 1f else 0.6f
                    if (list.isEnabled && item.action != null) {
                        setOnClickListener {
                            dialogRef[0]?.dismiss()
                            execute(item.action)
                        }
                    }
                }
                val itemTitle = TextView(activity).apply {
                    text = item.title
                    setTextColor(textColor)
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, list.textSizeSp.coerceIn(11, 24).toFloat())
                }
                card.addView(itemTitle)
                if (item.subtitle.isNotBlank()) {
                    val sub = TextView(activity).apply {
                        text = item.subtitle
                        setTextColor(Color.argb(185, Color.red(textColor), Color.green(textColor), Color.blue(textColor)))
                        setTextSize(TypedValue.COMPLEX_UNIT_SP, (list.textSizeSp - 2).coerceAtLeast(11).toFloat())
                        setPadding(0, dp(4), 0, 0)
                    }
                    card.addView(sub)
                }
                val lp = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = dp(list.itemSpacingDp.coerceIn(4, 24))
                }
                container.addView(card, lp)
            }
            scroll.addView(container)
            val dlg = AlertDialog.Builder(activity)
                .setTitle(list.title.ifBlank { list.name })
                .setView(scroll)
                .setPositiveButton("بازگشت", null)
                .create()
            dialogRef[0] = dlg
            dlg.show()
            return
        }
        scroll.addView(container)
        AlertDialog.Builder(activity)
            .setTitle(list.title.ifBlank { list.name })
            .setView(scroll)
            .setPositiveButton("بازگشت", null)
            .show()
    }

    private fun openPage(action: RuntimeAction) {
        val target = project.findPageById(action.targetPageId)
            ?: project.findPageByKey(action.targetPageKey)
        if (target == null) {
            showError("صفحه مقصد یافت نشد.")
            return
        }
        onNavigateToPage(target)
    }

    private fun openUrl(action: RuntimeAction) {
        val raw = action.url.trim()
        val valid = try {
            val uri = URI(raw)
            val scheme = uri.scheme?.lowercase()
            (scheme == "http" || scheme == "https") && !uri.host.isNullOrBlank()
        } catch (_: Throwable) {
            false
        }
        if (!valid) {
            showError("نشانی اینترنتی نامعتبر است.")
            return
        }
        try {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(raw))
            activity.startActivity(intent)
        } catch (_: Throwable) {
            showError("مرورگری برای باز کردن نشانی یافت نشد.")
        }
    }

    private fun openContactUs(action: RuntimeAction) {
        val recipient = action.recipientEmail.trim()
        if (!isValidEmail(recipient)) {
            showError("ایمیل گیرنده تنظیم‌شده نامعتبر است.")
            return
        }

        val container = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            setPadding(dp(20), dp(12), dp(20), dp(4))
        }

        if (action.introMessage.isNotBlank()) {
            val introView = TextView(activity).apply {
                text = action.introMessage
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                setTextColor(Color.parseColor("#141C24"))
                setPadding(0, 0, 0, dp(10))
            }
            container.addView(introView)
        }

        val emailInput = EditText(activity).apply {
            hint = "you@example.com"
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            textDirection = View.TEXT_DIRECTION_LTR
            minimumHeight = dp(48)
        }
        container.addView(emailInput)

        val noticeView = TextView(activity).apply {
            text = "با ادامه، برنامه ایمیل گوشی شما باز می‌شود تا پیام را خودتان ارسال کنید. هیچ ایمیلی به‌صورت مخفیانه ارسال نمی‌شود."
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#5A6878"))
            setPadding(0, dp(8), 0, 0)
        }
        container.addView(noticeView)

        val errorView = TextView(activity).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(Color.parseColor("#B91C1C"))
            setPadding(0, dp(6), 0, 0)
            visibility = View.GONE
        }
        container.addView(errorView)

        val dialog = AlertDialog.Builder(activity)
            .setTitle("تماس با ما")
            .setView(container)
            .setPositiveButton("باز کردن برنامه ایمیل", null)
            .setNegativeButton("انصراف", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val userEmail = emailInput.text?.toString()?.trim().orEmpty()
                if (!isValidEmail(userEmail)) {
                    errorView.text = "لطفاً یک نشانی ایمیل معتبر وارد کنید."
                    errorView.visibility = View.VISIBLE
                    return@setOnClickListener
                }
                val body = buildString {
                    if (action.introMessage.isNotBlank()) {
                        append(action.introMessage.trim())
                        append("\n\n")
                    }
                    append("ایمیل فرستنده: ")
                    append(userEmail)
                }
                val intent = Intent(Intent.ACTION_SENDTO).apply {
                    data = Uri.parse("mailto:")
                    putExtra(Intent.EXTRA_EMAIL, arrayOf(recipient))
                    if (action.subject.isNotBlank()) {
                        putExtra(Intent.EXTRA_SUBJECT, action.subject.trim())
                    }
                    putExtra(Intent.EXTRA_TEXT, body)
                }
                try {
                    activity.startActivity(intent)
                    dialog.dismiss()
                } catch (_: Throwable) {
                    errorView.text = "برنامه ایمیلی روی این دستگاه یافت نشد."
                    errorView.visibility = View.VISIBLE
                }
            }
        }
        dialog.show()
    }

    private fun isValidEmail(raw: String): Boolean {
        val trimmed = raw.trim()
        if (trimmed.isEmpty() || trimmed.length > 254 || trimmed.any { it.isWhitespace() }) return false
        return EMAIL_REGEX.matches(trimmed)
    }

    private fun copyAssetToCache(assetPath: String, prefix: String): File? {
        return try {
            val ext = assetPath.substringAfterLast('.', "bin")
                .lowercase()
                .filter { it in 'a'..'z' || it in '0'..'9' }
                .ifBlank { "bin" }
            val out = File(activity.cacheDir, "${prefix}_${System.currentTimeMillis()}.$ext")
            activity.assets.open(assetPath).use { input ->
                FileOutputStream(out).use { output ->
                    input.copyTo(output)
                    output.flush()
                }
            }
            out.takeIf { it.exists() && it.length() > 0L }
        } catch (_: Throwable) {
            null
        }
    }

    private fun showError(message: String) {
        Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
    }

    private fun formatMs(ms: Int): String {
        val totalSec = (ms / 1000).coerceAtLeast(0)
        val min = totalSec / 60
        val sec = totalSec % 60
        return "%02d:%02d".format(min, sec)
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
        activity.resources.displayMetrics
    ).toInt()

    companion object {
        private val EMAIL_REGEX = Regex("^[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
    }
}
