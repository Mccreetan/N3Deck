package com.n3deck.app.actions

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Path
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * 只做三件事的无障碍服务：
 *  1. performGlobalAction：返回 / 主屏 / 最近任务 / 通知栏 / 快捷设置 / 锁屏 / 截屏
 *  2. dispatchGesture：上滑、下滑、左滑、右滑
 * 不读取屏幕内容，也不监听界面事件。
 */
class N3AccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // 故意留空：本应用不需要读取屏幕内容
    }

    override fun onInterrupt() {
    }

    override fun onUnbind(intent: Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    /**
     * 在屏幕中央执行一次滑动手势。
     * @param direction 0=上滑 1=下滑 2=左滑 3=右滑
     */
    fun dispatchSwipe(direction: Int): Boolean {
        return try {
            val dm = resources.displayMetrics
            val w = dm.widthPixels.toFloat()
            val h = dm.heightPixels.toFloat()
            val cx = w / 2f
            val cy = h / 2f
            val vx = w * 0.32f
            val vy = h * 0.22f
            val sx: Float
            val sy: Float
            val ex: Float
            val ey: Float
            when (direction) {
                0 -> { sx = cx; sy = cy + vy; ex = cx; ey = cy - vy }
                1 -> { sx = cx; sy = cy - vy; ex = cx; ey = cy + vy }
                2 -> { sx = cx + vx; sy = cy; ex = cx - vx; ey = cy }
                else -> { sx = cx - vx; sy = cy; ex = cx + vx; ey = cy }
            }
            val path = Path().apply {
                moveTo(sx, sy)
                lineTo(ex, ey)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0, 260)
            val gesture = GestureDescription.Builder().addStroke(stroke).build()
            dispatchGesture(gesture, null, null)
        } catch (t: Throwable) {
            false
        }
    }

    companion object {
        @Volatile
        var instance: N3AccessibilityService? = null
            private set

        fun isEnabled(ctx: Context): Boolean {
            val expected = ComponentName(ctx, N3AccessibilityService::class.java)
            val enabled = Settings.Secure.getString(
                ctx.contentResolver,
                Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
            ) ?: return false
            return enabled.split(':').any { ComponentName.unflattenFromString(it) == expected }
        }
    }
}