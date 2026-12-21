package com.n3deck.app.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.util.AttributeSet
import android.view.View
import kotlin.math.min

/**
 * 设备示意图中的单个控件图块：LCD 键（圆角方形）、底部圆键 / 小旋钮（圆形）、顶部大旋钮（大圆形）。
 * 外观与发送到 N3 LCD 屏幕上的图标保持一致，方便"所见即所得"地配置。
 */
class ControlTileView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null
) : View(context, attrs) {

    enum class Shape { SQUARE, CIRCLE, BIG_KNOB }

    var shape: Shape = Shape.SQUARE
    var highlighted: Boolean = false
        set(value) {
            field = value
            invalidate()
        }

    private var glyph: String = "＋"
    private var label: String = ""
    private var sublabel: String? = null
    private var icon: Drawable? = null
    private var colorStart: Int = 0xFF343A40.toInt()
    private var colorEnd: Int = 0xFF495057.toInt()

    private val density = resources.displayMetrics.density
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textAlign = Paint.Align.CENTER
        typeface = Typeface.DEFAULT_BOLD
        color = Color.WHITE
    }
    private val rect = RectF()

    fun setContent(
        glyph: String,
        label: String,
        sublabel: String? = null,
        icon: Drawable? = null,
        colors: Pair<Int, Int>
    ) {
        this.glyph = glyph
        this.label = label
        this.sublabel = sublabel
        this.icon = icon
        this.colorStart = colors.first
        this.colorEnd = colors.second
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val w = width.toFloat()
        val h = height.toFloat()
        if (w <= 0f || h <= 0f) return
        when (shape) {
            Shape.SQUARE -> drawSquare(canvas, w, h)
            Shape.CIRCLE -> drawCircleTile(canvas, w, h, big = false)
            Shape.BIG_KNOB -> drawCircleTile(canvas, w, h, big = true)
        }
    }

    private fun drawSquare(canvas: Canvas, w: Float, h: Float) {
        val pad = 2f * density
        rect.set(pad, pad, w - pad, h - pad)
        val radius = w * 0.17f
        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = LinearGradient(0f, 0f, w, h, colorStart, colorEnd, Shader.TileMode.CLAMP)
        canvas.drawRoundRect(rect, radius, radius, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = 1.2f * density
        strokePaint.color = if (highlighted) 0xFFFFD166.toInt() else 0x33FFFFFF
        canvas.drawRoundRect(rect, radius, radius, strokePaint)

        val iconDrawable = icon
        if (iconDrawable != null) {
            val s = (w * 0.48f).toInt()
            val left = ((w - s) / 2f).toInt()
            val top = (h * 0.13f).toInt()
            iconDrawable.setBounds(left, top, left + s, top + s)
            iconDrawable.draw(canvas)
        } else {
            textPaint.color = Color.WHITE
            textPaint.textSize = w * 0.36f
            val fm = textPaint.fontMetrics
            val baseline = h * 0.44f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(glyph, w / 2f, baseline, textPaint)
        }

        textPaint.color = Color.WHITE
        textPaint.textSize = w * 0.17f
        fitTextSize(textPaint, label, w * 0.84f, w * 0.17f, w * 0.10f)
        canvas.drawText(label, w / 2f, h * 0.86f, textPaint)
    }

    private fun drawCircleTile(canvas: Canvas, w: Float, h: Float, big: Boolean) {
        val cx = w / 2f
        val cy = h / 2f
        val r = min(w, h) / 2f - 2f * density

        fillPaint.style = Paint.Style.FILL
        fillPaint.shader = RadialGradient(
            cx, cy, r, 0xFF242C3C.toInt(), 0xFF151B26.toInt(), Shader.TileMode.CLAMP
        )
        canvas.drawCircle(cx, cy, r, fillPaint)
        fillPaint.shader = null

        strokePaint.strokeWidth = (if (big) 3.5f else 1.8f) * density
        strokePaint.color = if (highlighted) 0xFFFFD166.toInt() else colorStart
        canvas.drawCircle(cx, cy, r - strokePaint.strokeWidth / 2f, strokePaint)

        val iconDrawable = icon
        if (big) {
            textPaint.color = 0xCCFFFFFF.toInt()
            textPaint.textSize = r * 0.78f
            val fm = textPaint.fontMetrics
            canvas.drawText(glyph, cx, cy - r * 0.16f - (fm.ascent + fm.descent) / 2f, textPaint)

            textPaint.color = Color.WHITE
            textPaint.textSize = r * 0.25f
            fitTextSize(textPaint, label, r * 1.55f, r * 0.25f, r * 0.15f)
            canvas.drawText(label, cx, cy + r * 0.34f, textPaint)

            val sub = sublabel
            if (!sub.isNullOrEmpty()) {
                textPaint.color = 0xFFB8C2D6.toInt()
                textPaint.textSize = r * 0.16f
                fitTextSize(textPaint, sub, r * 1.65f, r * 0.16f, r * 0.11f)
                canvas.drawText(sub, cx, cy + r * 0.62f, textPaint)
            }
        } else {
            textPaint.color = Color.WHITE
            if (iconDrawable != null) {
                val s = (r * 0.80f).toInt()
                val top = (cy - r * 0.64f).toInt()
                iconDrawable.setBounds((cx - s / 2f).toInt(), top, (cx + s / 2f).toInt(), top + s)
                iconDrawable.draw(canvas)
            } else {
                textPaint.textSize = r * 0.74f
                val fm = textPaint.fontMetrics
                canvas.drawText(glyph, cx, cy - r * 0.18f - (fm.ascent + fm.descent) / 2f, textPaint)
            }
            textPaint.color = Color.WHITE
            textPaint.textSize = r * 0.34f
            fitTextSize(textPaint, label, r * 1.45f, r * 0.34f, r * 0.20f)
            canvas.drawText(label, cx, cy + r * 0.60f, textPaint)
        }
    }

    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float, start: Float, min: Float) {
        var size = start
        paint.textSize = size
        while (size > min && paint.measureText(text) > maxWidth) {
            size *= 0.93f
            paint.textSize = size
        }
    }
}