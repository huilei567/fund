const assert = require("node:assert/strict");
const fs = require("node:fs");
const path = require("node:path");
const test = require("node:test");
const vm = require("node:vm");
const fundState = require("../src/common/fund-state.cjs");

const file = fs.readFileSync(path.join(__dirname, "../src/pages/index/index.ux"), "utf8");
const script = file.match(/<script>([\s\S]*?)<\/script>/)[1]
  .replace(/^import .*$/gm, "")
  .replace("export default {", "module.exports = {");

test("手环滚动区在底栏上方，常用按钮触控高度至少 40px", () => {
  const css = file.split("<style>")[1];
  function pixels(name, property = "height") {
    const rule = new RegExp("\\." + name + "(?:, [^{]+)? \\{[^}]*?\\s" + property + ": (\\d+)px;");
    return Number(css.match(rule)[1]);
  }
  const top = pixels("header", "margin-top") + pixels("header") +
    pixels("status-line") + pixels("status-line", "margin-bottom");
  assert.ok(top + pixels("content-scroll") + 8 <=
    pixels("page") - pixels("tabs", "bottom") - pixels("tabs"));
  for (const name of ["header-action", "period", "tool", "tool-text", "nav-arrow", "page-action", "tab"]) {
    assert.ok(pixels(name) >= 40, name);
  }
});

function createBand(connection, storage = { get() {}, set() {} }) {
  const module = { exports: {} };
  const pending = new Map();
  let nextTimer = 0;
  vm.runInNewContext(script, {
    module,
    fundState,
    interconnect: { instance: () => connection },
    storage,
    setTimeout: (action) => { pending.set(++nextTimer, action); return nextTimer; },
    clearTimeout: (timer) => pending.delete(timer),
  });
  const page = Object.assign({}, module.exports, module.exports.private, { visible: true });
  page.onInit();
  return { page, pending };
}

const funds = [
  { code: "240022.OF", name: "华宝", amount: "16.13" },
  { code: "018044.OF", name: "天弘", amount: "20.97" },
  { code: "007859.OF", name: "平安5-10年期政策性金融债债券A", amount: "42.58" },
];

function calendarPage() {
  const { page } = createBand({ send() { throw new Error("unexpected request"); } });
  page.anchorKey = "2024-12";
  page.items = funds;
  page.applyProfit({
    period: "day", code: null, codes: funds.map(f => f.code), page: 0, lastPage: 0, status: "ready",
    rows: [{ date: "2024-12-14", amount: "79.68" }],
    detail: [{ date: "2024-12-14", funds }],
    calendar: [
      { date: "2024-12-14", funds, amount: "79.68", percent: "0.38" },
      { date: "2024-12-13", funds: funds.slice(0, 1), amount: "16.13", percent: "0.18" },
      { date: "2024-11-29", funds, amount: "79.68", percent: "0.38" },
    ],
  });
  return page;
}

test("date taps reuse the grid and show empty dates without jumping back", () => {
  const page = calendarPage();
  const grid = page.calendar.cells;
  page.connected = true;
  page.refreshCalendar = () => assert.fail("date tap rebuilt the calendar");
  page.selectBucket("2024-12-13");
  assert.equal(page.calendar.cells, grid);
  assert.equal(page.calendar.detailTotalText, "+16.13");
  assert.deepEqual(grid.filter(c => c.selected).map(c => c.key), ["2024-12-13"]);
  page.selectBucket("2024-12-12");
  assert.equal(page.calendar.detailRange, "2024.12.12");
  assert.equal(page.calendar.detailRows.length, 0);
  assert.equal(page.calendar.detailTotalText, "0.00");
  page.selectBucket("");
  page.selectBucket("2024-11-29");
  assert.equal(page.calendar.detailKey, "2024-12-12");
});

test("date taps reuse detail rows and keep the last tap when switching quickly", () => {
  const page = calendarPage();
  page.applyProfit({
    period: "day", codes: funds.map(f => f.code), page: 0, lastPage: 0, status: "ready", rows: [],
    calendar: ["14", "13"].map(day => ({
      date: "2024-12-" + day, percent: null, amount: "1.00",
      funds: funds.map((f, i) => ({ code: f.code, amount: String(day === "14" ? i + 1 : -i - 1) + ".00" })),
    })),
  });
  const rows = page.calendar.detailRows;
  const first = rows[0];
  for (let i = 0; i < 21; i++) {
    const cell = page.calendar.cells[i % 2 ? 13 : 12];
    page.selectBucket(cell.key, cell.slot);
  }
  assert.equal(page.calendar.detailRows, rows);
  assert.equal(rows[0], first);
  assert.equal(first.name, "华宝");
  assert.equal(first.amountText, "-1.00");
  assert.equal(page.calendar.detailTotalText, "-6.00");
  page.selectBucket("2024-12-14", 13);
  assert.equal(page.calendar.detailKey, "2024-12-13");
});

