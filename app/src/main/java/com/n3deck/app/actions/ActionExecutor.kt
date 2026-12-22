package com.n3deck.app.actions

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.media.AudioManager
import android.media.session.MediaSessionManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.provider.Settings
import android.view.KeyEvent
import android.widget.Toast
import com.n3deck.app.N3Service
import com.n3deck.app.byd.HvacController
import com.n3deck.app.data.ConfigStore
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionType
import com.n3deck.app.model.HvacConfig

/**
 * 把按键 / 旋钮绑定的动作落到 Android 系统上。
 * 所有能力都基于"未 root"环境下可用的公开 API：
 *  - 无障碍服务：全局导航、截屏、滑动
 *  - MediaSessionManager / AudioManager：媒体键、音量
 *  - WRITE_SETTINGS：屏幕亮度、旋转锁定
 *  - CameraManager：手电筒
 *  - PackageManager / Intent：启动应用与系统设置页
 */
object ActionExecutor {

    private val main = Handler(Looper.getMainLooper())

    @Volatile
    private var torchOn = false

    fun execute(ctx: Context, action: Action, hvac: HvacConfig? = null) {
        val app = ctx.applicationContext
        val acCfg = hvac ?: hvacConfig(app)
        try {
            when (action.type) {
                ActionType.NONE, ActionType.PAGE_NEXT, ActionType.PAGE_PREV -> Unit

                ActionType.BACK -> global(app, AccessibilityService.GLOBAL_ACTION_BACK)
                ActionType.HOME -> global(app, AccessibilityService.GLOBAL_ACTION_HOME)
                ActionType.RECENTS -> global(app, AccessibilityService.GLOBAL_ACTION_RECENTS)
                ActionType.NOTIFICATIONS -> global(app, AccessibilityService.GLOBAL_ACTION_NOTIFICATIONS)
                ActionType.QUICK_SETTINGS -> global(app, AccessibilityService.GLOBAL_ACTION_QUICK_SETTINGS)
                ActionType.LOCK_SCREEN -> if (Build.VERSION.SDK_INT >= 28) {
                    global(app, AccessibilityService.GLOBAL_ACTION_LOCK_SCREEN)
                } else {
                    toast(app, "锁屏需要 Android 9 及以上")
                }
                ActionType.SCREENSHOT -> if (Build.VERSION.SDK_INT >= 28) {
                    global(app, AccessibilityService.GLOBAL_ACTION_TAKE_SCREENSHOT)
                } else {
                    toast(app, "截屏需要 Android 9 及以上")
                }

                ActionType.SWIPE_UP -> swipe(app, 0)
                ActionType.SWIPE_DOWN -> swipe(app, 1)
                ActionType.SWIPE_LEFT -> swipe(app, 2)
                ActionType.SWIPE_RIGHT -> swipe(app, 3)

                ActionType.MEDIA_PLAY_PAUSE -> mediaKey(app, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE)
                ActionType.MEDIA_NEXT -> mediaKey(app, KeyEvent.KEYCODE_MEDIA_NEXT)
                ActionType.MEDIA_PREV -> mediaKey(app, KeyEvent.KEYCODE_MEDIA_PREVIOUS)

                ActionType.VOLUME_UP -> adjustVolume(app, action.arg, action.step.takeIf { it > 0 } ?: 1)
                ActionType.VOLUME_DOWN -> adjustVolume(app, action.arg, -(action.step.takeIf { it > 0 } ?: 1))

                ActionType.BRIGHTNESS_UP -> adjustBrightness(app, action.step.takeIf { it > 0 } ?: 5)
                ActionType.BRIGHTNESS_DOWN -> adjustBrightness(app, -(action.step.takeIf { it > 0 } ?: 5))

                ActionType.FLASHLIGHT -> toggleTorch(app)
                ActionType.ROTATION_TOGGLE -> toggleRotation(app)

                ActionType.OPEN_APP -> openApp(app, action.arg)
                ActionType.OPEN_CAMERA -> startIntent(
                    app, Intent(MediaStore.INTENT_ACTION_STILL_IMAGE_CAMERA), "相机"
                )
                ActionType.OPEN_WIFI_SETTINGS -> startIntent(
                    app, Intent(Settings.ACTION_WIFI_SETTINGS), "WLAN 设置"
                )
                ActionType.OPEN_BLUETOOTH_SETTINGS -> startIntent(
                    app, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "蓝牙设置"
                )
                ActionType.OPEN_DISPLAY_SETTINGS -> startIntent(
                    app, Intent(Settings.ACTION_DISPLAY_SETTINGS), "显示设置"
                )
                ActionType.OPEN_SOUND_SETTINGS -> startIntent(
                    app, Intent(Settings.ACTION_SOUND_SETTINGS), "声音设置"
                )

                ActionType.AC_POWER_TOGGLE -> HvacController.togglePower(app, acCfg)
                ActionType.AC_TEMP_UP -> HvacController.nudgeTemp(app, acCfg, 1)
                ActionType.AC_TEMP_DOWN -> HvacController.nudgeTemp(app, acCfg, -1)
                ActionType.AC_FAN_UP -> HvacController.nudgeFan(app, acCfg, 1)
                ActionType.AC_FAN_DOWN -> HvacController.nudgeFan(app, acCfg, -1)
                ActionType.AC_MODE_TOGGLE -> HvacController.toggleAcMode(app, acCfg)
                ActionType.SEAT_HEAT_CYCLE -> HvacController.seatCycle(app, acCfg, heat = true)
                ActionType.SEAT_HEAT_UP -> HvacController.seatStep(app, acCfg, heat = true, delta = 1)
                ActionType.SEAT_HEAT_DOWN -> HvacController.seatStep(app, acCfg, heat = true, delta = -1)
                ActionType.SEAT_VENT_CYCLE -> HvacController.seatCycle(app, acCfg, heat = false)
                ActionType.SEAT_VENT_UP -> HvacController.seatStep(app, acCfg, heat = false, delta = 1)
                ActionType.SEAT_VENT_DOWN -> HvacController.seatStep(app, acCfg, heat = false, delta = -1)

                ActionType.SEND_BROADCAST -> {
                    if (!BroadcastSender.send(app, action)) {
                        toast(app, "广播未发送：请检查 action 是否已填写")
                    }
                }
            }
        } catch (t: Throwable) {
            N3Service.log("ACTION", "执行 ${action.type} 失败：${t.message}")
        }
    }

