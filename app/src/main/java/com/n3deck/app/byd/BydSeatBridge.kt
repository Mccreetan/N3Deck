package com.n3deck.app.byd

import android.content.Context
import com.n3deck.app.model.HvacConfig
import com.n3deck.app.model.SeatParamStyle
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * 比亚迪车机座椅加热 / 通风控制。
 *
 * 公开的 BYD OpenAPI 文档只在 `BYDAutoSettingDevice` 里列出了能力常量
 * （FEATURE_DRIVER_SEAT_HEATING / FEATURE_DRIVER_SEAT_VENTILATING /
 *  FEATURE_PASSENGER_SEAT_HEATING / FEATURE_PASSENGER_SEAT_VENTILATING），
 * 没有给出确切的 setter 方法名；不同年款 ROM 的命名与参数形式也各不相同。
 * 所以这里采用"按关键字自动发现 + 设置里可手动指定方法名 + 调试页列出候选方法"的方式，
 * 第一次上车实测后可以现场校准。
 */
object BydSeatBridge {

    private val CLASS_NAMES = listOf(
        "android.hardware.bydauto.setting.BYDAutoSettingDevice",
        "android.hardware.bydauto.seat.BYDAutoSeatDevice",
        "android.hardware.bydauto.seat.BYDAutoSeatDeviceManager",
        "android.hardware.bydauto.bodywork.BYDAutoBodyworkDevice"
    )

    private class Holder(val cls: Class<*>, val dev: Any, val simple: String)

    private val holders = mutableListOf<Holder>()

    @Volatile
    private var inited = false

    @Volatile
    private var lastError: String? = null

    @Volatile
    var lastMethod: String? = null
        private set

    fun lastError(): String? = lastError

    /** 车机上是否存在可能提供座椅能力的 BYD 设备类 */
    fun isPresent(): Boolean = CLASS_NAMES.any { runCatching { Class.forName(it) }.isSuccess }

    @Synchronized
    private fun ensure(ctx: Context) {
        if (inited) return
        inited = true
        for (n in CLASS_NAMES) {
            try {
                val c = Class.forName(n)
                val m = c.methods.firstOrNull {
                    it.name == "getInstance" && it.parameterCount == 1 &&
                        Context::class.java.isAssignableFrom(it.parameterTypes[0])
                } ?: continue
                val inst = m.invoke(null, BydPermissionContext(ctx)) ?: continue
                holders.add(Holder(c, inst, c.simpleName))
            } catch (_: Throwable) {
                // 该车型没有这个设备类，继续试下一个
            }
        }
    }

    // ── 对外：设置 / 读取档位 ────────────────────────────────────────────────

    /** 设置座椅加热（heat=true）或通风（heat=false）档位；返回 SDK 原始返回码，null 表示失败 */
    fun setLevel(ctx: Context, cfg: HvacConfig, heat: Boolean, level: Int): Int? {
        ensure(ctx)
        if (holders.isEmpty()) {
            lastError = "未发现 BYD 座椅设备类（尝试过 ${CLASS_NAMES.joinToString { it.substringAfterLast('.') }}）"
            return null
        }
        val override = (if (heat) cfg.seatHeatSetMethod else cfg.seatVentSetMethod).trim()
        var last: String? = null
        for (h in holders) {
            val candidates = h.cls.methods
                .filter { m ->
                    if (override.isNotEmpty()) {
                        m.name == override
                    } else {
                        m.name.startsWith("set") && matchesKeyword(m.name, heat)
                    }
                }
                .filter { m ->
                    if (override.isNotEmpty()) true else sideMatches(m.name, cfg.seatSide)
                }
                .sortedBy { m ->
                    // 名字里明确带主驾/副驾的最优先，其次是通用名；参数少的优先
                    val sideScore = if (sideWordPresent(m.name)) 0 else 1
                    sideScore * 10 + m.parameterCount
                }
            for (m in candidates) {
                val args = buildArgs(m, cfg, level) ?: continue
                try {
                    val ret = m.invoke(h.dev, *args)
                    lastError = null
                    lastMethod = "${h.simple}.${m.name}(${m.parameterTypes.joinToString(",") { it.simpleName }})"
                    return (ret as? Int) ?: 0
                } catch (t: Throwable) {
                    last = "${m.name}: ${describe(t)}"
                }
            }
        }
        lastError = last ?: (if (override.isNotEmpty()) "未找到方法 $override" else "未找到匹配的座椅加热/通风 setter")
        return null
    }

