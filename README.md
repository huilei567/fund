# 基金看板

Android 手机定时检查自选基金的正式净值和 ETF 场内价格，通过小米运动健康将行情快照同步到小米手环 10。手机端与手环端的应用包名均为 `com.huilei567.fundband`。

## 产品截图

Android 自选基金列表。

![Android 自选基金](media/android-watchlist.png)

Android 收益日历。

![Android 收益日历](media/android-profit-calendar.png)

手环自选行情、收益日历和收益图表。图中使用示例数据。

| 自选行情 | 收益日历 | 收益图表 |
| --- | --- | --- |
| ![手环自选行情](media/band-watchlist.png) | ![手环收益日历](media/band-calendar.png) | ![手环收益图表](media/band-chart.png) |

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

## GitHub Actions

只有推送 `v主版本.次版本.补丁版本` 标签才会触发 [Build Fund Band](.github/workflows/build.yml)。普通分支推送和 PR 不触发。工作流先运行双端测试，再以 `-NoVersionBump` 构建签名 APK 和 RPK。校验通过后，两份安装包一起上传到 Actions Artifacts 和对应的 GitHub Release。AstroBox 仍需在创作者平台单独提交审核。

首次使用前，在 GitHub 仓库的 Settings → Secrets and variables → Actions → Secrets 添加以下两个仓库密钥。复制完整 PEM 文本，包括首尾标记和换行，勿放入 Variables 或提交到 Git。

| Secret | 内容来源 |
| --- | --- |
| `FUND_BAND_CERTIFICATE_PEM` | `band-app/sign/release/certificate.pem` |
| `FUND_BAND_PRIVATE_PEM` | `band-app/sign/release/private.pem` |

