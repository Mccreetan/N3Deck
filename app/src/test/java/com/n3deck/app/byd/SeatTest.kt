package com.n3deck.app.byd

import com.n3deck.app.model.ActionType
import com.n3deck.app.model.DeckConfig
import com.n3deck.app.model.HvacConfig
import com.n3deck.app.model.SeatParamStyle
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.2.0：制冷/制热切换与座椅加热/通风的纯逻辑测试 */
class SeatTest {

    @Test
    fun seat_cycle_goes_off_to_max_then_off() {
        assertEquals(1, SeatMath.cycle(0, 2))
        assertEquals(2, SeatMath.cycle(1, 2))
        assertEquals(0, SeatMath.cycle(2, 2))
    }

    @Test
    fun seat_cycle_clamps_out_of_range_input() {
        assertEquals(0, SeatMath.cycle(9, 1)) // 超出最大档位视为已到顶 → 回到 0（关）
    }

    @Test
    fun seat_step_up_and_down_within_bounds() {
        assertEquals(1, SeatMath.step(0, 1, 2))
        assertEquals(2, SeatMath.step(2, 1, 2))
        assertEquals(1, SeatMath.step(2, -1, 2))
        assertEquals(0, SeatMath.step(0, -1, 2))
    }

    @Test
    fun seat_side_value_and_label() {
        val cfg = HvacConfig(seatSide = 0)
        assertEquals(1, cfg.seatValue)
        assertEquals("主驾", cfg.seatLabel)
        cfg.seatSide = 1
        assertEquals(2, cfg.seatValue)
        assertEquals("副驾", cfg.seatLabel)
    }

    @Test
    fun hvac_config_round_trips_new_fields() {
        val cfg = HvacConfig(
            acModeSetMethod = "setAcMode",
            acModeCoolValue = 1,
            acModeHeatValue = 2,
            seatSide = 1,
            seatMaxLevel = 3,
            seatHeatSetMethod = "setSeatHeating",
            seatVentSetMethod = "setSeatVentilation",
            seatParamStyle = SeatParamStyle.SEAT_LEVEL,
            bcCool = "com.byd.cool",
            bcHeat = "com.byd.heat",
            bcSeatHeat = "com.byd.seat.heat",
            bcSeatVent = "com.byd.seat.vent"
        )
        val back = HvacConfig.fromJson(JSONObject(cfg.toJson().toString()))
        assertEquals("setAcMode", back.acModeSetMethod)
        assertEquals(1, back.acModeCoolValue)
        assertEquals(2, back.acModeHeatValue)
        assertEquals(1, back.seatSide)
        assertEquals(3, back.seatMaxLevel)
        assertEquals("setSeatHeating", back.seatHeatSetMethod)
        assertEquals("setSeatVentilation", back.seatVentSetMethod)
        assertEquals(SeatParamStyle.SEAT_LEVEL, back.seatParamStyle)
        assertEquals("com.byd.cool", back.bcCool)
        assertEquals("com.byd.heat", back.bcHeat)
        assertEquals("com.byd.seat.heat", back.bcSeatHeat)
        assertEquals("com.byd.seat.vent", back.bcSeatVent)
    }

    @Test
    fun hvac_config_from_empty_json_uses_defaults() {
        val cfg = HvacConfig.fromJson(JSONObject())
        assertEquals(2, cfg.seatMaxLevel)
        assertEquals(1, cfg.seatDriverValue)
        assertEquals(2, cfg.seatPassengerValue)
        assertEquals(SeatParamStyle.AUTO, cfg.seatParamStyle)
        assertEquals(0, cfg.acModeCoolValue)
        assertEquals(1, cfg.acModeHeatValue)
    }

    @Test
    fun default_knob_press_is_ac_mode_toggle() {
        val d = DeckConfig.default()
        assertEquals(ActionType.AC_MODE_TOGGLE, d.knobs[0].press.type)
    }

    @Test
    fun default_page_has_seat_actions() {
        val all = DeckConfig.default().pages.flatten().map { it.type }
        assertTrue(all.contains(ActionType.SEAT_HEAT_CYCLE))
        assertTrue(all.contains(ActionType.SEAT_VENT_CYCLE))
    }
}