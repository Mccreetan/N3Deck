package com.n3deck.app.usb

import android.hardware.usb.UsbConstants
import android.hardware.usb.UsbDevice

data class KnownDevice(
    val vid: Int,
    val pid: Int,
    val name: String,
    val protocol: Int
)

/** 已知妙联宝 N3 及其同主板兼容型号的 USB ID 列表。 */
object UsbDeviceCatalog {

    val KNOWN: List<KnownDevice> = listOf(
        // 6603:1002 / 6603:1003 为 V3 硬件（ArtInChip D13x），固件走协议 v3（按键有按下/松开双状态）
        KnownDevice(0x6603, 0x1002, "妙联宝 N3 V3", 3),
        KnownDevice(0x6603, 0x1003, "妙联宝 N3 V3（国际版）", 3),
        KnownDevice(0xEEEF, 0x2929, "妙联宝 N3 V2", 2),
        KnownDevice(0x1500, 0x3001, "妙联宝 N3 V2.5", 3),
        KnownDevice(0x6602, 0x1000, "妙联宝 N3 V2（6602:1000）", 2),
        KnownDevice(0x6602, 0x1002, "妙联宝 N3 V2", 2),
        KnownDevice(0x6602, 0x1003, "妙联宝 N3E（国际版）", 3),
        KnownDevice(0x6602, 0x2929, "妙联宝 N3 V2（E）", 2),
        KnownDevice(0x0300, 0x1001, "Ajazz AKP03（兼容）", 2),
        KnownDevice(0x0300, 0x1003, "Ajazz AKP03（兼容）", 3)
    )

    fun match(device: UsbDevice): KnownDevice? =
        KNOWN.firstOrNull { it.vid == device.vendorId && it.pid == device.productId }

    fun isKnown(device: UsbDevice): Boolean = match(device) != null

    fun vidPid(device: UsbDevice): String =
        "%04X:%04X".format(device.vendorId, device.productId)

    /** 是否具备可用于 N3 协议的 IN/OUT 端点对（HID 中断端点或批量端点）。 */
    fun hasIoEndpointPair(device: UsbDevice): Boolean {
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            var hasIn = false
            var hasOut = false
            for (e in 0 until intf.endpointCount) {
                val ep = intf.getEndpoint(e)
                if (ep.type != UsbConstants.USB_ENDPOINT_XFER_INT &&
                    ep.type != UsbConstants.USB_ENDPOINT_XFER_BULK
                ) continue
                if (ep.direction == UsbConstants.USB_DIR_IN) hasIn = true
                if (ep.direction == UsbConstants.USB_DIR_OUT) hasOut = true
            }
            if (hasIn && hasOut) return true
        }
        return false
    }

    fun interfaceSummary(device: UsbDevice): String {
        val parts = mutableListOf<String>()
        for (i in 0 until device.interfaceCount) {
            val intf = device.getInterface(i)
            val eps = (0 until intf.endpointCount).joinToString(",") { idx ->
                val ep = intf.getEndpoint(idx)
                val dir = if (ep.direction == UsbConstants.USB_DIR_IN) "IN" else "OUT"
                val type = when (ep.type) {
                    UsbConstants.USB_ENDPOINT_XFER_INT -> "INT"
                    UsbConstants.USB_ENDPOINT_XFER_BULK -> "BULK"
                    else -> "TYPE${ep.type}"
                }
                "$dir/$type/${ep.maxPacketSize}B@0x%02X".format(ep.address)
            }
            parts.add("接口${intf.id}(class=${intf.interfaceClass}) [$eps]")
        }
        return parts.joinToString("；")
    }
}