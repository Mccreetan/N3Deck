package com.n3deck.app.ui

import android.app.AlertDialog
import android.content.Context
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Toast
import com.n3deck.app.actions.BroadcastSender
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionType

/**
 * 编辑一条"发送广播"动作。
 *
 * 车机上的快捷操作（开空调、切驾驶模式、开关大灯、进工程模式……）绝大多数是靠广播触发的，
 * 而且不同车型 / 不同 DiLink 版本的 action 名称不一样，所以这里做成完全可配置，
 * 并且带一个「测试发送」按钮，填完立刻能验证车机有没有反应、日志里能不能看到。
 */
fun showBroadcastEditor(
    ctx: Context,
    current: Action,
    title: String,
    onSave: (Action) -> Unit
) {
    val box = LinearLayout(ctx).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(carDp(ctx, 20), carDp(ctx, 8), carDp(ctx, 20), carDp(ctx, 4))
    }

    val fAction = carField(
        ctx, "广播 action（必填）", current.arg,
        helper = "例如 com.byd.auto.aircondition.on"
    )
    val fTarget = carField(
        ctx, "目标（可选）", current.target,
        helper = "留空=普通广播；com.example.app=限定包名；com.example.app/.Rcvr=指定组件"
    )
    val fExtras = carField(
        ctx, "extras（可选，一行一个）", current.extras,
        multiline = true,
        helper = "key:类型=值，类型可省略默认字符串；支持 str/int/long/float/double/bool"
    )
    val etAction = fAction.second
    val etTarget = fTarget.second
    val etExtras = fExtras.second

    box.addView(fAction.first)
    box.addView(fTarget.first)
    box.addView(fExtras.first)

    box.addView(carLabel(ctx, "示例"))
    box.addView(carLabel(ctx, "action：com.byd.set.ac\nextras：\ntemp:int=24\nzone:str=driver", accent = false))

    fun currentAction(): Action = Action(
        type = ActionType.SEND_BROADCAST,
        arg = etAction.text?.toString()?.trim().orEmpty(),
        extras = etExtras.text?.toString()?.trim().orEmpty(),
        target = etTarget.text?.toString()?.trim().orEmpty()
    )

    box.addView(carButton(ctx, "测试发送（先确认车机有反应）") {
        val a = currentAction()
        if (a.arg.isEmpty()) {
            Toast.makeText(ctx, "请先填写 action", Toast.LENGTH_SHORT).show()
        } else {
            val ok = BroadcastSender.send(ctx, a)
            Toast.makeText(
                ctx,
                if (ok) "已发送：${BroadcastSender.describe(a.arg, a.extras, a.target)}" else "发送失败，详见日志",
                Toast.LENGTH_LONG
            ).show()
        }
    })

    val scroll = ScrollView(ctx).apply { addView(box) }

    val dialog = AlertDialog.Builder(ctx)
        .setTitle(title)
        .setView(scroll)
        .setPositiveButton("保存", null)
        .setNegativeButton("取消", null)
        .create()

    dialog.setOnShowListener {
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val a = currentAction()
            if (a.arg.isEmpty()) {
                Toast.makeText(ctx, "action 不能为空", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            onSave(a)
            dialog.dismiss()
        }
    }
    dialog.show()
}
