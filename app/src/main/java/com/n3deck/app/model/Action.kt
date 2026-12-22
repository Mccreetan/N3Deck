package com.n3deck.app.model

import android.content.Context
import org.json.JSONObject

enum class ActionCategory(val label: String) {
    BASIC("基础"),
    NAV("系统导航"),
    MEDIA("媒体与音量"),
    DEVICE("设备控制"),
    HVAC("车机空调"),
    SIGNAL("广播信号"),
    APP("应用与设置"),
    DECK("控制台")
}

/**
 * 所有可绑定到按键 / 旋钮上的动作。
 * glyph 会作为默认图标绘制在 N3 的 LCD 键上（应用类动作会优先显示应用图标）。
 */
enum class ActionType(
    val label: String,
    val short: String,
    val glyph: String,
    val category: ActionCategory
) {
    NONE("未设置", "未设", "＋", ActionCategory.BASIC),

    BACK("返回", "返回", "↩", ActionCategory.NAV),
    HOME("主屏幕", "主屏", "🏠", ActionCategory.NAV),
    RECENTS("最近任务", "最近", "☰", ActionCategory.NAV),
    NOTIFICATIONS("下拉通知栏", "通知", "🔔", ActionCategory.NAV),
    QUICK_SETTINGS("快捷设置面板", "快捷", "⚙", ActionCategory.NAV),
    LOCK_SCREEN("锁定屏幕", "锁屏", "🔒", ActionCategory.NAV),
    SCREENSHOT("截取屏幕", "截屏", "📸", ActionCategory.NAV),
    SWIPE_UP("向上滑动（内容向下滚）", "上滑", "↑", ActionCategory.NAV),
    SWIPE_DOWN("向下滑动（内容向上滚）", "下滑", "↓", ActionCategory.NAV),
    SWIPE_LEFT("向左滑动", "左滑", "←", ActionCategory.NAV),
    SWIPE_RIGHT("向右滑动", "右滑", "→", ActionCategory.NAV),

    MEDIA_PLAY_PAUSE("播放 / 暂停", "播放", "⏯", ActionCategory.MEDIA),
    MEDIA_NEXT("下一曲", "下曲", "⏭", ActionCategory.MEDIA),
    MEDIA_PREV("上一曲", "上曲", "⏮", ActionCategory.MEDIA),
    VOLUME_UP("音量 +", "音量+", "🔊", ActionCategory.MEDIA),
    VOLUME_DOWN("音量 -", "音量-", "🔉", ActionCategory.MEDIA),

    BRIGHTNESS_UP("屏幕亮度 +", "亮度+", "🔆", ActionCategory.DEVICE),
    BRIGHTNESS_DOWN("屏幕亮度 -", "亮度-", "🔅", ActionCategory.DEVICE),
    FLASHLIGHT("手电筒开关", "手电", "🔦", ActionCategory.DEVICE),
    ROTATION_TOGGLE("自动旋转 / 方向锁定切换", "旋转", "🔄", ActionCategory.DEVICE),

    OPEN_APP("打开指定应用", "应用", "📱", ActionCategory.APP),
    OPEN_CAMERA("打开相机", "相机", "📷", ActionCategory.APP),
    OPEN_WIFI_SETTINGS("打开 WLAN 设置", "WLAN", "📶", ActionCategory.APP),
    OPEN_BLUETOOTH_SETTINGS("打开蓝牙设置", "蓝牙", "🔵", ActionCategory.APP),
    OPEN_DISPLAY_SETTINGS("打开显示设置", "显示", "🖥", ActionCategory.APP),
    OPEN_SOUND_SETTINGS("打开声音设置", "声音", "🎚", ActionCategory.APP),

    AC_POWER_TOGGLE("空调开 / 关", "空调", "❄", ActionCategory.HVAC),
    AC_TEMP_UP("空调温度 +", "温度+", "🌡", ActionCategory.HVAC),
    AC_TEMP_DOWN("空调温度 -", "温度-", "🌡", ActionCategory.HVAC),
    AC_FAN_UP("空调风量 +", "风量+", "🌀", ActionCategory.HVAC),
    AC_FAN_DOWN("空调风量 -", "风量-", "🌀", ActionCategory.HVAC),
    AC_MODE_TOGGLE("制冷 / 制热切换", "冷热", "☀", ActionCategory.HVAC),
    SEAT_HEAT_CYCLE("座椅加热 开关 / 切档", "加热", "♨", ActionCategory.HVAC),
    SEAT_HEAT_UP("座椅加热 档位 +", "加热+", "♨", ActionCategory.HVAC),
    SEAT_HEAT_DOWN("座椅加热 档位 -", "加热-", "♨", ActionCategory.HVAC),
    SEAT_VENT_CYCLE("座椅通风 开关 / 切档", "通风", "💨", ActionCategory.HVAC),
    SEAT_VENT_UP("座椅通风 档位 +", "通风+", "💨", ActionCategory.HVAC),
    SEAT_VENT_DOWN("座椅通风 档位 -", "通风-", "💨", ActionCategory.HVAC),

    SEND_BROADCAST("发送广播（自定义 Intent）", "广播", "📡", ActionCategory.SIGNAL),

    PAGE_NEXT("切换到下一页", "下页", "▶", ActionCategory.DECK),
    PAGE_PREV("切换到上一页", "上页", "◀", ActionCategory.DECK)
}

