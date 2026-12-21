package com.n3deck.app.actions

import android.content.Context
import android.service.notification.NotificationListenerService
import androidx.core.app.NotificationManagerCompat

/**
 * 仅用于获取"通知使用权"：有了它才能通过 MediaSessionManager 控制其它应用的媒体播放。
 */
class N3NotificationListener : NotificationListenerService() {

    companion object {
        fun isEnabled(ctx: Context): Boolean = try {
            NotificationManagerCompat.getEnabledListenerPackages(ctx).contains(ctx.packageName)
        } catch (t: Throwable) {
            false
        }
    }
}