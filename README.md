# 基金看板

Android 手机定时检查自选基金的正式净值和 ETF 场内价格，通过小米运动健康将行情快照同步到小米手环 10。手机端与手环端的应用包名均为 `com.fundband.app`。

在编辑器中打开 `fund-band/` 作为项目根目录。`android-app/` 和 `band-app/` 都归根目录的 Git 仓库管理。

| 目录 | 内容 |
| --- | --- |
| [`android-app/`](android-app/) | Android 工程，包含自选管理、行情刷新、Wearable SDK 桥接及单元测试 |
| [`band-app/`](band-app/) | Vela 快应用，包含手环首页、详情页和缓存测试 |
| [`docs/`](docs/) | [实施计划](docs/FUND_BAND_IMPLEMENTATION_PLAN.md)和[手环界面预览](docs/band-preview.html) |

## 从项目根目录运行

配置好下文的 Android SDK 和 Wearable SDK 后，在 macOS 或 Linux 终端运行：

```sh
npm run setup:band
npm test
NODE_OPTIONS= npm run build
```

也可以从根目录运行 `npm run build:android` 或 `NODE_OPTIONS= npm run build:band`，单独构建一个端。

## Android 手机端

使用 Android Studio 调试手机端时，导入 `android-app/` 下的 Gradle 工程。命令行构建需要 JDK 17、Android SDK 36，以及放在 `android-app/app/libs/` 的小米官方 `xms-wearable-lib_1.4_release.aar`。使用 `ANDROID_HOME` 或 `android-app/local.properties` 指定本机 SDK 路径。

```sh
cd android-app
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

调试 APK 位于 `android-app/app/build/outputs/apk/debug/app-debug.apk`。应用的设置页可填写 Tushare Token，调试包也提供示例基金。

添加自选时可以直接输入 6 位基金代码，不需要手动补交易所后缀：

| 输入 | 自动结果 |
| --- | --- |
| `240022`（场外基金） | `240022.OF` |
| `510300`（沪市 ETF） | `510300.SH` |
| `159915`（深市 ETF） | `159915.SZ` |

输入完整的 6 位代码后，类型会在「场外基金」和「ETF」之间自动推断。简称可以留空；未配置 Token 时会先显示「基金 + 代码」，配置 Token 后通过 `fund_basic` 回填名称。当前版本支持基金和 ETF，不提供 A 股股票搜索。

## 小米手环端

使用 AIoT IDE 的「调试」按钮时，打开 Vela 子目录 `band-app/`，选择模拟器。日志中的目标包名应为 `com.fundband.app`。模拟器未收到快照时显示「暂无数据」。

```sh
cd band-app
npm ci
npm run test:band
NODE_OPTIONS= npm run build
```

调试 RPK 位于 `band-app/dist/com.fundband.app.debug.1.0.0.rpk`。可用 `unzip -l` 核对 `app.js`、`pages/index/index.js` 和 `pages/detail/detail.js`。

右侧没有出现 Vela 模拟器时，按以下顺序检查：

1. 点击顶部「选择设备」，只选择 `xiaomi_band_pro` 并确认。
2. 点击「调试」，等待底部构建和安装日志完成。
3. 右侧切到「运行中的模拟器」，不要停留在「用户引导」。
4. 用 `adb devices -l` 确认 Android 模拟器与 Vela 模拟器使用不同端口。两者同时运行时通常是 `emulator-5554` 和 `emulator-5556`。
5. 如果 AIoT 插件曾因 AVD 运行登记损坏而报错，关闭对应模拟器和 AIoT 窗口后重新打开再调试。

## 真机联调

Wearable SDK 要求 APK 与 RPK 使用同一个应用包名和配套签名。默认调试构建的 APK 和 RPK 使用各自的默认证书，联调时需要用配套证书重新打包。Android 发布签名在 `android-app/local.properties` 配置 `fundBandStoreFile`、`fundBandStorePassword`、`fundBandKeyAlias` 和 `fundBandKeyPassword`，再运行 `./gradlew :app:assembleRelease`。手环端把对应证书和私钥放在 `band-app/sign/release/`，文件名为 `certificate.pem` 和 `private.pem`，然后运行 `npm run release`。

Wearable SDK 桥接代码参考 CodexQuota。其 MIT 许可见 [LICENSE.codex-quota-band](LICENSE.codex-quota-band)。