test("month paging has stable cell slots, unique even for placeholders", () => {
  const page = calendarPage();
  const slots = () => page.calendar.cells.map(c => c.slot);
  const before = slots();
  assert.equal(new Set(before).size, before.length);
  page.shiftCalendar(-1);
  assert.deepEqual(slots().slice(0, 30), before.slice(0, 30));
  assert.equal(page.calendar.detailKey, "2024-11-29");
  page.shiftCalendar(1);
  assert.equal(page.calendar.detailKey, "2024-12-14");
});

test("paging reuses grid cells and detail rows, including across different month lengths", () => {
  const page = calendarPage();
  const view = page.calendar;
  const cells = view.cells.slice();
  const row = view.detailRows[0];
  page.connected = true;
  page.shiftCalendar(-1);
  assert.ok(page.calendar === view);
  assert.ok(cells.every((cell, i) => view.cells[i] === cell));
  assert.ok(view.detailRows[0] === row);
  assert.equal(view.cells.length, 35);
  assert.equal(view.cells[0].blank, true);
  assert.equal(view.cells[33].key, "2024-11-29");
  assert.equal(view.cells[33].selected, true);
  page.shiftCalendar(-1);
  assert.equal(view.detailKey, null);
  assert.equal(view.detailRows.length, 0);
  assert.equal(view.cells.some(cell => cell.selected), false);
  page.shiftCalendar(1);
  page.shiftCalendar(1);
  assert.equal(view.cells.length, 31);
  assert.equal(view.cells[0].key, "2024-12-01");
  assert.equal(view.detailKey, "2024-12-14");
  assert.equal(view.detailRows[0].name, funds[2].name);
});

test("calendar swipes page by month, year and nine-year ranges without moving beyond today", () => {
  const page = calendarPage();
  const year = new Date().getFullYear();
  for (const period of ["day", "week", "month", "year"]) {
    page.selectPeriod(period);
    page.anchorKey = period === "day" || period === "week" ? "2024-12" : "2024";
    page.showCalendarPage();
    page.swipeCalendar({ direction: "right" });
    const previous = { day: "2024-11", week: "2024-11", month: "2023", year: "2015" };
    assert.equal(page.anchorKey, previous[period]);
    page.swipeCalendar({ direction: "left" });
    assert.equal(page.anchorKey, period === "day" || period === "week" ? "2024-12" : "2024");
  }
  page.anchorKey = String(year);
  page.showCalendarPage();
  page.swipeCalendar({ direction: "left" });
  assert.equal(page.anchorKey, String(year));
});

test("vertical swipes and chart mode leave the calendar alone", () => {
  const page = calendarPage();
  const grid = page.calendar.cells;
  page.swipeCalendar({ direction: "up" });
  page.swipeCalendar({ direction: "down" });
  page.setChartMode(true);
  page.swipeCalendar({ direction: "right" });
  assert.equal(page.calendar.cells, grid);
  assert.equal(page.calendar.detailKey, "2024-12-14");
});

test("recent profit and watchlist tabs reuse data, stale tabs queue only the final request", () => {
  const requests = [];
  const { page, pending } = createBand({ send({ data }) { requests.push(data); } });
  page.connected = true;
  page.requestSnapshot(false);
  page.handleMessage({
    type: "fund_snapshot", version: 4, nonce: page.requestNonce, refreshing: false, mode: "daily", items: [],
    profit: { period: "day", code: null, page: 0, lastPage: 0, status: "empty", codes: [], rows: [], detail: [], calendar: [] },
  });
  const cells = page.calendar.cells;
  for (let i = 0; i < 10; i++) page.switchScreen(i % 2 ? "profit" : "watchlist");
  assert.equal(requests.length, 1);
  assert.equal(pending.size, 0);
  assert.equal(page.calendar.cells, cells);
  page.lastSnapshotAtMs = 0;
  page.calendarNeedsSync = true;
  page.switchScreen("watchlist");
  page.switchScreen("profit");
  assert.equal(requests.length, 1);
  assert.equal(pending.size, 1);
  pending.values().next().value();
  assert.equal(requests[1].profitCalendar, true);
});

test("manual refresh supersedes navigation and hiding the page cancels a queued sync", () => {
  const requests = [];
  const { page, pending } = createBand({ send({ data }) { requests.push(data); } });
  page.connected = true;
  page.switchScreen("watchlist");
  const timer = page.navigationTimer;
  page.manualRefresh();
  assert.equal(pending.has(timer), false);
  assert.equal(requests[0].refresh, true);
  page.switchScreen("profit");
  assert.equal(pending.size, 1);
  page.onHide();
  assert.equal(pending.size, 0);
  assert.equal(requests.length, 1);
});

