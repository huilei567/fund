const KINDS = ["open_end", "etf"];
const STATUSES = ["ok", "pending", "error"];
const MODES = ["daily", "etf_hourly"];
const MAX_ITEMS = 5;
const SNAPSHOT_KEYS = ["type", "version", "nonce", "refreshing", "mode", "items"];
const SNAPSHOT_PROFIT_KEYS = SNAPSHOT_KEYS.concat("profit");
const PROFIT_KEYS = ["period", "code", "page", "lastPage", "status", "codes", "rows"];
const PROFIT_KEYS_V3 = PROFIT_KEYS.concat("detail");
const PROFIT_KEYS_V4 = PROFIT_KEYS_V3.concat("calendar");
const DETAIL_KEYS = ["date", "funds"];
const CALENDAR_KEYS = ["date", "amount", "percent", "funds"];
const PERIODS = ["year", "month", "week", "day"];
const PROFIT_STATUSES = ["ready", "empty", "loading", "partial"];
const AMOUNT_PATTERN = /^-?\d{1,24}\.\d{2}$/;
const PERCENT_PATTERN = /^-?\d{1,6}\.\d{2}$/;
const MAX_PROFIT_ROWS = 8;
const MAX_CALENDAR_DAYS = 400;
const YEAR_WINDOW = 9;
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

function sanitizeCalendar(input, codes) {
  if (!Array.isArray(input) || input.length > MAX_CALENDAR_DAYS) throw new Error("invalid calendar");
  let previousDate = null;
  return input.map(function (row) {
    if (Array.isArray(row) && codes) {
      if (row.length !== codes.length + 3) throw new Error("invalid compact calendar");
      const funds = [];
      codes.forEach(function (code, i) {
        if (row[i + 3] !== null) funds.push({ code, amount: row[i + 3] });
      });
      row = { date: row[0], amount: row[1], percent: row[2], funds };
    }
    assertExactKeys(row, CALENDAR_KEYS, "calendar row");
    if (typeof row.date !== "string" || !NAV_DATE_PATTERN.test(row.date) ||
        (previousDate !== null && row.date >= previousDate)) throw new Error("invalid calendar date");
    previousDate = row.date;
    if (typeof row.amount !== "string" || !AMOUNT_PATTERN.test(row.amount)) throw new Error("invalid calendar amount");
    if (row.percent !== null && (typeof row.percent !== "string" || !PERCENT_PATTERN.test(row.percent))) {
      throw new Error("invalid calendar percent");
    }
    if (!Array.isArray(row.funds) || row.funds.length > MAX_ITEMS) throw new Error("invalid calendar funds");
    const funds = row.funds.map(function (fund) {
      assertExactKeys(fund, ["code", "amount"], "calendar fund");
      if (typeof fund.code !== "string" || !CODE_PATTERN.test(fund.code)) throw new Error("invalid calendar code");
      if (typeof fund.amount !== "string" || !AMOUNT_PATTERN.test(fund.amount)) throw new Error("invalid calendar fund amount");
      return { code: fund.code, amount: fund.amount };
    });
    return { date: row.date, amount: row.amount, percent: row.percent, funds: funds };
  });
}

function sanitizeProfit(input, version) {
  let keys = version >= 3 ? PROFIT_KEYS_V3 : PROFIT_KEYS;
  // v4 的 calendar 是可选的：手环没要就不发，字段集合随之变化
  if (version >= 4 && isPlainObject(input) && Object.keys(input).indexOf("calendar") >= 0) {
    keys = PROFIT_KEYS_V4;
  }
  assertExactKeys(input, keys, "profit");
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
  let detail = [];
  if (version >= 3) {
    if (!Array.isArray(input.detail) || input.detail.length > MAX_PROFIT_ROWS) throw new Error("invalid profit detail");
    detail = input.detail.map(function (group) {
      assertExactKeys(group, DETAIL_KEYS, "profit detail");
      if (typeof group.date !== "string" || !NAV_DATE_PATTERN.test(group.date)) throw new Error("invalid detail date");
      if (!Array.isArray(group.funds) || group.funds.length > MAX_ITEMS) throw new Error("invalid detail funds");
      const funds = group.funds.map(function (fund) {
        assertExactKeys(fund, ["code", "amount"], "detail fund");
        if (typeof fund.code !== "string" || !CODE_PATTERN.test(fund.code)) throw new Error("invalid detail code");
        if (typeof fund.amount !== "string" || !AMOUNT_PATTERN.test(fund.amount)) throw new Error("invalid detail amount");
        return { code: fund.code, amount: fund.amount };
      });
      return { date: group.date, funds: funds };
    });
  }
  return {
    period: input.period,
    code: input.code,
    page: input.page,
    lastPage: input.lastPage,
    status: input.status,
    codes: codes,
    rows: rows,
    detail: detail,
    calendar: version >= 4 && keys === PROFIT_KEYS_V4 ? sanitizeCalendar(input.calendar, codes) : null
  };
}

