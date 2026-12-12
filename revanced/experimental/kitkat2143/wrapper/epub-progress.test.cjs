const assert = require("node:assert/strict");
const test = require("node:test");
const bindPagination = require("./epub-progress.cjs");

function fixture(length) {
  const events = {};
  const calls = [];
  const viewer = {
    spine: {length}, package: {}, locations: {},
    on(name, fn) { events[name] = fn; }
  };
  const app = {
    viewer,
    onProgress() { calls.push(viewer.locations.index); },
    onLoad() { calls.push("load"); }
  };
  bindPagination(app);
  function progress(index) {
    viewer.locations.index = index;
    events.progress();
  }
  return {calls, progress, load: events.load, app};
}

test("long book delivers first and latest progress, then all updates", () => {
  const f = fixture(43);
  for (let i = 1; i <= 43; i++) f.progress(i);
  f.load();
  f.progress(44);
  f.progress(45);
  assert.deepEqual(f.calls, [1, 9, 17, 25, 33, 41, 43, "load", 44, 45]);
});

test("short and unknown spines forward progress without a duplicate at load", () => {
  for (const size of [0, undefined, 3]) {
    const f = fixture(size);
    [1, 2, 3].forEach(f.progress);
    f.load();
    assert.deepEqual(f.calls, [1, 2, 3, "load"]);
  }
});

test("failed load still reaches the existing guard without flushing invalid state", () => {
  for (const field of ["locations", "package"]) {
    const f = fixture(43);
    f.progress(1);
    f.progress(2);
    f.app.viewer[field] = null;
    f.load();
    assert.deepEqual(f.calls, [1, "load"]);
  }
});

test("old viewer cannot dispatch events to another book", () => {
  const f = fixture(43);
  f.app.viewer = {};
  f.progress(1);
  f.load();
  assert.deepEqual(f.calls, []);
});
