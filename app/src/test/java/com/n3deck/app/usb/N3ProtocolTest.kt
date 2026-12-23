package com.n3deck.app.usb

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class N3ProtocolTest {

    private fun ascii(buf: ByteArray, from: Int, len: Int): String =
        String(buf, from, len, Charsets.US_ASCII)

    private fun ack(code: Int, state: Int): ByteArray =
        ByteArray(N3Protocol.IN_REPORT_SIZE).also {
            it[0] = 0x41; it[1] = 0x43; it[2] = 0x4B // "ACK"
            it[9] = (code and 0xFF).toByte()
            it[10] = (state and 0xFF).toByte()
        }

    @Test
    fun disconnect_frame() {
        val f = N3Protocol.cmdDisconnect()
        assertEquals(N3Protocol.REPORT_SIZE, f.size)
        assertEquals(0x43, f[0].toInt())
        assertArrayEquals(byteArrayOf(0x43, 0x52, 0x54, 0x00, 0x00), f.copyOfRange(0, 5))
        assertEquals("DIS", ascii(f, 5, 3))
        // 剩余字节补零到 1024
        assertTrue(f.copyOfRange(8, 1024).all { it == 0.toByte() })
    }

    @Test
    fun brightness_frame() {
        val f = N3Protocol.cmdBrightness(70)
        assertEquals(N3Protocol.REPORT_SIZE, f.size)
        assertEquals("LIG", ascii(f, 5, 3))
        assertEquals(0, f[8].toInt())
        assertEquals(0, f[9].toInt())
        assertEquals(70, f[10].toInt() and 0xFF)
    }

    @Test
    fun brightness_is_clamped() {
        assertEquals(100, N3Protocol.cmdBrightness(300)[10].toInt() and 0xFF)
        assertEquals(0, N3Protocol.cmdBrightness(-5)[10].toInt() and 0xFF)
    }

    @Test
    fun clear_all_and_clear_key_frames() {
        val all = N3Protocol.cmdClearAll()
        assertEquals("CLE", ascii(all, 5, 3))
        assertEquals(0xFF, all[11].toInt() and 0xFF)

        val key2 = N3Protocol.cmdClearKey(2)
        assertEquals("CLE", ascii(key2, 5, 3))
        assertEquals(0x03, key2[11].toInt() and 0xFF)
    }

    @Test
    fun stop_and_heartbeat_frames() {
        assertEquals("STP", ascii(N3Protocol.cmdStop(), 5, 3))
        assertEquals("CONNECT", ascii(N3Protocol.cmdHeartbeat(), 5, 7))
    }

    @Test
    fun image_header_frame() {
        val f = N3Protocol.cmdImageHeader(key = 2, imageSize = 0x1234)
        assertEquals("BAT", ascii(f, 5, 3))
        assertEquals(0, f[8].toInt())
        assertEquals(0, f[9].toInt())
        assertEquals(0x12, f[10].toInt() and 0xFF) // 长度高字节
        assertEquals(0x34, f[11].toInt() and 0xFF) // 长度低字节
        assertEquals(3, f[12].toInt())             // key + 1
    }

    @Test
    fun image_chunk_has_report_id_and_payload() {
        val jpeg = ByteArray(1024) { (it % 251).toByte() }
        val f = N3Protocol.imageChunk(jpeg)
        assertEquals(1024, f.size)
        assertArrayEquals(jpeg, f.copyOfRange(0, 1024))
    }

    @Test
    fun short_image_chunk_is_zero_padded_to_1024() {
        val tail = byteArrayOf(1, 2, 3, 4, 5)
        val f = N3Protocol.imageChunk(tail)
        assertEquals(1024, f.size)
        assertArrayEquals(tail, f.copyOfRange(0, 5))
        assertTrue(f.copyOfRange(5, 1024).all { it == 0.toByte() })
    }

    @Test
    fun parse_lcd_keys() {
        assertEquals(N3Event.Key(0, true), N3Protocol.parseEvent(ack(0x01, 0x01)))
        assertEquals(N3Event.Key(5, false), N3Protocol.parseEvent(ack(0x06, 0x00)))
    }

    @Test
    fun parse_bottom_buttons() {
        assertEquals(N3Event.Key(6, true), N3Protocol.parseEvent(ack(0x25, 0x01)))
        assertEquals(N3Event.Key(7, false), N3Protocol.parseEvent(ack(0x30, 0x00)))
        assertEquals(N3Event.Key(8, true), N3Protocol.parseEvent(ack(0x31, 0x01)))
    }

    @Test
    fun parse_knob_press() {
        assertEquals(N3Event.Key(9, true), N3Protocol.parseEvent(ack(0x33, 0x01)))
        assertEquals(N3Event.Key(10, false), N3Protocol.parseEvent(ack(0x34, 0x00)))
        assertEquals(N3Event.Key(11, true), N3Protocol.parseEvent(ack(0x35, 0x01)))
    }

    @Test
    fun parse_knob_rotate() {
        assertEquals(N3Event.KnobRotate(0, -1), N3Protocol.parseEvent(ack(0x90, 0x00)))
        assertEquals(N3Event.KnobRotate(0, 1), N3Protocol.parseEvent(ack(0x91, 0x00)))
        assertEquals(N3Event.KnobRotate(1, -1), N3Protocol.parseEvent(ack(0x60, 0x00)))
        assertEquals(N3Event.KnobRotate(1, 1), N3Protocol.parseEvent(ack(0x61, 0x00)))
        assertEquals(N3Event.KnobRotate(2, -1), N3Protocol.parseEvent(ack(0x50, 0x00)))
        assertEquals(N3Event.KnobRotate(2, 1), N3Protocol.parseEvent(ack(0x51, 0x00)))
    }

    @Test
    fun ignore_ack_and_foreign_packets() {
        assertNull(N3Protocol.parseEvent(ack(0xFF, 0x01)))
        assertNull(N3Protocol.parseEvent(ack(0x00, 0x00)))
        val foreign = ByteArray(N3Protocol.IN_REPORT_SIZE).also {
            it[0] = 0x00; it[1] = 0x01; it[2] = 0x02
            it[9] = 0x01; it[10] = 0x01
        }
        assertNull(N3Protocol.parseEvent(foreign))
        assertNull(N3Protocol.parseEvent(ByteArray(5)))
    }

    @Test
    fun unknown_code_becomes_raw() {
        val e = N3Protocol.parseEvent(ack(0x77, 0x01))
        assertTrue(e is N3Event.Raw)
        e as N3Event.Raw
        assertEquals(0x77, e.code)
        assertEquals(0x01, e.state)
    }

    @Test
    fun input_report_with_leading_report_id_is_parsed() {
        // 原始 USB 读到的输入报告：第 0 字节是 Report ID 0x00，随后才是 "ACK"
        val buf = ByteArray(N3Protocol.IN_REPORT_SIZE)
        buf[0] = 0x00
        buf[1] = 0x41; buf[2] = 0x43; buf[3] = 0x4B
        buf[10] = 0x01 // LCD 键 0
        buf[11] = 0x01 // 按下
        val e = N3Protocol.parseEvent(buf, buf.size)
        assertEquals(N3Event.Key(0, true), e)
    }

    @Test
    fun knob_rotation_with_leading_report_id_is_parsed() {
        val buf = ByteArray(N3Protocol.IN_REPORT_SIZE)
        buf[0] = 0x00
        buf[1] = 0x41; buf[2] = 0x43; buf[3] = 0x4B
        buf[10] = 0x51 // 顶部旋钮顺时针
        buf[11] = 0x01
        assertEquals(N3Event.KnobRotate(2, 1), N3Protocol.parseEvent(buf, buf.size))
    }

    @Test
    fun has_ack_prefix_detects_shifted_header() {
        val buf = ByteArray(32)
        buf[0] = 0x00; buf[1] = 0x41; buf[2] = 0x43; buf[3] = 0x4B
        assertTrue(N3Protocol.hasAckPrefix(buf, buf.size))
    }

    @Test
    fun protocol_v2_single_state_treats_any_state_as_press() {
        // 协议 v2：状态字节不可靠（这里用 0x00 验证），单状态模式下仍应识别为按下
        val buf = ByteArray(N3Protocol.IN_REPORT_SIZE).also {
            it[0] = 0x41; it[1] = 0x43; it[2] = 0x4B
            it[9] = 0x02 // LCD 键 1
            it[10] = 0x00
        }
        assertEquals(N3Event.Key(1, true), N3Protocol.parseEvent(buf, buf.size, singleState = true))
    }

    @Test
    fun stateless_parser_press_is_state_01() {
        assertEquals(N3Event.Key(1, true), N3Protocol.parseEvent(ack(0x02, 0x01)))
        assertEquals(N3Event.Key(1, false), N3Protocol.parseEvent(ack(0x02, 0x02)))
    }

    @Test
    fun decoder_v3_0_press_only_state_00_counts_as_press_every_time() {
        // N3 V3.0（ArtInChip）：只有按下包，状态字节恒为 0x00
        val d = N3Protocol.EventDecoder(singleState = false)
        assertEquals(N3Event.Key(0, true), d.parse(ack(0x01, 0x00)))
        assertEquals(N3Event.Key(0, true), d.parse(ack(0x01, 0x00)))
        assertEquals(N3Event.Key(6, true), d.parse(ack(0x25, 0x00)))
        assertEquals(N3Event.Key(9, true), d.parse(ack(0x33, 0x00)))
    }

    @Test
    fun decoder_official_1_press_2_release() {
        val d = N3Protocol.EventDecoder(singleState = false)
        assertEquals(N3Event.Key(2, true), d.parse(ack(0x03, 0x01)))
        assertEquals(N3Event.Key(2, false), d.parse(ack(0x03, 0x02)))
        assertEquals(N3Event.Key(2, true), d.parse(ack(0x03, 0x01)))
    }

    @Test
    fun decoder_nonzero_press_zero_release_learns_release_state() {
        val d = N3Protocol.EventDecoder(singleState = false)
        assertEquals(N3Event.Key(1, true), d.parse(ack(0x02, 0x01)))
        assertEquals(N3Event.Key(1, false), d.parse(ack(0x02, 0x00)))
        assertEquals(N3Event.Key(1, true), d.parse(ack(0x02, 0x01)))
    }

    @Test
    fun decoder_knob_rotate_ignores_state() {
        val d = N3Protocol.EventDecoder(singleState = false)
        assertEquals(N3Event.KnobRotate(2, 1), d.parse(ack(0x51, 0x00)))
    }
}
