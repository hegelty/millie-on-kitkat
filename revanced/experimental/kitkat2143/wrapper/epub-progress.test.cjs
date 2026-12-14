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
  return {calls, progress, started: events.started, load: events.load, app};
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

function trace(run) {
  const titles = [];
  global.document = {set title(value) { titles.push(value); }};
  try { run(titles); } finally { delete global.document; }
}

test("only rendered chapters advance the strip and only a successful load completes it", () => {
  trace(titles => {
    const finish = () => true;
    finish.hasSavedPlan = () => true;
    const f = fixture(19, finish);
    f.app.viewer.options = {href: "private"};
    finish.rendered(0, 19);
    finish.rendered(1, 19);
    assert.deepEqual(titles, ["kitkat-epub-opening", "kitkat-epub-resuming"]);
    f.started();
    f.started();
    f.progress(1);
    for (let i = 2; i <= 19; i++) {
      finish.rendered(i, 19);
      f.progress(i);
    }
    assert.deepEqual(titles.slice(2), [
      ...[1,3,5,7,9,11,13,15,17].map(n => "kitkat-epub-layout-" + n + "-19"),
      "kitkat-epub-finishing"
    ]);
    assert.deepEqual(f.calls, [1]);
    f.load();
    finish.rendered(1, 19);
    f.started();
    assert.equal(titles.at(-1), "kitkat-epub-load-ready");
    assert.deepEqual(f.calls, [1, 19, "load"]);
  });
});

test("no guessed percentages for an uncounted reader and no success on missing locations", () => {
  trace(titles => {
    const f = fixture(4);
    f.started();
    f.progress(2);
    f.app.viewer.locations = null;
    f.load();
    assert.deepEqual(titles, ["kitkat-epub-opening", "kitkat-epub-layout", "kitkat-epub-load-failed"]);
  });
});

test("incomplete, destroyed and superseded readers cannot signal completion", () => {
  for (const mode of ["failed", "destroyed", "replaced"]) trace(titles => {
    const finish = () => mode !== "failed";
    const f = fixture(9, finish);
    finish.rendered(0, 9);
    if (mode === "replaced") f.app.viewer = {};
    if (mode === "destroyed") f.app.viewer.isDestroy = true;
    finish.rendered(1, 9);
    f.started();
    f.load();
    assert.equal(titles[1], "kitkat-epub-rendering");
    assert.equal(titles.at(-1), mode === "failed" ? "kitkat-epub-load-failed" : "kitkat-epub-rendering");
  });
});
