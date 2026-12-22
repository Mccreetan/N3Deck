package com.n3deck.app.byd

import com.n3deck.app.actions.BroadcastSender
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionType
import com.n3deck.app.model.DeckConfig
import com.n3deck.app.model.HvacBackend
import com.n3deck.app.model.HvacConfig
import com.n3deck.app.model.KnobMode
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 车机空调的换算逻辑 + 广播解析逻辑，纯函数测试 */
class HvacTest {

    // ── 温度 ────────────────────────────────────────────────────────────────

    @Test
    fun temp_steps_by_half_degree() {
        val cfg = HvacConfig()
        assertEquals(24.5f, HvacMath.stepTemp(24f, 1, cfg), 0.001f)
        assertEquals(23.5f, HvacMath.stepTemp(24f, -1, cfg), 0.001f)
        assertEquals(25.0f, HvacMath.stepTemp(24f, 2, cfg), 0.001f)
    }

    @Test
    fun temp_steps_by_one_degree() {
        val cfg = HvacConfig(tempStep = 1f)
        assertEquals(25f, HvacMath.stepTemp(24f, 1, cfg), 0.001f)
        assertEquals(23f, HvacMath.stepTemp(24f, -1, cfg), 0.001f)
    }

    @Test
    fun temp_clamped_to_range() {
        val cfg = HvacConfig()
        assertEquals(33f, HvacMath.stepTemp(33f, 1, cfg), 0.001f)
        assertEquals(17f, HvacMath.stepTemp(17f, -1, cfg), 0.001f)
        // 越界的起始值也会被拉回区间
        assertEquals(33f, HvacMath.stepTemp(40f, 1, cfg), 0.001f)
    }

    @Test
    fun temp_snaps_to_step_grid() {
        val cfg = HvacConfig(tempMin = 17f, tempStep = 0.5f)
        // 23.7 不在 0.5 网格上，步进后应对齐到 0.5
        val out = HvacMath.stepTemp(23.7f, 1, cfg)
        assertEquals(24.0f, out, 0.001f)
    }

    @Test
    fun encode_decode_round_trip() {
        assertEquals(49, HvacMath.encode(24.5f, 2))
        assertEquals(24.5f, HvacMath.decode(49, 2), 0.001f)
        assertEquals(245, HvacMath.encode(24.5f, 10))
        assertEquals(24f, HvacMath.decode(24, 1).toInt().toFloat(), 0.001f)
    }

    @Test
    fun plausible_temp_detects_wrong_scale() {
        val cfg = HvacConfig() // 17~33
        assertTrue(HvacMath.plausibleTemp(24f, cfg))
        assertFalse(HvacMath.plausibleTemp(48f, cfg)) // ×2 却当 ×1 读，读数偏大
        assertFalse(HvacMath.plausibleTemp(null, cfg))
    }

    @Test
    fun fmt_temp() {
        assertEquals("24℃", HvacMath.fmtTemp(24f))
        assertEquals("24.5℃", HvacMath.fmtTemp(24.5f))
    }

    // ── 风量 ────────────────────────────────────────────────────────────────

    @Test
    fun fan_clamped_to_range() {
        val cfg = HvacConfig()
        assertEquals(4, HvacMath.stepFan(3, 1, cfg))
        assertEquals(7, HvacMath.stepFan(7, 1, cfg))
        assertEquals(0, HvacMath.stepFan(0, -1, cfg))
    }

    // ── 广播 ────────────────────────────────────────────────────────────────

    @Test
    fun parse_extras_with_types() {
        val spec = """
            temp:int=24
            zone:str=driver
            level=3
            on:bool=true
            # 这是注释
            坏行没有等号
        """.trimIndent()
        val list = BroadcastSender.parseExtras(spec)
        assertEquals(4, list.size)
        assertEquals("temp", list[0].key)
        assertEquals("int", list[0].type)
        assertEquals("24", list[0].value)
        assertEquals("driver", list[1].value)
        assertEquals("str", list[2].type)
        assertEquals("bool", list[3].type)
    }

