<p align="center">
  <img src="artwork/icon.svg" alt="Hyper Backport 图标" width="128">
</p>

<h1 align="center"><strong>Hyper Backport</strong></h1>

<p align="center">在较早的 HyperOS 4 上使用部分 HyperOS 4.100 功能。</p>

<p align="center">
  <a href="https://github.com/Lucas04-nhr/HyperBackport/releases">发布版本</a> |
  <a href="CHANGELOG.zh-CN.md">更新日志</a> |
  <a href="https://github.com/Lucas04-nhr/HyperBackport/issues">问题反馈</a>
</p>

<p align="center">
  <img src="https://img.shields.io/badge/HyperOS-4-3166FA?style=flat-square" alt="HyperOS 4">
  <img src="https://img.shields.io/badge/Android-17-green?style=flat-square&amp;logo=android" alt="Android 17">
  <img src="https://img.shields.io/badge/Xposed_API-102-5023CE?style=flat-square" alt="Xposed API 102">
  <img src="https://img.shields.io/badge/License-GPL--3.0-yellow?style=flat-square" alt="许可证">
</p>

本项目是 [ColdP/HyperBackport](https://github.com/ColdP/HyperBackport) 的 fork，单独维护，基于其 4.0.100.1 版本，版本号从 1.0.0 重新开始。原版源自 [HyperChanger](https://github.com/ColdP/HyperChanger)。

## 功能

- **多应用音量调整优化**：多个应用同时播放声音时，展开音量条即可分别调整各应用的音量，并可隐藏原版的多应用音量入口。
- **堆叠信号**：使用系统原生的双卡信号样式。启用后，在系统设置的“图标显示自定义”中通过“双卡信号塔样式”选择并排或堆叠。
- **隐藏移动数据箭头**：不显示信号图标旁的上下行箭头。
- **隐藏 VoWiFi 图标**：不显示信号图标旁的 VoWiFi 标识，不影响 WLAN 通话。
- **屏幕录制上岛**：在超级岛中显示录屏状态，并可在录制画面中隐藏超级岛。
- **工具箱侧边栏柔光玻璃**：为包含视频和游戏工具箱的侧边栏恢复柔光玻璃材质。

每一项都可以单独开关。界面使用 [Miuix](https://github.com/compose-miuix-ui/miuix)，支持简体中文、繁体中文、日文和英文。

### 柔光玻璃参数与预设

| 参数来源 | 效果 |
| --- | --- |
| 自定义 | 单独调整玻璃模糊、折射率、边缘羽化等 15 项参数，并可使用预设 |
| HyperLight SFG API | 跟随 HyperLight 中对应场景的参数，无法读取时保留系统的数值 |
| 系统默认 | 使用系统的材质参数与模糊半径 |

内置澄光、薄纱、浮影、朦光、凝雾、云隐六套预设，也可以保存自己的预设。预设能以 JSON 文件或二维码导入、导出和分享，格式与 HyperChanger 相同。导入只应用侧边栏参数，不改变功能开关。

## 兼容性

需要 HyperOS 4（Android 17）、Root，以及支持 Xposed API 102 的框架。以下两项功能对应用版本有最低要求，低于该版本时开关无法开启：

| 功能 | 应用 | 最低版本 | 版本码 |
| --- | --- | --- | --- |
| 屏幕录制上岛 | 屏幕录制 | `4.16.3.9.1` | `41603091` |
| 工具箱侧边栏柔光玻璃 | 安全服务 | `14.2.1-261211.0.1` | `40001421` |

更高的版本不会被拦截，但部分 Hook 依赖混淆后的类名，应用更新后可能失效。故障排查页面会列出失败的 Hook。

1.0.0 重写了界面和全部 Hook，目前尚未在真机上完整验证。

## 安装

1. 如果装有原版（`btm.m.hyperbackport`），请先在其中导出柔光玻璃预设，再停用或卸载。两者包名不同，设置不会迁移。HyperChanger 中的相同功能也请关闭。
2. 安装 APK，在 LSPosed 中启用模块并勾选作用域。
3. 打开应用，在首页开启需要的功能，然后点按“重启作用域应用”。

作用域只能在以下应用中选择，不需要的可以取消。**无需勾选系统框架。**

| 应用 | 包名 | 相关功能 |
| --- | --- | --- |
| 系统界面 | `com.android.systemui` | 多应用音量、堆叠信号、移动数据箭头、VoWiFi 图标、屏幕录制上岛 |
| 系统界面插件 | `miui.systemui.plugin` | 音量面板、超级岛 |
| 设置 | `com.android.settings` | 双卡信号塔样式 |
| 音质音效 | `com.miui.misound` | 隐藏原版多应用音量入口 |
| 屏幕录制 | `com.miui.screenrecorder` | 屏幕录制上岛 |
| 安全服务 | `com.miui.securitycenter` | 工具箱侧边栏柔光玻璃 |

首次打开应用时会显示引导页。阅读声明并输入其中的 6 位验证码，表示同意后才能使用；在此之前应用不会联网。在“关于”页可以撤回同意，撤回会关闭全部功能并退出应用。

### 故障排查与日志

- 连续点按首页的状态卡片 7 次，打开故障排查页面。它逐项检查系统、模块、作用域和 Hook，并提示下一步。Hook 的安装结果读自系统日志，需要 Root。
- 在故障排查页面导出日志，或在“关于”页连续点按应用图标 7 次。压缩包保存在“下载”文件夹，包含本模块的日志，以及机型、系统和应用版本、模块作用域与设置。没有 Root 时不含模块日志。
- 也可以使用 `adb logcat -s HyperBackport`。

提交 [Issue](https://github.com/Lucas04-nhr/HyperBackport/issues) 时请附上导出的日志和复现步骤，上传前请先检查其中的内容。

### 更新

应用内可以检查更新，分为稳定版（GitHub Releases）和 Nightly 两个通道。Nightly 通过 [nightly.link](https://nightly.link) 下载。如果更新改动了 Hook，首页会提示重启作用域应用；没有改动则无需重启。

## 构建

需要 JDK 21、Android SDK 37.2 和 Gradle 9.9.4：

```sh
./gradlew :app:testDebugUnitTest :app:assembleRelease   # 输出 app/build/outputs/apk/release/app-release.apk
```

签名信息从环境变量 `SIGNING_STORE_FILE`、`SIGNING_STORE_PASSWORD`、`SIGNING_KEY_ALIAS`、`SIGNING_KEY_PASSWORD` 或 `local.properties` 中的 `signing.*` 读取，缺少时使用调试密钥。本地构建的版本名以 `-debug` 结尾，`-nightly` 和 `-stable` 只用于 CI 构建。

`app/` 包含应用界面和 Hook，`ui/` 是与 Hyper eSIM、Hyper Passkey 共用的 Miuix 界面代码。

[nightly.yml](.github/workflows/nightly.yml) 在每次推送时和每天定时构建 Nightly。推送与 `versionName` 一致的标签（如 `v1.0.0`）时构建稳定版并创建 Release，说明取自 [CHANGELOG.md](CHANGELOG.md)；发布后请提高 `versionName`。签名密钥来自仓库 Secrets `KEYSTORE_BASE64` 与 `KEYSTORE_PASSWORD`，`SERVERCHAN_SENDKEY` 可选，用于推送构建结果。

## 免责声明

Hyper Backport 是第三方模块，与小米无关。系统或应用更新可能导致界面异常、应用崩溃或功能失效。使用前请备份数据，并确认可以在系统界面无法启动时停用模块。

## 许可

本项目以 [GPL-3.0-or-later](LICENSE) 为主要许可证。源自 btm_m 的 HyperBackport 和 HyperChanger 的文件（主要是 Hook、设置和玻璃预设）继续使用 [AGPL-3.0-or-later](LICENSE-AGPL)，取自其他项目的文件也保留各自的许可证。每个文件的许可证见其文件头，详见 [NOTICE](NOTICE)。
