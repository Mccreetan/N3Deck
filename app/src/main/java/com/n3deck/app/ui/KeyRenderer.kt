package com.n3deck.app.ui

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionCategory
import com.n3deck.app.model.ActionType
import com.n3deck.app.model.KnobMode
import java.io.ByteArrayOutputStream

/**
 * 把动作渲染成 LCD 按键图标（64×64 适用于设备，任意尺寸适用于界面预览）。
 * 采用「渐变底色 + Emoji 图标 + 中文短标签」的样式；"打开应用" 动作优先使用应用图标。
 */
object KeyRenderer {

    const val KEY_IMAGE_SIZE = 64

    fun categoryColors(type: ActionType): Pair<Int, Int> = when (type.category) {
        ActionCategory.NAV -> 0xFF2F54EB.toInt() to 0xFF5C7CFA.toInt()
        ActionCategory.MEDIA -> 0xFF6741D9.toInt() to 0xFF9775FA.toInt()
        ActionCategory.DEVICE -> 0xFF0B7285.toInt() to 0xFF15AABF.toInt()
        ActionCategory.HVAC -> 0xFF0C8599.toInt() to 0xFF22B8CF.toInt()
        ActionCategory.SIGNAL -> 0xFF862E9C.toInt() to 0xFFBE4BDB.toInt()
        ActionCategory.APP -> 0xFF2B8A3E.toInt() to 0xFF40C057.toInt()
        ActionCategory.DECK -> 0xFFD9480F.toInt() to 0xFFFD7E14.toInt()
        ActionCategory.BASIC -> 0xFF343A40.toInt() to 0xFF495057.toInt()
    }

    fun knobColors(mode: KnobMode): Pair<Int, Int> = when (mode) {
        KnobMode.VOLUME -> 0xFF6741D9.toInt() to 0xFF9775FA.toInt()
        KnobMode.BRIGHTNESS -> 0xFF0B7285.toInt() to 0xFF15AABF.toInt()
        KnobMode.SCROLL -> 0xFF1864AB.toInt() to 0xFF339AF0.toInt()
        KnobMode.MEDIA_SWITCH -> 0xFFD9480F.toInt() to 0xFFFD7E14.toInt()
        KnobMode.PAGE_SWITCH -> 0xFFC2255C.toInt() to 0xFFF06595.toInt()
        KnobMode.AC_TEMP -> 0xFF0C8599.toInt() to 0xFF22B8CF.toInt()
        KnobMode.AC_FAN -> 0xFF3B5BDB.toInt() to 0xFF4DABF7.toInt()
        KnobMode.CUSTOM -> 0xFF2B8A3E.toInt() to 0xFF51CF66.toInt()
        KnobMode.NONE -> 0xFF343A40.toInt() to 0xFF495057.toInt()
    }

    fun appIcon(ctx: Context, pkg: String): Drawable? =
        runCatching { ctx.packageManager.getApplicationIcon(pkg) }.getOrNull()

    fun render(ctx: Context, action: Action, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val w = size.toFloat()
        val (c1, c2) = categoryColors(action.type)

        val bg = Paint(Paint.ANTI_ALIAS_FLAG)
        bg.shader = LinearGradient(0f, 0f, w, w, c1, c2, Shader.TileMode.CLAMP)
        val pad = w * 0.015f
        val rect = RectF(pad, pad, w - pad, w - pad)
        val radius = w * 0.16f
        canvas.drawRoundRect(rect, radius, radius, bg)

        bg.shader = null
        bg.style = Paint.Style.STROKE
        bg.strokeWidth = w * 0.014f
        bg.color = 0x33FFFFFF
        canvas.drawRoundRect(rect, radius, radius, bg)

        val tp = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }

        val icon = if (action.type == ActionType.OPEN_APP && action.arg.isNotEmpty()) {
            appIcon(ctx, action.arg)
        } else {
            null
        }

        if (icon != null) {
            val isz = (w * 0.46f).toInt()
            val left = ((w - isz) / 2f).toInt()
            val top = (w * 0.12f).toInt()
            icon.setBounds(left, top, left + isz, top + isz)
            icon.draw(canvas)
        } else {
            tp.textSize = w * 0.37f
            val fm = tp.fontMetrics
            val baseline = w * 0.43f - (fm.ascent + fm.descent) / 2f
            canvas.drawText(action.type.glyph, w / 2f, baseline, tp)
        }

        val label = action.tileLabel(ctx)
        tp.textSize = w * 0.17f
        fitTextSize(tp, label, w * 0.84f, w * 0.17f, w * 0.10f)
        canvas.drawText(label, w / 2f, w * 0.855f, tp)
        return bitmap
    }

    private fun fitTextSize(paint: Paint, text: String, maxWidth: Float, start: Float, min: Float) {
        var size = start
        paint.textSize = size
        while (size > min && paint.measureText(text) > maxWidth) {
            size *= 0.93f
            paint.textSize = size
        }
    }

    /** 顺时针旋转指定角度，返回新位图（0° 时直接返回原图）。 */
    fun rotate(src: Bitmap, degrees: Int): Bitmap {
        val d = ((degrees % 360) + 360) % 360
        if (d == 0) return src
        val matrix = Matrix().apply { postRotate(d.toFloat()) }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
        if (out !== src) src.recycle()
        return out
    }

    fun toJpeg(bitmap: Bitmap, quality: Int = 88): ByteArray {
        val bos = ByteArrayOutputStream()
        bitmap.compress(Bitmap.CompressFormat.JPEG, quality, bos)
        return bos.toByteArray()
    }
}