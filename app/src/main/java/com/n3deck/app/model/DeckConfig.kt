package com.n3deck.app.model

import org.json.JSONArray
import org.json.JSONObject

enum class KnobMode(val label: String, val short: String, val hint: String) {
    NONE("未设置", "未设", "不响应旋转"),
    VOLUME("音量调节", "音量", "顺时针调大 · 逆时针调小"),
    BRIGHTNESS("屏幕亮度", "亮度", "顺时针变亮 · 逆时针变暗"),
    SCROLL("上下滚动", "滚动", "顺时针向下滚 · 逆时针向上滚"),
    MEDIA_SWITCH("切歌", "切歌", "顺时针下一曲 · 逆时针上一曲"),
    PAGE_SWITCH("切换页面", "翻页", "顺时针下一页 · 逆时针上一页"),
    AC_TEMP("空调温度", "温度", "顺时针升温 · 逆时针降温"),
    AC_FAN("空调风量", "风量", "顺时针加大 · 逆时针减小"),
    CUSTOM("自定义动作", "自定义", "顺 / 逆时针分别执行任意动作")
}

data class KnobBinding(
    var mode: KnobMode = KnobMode.NONE,
    /** VOLUME 模式使用的音频流 */
    var arg: String = "music",
    /** BRIGHTNESS 模式每格亮度百分比 */
    var step: Int = 5,
    /** 按下旋钮时执行的动作 */
    var press: Action = Action.NONE,
    /** CUSTOM 模式：顺时针旋转执行 */
    var cw: Action = Action.NONE,
    /** CUSTOM 模式：逆时针旋转执行 */
    var ccw: Action = Action.NONE
) {
    fun copyDeep(): KnobBinding = copy(press = press, cw = cw, ccw = ccw)

    fun toJson(): JSONObject = JSONObject()
        .put("mode", mode.name)
        .put("arg", arg)
        .put("step", step)
        .put("press", press.toJson())
        .put("cw", cw.toJson())
        .put("ccw", ccw.toJson())

    companion object {
        fun fromJson(o: JSONObject?): KnobBinding {
            if (o == null) return KnobBinding()
            val mode = runCatching { KnobMode.valueOf(o.optString("mode", "NONE")) }
                .getOrDefault(KnobMode.NONE)
            return KnobBinding(
                mode = mode,
                arg = o.optString("arg", "music").ifEmpty { "music" },
                step = o.optInt("step", 5).let { if (it in 1..50) it else 5 },
                press = Action.fromJson(o.optJSONObject("press")),
                cw = Action.fromJson(o.optJSONObject("cw")),
                ccw = Action.fromJson(o.optJSONObject("ccw"))
            )
        }
    }
}

/**
 * 整机映射配置：
 *  - pages：3 页 × 6 个 LCD 键（每页可独立配置）
 *  - buttons：3 个底部无屏按键（全局共享）
 *  - knobs：3 个旋钮（0=左下，1=右下，2=顶部大旋钮，全局共享）
 */