test("chart paging uses local data first and coalesces requests without losing older phone pages", () => {
  const requests = [];
  const { page, pending } = createBand({ send({ data }) { requests.push(data); } });
  page.connected = true;
  page.applyProfit({
    period: "day", codes: [], page: 0, lastPage: 60, status: "ready", rows: [],
    calendar: Array.from({ length: 26 }, (_, i) => ({
      date: "2024-12-" + String(31 - i).padStart(2, "0"), amount: "2.00", percent: null, funds: [],
    })),
  });
  page.setChartMode(true);
  page.pageOlder();
  page.pageOlder();
  page.pageNewer();
  assert.equal(page.profitLastPage, 60);
  assert.equal(page.profitView.date, "2024-12-23");
  assert.equal(requests.length, 0);
  assert.equal(pending.size, 1);
  pending.values().next().value();
  assert.equal(requests[0].profitPage, 1);
});

test("single, multiple and all funds update the selected date and detail offline", () => {
  const page = calendarPage();
  page.selectBucket("2024-12-14");
  page.toggleFund(funds[0].code);
  assert.equal(page.calendar.detailTotalText, "+16.13");
  page.toggleFund(funds[1].code);
  assert.equal(page.calendar.detailTotalText, "+37.10");
  assert.equal(page.profitView.amountText, "+37.10 元");
  assert.equal(page.calendar.detailPercentText, "");
  assert.equal(page.calendar.cells.find(c => c.key === "2024-12-14").valueText, "37.10");
  assert.deepEqual(page.calendar.detailRows.map(r => r.name), ["天弘", "华宝"]);
  page.toggleFund("");
  assert.equal(page.calendar.detailTotalText, "+79.68");
  page.shiftCalendar(-1);
  assert.equal(page.calendar.detailRange, "2024.11.29");
});

test("changing selection rejects late responses and requests the correct group rate", () => {
  const requests = [];
  const { page } = createBand({ send({ data }) { requests.push(data); } });
  page.connected = true;
  page.anchorKey = "2024-12";
  page.items = funds;
  page.profitCodes = funds.map(f => f.code);
  page.toggleFund(funds[0].code);
  page.toggleFund(funds[1].code);
  const current = requests[1];
  assert.equal(requests[0].profitCode, funds[0].code);
  assert.equal(current.profitCode, null);
  assert.deepEqual(Array.from(current.profitCodes), ["240022.OF", "018044.OF"]);
  const pair = funds.slice(0, 2).map(({ code, amount }) => ({ code, amount }));
  const reply = {
    type: "fund_snapshot", version: 4, nonce: current.nonce, refreshing: false, mode: "daily",
    items: funds.map(({ code, name }) => ({ code, name, kind: "open_end", nav: null, quote: null })),
    profit: {
      code: null, period: "day", page: 0, lastPage: 0, status: "ready", codes: page.profitCodes,
      rows: [{ date: "2024-12-14", amount: "37.10" }],
      detail: [{ date: "2024-12-14", funds: pair }],
      calendar: [{ date: "2024-12-14", amount: "37.10", percent: "1.23", funds: pair }],
    },
  };
  page.handleMessage({ ...reply, nonce: requests[0].nonce });
  assert.equal(page.requestNonce, current.nonce);
  page.handleMessage(reply);
  assert.equal(page.statusText, "已同步");
  assert.equal(page.calendar.detailPercentText, "+1.23%");
  assert.equal(page.calendar.detailTotalText, "+37.10");
  page.toggleFund("");
  assert.equal(page.calendar.detailTotalText, "");
  assert.equal(requests[2].profitCalendar, true);
});

test("missing SDK send callback still ends the refresh", () => {
  const connection = { send() {} };
  const { page, pending } = createBand(connection);
  connection.onopen();
  assert.equal(page.refreshing, true);
  pending.get(page.timeoutTimer)();
  assert.equal(page.refreshing, false);
  assert.equal(page.statusText, "发送超时");
});

test("a sent request with no phone reply shows the stage that timed out", () => {
  const connection = { send: ({ success }) => success() };
  const { page, pending } = createBand(connection);
  connection.onopen();
  pending.get(page.timeoutTimer)();
  assert.equal(page.statusText, "手机未回传");
  assert.equal(page.connected, true);
});

test("imported long names survive watchlist sync and cache reload", () => {
  const cache = {};
  const storage = {
    set({ key, value }) { cache[key] = value; },
    get({ key, success }) { success(cache[key]); },
  };
  const connection = { send({ success }) { success(); } };
  const { page } = createBand(connection, storage);
  page.screen = "watchlist";
  connection.onopen();
  page.handleMessage({
    type: "fund_snapshot", version: 1, nonce: page.requestNonce, refreshing: false, mode: "daily",
    items: funds.map(({ code, name }) => ({ code, name, kind: "open_end", nav: null, quote: null })),
  });
  assert.equal(page.statusText, "已同步");
  assert.equal(page.items[2].name, funds[2].name);
  assert.equal(createBand({}, storage).page.items[2].name, funds[2].name);
});