    /** 读取当前档位；读不到返回 null（调用方自行用本地缓存） */
    fun readLevel(ctx: Context, cfg: HvacConfig, heat: Boolean): Int? {
        ensure(ctx)
        for (h in holders) {
            val candidates = h.cls.methods
                .filter { m ->
                    m.name.startsWith("get") && matchesKeyword(m.name, heat) && sideMatches(m.name, cfg.seatSide)
                }
                .sortedBy { m -> if (sideWordPresent(m.name)) 0 else 1 }
            for (m in candidates) {
                if (m.parameterCount > 1) continue
                if (m.parameterTypes.any { it != Int::class.javaPrimitiveType && it != Integer::class.java }) continue
                try {
                    val args: Array<Any> = if (m.parameterCount == 0) emptyArray() else arrayOf(cfg.seatValue as Any)
                    val ret = (m.invoke(h.dev, *args) as? Int) ?: continue
                    if (ret in 0..cfg.seatMaxLevel) return ret
                } catch (_: Throwable) {
                }
            }
        }
        return null
    }

    /** 调试用：列出所有含 seat / heat / vent 关键字的候选方法，便于真机核对 */
    fun dumpMethods(ctx: Context): List<String> {
        ensure(ctx)
        val out = mutableListOf<String>()
        for (h in holders) {
            for (m in h.cls.methods) {
                val n = m.name.lowercase()
                if ("seat" in n || "heat" in n || "ventil" in n) {
                    val ps = m.parameterTypes.joinToString(",") { it.simpleName }
                    out.add("${h.simple}.${m.name}($ps)")
                }
            }
        }
        return out.distinct().sorted()
    }

    // ── 内部 ────────────────────────────────────────────────────────────────

    private fun matchesKeyword(name: String, heat: Boolean): Boolean {
        val n = name.lowercase()
        return if (heat) {
            "heat" in n && "steer" !in n && "mirror" !in n && "defrost" !in n
        } else {
            ("ventil" in n || "vent" in n) && "steer" !in n && "mirror" !in n
        }
    }

    private fun sideWordPresent(name: String): Boolean {
        val n = name.lowercase()
        return "driver" in n || "passenger" in n || "left" in n || "right" in n || "main" in n || "copilot" in n
    }

    private fun sideMatches(name: String, seatSide: Int): Boolean {
        val n = name.lowercase()
        val driver = "driver" in n || "left" in n || "main" in n
        val passenger = "passenger" in n || "right" in n || "copilot" in n
        if (seatSide == 0 && passenger) return false
        if (seatSide == 1 && driver) return false
        return true
    }

    private fun buildArgs(m: Method, cfg: HvacConfig, level: Int): Array<Any>? {
        val n = m.parameterCount
        if (m.parameterTypes.any { it != Int::class.javaPrimitiveType && it != Integer::class.java }) return null
        val style = when (cfg.seatParamStyle) {
            SeatParamStyle.AUTO -> when (n) {
                1 -> SeatParamStyle.LEVEL_ONLY
                2 -> SeatParamStyle.SEAT_LEVEL
                else -> SeatParamStyle.SEAT_LEVEL_SOURCE
            }
            else -> cfg.seatParamStyle
        }
        val list: List<Int> = when (style) {
            SeatParamStyle.LEVEL_ONLY -> listOf(level)
            SeatParamStyle.SEAT_LEVEL -> listOf(cfg.seatValue, level)
            SeatParamStyle.LEVEL_SEAT -> listOf(level, cfg.seatValue)
            SeatParamStyle.SEAT_LEVEL_SOURCE -> listOf(cfg.seatValue, level, cfg.source)
            SeatParamStyle.AUTO -> return null
        }
        if (list.size != n) return null
        return Array(n) { list[it] as Any }
    }

    private fun describe(t: Throwable): String {
        val real = (t as? InvocationTargetException)?.targetException ?: t
        return "${real.javaClass.simpleName}: ${real.message ?: "无消息"}"
    }
}