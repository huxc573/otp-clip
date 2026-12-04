# 验证码速取 · OTP Clip

[![Release](https://img.shields.io/github/v/release/huxc573/otp-clip?label=Release)](https://github.com/huxc573/otp-clip/releases)
[![Downloads](https://img.shields.io/github/downloads/huxc573/otp-clip/total)](https://github.com/huxc573/otp-clip/releases)
[![License](https://img.shields.io/github/license/huxc573/otp-clip)](LICENSE)
[![API](https://img.shields.io/badge/libxposed%20API-102-blue)](https://github.com/libxposed/api)

短信与通知里的验证码自动复制到剪贴板。可选自动键入；不装 LSPosed 时用「通知使用权」兜底。

| 项 | 值 |
|---|---|
| 包名 | `io.github.huxc573.otpclip` |
| 框架 | LSPosed 2.x，libxposed API 102（可选） |
| 系统 | Android 5.0+（minSdk 21）；免 root 兜底可用。LSPosed 需 8.1+，锁屏放行需 10+ |
| 权限 | 无网络、无存储；通知使用权可选 |
| 许可 | [MIT](LICENSE) |
| 版本 | 0.1.0（[SemVer](https://semver.org/lang/zh-CN/)） |
| 依赖 | 无第三方运行时依赖，不联网 |

## 特性

| 功能 | 说明 |
|---|---|
| 短信取码 | hook 电话进程 `InboundSmsHandler.dispatchIntent`，与短信 App 包名无关 |
| 通知取码 | hook framework 的 `NotificationListenerService$NotificationListenerWrapper`，不依赖 ROM 的 SystemUI 类名 |
| 自动键入 | 亮屏未锁屏时按键注入到焦点输入框，逐字符上屏，适配只认单字符的验证码控件（默认关） |
| 规则可改 | 关键词正则 + 取码正则，可调静默间隔；设置页内置「测试提取」 |
| 免 root 模式 | 设置页单独一张卡片：总开关、通知使用权、常驻通知栏、后台权限。打开后由应用自身读通知取码 |
| 锁屏同步 | 设备锁定时 AOSP 禁止读取剪贴板；模块只对已启用的输入法放行，输入法的跨设备同步不必等解锁 |
| 隐私 | 不联网，不读其他应用数据，不收集日志 |

## 作用域

| 进程 | 用途 |
|---|---|
| `com.android.phone` | 短信（所有短信的统一入口） |
| `com.android.systemui` | 通知栏 |
| `system`（Android 系统） | 锁屏时只对已启用的输入法放行剪贴板读取（Android 10+），让输入法的跨设备剪贴板同步不必等解锁 |

## 安装

有 LSPosed：

1. 安装 `OtpClip-<version>.apk`
2. LSPosed 管理器启用模块，作用域勾选 **电话**、**系统界面**、**Android 系统**
3. 重启设备（LSPosed 开机时缓存模块列表，新装模块必须重启一次）

没有 root / 不用 LSPosed：跳过 2、3，在设置页点「去授权」，把「通知使用权」给本应用。

桌面图标默认显示；隐藏后仍可从 LSPosed 管理器、系统「应用信息」、通知使用权页面进入设置。

## 设置项

| 项 | 默认 | 说明 |
|---|---|---|
| 短信验证码 | 开 | 电话进程解析到 `SMS_DELIVER` 时提取 |
| 通知栏验证码 | 开 | 收到通知时提取，覆盖 App 推送 |
| 自动粘贴 | 关 | 亮屏未锁屏时按键注入当前输入框；桌面与本应用不注入 |
| 隐藏桌面图标 | 关 | 打开后桌面图标立即消失 |
| 静默间隔 | 60 秒 | 同一验证码多久内不重复写（短信与通知共用一张表），0 表示不去重 |

开关存在 LSPosed 的 RemotePreferences 里，改完下一次收短信/通知即生效，不用重启进程。

自动粘贴不是剪贴板粘贴：跨进程写别人的输入框只有两条路——输入法进程 `commitText`（要把输入法加进作用域），
或注入按键（`Instrumentation.sendStringSync`，系统按键盘事件处理）。本模块用后者，运行在
`com.android.phone` / `com.android.systemui`（uid 1000/1001，持有 `INJECT_EVENTS`）。

## 提取规则

两步：关键词正则命中后，在命中位置附近按取码正则找候选。

默认关键词按「动词 + 0~3 个汉字 + 码」匹配，覆盖 验证码 / 验证代码 / 验证密码 / 校验码 / 激活码 / 动态码 /
认证码 / 短信密码 等写法，另有繁体与英文（`verification code` / `passcode` / `otp` / `code`）。
取码正则默认 `(?<!\d)(\d{4,8})(?!\d)`。两者都能在设置页改，需要俄语、越南语等其它语种自己往里加。

- 一条短信/通知只取一个：逐个关键词往后 40 字符内找第一个合格候选
- 关键词都没命中时，看最后一个关键词之前 30 字符；再没有，且全文只有一组候选，就取那一组（码写在关键词前面的短信）
- 候选附近出现「热线/客服/号码/尾号/单号/订单/金额/元/年/月/日」时丢弃，避免把发件人号码、尾号、金额当验证码
- 全 0 数字丢弃；正则写坏时不复制

规则可改，改完用「测试提取」粘一段原文验证。

## 限制

- 免 root 模式没有自动键入，只有复制到剪贴板
- 免 root 模式下短信要短信 App 弹通知才读得到
- 一条短信/通知只取一个验证码；同一条里有两个码时取第一个命中关键词之后的那个
- 不做跨设备转发，转发请用 [SmsForwarder](https://github.com/pppscn/SmsForwarder)

## 构建

```bash
bash build.sh                              # 正式版，版本取 VERSION
VER_NAME=0.1.1-dev.2 bash build.sh         # 预发布测试包，versionCode 自动推导
bash tests/run.sh                          # 提取规则单测
```

依赖 JDK 17+、Android SDK build-tools 36 / platform android-36。
`build.sh` 读三个环境变量：`ANDROID_SDK`（SDK 根目录，默认取 `ANDROID_HOME`）、
`KEYDIR`（签名材料目录，默认 `$HOME/.otp-clip-signing`，内含 `otp-clip-signing.properties`）、
`WORK`（构建中间产物目录，默认系统临时目录）。
签名材料不入库（`*.jks`、`*.keystore`、`signing.properties` 已在 `.gitignore`）。
`libs/` 下是 libxposed API 102 的编译期 jar，构建时按 `javac` classpath 使用。

产物：`dist/OtpClip-<versionName>.apk`

版本号真源是仓库根 `VERSION`，`versionCode` 按 `MAJOR*10000 + MINOR*100 + PATCH` 推导，
预发布与同号正式版同码，靠版本名后缀区分。规则、分支模型与发版流程见 [docs/VERSIONING.md](docs/VERSIONING.md)。

## 目录

```
src/main/java/io/github/huxc573/otpclip/
  OtpModule.java        模块入口（API 102）
  SmsHook.java          短信 hook
  NotifyHook.java       通知 hook
  AutoPaste.java        自动粘贴（按键注入）
  ListenService.java    免 root 模式（通知使用权）
  Otp.java              提取规则
  Clip.java             剪贴板与去重
  Prefs.java            RemotePreferences
  SettingsActivity.java 设置页
  IconHider.java        桌面图标开关
  App.java              XposedService 绑定
src/main/resources/META-INF/xposed/   API 102 模块声明
tests/                                提取规则单测
VERSION                               版本号真源
tools/make-icons.py                   图标生成
docs/VERSIONING.md                    版本、分支与发版规则
```

## 第三方组件

| 组件 | 用途 | 许可 |
|---|---|---|
| [libxposed API](https://github.com/libxposed/api) | 模块接口（编译期，不打进 APK） | Apache-2.0 |
| [androidx.annotation](https://developer.android.com/jetpack/androidx/releases/annotation) | 编译期注解 | Apache-2.0 |

## 致谢

- [libxposed API](https://github.com/libxposed/api)
- [XposedSmsCode](https://github.com/tianma8023/XposedSmsCode)：验证码提取的行为参考
- [SmsForwarder](https://github.com/pppscn/SmsForwarder)：通知监听与免 root 方案的用法参考

以上项目仅作行为与方案参考，本仓库代码全部自行实现，未复制其源码、词表或资源；两者均为 GPLv3，与本项目 MIT 不混用。hook 点取自 Android 框架自身（`InboundSmsHandler`、`NotificationListenerService`），属公开接口。

## 免责声明

仅供学习研究，请勿用于商业用途。使用本模块造成的任何后果由使用者自行承担。

## License

[MIT](LICENSE)
