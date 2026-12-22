package com.n3deck.app.ui

import android.os.Build
import android.widget.GridLayout
import android.widget.LinearLayout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowLooper

/**
 * 启动冒烟测试：真正把 MainActivity / DebugActivity 走一遍 onCreate → onResume → onStart，
 * 用来保证"装到手机上点开就闪退"这类问题在提交前就被发现（布局膨胀、findViewById 为空、
 * 主题不匹配、前台服务启动异常等都会在这里炸出来）。
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [Build.VERSION_CODES.UPSIDE_DOWN_CAKE])
class ActivityLaunchTest {

    @Test
    fun mainActivity_launches_without_crash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        ShadowLooper.idleMainLooper()

        // 设备示意图应已构建出 6 个 LCD 键 + 3 个底部键 + 3 个旋钮 = 12 个图块
        val grid = activity.findViewById<GridLayout>(com.n3deck.app.R.id.deckGrid)
        assertNotNull(grid)
        assertEquals(12, grid.childCount)

        // 3 个页面标签
        val chips = activity.findViewById<LinearLayout>(com.n3deck.app.R.id.pageChips)
        assertNotNull(chips)
        assertEquals(3, chips.childCount)

        // 权限行的容器不应为空
        val perms = activity.findViewById<LinearLayout>(com.n3deck.app.R.id.permissionsContainer)
        assertNotNull(perms)
        assertTrue(perms.childCount > 0)

        controller.pause().stop().destroy()
    }

    /** 横屏（layout-land）：同样应正常启动并构建出 12 个图块 */
    @Test
    @Config(qualifiers = "w1280dp-h720dp-land")
    fun mainActivity_launches_in_landscape_without_crash() {
        val controller = Robolectric.buildActivity(MainActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        ShadowLooper.idleMainLooper()
        val grid = activity.findViewById<GridLayout>(com.n3deck.app.R.id.deckGrid)
        assertNotNull(grid)
        assertEquals(12, grid.childCount)
        val perms = activity.findViewById<LinearLayout>(com.n3deck.app.R.id.permissionsContainer)
        assertNotNull(perms)
        assertTrue(perms.childCount > 0)
        controller.pause().stop().destroy()
    }

    @Test
    fun debugActivity_launches_without_crash() {
        val controller = Robolectric.buildActivity(DebugActivity::class.java).setup()
        val activity = controller.get()
        assertNotNull(activity)
        ShadowLooper.idleMainLooper()
        assertNotNull(activity.findViewById<LinearLayout>(com.n3deck.app.R.id.usbContainer))
        controller.pause().stop().destroy()
    }
}