工作流用同一对 PEM 临时生成 Android 签名库。默认从[小米设备通信文档](https://iot.mi.com/vela/quickapp/zh/features/network/interconnect.html)提供的示例包提取 Wearable SDK 1.4，并校验 AAR 的 SHA-256。可选仓库变量 `XMS_AAR_URL` 仍支持同一 AAR 的公开 HTTPS 直链。

在本地完成打包并提交版本文件、源码和 `downloads/` 下的新增文件后，将提交和对应标签推送到 GitHub。本仓库的 GitHub 远端名为 `github`。以下命令以 1.0.15 为例，标签必须与源码版本一致。

```sh
git push github main
git tag v1.0.15
git push github v1.0.15
```

从 1.0.15 起使用新包名。升级前先用旧手机版导出备份，在新应用导入后确认数据完整，再移除旧版。手环也需要安装新包名的配套 RPK。

## Windows 一键发布

双击项目根目录的 `build-release.cmd`，也可在 PowerShell 中运行：

```powershell
.\build-release.cmd
```

脚本按顺序构建签名版 APK 和 RPK，核对包名及配套证书，统一输出到 `dist/<打包时间>/`。首次运行需要准备下文的 SDK 和[双端签名](#真机联调)，以及 PATH 中的 Node.js 和 npm。Gradle 守护进程使用 JDK 25（可使用当前 Android Studio 自带的 JBR 25），Android 编译工具链使用 JDK 17。

默认同时递增两端的补丁版本和 versionCode，成功后更新 `manifest_v2.json` 以及 `downloads/`、`downloads/trial/` 中的手环包。只检查环境使用 `-Check`，按当前版本重新构建到 `dist/` 使用 `-NoVersionBump`。

## Android 手机端

使用 Android Studio 调试手机端时，导入 `android-app/` 下的 Gradle 工程。命令行构建需要 JDK 17、Android SDK 36，以及放在 `android-app/app/libs/` 的小米官方 `xms-wearable-lib_1.4_release.aar`。使用 `ANDROID_HOME` 或 `android-app/local.properties` 指定本机 SDK 路径。

```sh
cd android-app
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

调试 APK 位于 `android-app/app/build/outputs/apk/debug/app-debug.apk`。手机直接读取天天基金净值、腾讯 ETF 行情和新浪交易日历，无需账号或 Token。设置页可检查各数据源，调试包也提供示例基金。

交易日历解码参考 AKShare，按 [MIT 许可](android-app/app/src/main/assets/licenses/AKShare.txt)署名。

添加自选时可以直接输入 6 位基金代码，不需要手动补交易所后缀：

| 输入 | 自动结果 |
| --- | --- |
| `240022`（场外基金） | `240022.OF` |
| `510300`（沪市 ETF） | `510300.SH` |
| `159915`（深市 ETF） | `159915.SZ` |

输入完整的 6 位代码后，类型会在「场外基金」和「ETF」之间自动推断。简称可以留空，应用先显示「基金 + 代码」，联网查询成功后回填名称。当前版本支持基金和 ETF。

在基金详情填写生效日期和当时持有的总份额。调整份额时新增对应日期的记录，清仓时填 0。手机的「收益」页可以按年、月、周、日查看单只基金或自选合计。场外基金使用正式净值，货币基金使用万份收益，ETF 使用日收盘价。实际收到的现金分红和发生的费用可按日期录入。

## 小米手环端

使用 AIoT IDE 的「调试」按钮时，打开 Vela 子目录 `band-app/`，选择模拟器。日志中的目标包名应为 `com.huilei567.fundband`。模拟器未收到快照时显示「暂无数据」。

```sh
cd band-app
npm ci
npm run test:band
NODE_OPTIONS= npm run build
```

调试 RPK 位于 `band-app/dist/com.huilei567.fundband.debug.<version>.rpk`。可用 `unzip -l` 核对 `app.js`、`pages/index/index.js` 和 `pages/detail/detail.js`。

右侧没有出现 Vela 模拟器时，按以下顺序检查：

1. 点击顶部「选择设备」，只选择 `xiaomi_band_pro` 并确认。
2. 点击「调试」，等待底部构建和安装日志完成。
3. 右侧切到「运行中的模拟器」，不要停留在「用户引导」。
4. 用 `adb devices -l` 确认 Android 模拟器与 Vela 模拟器使用不同端口。两者同时运行时通常是 `emulator-5554` 和 `emulator-5556`。
5. 如果 AIoT 插件曾因 AVD 运行登记损坏而报错，关闭对应模拟器和 AIoT 窗口后重新打开再调试。

## 真机联调

Wearable SDK 要求 APK 与 RPK 使用同一个应用包名和配套签名。默认调试构建的 APK 和 RPK 使用各自的默认证书，联调时需要用配套证书重新打包。Android 发布签名在 `android-app/local.properties` 配置 `fundBandStoreFile`、`fundBandStorePassword`、`fundBandKeyAlias` 和 `fundBandKeyPassword`，再运行 `./gradlew :app:assembleRelease`。手环端把对应证书和私钥放在 `band-app/sign/release/`，文件名为 `certificate.pem` 和 `private.pem`，然后运行 `npm run release`。

Wearable SDK 桥接代码参考 CodexQuota。其 MIT 许可见 [LICENSE.codex-quota-band](LICENSE.codex-quota-band)。

### 排查手环同步失败

1. 手机和手环都升级到 1.0.11 或更高版本，在手环打开出现问题的页面，点刷新并等待结果。
2. 保持手环端基金看板打开。在手机「设置 → 同步日志」选择「手机」「手环」或「双端」，点「获取日志」，再点「导出 TXT」。
3. 如果手机请求不到手环日志，在手环「设置」点「发送日志到手机」，然后在手机重新获取。手机会标明缓存的接收时间。如果双向通信都失败，可直接查看手环设置下方的记录。

手机保留最近 120 条记录，手环保留最近 24 条。通过时间和相同的请求序号（如 `#3`）对照收发过程。手机记录数据包大小、耗时及失败阶段，手环记录接收进度和超时。日志不包含基金名称、代码、持仓或收益金额。
