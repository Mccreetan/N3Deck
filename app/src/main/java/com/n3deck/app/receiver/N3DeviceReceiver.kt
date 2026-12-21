package com.n3deck.app.receiver

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.hardware.usb.UsbManager
import com.n3deck.app.N3Service
import com.n3deck.app.data.ConfigStore

/**
 * 开机自启 / 应用更新后自动恢复服务；插入 N3 时尝试拉起服务。
 * 若系统限制后台启动前台服务，则会在用户点击"打开应用"提示时由 MainActivity 兜底启动。
 */
class N3DeviceReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        when (intent.action) {
            Intent.ACTION_BOOT_COMPLETED, Intent.ACTION_MY_PACKAGE_REPLACED -> {
                if (!ConfigStore(context).autoStart()) return
                runCatching { N3Service.start(context) }
            }
            UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                runCatching { N3Service.start(context) }
            }
        }
    }
}