/**
 * 手环只接受结构完整的快照。任何字段不合规都整体拒绝，
 * 保留上一份有效快照，不用半份数据覆盖界面。
 */
function sanitizeFundSnapshot(input) {
  const version = input && input.version;
  assertExactKeys(input, version >= 2 ? SNAPSHOT_PROFIT_KEYS : SNAPSHOT_KEYS, "snapshot");
  if (input.type !== "fund_snapshot") throw new Error("unexpected type");
  if (version !== 1 && version !== 2 && version !== 3 && version !== 4) throw new Error("unsupported version");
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
  if (version >= 2) snapshot.profit = sanitizeProfit(input.profit, version);
  return snapshot;
}

function formatAmount(value) {
  const magnitude = Math.abs(value);
  if (magnitude >= 100000000) return (value / 100000000).toFixed(1) + "亿";
  if (magnitude >= 100000) return (value / 10000).toFixed(2) + "万";
  return value.toFixed(2);
}

function createProfitView(profit, selectedDate, items) {
  if (!profit || profit.rows.length === 0) {
    return { hasRows: false, date: "", dateText: "", amountText: "", tone: "flat", bars: [], hasDetail: false, detailRows: [] };
  }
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
  const dateText = profit.period === "year" ? selected.date.slice(0, 4) + " 年"
    : profit.period === "month" ? selected.date.slice(0, 7)
      : profit.period === "week" ? selected.date + " 周起" : selected.date;
  const nameByCode = {};
  (items || []).forEach(function (item) { nameByCode[item.code] = item.name; });
  const group = (profit.detail || []).find(function (entry) { return entry.date === selected.date; });
  const detailRows = group
    ? group.funds
      .slice()
      .sort(function (a, b) { return Number(b.amount) - Number(a.amount); })
      .map(function (fund) {
        const amount = Number(fund.amount);
        return {
          name: nameByCode[fund.code] || fund.code,
          amountText: (amount > 0 ? "+" : "") + formatAmount(amount),
          tone: toneOf(amount),
        };
      })
    : [];
  return {
    hasRows: true,
    date: selected.date,
    dateText: dateText,
    amountText: (value > 0 ? "+" : "") + formatAmount(value) + " 元",
    tone: toneOf(value),
    bars: bars,
    hasDetail: detailRows.length > 0,
    detailRows: detailRows,
  };
}

function pad2(value) {
  return String(value).padStart(2, "0");
}

function parseDate(text) {
  const parts = text.split("-").map(Number);
  return new Date(Date.UTC(parts[0], parts[1] - 1, parts[2]));
}

function formatIso(date) {
  return date.getUTCFullYear() + "-" + pad2(date.getUTCMonth() + 1) + "-" + pad2(date.getUTCDate());
}

function addDays(text, days) {
  const date = parseDate(text);
  date.setUTCDate(date.getUTCDate() + days);
  return formatIso(date);
}

function mondayOf(text) {
  const date = parseDate(text);
  date.setUTCDate(date.getUTCDate() - ((date.getUTCDay() + 6) % 7));
  return formatIso(date);
}

function daysInMonth(year, month) {
  return new Date(Date.UTC(year, month, 0)).getUTCDate();
}

function startOf(period, text) {
  if (period === "year") return text.slice(0, 4) + "-01-01";
  if (period === "month") return text.slice(0, 7) + "-01";
  if (period === "week") return mondayOf(text);
  return text;
}

