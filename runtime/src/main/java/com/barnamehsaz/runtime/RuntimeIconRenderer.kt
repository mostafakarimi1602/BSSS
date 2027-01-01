package com.barnamehsaz.runtime

import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.GradientDrawable
import android.content.res.Resources

/**
 * Pure-Kotlin lightweight renderer for SVG path icons, linear gradients (1-4 stops, 6 directions),
 * and circular profile avatars inside the standalone :runtime module (no hidden SDK APIs).
 */
object RuntimeIconRenderer {

    // Material lock icon path (24x24 viewport)
    const val LOCK_ICON_PATH =
        "M18,8h-1V6c0-2.76-2.24-5-5-5S7,3.24 7,6v2H6c-1.1,0-2,0.9-2,2v10c0,1.1 0.9,2 2,2h12c1.1,0 2,-0.9 2,-2V10c0,-1.1-0.9,-2-2,-2zM12,17c-1.1,0-2,-0.9-2,-2s0.9,-2 2,-2 2,0.9 2,2-0.9,2-2,2zM15.1,8H8.9V6c0-1.71 1.39-3.1 3.1-3.1 1.71,0 3.1,1.39 3.1,3.1v2z"

    fun renderTintedIcon(
        resources: Resources,
        pathData: String?,
        sizePx: Int,
        tintColor: Int
    ): BitmapDrawable? {
        if (pathData.isNullOrBlank() || sizePx <= 0) return null
        return try {
            val path = parseSvgPath(pathData)
            if (path.isEmpty) return null
            val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            val scale = sizePx / 24f
            canvas.scale(scale, scale)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.FILL
                color = tintColor
            }
            canvas.drawPath(path, paint)
            BitmapDrawable(resources, bitmap)
        } catch (_: Throwable) {
            null
        }
    }

    fun createCircularBitmap(source: Bitmap, sizePx: Int): Bitmap {
        val output = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(output)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val shader = BitmapShader(source, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
        val scale = maxOf(
            sizePx.toFloat() / source.width.coerceAtLeast(1),
            sizePx.toFloat() / source.height.coerceAtLeast(1)
        )
        val dx = (sizePx - source.width * scale) / 2f
        val dy = (sizePx - source.height * scale) / 2f
        val matrix = Matrix().apply {
            setScale(scale, scale)
            postTranslate(dx, dy)
        }
        shader.setLocalMatrix(matrix)
        paint.shader = shader
        val radius = sizePx / 2f
        canvas.drawCircle(radius, radius, radius, paint)
        return output
    }

    fun createBackgroundDrawable(
        style: RuntimeGradientStyle,
        fallbackColor: Int,
        radiusPx: Int
    ): GradientDrawable {
        val parsed = style.colors
            .mapNotNull { hex ->
                try {
                    Color.parseColor(hex)
                } catch (_: Throwable) {
                    null
                }
            }
            .take(4)

        val orientation = when (style.direction) {
            "rtl" -> GradientDrawable.Orientation.RIGHT_LEFT
            "ttb" -> GradientDrawable.Orientation.TOP_BOTTOM
            "btt" -> GradientDrawable.Orientation.BOTTOM_TOP
            "tl_br" -> GradientDrawable.Orientation.TL_BR
            "bl_tr" -> GradientDrawable.Orientation.BL_TR
            else -> GradientDrawable.Orientation.LEFT_RIGHT
        }

        return if (parsed.size >= 2) {
            GradientDrawable(orientation, parsed.toIntArray()).apply {
                shape = GradientDrawable.RECTANGLE
                cornerRadius = radiusPx.toFloat()
            }
        } else {
            val solid = parsed.firstOrNull() ?: fallbackColor
            GradientDrawable().apply {
                shape = GradientDrawable.RECTANGLE
                setColor(solid)
                cornerRadius = radiusPx.toFloat()
            }
        }
    }

    /**
     * Parses standard SVG path commands (M, m, L, l, H, h, V, v, C, c, S, s, Q, q, Z, z).
     */
    internal fun parseSvgPath(data: String): Path {
        val path = Path()
        val tokens = tokenize(data)
        var i = 0
        var cmd = '\u0000'
        var curX = 0f
        var curY = 0f
        var startX = 0f
        var startY = 0f
        var lastCtrlX = 0f
        var lastCtrlY = 0f
        var lastCmd = '\u0000'

        fun hasNumber(): Boolean = i < tokens.size && !isCommandToken(tokens[i])
        fun nextFloat(): Float {
            if (i >= tokens.size) return 0f
            return tokens[i++].toFloatOrNull() ?: 0f
        }

        while (i < tokens.size) {
            val token = tokens[i]
            if (isCommandToken(token)) {
                cmd = token[0]
                i++
            } else if (cmd == '\u0000') {
                i++
                continue
            }

            when (cmd) {
                'M', 'm' -> {
                    var first = true
                    while (hasNumber()) {
                        val x = nextFloat()
                        val y = nextFloat()
                        val ax = if (cmd == 'm') curX + x else x
                        val ay = if (cmd == 'm') curY + y else y
                        if (first) {
                            path.moveTo(ax, ay)
                            startX = ax
                            startY = ay
                            first = false
                        } else {
                            path.lineTo(ax, ay)
                        }
                        curX = ax
                        curY = ay
                        lastCmd = cmd
                    }
                    // Subsequent coordinate pairs after M/m are treated as L/l
                    cmd = if (cmd == 'm') 'l' else 'L'
                }
                'L', 'l' -> {
                    while (hasNumber()) {
                        val x = nextFloat()
                        val y = nextFloat()
                        val ax = if (cmd == 'l') curX + x else x
                        val ay = if (cmd == 'l') curY + y else y
                        path.lineTo(ax, ay)
                        curX = ax
                        curY = ay
                        lastCmd = cmd
                    }
                }
                'H', 'h' -> {
                    while (hasNumber()) {
                        val x = nextFloat()
                        val ax = if (cmd == 'h') curX + x else x
                        path.lineTo(ax, curY)
                        curX = ax
                        lastCmd = cmd
                    }
                }
                'V', 'v' -> {
                    while (hasNumber()) {
                        val y = nextFloat()
                        val ay = if (cmd == 'v') curY + y else y
                        path.lineTo(curX, ay)
                        curY = ay
                        lastCmd = cmd
                    }
                }
                'C', 'c' -> {
                    while (hasNumber()) {
                        val x1 = nextFloat(); val y1 = nextFloat()
                        val x2 = nextFloat(); val y2 = nextFloat()
                        val x = nextFloat(); val y = nextFloat()
                        val rel = cmd == 'c'
                        val ax1 = if (rel) curX + x1 else x1
                        val ay1 = if (rel) curY + y1 else y1
                        val ax2 = if (rel) curX + x2 else x2
                        val ay2 = if (rel) curY + y2 else y2
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        path.cubicTo(ax1, ay1, ax2, ay2, ax, ay)
                        lastCtrlX = ax2
                        lastCtrlY = ay2
                        curX = ax
                        curY = ay
                        lastCmd = cmd
                    }
                }
                'S', 's' -> {
                    while (hasNumber()) {
                        val x2 = nextFloat(); val y2 = nextFloat()
                        val x = nextFloat(); val y = nextFloat()
                        val rel = cmd == 's'
                        val ax1 = if (lastCmd == 'C' || lastCmd == 'c' || lastCmd == 'S' || lastCmd == 's') {
                            2f * curX - lastCtrlX
                        } else curX
                        val ay1 = if (lastCmd == 'C' || lastCmd == 'c' || lastCmd == 'S' || lastCmd == 's') {
                            2f * curY - lastCtrlY
                        } else curY
                        val ax2 = if (rel) curX + x2 else x2
                        val ay2 = if (rel) curY + y2 else y2
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        path.cubicTo(ax1, ay1, ax2, ay2, ax, ay)
                        lastCtrlX = ax2
                        lastCtrlY = ay2
                        curX = ax
                        curY = ay
                        lastCmd = cmd
                    }
                }
                'Q', 'q' -> {
                    while (hasNumber()) {
                        val x1 = nextFloat(); val y1 = nextFloat()
                        val x = nextFloat(); val y = nextFloat()
                        val rel = cmd == 'q'
                        val ax1 = if (rel) curX + x1 else x1
                        val ay1 = if (rel) curY + y1 else y1
                        val ax = if (rel) curX + x else x
                        val ay = if (rel) curY + y else y
                        path.quadTo(ax1, ay1, ax, ay)
                        lastCtrlX = ax1
                        lastCtrlY = ay1
                        curX = ax
                        curY = ay
                        lastCmd = cmd
                    }
                }
                'Z', 'z' -> {
                    path.close()
                    curX = startX
                    curY = startY
                    lastCmd = cmd
                    cmd = '\u0000'
                }
                else -> {
                    while (hasNumber()) {
                        i++
                    }
                    cmd = '\u0000'
                }
            }
        }
        return path
    }

    private fun isCommandToken(token: String): Boolean =
        token.length == 1 && token[0] in "MmLlHhVvCcSsQqTtAaZz"

    private fun tokenize(input: String): List<String> {
        val tokens = ArrayList<String>()
        val len = input.length
        var i = 0
        while (i < len) {
            val ch = input[i]
            when {
                ch.isWhitespace() || ch == ',' -> i++
                ch in "MmLlHhVvCcSsQqTtAaZz" -> {
                    tokens.add(ch.toString())
                    i++
                }
                ch == '-' || ch == '+' || ch == '.' || ch in '0'..'9' -> {
                    val start = i
                    i++
                    var seenDot = ch == '.'
                    var seenExp = false
                    while (i < len) {
                        val c = input[i]
                        if (c in '0'..'9') {
                            i++
                        } else if (c == '.' && !seenDot && !seenExp) {
                            seenDot = true
                            i++
                        } else if ((c == 'e' || c == 'E') && !seenExp) {
                            seenExp = true
                            i++
                            if (i < len && (input[i] == '+' || input[i] == '-')) i++
                        } else {
                            break
                        }
                    }
                    tokens.add(input.substring(start, i))
                }
                else -> i++
            }
        }
        return tokens
    }
}
