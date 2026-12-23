package com.n3deck.app.usb

/**
 * 妙联宝 N3（Mirabox Stream Dock N3）USB HID 报文协议。
 *
 * 该协议由社区开源驱动（mirajazz / soomfon / 官方 StreamDock SDK 的 N3 定义）整理而来：
 *  - 输出报告固定 1025 字节：第 0 字节为 Report ID（0x00），后 1024 字节为数据；
 *  - 命令数据前缀为 "CRT\0\0"（0x43 0x52 0x54 0x00 0x00），后接 3 字节命令字；
 *  - 输入报告 512 字节，以 "ACK"（0x41 0x43 0x4B）开头，
 *    第 9 字节为事件码，第 10 字节为状态（0x01=按下，0x02=松开）；
 *  - 每个 LCD 键为 64×64 JPEG（顺时针旋转 90° 后发送）；
 *  - 每 10 秒需发送一次 CONNECT 心跳，否则固件会进入空闲/休眠。
 *
 * 本文件为纯 JVM 代码（不依赖 Android API），便于单元测试。
 */
object N3Protocol {

    const val REPORT_SIZE = 1025
    const val PAYLOAD_SIZE = 1024
    const val IN_REPORT_SIZE = 512

    const val LCD_KEY_COUNT = 6
    const val KEY_COUNT = 9      // 0..5 LCD 键，6..8 底部无屏键
    const val KNOB_COUNT = 3     // 0=左下，1=右下，2=顶部大旋钮
    const val KNOB_PRESS_BASE = 9 // 9..11 对应旋钮 0..2 的按下

    private val CRT_HEADER = byteArrayOf(0x43, 0x52, 0x54, 0x00, 0x00) // "CRT\0\0"

    /** 把 ≤1024 字节的数据打包成 1025 字节报告（首字节 Report ID = 0）。 */
    private fun report(data: ByteArray): ByteArray {
        require(data.size <= PAYLOAD_SIZE) { "payload too large: ${data.size}" }
        val out = ByteArray(REPORT_SIZE)
        System.arraycopy(data, 0, out, 1, data.size)
        return out
    }

    private fun command(tag: String, vararg extra: Int): ByteArray {
        val data = ByteArray(PAYLOAD_SIZE)
        System.arraycopy(CRT_HEADER, 0, data, 0, CRT_HEADER.size)
        val t = tag.toByteArray(Charsets.US_ASCII)
        System.arraycopy(t, 0, data, CRT_HEADER.size, t.size)
        for (i in extra.indices) {
            data[CRT_HEADER.size + t.size + i] = (extra[i] and 0xFF).toByte()
        }
        return report(data)
    }

    /** 初始化第一步：通知固件开始一次新的会话。 */
    fun cmdDisconnect(): ByteArray = command("DIS")

    /** 设置屏幕亮度 0..100。 */
    fun cmdBrightness(percent: Int): ByteArray =
        command("LIG", 0, 0, percent.coerceIn(0, 100))

    /** 清空所有 LCD 键（需再发送 STP 才会生效）。 */
    fun cmdClearAll(): ByteArray = command("CLE", 0, 0, 0, 0xFF)

    /** 清空指定 LCD 键（0..5，需再发送 STP 才会生效）。 */
    fun cmdClearKey(key: Int): ByteArray = command("CLE", 0, 0, 0, 0xFF and (key + 1))

    /** 提交并刷新屏幕（发送完图像数据后调用）。 */
    fun cmdStop(): ByteArray = command("STP")

    /** 休眠 / 息屏。 */
    fun cmdSleep(): ByteArray = command("HAN")

    /** 心跳，建议每 10 秒发送一次。 */
    fun cmdHeartbeat(): ByteArray = command("CONNECT")

    /** 图像传输头：BAT + 保留 + 长度(2B 大端) + 键号(1..6)。 */
    fun cmdImageHeader(key: Int, imageSize: Int): ByteArray = command(
        "BAT", 0, 0,
        (imageSize ushr 8) and 0xFF, imageSize and 0xFF,
        key + 1
    )

    /** 图像数据分片（每片最多 1024 字节 JPEG，自动加 Report ID）。 */
    fun imageChunk(chunk: ByteArray): ByteArray = report(chunk)

    // ── 输入事件解析 ────────────────────────────────────────────────────────

