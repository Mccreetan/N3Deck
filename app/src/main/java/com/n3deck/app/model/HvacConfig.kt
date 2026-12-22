package com.n3deck.app.model

import org.json.JSONObject

/**
 * 空调控制的后端选择。
 *
 * 比亚迪 DiLink 车机上，空调不是标准 Android API，而是由 `android.hardware.bydauto.ac.BYDAutoAcDevice`
 * 这套 BYD OpenAPI 提供（需要 BYDAUTO_AC_* 权限，普通应用默认拿不到签名权限，
 * 但该 SDK 的权限检查发生在客户端 Context 上，可用 ContextWrapper 绕过，
 * 参见 `BydPermissionContext`）。若某些车机版本没有该 SDK 或调用被拒，
 * 可退回到"发送广播"的方式，由用户自行填写车机实际响应的 action。
 */
enum class HvacBackend(val label: String, val desc: String) {
    AUTO("自动（优先 BYD SDK，失败退回广播）", "推荐：先试 BYD 空调 SDK，不可用时自动改用下面的广播模板"),
    BYD_SDK("仅 BYD 空调 SDK", "直接反射调用 BYDAutoAcDevice；无该 SDK 的车机会提示失败"),
    BROADCAST("仅发送广播", "完全按下面填写的 action / extras 模板发送广播"),
    LOG_ONLY("仅记录日志（不真正下发）", "演练模式：只把将要下发的参数写进日志，可先确认映射无误")
}

/**
 * 车机空调控制的全部参数。
 * 其中 tempScale / area / source 三个是典型的"因车型而异"的量，可在设置页里现场校准。
 */
class HvacConfig(
    var backend: HvacBackend = HvacBackend.AUTO,
    /** BYD SDK 的 setSource 参数：0 表示车机自身来源，个别车型需要 1/2 */
    var source: Int = 0,
    /** 温度区域：1=主驾，2=副驾，0=全车（部分车型用 12 表示双区同步） */
    var area: Int = 1,
    /** 温度值编码倍率：SDK 里温度是整数，×2 表示 0.5℃ 分辨率（24.0℃ → 48） */
    var tempScale: Int = 2,
    var tempMin: Float = 17f,
    var tempMax: Float = 33f,
    /** 每按一次 / 每转一格的温度步长（℃） */
    var tempStep: Float = 0.5f,
    var fanMin: Int = 0,
    var fanMax: Int = 7,
    /** 操作后是否弹 Toast 提示当前值 */
    var showToast: Boolean = true,
    // ── 广播后端模板，支持占位符 ${temp} ${tempRaw} ${level} ${delta} ${area} ${source} ──
    var bcTempUp: String = "",
    var bcTempDown: String = "",
    var bcFanUp: String = "",
    var bcFanDown: String = "",
    var bcPower: String = "",
    /** 广播 extras 模板，每行一个：key:类型=值，类型可省略（默认 str） */
    var bcExtras: String = ""
) {

    fun copyDeep(): HvacConfig = HvacConfig(
        backend = backend, source = source, area = area, tempScale = tempScale,
        tempMin = tempMin, tempMax = tempMax, tempStep = tempStep,
        fanMin = fanMin, fanMax = fanMax, showToast = showToast,
        bcTempUp = bcTempUp, bcTempDown = bcTempDown,
        bcFanUp = bcFanUp, bcFanDown = bcFanDown, bcPower = bcPower,
        bcExtras = bcExtras
    )

    fun toJson(): JSONObject = JSONObject()
        .put("backend", backend.name)
        .put("source", source)
        .put("area", area)
        .put("tempScale", tempScale)
        .put("tempMin", tempMin.toDouble())
        .put("tempMax", tempMax.toDouble())
        .put("tempStep", tempStep.toDouble())
        .put("fanMin", fanMin)
        .put("fanMax", fanMax)
        .put("showToast", showToast)
        .put("bcTempUp", bcTempUp)
        .put("bcTempDown", bcTempDown)
        .put("bcFanUp", bcFanUp)
        .put("bcFanDown", bcFanDown)
        .put("bcPower", bcPower)
        .put("bcExtras", bcExtras)

    companion object {
        val TEMP_SCALES = listOf(1, 2, 10)
        val TEMP_STEPS = listOf(0.5f, 1f)
        val AREAS = listOf(
            1 to "主驾（1）",
            2 to "副驾（2）",
            0 to "全车（0）",
            12 to "双区同步（12）"
        )

        fun fromJson(o: JSONObject?): HvacConfig {
            val def = HvacConfig()
            if (o == null) return def
            return HvacConfig(
                backend = runCatching { HvacBackend.valueOf(o.optString("backend", "AUTO")) }
                    .getOrDefault(HvacBackend.AUTO),
                source = o.optInt("source", def.source),
                area = o.optInt("area", def.area),
                tempScale = o.optInt("tempScale", def.tempScale).let { if (it in TEMP_SCALES) it else 2 },
                tempMin = o.optDouble("tempMin", def.tempMin.toDouble()).toFloat().coerceIn(10f, 35f),
                tempMax = o.optDouble("tempMax", def.tempMax.toDouble()).toFloat().coerceIn(10f, 35f),
                tempStep = o.optDouble("tempStep", def.tempStep.toDouble()).toFloat()
                    .let { if (it in TEMP_STEPS) it else 0.5f },
                fanMin = o.optInt("fanMin", def.fanMin).coerceIn(0, 7),
                fanMax = o.optInt("fanMax", def.fanMax).coerceIn(0, 7),
                showToast = o.optBoolean("showToast", true),
                bcTempUp = o.optString("bcTempUp", ""),
                bcTempDown = o.optString("bcTempDown", ""),
                bcFanUp = o.optString("bcFanUp", ""),
                bcFanDown = o.optString("bcFanDown", ""),
                bcPower = o.optString("bcPower", ""),
                bcExtras = o.optString("bcExtras", "")
            ).also {
                if (it.tempMin > it.tempMax) {
                    val t = it.tempMin
                    it.tempMin = it.tempMax
                    it.tempMax = t
                }
                if (it.fanMin > it.fanMax) {
                    val f = it.fanMin
                    it.fanMin = it.fanMax
                    it.fanMax = f
                }
            }
        }
    }
}
