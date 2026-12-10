# Changelog

格式遵循 [Keep a Changelog](https://keepachangelog.com/zh-CN/1.1.0/)，版本号遵循 [SemVer](https://semver.org/lang/zh-CN/)。版本条目的时间精确到分钟（`YYYY-MM-DD HH:MM`，本地时区）。

## [Unreleased]

## [0.1.1] - 2026-12-10 18:43

- 诊断：在 `system` 进程的 `ClipboardService` 与内嵌 `ClipboardImpl` 上挂只读探针，记录 `getPrimaryClip` / `setPrimaryClip` 的调用方 uid、是否输入法、真实锁屏状态与结果。原放行日志只在走到 `isDeviceLocked` 时才写，而 `clipboardAccessAllowed(...)` 为假时 `isDeviceLocked(...)` 会被短路，分不清「没人读剪贴板」与「读了但被挡」。
- 修 AOSP 12+ 的 Binder 实现放在内嵌类 `ClipboardImpl` 里，只遍历顶层 `declaredMethods` 时读写探针一个都装不上；安装时连同 `declaredClasses` 一并收集。
- 修放行日志按 uid 全量去重：同一进程第二次之后的读取不留痕，看起来像「输入法没读」。改为每 uid 每秒最多一行。
- 修 `system` 作用域的 hook 在 `com.android.phone`、`com.android.systemui` 里重复安装，反复打印 `ClipboardService not found`；`system_server` 多次回调 `onPackageReady` 时也只挂载一次。
- 修 `isDeviceLocked` 的签名判定：Android 13 只有 `userId` 一个参数，Android 14+ 才加 `deviceId`，写死两个参数时 Android 13 机型（Flyme 10 等）hook 数为 0、锁屏放行不生效。

## [0.1.0] - 2026-12-04 15:42

- 短信取码：hook `InboundSmsHandler.dispatchIntent`，作用域只需 `com.android.phone`，与短信 App 包名无关。
- 通知取码：hook `NotificationListenerService$NotificationListenerWrapper.onNotificationPosted`，不依赖 ROM 的 SystemUI 类名。
- 免 root 模式：`ListenService` 走系统「通知使用权」，在应用进程内读通知取码，不依赖 LSPosed。设置页单独一张卡片：总开关（未授权时自动跳授权页）、通知使用权、常驻通知栏开关、后台权限（忽略电池优化）。
- 自动键入（默认关）：`Instrumentation.sendStringSync` 注入数字键，逐字符上屏，适配只认单字符的验证码控件；亮屏未锁屏、前台非桌面/本应用时才注入。
- 设置项：短信 / 通知栏 / 自动粘贴 / 隐藏桌面图标四个开关，另有静默间隔（默认 60 秒，0 表示不去重）。静默表由应用进程统一持有，短信、通知、无 root 兜底共用一张表，同一条验证码只写一次、只粘贴一次。
- 规则可改：关键词正则 + 取码正则，默认关键词按「动词 + 0~3 个汉字 + 码」匹配，含繁体与英文写法。
- 一条短信/通知只取一个验证码：关键词之后的第一个合格候选；关键词都没命中且全文只有一组候选时取该组。
- 候选排除发件人号码、金额、日期类数字，避免把号码、尾号、金额当验证码。
- 取码窗口按数字边界截断：号码正好落在窗口边缘时不会被切掉一半当成候选。
- 设置页内置「测试提取」：粘贴原文，实时显示按当前规则取到的验证码。
- 设置通过只读 provider 由注入进程现查，开关改完立即生效，不需要重启被注入的进程。
- 深色模式配色与 `values-night`，不跟随 ROM 强制反色。
- 锁屏剪贴板：AOSP 在设备锁定时对 `getPrimaryClip` 一律返回 null，输入法的跨设备剪贴板同步会卡到解锁。模块在 `system` 进程 hook 这一处判定，仅对系统已启用的输入法放行（Android 10+），其他应用照旧被挡。
- 去重表 provider 声明 `directBootAware`，设备锁定时也能认领，避免锁屏期间三条通道各写一次。
- 最低支持 Android 5.0（minSdk 21）：免 root 兜底只需通知使用权；LSPosed 路径需 Android 8.1+，锁屏放行需 Android 10+。
- 无网络权限、无第三方运行时依赖。

[Unreleased]: https://github.com/huxc573/otp-clip/compare/v0.1.1...HEAD
[0.1.1]: https://github.com/huxc573/otp-clip/releases/tag/v0.1.1
[0.1.0]: https://github.com/huxc573/otp-clip/releases/tag/v0.1.0