    private val keyCodes: Map<Int, Int> = mapOf(
        0x01 to 0, 0x02 to 1, 0x03 to 2, 0x04 to 3, 0x05 to 4, 0x06 to 5,
        0x25 to 6, 0x30 to 7, 0x31 to 8
    )

    // 旋钮按下：0x33=左下(KNOB_1)，0x34=右下(KNOB_2)，0x35=顶部(KNOB_3)
    private val knobPressCodes: Map<Int, Int> = mapOf(0x33 to 0, 0x34 to 1, 0x35 to 2)

    // 旋钮旋转：0x90/0x91=左下，0x60/0x61=右下，0x50/0x51=顶部；偶数=逆时针，奇数=顺时针
    private val knobRotateCodes: Map<Int, Pair<Int, Int>> = mapOf(
        0x90 to Pair(0, -1), 0x91 to Pair(0, 1),
        0x60 to Pair(1, -1), 0x61 to Pair(1, 1),
        0x50 to Pair(2, -1), 0x51 to Pair(2, 1)
    )

    /**
     * 解析一条 512 字节输入报告。
     * @return 解析出的事件；非 ACK 包、写入确认（0xFF）、空事件返回 null；未知事件码返回 [N3Event.Raw]。
     */
    /**
     * @param singleState 协议 v2 及更早的设备没有"按下/松开"两种状态（固件每次按键只发一个包，
     *   状态字节不可靠），为 true 时把所有按键/旋钮按压包都当作"按下"；
     *   v3 设备为 false，state 非 0 视为按下、0 视为松开。
     */
    fun parseEvent(buf: ByteArray, len: Int = buf.size, singleState: Boolean = false): N3Event? {
        if (len < 11) return null
        // 原始 USB（未经过 hidapi）读到的输入报告可能带 1 字节 Report ID（0x00）前缀：
        //   [0x00]["ACK"][...][code@10][state@11]
        // 而部分固件/驱动读出的数据不带前缀：
        //   ["ACK"][...][code@9][state@10]
        // 所以这里在 0..3 范围内定位 "ACK"，事件码/状态按 ACK 起始位置相对取。
        var ack = -1
        for (off in 0..3) {
            if (off + 10 < len &&
                buf[off] == 0x41.toByte() &&
                buf[off + 1] == 0x43.toByte() &&
                buf[off + 2] == 0x4B.toByte()
            ) {
                ack = off
                break
            }
        }
        if (ack < 0) return null
        val code = buf[ack + 9].toInt() and 0xFF
        val state = buf[ack + 10].toInt() and 0xFF
        if (code == 0 || code == 0xFF) return null
        // v3：状态字节非 0 即按下，0 为松开（mirajazz / n3-rs 均按 state != 0 判断）。
        // v2：固件不支持双状态（只发一个按键包，状态字节恒按"按下"处理，参考 mirajazz 的
        //     supports_both_keypress_states=false 行为，忽略状态字节）。
        val pressed = if (singleState) true else state != 0

        keyCodes[code]?.let { return N3Event.Key(it, pressed) }
        knobPressCodes[code]?.let { return N3Event.Key(KNOB_PRESS_BASE + it, pressed) }
        knobRotateCodes[code]?.let { (knob, delta) -> return N3Event.KnobRotate(knob, delta) }
        return N3Event.Raw(code, state)
    }

    /** 输入包里是否出现了 "ACK" 字样（用于诊断未识别包） */
    fun hasAckPrefix(buf: ByteArray, len: Int): Boolean =
        (0..3).any { off ->
            off + 2 < len &&
                buf[off] == 0x41.toByte() &&
                buf[off + 1] == 0x43.toByte() &&
                buf[off + 2] == 0x4B.toByte()
        }

    /** 调试用：把原始输入报告转成十六进制字符串。 */
    fun hex(buf: ByteArray, len: Int, max: Int = 32): String {
        val n = minOf(len, max)
        return (0 until n).joinToString(" ") { "%02X".format(buf[it].toInt() and 0xFF) }
    }
}

sealed interface N3Event {
    /** index：0..5 = LCD 键；6..8 = 底部键；9..11 = 旋钮 0..2 按下 */
    data class Key(val index: Int, val pressed: Boolean) : N3Event

    /** knob：0=左下，1=右下，2=顶部大旋钮；delta：+1 顺时针，-1 逆时针 */
    data class KnobRotate(val knob: Int, val delta: Int) : N3Event

    /** 未识别的固件事件码 */
    data class Raw(val code: Int, val state: Int) : N3Event
}