data class Action(
    val type: ActionType = ActionType.NONE,
    /** OPEN_APP：包名；音量动作：音频流（music/ring/notification/alarm/call）；SEND_BROADCAST：广播 action */
    val arg: String = "",
    /** 音量动作：每次增减的档数（默认 1）；亮度动作：百分比步长（默认 5） */
    val step: Int = 0,
    /** SEND_BROADCAST：extras 描述，每行一个 key:类型=值 */
    val extras: String = "",
    /** SEND_BROADCAST：可选目标，pkg 或 pkg/.Cls，留空表示普通广播 */
    val target: String = ""
) {

    fun toJson(): JSONObject = JSONObject()
        .put("type", type.name)
        .put("arg", arg)
        .put("step", step)
        .put("extras", extras)
        .put("target", target)

    /** LCD 键上显示的短标签 */
    fun tileLabel(ctx: Context): String {
        if (type == ActionType.OPEN_APP) {
            if (arg.isEmpty()) return type.short
            val name = appLabel(ctx, arg)
            return if (name.length > 5) name.substring(0, 5) else name
        }
        return type.short
    }

    /** 设置界面里显示的一行完整描述 */
    fun describe(ctx: Context): String = when (type) {
        ActionType.NONE -> "未设置"
        ActionType.OPEN_APP -> if (arg.isEmpty()) "打开应用（未选择）" else "打开「${appLabel(ctx, arg)}」"
        ActionType.VOLUME_UP, ActionType.VOLUME_DOWN ->
            "${type.label} · ${streamLabel(arg)} · 每次 ${step.coerceAtLeast(1)} 档"
        ActionType.BRIGHTNESS_UP, ActionType.BRIGHTNESS_DOWN ->
            "${type.label} · 每次 ${step.takeIf { it > 0 } ?: 5}%"
        ActionType.SWIPE_UP, ActionType.SWIPE_DOWN, ActionType.SWIPE_LEFT, ActionType.SWIPE_RIGHT ->
            type.label.substringBefore("（")
        ActionType.SEND_BROADCAST -> when {
            arg.isEmpty() -> "发送广播（未填写 action）"
            extras.isNotBlank() -> "广播 $arg（${extras.lines().count { it.isNotBlank() }} 个参数）"
            else -> "广播 $arg"
        }
        ActionType.AC_TEMP_UP, ActionType.AC_TEMP_DOWN,
        ActionType.AC_FAN_UP, ActionType.AC_FAN_DOWN, ActionType.AC_POWER_TOGGLE,
        ActionType.AC_MODE_TOGGLE,
        ActionType.SEAT_HEAT_CYCLE, ActionType.SEAT_HEAT_UP, ActionType.SEAT_HEAT_DOWN,
        ActionType.SEAT_VENT_CYCLE, ActionType.SEAT_VENT_UP, ActionType.SEAT_VENT_DOWN ->
            "${type.label}（参数在「车机空调与广播」中设置）"
        else -> type.label
    }

    companion object {
        val NONE = Action(ActionType.NONE)

        fun fromJson(o: JSONObject?): Action {
            if (o == null) return NONE
            val type = runCatching { ActionType.valueOf(o.optString("type", "NONE")) }
                .getOrDefault(ActionType.NONE)
            return Action(
                type = type,
                arg = o.optString("arg", ""),
                step = o.optInt("step", 0),
                extras = o.optString("extras", ""),
                target = o.optString("target", "")
            )
        }
    }
}

fun appLabel(ctx: Context, pkg: String): String = runCatching {
    val pm = ctx.packageManager
    pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
}.getOrElse { pkg }

fun streamLabel(key: String): String = when (key) {
    "ring" -> "铃声"
    "notification" -> "通知"
    "alarm" -> "闹钟"
    "call" -> "通话"
    else -> "媒体"
}

val STREAM_KEYS = listOf(
    "music" to "媒体音量",
    "ring" to "铃声音量",
    "notification" to "通知音量",
    "alarm" to "闹钟音量"
)