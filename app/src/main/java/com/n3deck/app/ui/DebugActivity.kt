package com.n3deck.app.ui

import android.content.Context
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.button.MaterialButton
import com.google.android.material.checkbox.MaterialCheckBox
import com.n3deck.app.N3Service
import com.n3deck.app.R
import com.n3deck.app.byd.BydAcBridge
import com.n3deck.app.byd.BydSeatBridge
import com.n3deck.app.byd.HvacController
import com.n3deck.app.data.ConfigStore
import com.n3deck.app.usb.UsbDeviceCatalog
import kotlinx.coroutines.launch

/** 调试页：列出手机上的全部 USB 设备，支持手动连接 / 重新初始化 / 清屏 / 亮度 / 断开，并查看完整日志。 */
class DebugActivity : AppCompatActivity() {

    private lateinit var store: ConfigStore
    private lateinit var usbManager: UsbManager
    private lateinit var usbContainer: LinearLayout
    private lateinit var tvLog: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_debug)
        store = ConfigStore(this)
        usbManager = getSystemService(Context.USB_SERVICE) as UsbManager

        findViewById<MaterialToolbar>(R.id.toolbar).setNavigationOnClickListener { finish() }
        usbContainer = findViewById(R.id.usbContainer)
        tvLog = findViewById(R.id.tvLog)

        findViewById<MaterialButton>(R.id.btnRescan).setOnClickListener { renderDevices() }
        findViewById<MaterialButton>(R.id.btnReinit).setOnClickListener {
            N3Service.reinitialize(this)
            toast("已发送：重新初始化并刷新图标")
        }
        findViewById<MaterialButton>(R.id.btnClear).setOnClickListener {
            N3Service.clearScreen(this)
            toast("已发送：清空 N3 屏幕")
        }
        findViewById<MaterialButton>(R.id.btnBright100).setOnClickListener {
            N3Service.setBrightness(this, 100)
            toast("已发送：屏幕亮度 100%")
        }
        findViewById<MaterialButton>(R.id.btnDisconnect).setOnClickListener {
            N3Service.disconnect(this)
            toast("已断开")
        }
        findViewById<MaterialButton>(R.id.btnClearLog).setOnClickListener { N3Service.clearLogs() }

        setupAcPanel()

        findViewById<MaterialCheckBox>(R.id.cbAllowUnknown).apply {
            isChecked = store.allowUnknownHid()
            setOnCheckedChangeListener { _, checked ->
                store.setAllowUnknownHid(checked)
                toast(if (checked) "已开启兼容模式：自动连接未列出的 HID 设备" else "已关闭兼容模式")
            }
        }

        renderDevices()

        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch {
                    N3Service.logs.collect { lines ->
                        tvLog.text = if (lines.isEmpty()) "暂无日志" else lines.joinToString("\n")
                    }
                }
            }
        }
    }

    override fun onResume() {
        super.onResume()
        renderDevices()
    }

    /** 车机空调测试面板：用来确认车机到底认哪套接口、参数怎么填 */
    private fun setupAcPanel() {
        val tvAc = findViewById<TextView>(R.id.tvAcState)

        fun cfg() = runCatching { store.loadConfig().hvac }
            .getOrDefault(com.n3deck.app.model.HvacConfig())

        fun refreshState() {
            runCatching {
                val st = HvacController.readState(this, cfg())
                tvAc.text = buildString {
                    append(st.detail)
                    append("\n温度=")
                    append(st.temp?.let { "$it℃" } ?: "读取失败")
                    append("　风量=").append(st.fan?.toString() ?: "读取失败")
                    append("　开关=").append(
                        when (st.powerOn) {
                            true -> "开"; false -> "关"; null -> "未知"
                        }
                    )
                    val err = BydAcBridge.lastError()
                    if (err != null) append("\n最近错误：").append(err)
                }
            }.onFailure { tvAc.text = "读取异常：${it.message}" }
        }

        findViewById<MaterialButton>(R.id.btnAcRead).setOnClickListener {
            HvacController.resetCache()
            refreshState()
        }
        findViewById<MaterialButton>(R.id.btnAcTempUp).setOnClickListener {
            HvacController.nudgeTemp(this, cfg(), 1); refreshState()
        }
        findViewById<MaterialButton>(R.id.btnAcTempDown).setOnClickListener {
            HvacController.nudgeTemp(this, cfg(), -1); refreshState()
        }
        findViewById<MaterialButton>(R.id.btnAcFanUp).setOnClickListener {
            HvacController.nudgeFan(this, cfg(), 1); refreshState()
        }
        findViewById<MaterialButton>(R.id.btnAcFanDown).setOnClickListener {
            HvacController.nudgeFan(this, cfg(), -1); refreshState()
        }
        findViewById<MaterialButton>(R.id.btnAcPower).setOnClickListener {
            HvacController.togglePower(this, cfg()); refreshState()
        }

        // 新增：制冷/制热切换、座椅加热/通风、接口探测（直接挂到按钮所在容器末尾）
        val panel = findViewById<MaterialButton>(R.id.btnAcPower).parent as? LinearLayout
        if (panel != null) {
            fun addBtn(text: String, onClick: () -> Unit) {
                panel.addView(MaterialButton(this).apply {
                    this.text = text
                    textSize = 12f
                    setOnClickListener { onClick() }
                })
            }
            addBtn("制冷 / 制热切换") {
                val r = HvacController.toggleAcMode(this, cfg())
                refreshState()
                tvAc.append("\n冷热切换：$r")
            }
            addBtn("座椅加热 开关/切档") {
                val r = HvacController.seatCycle(this, cfg(), heat = true)
                refreshState()
                tvAc.append("\n座椅加热：$r")
                BydSeatBridge.lastMethod?.let { tvAc.append(" · $it") }
            }
            addBtn("座椅通风 开关/切档") {
                val r = HvacController.seatCycle(this, cfg(), heat = false)
                refreshState()
                tvAc.append("\n座椅通风：$r")
                BydSeatBridge.lastMethod?.let { tvAc.append(" · $it") }
            }
            addBtn("探测 BYD 座椅 / 冷热接口") {
                val seat = BydSeatBridge.dumpMethods(this)
                val ac = BydAcBridge.dumpMethods(this) { n ->
                    val l = n.lowercase()
                    "mode" in l || "heat" in l || "cool" in l || "cold" in l || "compressor" in l
                }
                val text = buildString {
                    append("空调设备存在=").append(BydAcBridge.isPresent())
                    append("，座椅设备存在=").append(BydSeatBridge.isPresent())
                    append("\n空调方法候选：").append(if (ac.isEmpty()) "（无）" else "\n" + ac.joinToString("\n"))
                    append("\n座椅方法候选：").append(if (seat.isEmpty()) "（无）" else "\n" + seat.joinToString("\n"))
                }
                tvAc.text = text
                N3Service.log("HVAC", "接口探测：" + text.replace("\n", " | "))
            }
        }
    }

    private fun renderDevices() {
        usbContainer.removeAllViews()
        val devices: List<UsbDevice> = try {
            usbManager.deviceList.values.sortedBy { it.deviceName }
        } catch (t: Throwable) {
            emptyList()
        }

        if (devices.isEmpty()) {
            usbContainer.addView(TextView(this).apply {
                text = "未检测到任何 USB 设备。\n请确认已用 OTG 转接线把妙联宝 N3 插入手机（部分手机需在设置中开启 OTG）。"
                textSize = 13f
                setTextColor(0xFF93A0B4.toInt())
                setPadding(0, dp(8), 0, dp(8))
            })
            return
        }

        for (device in devices) {
            usbContainer.addView(buildDeviceRow(device))
        }
    }

    private fun buildDeviceRow(device: UsbDevice): View {
        val known = UsbDeviceCatalog.match(device)
        val hasIo = UsbDeviceCatalog.hasIoEndpointPair(device)
        val granted = try {
            usbManager.hasPermission(device)
        } catch (t: Throwable) {
            false
        }

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, dp(9), 0, dp(9))
            isClickable = true
        }

        val title = TextView(this).apply {
            text = (known?.name ?: device.productName?.takeIf { it.isNotBlank() } ?: "未知 USB 设备") +
                " · " + UsbDeviceCatalog.vidPid(device)
            textSize = 15f
            setTextColor(0xFFEDF1F7.toInt())
            paint.isFakeBoldText = true
        }
        box.addView(title)

        box.addView(TextView(this).apply {
            text = "product=${device.productName ?: "-"} · manufacturer=${device.manufacturerName ?: "-"}\n" +
                UsbDeviceCatalog.interfaceSummary(device)
            textSize = 11f
            setTextColor(0xFF93A0B4.toInt())
            setPadding(0, dp(2), 0, 0)
        })

        val statusText: String
        val statusColor: Int
        when {
            known != null -> {
                statusText = "✓ 已知 N3 型号（协议 v${known.protocol}）"
                statusColor = 0xFF5BD48A.toInt()
            }
            hasIo -> {
                statusText = "未列出的 HID 设备，可点击「尝试连接」按 N3 协议打开"
                statusColor = 0xFFFFA94D.toInt()
            }
            else -> {
                statusText = "没有可用的 IN/OUT 端点，无法按 N3 协议通信"
                statusColor = 0xFF93A0B4.toInt()
            }
        }
        box.addView(TextView(this).apply {
            text = statusText + if (granted) " · 已授权" else " · 未授权"
            textSize = 12f
            setTextColor(statusColor)
            setPadding(0, dp(3), 0, 0)
        })

        val button = MaterialButton(
            this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
        ).apply {
            text = if (granted) "连接此设备" else "授权并连接"
            textSize = 13f
            isAllCaps = false
            setTextColor(0xFFEDF1F7.toInt())
            setOnClickListener {
                N3Service.connectDevice(this@DebugActivity, device.deviceName)
                toast("正在连接 ${UsbDeviceCatalog.vidPid(device)}，请留意授权弹窗与下方日志")
            }
        }
        box.addView(
            button,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(6) }
        )

        val wrap = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(box)
            addView(View(this@DebugActivity).apply {
                layoutParams = LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 1
                ).apply { bottomMargin = dp(2) }
                setBackgroundColor(0x14FFFFFF)
            })
        }
        return wrap
    }

    private fun dp(value: Int): Int =
        (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}