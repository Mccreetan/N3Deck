package com.n3deck.app.ui

import android.app.AlertDialog
import android.content.Context
import android.content.res.ColorStateList
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import com.google.android.material.button.MaterialButton
import com.n3deck.app.N3Service
import com.n3deck.app.model.KnobBinding
import com.n3deck.app.model.KnobMode
import com.n3deck.app.model.STREAM_KEYS

private fun dpv(ctx: Context, v: Int): Int =
    (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

/**
 * 旋钮设置弹窗：选择旋转功能（音量 / 亮度 / 滚动 / 切歌 / 翻页 / 自定义），
 * 并可为"按下旋钮"单独绑定一个动作。
 */
fun showKnobDialog(
    ctx: Context,
    knobIndex: Int,
    original: KnobBinding,
    onApply: (KnobBinding) -> Unit
) {
    val temp = original.copyDeep()

    val root = ScrollView(ctx)
    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dpv(ctx, 22), dpv(ctx, 6), dpv(ctx, 22), dpv(ctx, 4))
    }
    root.addView(box)

    val group = RadioGroup(ctx)
    val buttons = LinkedHashMap<KnobMode, RadioButton>()
    for (mode in KnobMode.values()) {
        val rb = RadioButton(ctx).apply {
            id = View.generateViewId()
            text = "${mode.label}　·　${mode.hint}"
            textSize = 14f
            setTextColor(0xFFEDF1F7.toInt())
            buttonTintList = ColorStateList.valueOf(0xFFFFC857.toInt())
            setPadding(0, dpv(ctx, 5), 0, dpv(ctx, 5))
        }
        buttons[mode] = rb
        group.addView(rb)
    }
    buttons[temp.mode]?.isChecked = true
    box.addView(group)

    val paramLabel = TextView(ctx).apply {
        textSize = 13f
        setTextColor(0xFF93A0B4.toInt())
        setPadding(0, dpv(ctx, 8), 0, dpv(ctx, 2))
    }
    val paramSpinner = Spinner(ctx)
    box.addView(paramLabel)
    box.addView(paramSpinner)

    val brightnessSteps = listOf(5, 10, 20)

    fun outlinedButton(text: String, onClick: () -> Unit): MaterialButton =
        MaterialButton(ctx, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            this.text = text
            textSize = 13f
            isAllCaps = false
            setTextColor(0xFFEDF1F7.toInt())
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dpv(ctx, 6) }
            setOnClickListener { onClick() }
        }

    lateinit var btnCw: MaterialButton
    lateinit var btnCcw: MaterialButton
    lateinit var btnPress: MaterialButton

    btnCw = outlinedButton("顺时针旋转 → 未设置") {
        ActionPickerSheet(ctx, "顺时针旋转时执行", temp.cw, true) { picked ->
            temp.cw = picked
            btnCw.text = "顺时针旋转 → ${picked.describe(ctx)}"
        }.show()
    }
    btnCcw = outlinedButton("逆时针旋转 → 未设置") {
        ActionPickerSheet(ctx, "逆时针旋转时执行", temp.ccw, true) { picked ->
            temp.ccw = picked
            btnCcw.text = "逆时针旋转 → ${picked.describe(ctx)}"
        }.show()
    }
    box.addView(btnCw)
    box.addView(btnCcw)

    btnPress = outlinedButton("按下旋钮 → ${temp.press.describe(ctx)}") {
        ActionPickerSheet(ctx, "按下旋钮时执行", temp.press, true) { picked ->
            temp.press = picked
            btnPress.text = "按下旋钮 → ${picked.describe(ctx)}"
        }.show()
    }
    box.addView(btnPress)

    val tip = TextView(ctx).apply {
        text = "提示：音量、亮度等由本应用直接调用系统接口完成，不需要 N3 模拟成键盘。"
        textSize = 12f
        setTextColor(0xFF93A0B4.toInt())
        setPadding(0, dpv(ctx, 12), 0, dpv(ctx, 4))
    }
    box.addView(tip)

    val acTip = TextView(ctx).apply {
        text = "空调旋钮的温度步长、上下限、温度倍率、以及车机 SDK / 广播下发方式，" +
            "都在主界面的「车机空调与广播」里设置。"
        textSize = 12f
        setTextColor(0xFFFFC857.toInt())
        setPadding(0, dpv(ctx, 4), 0, dpv(ctx, 4))
        visibility = View.GONE
    }
    box.addView(acTip)

    fun selectedMode(): KnobMode =
        buttons.entries.firstOrNull { it.value.isChecked }?.key ?: KnobMode.NONE

    fun refreshUi() {
        val mode = selectedMode()
        when (mode) {
            KnobMode.VOLUME -> {
                paramLabel.visibility = View.VISIBLE
                paramLabel.text = "调节哪种音量（每格 1 档）"
                paramSpinner.visibility = View.VISIBLE
                paramSpinner.adapter = ArrayAdapter(
                    ctx, android.R.layout.simple_spinner_dropdown_item, STREAM_KEYS.map { it.second }
                )
                paramSpinner.setSelection(
                    STREAM_KEYS.indexOfFirst { it.first == temp.arg }.coerceAtLeast(0), false
                )
            }
            KnobMode.BRIGHTNESS -> {
                paramLabel.visibility = View.VISIBLE
                paramLabel.text = "每格旋转的亮度步长"
                paramSpinner.visibility = View.VISIBLE
                paramSpinner.adapter = ArrayAdapter(
                    ctx, android.R.layout.simple_spinner_dropdown_item, brightnessSteps.map { "每格 $it%" }
                )
                val sel = brightnessSteps.indexOfFirst { it == temp.step }.let { if (it >= 0) it else 0 }
                paramSpinner.setSelection(sel, false)
            }
            else -> {
                paramLabel.visibility = View.GONE
                paramSpinner.visibility = View.GONE
            }
        }
        acTip.visibility =
            if (mode == KnobMode.AC_TEMP || mode == KnobMode.AC_FAN) View.VISIBLE else View.GONE
        btnCw.visibility = if (mode == KnobMode.CUSTOM) View.VISIBLE else View.GONE
        btnCcw.visibility = if (mode == KnobMode.CUSTOM) View.VISIBLE else View.GONE
        if (mode == KnobMode.CUSTOM) {
            btnCw.text = "顺时针旋转 → ${temp.cw.describe(ctx)}"
            btnCcw.text = "逆时针旋转 → ${temp.ccw.describe(ctx)}"
        }
    }

    // 初始化 spinner 选中状态时不能触发额外逻辑，这里只读取最终选择
    paramSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {}
        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    group.setOnCheckedChangeListener { _, _ -> refreshUi() }
    refreshUi()

    val dialog = AlertDialog.Builder(ctx)
        .setTitle("${N3Service.knobName(knobIndex)} 设置")
        .setView(root)
        .setPositiveButton("保存", null)
        .setNegativeButton("取消", null)
        .create()

    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val mode = selectedMode()
            temp.mode = mode
            when (mode) {
                KnobMode.VOLUME -> {
                    val idx = paramSpinner.selectedItemPosition
                        .coerceIn(0, STREAM_KEYS.size - 1)
                    temp.arg = STREAM_KEYS[idx].first
                    temp.step = 1
                }
                KnobMode.BRIGHTNESS -> {
                    val idx = paramSpinner.selectedItemPosition
                        .coerceIn(0, brightnessSteps.size - 1)
                    temp.step = brightnessSteps[idx]
                }
                KnobMode.CUSTOM -> {
                    // 保持各自的顺时针/逆时针动作
                }
                else -> {
                    // NONE / SCROLL / MEDIA_SWITCH / PAGE_SWITCH 无需额外参数
                }
            }
            onApply(temp)
            dialog.dismiss()
        }
    }
    dialog.show()
}