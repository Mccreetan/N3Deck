package com.n3deck.app.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbDeviceConnection
import android.hardware.usb.UsbEndpoint
import android.hardware.usb.UsbInterface
import android.hardware.usb.UsbManager
import java.io.IOException

/**
 * 基于 Android USB Host API 的 N3 原始 HID 传输层。
 * 通过中断/批量端点收发 1025 字节输出报告与 512 字节输入报告；
 * 写入失败时回退到 HID SET_REPORT 控制传输。
 */
class N3Transport(
    private val usbManager: UsbManager,
    val device: UsbDevice
) {

    private var connection: UsbDeviceConnection? = null
    private var inEndpoint: UsbEndpoint? = null
    private var outEndpoint: UsbEndpoint? = null
    private var interfaceId: Int = -1
    private val writeLock = Any()

    val isOpen: Boolean get() = connection != null

    /**
     * 打开设备并声明接口。
     * 优先选择同时具备 IN/OUT 端点、且为 HID 类的接口（N3 为接口 0）。
     * @return 可读的连接信息（接口、端点信息）
     */
    fun open(): String {
        if (connection != null) return "已打开"

        val candidates = (0 until device.interfaceCount)
            .map { device.getInterface(it) }
            .sortedByDescending { scoreInterface(it) }

        var lastError = "设备没有可用的 IN/OUT 端点"
        for (intf in candidates) {
            var out: UsbEndpoint? = null
            var inn: UsbEndpoint? = null
            for (i in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(i)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_INT &&
                    ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK
                ) continue
                if (ep.direction == UsbConstants.USB_DIR_OUT && out == null) out = ep
                if (ep.direction == UsbConstants.USB_DIR_IN && inn == null) inn = ep
            }
            if (out == null || inn == null) continue

            val conn = usbManager.openDevice(device)
            if (conn == null) {
                lastError = "openDevice 返回空（缺少 USB 访问权限？）"
                continue
            }
            try {
                // force=true：强制解绑内核 HID 驱动，由本应用接管该接口
                if (!conn.claimInterface(intf, true)) {
                    lastError = "claimInterface(${intf.id}) 失败（接口可能被系统占用）"
                    conn.close()
                    continue
                }
                connection = conn
                inEndpoint = inn
                outEndpoint = out
                interfaceId = intf.id
                // 让 HID 设备在有按键变化时持续上报（SET_IDLE, wValue=0, 无限期）。
                // 部分固件未收到该请求时可能不主动发中断 IN 报告，表现为"能连接但所有按键无反应"。
                runCatching {
                    conn.controlTransfer(0x21, 0x0A, 0x0000, intf.id, null, 0, 500)
                }
                return ("接口 %d (class=%d) · OUT=0x%02X/%dB · IN=0x%02X/%dB")
                    .format(
                        intf.id, intf.interfaceClass,
                        out.address, out.maxPacketSize,
                        inn.address, inn.maxPacketSize
                    )
            } catch (t: Throwable) {
                lastError = "声明接口异常：${t.message}"
                runCatching { conn.close() }
            }
        }
        throw IOException(lastError)
    }

    private fun scoreInterface(intf: UsbInterface): Int {
        var hasOut = false
        var hasIn = false
        for (i in 0 until intf.endpointCount) {
            val ep = intf.getEndpoint(i)
            if (ep.type != UsbConstants.USB_ENDPOINT_XFER_INT &&
                ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK
            ) continue
            if (ep.direction == UsbConstants.USB_DIR_OUT) hasOut = true
            if (ep.direction == UsbConstants.USB_DIR_IN) hasIn = true
        }
        var score = 0
        if (hasOut && hasIn) score += 10
        if (intf.interfaceClass == UsbConstants.USB_CLASS_HID) score += 3
        if (intf.id == 0) score += 2
        return score
    }

    /** 写入一条 1025 字节输出报告。 */
    fun write(data: ByteArray): Boolean {
        synchronized(writeLock) {
            val conn = connection ?: return false
            val ep = outEndpoint ?: return false
            return try {
                val sent = conn.bulkTransfer(ep, data, data.size, WRITE_TIMEOUT_MS)
                if (sent == data.size) {
                    true
                } else if (sent < 0) {
                    // 回退：HID SET_REPORT（bmRequestType=0x21, bRequest=0x09, wValue=0x0200）
                    val ctl = conn.controlTransfer(
                        0x21, 0x09, 0x0200, interfaceId, data, data.size, WRITE_TIMEOUT_MS
                    )
                    ctl >= 0
                } else {
                    false
                }
            } catch (t: Throwable) {
                false
            }
        }
    }

    /** 读取一条输入报告。返回读到的字节数；超时返回 0；异常返回 -1。 */
    fun read(buffer: ByteArray, timeoutMs: Int): Int {
        val conn = connection ?: return -1
        val ep = inEndpoint ?: return -1
        return try {
            val n = conn.bulkTransfer(ep, buffer, buffer.size, timeoutMs)
            if (n < 0) 0 else n
        } catch (t: Throwable) {
            -1
        }
    }

    fun isDevicePresent(): Boolean =
        usbManager.deviceList.values.any { it.deviceName == device.deviceName }

    fun close() {
        synchronized(writeLock) {
            val conn = connection
            connection = null
            inEndpoint = null
            outEndpoint = null
            if (conn != null) {
                runCatching {
                    if (interfaceId >= 0) conn.releaseInterface(device.getInterface(interfaceId))
                }
                runCatching { conn.close() }
            }
        }
    }

    companion object {
        const val WRITE_TIMEOUT_MS = 800
    }
}