test("large profit reply reassembles out of order without replacing cache on a missing part", () => {
  const sent = [];
  const connection = { send({ data, success }) { sent.push(data); success(); } };
  const { page, pending } = createBand(connection);
  connection.onopen();
  assert.equal(sent[0].parts, true);
  const nonce = page.requestNonce;
  const raw = JSON.stringify({
    type: "fund_snapshot", version: 4, nonce, refreshing: false, mode: "daily",
    items: funds.map(({ code, name }) => ({ code, name, kind: "open_end", nav: null, quote: null })),
    profit: { code: null, period: "day", page: 0, lastPage: 0, status: "ready", codes: funds.map(f => f.code),
      rows: [], detail: [], calendar: [["2024-12-14", "37.10", "1.23", "16.13", "20.97", null]] },
  });
  page.anchorKey = "2024-12";
  const part = { type: "fund_part", nonce, index: 1, count: 2, data: raw.slice(100) };
  page.handleMessage(part);
  page.handleMessage(part);
  assert.equal(page.refreshing, true);
  assert.equal(page.hasItems, false);
  page.handleMessage({ ...part, index: 0, data: raw.slice(0, 100) });
  assert.equal(page.statusText, "已同步");
  assert.equal(page.items[2].name, funds[2].name);
  assert.equal(page.calendar.detailTotalText, "+37.10");
  assert.equal(page.calendar.detailRows.length, 2);
  page.manualRefresh();
  page.handleMessage({ ...part, nonce: page.requestNonce });
  page.handleMessage({ ...part, index: 0, data: raw.slice(0, 100) });
  pending.get(page.timeoutTimer)();
  assert.match(page.statusText, /1\/2/);
  assert.equal(page.calendar.detailTotalText, "+37.10");
});

test("log exchange works during sync and after reply timeout, without fund data", () => {
  const sent = [];
  const connection = { send({ data, success }) { sent.push(data); success(); } };
  const { page, pending } = createBand(connection);
  page.items = funds;
  connection.onopen();
  const current = page.requestNonce;
  connection.onmessage({ data: { type: "fund_log_request", nonce: "log-123" } });
  assert.equal(page.requestNonce, current);
  assert.equal(sent[1].nonce, "log-123");
  pending.get(page.timeoutTimer)();
  page.sendLogs("manual");
  const reply = sent[2];
  assert.equal(reply.type, "fund_logs");
  assert.match(JSON.stringify(reply.lines), /手机未回传/);
  assert.doesNotMatch(JSON.stringify(reply), /240022|华宝|16\.13/);
  assert.ok(Buffer.byteLength(JSON.stringify(reply)) < 3072);
});

test("manual log push times out independently and recent events survive restart", () => {
  const cache = {};
  const storage = {
    set({ key, value }) { cache[key] = value; },
    get({ key, success }) { success(cache[key]); },
  };
  const { page, pending } = createBand({ send() {} }, storage);
  for (let i = 0; i < 30; i++) page.recordLog("连接诊断", i);
  page.openSettings();
  page.sendLogs("manual");
  pending.get(page.logTimer)();
  assert.match(page.logHint, /失败/);
  const restored = createBand({}, storage).page;
  restored.openSettings();
  assert.equal(restored.logRows.length, 24);
  assert.match(restored.logRows[0], /日志发送失败/);
  assert.match(restored.logRows[1], /连接诊断 29/);
});

test("malformed fragments end only the current request", () => {
  const connection = { send({ success }) { success(); } };
  const { page } = createBand(connection);
  connection.onopen();
  connection.onmessage({ type: "fund_part", nonce: page.requestNonce, index: 0, count: 200, data: "x" });
  assert.equal(page.statusText, "分片异常");
  assert.equal(page.refreshing, false);
  assert.equal(page.connected, true);
});

test("manual refresh surfaces the SDK's phone app diagnostic", () => {
  const connection = {
    getReadyState: ({ success }) => success({ status: 2 }),
    diagnosis: ({ success }) => success({ status: 1001 }),
  };
  const { page } = createBand(connection);
  page.manualRefresh();
  assert.equal(page.statusText, "未识别手机端");
});

test("a stale readiness callback cannot override a newly opened connection", () => {
  let ready;
  const connection = { getReadyState: ({ success }) => { ready = success; }, send() {} };
  const { page } = createBand(connection);
  page.checkConnection(false);
  connection.onopen();
  ready({ status: 2 });
  assert.equal(page.connected, true);
  assert.equal(page.statusText, "同步中");
});
