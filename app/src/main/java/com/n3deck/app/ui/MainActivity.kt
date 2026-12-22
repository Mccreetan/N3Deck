package com.n3deck.app.ui

import android.Manifest
import android.app.AlertDialog
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.n3deck.app.ConnState
import com.n3deck.app.N3Service
import com.n3deck.app.R
import com.n3deck.app.actions.N3AccessibilityService
import com.n3deck.app.actions.N3NotificationListener
import com.n3deck.app.data.ConfigStore
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionType
import com.n3deck.app.model.DeckConfig
import kotlinx.coroutines.launch

class MainActivity : AppCompatActivity() {

    private lateinit var store: ConfigStore
    private lateinit var config: DeckConfig

    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusDetail: TextView
    private lateinit var btnReconnect: MaterialButton
    private lateinit var tvPageInfo: TextView
    private lateinit var pageChips: LinearLayout
    private lateinit var deckGrid: GridLayout
    private lateinit var permissionsContainer: LinearLayout
    private lateinit var tvBrightnessValue: TextView
    private lateinit var seekBrightness: SeekBar
    private lateinit var rotationGroup: RadioGroup
    private lateinit var tvLog: TextView

    private val keyTiles = arrayOfNulls<ControlTileView>(6)
    private val buttonTiles = arrayOfNulls<ControlTileView>(3)
    private val knobTiles = arrayOfNulls<ControlTileView>(3)
    private var gridBuilt = false

    private val notificationPermissionLauncher =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val rotationIds = mapOf(
        R.id.rot0 to 0, R.id.rot90 to 90, R.id.rot180 to 180, R.id.rot270 to 270
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        store = ConfigStore(this)
        config = store.loadConfig()
        setContentView(R.layout.activity_main)

        bindViews()
        setupListeners()
        collectState()
        showLastCrashIfAny()

        if (Build.VERSION.SDK_INT >= 33 && !hasNotificationPermission()) {
            runCatching { notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
        runCatching { N3Service.start(this) }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        N3Service.start(this)
    }

    override fun onResume() {
        super.onResume()
        if (!gridBuilt) {
            if (deckGrid.width > 0) {
                buildDeckGrid()
            } else {
                // 首次布局完成前 deckGrid 宽度为 0（横屏时网格宽度取决于右栏实际宽度），等一次布局再建
                deckGrid.post {
                    if (!gridBuilt) {
                        buildDeckGrid()
                        runCatching { renderDeck() }
                    }
                }
            }
        }
        val page = N3Service.page.value
        config = store.loadConfig().also { it.currentPage = page.coerceIn(0, it.pages.size - 1) }
        // 单块 UI 出错不应该让整个页面闪退
        runCatching { renderSettings() }.onFailure { N3Service.log("UI", "渲染设置失败：${it.message}") }
        runCatching { renderDeck() }.onFailure { N3Service.log("UI", "渲染设备示意图失败：${it.message}") }
        runCatching { renderPermissions() }.onFailure { N3Service.log("UI", "渲染权限列表失败：${it.message}") }
    }

    /** 上一次运行时如果崩溃过，这里把堆栈直接显示出来，方便排查"闪退"。 */
    private fun showLastCrashIfAny() {
        val crash = com.n3deck.app.CrashLogger.readLastCrash(this) ?: return
        val text = TextView(this).apply {
            this.text = crash
            textSize = 11f
            setTextColor(0xFFEDF1F7.toInt())
            setTextIsSelectable(true)
            setPadding(dp(16), dp(10), dp(16), dp(10))
        }
        val scroll = ScrollView(this).apply { addView(text) }
        AlertDialog.Builder(this)
            .setTitle("上次启动时发生崩溃")
            .setView(scroll)
            .setPositiveButton("关闭", null)
            .setNeutralButton("复制") { d, _ ->
                val cm = getSystemService(ClipboardManager::class.java)
                cm?.setPrimaryClip(ClipData.newPlainText("N3 崩溃日志", crash))
                d.dismiss()
                toast("崩溃信息已复制")
            }
            .setNegativeButton("清除") { _, _ -> com.n3deck.app.CrashLogger.clear(this) }
            .show()
    }

    private fun bindViews() {
        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setOnMenuItemClickListener { item ->
            if (item.itemId == R.id.action_debug) {
                startActivity(Intent(this, DebugActivity::class.java))
                true
            } else {
                false
            }
        }
        statusDot = findViewById(R.id.statusDot)
        statusTitle = findViewById(R.id.statusTitle)
        statusDetail = findViewById(R.id.statusDetail)
        btnReconnect = findViewById(R.id.btnReconnect)
        tvPageInfo = findViewById(R.id.tvPageInfo)
        pageChips = findViewById(R.id.pageChips)
        deckGrid = findViewById(R.id.deckGrid)
        permissionsContainer = findViewById(R.id.permissionsContainer)
        tvBrightnessValue = findViewById(R.id.tvBrightnessValue)
        seekBrightness = findViewById(R.id.seekBrightness)
        rotationGroup = findViewById(R.id.rotationGroup)
        tvLog = findViewById(R.id.tvLog)
    }

    private fun setupListeners() {
        btnReconnect.setOnClickListener { N3Service.reconnect(this) }

        seekBrightness.max = 100
        seekBrightness.progress = config.brightness
        tvBrightnessValue.text = "${config.brightness}%"
        seekBrightness.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                tvBrightnessValue.text = "$progress%"
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {}

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                val value = seekBar?.progress ?: return
                config.brightness = value
                store.saveConfig(config)
                N3Service.setBrightness(this@MainActivity, value)
            }
        })

