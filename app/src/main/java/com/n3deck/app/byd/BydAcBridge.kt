package com.n3deck.app.byd

import android.content.Context
import java.lang.reflect.InvocationTargetException
import java.lang.reflect.Method

/**
 * 通过反射调用比亚迪车机的空调 OpenAPI：`android.hardware.bydauto.ac.BYDAutoAcDevice`。
 *
 * 之所以用反射而不是 compileOnly 依赖：
 *  - `bydauto-openapi.jar` 是各家车机 ROM 内部提供的，公开渠道只放出了 stub；
 *  - 用反射可以做到"没有该 SDK 的手机（比如原来插手机用的场景）也不会崩，只是提示不可用"。
 *
 * 官方 SDK 里几个方法名本身就是拼写错误（Temprature / Leve），不同年份的 ROM 有的修正了、
 * 有的没修正，所以这里对每个方法都准备了多个候选名。
 */
object BydAcBridge {

    private const val DEVICE_CLASS = "android.hardware.bydauto.ac.BYDAutoAcDevice"

    /** 温度单位：摄氏度（AC_TEMPERATUREUNIT_OC） */
    private const val UNIT_CELSIUS = 1

    @Volatile
    private var device: Any? = null

    @Volatile
    private var cls: Class<*>? = null

    @Volatile
    private var initError: String? = null

    @Volatile
    private var lastError: String? = null

    fun lastError(): String? = lastError

    /** 车机是否带 BYD 空调 SDK */
    fun isPresent(): Boolean = runCatching { Class.forName(DEVICE_CLASS) }.isSuccess

    fun statusLine(ctx: Context): String {
        if (!isPresent()) return "未发现 BYD 空调 SDK（android.hardware.bydauto.ac 不存在）"
        val dev = ensure(ctx)
        return if (dev == null) {
            "BYD 空调 SDK 存在，但 getInstance 失败：${initError ?: "未知原因"}"
        } else {
            val power = readPowerOn(ctx)
            val temp = readTemp(ctx, 1, 2)
            val fan = readFan(ctx)
            "BYD 空调 SDK 可用 · 开关=${power?.let { if (it) "开" else "关" } ?: "读取失败"}" +
                " · 主驾=${temp ?: "--"} · 风量=${fan ?: "--"}"
        }
    }

    @Synchronized
    fun ensure(ctx: Context): Any? {
        device?.let { return it }
        if (!isPresent()) return null
        return try {
            val c = Class.forName(DEVICE_CLASS)
            val m = c.methods.firstOrNull {
                it.name == "getInstance" && it.parameterCount == 1 &&
                    Context::class.java.isAssignableFrom(it.parameterTypes[0])
            } ?: throw NoSuchMethodException("getInstance(Context)")
            val instance = m.invoke(null, BydPermissionContext(ctx))
            cls = c
            device = instance
            instance
        } catch (t: Throwable) {
            initError = describe(t)
            null
        }
    }

    // ── 读取 ─────────────────────────────────────────────────────────────────

    fun readPowerOn(ctx: Context): Boolean? =
        call(ctx, 0, "getAcStartState")?.let { it != 0 }

    fun readTemp(ctx: Context, area: Int, scale: Int): Float? =
        call(ctx, 1, "getTemperature", "getTemprature", ints = intArrayOf(area))
            ?.takeIf { it > -100 }
            ?.let { it.toFloat() / scale.coerceAtLeast(1) }

    fun readFan(ctx: Context): Int? =
        call(ctx, 0, "getAcWindLevel", "getAcWindLeve")

    // ── 写入 ─────────────────────────────────────────────────────────────────

    /** 温度写入：value 已经按倍率编码过（24.0℃、scale=2 → 48） */
    fun setTemp(ctx: Context, area: Int, source: Int, value: Int): Int? =
        call(
            ctx, 4, "setAcTemprature", "setAcTemperature",
            ints = intArrayOf(area, value, source, UNIT_CELSIUS)
        )

    fun setFan(ctx: Context, source: Int, level: Int): Int? =
        call(ctx, 2, "setAcWindLeve", "setAcWindLevel", ints = intArrayOf(source, level))

    fun setPower(ctx: Context, source: Int, on: Boolean): Int? =
        if (on) call(ctx, 1, "start", ints = intArrayOf(source))
        else call(ctx, 1, "stop", ints = intArrayOf(source))

    // ── 反射调用核心 ─────────────────────────────────────────────────────────

    private fun call(
        ctx: Context,
        argc: Int,
        vararg names: String,
        ints: IntArray = IntArray(0)
    ): Int? {
        val dev = ensure(ctx) ?: return null
        val c = cls ?: return null
        return try {
            val m: Method = c.methods.firstOrNull {
                it.name in names && it.parameterCount == argc &&
                    it.parameterTypes.all { p -> p == Int::class.javaPrimitiveType || p == Integer::class.java }
            } ?: throw NoSuchMethodException("${names.first()}($argc 个 int)")
            val args = if (ints.isEmpty()) emptyArray() else Array<Any>(ints.size) { ints[it] as Any }
            val ret = m.invoke(dev, *args)
            lastError = null
            (ret as? Int) ?: 0
        } catch (t: Throwable) {
            lastError = describe(t)
            null
        }
    }

    private fun describe(t: Throwable): String {
        val real = (t as? InvocationTargetException)?.targetException ?: t
        return "${real.javaClass.simpleName}: ${real.message ?: "无消息"}"
    }
}
