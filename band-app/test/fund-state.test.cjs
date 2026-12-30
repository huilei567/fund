const test = require("node:test");
const assert = require("node:assert/strict");

const {
  sanitizeFundSnapshot,
  createListView,
  createDetailView,
  createProfitView,
  createCalendarView,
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

test("基金名仍拒绝空串、非字符串和控制字符", () => {
  const input = snapshot();
  for (const name of ["", null, "基金\nA", "基金\u007f"]) {
    input.items[0].name = name;
    assert.throws(() => sanitizeFundSnapshot(input), /invalid name/);
  }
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

function profitSnapshotV3(overrides) {
  return snapshot({
    version: 3,
    profit: {
      period: "day",
      code: null,
      page: 0,
      lastPage: 0,
      status: "ready",
      codes: ["510300.SH", "000001.OF"],
      rows: [{ date: "2026-12-04", amount: "12.50" }],
      detail: [
        {
          date: "2026-12-04",
          funds: [
            { code: "510300.SH", amount: "20.00" },
            { code: "000001.OF", amount: "-7.50" },
          ],
        },
      ],
      ...overrides,
    },
  });
}

test("收益明细随快照下发，按盈亏排序并补上基金名", () => {
  const profit = sanitizeFundSnapshot(profitSnapshotV3()).profit;
  const view = createProfitView(profit, "2026-12-04", [
    { code: "510300.SH", name: "沪深300ETF" },
    { code: "000001.OF", name: "华夏成长" },
  ]);
  assert.equal(view.hasDetail, true);
  assert.deepEqual(view.detailRows, [
    { name: "沪深300ETF", amountText: "+20.00", tone: "up" },
    { name: "华夏成长", amountText: "-7.50", tone: "down" },
  ]);
});

test("明细结构不合规整份拒绝", () => {
  assert.throws(
    () => sanitizeFundSnapshot(profitSnapshotV3({ detail: [{ date: "2026-12-04", funds: [{ code: "510300.SH" }] }] })),
    /field/,
  );
  assert.throws(
    () => sanitizeFundSnapshot(profitSnapshotV3({ detail: [{ date: "2026-12-04", funds: [{ code: "bad", amount: "1.00" }] }] })),
    /code/,
  );
});

test("旧版收益快照没有明细时不显示明细区", () => {
  const profit = sanitizeFundSnapshot(profitSnapshot()).profit;
  assert.equal(createProfitView(profit, null).hasDetail, false);
});

function profitSnapshotV4(overrides) {
  return snapshot({
    version: 4,
    profit: {
      period: "day",
      code: null,
      page: 0,
      lastPage: 0,
      status: "ready",
      codes: ["510300.SH", "000001.OF"],
      rows: [{ date: "2026-12-04", amount: "12.50" }],
      detail: [{ date: "2026-12-04", funds: [{ code: "510300.SH", amount: "12.50" }] }],
      calendar: [
        {
          date: "2026-12-04",
          amount: "12.50",
          percent: "0.42",
          funds: [
            { code: "510300.SH", amount: "20.00" },
            { code: "000001.OF", amount: "-7.50" },
          ],
        },
        { date: "2026-12-03", amount: "-3.20", percent: null, funds: [{ code: "000001.OF", amount: "-3.20" }] },
      ],
      ...overrides,
    },
  });
}

const CALENDAR_ITEMS = [
  { code: "510300.SH", name: "沪深300ETF" },
  { code: "000001.OF", name: "华夏成长" },
];

test("v4 日历序列随快照下发并通过校验", () => {
  const profit = sanitizeFundSnapshot(profitSnapshotV4()).profit;
  assert.equal(profit.calendar.length, 2);
  assert.equal(profit.calendar[0].date, "2026-12-04");
  assert.equal(profit.calendar[0].percent, "0.42");
  assert.equal(profit.calendar[1].percent, null);
  assert.equal(profit.calendar[0].funds.length, 2);
});

test("v4 没带日历时字段集合仍然合法", () => {
  const base = profitSnapshotV4();
  delete base.profit.calendar;
  const profit = sanitizeFundSnapshot(base).profit;
  assert.equal(profit.calendar, null);
});

test("日历结构不合规整份拒绝", () => {
  assert.throws(
    () => sanitizeFundSnapshot(profitSnapshotV4({ calendar: [{ date: "2026-12-04", amount: "12.50", funds: [] }] })),
    /field/,
  );
  assert.throws(
    () => sanitizeFundSnapshot(profitSnapshotV4({ calendar: [{ date: "2026-12-04", amount: "12.5", percent: null, funds: [] }] })),
    /amount/,
  );
  assert.throws(
    () => sanitizeFundSnapshot(profitSnapshotV4({ calendar: [{ date: "2026-12-04", amount: "12.50", percent: "x", funds: [] }] })),
    /percent/,
  );
});

test("日视图铺满整月，未来日期置灰且不可点", () => {
  const profit = sanitizeFundSnapshot(profitSnapshotV4()).profit;
  const view = createCalendarView(profit.calendar, "day", "2026-12", "2026-12-04", null, CALENDAR_ITEMS);
  assert.equal(view.columns, 7);
  assert.equal(view.weekday, true);
  // 2026-12-01 是周二，前面补 2 个占位空格，加上 31 天
  assert.equal(view.cells.length, 33);
  assert.equal(view.cells[0].blank, true);
  const today = view.cells.find((cell) => cell.label === "今");
  assert.equal(today.key, "2026-12-04");
  assert.equal(today.cls, "cell-7 cell-selected-up");
  const future = view.cells.find((cell) => cell.key === "2026-12-20");
  assert.equal(future.future, true);
  assert.equal(future.valueText, "");
});

test("日历区分今日未更新与已同步的零收益，选中时使用浅蓝底深色字", () => {
  const date = "2026-12-15";
  const pending = createCalendarView([], "day", "2026-12", date, date, []);
  const today = pending.cells.find(cell => cell.today);
  assert.equal(today.bg, "#d9e7f0");
  assert.equal(today.labelColor, "#20262a");
  assert.equal(today.valueColor, "#68747d");
  assert.equal(today.valueText, "未更新");
  assert.equal(today.percentText, "未更新");
  assert.equal(pending.detailTotalText, "");

  const zero = createCalendarView([{ date, amount: "0.00", percent: null, funds: [] }], "day", "2026-12", date, date, []);
  const confirmed = zero.cells.find(cell => cell.today);
  assert.equal(confirmed.bg, today.bg);
  assert.equal(confirmed.valueText, "0.00");
  assert.equal(confirmed.percentText, "0.00%");
  assert.equal(zero.detailTotalText, "0.00");
});

test("日历盈亏用浅红绿底，选中后使用实色底白字", () => {
  const { calendar } = sanitizeFundSnapshot(profitSnapshotV4()).profit;
  const view = createCalendarView(calendar, "day", "2026-12", "2026-12-05", "2026-12-03", CALENDAR_ITEMS);
  const cell = key => view.cells.find(item => item.key === key);
  assert.ok(cell("2026-12-03").height >= 40);
  assert.equal(cell("2026-12-03").bg, "#198052");
  assert.equal(cell("2026-12-03").valueColor, "#ffffff");
  assert.equal(cell("2026-12-04").bg, "#f2e5e4");
  assert.equal(cell("2026-12-05").bg, "#e9ecec");
  const selected = createCalendarView(calendar, "day", "2026-12", "2026-12-05", "2026-12-04", CALENDAR_ITEMS);
  assert.equal(selected.cells.find(item => item.key === "2026-12-04").bg, "#c5423e");
  assert.equal(selected.cells.find(item => item.key === "2026-12-03").bg, "#ddece7");
});

test("周视图按自然周聚合，当期标签是本周", () => {
  const profit = sanitizeFundSnapshot(profitSnapshotV4()).profit;
  const view = createCalendarView(profit.calendar, "week", "2026-12", "2026-12-04", null, CALENDAR_ITEMS);
  assert.equal(view.columns, 2);
  assert.ok(view.cells.every(cell => cell.width >= 128 && cell.height >= 46));
  assert.equal(view.cells[4].label, "12.28-1.03");
  assert.equal(view.gridHeight, 3 * (view.cells[0].height + 2));
  assert.ok(view.gridHeight <= 192);
  const current = view.cells.find((cell) => cell.label === "本周");
  assert.equal(current.key, "2026-11-30");
  assert.equal(current.valueText, "9.30");
  assert.equal(view.detailTitle, "当周收益明细");
  assert.equal(view.detailRange, "11.30-12.06");
});

test("月视图和年视图按周期聚合，默认高亮最近有数据的区间", () => {
  const profit = sanitizeFundSnapshot(profitSnapshotV4()).profit;
  const month = createCalendarView(profit.calendar, "month", "2026", "2026-12-04", null, CALENDAR_ITEMS);
  assert.equal(month.cells.length, 12);
  assert.equal(month.cells[11].label, "本月");
  assert.equal(month.cells[11].selected, true);
  assert.equal(month.detailRange, "2026.12");

  const year = createCalendarView(profit.calendar, "year", "2026", "2026-12-04", null, CALENDAR_ITEMS);
  assert.equal(year.cells.length, 9);
  assert.equal(year.title, "2018-2026");
  assert.equal(year.cells[8].label, "本年");
  assert.equal(year.detailTitle, "收益明细");
  assert.equal(year.detailRange, "投资以来");
});

test("日历明细按盈亏排序并补上基金名", () => {
  const profit = sanitizeFundSnapshot(profitSnapshotV4()).profit;
  const view = createCalendarView(profit.calendar, "day", "2026-12", "2026-12-04", null, CALENDAR_ITEMS);
  assert.deepEqual(view.detailRows, [
    { name: "沪深300ETF", amountText: "+20.00", tone: "up" },
    { name: "华夏成长", amountText: "-7.50", tone: "down" },
  ]);
  assert.equal(view.detailTotalText, "+12.50");
  assert.equal(view.detailPercentText, "+0.42%");
});