/** 窄格子里用的短金额：万以上折成「1.2万」，否则只留整数 */
function formatCompact(value) {
  const magnitude = Math.abs(value);
  const sign = value > 0.004 ? "+" : value < -0.004 ? "-" : "";
  if (magnitude >= 10000) return sign + (magnitude / 10000).toFixed(1) + "万";
  // 千位以上不再带小数：格子只有 39px 宽，12px 字号放不下 8 个字符
  if (magnitude >= 1000) return sign + String(Math.round(magnitude));
  return sign + magnitude.toFixed(2);
}

function aggregateCalendar(calendar, period, codes) {
  const buckets = {};
  (calendar || []).forEach(function (row) {
    const funds = codes && codes.length ? row.funds.filter(fund => codes.indexOf(fund.code) >= 0) : row.funds;
    if (!funds.length && codes && codes.length) return;
    const key = startOf(period, row.date);
    let bucket = buckets[key];
    if (!bucket) {
      bucket = buckets[key] = { key: key, amount: 0, percent: null, funds: {} };
    }
    if (period === "day" && funds.length === row.funds.length && row.percent !== null) {
      bucket.percent = Number(row.percent);
    }
    funds.forEach(function (fund) {
      const cents = Math.round(Number(fund.amount) * 100);
      bucket.amount += cents;
      bucket.funds[fund.code] = (bucket.funds[fund.code] || 0) + cents;
    });
    if (!row.funds.length) bucket.amount += Math.round(Number(row.amount) * 100);
  });
  Object.keys(buckets).forEach(function (key) {
    const bucket = buckets[key];
    bucket.amount /= 100;
    Object.keys(bucket.funds).forEach(code => { bucket.funds[code] /= 100; });
  });
  return buckets;
}

function localProfitPage(buckets, period, page, dates = Object.keys(buckets).sort().reverse()) {
  const start = page * MAX_PROFIT_ROWS;
  const rows = dates.slice(start, start + MAX_PROFIT_ROWS).map(date => ({ date, amount: buckets[date].amount }));
  return { period, rows, lastPage: Math.max(0, Math.ceil(dates.length / MAX_PROFIT_ROWS) - 1) };
}

/**
 * 小米手环 10 Pro：336x480 物理像素，designWidth 336 → 1px = 1 物理像素。
 * 网格内宽 287px，日 7 列、周 2 列、月 4 列、年 3 列，均含每边 1px 外距。
 */
const CALENDAR_LAYOUT = {
  day: [39, 30],
  week: [140, 54],
  month: [68, 50],
  year: [92, 50],
};

/** 格子外距 1px，一行占 高度 + 2 */
function calendarRowHeight(period) {
  const size = CALENDAR_LAYOUT[period] || CALENDAR_LAYOUT.day;
  return size[1] + 2;
}

function makeCell(key, label, bucket, options) {
  const amount = bucket ? bucket.amount : null;
  const future = !!options.future;
  const blank = !!options.blank;
  const today = !!(options.today && options.dense);
  const stale = today && amount === null;
  const tone = amount === null || Math.abs(amount) < 0.005 ? "flat" : amount > 0 ? "up" : "down";
  let valueText = "";
  if (!blank && !future) {
    // 格子只有 39px 宽：涨跌已由底色和字色表达，去掉冗余的 + 号才能放下 5-6 个字符
    valueText = stale ? "未更新" : formatCompact(amount || 0).replace(/^\+/, "");
  }
  const size = options.size || CALENDAR_LAYOUT.day;
  const cell = {
    key: blank ? "" : key, label, valueText, tone, blank, future,
    percentText: bucket && bucket.percent !== null
      ? bucket.percent.toFixed(2) + "%" : stale ? "未更新" : amount ? "—" : "0.00%",
    today, stale, columns: options.columns,
    width: size[0], height: size[1]
  };
  paintCell(cell, false);
  return cell;
}

