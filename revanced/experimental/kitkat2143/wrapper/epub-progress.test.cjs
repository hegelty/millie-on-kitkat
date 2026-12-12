const assert = require("node:assert/strict");
const test = require("node:test");
const bindPagination = require("./epub-progress.cjs");

function fixture(length, finish) {
  const events = {};
  const calls = [];
  const viewer = {
    spine: {length}, package: {}, locations: {},
    on(name, fn) { events[name] = fn; }
  };
  const app = {
    viewer,
    onProgress(shouldReport) {
      const position = JSON.stringify(viewer.locations);
      const book = JSON.stringify(viewer.package);
      if (!shouldReport || shouldReport(position, book)) calls.push(viewer.locations.index);
    },
    onLoad() { calls.push("load"); }
  };
  bindPagination(app, finish);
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

test("identical intermediate payloads skip the bridge but preserve the final and live reports", () => {
  const f = fixture(9);
  for (let i = 0; i < 9; i++) f.progress(4);
  f.load();
  f.progress(4);
  f.progress(4);
  assert.deepEqual(f.calls, [4, 4, "load", 4, 4]);
});

test("a changed book or position is forwarded even if the other argument is unchanged", () => {
  const f = fixture(5);
  f.progress(1);
  f.progress(1);
  f.app.viewer.package.toc = [1];
  f.progress(1);
  f.progress(2);
  f.progress(2);
  f.load();
  assert.deepEqual(f.calls, [1, 1, 2, 2, "load"]);
});

test("background progress yields to turns, but the final and subsequent updates still arrive", () => {
  let busy = true;
  const finish = () => true;
  finish.interacting = () => busy;
  const f = fixture(6, finish);
  f.progress(1);
  f.progress(2);
  f.progress(3);
  assert.deepEqual(f.calls, [1]);
  busy = false;
  f.progress(4);
  busy = true;
  f.progress(5);
  f.load();
  f.progress(6);
  assert.deepEqual(f.calls, [1, 4, 5, "load", 6]);
});

test("incomplete chapters block the load and any late progress callbacks", () => {
  const finish = () => false;
  finish.interacting = () => false;
  const f = fixture(43, finish);
  global.document = {};
  try {
    f.progress(1);
    f.progress(2);
    f.load();
    f.progress(3);
    f.load();
    assert.deepEqual(f.calls, [1]);
    assert.equal(document.title, "kitkat-epub-load-failed");
  } finally {
    delete global.document;
  }
});

test("saved page sizes keep the first and final progress plus live updates", () => {
  const finish = () => true;
  finish.hasSavedPlan = () => true;
  const f = fixture(43, finish);
  f.app.viewer.layout = {isPageMode: true};
  f.app.viewer.isSaved = true;
  for (let i = 1; i <= 43; i++) f.progress(i);
  f.load();
  f.progress(44);
  assert.deepEqual(f.calls, [1, 43, "load", 44]);
});
