const KINDS = ["open_end", "etf"];
const STATUSES = ["ok", "pending", "error"];
const MODES = ["daily", "etf_hourly"];
const MAX_ITEMS = 5;
const SNAPSHOT_KEYS = ["type", "version", "nonce", "refreshing", "mode", "items"];
const SNAPSHOT_PROFIT_KEYS = SNAPSHOT_KEYS.concat("profit");
const PROFIT_KEYS = ["period", "code", "page", "lastPage", "status", "codes", "rows"];
const PERIODS = ["year", "month", "week", "day"];
const PROFIT_STATUSES = ["ready", "empty", "loading", "partial"];
const AMOUNT_PATTERN = /^-?\d{1,24}\.\d{2}$/;
const MAX_PROFIT_ROWS = 8;
const ITEM_KEYS = ["code", "name", "kind", "nav", "quote"];
const RECORD_KEYS = ["value", "changePct", "asOf", "lastCheckedAt", "status"];
const CODE_PATTERN = /^\d{6}\.(OF|SH|SZ|BJ)$/;
const NAV_DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
const QUOTE_TIME_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}:\d{2}[+-]\d{2}:\d{2}$/;

function isPlainObject(value) {
  return value !== null && typeof value === "object" && !Array.isArray(value);
}

function assertExactKeys(value, keys, label) {
  if (!isPlainObject(value)) throw new Error("invalid " + label);
  const actual = Object.keys(value);
  if (actual.length !== keys.length) throw new Error("unexpected " + label + " fields");
  for (let index = 0; index < actual.length; index += 1) {
    if (keys.indexOf(actual[index]) < 0) throw new Error("unexpected " + label + " field");
  }
}

function validName(value) {
  if (typeof value !== "string") return false;
  const length = Array.from(value).length;
  return length > 0 && length <= 12 && !/[\u0000-\u001f\u007f]/.test(value);
}

function nullableNumber(value, min, max, label) {
  if (value === null) return null;
  if (typeof value !== "number" || !isFinite(value) || value < min || value > max) {
    throw new Error("invalid " + label);
  }
  return value;
}

function nullableString(value, pattern, label) {
  if (value === null) return null;
  if (typeof value !== "string" || value.length > 64 || !pattern.test(value)) {
    throw new Error("invalid " + label);
  }
  return value;
}

function sanitizeRecord(input, kindLabel) {
  if (input === null) return null;
  assertExactKeys(input, RECORD_KEYS, kindLabel + " record");
  if (STATUSES.indexOf(input.status) < 0) throw new Error("invalid record status");
  const asOfPattern = kindLabel === "nav" ? NAV_DATE_PATTERN : QUOTE_TIME_PATTERN;
  return {
    value: nullableNumber(input.value, -1000000, 1000000, "value"),
    changePct: nullableNumber(input.changePct, -10000, 10000, "change"),
    asOf: nullableString(input.asOf, asOfPattern, "as of"),
    lastCheckedAt: nullableString(input.lastCheckedAt, QUOTE_TIME_PATTERN, "checked time"),
    status: input.status
  };
}

function sanitizeProfit(input) {
  assertExactKeys(input, PROFIT_KEYS, "profit");
  if (PERIODS.indexOf(input.period) < 0 || PROFIT_STATUSES.indexOf(input.status) < 0) throw new Error("invalid profit scope");
  if (input.code !== null && (typeof input.code !== "string" || !CODE_PATTERN.test(input.code))) throw new Error("invalid profit code");
  if (!Number.isSafeInteger(input.page) || !Number.isSafeInteger(input.lastPage) ||
      input.page < 0 || input.page > input.lastPage) throw new Error("invalid profit page");
  if (!Array.isArray(input.codes) || input.codes.length > MAX_ITEMS) throw new Error("invalid profit codes");
  const codes = input.codes.map(function (code, index) {
    if (typeof code !== "string" || !CODE_PATTERN.test(code) || input.codes.indexOf(code) !== index) throw new Error("invalid profit code");
    return code;
  });
  if (!Array.isArray(input.rows) || input.rows.length > MAX_PROFIT_ROWS) throw new Error("invalid profit rows");
  let previousDate = null;
  const rows = input.rows.map(function (row) {
    assertExactKeys(row, ["date", "amount"], "profit row");
    if (typeof row.date !== "string" || !NAV_DATE_PATTERN.test(row.date) ||
        (previousDate !== null && row.date >= previousDate)) throw new Error("invalid profit date");
    if (typeof row.amount !== "string" || !AMOUNT_PATTERN.test(row.amount)) throw new Error("invalid profit amount");
    previousDate = row.date;
    return { date: row.date, amount: row.amount };
  });
  return { period: input.period, code: input.code, page: input.page, lastPage: input.lastPage, status: input.status, codes: codes, rows: rows };
}