class DeckConfig(
    var pages: MutableList<MutableList<Action>>,
    var buttons: MutableList<Action>,
    var knobs: MutableList<KnobBinding>,
    var currentPage: Int = 0,
    var brightness: Int = 70,
    /** LCD 图标发送前的顺时针旋转角度：0 / 90 / 180 / 270 */
    var rotation: Int = 90,
    /** 车机空调（比亚迪 DiLink）与广播参数 */
    var hvac: HvacConfig = HvacConfig()
) {

    fun toJson(): JSONObject {
        val pagesArr = JSONArray()
        for (page in pages) {
            val arr = JSONArray()
            for (a in page) arr.put(a.toJson())
            pagesArr.put(arr)
        }
        val buttonsArr = JSONArray()
        for (a in buttons) buttonsArr.put(a.toJson())
        val knobsArr = JSONArray()
        for (k in knobs) knobsArr.put(k.toJson())
        return JSONObject()
            .put("version", 1)
            .put("currentPage", currentPage)
            .put("brightness", brightness)
            .put("rotation", rotation)
            .put("pages", pagesArr)
            .put("buttons", buttonsArr)
            .put("knobs", knobsArr)
            .put("hvac", hvac.toJson())
    }

    companion object {
        const val PAGE_COUNT = 3
        const val LCD_KEYS = 6
        const val BUTTON_COUNT = 3
        const val KNOB_COUNT = 3
        val ROTATIONS = listOf(0, 90, 180, 270)

        fun fromJson(o: JSONObject?): DeckConfig {
            val def = default()
            if (o == null) return def

            val pages = mutableListOf<MutableList<Action>>()
            val pagesArr = o.optJSONArray("pages")
            for (p in 0 until PAGE_COUNT) {
                val page = mutableListOf<Action>()
                val arr = pagesArr?.optJSONArray(p)
                for (k in 0 until LCD_KEYS) {
                    page.add(Action.fromJson(arr?.optJSONObject(k)))
                }
                pages.add(page)
            }

            val buttons = mutableListOf<Action>()
            val buttonsArr = o.optJSONArray("buttons")
            for (i in 0 until BUTTON_COUNT) {
                buttons.add(Action.fromJson(buttonsArr?.optJSONObject(i)))
            }

            val knobs = mutableListOf<KnobBinding>()
            val knobsArr = o.optJSONArray("knobs")
            for (i in 0 until KNOB_COUNT) {
                knobs.add(KnobBinding.fromJson(knobsArr?.optJSONObject(i)))
            }

            val rot = o.optInt("rotation", 90).let { r -> ROTATIONS.minByOrNull { kotlin.math.abs(it - r) } ?: 90 }
            return DeckConfig(
                pages = pages,
                buttons = buttons,
                knobs = knobs,
                currentPage = o.optInt("currentPage", 0).coerceIn(0, PAGE_COUNT - 1),
                brightness = o.optInt("brightness", 70).coerceIn(0, 100),
                rotation = rot,
                hvac = HvacConfig.fromJson(o.optJSONObject("hvac"))
            )
        }

        fun default(): DeckConfig {
            val page1 = mutableListOf(
                Action(ActionType.BACK),
                Action(ActionType.HOME),
                Action(ActionType.RECENTS),
                Action(ActionType.NOTIFICATIONS),
                Action(ActionType.SEAT_HEAT_CYCLE),
                Action(ActionType.SEAT_VENT_CYCLE)
            )
            val page2 = mutableListOf(
                Action(ActionType.MEDIA_PREV),
                Action(ActionType.MEDIA_PLAY_PAUSE),
                Action(ActionType.MEDIA_NEXT),
                Action(ActionType.VOLUME_DOWN, arg = "music", step = 1),
                Action(ActionType.VOLUME_UP, arg = "music", step = 1),
                Action(ActionType.OPEN_CAMERA)
            )
            val page3 = mutableListOf(
                Action(ActionType.QUICK_SETTINGS),
                Action(ActionType.LOCK_SCREEN),
                Action(ActionType.ROTATION_TOGGLE),
                Action(ActionType.SWIPE_DOWN),
                Action(ActionType.SWIPE_UP),
                Action(ActionType.OPEN_WIFI_SETTINGS)
            )
            val buttons = mutableListOf(
                Action(ActionType.VOLUME_DOWN, arg = "music", step = 1),
                Action(ActionType.MEDIA_PLAY_PAUSE),
                Action(ActionType.VOLUME_UP, arg = "music", step = 1)
            )
            val knobs = mutableListOf(
                KnobBinding(
                    mode = KnobMode.AC_TEMP,
                    press = Action(ActionType.AC_MODE_TOGGLE)
                ),
                KnobBinding(mode = KnobMode.VOLUME, arg = "music", press = Action(ActionType.MEDIA_PLAY_PAUSE)),
                KnobBinding(mode = KnobMode.AC_FAN)
            )
            return DeckConfig(
                pages = mutableListOf(page1, page2, page3),
                buttons = buttons,
                knobs = knobs
            )
        }
    }
}