    @Test
    fun render_replaces_placeholders() {
        val out = BroadcastSender.render(
            "com.byd.ac.\${action}", mapOf("action" to "on")
        )
        assertEquals("com.byd.ac.on", out)
        val extras = BroadcastSender.render(
            "key:int=\${tempRaw}", mapOf("tempRaw" to "49")
        )
        assertEquals("key:int=49", extras)
    }

    @Test
    fun describe_contains_action_and_extras() {
        val d = BroadcastSender.describe("com.byd.test", "a:int=1\nb:str=x", "com.byd.app")
        assertTrue(d.contains("com.byd.test"))
        assertTrue(d.contains("com.byd.app"))
        assertTrue(d.contains("a:int=1"))
    }

    // ── 配置持久化 ───────────────────────────────────────────────────────────

    @Test
    fun action_json_keeps_broadcast_fields() {
        val a = Action(
            type = ActionType.SEND_BROADCAST,
            arg = "com.byd.test.ACTION",
            extras = "temp:int=24",
            target = "com.byd.app/.Rcvr"
        )
        val back = Action.fromJson(JSONObject(a.toJson().toString()))
        assertEquals(ActionType.SEND_BROADCAST, back.type)
        assertEquals("com.byd.test.ACTION", back.arg)
        assertEquals("temp:int=24", back.extras)
        assertEquals("com.byd.app/.Rcvr", back.target)
    }

    @Test
    fun hvac_json_round_trip() {
        val cfg = HvacConfig(
            backend = HvacBackend.BROADCAST,
            source = 2,
            area = 12,
            tempScale = 10,
            tempMin = 16f,
            tempMax = 32f,
            tempStep = 1f,
            fanMin = 1,
            fanMax = 6,
            showToast = false,
            bcTempUp = "ac.temp.up",
            bcExtras = "temp:int=\${tempRaw}"
        )
        val back = HvacConfig.fromJson(JSONObject(cfg.toJson().toString()))
        assertEquals(HvacBackend.BROADCAST, back.backend)
        assertEquals(2, back.source)
        assertEquals(12, back.area)
        assertEquals(10, back.tempScale)
        assertEquals(16f, back.tempMin, 0.001f)
        assertEquals(32f, back.tempMax, 0.001f)
        assertEquals(1f, back.tempStep, 0.001f)
        assertEquals(1, back.fanMin)
        assertEquals(6, back.fanMax)
        assertFalse(back.showToast)
        assertEquals("ac.temp.up", back.bcTempUp)
        assertEquals("temp:int=\${tempRaw}", back.bcExtras)
    }

    @Test
    fun hvac_json_swaps_broken_range() {
        val cfg = HvacConfig(tempMin = 30f, tempMax = 18f, fanMin = 6, fanMax = 2)
        val back = HvacConfig.fromJson(JSONObject(cfg.toJson().toString()))
        assertTrue(back.tempMin <= back.tempMax)
        assertTrue(back.fanMin <= back.fanMax)
    }

    @Test
    fun deck_config_keeps_hvac_and_default_knobs() {
        val def = DeckConfig.default()
        assertEquals(KnobMode.AC_TEMP, def.knobs[0].mode)
        assertEquals(KnobMode.AC_FAN, def.knobs[2].mode)
        assertEquals(ActionType.AC_POWER_TOGGLE, def.knobs[0].press.type)

        def.hvac.area = 2
        def.hvac.bcPower = "ac.power"
        def.buttons[0] = Action(ActionType.AC_TEMP_UP)
        val back = DeckConfig.fromJson(JSONObject(def.toJson().toString()))
        assertEquals(2, back.hvac.area)
        assertEquals("ac.power", back.hvac.bcPower)
        assertEquals(ActionType.AC_TEMP_UP, back.buttons[0].type)
        assertEquals(KnobMode.AC_TEMP, back.knobs[0].mode)
    }
}
