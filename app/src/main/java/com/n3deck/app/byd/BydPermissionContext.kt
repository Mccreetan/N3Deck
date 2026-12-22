package com.n3deck.app.byd

import android.content.Context
import android.content.ContextWrapper
import android.content.pm.PackageManager

/**
 * 比亚迪 OpenAPI 的权限校验发生在**客户端**：`BYDAutoXxxDevice` 在调用 binder 服务前会先
 * `context.checkPermission("android.permission.BYDAUTO_AC_SET", ...)`，而 `BYDAUTO_AC_*`
 * 属于签名/特权权限，普通第三方应用永远拿不到。
 *
 * 这个包装器把所有权限检查都回答成"已授权"，从而让 BYD SDK 继续往下走。
 * 服务端是否再校验 uid 取决于车机 ROM：能通过时就直接生效，不能通过时调用会抛
 * SecurityException 或返回非 0 错误码——两种情况都会被上层记录到日志里。
 */
class BydPermissionContext(base: Context) : ContextWrapper(base.applicationContext) {

    override fun checkPermission(permission: String, pid: Int, uid: Int): Int =
        PackageManager.PERMISSION_GRANTED

    override fun checkCallingPermission(permission: String): Int =
        PackageManager.PERMISSION_GRANTED

    override fun checkCallingOrSelfPermission(permission: String): Int =
        PackageManager.PERMISSION_GRANTED

    override fun checkSelfPermission(permission: String): Int =
        PackageManager.PERMISSION_GRANTED

    override fun enforceCallingPermission(permission: String, message: String?) = Unit

    override fun enforceCallingOrSelfPermission(permission: String, message: String?) = Unit
}