    // ── 无障碍相关 ───────────────────────────────────────────────────────────

    private fun requireAccessibility(ctx: Context): N3AccessibilityService? {
        val svc = N3AccessibilityService.instance
        if (svc == null) {
            toast(ctx, "请先在「N3 控制台」中开启无障碍服务")
            N3Service.log("ACTION", "无障碍服务未开启，无法执行系统级动作")
        }
        return svc
    }

    private fun global(ctx: Context, action: Int) {
        val svc = requireAccessibility(ctx) ?: return
        try {
            if (!svc.performGlobalAction(action)) {
                toast(ctx, "系统未执行该操作（请确认无障碍服务已开启）")
                N3Service.log("ACTION", "performGlobalAction($action) 返回 false")
            }
        } catch (t: Throwable) {
            N3Service.log("ACTION", "performGlobalAction($action) 异常：${t.message}")
        }
    }

    private fun swipe(ctx: Context, direction: Int) {
        val svc = requireAccessibility(ctx) ?: return
        if (!svc.dispatchSwipe(direction)) {
            toast(ctx, "滑动手势发送失败，请重新开启无障碍服务")
        }
    }

    // ── 媒体 ─────────────────────────────────────────────────────────────────

    fun mediaKey(ctx: Context, keyCode: Int) {
        val down = KeyEvent(KeyEvent.ACTION_DOWN, keyCode)
        val up = KeyEvent(KeyEvent.ACTION_UP, keyCode)

        var dispatched = false
        try {
            val msm = ctx.getSystemService(Context.MEDIA_SESSION_SERVICE) as? MediaSessionManager
            if (msm != null && N3NotificationListener.isEnabled(ctx)) {
                val component = ComponentName(ctx, N3NotificationListener::class.java)
                val sessions = msm.getActiveSessions(component)
                val session = sessions.firstOrNull {
                    val state = it.playbackState
                    state != null && state.state != android.media.session.PlaybackState.STATE_NONE
                } ?: sessions.firstOrNull()
                if (session != null) {
                    session.dispatchMediaButtonEvent(down)
                    session.dispatchMediaButtonEvent(up)
                    dispatched = true
                }
            }
        } catch (t: Throwable) {
            N3Service.log("MEDIA", "MediaSession 派发失败：${t.message}")
        }

        if (!dispatched) {
            try {
                val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
                am.dispatchMediaKeyEvent(down)
                am.dispatchMediaKeyEvent(up)
            } catch (t: Throwable) {
                N3Service.log("MEDIA", "AudioManager 派发失败：${t.message}")
            }
        }
    }