/**
 * 手环只接受结构完整的快照。任何字段不合规都整体拒绝，
 * 保留上一份有效快照，不用半份数据覆盖界面。
 */
function sanitizeFundSnapshot(input) {
  const version = input && input.version;
  assertExactKeys(input, version === 2 ? SNAPSHOT_PROFIT_KEYS : SNAPSHOT_KEYS, "snapshot");
  if (input.type !== "fund_snapshot") throw new Error("unexpected type");
  if (version !== 1 && version !== 2) throw new Error("unsupported version");
  if (typeof input.nonce !== "string" || input.nonce.length === 0 || input.nonce.length > 64) {
    throw new Error("invalid nonce");
  }
  if (typeof input.refreshing !== "boolean") throw new Error("invalid refreshing flag");
  if (MODES.indexOf(input.mode) < 0) throw new Error("invalid mode");
  if (!Array.isArray(input.items) || input.items.length > MAX_ITEMS) throw new Error("invalid items");

  const items = input.items.map(function (item) {
    assertExactKeys(item, ITEM_KEYS, "item");
    if (typeof item.code !== "string" || !CODE_PATTERN.test(item.code)) throw new Error("invalid code");
    if (!validName(item.name)) throw new Error("invalid name");
    if (KINDS.indexOf(item.kind) < 0) throw new Error("invalid kind");
    return {
      code: item.code,
      name: item.name,
      kind: item.kind,
      nav: sanitizeRecord(item.nav, "nav"),
      quote: sanitizeRecord(item.quote, "quote")
    };
  });

  const snapshot = {
    nonce: input.nonce,
    refreshing: input.refreshing,
    mode: input.mode,
    items: items
  };
  if (version === 2) snapshot.profit = sanitizeProfit(input.profit);
  return snapshot;
}

function createProfitView(profit, selectedDate) {
  if (!profit || profit.rows.length === 0) return { hasRows: false, date: "", dateText: "", amountText: "", tone: "flat", bars: [] };
  const selected = profit.rows.find(function (row) { return row.date === selectedDate; }) || profit.rows[0];
  const limit = Math.max.apply(null, profit.rows.map(function (row) { return Math.abs(Number(row.amount)); }));
  const bars = profit.rows.slice().reverse().map(function (row) {
    const amount = Number(row.amount);
    const height = amount === 0 || limit === 0 ? 0 : Math.max(1, Math.round(Math.abs(amount) / limit * 38));
    return {
      date: row.date,
      selected: row.date === selected.date,
      up: amount > 0 ? height : 0,
      down: amount < 0 ? height : 0,
      flat: amount === 0,
    };
  });
  const value = Number(selected.amount);
  const magnitude = Math.abs(value);
  const shown = magnitude >= 100000000
    ? (value / 100000000).toFixed(1) + "亿"
    : magnitude >= 100000 ? (value / 10000).toFixed(2) + "万" : selected.amount;
  const dateText = profit.period === "year" ? selected.date.slice(0, 4) + " 年"
    : profit.period === "month" ? selected.date.slice(0, 7)
      : profit.period === "week" ? selected.date + " 周起" : selected.date;
  return {
    hasRows: true,
    date: selected.date,
    dateText: dateText,
    amountText: (value > 0 ? "+" : "") + shown + " 元",
    tone: toneOf(value),
    bars: bars,
  };
}

function pad2(value) {
  return String(value).padStart(2, "0");
}

function formatPct(value) {
  if (value === null || value === undefined || !isFinite(value)) return "--";
  const rounded = Math.round(value * 100) / 100;
  if (Math.abs(rounded) < 0.005) return "0.00%";
  const sign = rounded > 0 ? "+" : "−";
  return sign + Math.abs(rounded).toFixed(2) + "%";
}

function formatValue(value, kind) {
  if (value === null || value === undefined || !isFinite(value)) return "--";
  return kind === "etf_quote" ? value.toFixed(3) : value.toFixed(4);
}

function formatDate(asOf) {
  if (typeof asOf !== "string" || asOf.length < 10) return "--";
  return asOf.slice(5, 7) + "-" + asOf.slice(8, 10);
}

function formatTime(asOf) {
  if (typeof asOf !== "string" || asOf.length < 16) return "--:--";
  return asOf.slice(11, 13) + ":" + asOf.slice(14, 16);
}