        rotationGroup.setOnCheckedChangeListener { _, checkedId ->
            val degrees = rotationIds[checkedId] ?: return@setOnCheckedChangeListener
            if (degrees != config.rotation) {
                config.rotation = degrees
                store.saveConfig(config)
                N3Service.refresh(this)
                toast("按键图标方向已设为 $degrees°")
            }
        }

        findViewById<MaterialButton>(R.id.btnRefresh).setOnClickListener {
            store.saveConfig(config)
            N3Service.refresh(this)
            toast("已请求 N3 刷新按键图标")
        }

        findViewById<MaterialButton>(R.id.btnHvac).setOnClickListener {
            showHvacSettings(this, config.hvac) { hvac ->
                config.hvac = hvac
                store.saveConfig(config)
                renderSettings()
                toast("车机空调设置已保存")
            }
        }
    }

    private fun collectState() {
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    N3Service.state.collect { st ->
                        runCatching { renderState(st) }
                    }
                }
                launch {
                    N3Service.logs.collect { lines ->
                        tvLog.text = if (lines.isEmpty()) "暂无日志" else lines.takeLast(8).joinToString("\n")
                    }
                }
                launch {
                    N3Service.page.collect { page ->
                        if (page != config.currentPage) {
                            config.currentPage = page.coerceIn(0, config.pages.size - 1)
                        }
                        if (gridBuilt) renderDeck()
                    }
                }
            }
        }
    }

    // ── 设备示意图 ───────────────────────────────────────────────────────────

    private fun buildDeckGrid() {
        deckGrid.removeAllViews()
        val gap = dp(3)
        // 竖屏：网格占满整行（屏幕宽 − 外层 14dp×2 − 卡片内边距 14dp×2）；
        // 横屏（layout-land）：网格在右栏卡片内，宽度取 deckGrid 实际测量值。
        val gridWidth = if (deckGrid.width > 0) {
            deckGrid.width
        } else {
            resources.displayMetrics.widthPixels - dp(14 * 4)
        }
        val cell = gridWidth / 5
        val keySize = cell - gap * 2

        // 6 个 LCD 键（2 行 × 3 列）
        for (i in 0 until 6) {
            val row = i / 3
            val col = i % 3
            val tile = ControlTileView(this).apply {
                shape = ControlTileView.Shape.SQUARE
                setOnClickListener { openKeyPicker(i) }
            }
            keyTiles[i] = tile
            val lp = GridLayout.LayoutParams(GridLayout.spec(row), GridLayout.spec(col)).apply {
                width = keySize
                height = keySize
                setMargins(gap, gap, gap, gap)
            }
            deckGrid.addView(tile, lp)
        }

        // 顶部大旋钮（占右侧 2×2 格）
        val bigKnob = ControlTileView(this).apply {
            shape = ControlTileView.Shape.BIG_KNOB
            setOnClickListener {
                showKnobDialog(this@MainActivity, 2, config.knobs[2].copyDeep()) { nb ->
                    applyKnobBinding(2, nb)
                }
            }
        }
        knobTiles[2] = bigKnob
        deckGrid.addView(
            bigKnob,
            GridLayout.LayoutParams(GridLayout.spec(0, 2), GridLayout.spec(3, 2)).apply {
                width = cell * 2 - gap * 2
                height = cell * 2 - gap * 2
                setMargins(gap, gap, gap, gap)
            }
        )

        // 底部 3 个无屏圆键
        for (i in 0 until 3) {
            val tile = ControlTileView(this).apply {
                shape = ControlTileView.Shape.CIRCLE
                setOnClickListener { openButtonPicker(i) }
            }
            buttonTiles[i] = tile
            deckGrid.addView(
                tile,
                GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(i)).apply {
                    width = keySize
                    height = keySize
                    setMargins(gap, gap, gap, gap)
                }
            )
        }

        // 底部两个小旋钮：左下 = 0，右下 = 1
        for (k in 0..1) {
            val tile = ControlTileView(this).apply {
                shape = ControlTileView.Shape.CIRCLE
                setOnClickListener {
                    showKnobDialog(this@MainActivity, k, config.knobs[k].copyDeep()) { nb ->
                        applyKnobBinding(k, nb)
                    }
                }
            }
            knobTiles[k] = tile
            deckGrid.addView(
                tile,
                GridLayout.LayoutParams(GridLayout.spec(2), GridLayout.spec(3 + k)).apply {
                    width = keySize
                    height = keySize
                    setMargins(gap, gap, gap, gap)
                }
            )
        }
        gridBuilt = true
    }

    private fun renderDeck() {
        if (!gridBuilt) return
        val page = config.currentPage.coerceIn(0, config.pages.size - 1)
        tvPageInfo.text = "页面 ${page + 1} / ${config.pages.size}"
        renderPageChips()

        for (i in 0 until 6) {
            val tile = keyTiles[i] ?: continue
            bindActionTile(tile, config.pages[page][i])
        }
        for (i in 0 until 3) {
            val tile = buttonTiles[i] ?: continue
            bindActionTile(tile, config.buttons[i])
        }
        for (k in 0 until 3) {
            val tile = knobTiles[k] ?: continue
            bindKnobTile(tile, config.knobs[k], big = k == 2)
        }
    }

    private fun bindActionTile(tile: ControlTileView, action: Action) {
        val icon = if (action.type == ActionType.OPEN_APP && action.arg.isNotEmpty()) {
            KeyRenderer.appIcon(this, action.arg)
        } else {
            null
        }
        tile.setContent(
            glyph = action.type.glyph,
            label = action.tileLabel(this),
            icon = icon,
            colors = KeyRenderer.categoryColors(action.type)
        )
    }

    private fun bindKnobTile(tile: ControlTileView, binding: com.n3deck.app.model.KnobBinding, big: Boolean) {
        val press = binding.press
        val pressShort = when {
            press.type == ActionType.NONE -> "未设"
            press.type == ActionType.OPEN_APP -> press.tileLabel(this)
            else -> press.type.short
        }
        val sub = if (big) "按下: $pressShort" else null
        tile.setContent(
            glyph = "⟳",
            label = binding.mode.short,
            sublabel = sub,
            colors = KeyRenderer.knobColors(binding.mode)
        )
    }

    private fun renderPageChips() {
        pageChips.removeAllViews()
        val count = config.pages.size
        for (p in 0 until count) {
            val selected = p == config.currentPage
            val btn = MaterialButton(
                this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
            ).apply {
                text = "第 ${p + 1} 页"
                textSize = 12f
                isAllCaps = false
                minWidth = 0
                minimumWidth = 0
                insetTop = 0
                insetBottom = 0
                setTextColor(if (selected) 0xFF1A1400.toInt() else 0xFF93A0B4.toInt())
                backgroundTintList = ColorStateList.valueOf(
                    if (selected) 0xFFFFC857.toInt() else 0xFF1E2634.toInt()
                )
                strokeColor = ColorStateList.valueOf(
                    if (selected) 0xFFFFC857.toInt() else 0xFF283246.toInt()
                )
                layoutParams = LinearLayout.LayoutParams(0, dp(34)).apply {
                    weight = 1f
                    marginEnd = if (p < count - 1) dp(6) else 0
                }
                setOnClickListener { switchPageFromUi(p) }
            }
            pageChips.addView(btn)
        }
    }

    private fun switchPageFromUi(page: Int) {
        if (page == config.currentPage) return
        config.currentPage = page
        store.saveConfig(config)
        renderDeck()
        N3Service.refresh(this)
    }

    private fun openKeyPicker(index: Int) {
        val current = config.pages[config.currentPage][index]
        ActionPickerSheet(this, "${N3Service.controlName(index)} · 选择功能", current, true) { picked ->
            config.pages[config.currentPage][index] = picked
            store.saveConfig(config)
            renderDeck()
            N3Service.refresh(this)
        }.show()
    }

    private fun openButtonPicker(index: Int) {
        val current = config.buttons[index]
        ActionPickerSheet(
            this, "${N3Service.controlName(6 + index)} · 选择功能", current, true
        ) { picked ->
            config.buttons[index] = picked
            store.saveConfig(config)
            renderDeck()
            N3Service.refresh(this)
        }.show()
    }

    private fun applyKnobBinding(index: Int, binding: com.n3deck.app.model.KnobBinding) {
        config.knobs[index] = binding
        store.saveConfig(config)
        renderDeck()
        N3Service.refresh(this)
        toast("${N3Service.knobName(index)} 已更新")
    }

    // ── 状态 / 设置 / 权限 ───────────────────────────────────────────────────

    private fun renderState(state: ConnState) {
        val colorRes: Int
        val title: String
        val detail: String
        when (state) {
            is ConnState.Connected -> {
                colorRes = R.color.green
                title = "已连接 · ${state.device}"
                detail = "VID:PID %04X:%04X · 6 个 LCD 键、3 个底部键、3 个旋钮已就绪".format(state.vid, state.pid)
            }
            is ConnState.WaitingPermission -> {
                colorRes = R.color.orange
                title = "等待 USB 授权"
                detail = "请在系统弹窗中点击「确定」，允许「N3 控制台」访问 ${state.device}"
            }
            is ConnState.Connecting -> {
                colorRes = R.color.orange
                title = "正在连接…"
                detail = state.device
            }
            is ConnState.Error -> {
                colorRes = R.color.red
                title = "连接异常"
                detail = state.message
            }
            is ConnState.Idle -> {
                colorRes = R.color.text_secondary
                title = "未连接"
                detail = state.hint
                    ?: "请使用 OTG 转接线把妙联宝 N3 插入手机，插入后会自动识别并请求授权。"
            }
        }
        statusDot.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(this, colorRes))
        statusTitle.text = title
        statusDetail.text = detail
        btnReconnect.text = if (state is ConnState.Connected) "重新连接" else "连接设备"
    }

    private fun renderSettings() {
        seekBrightness.progress = config.brightness
        tvBrightnessValue.text = "${config.brightness}%"
        val id = when (config.rotation) {
            0 -> R.id.rot0
            90 -> R.id.rot90
            180 -> R.id.rot180
            else -> R.id.rot270
        }
        if (rotationGroup.checkedRadioButtonId != id) rotationGroup.check(id)

        val ac = config.hvac
        val acKnobs = config.knobs.mapIndexedNotNull { i, k ->
            when (k.mode) {
                com.n3deck.app.model.KnobMode.AC_TEMP -> "${N3Service.knobName(i)}=温度"
                com.n3deck.app.model.KnobMode.AC_FAN -> "${N3Service.knobName(i)}=风量"
                else -> null
            }
        }
        val bcCount = (config.pages.flatten() + config.buttons).count {
            it.type == com.n3deck.app.model.ActionType.SEND_BROADCAST
        }
        findViewById<android.widget.TextView>(R.id.tvHvacSummary).text = buildString {
            append("下发方式：").append(ac.backend.label)
            append("　温度 ").append(ac.tempMin).append("–").append(ac.tempMax).append("℃")
            append("，每格 ").append(ac.tempStep).append("℃")
            append("　风量 ").append(ac.fanMin).append("–").append(ac.fanMax).append(" 档")
            append("\n旋钮：").append(if (acKnobs.isEmpty()) "未分配" else acKnobs.joinToString("、"))
            append("　广播按键：").append(bcCount).append(" 个")
        }
    }

    private data class PermRow(
        val title: String,
        val desc: String,
        val granted: Boolean,
        val action: () -> Unit
    )

    private fun renderPermissions() {
        permissionsContainer.removeAllViews()
        val rows = listOf(
            PermRow(
                "无障碍服务", "返回、主屏、截屏、滑动等系统动作",
                N3AccessibilityService.isEnabled(this)
            ) { openSettings(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) },
            PermRow(
                "通知使用权", "控制其它应用的播放 / 暂停 / 切歌",
                N3NotificationListener.isEnabled(this)
            ) { openSettings(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) },
            PermRow(
                "修改系统设置", "调节屏幕亮度、切换自动旋转",
                Settings.System.canWrite(this)
            ) {
                openSettings(
                    Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, Uri.parse("package:$packageName"))
                )
            },
            PermRow(
                "悬浮窗", "从后台直接打开应用或设置页",
                Settings.canDrawOverlays(this)
            ) {
                openSettings(
                    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                )
            },
            PermRow(
                "通知权限", "保持前台服务通知可见（Android 13+）",
                hasNotificationPermission()
            ) {
                if (Build.VERSION.SDK_INT >= 33) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    openSettings(
                        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                            .putExtra(Settings.EXTRA_APP_PACKAGE, packageName)
                    )
                }
            }
        )

        rows.forEachIndexed { index, row ->
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(0, dp(9), 0, dp(9))
            }
            val textBox = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            }
            textBox.addView(TextView(this).apply {
                text = row.title
                textSize = 14f
                setTextColor(0xFFEDF1F7.toInt())
            })
            textBox.addView(TextView(this).apply {
                text = row.desc
                textSize = 11.5f
                setTextColor(0xFF93A0B4.toInt())
                setPadding(0, dp(2), 0, 0)
            })
            item.addView(textBox)

            item.addView(TextView(this).apply {
                text = if (row.granted) "已开启" else "未开启"
                textSize = 12f
                setTextColor(if (row.granted) 0xFF5BD48A.toInt() else 0xFFFFA94D.toInt())
                setPadding(dp(6), 0, dp(6), 0)
            })

            item.addView(
                MaterialButton(
                    this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
                ).apply {
                    text = if (row.granted) "查看" else "开启"
                    textSize = 12f
                    isAllCaps = false
                    minWidth = 0
                    minimumWidth = dp(62)
                    insetTop = 0
                    insetBottom = 0
                    setTextColor(0xFFEDF1F7.toInt())
                    setOnClickListener { row.action() }
                },
                LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(34))
            )
            permissionsContainer.addView(item)

            if (index < rows.size - 1) {
                permissionsContainer.addView(View(this).apply {
                    layoutParams = LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, 1
                    ).apply { topMargin = dp(1); bottomMargin = dp(1) }
                    setBackgroundColor(0x14FFFFFF)
                })
            }
        }
    }

    private fun openSettings(intent: Intent) {
        try {
            startActivity(intent)
        } catch (t: Throwable) {
            toast("无法打开系统设置页：${t.message}")
        }
    }

    private fun hasNotificationPermission(): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}