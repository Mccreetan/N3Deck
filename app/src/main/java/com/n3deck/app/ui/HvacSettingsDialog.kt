package com.n3deck.app.ui

import android.app.AlertDialog
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import com.n3deck.app.byd.BydAcBridge
import com.n3deck.app.byd.HvacController
import com.n3deck.app.model.HvacBackend
import com.n3deck.app.model.HvacConfig

/**
 * 「车机空调与广播」设置。
 *
 * 这里的每个参数都是"因车型 / 车机版本而异"的，所以全部暴露出来，
 * 并在弹窗里提供「读取当前空调状态」，用它来校准温度倍率与温度区域：
 *  - 车机屏上显示 24.0℃，这里读出 48 → 倍率选 ×2（0.5℃ 分辨率）
 *  - 读出 24 → 倍率选 ×1
 *  - 读出的是车外温度 → 温度区域换一个再试
 */
fun showHvacSettings(
    ctx: Context,
    original: HvacConfig,
    onSave: (HvacConfig) -> Unit
) {
    val cfg = original.copyDeep()

    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(carDp(ctx, 20), carDp(ctx, 8), carDp(ctx, 20), carDp(ctx, 8))
    }

    // ── 后端 ────────────────────────────────────────────────────────────────
    box.addView(carLabel(ctx, "下发方式", accent = true))
    val backendSpinner = Spinner(ctx)
    val backendItems = HvacBackend.values().map { it.label }
    backendSpinner.adapter = ArrayAdapter(
        ctx, android.R.layout.simple_spinner_dropdown_item, backendItems
    )
    backendSpinner.setSelection(HvacBackend.values().indexOf(cfg.backend).coerceAtLeast(0), false)
    box.addView(backendSpinner)

    val backendDesc = carLabel(ctx, cfg.backend.desc)
    box.addView(backendDesc)

    backendSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            cfg.backend = HvacBackend.values()[position]
            backendDesc.text = cfg.backend.desc
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    // ── SDK 参数 ────────────────────────────────────────────────────────────
    box.addView(carLabel(ctx, "BYD 空调 SDK 参数", accent = true))

    val areaSpinner = Spinner(ctx)
    areaSpinner.adapter = ArrayAdapter(
        ctx, android.R.layout.simple_spinner_dropdown_item, HvacConfig.AREAS.map { it.second }
    )
    areaSpinner.setSelection(HvacConfig.AREAS.indexOfFirst { it.first == cfg.area }.coerceAtLeast(0), false)
    box.addView(carLabel(ctx, "温度区域"))
    box.addView(areaSpinner)
    areaSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            cfg.area = HvacConfig.AREAS[position].first
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    val scaleSpinner = Spinner(ctx)
    scaleSpinner.adapter = ArrayAdapter(
        ctx, android.R.layout.simple_spinner_dropdown_item,
        HvacConfig.TEMP_SCALES.map { if (it == 1) "×1（整数℃）" else "×$it（${1.0 / it}℃ 分辨率）" }
    )
    scaleSpinner.setSelection(HvacConfig.TEMP_SCALES.indexOf(cfg.tempScale).coerceAtLeast(0), false)
    box.addView(carLabel(ctx, "温度值倍率（读数 ÷ 倍率 = ℃）"))
    box.addView(scaleSpinner)
    scaleSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            cfg.tempScale = HvacConfig.TEMP_SCALES[position]
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    val stepSpinner = Spinner(ctx)
    stepSpinner.adapter = ArrayAdapter(
        ctx, android.R.layout.simple_spinner_dropdown_item,
        HvacConfig.TEMP_STEPS.map { "每格 $it℃" }
    )
    stepSpinner.setSelection(HvacConfig.TEMP_STEPS.indexOf(cfg.tempStep).coerceAtLeast(0), false)
    box.addView(carLabel(ctx, "温度步长"))
    box.addView(stepSpinner)
    stepSpinner.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
        override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
            cfg.tempStep = HvacConfig.TEMP_STEPS[position]
        }

        override fun onNothingSelected(parent: AdapterView<*>?) {}
    }

    val fSource = carField(
        ctx, "setSource 参数", cfg.source.toString(), numeric = true,
        helper = "多数车型填 0；若下发被拒可试 1 或 2"
    )
    box.addView(fSource.first)

    val fTempMin = carField(ctx, "温度下限（℃）", cfg.tempMin.toString())
    val fTempMax = carField(ctx, "温度上限（℃）", cfg.tempMax.toString())
    box.addView(fTempMin.first)
    box.addView(fTempMax.first)

    val fFanMin = carField(ctx, "风量下限（档）", cfg.fanMin.toString(), numeric = true)
    val fFanMax = carField(ctx, "风量上限（档）", cfg.fanMax.toString(), numeric = true)
    box.addView(fFanMin.first)
    box.addView(fFanMax.first)

    // ── 状态读取 ────────────────────────────────────────────────────────────
    box.addView(carLabel(ctx, "当前状态（用来校准参数）", accent = true))
    val tvStatus = TextView(ctx).apply {
        text = "点下面的按钮读取"
        textSize = 12f
        setTextColor(0xFFEDF1F7.toInt())
        setPadding(0, carDp(ctx, 4), 0, carDp(ctx, 2))
    }
    box.addView(tvStatus)
    var readStateAction: () -> Unit = {}
    box.addView(carButton(ctx, "读取车机空调状态") { readStateAction() })

    // ── 广播模板 ────────────────────────────────────────────────────────────
    box.addView(carLabel(ctx, "广播模板（SDK 不可用时的兜底）", accent = true))
    box.addView(carLabel(ctx, "占位符：\${temp} \${tempRaw} \${level} \${power} \${area} \${source} \${delta}"))

    val fBcTempUp = carField(ctx, "温度 + 的 action", cfg.bcTempUp)
    val fBcTempDown = carField(ctx, "温度 - 的 action", cfg.bcTempDown)
    val fBcFanUp = carField(ctx, "风量 + 的 action", cfg.bcFanUp)
    val fBcFanDown = carField(ctx, "风量 - 的 action", cfg.bcFanDown)
    val fBcPower = carField(ctx, "开关空调的 action", cfg.bcPower)
    val fBcExtras = carField(
        ctx, "广播 extras 模板", cfg.bcExtras, multiline = true,
        helper = "例如 temp:int=\${tempRaw} 或 level:int=\${level}"
    )
    listOf(fBcTempUp, fBcTempDown, fBcFanUp, fBcFanDown, fBcPower, fBcExtras).forEach {
        box.addView(it.first)
    }

    val fToast = carField(ctx, "操作后弹出提示（true / false）", cfg.showToast.toString())
    box.addView(fToast.first)

    fun syncFields() {
        val src = fSource.second.text?.toString()?.trim()?.toIntOrNull()
        if (src != null) cfg.source = src
        fTempMin.second.text?.toString()?.trim()?.toFloatOrNull()?.let { cfg.tempMin = it }
        fTempMax.second.text?.toString()?.trim()?.toFloatOrNull()?.let { cfg.tempMax = it }
        fFanMin.second.text?.toString()?.trim()?.toIntOrNull()?.let { cfg.fanMin = it.coerceIn(0, 7) }
        fFanMax.second.text?.toString()?.trim()?.toIntOrNull()?.let { cfg.fanMax = it.coerceIn(0, 7) }
        cfg.bcTempUp = fBcTempUp.second.text?.toString()?.trim().orEmpty()
        cfg.bcTempDown = fBcTempDown.second.text?.toString()?.trim().orEmpty()
        cfg.bcFanUp = fBcFanUp.second.text?.toString()?.trim().orEmpty()
        cfg.bcFanDown = fBcFanDown.second.text?.toString()?.trim().orEmpty()
        cfg.bcPower = fBcPower.second.text?.toString()?.trim().orEmpty()
        cfg.bcExtras = fBcExtras.second.text?.toString()?.trim().orEmpty()
        cfg.showToast = fToast.second.text?.toString()?.trim()?.toBooleanStrictOrNull() ?: true
        if (cfg.tempMin > cfg.tempMax) {
            val t = cfg.tempMin
            cfg.tempMin = cfg.tempMax
            cfg.tempMax = t
        }
        if (cfg.fanMin > cfg.fanMax) {
            val f = cfg.fanMin
            cfg.fanMin = cfg.fanMax
            cfg.fanMax = f
        }
    }

    readStateAction = {
        syncFields()
        val st = HvacController.readState(ctx, cfg)
        val raw = BydAcBridge.readTemp(ctx, cfg.area, 1)
        tvStatus.text = buildString {
            append(st.detail)
            append("\n SDK 原始温度读数=")
            append(raw?.toString() ?: "不可读")
            append(" · 按 ×").append(cfg.tempScale).append(" 解释为 ")
            append(st.temp?.let { "$it℃" } ?: "—")
            append("\n 开关=").append(when (st.powerOn) {
                true -> "开"; false -> "关"; null -> "未知"
            })
            append(" · 风量=").append(st.fan?.toString() ?: "—")
            BydAcBridge.lastError()?.let { append("\n 最近错误：").append(it) }
        }
    }

    val scroll = ScrollView(ctx).apply {
        addView(box, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    val dialog = AlertDialog.Builder(ctx)
        .setTitle("车机空调与广播")
        .setView(scroll)
        .setPositiveButton("保存", null)
        .setNegativeButton("取消", null)
        .create()

    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            syncFields()
            if (cfg.tempMin >= cfg.tempMax) {
                Toast.makeText(ctx, "温度上下限不能相同", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onSave(cfg)
            dialog.dismiss()
        }
    }
    dialog.show()
}