    fun adjustVolume(ctx: Context, streamKey: String, steps: Int) {
        if (steps == 0) return
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as? AudioManager ?: return
        val stream = when (streamKey) {
            "ring" -> AudioManager.STREAM_RING
            "notification" -> AudioManager.STREAM_NOTIFICATION
            "alarm" -> AudioManager.STREAM_ALARM
            "call" -> AudioManager.STREAM_VOICE_CALL
            else -> AudioManager.STREAM_MUSIC
        }
        val direction = if (steps > 0) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER
        repeat(kotlin.math.abs(steps).coerceAtMost(20)) {
            runCatching { am.adjustStreamVolume(stream, direction, AudioManager.FLAG_SHOW_UI) }
        }
    }

    // ── 亮度 / 旋转（WRITE_SETTINGS） ─────────────────────────────────────────

    fun adjustBrightness(ctx: Context, deltaPercent: Int) {
        if (!Settings.System.canWrite(ctx)) {
            toast(ctx, "请先在「N3 控制台」中开启「修改系统设置」权限")
            N3Service.log("ACTION", "亮度调节失败：未授予 WRITE_SETTINGS")
            return
        }
        try {
            val cr = ctx.contentResolver
            val current = Settings.System.getInt(cr, Settings.System.SCREEN_BRIGHTNESS, 128)
            var delta = (deltaPercent / 100f * 255f).toInt()
            if (delta == 0) delta = if (deltaPercent > 0) 1 else -1
            val next = (current + delta).coerceIn(1, 255)
            runCatching {
                Settings.System.putInt(
                    cr,
                    Settings.System.SCREEN_BRIGHTNESS_MODE,
                    Settings.System.SCREEN_BRIGHTNESS_MODE_MANUAL
                )
            }
            Settings.System.putInt(cr, Settings.System.SCREEN_BRIGHTNESS, next)
        } catch (t: Throwable) {
            N3Service.log("ACTION", "调节亮度失败：${t.message}")
        }
    }

    private fun toggleRotation(ctx: Context) {
        if (!Settings.System.canWrite(ctx)) {
            toast(ctx, "请先在「N3 控制台」中开启「修改系统设置」权限")
            return
        }
        try {
            val cr = ctx.contentResolver
            val current = Settings.System.getInt(cr, Settings.System.ACCELEROMETER_ROTATION, 0)
            val next = if (current == 1) 0 else 1
            Settings.System.putInt(cr, Settings.System.ACCELEROMETER_ROTATION, next)
            toast(ctx, if (next == 1) "已开启自动旋转" else "已锁定当前方向")
        } catch (t: Throwable) {
            N3Service.log("ACTION", "切换旋转失败：${t.message}")
        }
    }

    // ── 手电筒 ───────────────────────────────────────────────────────────────

    private fun toggleTorch(ctx: Context) {
        val cm = ctx.getSystemService(Context.CAMERA_SERVICE) as? CameraManager ?: return
        val cameraId = try {
            cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            }
        } catch (t: Throwable) {
            null
        }
        if (cameraId == null) {
            toast(ctx, "未找到可用的闪光灯")
            return
        }
        val next = !torchOn
        try {
            cm.setTorchMode(cameraId, next)
            torchOn = next
        } catch (t: Throwable) {
            toast(ctx, "手电筒不可用（可能被相机占用）")
            N3Service.log("ACTION", "手电筒切换失败：${t.message}")
        }
    }

    // ── 启动应用 / 设置页 ────────────────────────────────────────────────────

    private fun openApp(ctx: Context, pkg: String) {
        if (pkg.isEmpty()) {
            toast(ctx, "尚未选择应用，请点击按键重新设置")
            return
        }
        val intent = ctx.packageManager.getLaunchIntentForPackage(pkg)
        if (intent == null) {
            toast(ctx, "应用未安装或没有启动入口：$pkg")
            return
        }
        intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        startIntent(ctx, intent, "应用")
    }

    private fun startIntent(ctx: Context, intent: Intent, what: String) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        try {
            // 无障碍服务由系统绑定，从它启动 Activity 的成功率更高
            val svc = N3AccessibilityService.instance
            if (svc != null) svc.startActivity(intent) else ctx.startActivity(intent)
        } catch (t: Throwable) {
            toast(ctx, "无法打开${what}，请在权限检查中开启「悬浮窗」权限后重试")
            N3Service.log("ACTION", "打开${what}失败：${t.message}")
        }
    }

    private fun hvacConfig(ctx: Context): HvacConfig = runCatching {
        ConfigStore(ctx).loadConfig().hvac
    }.getOrDefault(HvacConfig())

    private fun toast(ctx: Context, msg: String) {
        main.post {
            runCatching { Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show() }
        }
    }
}