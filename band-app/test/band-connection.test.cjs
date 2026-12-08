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

function createBand(connection) {
  const module = { exports: {} };
  const pending = new Map();
  let nextTimer = 0;
  vm.runInNewContext(script, {
    module,
    fundState,
    interconnect: { instance: () => connection },
    storage: { get() {} },
    setTimeout: (action) => { pending.set(++nextTimer, action); return nextTimer; },
    clearTimeout: (timer) => pending.delete(timer),
  });
  const page = Object.assign({}, module.exports, module.exports.private, { visible: true });
  page.onInit();
  return { page, pending };
}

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
