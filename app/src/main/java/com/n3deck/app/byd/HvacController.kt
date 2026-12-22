package com.n3deck.app.byd

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.widget.Toast
import com.n3deck.app.N3Service
import com.n3deck.app.actions.BroadcastSender
import com.n3deck.app.model.HvacBackend
import com.n3deck.app.model.HvacConfig
import kotlin.math.roundToInt

/** 纯计算部分：便于单元测试，不依赖 Android */
object HvacMath {

    fun encode(temp: Float, scale: Int): Int = (temp * scale.coerceAtLeast(1)).roundToInt()

    fun decode(raw: Int, scale: Int): Float = raw.toFloat() / scale.coerceAtLeast(1)

    /** 在 [min,max] 内按 step 对齐后前进 steps 格 */
    fun stepTemp(current: Float, steps: Int, cfg: HvacConfig): Float {
        val raw = current + steps * cfg.tempStep
        val k = ((raw - cfg.tempMin) / cfg.tempStep).roundToInt()
        val snapped = cfg.tempMin + k * cfg.tempStep
        return snapped.coerceIn(cfg.tempMin, cfg.tempMax)
    }

    fun stepFan(current: Int, delta: Int, cfg: HvacConfig): Int =
        (current + delta).coerceIn(cfg.fanMin, cfg.fanMax)

    fun fmtTemp(t: Float): String =
        if (t == t.toInt().toFloat()) "${t.toInt()}℃" else "%.1f℃".format(t)

    /** 读回来的值是否在工作区间内（用于判断倍率 / 区域是否正确，避免用离谱的读数做基准） */
    fun plausibleTemp(t: Float?, cfg: HvacConfig): Boolean =
        t != null && t >= cfg.tempMin - 2f && t <= cfg.tempMax + 2f
}

data class HvacState(
    val powerOn: Boolean?,
    val temp: Float?,
    val fan: Int?,
    val detail: String
)

/**
 * 车机空调控制器：把"温度 ± / 风量 ± / 开关"落到车机上。
 *
 * 下发顺序由 [HvacConfig.backend] 决定：
 *  AUTO     先试 BYD 空调 SDK（反射），拿不到结果再发广播
 *  BYD_SDK  只用 SDK
 *  BROADCAST 只发广播
 *  LOG_ONLY 只写日志（演练，确认参数无误后再切到真下发）
 */
object HvacController {

    private val main = Handler(Looper.getMainLooper())

    private var cacheTemp: Float? = null
    private var cacheFan: Int? = null
    private var cachePower: Boolean? = null

    fun resetCache() {
        cacheTemp = null
        cacheFan = null
        cachePower = null
    }

    fun readState(ctx: Context, cfg: HvacConfig): HvacState {
        val power = BydAcBridge.readPowerOn(ctx)
            ?.also { cachePower = it }
            ?: cachePower
        val temp = BydAcBridge.readTemp(ctx, cfg.area, cfg.tempScale)
            ?.takeIf { HvacMath.plausibleTemp(it, cfg) }
            ?.also { cacheTemp = it }
            ?: cacheTemp
        val fan = BydAcBridge.readFan(ctx)
            ?.takeIf { it in cfg.fanMin..cfg.fanMax }
            ?.also { cacheFan = it }
            ?: cacheFan
        val detail = BydAcBridge.statusLine(ctx)
        return HvacState(power, temp, fan, detail)
    }

    // ── 对外动作 ────────────────────────────────────────────────────────────

    fun nudgeTemp(ctx: Context, cfg: HvacConfig, steps: Int): String {
        if (steps == 0) return ""
        val cur = currentTemp(ctx, cfg)
        val target = HvacMath.stepTemp(cur, steps, cfg)
        if (target == cur) {
            val msg = "已到温度${if (steps > 0) "上限" else "下限"} ${HvacMath.fmtTemp(target)}"
            if (cfg.showToast) toast(ctx, msg)
            return msg
        }
        val vars = mapOf(
            "temp" to HvacMath.fmtTemp(target).removeSuffix("℃"),
            "tempRaw" to HvacMath.encode(target, cfg.tempScale).toString(),
            "area" to cfg.area.toString(),
            "source" to cfg.source.toString(),
            "delta" to steps.toString()
        )
        val template = if (steps > 0) cfg.bcTempUp else cfg.bcTempDown
        val ok = dispatch(
            ctx, cfg, "温度 ${HvacMath.fmtTemp(target)}", template, vars
        ) { BydAcBridge.setTemp(ctx, cfg.area, cfg.source, HvacMath.encode(target, cfg.tempScale)) }
        return if (ok) {
            cacheTemp = target
            val msg = "空调温度 ${HvacMath.fmtTemp(target)}"
            if (cfg.showToast) toast(ctx, msg)
            msg
        } else {
            fail(ctx, "温度", template)
        }
    }

