package com.n3deck.app.ui

import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.material.bottomsheet.BottomSheetDialog
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionCategory
import com.n3deck.app.model.ActionType
import com.n3deck.app.model.STREAM_KEYS

private fun dp(ctx: Context, v: Int): Int =
    (v * ctx.resources.displayMetrics.density + 0.5f).toInt()

private fun rippleBackground(ctx: Context): Int {
    val tv = android.util.TypedValue()
    ctx.theme.resolveAttribute(android.R.attr.selectableItemBackground, tv, true)
    return tv.resourceId
}

/** 选择动作的底部弹窗：按分类列出所有可绑定动作，支持二次选择参数（应用 / 音量类型 / 亮度步长）。 */
class ActionPickerSheet(
    private val ctx: Context,
    private val title: String,
    private val current: Action,
    private val allowDeck: Boolean,
    private val onPick: (Action) -> Unit
) : BottomSheetDialog(ctx) {

    init {
        val root = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 20), dp(ctx, 4), dp(ctx, 20), dp(ctx, 12))
        }
        val header = TextView(ctx).apply {
            text = title
            textSize = 18f
            setTextColor(0xFFEDF1F7.toInt())
            paint.isFakeBoldText = true
            setPadding(0, dp(ctx, 12), 0, dp(ctx, 4))
        }
        root.addView(header)

        val scroll = ScrollView(ctx)
        val list = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }

        val categories = listOf(
            ActionCategory.NAV, ActionCategory.MEDIA, ActionCategory.DEVICE,
            ActionCategory.HVAC, ActionCategory.SIGNAL,
            ActionCategory.APP, ActionCategory.DECK
        )
        for (cat in categories) {
            if (cat == ActionCategory.DECK && !allowDeck) continue
            list.addView(sectionHeader(ctx, cat.label))
            for (type in ActionType.values()) {
                if (type.category != cat) continue
                list.addView(actionRow(ctx, type) { pickType(type) })
            }
        }
        list.addView(sectionHeader(ctx, "其他"))
        list.addView(actionRow(ctx, ActionType.NONE) {
            dismiss()
            onPick(Action.NONE)
        })

        scroll.addView(list)
        root.addView(
            scroll,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 440))
        )
        setContentView(root)
    }

    private fun pickType(type: ActionType) {
        when (type) {
            ActionType.OPEN_APP -> {
                dismiss()
                showAppChooser(ctx) { pkg -> onPick(Action(ActionType.OPEN_APP, pkg)) }
            }
            ActionType.VOLUME_UP, ActionType.VOLUME_DOWN -> {
                dismiss()
                showChoice(ctx, "选择要调节的音量类型", STREAM_KEYS.map { it.second }.toTypedArray()) { idx ->
                    onPick(Action(type, STREAM_KEYS[idx].first, 1))
                }
            }
            ActionType.BRIGHTNESS_UP, ActionType.BRIGHTNESS_DOWN -> {
                dismiss()
                val steps = intArrayOf(5, 10, 20)
                showChoice(ctx, "选择每次调节的亮度步长", steps.map { "$it%" }.toTypedArray()) { idx ->
                    onPick(Action(type, "", steps[idx]))
                }
            }
            ActionType.SEND_BROADCAST -> {
                dismiss()
                showBroadcastEditor(ctx, if (current.type == type) current else Action(type), "发送广播") { picked ->
                    onPick(picked)
                }
            }
            else -> {
                dismiss()
                onPick(Action(type))
            }
        }
    }

    private fun sectionHeader(ctx: Context, text: String): TextView = TextView(ctx).apply {
        this.text = text
        textSize = 13f
        setTextColor(0xFFFFC857.toInt())
        paint.isFakeBoldText = true
        setPadding(dp(ctx, 4), dp(ctx, 14), 0, dp(ctx, 2))
    }

    private fun actionRow(ctx: Context, type: ActionType, onClick: () -> Unit): View {
        val row = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 4), dp(ctx, 11), dp(ctx, 4), dp(ctx, 11))
            isClickable = true
            setBackgroundResource(rippleBackground(ctx))
        }
        val glyph = TextView(ctx).apply {
            text = type.glyph
            textSize = 20f
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(dp(ctx, 38), dp(ctx, 34))
        }
        val label = TextView(ctx).apply {
            text = type.label
            textSize = 15f
            setTextColor(0xFFEDF1F7.toInt())
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        row.addView(glyph)
        row.addView(label)
        if (current.type == type) {
            val badge = TextView(ctx).apply {
                text = "当前"
                textSize = 12f
                setTextColor(0xFFFFC857.toInt())
            }
            row.addView(badge)
        }
        row.setOnClickListener { onClick() }
        return row
    }
}

fun showChoice(ctx: Context, title: String, items: Array<String>, onPick: (Int) -> Unit) {
    AlertDialog.Builder(ctx)
        .setTitle(title)
        .setItems(items) { _, which -> onPick(which) }
        .setNegativeButton("取消", null)
        .show()
}

/** 列出所有可启动应用，返回包名。 */
fun showAppChooser(ctx: Context, onPick: (String) -> Unit) {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    val resolved = try {
        pm.queryIntentActivities(intent, 0)
    } catch (t: Throwable) {
        emptyList()
    }
    val apps = resolved
        .filter { it.activityInfo.packageName != ctx.packageName }
        .sortedBy { it.loadLabel(pm).toString() }

    if (apps.isEmpty()) {
        Toast.makeText(ctx, "没有找到可启动的应用", Toast.LENGTH_SHORT).show()
        return
    }

    val adapter = object : BaseAdapter() {
        override fun getCount(): Int = apps.size
        override fun getItem(position: Int): Any = apps[position]
        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = LinearLayout(ctx).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(ctx, 22), dp(ctx, 9), dp(ctx, 22), dp(ctx, 9))
            }
            val info = apps[position]
            val iv = ImageView(ctx).apply {
                layoutParams = LinearLayout.LayoutParams(dp(ctx, 34), dp(ctx, 34))
            }
            runCatching { iv.setImageDrawable(info.loadIcon(pm)) }
            val tv = TextView(ctx).apply {
                text = info.loadLabel(pm)
                textSize = 16f
                setTextColor(0xFFEDF1F7.toInt())
                setPadding(dp(ctx, 14), 0, 0, 0)
            }
            row.addView(iv)
            row.addView(tv)
            return row
        }
    }

    AlertDialog.Builder(ctx)
        .setTitle("选择要打开的应用")
        .setAdapter(adapter) { _, which -> onPick(apps[which].activityInfo.packageName) }
        .setNegativeButton("取消", null)
        .show()
}