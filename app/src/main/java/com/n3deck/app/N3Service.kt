package com.n3deck.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.BitmapFactory
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.n3deck.app.actions.ActionExecutor
import com.n3deck.app.byd.HvacController
import com.n3deck.app.data.ConfigStore
import com.n3deck.app.model.Action
import com.n3deck.app.model.ActionType
import com.n3deck.app.model.DeckConfig
import com.n3deck.app.model.KnobMode
import com.n3deck.app.ui.KeyRenderer
import com.n3deck.app.ui.MainActivity
import com.n3deck.app.usb.N3Event
import com.n3deck.app.usb.N3Protocol
import com.n3deck.app.usb.N3Transport
import com.n3deck.app.usb.UsbDeviceCatalog
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

sealed class ConnState {
    data class Idle(val hint: String? = null) : ConnState()
    data class WaitingPermission(val device: String) : ConnState()
    data class Connecting(val device: String) : ConnState()
    data class Connected(val device: String, val vid: Int, val pid: Int) : ConnState()
    data class Error(val message: String) : ConnState()
}

/**
 * 前台服务：独占 USB 连接，负责协议收发、心跳、按键事件分发、LCD 图标渲染。
 */
class N3Service : Service() {

    companion object {
        private const val TAG = "N3Deck"
        private const val CHANNEL_ID = "n3_connection"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.n3deck.app.action.START"
        const val ACTION_RECONNECT = "com.n3deck.app.action.RECONNECT"
        const val ACTION_REFRESH = "com.n3deck.app.action.REFRESH"
        const val ACTION_SET_BRIGHTNESS = "com.n3deck.app.action.SET_BRIGHTNESS"
        const val ACTION_CONNECT_DEVICE = "com.n3deck.app.action.CONNECT_DEVICE"
        const val ACTION_REINIT = "com.n3deck.app.action.REINIT"
        const val ACTION_CLEAR = "com.n3deck.app.action.CLEAR"
        const val ACTION_DISCONNECT = "com.n3deck.app.action.DISCONNECT"
        private const val ACTION_USB_PERMISSION = "com.n3deck.app.USB_PERMISSION"
        private const val EXTRA_VALUE = "value"
        private const val EXTRA_DEVICE = "device"

        private const val HEARTBEAT_INTERVAL_MS = 10_000L
        private const val SCROLL_THROTTLE_MS = 260L
        /** 音量旋钮节流：固件一格可能连发多个旋转事件，过快会一次跳好几档 */
        private const val VOLUME_THROTTLE_MS = 70L
        /** 空调旋钮的节流：旋钮一格一个事件，太密会把车机空调接口打爆 */
        private const val HVAC_THROTTLE_MS = 120L
        private const val MAX_LOGS = 200

        private val _state = MutableStateFlow<ConnState>(ConnState.Idle())
        val state: StateFlow<ConnState> = _state

        private val _logs = MutableStateFlow<List<String>>(emptyList())
        val logs: StateFlow<List<String>> = _logs

        private val _page = MutableStateFlow(0)
        val page: StateFlow<Int> = _page

        private val logsLock = Any()
        private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

        fun log(tag: String, msg: String) {
            val line = "${timeFormat.format(Date())} [$tag] $msg"
            Log.i(TAG, line)
            synchronized(logsLock) {
                val list = _logs.value
                _logs.value = if (list.size >= MAX_LOGS) list.drop(60) + line else list + line
            }
        }

        fun clearLogs() {
            synchronized(logsLock) { _logs.value = emptyList() }
        }

        fun controlName(index: Int): String = when (index) {
            in 0..5 -> "LCD 键 ${index + 1}"
            in 6..8 -> "底部键 ${index - 5}"
            in 9..11 -> knobName(index - 9) + " 按下"
            else -> "控件$index"
        }

        fun knobName(knob: Int): String = when (knob) {
            0 -> "左下旋钮"
            1 -> "右下旋钮"
            2 -> "顶部大旋钮"
            else -> "旋钮$knob"
        }

        // ── 供 Activity / 调试页调用的静态入口 ───────────────────────────────

        fun start(ctx: Context) = send(ctx, Intent(ctx, N3Service::class.java).setAction(ACTION_START))

        fun reconnect(ctx: Context) = send(ctx, Intent(ctx, N3Service::class.java).setAction(ACTION_RECONNECT))

        fun refresh(ctx: Context) = send(ctx, Intent(ctx, N3Service::class.java).setAction(ACTION_REFRESH))

        fun setBrightness(ctx: Context, value: Int) = send(
            ctx,
            Intent(ctx, N3Service::class.java).setAction(ACTION_SET_BRIGHTNESS).putExtra(EXTRA_VALUE, value)
        )

        fun connectDevice(ctx: Context, deviceName: String) = send(
            ctx,
            Intent(ctx, N3Service::class.java).setAction(ACTION_CONNECT_DEVICE).putExtra(EXTRA_DEVICE, deviceName)
        )

        fun reinitialize(ctx: Context) = send(ctx, Intent(ctx, N3Service::class.java).setAction(ACTION_REINIT))

        fun clearScreen(ctx: Context) = send(ctx, Intent(ctx, N3Service::class.java).setAction(ACTION_CLEAR))

        fun disconnect(ctx: Context) = send(ctx, Intent(ctx, N3Service::class.java).setAction(ACTION_DISCONNECT))

        private fun send(ctx: Context, intent: Intent) {
            try {
                ContextCompat.startForegroundService(ctx.applicationContext, intent)
            } catch (t: Throwable) {
                log("SERVICE", "启动服务失败：${t.message}")
            }
        }
    }

