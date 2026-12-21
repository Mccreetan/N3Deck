package com.n3deck.app.model

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class DeckConfigTest {

    @Test
    fun default_config_shape() {
        val c = DeckConfig.default()
        assertEquals(DeckConfig.PAGE_COUNT, c.pages.size)
        for (page in c.pages) assertEquals(DeckConfig.LCD_KEYS, page.size)
        assertEquals(DeckConfig.BUTTON_COUNT, c.buttons.size)
        assertEquals(DeckConfig.KNOB_COUNT, c.knobs.size)
        assertEquals(0, c.currentPage)
        assertEquals(90, c.rotation)
        assertTrue(c.brightness in 0..100)
    }

    @Test
    fun json_round_trip_preserves_everything() {
        val original = DeckConfig.default()
        original.currentPage = 2
        original.brightness = 33
        original.rotation = 270
        original.pages[1][0] = Action(ActionType.OPEN_APP, "com.tencent.mm")
        original.pages[1][3] = Action(ActionType.VOLUME_UP, "notification", 2)
        original.buttons[1] = Action(ActionType.MEDIA_PLAY_PAUSE)
        original.knobs[0] = KnobBinding(
            mode = KnobMode.CUSTOM,
            arg = "music",
            step = 5,
            press = Action(ActionType.HOME),
            cw = Action(ActionType.PAGE_NEXT),
            ccw = Action(ActionType.BACK)
        )
        original.knobs[1] = KnobBinding(
            mode = KnobMode.MEDIA_SWITCH,
            press = Action(ActionType.MEDIA_PLAY_PAUSE)
        )
        original.knobs[2] = KnobBinding(mode = KnobMode.PAGE_SWITCH)

        val text = original.toJson().toString()
        val restored = DeckConfig.fromJson(JSONObject(text))

        assertEquals(original.currentPage, restored.currentPage)
        assertEquals(original.brightness, restored.brightness)
        assertEquals(original.rotation, restored.rotation)
        assertEquals(original.pages.size, restored.pages.size)
        for (p in original.pages.indices) {
            for (i in 0 until DeckConfig.LCD_KEYS) {
                assertEquals(original.pages[p][i], restored.pages[p][i])
            }
        }
        for (i in 0 until DeckConfig.BUTTON_COUNT) {
            assertEquals(original.buttons[i], restored.buttons[i])
        }
        for (k in 0 until DeckConfig.KNOB_COUNT) {
            val a = original.knobs[k]
            val b = restored.knobs[k]
            assertEquals(a.mode, b.mode)
            assertEquals(a.arg, b.arg)
            assertEquals(a.step, b.step)
            assertEquals(a.press, b.press)
            assertEquals(a.cw, b.cw)
            assertEquals(a.ccw, b.ccw)
        }
    }

    @Test
    fun from_null_or_broken_json_falls_back_to_default() {
        val fromNull = DeckConfig.fromJson(null)
        assertEquals(DeckConfig.default().pages.size, fromNull.pages.size)

        val broken = DeckConfig.fromJson(JSONObject("""{"pages":"oops","rotation":12345}"""))
        assertEquals(DeckConfig.PAGE_COUNT, broken.pages.size)
        assertTrue(broken.rotation in DeckConfig.ROTATIONS)
        assertTrue(broken.brightness in 0..100)
        assertTrue(broken.currentPage in 0 until DeckConfig.PAGE_COUNT)
    }

    @Test
    fun copy_deep_does_not_share_actions() {
        val binding = KnobBinding(
            mode = KnobMode.CUSTOM,
            press = Action(ActionType.BACK),
            cw = Action(ActionType.VOLUME_UP, "music", 1),
            ccw = Action(ActionType.VOLUME_DOWN, "music", 1)
        )
        val copy = binding.copyDeep()
        copy.press = Action(ActionType.HOME)
        copy.cw = Action(ActionType.OPEN_CAMERA)
        assertEquals(Action(ActionType.BACK), binding.press)
        assertEquals(ActionType.VOLUME_UP, binding.cw.type)
    }
}