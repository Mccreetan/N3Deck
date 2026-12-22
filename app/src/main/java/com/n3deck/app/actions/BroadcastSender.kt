package com.n3deck.app.actions

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import com.n3deck.app.N3Service
import com.n3deck.app.model.Action

/**
 * 广播发送器：把"按键 → 广播 Intent"这条链路做完整。
 *
 * extras 用文本描述，一行一个：`key:类型=值`，类型可省略（默认字符串）。
 * 支持的类型：str / int / long / float / double / bool / short / byte。
 * 以 `#` 开头的行是注释，空行忽略。
 *
 * 目标：
 *  - 留空 → 普通隐式广播（带 action）
 *  - `com.example.app` → 限定包名的显式广播
 *  - `com.example.app/.Receiver` → 指定组件的定向广播
 */
object BroadcastSender {

    data class Extra(val key: String, val type: String, val value: String)

    private val TYPES = setOf("str", "int", "long", "float", "double", "bool", "short", "byte")

    /** 按 `key:类型=值` 解析 extras；无法识别的行会被跳过 */
    fun parseExtras(spec: String): List<Extra> {
        val out = mutableListOf<Extra>()
        for (raw in spec.lines()) {
            val line = raw.trim()
            if (line.isEmpty() || line.startsWith("#")) continue
            val eq = line.indexOf('=')
            if (eq <= 0) continue
            val head = line.substring(0, eq).trim()
            val value = line.substring(eq + 1).trim()
            var key = head
            var type = "str"
            val colon = head.lastIndexOf(':')
            if (colon > 0) {
                val maybe = head.substring(colon + 1).trim().lowercase()
                if (maybe in TYPES) {
                    type = maybe
                    key = head.substring(0, colon).trim()
                }
            }
            if (key.isEmpty()) continue
            out.add(Extra(key, type, value))
        }
        return out
    }

    /** 把模板里的 `${name}` 占位符替换成实际值 */
    fun render(template: String, vars: Map<String, String>): String {
        if (template.isEmpty()) return template
        var out = template
        for ((k, v) in vars) out = out.replace("\${$k}", v)
        return out
    }

    fun buildIntent(
        actionName: String,
        extrasSpec: String,
        target: String,
        vars: Map<String, String> = emptyMap()
    ): Intent? {
        val action = render(actionName, vars).trim()
        if (action.isEmpty()) return null
        val intent = Intent(action)
        val tgt = render(target, vars).trim()
        if (tgt.isNotEmpty()) {
            if (tgt.contains('/')) {
                val pkg = tgt.substringBefore('/')
                val rawCls = tgt.substringAfter('/')
                val fullCls = if (rawCls.startsWith(".")) pkg + rawCls else rawCls
                intent.component = ComponentName(pkg, fullCls)
            } else {
                intent.setPackage(tgt)
            }
        }
        for (e in parseExtras(extrasSpec)) {
            val v = render(e.value, vars)
            try {
                when (e.type) {
                    "int" -> intent.putExtra(e.key, v.toInt())
                    "long" -> intent.putExtra(e.key, v.toLong())
                    "float" -> intent.putExtra(e.key, v.toFloat())
                    "double" -> intent.putExtra(e.key, v.toDouble())
                    "bool" -> intent.putExtra(e.key, v.toBooleanStrictOrNull() ?: (v == "1"))
                    "short" -> intent.putExtra(e.key, v.toShort())
                    "byte" -> intent.putExtra(e.key, v.toByte())
                    else -> intent.putExtra(e.key, v)
                }
            } catch (t: Throwable) {
                N3Service.log("BCAST", "extras ${e.key}=${v} 按 ${e.type} 解析失败，改用字符串")
                intent.putExtra(e.key, v)
            }
        }
        return intent
    }

    fun describe(actionName: String, extrasSpec: String, target: String): String {
        val parts = mutableListOf("action=$actionName")
        if (target.isNotBlank()) parts.add("target=$target")
        val ex = parseExtras(extrasSpec)
        if (ex.isNotEmpty()) parts.add(ex.joinToString(",") { "${it.key}:${it.type}=${it.value}" })
        return parts.joinToString(" · ")
    }

    /** 发送一个按键绑定的广播动作 */
    fun send(ctx: Context, action: Action): Boolean {
        val intent = buildIntent(action.arg, action.extras, action.target)
        if (intent == null) {
            N3Service.log("BCAST", "未填写 action，广播未发送")
            return false
        }
        return sendIntent(ctx, intent)
    }

    fun sendRaw(
        ctx: Context,
        actionName: String,
        extrasSpec: String,
        target: String,
        vars: Map<String, String>
    ): Boolean {
        val intent = buildIntent(actionName, extrasSpec, target, vars) ?: return false
        return sendIntent(ctx, intent)
    }

    private fun sendIntent(ctx: Context, intent: Intent): Boolean = try {
        // 车机上很多系统接收器对隐式广播有限制，加 FOREGROUND 让本应用在后台时也能送达
        intent.addFlags(Intent.FLAG_RECEIVER_FOREGROUND)
        ctx.applicationContext.sendBroadcast(intent)
        N3Service.log(
            "BCAST",
            "已发送 → action=${intent.action} pkg=${intent.`package` ?: "-"} " +
                "component=${intent.component?.flattenToShortString() ?: "-"} " +
                "extras=${intent.extras?.keySet()?.joinToString(",") ?: "无"}"
        )
        true
    } catch (t: Throwable) {
        N3Service.log("BCAST", "发送广播失败：${t.javaClass.simpleName} ${t.message}")
        false
    }
}
