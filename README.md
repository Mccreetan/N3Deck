# N3 控制台（N3Deck）

[![License: MIT](https://img.shields.io/badge/License-MIT-yellow.svg)](LICENSE)
![Platform](https://img.shields.io/badge/Android-8.0%2B-3DDC84)

给 **妙联宝 N3（Mirabox Stream Dock N3）** 用的安卓端配套 App：用 OTG 线把 N3 插到安卓手机上，N3 的 **6 个带屏 LCD 键、3 个底部圆键、3 个旋钮（按下 + 旋转）** 全部可以自定义成控制手机的快捷操作。

N3 在手机眼里是一个**厂商自定义 HID 设备**（不是标准键盘），按键也不会产生普通按键码，所以手机原生完全没法用。本项目自己实现了 N3 的 USB HID 协议（初始化、亮度、LCD 图标分包下发、心跳、按键/旋钮事件解析），再由 App 把事件映射成安卓系统动作。

- 包名：`com.n3deck.app`　应用名：`N3 控制台`　版本：`1.0.1`
- 最低系统：Android 8.0（API 26），目标 Android 14（API 34）
- 纯本地运行：不联网、不需要电脑、不需要 Root、不需要装驱动
- 技术栈：Kotlin + AGP 8.5.2 + Gradle 8.7，无第三方 SDK

> **免责声明**：本项目是社区自行开发的第三方工具，与妙联宝 / Mirabox 官方无任何隶属或授权关系，"妙联宝"、"Mirabox"、"Stream Dock" 等商标归其各自所有者。协议实现参考了社区开源驱动（见文末致谢），如官方发布 SDK 请以其为准。

**目录**

- [功能一览](#一功能一览)
- [安装与上手](#二安装与上手)
- [界面说明](#三界面说明)
- [可绑定的动作](#四可绑定的快捷动作)
- [常见问题](#五常见问题)
- [协议与实现](#六协议与实现面向开发者)
- [编译与测试](#七编译与测试)
- [参与贡献](#八参与贡献)

---

## 一、功能一览

N3 上的 **12 个可交互控件**全部可自定义：

| 控件 | 数量 | 能力 |
| --- | --- | --- |
| 带屏 LCD 键 | 6（2×3） | 按下执行动作；键面图标由 App 实时渲染成 64×64 图片下发到 N3 屏幕显示 |
| 底部圆键 | 3 | 按下执行动作 |
| 旋钮（左下 / 右下 / 顶部大旋钮） | 3 | **旋转**可设为调音量、调亮度、滚动页面、切歌、翻页、自定义顺/逆时针动作；**按下**还可单独绑定动作 |

其他要点：

- **3 页 LCD 布局**：每页 6 个键可配置不同功能，可用按键或旋钮翻页，翻页后 N3 屏幕立即刷新。
- **无需辅助软件**：不走模拟键盘，直接读 N3 的 USB HID 原始报文；音量、亮度直接调系统接口，不受手机音量键限制。
- **免 Root**：全部基于 Android 公开 API（无障碍服务、MediaSession、WRITE_SETTINGS、CameraManager）。
- **常驻后台**：前台服务 + 10 秒心跳保活，插上即用，拔掉自动断开。
- **内置调试页**：枚举全部 USB 设备、强制连接未知 HID 设备、重新初始化、清屏、查看协议日志。
- **崩溃可自查**：闪退后再次打开会弹窗显示上次的堆栈，可一键复制反馈。
---

## 二、安装与上手（5 分钟）

1. **安装并打开「N3 控制台」**。首页顶部卡片显示连接状态。
2. **用 OTG 转接线把 N3 插到手机 USB-C 口**（若 N3 原装线是 USB-A，需要一个 USB-A 母转 Type-C 公的 OTG 转接头；部分手机需在系统设置里手动打开「OTG」开关）。
3. 首次插入时系统会弹出 **「允许 N3 控制台 访问 ……？」**，勾选「始终允许」并点 **确定**。授权完成后状态变为绿色 **「已连接」**，N3 的 6 个 LCD 键会立刻显示出图标。
4. 按首页「权限」卡片里的 5 项提示，把需要的系统权限打开（点右侧「开启」直接跳到对应系统页面）。**不开启也能用按键和旋钮映射，只是相关动作会提示缺权限**。
5. 在首页的 **设备示意图**（就是 N3 的正面布局）上点击任意按键或旋钮，即可修改它执行的功能。

> 小贴士：如果插上后一直停在「等待 USB 授权」或「未连接」，点一下状态卡片里的 **连接设备** 按钮；还不行就打开右上角 **⋮ → 调试**，看看「USB 设备」列表里有没有你的设备并点「授权并连接」。

---

## 三、界面说明

### 1. 连接状态卡片
- 状态点颜色：灰色 = 未连接 / 橙色 = 等待授权或连接中 / 绿色 = 已连接 / 红色 = 异常
- **连接设备 / 重新连接**：手动重新扫描并连接 N3
- 右侧 **⋮ → 调试**：打开调试页（USB 设备列表、强制连接、重新初始化、清屏、亮度 100%、断开连接、完整日志、兼容模式开关）

### 2. 设备示意图（核心配置区）
示意图与 N3 实物一一对应：

```
┌─────────┬─────────┬─────────┬───────────────┐
│ LCD 键1 │ LCD 键2 │ LCD 键3 │               │
├─────────┼─────────┼─────────┤  顶部大旋钮   │
│ LCD 键4 │ LCD 键5 │ LCD 键6 │  （旋钮 3）   │
├─────────┼─────────┼─────────┼───────┬───────┤
│ 底部键1 │ 底部键2 │ 底部键3 │左下旋钮│右下旋钮│
└─────────┴─────────┴─────────┴───────┴───────┘
```

- 点击任意图块 → 弹出功能选择面板 → 选中即生效，同时 N3 屏幕上对应的 LCD 键图标也会刷新。
- **LCD 键支持 3 页**（第 1/2/3 页），每页 6 个键可以配置不同功能；底部 3 个键和 3 个旋钮是全局的，不随页面变化。
- 切页方式：点首页的「第 N 页」标签，或把某个按键/旋钮配置为「切换下一页 / 上一页」，按下时 N3 屏幕会自动刷新成新一页的图标。

### 3. N3 屏幕设置
- **屏幕亮度**：拖动滑块（0–100%），松手立即生效。
- **图标方向**：0° / 90° / 180° / 270°。不同批次 N3 固件的屏幕方向可能不同，如果发现 LCD 上的字/图标是歪的或倒的，切换一下方向并点「刷新按键图标」即可。默认 90°。

### 4. 权限卡片
| 权限 | 用途 |
| --- | --- |
| 无障碍服务 | 返回、主屏、最近任务、通知栏、截屏、锁屏、上下左右滑动 |
| 通知使用权 | 播放/暂停、上一曲/下一曲（读取系统媒体会话） |
| 修改系统设置 | 调节屏幕亮度、切换自动旋转 |
| 悬浮窗 | 从后台直接打开其它应用或系统设置页 |
| 通知权限 | 让前台服务通知可见，降低被系统杀后台的概率（Android 13+） |

---

## 四、可绑定的快捷动作

| 分类 | 动作 | 说明 |
| --- | --- | --- |
| 系统导航 | 返回 / 主屏幕 / 最近任务 | 需要无障碍服务 |
| 系统导航 | 下拉通知栏 / 快捷设置面板 | 需要无障碍服务 |
| 系统导航 | 锁定屏幕 / 截取屏幕 | 需要无障碍服务，Android 9+ |
| 系统导航 | 向上/下/左/右滑动 | 以屏幕中部为起点的一次模拟滑动，可用来翻页、刷信息流 |
| 媒体与音量 | 播放/暂停、上一曲、下一曲 | 优先控制正在播放的应用（通知使用权）；没有媒体会话时回退为模拟媒体键（部分系统需先有一个媒体会话） |
| 媒体与音量 | 音量 + / 音量 - | 可选**媒体 / 铃声 / 通知 / 闹钟 / 通话**六种音量类型（无需模拟音量键，直接调系统音量，可突破部分手机的音量上限） |
| 设备控制 | 屏幕亮度 + / 亮度 - | 可选每次 5% / 10% / 20% 步长，写系统亮度设置 |
| 设备控制 | 手电筒开关、自动旋转切换 | — |
| 应用与设置 | 打开指定应用 | 从已安装应用列表里挑选，LCD 键上直接显示该应用图标 |
| 应用与设置 | 打开相机 / WLAN / 蓝牙 / 显示 / 声音 设置 | — |
| 控制台 | 切换到上一页 / 下一页 | 让 N3 的 6 个 LCD 键翻页（也适用于旋钮） |
| 其他 | 未设置 | 按下无动作 |

### 旋钮可配置的模式（每个旋钮独立设置）

| 模式 | 顺时针 / 逆时针效果 | 可调参数 |
| --- | --- | --- |
| 不设置 | 无动作 | — |
| 调节音量 | 每格 +1 / -1 档 | 音量类型：媒体、铃声、通知、闹钟、通话 |
| 调节亮度 | 每格 +N% / -N% | 步长 5% / 10% / 20% |
| 页面滚动 | 向上滚 / 向下滚（模拟上下滑动） | — |
| 切歌 | 下一曲 / 上一曲 | — |
| 翻页 | 切换到下一页 / 上一页（刷新 N3 的 6 个 LCD 键） | — |
| 自定义 | 各自绑定任意一个上表动作 | 顺时针动作、逆时针动作 |

每个旋钮还能单独设置 **「按下旋钮」** 的动作（例如：按下顶部大旋钮 = 播放/暂停，按下左下旋钮 = 打开微信）。

**默认配置**（首次安装时）：
- 第 1 页 LCD：返回、主屏、最近任务、通知栏、截屏、手电筒
- 第 2 页 LCD：上一曲、播放/暂停、下一曲、音量-、音量+、相机
- 第 3 页 LCD：快捷设置、锁屏、自动旋转、下滑、上滑、WLAN 设置
- 底部键：音量-、播放/暂停、音量+
- 左下旋钮：调节亮度（每格 5%）
- 右下旋钮：调节音量（媒体），按下 = 播放/暂停
- 顶部大旋钮：翻页

---

## 五、常见问题

**Q1：插上 N3 没有任何反应？**
- 确认使用的是**带数据传输**的 OTG 转接头/线（不是只能充电的线）；插上后手机通知栏一般会出现「USB 设备已连接」提示。
- 部分手机（如部分 OPPO/vivo/一加）需要在 设置 → 其他设置/连接与共享 里手动打开「OTG」。
- 打开 App 右上角「调试」，查看「USB 设备」列表里是否有 `6603:1002`、`6603:1003`、`EEEF:2929`、`1500:3001` 之类的 VID:PID，或其它 HID 设备，点「授权并连接」。

**Q2：N3 的某个按键型号不在已知列表里怎么办？**
- 调试页有每一个检测到的 USB 设备；只要它有 HID 端点，点「授权并连接」就会按 N3 同款协议强制打开。勾选「兼容模式」后，插入未知 HID 设备也会自动尝试连接。

**Q3：LCD 上的图标方向不对 / 花屏？**
- 在首页「图标方向」里换一个角度，再点「刷新按键图标」。若仍花屏，在调试页点「重新初始化并刷新按键图标」。
- 部分早期固件亮度最大只有 10 档（0–10），本 App 已按 0–100% 映射。

**Q4：按了按键没反应？**
- 打开调试页看日志：每次按键都会打印类似 `[EVT] ...` 的记录。能看到事件说明 N3 到手机是通的，检查该按键绑定的动作所需权限是否已开。
- 截屏/锁屏在 Android 9 以下不可用；「播放/暂停」在没有任何媒体会话时可能无效，先打开一个音乐 App。

**Q5：为什么旋钮不是通过“模拟音量键”来实现音量调节？**
- N3 的旋钮在标准固件下走的是 HID 协议的私有事件码，Android 把它识别成厂商自定义 HID 设备而不是键盘。本 App 直接读取原始 HID 报文并调用系统 `AudioManager` / `Settings.System`，所以调节更精准且不受手机音量键按键次数限制。

**Q6：如何让 App 开机或插上 N3 后自动在后台工作？**
- 连接成功后服务常驻后台（有常驻通知）。插入 N3 时系统会唤醒本 App；重启手机后如需自动启动，可在系统设置里允许本 App 自启动/后台运行。

---

## 六、协议与实现说明（面向开发者）

N3 是 USB HID 设备，但不是标准键盘，需要自己写 USB Host 驱动。协议实现集中在 `usb/N3Protocol.kt`（纯 JVM、有单元测试）：

- **OUT 报告**固定 1025 字节：`[0x00] + 1024 字节数据`；数据区前 5 字节为 `"CRT\0\0"` 前缀，紧接 3 字节 ASCII 命令字。
  - `DIS` 初始化会话 → `LIG 00 00 xx` 设置亮度 → `CLE 00 00 00 FF` 清空屏幕 → `STP` 提交刷新
  - `BAT 00 00 lenHi lenLo (key+1)` 为第 `key` 个 LCD 键的图像头，紧接若干 1024 字节 JPEG 分片，最后 `STP`
  - `CONNECT` 心跳，每 10 秒必须发一次；`HAN` 休眠
- **IN 报告** 512 字节：以 `"ACK"`（41 43 4B）开头，`byte[9]` 是事件码，`byte[10]` 是状态（0x01 按下 / 0x02 松开）。

| 控件 | 事件码（按下） |
| --- | --- |
| LCD 键 1–6 | 0x01 – 0x06 |
| 底部键 1 / 2 / 3 | 0x25 / 0x30 / 0x31 |
| 旋钮按下：左下 / 右下 / 顶部 | 0x33 / 0x34 / 0x35 |
| 旋钮旋转：左下 逆/顺 | 0x90 / 0x91 |
| 旋钮旋转：右下 逆/顺 | 0x60 / 0x61 |
| 旋钮旋转：顶部 逆/顺 | 0x50 / 0x51 |

- LCD 图标渲染：`ui/KeyRenderer.kt` 生成 64×64 JPEG（质量 88），按配置旋转后经 `N3Protocol` 分包发送。
- 已知 VID:PID（`res/xml/device_filter.xml` 同时声明，插上即唤起 App）：`0x6603:0x1002`（N3）、`0x6603:0x1003`（N3 国际版）、`0xEEEF:0x2929`（N3 V2）、`0x1500:0x3001`（N3 V2.5）、`0x6602:0x1000/0x1002/0x1003/0x2929`、`0x0300:0x1001/0x1003`（AKP03 兼容）。

### 工程结构

```
N3Deck/
├── app/src/main/java/com/n3deck/app/
│   ├── N3Service.kt              前台服务：USB 连接、读写循环、心跳、事件分发、LCD 渲染
│   ├── N3App.kt                  Application：安装全局崩溃捕获
│   ├── CrashLogger.kt            崩溃堆栈落盘 / 读取
│   ├── receiver/N3DeviceReceiver.kt  开机、应用更新、USB 插入时拉起服务
│   ├── model/Action.kt           动作枚举与序列化
│   ├── model/DeckConfig.kt       3 页按键 + 3 底部键 + 3 旋钮的配置模型
│   ├── data/ConfigStore.kt       SharedPreferences 持久化
│   ├── usb/N3Protocol.kt         协议报文构造与解析（纯 JVM）
│   ├── usb/N3Transport.kt        USB 接口打开 / 端点读写（bulk 失败回退 control）
│   ├── usb/UsbDeviceCatalog.kt   已知设备与兼容判定
│   ├── actions/ActionExecutor.kt 执行全部动作
│   ├── actions/N3AccessibilityService.kt / N3NotificationListener.kt
│   ├── ui/MainActivity.kt        首页
│   ├── ui/DebugActivity.kt       调试页
│   ├── ui/ActionPickers.kt       动作选择面板 / 应用选择 / 选项
│   ├── ui/KnobDialog.kt          旋钮设置弹窗
│   ├── ui/KeyRenderer.kt         64×64 LCD 图标绘制
│   └── ui/ControlTileView.kt     设备示意图图块
├── app/src/test/                 协议、配置单元测试 + Activity 启动冒烟测试
├── ci/github-actions-android.yml  现成的 GitHub Actions 流程（跑测试 + 出 debug APK）
├── LICENSE                       MIT
└── README.md
```

## 七、编译与测试

环境要求：**JDK 17** + **Android SDK Platform 34 / Build-Tools 34.0.0**；Gradle 用仓库自带的 wrapper（8.7）。

```bash
# 1) 指向你的 Android SDK（local.properties 已被 gitignore，不会提交）
echo "sdk.dir=/path/to/android-sdk" > local.properties

# 2) 跑测试（协议帧、配置读写、Activity 启动冒烟）
./gradlew testDebugUnitTest

# 3) 打包
./gradlew assembleDebug          # 调试包，未签名以外无需任何配置
./gradlew assembleRelease        # 正式包，需要下方签名配置；没有则产出未签名 APK
```

产物：`app/build/outputs/apk/debug/`、`app/build/outputs/apk/release/`。

### 打正式包 / 签名

仓库**不包含任何签名密钥**。release 签名从 `local.properties`（或同名环境变量）读取，四项齐全且密钥文件存在时才启用签名：

```properties
# local.properties
n3deck.storeFile=keystore/release.jks
n3deck.storePassword=你的密码
n3deck.keyAlias=你的别名
n3deck.keyPassword=你的密码
```

也可以用环境变量：`N3DECK_STORE_FILE`、`N3DECK_STORE_PASSWORD`、`N3DECK_KEY_ALIAS`、`N3DECK_KEY_PASSWORD`，方便 CI 注入。

自己生成一把密钥：

```bash
keytool -genkeypair -keystore keystore/release.jks -alias n3deck \
        -keyalg RSA -keysize 2048 -validity 10000
```

### 启用 GitHub Actions

`ci/github-actions-android.yml` 是现成的 CI 流程（JDK 17 + Android SDK，跑 19 项测试并上传 debug APK）。GitHub 要求推送 workflow 文件的令牌具备 `workflow` 权限，所以它没有直接放在 `.github/workflows/` 下，启用方式任选其一：

1. 在仓库网页上新建文件 `.github/workflows/android.yml`，把 `ci/github-actions-android.yml` 的内容粘进去；
2. 或者本地执行：`mkdir -p .github/workflows && git mv ci/github-actions-android.yml .github/workflows/android.yml && git commit -m "ci: enable GitHub Actions" && git push`
3. 或者给一个有 `workflow` 权限的令牌，再让我推一次。

### 构建验证记录

- `./gradlew testDebugUnitTest`：**19 项全部通过**（协议帧 13 + 配置模型 4 + 两个 Activity 启动冒烟测试）
- `./gradlew assembleDebug` / `assembleRelease`：均编译成功，release 通过 `lintVitalRelease`
- 启动冒烟测试用 Robolectric 4.12.2（首次运行会下载 `android-all-instrumented`，需可访问 Maven Central）
- 说明：开发者手上没有 N3 硬件，设备侧协议按社区开源实现整理，欢迎真机反馈固件差异

---

## 八、参与贡献

欢迎 Issue / PR：

- **固件差异**：如果你手上的 N3 按键事件码与上表不同，请附调试页日志（`[EVT] 未知事件码 0x..`）提 Issue。
- **新动作**：动作清单在 `model/Action.kt` 的 `ActionType` 里加枚举，再到 `actions/ActionExecutor.kt` 的 `when` 里实现，`ui/ActionPickers.kt` 会自动列出。
- **提 PR 前**：请确保 `./gradlew testDebugUnitTest assembleDebug` 通过，新增能力尽量补测试。

### 致谢

协议细节参考了以下社区开源实现，特此致谢：

- [4ndv/mirajazz](https://github.com/4ndv/mirajazz) —— Rust 版 Stream Deck 驱动，含 N3 型号支持
- `soomfon` —— Python 版 N3 驱动
- `streamdock_n3_linux` 内置的官方 StreamDock SDK（`StreamDockN3.py` / `ProductIDs.py`）

### 许可

[MIT](LICENSE)。可自由使用、修改、分发，请保留版权声明。

---

## 附录、版本变更

### v1.0.1（修复"点开就闪退"）

1. **根因修复：Android 14/15 前台服务类型崩溃。** 原版在应用启动时立刻以 `connectedDevice` 类型启动前台服务，而 Android 14 起该类型要求"已获得某个 USB 设备权限"，否则 `startForeground()` 会抛 `MissingForegroundServiceTypeException`（`SecurityException` 子类），在 `Service.onCreate` 里直接杀死进程 —— 表现就是装完点开立刻闪退。
   现在改为按可用性自动选择：已授权 USB → `connectedDevice`；未授权 → `specialUse`（无前置条件、无时长限制）；再退 `dataSync`、不指定类型，最后一层失败则主动 `stopSelf()`，绝不让系统以"未调用 startForeground"杀进程。清单同步声明 `connectedDevice|specialUse|dataSync` 三种类型和 `FOREGROUND_SERVICE_SPECIAL_USE`、`FOREGROUND_SERVICE_DATA_SYNC` 权限。
2. **新增崩溃兜底**：`N3App` 安装全局崩溃捕获，把堆栈（含机型、Android 版本、线程）写入应用目录；下次打开 App 会弹窗显示"上次启动时发生崩溃"，可一键复制，方便反馈定位。
3. **启动路径加固**：服务启动、通知权限申请、设置/示意图/权限列表渲染都做了隔离，单块出错只记日志，不再整页闪退。
4. **新增启动冒烟测试**（Robolectric）：真实走 `MainActivity` / `DebugActivity` 的 onCreate→onResume→onStart，断言 12 个图块、3 个页面标签、权限列表均已生成，避免再出现"能编译但一开就崩"。

### v1.0.0

首个版本。