function paintCell(cell, selected) {
  const { tone, blank, future } = cell;
  const onTone = selected && tone !== "flat";
  const classes = ["cell-" + cell.columns];
  if (blank) classes.push("cell-blank");
  else if (future) classes.push("cell-future");
  else if (onTone) classes.push("cell-selected-" + tone);
  else if (selected) classes.push("cell-selected-flat");
  // 灰底只给日视图的「今」；周/月/年的当期要保留盈亏色，跟 App 端一致
  else if (cell.today) classes.push("cell-today");
  else if (tone !== "flat") classes.push("cell-" + tone);

  // Vela 对动态 class 的解析不稳定，格子的尺寸和颜色全部走内联 style 字段。
  // 将 App 的半透明选中色、今日底色和盈亏色叠在浅色卡片 #f8fbfb 上。
  let bg = "#ffffff";
  if (blank) bg = "transparent";
  else if (future) bg = "#ffffff";
  else if (onTone) bg = tone === "up" ? "#c5423e" : "#198052";
  else if (selected) bg = "#d9e7f0";
  else if (cell.today) bg = "#e9ecec";
  else if (tone === "up") bg = "#f2e5e4";
  else if (tone === "down") bg = "#ddece7";
  cell.selected = selected;
  cell.cls = classes.join(" ");
  cell.bg = bg;
  cell.labelColor = blank || onTone ? "#ffffff" : future ? "#b7bec2" : "#20262a";
  cell.valueColor = onTone ? "#ffffff" : tone === "up" ? "#c5423e" : tone === "down" ? "#198052" : "#68747d";
}

/**
 * 按当前粒度铺格子。日、周按月翻页，月按年翻页，年按 9 年窗口翻页。
 */
function createCalendarView(calendar, period, anchor, today, selectedKey, items) {
  return buildCalendarGrid(aggregateCalendar(calendar, period), period, anchor, today, selectedKey, items);
}

function buildCalendarGrid(buckets, period, anchor, today, selectedKey, items) {
  const todayKey = startOf(period, today);
  const cells = [];
  let title = "";
  let canNext = false;
  let columns = 7;
  let weekday = false;

  if (period === "day" || period === "week") {
    const year = Number(anchor.slice(0, 4));
    const month = Number(anchor.slice(5, 7));
    const thisMonth = today.slice(0, 7);
    title = year + "年" + month + "月";
    canNext = anchor < thisMonth;
    const total = daysInMonth(year, month);

    if (period === "day") {
      columns = 7;
      weekday = true;
      const leading = parseDate(anchor + "-01").getUTCDay();
      for (let index = 0; index < leading; index += 1) {
        cells.push(makeCell(anchor + "-01", "", null, { blank: true, dense: true, columns: columns, size: CALENDAR_LAYOUT.day }));
      }
      for (let day = 1; day <= total; day += 1) {
        const key = anchor + "-" + pad2(day);
        const future = key > today;
        cells.push(makeCell(key, key === today ? "今" : String(day), buckets[key], {
          future: future, today: key === today, dense: true, columns: columns, size: CALENDAR_LAYOUT.day
        }));
      }
    } else {
      columns = 2;
      const end = anchor + "-" + pad2(total);
      let monday = mondayOf(anchor + "-01");
      while (monday <= end) {
        const sunday = addDays(monday, 6);
        const future = monday > today;
        const label = monday === todayKey
          ? "本周"
          : Number(monday.slice(5, 7)) + "." + monday.slice(8, 10) + "-" + Number(sunday.slice(5, 7)) + "." + sunday.slice(8, 10);
        cells.push(makeCell(monday, label, buckets[monday], {
          future: future, today: monday === todayKey, columns: columns, size: CALENDAR_LAYOUT.week
        }));
        monday = addDays(monday, 7);
      }
    }
  } else if (period === "month") {
    columns = 4;
    const year = Number(anchor);
    title = year + "年";
    canNext = year < Number(today.slice(0, 4));
    const currentMonth = today.slice(0, 7) + "-01";
    for (let month = 1; month <= 12; month += 1) {
      const key = year + "-" + pad2(month) + "-01";
      const isCurrent = key === currentMonth;
      cells.push(makeCell(key, isCurrent ? "本月" : month + "月", buckets[key], {
        future: key > todayKey, today: isCurrent, columns: columns, size: CALENDAR_LAYOUT.month
      }));
    }
  } else {
    columns = 3;
    const thisYear = Number(today.slice(0, 4));
    const endYear = Math.min(Number(anchor), thisYear);
    const startYear = endYear - (YEAR_WINDOW - 1);
    title = startYear + "-" + endYear;
    canNext = endYear < thisYear;
    for (let year = startYear; year <= endYear; year += 1) {
      const key = year + "-01-01";
      const isCurrent = year === thisYear;
      cells.push(makeCell(key, isCurrent ? "本年" : year + "年", buckets[key], {
        today: isCurrent, columns: columns, size: CALENDAR_LAYOUT.year
      }));
    }
  }

  const view = {
    title, canNext, columns, weekday, cells,
    gridHeight: Math.ceil(cells.length / columns) * calendarRowHeight(period),
    hasCells: cells.length > 0,
    detailTitle: detailTitleOf(period),
    detailKey: null, detailSlot: 0, detailRange: "", detailTotalText: "", detailTone: "flat",
    detailPercentText: "", detailRows: [], hasDetail: false
  };
  // 只在当前可见区间内选择最近的收益日。
  let selected = null;
  let latest = null;
  for (let i = 0; i < cells.length; i++) {
    const cell = cells[i];
    // 翻页时按屏幕位置复用节点，占位格也需要唯一标识。
    cell.slot = i + 1;
    if (cell.blank || cell.future) continue;
    if (cell.key === selectedKey) selected = cell;
    if (buckets[cell.key]) latest = cell;
  }
  if (!selected) selected = latest;
  if (selected) selectCalendarBucket(view, selected.key, buckets, period, items, selected.slot);
  return view;
}