    private lateinit var store: ConfigStore
    private lateinit var usbManager: UsbManager
    private val control = Executors.newSingleThreadExecutor { r -> Thread(r, "n3-control").apply { isDaemon = true } }
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var transport: N3Transport? = null

    @Volatile
    private var running = false

    @Volatile
    private var currentConfig: DeckConfig? = null

    private var readThread: Thread? = null
    private var lastHeartbeatAt = 0L
    private var lastScrollAt = 0L
    private var lastVolumeAt = 0L
    private var lastHvacAt = 0L
    private var lastWakeAt = 0L

    private val usbReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ACTION_USB_PERMISSION -> {
                    val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    val granted = intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)
                    if (granted && device != null) {
                        log("USB", "已获得 USB 访问权限")
                        control.execute { connectDevice(device) }
                    } else {
                        log("USB", "用户拒绝了 USB 访问权限")
                        setState(ConnState.Error("未授予 USB 访问权限，无法与 N3 通信"))
                    }
                }
                UsbManager.ACTION_USB_DEVICE_ATTACHED -> {
                    log("USB", "检测到 USB 设备插入")
                    control.execute { scanAndConnect() }
                }
                UsbManager.ACTION_USB_DEVICE_DETACHED -> {
                    val device: UsbDevice? = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE)
                    val current = transport?.device
                    if (device != null && current != null && device.deviceName == current.deviceName) {
                        log("USB", "设备已拔出")
                        control.execute { disconnectInternal("设备已拔出") }
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        store = ConfigStore(this)
        usbManager = getSystemService(UsbManager::class.java)
        createNotificationChannel()
        startAsForeground("等待连接 N3 设备")
        val filter = IntentFilter().apply {
            addAction(ACTION_USB_PERMISSION)
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }
        ContextCompat.registerReceiver(this, usbReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
        val ver = runCatching {
            packageManager.getPackageInfo(packageName, 0).versionName
        }.getOrNull() ?: "?"
        log("SERVICE", "服务已启动 · v$ver")
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> control.execute { scanAndConnect() }
            ACTION_RECONNECT -> control.execute {
                disconnectInternal(null)
                scanAndConnect()
            }
            ACTION_REFRESH -> control.execute { applyConfigAndRender() }
            ACTION_SET_BRIGHTNESS -> {
                val value = intent?.getIntExtra(EXTRA_VALUE, -1) ?: -1
                if (value >= 0) control.execute { sendBrightness(value) }
            }
            ACTION_CONNECT_DEVICE -> {
                val name = intent?.getStringExtra(EXTRA_DEVICE)
                control.execute { scanAndConnect(preferredName = name, allowAny = true) }
            }
            ACTION_REINIT -> control.execute { reinitialize() }
            ACTION_CLEAR -> control.execute { clearScreen() }
            ACTION_DISCONNECT -> control.execute { disconnectInternal("已手动断开") }
        }
        return START_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        running = false
        runCatching { unregisterReceiver(usbReceiver) }
        readThread?.interrupt()
        runCatching { transport?.close() }
        transport = null
        control.shutdownNow()
        super.onDestroy()
    }

    // ── 连接管理（仅在 control 单线程中执行） ─────────────────────────────────

    private fun scanAndConnect(preferredName: String? = null, allowAny: Boolean = false) {
        if (transport != null) {
            applyConfigAndRender()
            return
        }
        val all = usbManager.deviceList.values.toList()
        val allowUnknown = store.allowUnknownHid()

        val candidates = all.filter { d ->
            val known = UsbDeviceCatalog.isKnown(d)
            val named = preferredName != null && d.deviceName == preferredName
            val fallback = (named && allowAny) || (allowUnknown && UsbDeviceCatalog.hasIoEndpointPair(d))
            (known || fallback) && UsbDeviceCatalog.hasIoEndpointPair(d)
        }.sortedBy { d -> if (preferredName != null && d.deviceName == preferredName) 0 else 1 }

        if (candidates.isEmpty()) {
            if (all.any { UsbDeviceCatalog.isKnown(it) }) {
                log("USB", "发现 N3 设备，但接口结构异常（没有可用的 IN/OUT 端点）")
                setState(ConnState.Error("设备接口异常：未找到可用的 IN/OUT 端点"))
            } else {
                log("USB", "未发现妙联宝 N3（当前枚举到 ${all.size} 个 USB 设备）")
                setState(ConnState.Idle("请使用 OTG 转接线连接妙联宝 N3，然后点击「重新连接」"))
            }
            return
        }

        val device = candidates.first()
        if (!usbManager.hasPermission(device)) {
            log("USB", "请求 USB 访问权限：${deviceLabel(device)}")
            setState(ConnState.WaitingPermission(deviceLabel(device)))
            try {
                usbManager.requestPermission(device, permissionPendingIntent())
            } catch (t: Throwable) {
                log("USB", "请求权限失败：${t.message}")
                setState(ConnState.Error("无法请求 USB 权限：${t.message}"))
            }
            return
        }
        connectDevice(device)
    }

    private fun connectDevice(device: UsbDevice) {
        val existing = transport
        if (existing != null) {
            if (existing.device.deviceName == device.deviceName) {
                // 系统可能连续多次回调权限结果；已连接同一设备时不重复渲染
                return
            }
            disconnectInternal(null)
        }

        setState(ConnState.Connecting(deviceLabel(device)))
        val t = N3Transport(usbManager, device)
        try {
            val info = t.open()
            log("USB", "已打开 ${deviceLabel(device)}：$info")
            log("USB", "设备接口全览：${UsbDeviceCatalog.interfaceSummary(device)}")

            val cfg = store.loadConfig()
            // 初始化序列：DIS → 亮度 0 → 目标亮度 → 清屏 → STP
            if (!t.write(N3Protocol.cmdDisconnect())) {
                throw IllegalStateException("写入初始化命令失败（接口可能被系统占用或不可写）")
            }
            t.write(N3Protocol.cmdBrightness(0))
            t.write(N3Protocol.cmdBrightness(cfg.brightness))
            t.write(N3Protocol.cmdClearAll())
            t.write(N3Protocol.cmdStop())

            transport = t
            currentConfig = cfg
            _page.value = cfg.currentPage
            lastHeartbeatAt = SystemClock.elapsedRealtime()

            val known = UsbDeviceCatalog.match(device)
            setState(ConnState.Connected(deviceLabel(device), device.vendorId, device.productId))
            updateNotification("已连接 · ${deviceLabel(device)}")
            log("N3", "初始化完成（${known?.name ?: "N3 兼容设备"}，协议 v${known?.protocol ?: 3}）")

            renderLcdKeys(t, cfg)
            startReadLoop(t)
        } catch (t2: Throwable) {
            log("N3", "连接失败：${t2.message}")
            runCatching { t.close() }
            transport = null
            currentConfig = null
            setState(ConnState.Error("连接失败：${t2.message}"))
            updateNotification("连接失败 · 点按查看")
        }
    }

    private fun disconnectInternal(reason: String?) {
        running = false
        readThread?.interrupt()
        readThread = null
        val t = transport
        transport = null
        currentConfig = null
        runCatching { t?.close() }
        if (reason != null) log("N3", reason)
        setState(ConnState.Idle(reason))
        updateNotification("等待连接 N3 设备")
    }

    // ── 读循环（独立线程） ───────────────────────────────────────────────────

    private fun startReadLoop(t: N3Transport) {
        running = true
        val proto = UsbDeviceCatalog.match(t.device)?.protocol ?: 3
        val singleState = proto <= 2
        val decoder = N3Protocol.EventDecoder(singleState)
        val inputs = t.inputEndpoints()
        val epText = inputs.joinToString("、") {
            "0x%02X(接口%d%s)".format(it.endpoint.address, it.interfaceId, if (it.primary) "主" else "备")
        }
        log("N3", "输入监听启动 · 协议 v$proto${if (singleState) "单状态" else "双状态"} · 端点 $epText · 等待按键数据…")

        val loops = java.util.concurrent.atomic.AtomicInteger(0)
        val packets = java.util.concurrent.atomic.AtomicInteger(0)
        val parsedLogs = java.util.concurrent.atomic.AtomicInteger(0)
        val rawLogs = java.util.concurrent.atomic.AtomicInteger(0)
        val lastStatAt = java.util.concurrent.atomic.AtomicLong(SystemClock.elapsedRealtime())

        val threads = inputs.mapIndexed { idx, info ->
            val isPrimary = idx == 0
            Thread({
                val buf = ByteArray(N3Protocol.IN_REPORT_SIZE)
                try {
                    while (running && transport === t) {
                        val n = t.readFrom(info.endpoint, buf, 200)
                        loops.incrementAndGet()
                        val now = SystemClock.elapsedRealtime()
                        if (isPrimary) {
                            if (now - lastStatAt.get() >= 30_000L) {
                                lastStatAt.set(now)
                                log("N3", "读线程运行中：已循环 ${loops.get()} 次，收到数据包 ${packets.get()} 个")
                            }
                            if (now - lastHeartbeatAt >= HEARTBEAT_INTERVAL_MS) {
                                lastHeartbeatAt = now
                                if (!t.write(N3Protocol.cmdHeartbeat())) {
                                    log("N3", "心跳发送失败，设备可能已断开")
                                    control.execute { if (transport === t) disconnectInternal("设备连接已断开") }
                                    break
                                }
                            }
                        }
                        if (n > 0) {
                            packets.incrementAndGet()
                            val event = decoder.parse(buf, n)
                            if (event != null) {
                                val k = parsedLogs.incrementAndGet()
                                if (k <= 12) {
                                    log(
                                        "EVT",
                                        "输入包 #$k 端点=0x%02X len=$n hex=${N3Protocol.hex(buf, n, 16)}"
                                            .format(info.endpoint.address)
                                    )
                                }
                                onEvent(event)
                            } else {
                                // 诊断：收到无法解析的输入包时把前 24 字节写进日志（前 8 个包 + 之后每 50 个包记一次）
                                val r = rawLogs.incrementAndGet()
                                if (r <= 8 || r % 50 == 0) {
                                    log(
                                        "EVT",
                                        "未识别输入包 #$r 端点=0x%02X len=$n hex=${N3Protocol.hex(buf, n, 24)}"
                                            .format(info.endpoint.address)
                                    )
                                }
                            }
                        } else if (isPrimary && !t.isDevicePresent()) {
                            control.execute { if (transport === t) disconnectInternal("设备已拔出") }
                            break
                        }
                    }
                } catch (e: Throwable) {
                    log("N3", "读线程异常退出(0x%02X)：${e.javaClass.simpleName}: ${e.message}".format(info.endpoint.address))
                }
            }, "n3-read-$idx").apply { isDaemon = true; start() }
        }
        readThread = threads.firstOrNull()
    }

    private fun onEvent(event: N3Event) {
        when (event) {
            is N3Event.Key -> {
                if (event.pressed) {
                    val name = controlName(event.index)
                    log("KEY", "$name 按下")
                    runCatching {
                        updateNotification("已连接 · $name 按下")
                    }
                    // 动作与亮屏都放到控制线程，避免阻塞读线程（心跳/收包）
                    control.execute {
                        wakeScreenOnInput(name)
                        handlePress(event.index)
                    }
                }
            }
            is N3Event.KnobRotate -> {
                val name = knobName(event.knob)
                log("KNOB", "$name ${if (event.delta > 0) "顺时针" else "逆时针"}")
                control.execute {
                    wakeScreenOnInput(name)
                    handleKnobRotate(event.knob, event.delta)
                }
            }
            is N3Event.Raw -> log("EVT", "未知事件码 0x%02X state=%d".format(event.code, event.state))
        }
    }

    // ── 动作分发 ─────────────────────────────────────────────────────────────

    /**
     * N3 V3 息屏/待机后固件不再点亮 LCD，需要主机重发「DIS（唤醒屏幕）+ LIG（亮度）+ STP」才会恢复显示。
     * 收到按键/旋钮输入时顺带做一次唤醒（同一时刻的连续输入只唤醒一次）。
     */
    private fun wakeScreenOnInput(reason: String) {
        val t = transport ?: return
        val now = SystemClock.elapsedRealtime()
        if (now - lastWakeAt < 700L) return
        lastWakeAt = now
        val cfg = currentConfig ?: store.loadConfig().also { currentConfig = it }
        val ok = t.write(N3Protocol.cmdDisconnect()) &&
            t.write(N3Protocol.cmdBrightness(cfg.brightness)) &&
            t.write(N3Protocol.cmdStop())
        log("N3", "输入触发亮屏（$reason）：${if (ok) "已发送" else "发送失败"}")
    }

    private fun handlePress(index: Int) {
        val cfg = currentConfig ?: store.loadConfig().also { currentConfig = it }
        val action: Action = when (index) {
            in 0..5 -> cfg.pages.getOrNull(cfg.currentPage)?.getOrNull(index) ?: Action.NONE
            in 6..8 -> cfg.buttons.getOrNull(index - 6) ?: Action.NONE
            in 9..11 -> cfg.knobs.getOrNull(index - 9)?.press ?: Action.NONE
            else -> Action.NONE
        }
        dispatchAction(cfg, action)
    }

    private fun dispatchAction(cfg: DeckConfig, action: Action) {
        when (action.type) {
            ActionType.NONE -> Unit
            ActionType.PAGE_NEXT -> switchPage(cfg, 1)
            ActionType.PAGE_PREV -> switchPage(cfg, -1)
            else -> {
                log("ACTION", action.describe(this))
                ActionExecutor.execute(this, action, cfg.hvac)
            }
        }
    }

    private fun handleKnobRotate(knob: Int, delta: Int) {
        val cfg = currentConfig ?: return
        val kb = cfg.knobs.getOrNull(knob) ?: return
        when (kb.mode) {
            KnobMode.NONE -> Unit
            KnobMode.VOLUME -> {
                // 音量每格固定 1 档（kb.step 是亮度步长，不能拿来跳音量），并做 70ms 节流
                val now = SystemClock.elapsedRealtime()
                if (now - lastVolumeAt >= VOLUME_THROTTLE_MS) {
                    lastVolumeAt = now
                    ActionExecutor.adjustVolume(this, kb.arg, if (delta > 0) 1 else -1)
                }
            }
            KnobMode.BRIGHTNESS -> {
                val step = kb.step.coerceAtLeast(1)
                ActionExecutor.adjustBrightness(this, if (delta > 0) step else -step)
            }
            KnobMode.SCROLL -> {
                val now = SystemClock.elapsedRealtime()
                if (now - lastScrollAt >= SCROLL_THROTTLE_MS) {
                    lastScrollAt = now
                    ActionExecutor.execute(
                        this,
                        Action(if (delta > 0) ActionType.SWIPE_UP else ActionType.SWIPE_DOWN)
                    )
                }
            }
            KnobMode.MEDIA_SWITCH -> ActionExecutor.mediaKey(
                this, if (delta > 0) KeyEvent.KEYCODE_MEDIA_NEXT else KeyEvent.KEYCODE_MEDIA_PREVIOUS
            )
            KnobMode.PAGE_SWITCH -> switchPage(cfg, delta)
            KnobMode.AC_TEMP -> {
                val now = SystemClock.elapsedRealtime()
                if (now - lastHvacAt >= HVAC_THROTTLE_MS) {
                    lastHvacAt = now
                    HvacController.nudgeTemp(this, cfg.hvac, delta)
                }
            }
            KnobMode.AC_FAN -> {
                val now = SystemClock.elapsedRealtime()
                if (now - lastHvacAt >= HVAC_THROTTLE_MS) {
                    lastHvacAt = now
                    HvacController.nudgeFan(this, cfg.hvac, delta)
                }
            }
            KnobMode.CUSTOM -> dispatchAction(cfg, if (delta > 0) kb.cw else kb.ccw)
        }
    }

    private fun switchPage(cfg: DeckConfig, delta: Int) {
        val count = cfg.pages.size
        if (count <= 1) return
        val next = ((cfg.currentPage + delta) % count + count) % count
        if (next == cfg.currentPage) return
        cfg.currentPage = next
        _page.value = next
        store.saveConfig(cfg)
        log("PAGE", "切换至第 ${next + 1} 页")
        control.execute {
            val t = transport ?: return@execute
            renderLcdKeys(t, cfg)
        }
    }

    // ── 屏幕渲染 ─────────────────────────────────────────────────────────────

    private fun applyConfigAndRender() {
        val cfg = store.loadConfig()
        currentConfig = cfg
        _page.value = cfg.currentPage
        val t = transport ?: return
        sendBrightness(cfg.brightness)
        renderLcdKeys(t, cfg)
    }

    private fun reinitialize() {
        val t = transport ?: return
        val cfg = store.loadConfig()
        currentConfig = cfg
        _page.value = cfg.currentPage
        t.write(N3Protocol.cmdDisconnect())
        t.write(N3Protocol.cmdBrightness(0))
        t.write(N3Protocol.cmdBrightness(cfg.brightness))
        t.write(N3Protocol.cmdClearAll())
        t.write(N3Protocol.cmdStop())
        log("N3", "已重新初始化设备")
        renderLcdKeys(t, cfg)
    }

    private fun clearScreen() {
        val t = transport ?: return
        t.write(N3Protocol.cmdClearAll())
        t.write(N3Protocol.cmdStop())
        log("N3", "已清空屏幕")
    }

    private fun sendBrightness(value: Int) {
        val t = transport ?: return
        val v = value.coerceIn(0, 100)
        if (!t.write(N3Protocol.cmdBrightness(v))) {
            log("N3", "设置屏幕亮度失败")
        }
    }

    private fun renderLcdKeys(t: N3Transport, cfg: DeckConfig) {
        try {
            val page = cfg.pages.getOrNull(cfg.currentPage) ?: return
            val payloads = LinkedHashMap<Int, ByteArray>()
            for (i in 0 until N3Protocol.LCD_KEY_COUNT) {
                val action = page.getOrNull(i) ?: Action.NONE
                val base = KeyRenderer.render(this, action, KeyRenderer.KEY_IMAGE_SIZE)
                val rotated = KeyRenderer.rotate(base, cfg.rotation)
                payloads[i] = KeyRenderer.toJpeg(rotated)
            }

            var ok = true
            for ((key, data) in payloads) {
                if (!t.write(N3Protocol.cmdImageHeader(key, data.size))) {
                    ok = false
                    break
                }
                var offset = 0
                while (offset < data.size) {
                    val end = minOf(offset + N3Protocol.PAYLOAD_SIZE, data.size)
                    val chunk = data.copyOfRange(offset, end)
                    if (!t.write(N3Protocol.imageChunk(chunk))) {
                        ok = false
                        break
                    }
                    offset = end
                }
                if (!ok) break
            }
            if (ok) ok = t.write(N3Protocol.cmdStop())

            if (ok) {
                log("N3", "已刷新第 ${cfg.currentPage + 1} 页的 6 个按键图标")
            } else {
                log("N3", "发送按键图标失败")
            }
        } catch (t2: Throwable) {
            log("N3", "渲染按键图标异常：${t2.message}")
        }
    }

    // ── 状态 / 通知 ──────────────────────────────────────────────────────────

    private fun setState(newState: ConnState) {
        _state.value = newState
    }

    private fun deviceLabel(device: UsbDevice): String {
        val name = UsbDeviceCatalog.match(device)?.name ?: device.productName?.takeIf { it.isNotBlank() } ?: "USB 设备"
        return "$name (${UsbDeviceCatalog.vidPid(device)})"
    }

    private fun permissionPendingIntent(): PendingIntent {
        val flags = PendingIntent.FLAG_UPDATE_CURRENT or
            (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
        val intent = Intent(ACTION_USB_PERMISSION).setPackage(packageName)
        return PendingIntent.getBroadcast(this, 0, intent, flags)
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.channel_name),
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = getString(R.string.channel_desc)
            setShowBadge(false)
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(text: String): Notification {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        val pi = PendingIntent.getActivity(
            this, 0, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val largeIcon = runCatching {
            BitmapFactory.decodeResource(resources, R.drawable.ic_notif_large)
        }.getOrNull()
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_n3)
            .apply { if (largeIcon != null) setLargeIcon(largeIcon) }
            .setContentTitle("N3 控制台")
            .setContentText(text)
            .setContentIntent(pi)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .build()
    }

    private fun startAsForeground(text: String) {
        val notification = buildNotification(text)
        if (Build.VERSION.SDK_INT < 29) {
            try {
                startForeground(NOTIFICATION_ID, notification)
            } catch (t: Throwable) {
                log("SERVICE", "startForeground 失败：${t.javaClass.simpleName} ${t.message}")
            }
            return
        }
        // Android 14 起，connectedDevice 类型要求"已获得某个 USB 设备权限"，
        // 否则 startForeground 会抛 MissingForegroundServiceTypeException 直接把进程干掉（表现为闪退）。
        // 因此这里按可用性依次尝试：已授权则用 connectedDevice，否则用 specialUse（无前置条件、无超时），
        // 再退到 dataSync，最后退到不指定类型。
        val candidates = ArrayList<Int>(4)
        if (hasAnyUsbPermission()) candidates.add(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        if (Build.VERSION.SDK_INT >= 34) candidates.add(ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        candidates.add(ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        candidates.add(ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)

        for (type in candidates.distinct()) {
            try {
                startForeground(NOTIFICATION_ID, notification, type)
                log("SERVICE", "前台服务已启动（type=$type）")
                return
            } catch (t: Throwable) {
                log("SERVICE", "startForeground(type=$type) 失败：${t.javaClass.simpleName} ${t.message}")
            }
        }
        try {
            startForeground(NOTIFICATION_ID, notification)
            log("SERVICE", "前台服务已启动（未指定类型）")
        } catch (t: Throwable) {
            // 全部失败时必须主动停止，否则系统会以"启动前台服务后未调用 startForeground"杀掉进程
            log("SERVICE", "startForeground 全部失败，服务将退出：${t.message}")
            stopSelf()
        }
    }

    private fun hasAnyUsbPermission(): Boolean = try {
        usbManager.deviceList.values.any { usbManager.hasPermission(it) }
    } catch (t: Throwable) {
        false
    }

    private fun updateNotification(text: String) {
        mainHandler.post {
            runCatching {
                getSystemService(NotificationManager::class.java)
                    .notify(NOTIFICATION_ID, buildNotification(text))
            }
        }
    }
}