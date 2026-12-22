package com.n3deck.app.ui

import android.content.Context
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout

/** 车机相关弹窗共用的几个小控件（代码里搭界面，避免再加一堆 layout xml） */

internal fun carDp(ctx: Context, v: Int): Int =
    (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

internal fun carLabel(ctx: Context, text: String, accent: Boolean = false): TextView =
    TextView(ctx).apply {
        this.text = text
        textSize = if (accent) 13f else 12f
        setTextColor(if (accent) 0xFFFFC857.toInt() else 0xFF93A0B4.toInt())
        setPadding(0, carDp(ctx, 10), 0, carDp(ctx, 2))
    }

internal fun carField(
    ctx: Context,
    hint: String,
    value: String,
    multiline: Boolean = false,
    numeric: Boolean = false,
    helper: String? = null
): Pair<TextInputLayout, EditText> {
    val til = TextInputLayout(ctx).apply {
        this.hint = hint
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = carDp(ctx, 4) }
    }
    val et = TextInputEditText(ctx).apply {
        setText(value)
        textSize = 13f
        if (multiline) {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 2
            maxLines = 8
            gravity = android.view.Gravity.TOP or android.view.Gravity.START
        } else {
            inputType = if (numeric) InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_SIGNED
            else InputType.TYPE_CLASS_TEXT
            maxLines = 1
        }
        setTextColor(0xFFEDF1F7.toInt())
    }
    til.addView(et)
    if (helper != null) til.helperText = helper
    return til to et
}

internal fun carButton(ctx: Context, text: String, onClick: () -> Unit): MaterialButton =
    MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
        this.text = text
        textSize = 13f
        isAllCaps = false
        setTextColor(0xFFEDF1F7.toInt())
        layoutParams = LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = carDp(ctx, 6) }
        setOnClickListener { onClick() }
    }