function selectCalendarBucket(view, key, buckets, period, items, slot) {
  if (!key || key === view.detailKey) return;
  const cell = slot ? view.cells[slot - 1] : view.cells.find(item => item.key === key);
  if (!cell || cell.key !== key || cell.future || cell.blank) return;
  const previous = view.cells[view.detailSlot - 1];
  if (previous) paintCell(previous, false);
  paintCell(cell, true);
  view.detailSlot = cell.slot;
  const nameByCode = {};
  (items || []).forEach(function (item) { nameByCode[item.code] = item.name; });
  const detailBucket = buckets[key];
  view.detailKey = key;
  view.detailRange = detailRangeOf(period, key);
  view.detailTotalText = detailBucket ? formatSigned(detailBucket.amount) : cell.stale ? "" : "0.00";
  view.detailTone = detailBucket ? toneOf(detailBucket.amount) : "flat";
  view.detailPercentText = detailBucket && detailBucket.percent !== null
    ? (detailBucket.percent > 0 ? "+" : "") + detailBucket.percent.toFixed(2) + "%" : "";
  const funds = detailBucket ? detailBucket.funds : {};
  const codes = Object.keys(funds).sort((a, b) => funds[b] - funds[a]);
  // 行数不变时只更新内容，避免 Vela 反复拆建明细列表。
  const rows = view.detailRows.length === codes.length ? view.detailRows : [];
  codes.forEach(function (code, i) {
    const row = rows[i] || (rows[i] = {});
    row.name = nameByCode[code] || code;
    row.amountText = formatSigned(funds[code]);
    row.tone = toneOf(funds[code]);
  });
  if (rows !== view.detailRows) view.detailRows = rows;
  view.hasDetail = rows.length > 0;
}

/** 明细用的两位小数金额，格子里的短格式另见 formatCompact */
function formatSigned(value) {
  return (value > 0.004 ? "+" : "") + value.toFixed(2);
}

function detailTitleOf(period) {
  if (period === "day") return "当日收益明细";
  if (period === "week") return "当周收益明细";
  if (period === "month") return "当月收益明细";
  return "收益明细";
}

function detailRangeOf(period, key) {
  if (period === "day") return key.replace(/-/g, ".");
  if (period === "week") {
    const sunday = addDays(key, 6);
    return key.slice(5, 7) + "." + key.slice(8, 10) + "-" + sunday.slice(5, 7) + "." + sunday.slice(8, 10);
  }
  if (period === "month") return key.slice(0, 7).replace("-", ".");
  return "投资以来";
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
  sanitizeCalendar,
  createProfitView,
  createCalendarView,
  aggregateCalendar,
  localProfitPage,
  buildCalendarGrid,
  selectCalendarBucket,
  createListView,
  createDetailView,
  createEmptyView,
  formatPct,
  formatValue,
  formatDate,
  formatTime,
  formatAge
};
