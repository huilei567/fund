const test = require("node:test");
const assert = require("node:assert/strict");

const {
  sanitizeFundSnapshot,
  createListView,
  createDetailView,
  createProfitView,
  createEmptyView,
  formatPct,
} = require("../src/common/fund-state.cjs");

function navRecord(overrides) {
  return {
    value: 1.2345,
    changePct: 0.42,
    asOf: "2026-12-04",
    lastCheckedAt: "2026-12-04T21:04:11+08:00",
    status: "ok",
    ...overrides,
  };
}

function quoteRecord(overrides) {
  return {
    value: 3.456,
    changePct: 1.26,
    asOf: "2026-12-04T15:00:00+08:00",
    lastCheckedAt: "2026-12-04T15:00:07+08:00",
    status: "ok",
    ...overrides,
  };
}

function snapshot(overrides) {
  return {
    type: "fund_snapshot",
    version: 1,
    nonce: "abc123",
    refreshing: false,
    mode: "etf_hourly",
    items: [
      {
        code: "510300.SH",
        name: "沪深300ETF",
        kind: "etf",
        nav: navRecord(),
        quote: quoteRecord(),
      },
    ],
    ...overrides,
  };
}

test("合法快照通过校验并只保留白名单字段", () => {
  const result = sanitizeFundSnapshot(snapshot());
  assert.equal(result.mode, "etf_hourly");
  assert.deepEqual(Object.keys(result), ["nonce", "refreshing", "mode", "items"]);
  assert.deepEqual(Object.keys(result.items[0]), ["code", "name", "kind", "nav", "quote"]);
});

function profitSnapshot(overrides) {
  return snapshot({
    version: 2,
    profit: {
      period: "day",
      code: null,
      page: 0,
      lastPage: 1,
      status: "ready",
      codes: ["510300.SH"],
      rows: [
        { date: "2026-12-04", amount: "12.50" },
        { date: "2026-12-03", amount: "-6.25" },
        { date: "2026-12-02", amount: "0.00" },
      ],
      ...overrides,
    },
  });
}

test("新版手环仍能读取旧版手机的行情快照", () => {
  const legacy = sanitizeFundSnapshot(snapshot());
  assert.equal(legacy.profit, undefined);
  assert.equal(createListView(legacy).items.length, snapshot().items.length);
});

test("收益图从左到右按日期显示，点击负收益柱可读取金额", () => {
  const profit = sanitizeFundSnapshot(profitSnapshot()).profit;
  assert.deepEqual({ page: profit.page, last: profit.lastPage }, { page: 0, last: 1 });
  const view = createProfitView(profit, "2026-12-03");
  assert.equal(view.amountText, "-6.25 元");
  assert.equal(view.tone, "down");
  assert.deepEqual(view.bars.map((bar) => [bar.date, bar.up, bar.down, bar.selected]), [
    ["2026-12-02", 0, 0, false],
    ["2026-12-03", 0, 19, true],
    ["2026-12-04", 38, 0, false],
  ]);
});

test("收益快照拒绝附带份额、非法页码和乱序周期", () => {
  assert.throws(() => sanitizeFundSnapshot(profitSnapshot({ shares: "20" })), /field/);
  assert.throws(() => sanitizeFundSnapshot(profitSnapshot({ page: 2 })), /page/);
  assert.throws(() => sanitizeFundSnapshot(profitSnapshot({
    rows: [{ date: "2026-12-01", amount: "1.23" }, { date: "2026-12-04", amount: "9.00" }],
  })), /date/);
  assert.throws(() => sanitizeFundSnapshot(profitSnapshot({ rows: [{ date: "2026-12-01", amount: "4e10" }] })), /amount/);
});

test("顶层多余字段整份拒绝", () => {
  assert.throws(() => sanitizeFundSnapshot({ ...snapshot(), extra: 1 }), /unexpected snapshot field/);
});

test("非法基金代码整份拒绝", () => {
  const bad = snapshot();
  bad.items[0].code = "510300";
  assert.throws(() => sanitizeFundSnapshot(bad), /invalid code/);
});

test("带小数秒的检查时间被拒绝", () => {
  const bad = snapshot();
  bad.items[0].quote.lastCheckedAt = "2026-12-04T15:00:07.123+08:00";
  assert.throws(() => sanitizeFundSnapshot(bad), /invalid checked time/);
});

test("超过 5 只自选被拒绝", () => {
  const base = snapshot();
  const items = [];
  for (let index = 0; index < 6; index += 1) items.push({ ...base.items[0] });
  assert.throws(() => sanitizeFundSnapshot({ ...base, items }), /invalid items/);
});

test("ETF 小时档列表优先展示场内价格", () => {
  const view = createListView(sanitizeFundSnapshot(snapshot()));
  assert.equal(view.modeLabel, "ETF 小时档");
  assert.equal(view.items[0].changeText, "+1.26%");
  assert.equal(view.items[0].metaText, "场内 · 15:00");
  assert.equal(view.items[0].statusText, "");
  assert.equal(view.items[0].tone, "up");
});

test("净值待公布时列表降级为 -- 并标注待公布", () => {
  const pending = snapshot({ mode: "daily" });
  pending.items[0].kind = "open_end";
  pending.items[0].quote = null;
  pending.items[0].nav = navRecord({ value: null, changePct: null, asOf: null, status: "pending" });
  const view = createListView(sanitizeFundSnapshot(pending));
  assert.equal(view.modeLabel, "每日净值");
  assert.equal(view.items[0].changeText, "--");
  assert.equal(view.items[0].statusText, "待公布");
  assert.equal(view.items[0].pending, true);
});

test("检查失败在列表中显示为异常", () => {
  const failed = snapshot({ mode: "daily" });
  failed.items[0].quote = null;
  failed.items[0].nav = navRecord({ status: "error" });
  const view = createListView(sanitizeFundSnapshot(failed));
  assert.equal(view.items[0].statusText, "异常");
  assert.equal(view.items[0].statusTone, "danger");
});

test("详情页 ETF 同时给出场内价格与正式净值", () => {
  const detail = createDetailView(sanitizeFundSnapshot(snapshot()), "510300.SH");
  assert.equal(detail.name, "沪深300ETF");
  assert.equal(detail.quote.title, "场内价格");
  assert.equal(detail.quote.metaText, "报价 15:00");
  assert.equal(detail.nav.title, "正式净值");
  assert.equal(detail.nav.changeText, "较上期 +0.42%");
  assert.equal(detail.modeLabel, "小时档");
  assert.equal(detail.checkedText, "21:04");
});

test("详情页对未知代码返回空", () => {
  assert.equal(createDetailView(sanitizeFundSnapshot(snapshot()), "000001.OF"), null);
});

test("空态结构与列表兼容", () => {
  const empty = createEmptyView();
  assert.equal(empty.hasItems, false);
  assert.equal(empty.modeLabel, "每日净值");
  assert.deepEqual(empty.items, []);
});

test("涨跌格式化统一三位小数符号", () => {
  assert.equal(formatPct(1.26), "+1.26%");
  assert.equal(formatPct(-0.48), "−0.48%");
  assert.equal(formatPct(0), "0.00%");
  assert.equal(formatPct(null), "--");
});
