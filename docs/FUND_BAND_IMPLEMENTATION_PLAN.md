# 小米手环基金看板实施计划

## 1. 交付目标

交付独立的 Android APK 和小米手环 10 RPK。用户在 Android 手机上添加、删除和排序最多 5 只自选基金，在手环上查看涨跌幅、行情日期和详情。首版支持 Android 8.0 及以上，所有采集和展示时间统一采用 `Asia/Shanghai`。

| 更新档位 | 场外基金 | ETF |
| --- | --- | --- |
| 每日，默认 | 晚间检查正式净值 | 晚间检查正式净值 |
| ETF 小时档，可选 | 沿用每日净值更新 | 交易时段约每小时查场内价格，晚间仍检查正式净值 |

数据链路为 `Tushare → Android 采集与缓存 → 小米运动健康 / Wearable SDK → 手环快应用`。手环打开时先展示本地缓存，再向手机取快照。小米官方支持表将手环 10 的 `system.fetch` 标为不支持。 [Vela 网络请求支持表](https://iot.mi.com/vela/quickapp/zh/features/network/fetch.html)

## 2. 数据源与调度

| 数据 | 接口和字段 | 更新规则 |
| --- | --- | --- |
| 正式净值 | `fund_nav`，取 `ts_code`、`nav_date`、`ann_date`、`unit_nav`、`adj_nav` | 按代码查询最近 30 天。交易日约 21:00 首查，缺目标净值日期时于 23:00 和次日 09:00 补查。 |
| ETF 场内价格 | `rt_etf_k`，取 `ts_code`、`close`、`pre_close`、`trade_time` | 交易日约 10:30、11:30、14:00、15:00 检查。午休和休市时继续展示最后一笔有效行情。 |
| 交易日历 | `trade_cal`，使用 `SSE` 的 `cal_date`、`is_open` | 缓存未来 30 天，覆盖剩余不足 7 天时续取。当天日历未知时暂停自动 ETF 盘中请求，保留手机手动检查入口。 |

1. **正式净值。** 按 `nav_date` 去重，同日优先采用最近公告。展示 `unit_nav` 和 `nav_date`。以最近两个不同净值日期的 `adj_nav` 计算 `(本期 / 上期 − 1) × 100%`，标注「较上期」。比较基准缺失或无效时，涨跌显示 `--`。
2. **ETF 场内价格。** 展示 `close`，用 `(close / pre_close − 1) × 100%` 计算涨跌。昨收缺失或为零时，价格照常展示，涨跌显示 `--`。报价时间采用 `trade_time`。ETF 场内价格与正式净值分别保存。
3. **后台任务。** 注册一个带联网约束的 WorkManager 周期任务，每 30 分钟检查一次到期时点。手机打开和手环请求也走同一套到期判断。按日期、行情类型和时点去重，同一基金同种行情 5 分钟内合并请求。系统延迟时只补最近的到期时点。ETF 收盘后仅补取 15:00 档，接口仍返回旧报价时保留其原始时间。
4. **缓存和失败处理。** 每只基金独立保存行情时间和最近成功检查时间。查询成功但缺少目标日期净值时，显示「待公布」。超时、限流或数据异常时保留上次有效值。早于本地记录的响应不能覆盖当前行情。同一净值日期的新公告允许修正数值。节假日与 QDII 延迟按实际净值日期展示。

手机通过 HTTPS 访问 Tushare。用户在设置页填写自己的 Token，使用 Android Keystore 保护的本地存储。设置页分别检查正式净值、交易日历和 ETF 行情权限。`fund_nav` 和 `trade_cal` 当前各需至少 2000 积分，`rt_etf_k` 另需开通「ETF日线RT」。ETF 权限不足时继续提供每日档。 [正式净值](https://tushare.pro/document/2?doc_id=119) · [ETF 行情](https://tushare.pro/document/2?doc_id=400) · [交易日历](https://tushare.pro/document/2?doc_id=26) · [WorkManager 调度](https://developer.android.com/develop/background-work/background-tasks/persistent/getting-started/define-work)

## 3. 工程改造与接口

### Android

- 在 `android-app/` 实现独立 Android 应用。复用 CodexQuota 的 Wearable SDK 节点发现、消息监听和重连逻辑。APK 与 RPK 使用相同的包名 `com.fundband.app` 和配套签名，可与原 CodexQuota 应用共存。 [SDK 与签名配置](../README.md#真机联调)
- 自选页允许直接输入 6 位基金或 ETF 代码，并自动补全 `.OF/.SH/.SZ` 后缀；简称可留空。配置 Token 后通过 `fund_basic` 回填名称。按标准化代码去重，最多 5 只，新增后尝试首次取数。设置页提供 Token、更新档位、手环连接状态和「立即检查」。
- 手机本地保存自选列表、更新设置和最近一次有效行情。发送给手环的快照只包含自选和行情展示所需字段。

### 手机与手环同步协议

| 对象 | 字段 | 约定 |
| --- | --- | --- |
| 手环请求 | `type`、`version`、`nonce`、`refresh` | `type` 为 `fund_request`，`version` 为 `1`。`nonce` 标识一次请求。`refresh` 表示手环用户手动刷新。 |
| 手机响应 | `type`、`version`、`nonce`、`refreshing`、`mode`、`items` | `type` 为 `fund_snapshot`，回传请求的 `nonce`。`mode` 为 `daily` 或 `etf_hourly`。`items` 按手机自选顺序，最多 5 项。 |
| 基金项 | `code`、`name`、`kind`、`nav`、`quote` | `kind` 为 `open_end` 或 `etf`。`nav` 存正式净值，`quote` 存 ETF 场内行情。缺少记录时使用 `null`。 |
| 行情记录 | `value`、`changePct`、`asOf`、`lastCheckedAt`、`status` | `changePct` 使用百分数数值，例如 `1.26` 表示 `+1.26%`。`asOf` 对净值使用 `YYYY-MM-DD`，对场内价格使用带偏移量的 ISO 8601 时间。`status` 为 `ok`、`pending` 或 `error`。缺少可用数值或时间的字段使用 `null`。 |

手机先回传当前快照，再按需检查数据。若 `refreshing` 为 `true`，手环在前台等待 8 秒后再请求一次。手环验证协议版本、`nonce` 和字段格式后，使用 `system.storage` 整体替换快照。有效空列表清除旧自选。超时、无效响应或迟到响应保留当前有效快照。

### 手环快应用

- 在现有首页和详情页上开发，先检查小米手环 10 的 `212×520` 页面和弧形安全区。首页展示基金简称、带正负号的涨跌幅及日期或时间。每日档展示正式净值，ETF 小时档优先展示场内价格，缺少场内报价时展示正式净值。 [快应用入口](../band-app/src/manifest.json)
- 详情展示代码、数据类型、数值、涨跌和行情时间。ETF 可查看场内价格和正式净值。首页与详情明确标注数据类型。
- 首次打开且无有效快照时显示「暂无数据」。断开蓝牙时显示「离线」，请求无响应时显示「同步超时」，保留旧值及原始日期。退出页面时清理同步定时器。

## 4. 构建与交付顺序

| 阶段 | 实施任务 | 验收标准 |
| --- | --- | --- |
| 1. 真机链路 | 用 3 只模拟基金制作列表和详情，联调 APK/RPK 安装、授权、消息往返与缓存。 | 手环可查看列表及详情。断蓝牙后显示旧值和日期，重连后重新打开可同步。 |
| 2. 默认每日档 | 接自选存储、Token、`fund_nav`、交易日历和调度。 | 用真实自选代码对照单位净值与日期。用可控时钟覆盖三次检查、节假日、公告修正、QDII 延迟和单只失败。 |
| 3. ETF 小时档 | 接 `rt_etf_k`、档位切换和权限提示。 | 用实际 ETF 对照价格、昨收、涨跌和报价时间。覆盖午休、休市、收盘补取和权限不足。 |
| 4. 本地交付 | 构建并核验配套签名的 APK、RPK，记录版本、产物路径和真机结果。 | 首装与覆盖升级通过。自选和缓存保持可读。验证手机锁屏后调度延迟、重新打开补查、断网和重连。 |

构建前准备 JDK 17、Android SDK 36、Node.js、npm 和小米官方 `xms-wearable-lib_1.4_release.aar`。将 AAR 放入 `android-app/app/libs/`。开发构建在 Android 工程运行 `./gradlew :app:testDebugUnitTest :app:assembleDebug`，在手环工程运行 `npm ci` 和 `NODE_OPTIONS= npm run build`。发布候选在 Android 工程配置本地签名后运行 `./gradlew :app:assembleRelease`，手环工程配置同源证书后运行 `npm run release`。手环日常连接由小米运动健康维持，首次安装或升级 RPK 可通过 AstroBox 完成。 [签名与构建步骤](../README.md)

## 5. 验收输入

- 净值联调需要实际自选基金代码和具备净值、日历权限的 Tushare Token。ETF 小时档联调另需有行情权限的账号及至少一只沪深 ETF。
- 真机验收使用安装了小米运动健康的 Android 手机和小米手环 10。记录行情归属时间、手机检查时间和手环显示结果，核对三者是否各自正确。
- 2026-12-05 已完成阶段 1–3 的代码实现，状态见第 6 节。真实行情对照和手机与手环真机验收仍待执行。

## 6. 实施状态（1.0.0 候选，2026-12-05）

- **Android。** 已实现自选增删排序（最多 5 只）、Android Keystore 保护的 Token、`fund_nav` / `rt_etf_k` / `trade_cal` 采集、交易日历 30 天缓存、按到期时点调度、5 分钟合并与按时点去重、迟到响应保护、WorkManager 30 分钟周期，以及 `fund_request` / `fund_snapshot` 快照协议和自选、详情、设置三个页面。调试包内提供「载入示例基金」，未配置 Token 也能先验证链路。
- **手环。** 已实现 212×520 列表页与详情页、同步状态胶囊、缓存优先展示、`refreshing` 时 8 秒复查、离线 / 同步超时 / 暂无数据状态，以及 `system.storage` 整体替换快照。`docs/band-preview.html` 已与实现同步。
- **自动验证。** `:app:testDebugUnitTest` 32 项通过；`:app:lintDebug` 为 0 error / 6 个依赖版本提示；`:app:assembleDebug` 通过；手环 `npm run test:band` 12 项通过（快照白名单、列表 / 详情降级、涨跌格式）。
- **手环产物修复。** 此前构建出的 RPK 只含 `app.js`，缺少 `pages/index/index.js` 与 `pages/detail/detail.js`。排查结论：与项目代码无关；`aiot build` 的 rspack 编译在进程带 `NODE_OPTIONS` 注入（本机 Agent 沙箱的 node 文件系统代理）时，会静默丢掉内层入口的资产，同一份配置反复构建会随机成功或失败。清空该环境变量后连续多次构建稳定，RPK 已包含两个页面 js（未压缩 69349 B / 53826 B），清单 `router` 与 `pages` 一致。
- **调试产物路径。** `android-app/app/build/outputs/apk/debug/app-debug.apk` 与 `band-app/dist/com.fundband.app.debug.1.0.0.rpk`。
- **构建约定。** 手环构建用 `NODE_OPTIONS= npm run build`；产物校验用 `unzip -l dist/*.rpk` 确认 `app.js`、`pages/index/index.js`、`pages/detail/detail.js` 三项同时存在。
- **待真机验收。** 手环节点发现与权限授权、蓝牙往返与断连重连、锁屏后调度延迟、真实 Token 下净值与 ETF 报价对照、AstroBox 安装 RPK 后的页面可读性。