    fun nudgeFan(ctx: Context, cfg: HvacConfig, delta: Int): String {
        if (delta == 0) return ""
        val cur = currentFan(ctx, cfg)
        val target = HvacMath.stepFan(cur, delta, cfg)
        if (target == cur) {
            val msg = "风量已到${if (delta > 0) "最大" else "最小"}（$target 档）"
            if (cfg.showToast) toast(ctx, msg)
            return msg
        }
        val vars = mapOf(
            "level" to target.toString(),
            "delta" to delta.toString(),
            "source" to cfg.source.toString(),
            "area" to cfg.area.toString()
        )
        val template = if (delta > 0) cfg.bcFanUp else cfg.bcFanDown
        val ok = dispatch(
            ctx, cfg, "风量 $target 档", template, vars
        ) { BydAcBridge.setFan(ctx, cfg.source, target) }
        return if (ok) {
            cacheFan = target
            val msg = "空调风量 $target 档"
            if (cfg.showToast) toast(ctx, msg)
            msg
        } else {
            fail(ctx, "风量", template)
        }
    }

    fun togglePower(ctx: Context, cfg: HvacConfig): String {
        val cur = BydAcBridge.readPowerOn(ctx) ?: cachePower ?: false
        val target = !cur
        val vars = mapOf(
            "power" to if (target) "1" else "0",
            "source" to cfg.source.toString(),
            "area" to cfg.area.toString(),
            "temp" to HvacMath.fmtTemp(currentTemp(ctx, cfg)).removeSuffix("℃"),
            "level" to currentFan(ctx, cfg).toString()
        )
        val ok = dispatch(
            ctx, cfg, if (target) "开启空调" else "关闭空调", cfg.bcPower, vars
        ) { BydAcBridge.setPower(ctx, cfg.source, target) }
        return if (ok) {
            cachePower = target
            val msg = if (target) "空调已开启" else "空调已关闭"
            if (cfg.showToast) toast(ctx, msg)
            msg
        } else {
            fail(ctx, "开关", cfg.bcPower)
        }
    }

    // ── 内部 ────────────────────────────────────────────────────────────────

    private fun currentTemp(ctx: Context, cfg: HvacConfig): Float {
        val read = BydAcBridge.readTemp(ctx, cfg.area, cfg.tempScale)
            ?.takeIf { HvacMath.plausibleTemp(it, cfg) }
        return read ?: cacheTemp ?: 24f
    }

    private fun currentFan(ctx: Context, cfg: HvacConfig): Int {
        val read = BydAcBridge.readFan(ctx)?.takeIf { it in cfg.fanMin..cfg.fanMax }
        return read ?: cacheFan ?: ((cfg.fanMin + cfg.fanMax) / 2)
    }

    /**
     * 按后端策略下发；[sdkCall] 返回 BYD SDK 的原始返回值（null 表示不可用/被拒）。
     * 返回 true 表示"至少有一个后端接受了这次操作"。
     */
    private fun dispatch(
        ctx: Context,
        cfg: HvacConfig,
        what: String,
        template: String,
        vars: Map<String, String>,
        sdkCall: () -> Int?
    ): Boolean {
        when (cfg.backend) {
            HvacBackend.LOG_ONLY -> {
                N3Service.log("HVAC", "[演练] 将要执行：$what · ${vars.entries.joinToString(" ") { "${it.key}=${it.value}" }}")
                return true
            }
            HvacBackend.BROADCAST -> return broadcast(ctx, cfg, what, template, vars)
            HvacBackend.BYD_SDK -> {
                val ret = sdkCall()
                if (ret == null) {
                    N3Service.log("HVAC", "BYD SDK 调用失败：$what · ${BydAcBridge.lastError() ?: "无 SDK"}")
                    return false
                }
                N3Service.log("HVAC", "BYD SDK 已下发：$what · 返回码=$ret")
                return true
            }
            HvacBackend.AUTO -> {
                val ret = sdkCall()
                if (ret != null) {
                    N3Service.log("HVAC", "BYD SDK 已下发：$what · 返回码=$ret")
                    return true
                }
                N3Service.log(
                    "HVAC",
                    "BYD SDK 不可用（${BydAcBridge.lastError() ?: "无 SDK"}），改走广播：$what"
                )
                return broadcast(ctx, cfg, what, template, vars)
            }
        }
    }

    private fun broadcast(
        ctx: Context,
        cfg: HvacConfig,
        what: String,
        template: String,
        vars: Map<String, String>
    ): Boolean {
        if (template.isBlank()) {
            N3Service.log("HVAC", "未配置广播模板（温度+/温度-/风量+/风量-/开关），无法下发：$what")
            return false
        }
        val ok = BroadcastSender.sendRaw(ctx, template, cfg.bcExtras, "", vars)
        if (ok) N3Service.log("HVAC", "广播已下发：$what")
        return ok
    }

    private fun fail(ctx: Context, what: String, template: String): String {
        val msg = if (template.isBlank()) {
            "空调${what}下发失败：车机未提供空调接口，请先在「车机空调与广播」里配置广播 action"
        } else {
            "空调${what}下发失败，详见日志"
        }
        toast(ctx, msg)
        N3Service.log("HVAC", msg)
        return msg
    }

    private fun toast(ctx: Context, msg: String) {
        main.post { runCatching { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() } }
    }
}