function formatAge(nowMs, thenMs) {
  if (typeof thenMs !== "number" || !isFinite(thenMs)) return "";
  const minutes = Math.max(0, Math.floor((nowMs - thenMs) / 60000));
  if (minutes < 1) return "刚刚";
  if (minutes < 60) return minutes + "分";
  if (minutes < 24 * 60) return Math.floor(minutes / 60) + "小时";
  return Math.floor(minutes / (24 * 60)) + "天";
}

function toneOf(changePct) {
  if (changePct === null || changePct === undefined || !isFinite(changePct)) return "unknown";
  if (changePct > 0.004) return "up";
  if (changePct < -0.004) return "down";
  return "flat";
}

function recordStatusText(record) {
  if (!record) return "暂无数据";
  if (record.status === "pending") return "待公布";
  if (record.status === "error") return "检查失败";
  return "";
}

function pickPrimary(item, mode) {
  const preferQuote = mode === "etf_hourly" && item.kind === "etf" && item.quote && item.quote.value !== null;
  if (preferQuote) return { record: item.quote, isQuote: true };
  return { record: item.nav, isQuote: false };
}

function primaryMeta(primary) {
  const source = primary.isQuote ? "场内" : "净值";
  const stamp = primary.record
    ? primary.isQuote
      ? formatTime(primary.record.asOf)
      : formatDate(primary.record.asOf)
    : "--";
  return source + " · " + stamp;
}

function createListView(snapshot) {
  const mode = snapshot.mode;
  const items = snapshot.items.map(function (item, index) {
    const primary = pickPrimary(item, mode);
    const record = primary.record;
    const statusText = recordStatusText(record);
    return {
      index: index,
      code: item.code,
      name: item.name,
      kindLabel: item.kind === "etf" ? "ETF" : "场外",
      changeText: formatPct(record ? record.changePct : null),
      tone: toneOf(record ? record.changePct : null),
      metaText: primaryMeta(primary),
      statusText: statusText === "检查失败" ? "异常" : statusText === "待公布" ? "待公布" : "",
      statusTone: statusText === "检查失败" ? "danger" : "warning",
      pending: statusText === "待公布",
      failed: statusText === "检查失败"
    };
  });
  return {
    mode: mode,
    modeLabel: mode === "etf_hourly" ? "ETF 小时档" : "每日净值",
    items: items,
    hasItems: items.length > 0
  };
}

function latestCheckedText(records) {
  let latest = null;
  for (let index = 0; index < records.length; index += 1) {
    const record = records[index];
    if (!record || typeof record.lastCheckedAt !== "string") continue;
    if (latest === null || record.lastCheckedAt > latest) latest = record.lastCheckedAt;
  }
  return latest ? formatTime(latest) : "--:--";
}

function createDetailView(snapshot, code) {
  let target = null;
  for (let index = 0; index < snapshot.items.length; index += 1) {
    if (snapshot.items[index].code === code) {
      target = snapshot.items[index];
      break;
    }
  }
  if (!target) return null;
  const mode = snapshot.mode;
  const nav = target.nav;
  const quote = target.quote;
  const showQuote = target.kind === "etf";
  return {
    code: target.code,
    name: target.name,
    kindLabel: target.kind === "etf" ? "ETF" : "场外基金",
    modeLabel: mode === "etf_hourly" ? "小时档" : "每日档",
    checkedText: latestCheckedText([nav, quote]),
    quote: showQuote
      ? {
          title: "场内价格",
          valueText: formatValue(quote ? quote.value : null, "etf_quote"),
          changeText: formatPct(quote ? quote.changePct : null),
          tone: toneOf(quote ? quote.changePct : null),
          metaText: "报价 " + formatTime(quote ? quote.asOf : null),
          statusText: recordStatusText(quote)
        }
      : null,
    nav: {
      title: "正式净值",
      valueText: formatValue(nav ? nav.value : null, "nav"),
      changeText: nav && nav.changePct !== null ? "较上期 " + formatPct(nav.changePct) : "--",
      tone: toneOf(nav ? nav.changePct : null),
      metaText: "净值日期 " + formatDate(nav ? nav.asOf : null),
      statusText: recordStatusText(nav)
    }
  };
}

function createEmptyView() {
  return { mode: "daily", modeLabel: "每日净值", items: [], hasItems: false };
}

module.exports = {
  sanitizeFundSnapshot,
  sanitizeProfit,
  createProfitView,
  createListView,
  createDetailView,
  createEmptyView,
  formatPct,
  formatValue,
  formatDate,
  formatTime,
  formatAge
};
