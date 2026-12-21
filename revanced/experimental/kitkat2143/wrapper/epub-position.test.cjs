const assert = require("node:assert/strict");
const test = require("node:test");
const position = require("./epub-position.cjs");

function fixture() {
  let left = 3 * 536;
  const events = {};
  const calls = [];
  const items = [472, 1018].map(end => ({
    load: true, width: 1072,
    DOM: {
      html: {offsetWidth: 1072, getBoundingClientRect() { return {left: this.offsetLeft - left}; }},
      body: {scrollWidth: 1018}, contents: {firstChild: {}, end}
    },
    _getTextWidth() { return this.DOM.body.scrollWidth; },
    setWidth(w) { this.width = w; calls.push("shrink"); }
  }));
  items[0].DOM.html.offsetLeft = 0;
  Object.defineProperty(items[1].DOM.html, "offsetLeft", {get() { return items[0].width; }});
  const viewer = {
    options: {href: "saved"}, DOM: {viewport: {}}, spine: {items},
    layout: {width: 536, divisor: 1, isPageMode: true},
    epubDocument: {
      defaultView: {getComputedStyle: () => ({direction: "ltr"})},
      createRange() { return {
        selectNodeContents(node) { this.node = node; },
        getBoundingClientRect() { return {right: 0, width: 0, height: 0}; },
        getClientRects() {
          const t = items.find(item => item.DOM.contents === this.node);
          return [{right: this.node.end + t.DOM.html.offsetLeft - left, width: this.node.end, height: 600}];
        }
      }; }
    },
    epubCfi: {isCfiStr: s => s === "saved", parse: () => ({chapterIndex: 1})},
    getPage: () => 2, locations: {_relocated: () => calls.push("relocated")},
    scrollLeft: () => left, scrollTo(x) { left = x; }, forceUpdate() { calls.push("update"); },
    on(k, fn) { events[k] = fn; }, off(k) { delete events[k]; }
  };
  const settle = position(viewer, {resizeRow() { calls.push("resize"); }});
  return {items, viewer, settle, events, calls};
}

test("measure all boxes before writes and resolve the opening CFI against the new widths", () => {
  const {items, viewer, settle, calls} = fixture();
  settle(true);
  assert.deepEqual(calls, ["shrink", "resize", "update", "relocated"]);
  assert.deepEqual(items.map(t => t.width), [536, 1072]);
  assert.equal(viewer.scrollLeft(), 536);
  assert.equal(viewer.kitkatRequestedLocation, undefined);
});

test("a touch or a mismatched range keeps the current content in view", () => {
  for (const change of [f => f.events.touchstart(), f => f.viewer.getPage = () => 1,
    f => f.viewer.getPage = () => { throw Error(); }, f => f.viewer.kitkatRequestedLocation(3)]) {
    const f = fixture();
    change(f);
    f.settle(true);
    assert.equal(f.viewer.scrollLeft(), 1072);
  }
});

test("keep partial pages, empty chapters, failed loads, fixed layouts and spreads intact", () => {
  for (const change of [f => f.items[0].DOM.contents.end = 537, f => f.items[0].DOM.contents.end = 0,
    f => f.viewer.layout.isFixed = true, f => f.viewer.layout.divisor = 2, f => f.items[1].load = false,
    f => f.viewer.layout.isPageMode = false, f => f.items[0].DOM.contents.firstChild = null]) {
    const f = fixture();
    change(f);
    f.settle(true);
    assert.deepEqual(f.items.map(t => t.width), [1072, 1072]);
  }
  const f = fixture();
  f.settle(false);
  assert.deepEqual(f.calls, []);
});

test("late width checks retain a correction but never hide newly laid-out content", () => {
  const {viewer, items, settle} = fixture();
  const first = items[0];
  first._getTextWidth = () => 1018;
  settle(true);
  first.DOM.html.offsetWidth = first.width;
  assert.equal(first._getTextWidth(viewer.layout), 536);
  assert.equal(first._getTextWidth({...viewer.layout, divisor: 2}), 1018);
  first.DOM.contents.end = 560;
  assert.equal(first._getTextWidth(viewer.layout), 1018);
});

test("a later native request replaces the initial target until the user turns a page", () => {
  const {viewer, settle, events} = fixture();
  events.touchstart();
  viewer.kitkatRequestedLocation("saved");
  settle(true);
  assert.equal(viewer.scrollLeft(), 536);
  assert.equal(events.touchstart, undefined);
});

test("recompute stale widths, even when a short chapter was already cached as one page", () => {
  const {viewer, items, settle, events} = fixture();
  events.touchstart();
  items[0].width = 536;
  items[0].DOM.html.offsetWidth = 536;
  items[0]._getTextWidth = () => 1018;
  items[1]._getTextWidth = () => 1554;
  items[1].DOM.body.scrollWidth = 1554;
  items[1].DOM.contents.end = 1500;
  settle(true);
  assert.deepEqual(items.map(i => i.width), [536, 1608]);
  assert.equal(items[0]._getTextWidth(viewer.layout), 536);
});

test("a late font reflow can change the opening column until a new touch or native request", () => {
  const vm = require("node:vm");
  for (const cancel of ["touch", "request", "resize", "destroy", "move", "none"]) {
    const timers = new Map();
    const install = vm.runInNewContext("(" + position.toString() + ")", {
      window: {},
      setTimeout(f) { timers.set(1, f); return 1; },
      clearTimeout(id) { timers.delete(id); }
    });
    const {viewer, events} = fixture();
    install(viewer, {})(true);
    assert.equal(viewer.scrollLeft(), 536);
    viewer.getPage = () => 3;
    if (cancel === "touch") events.touchstart();
    if (cancel === "request") viewer.kitkatRequestedLocation(2);
    if (cancel === "resize") viewer.layout.width = 320;
    if (cancel === "destroy") viewer.isDestroy = true;
    if (cancel === "move") viewer.scrollTo(0);
    for (let i = 0; i < 3; i++) timers.get(1)?.();
    assert.equal(viewer.scrollLeft(), cancel === "move" ? 0 : cancel === "none" ? 1072 : 536);
    assert.equal(timers.size, 0);
    assert.equal(events.touchstart, undefined);
    assert.equal(viewer.kitkatRequestedLocation, undefined);
  }
});


test("empty trailing text at viewport zero is not content in an offscreen chapter", () => {
  const {viewer, items, settle} = fixture();
  items[0].DOM.contents.lastChild = {nodeType: 3};
  settle(true);
  assert.equal(items[0].width, 536);
  assert.equal(items[0]._getTextWidth(viewer.layout), 536);
});

test("skip a full chapter range when text before trailing whitespace proves the last column is occupied", () => {
  const {viewer, items, settle} = fixture();
  const contents = items[1].DOM.contents;
  const text = {nodeType: 3, nodeValue: "a"};
  const paragraph = {lastChild: text, parentNode: contents};
  text.parentNode = paragraph;
  const empty = {previousSibling: paragraph};
  contents.lastChild = {nodeType: 3, nodeValue: "\n", previousSibling: empty};
  const create = viewer.epubDocument.createRange;
  viewer.epubDocument.createRange = () => {
    const range = create();
    const select = range.selectNodeContents;
    range.selectNodeContents = function (node) {
      assert.notEqual(node, contents);
      select.call(this, node);
    };
    range.getBoundingClientRect = function () {
      assert.equal(this.node, text);
      return {right: items[1].DOM.html.getBoundingClientRect().left + 900, width: 12, height: 15};
    };
    return range;
  };
  settle(true);
  assert.equal(items[1]._getTextWidth(viewer.layout), 1018);
});

test("check only the rectangles that can affect the trailing page", () => {
  const {viewer, items, settle} = fixture();
  const item = items[0];
  const {contents, html, body} = item.DOM;
  const create = viewer.epubDocument.createRange;
  let reads = 0, dimensions = 0, edge = 1018, raw = 1018, boxes = [];
  item._getTextWidth = () => raw;
  Object.defineProperty(body, "scrollWidth", {get() { reads++; return edge; }});
  viewer.epubDocument.createRange = () => {
    const range = create();
    const list = range.getClientRects;
    range.getClientRects = function () {
      if (this.node !== contents) return list.call(this);
      return boxes.map(([x, w, h]) => ({
        right: html.getBoundingClientRect().left + x,
        get width() { dimensions++; return w; },
        get height() { dimensions++; return h; }
      }));
    };
    return range;
  };
  settle(true);
  const read = () => item._getTextWidth(viewer.layout);
  reads = 0;
  boxes = [[480, 30, 30], [530, 10, 20], [536, 1, 1]];
  assert.equal(read(), 536);
  assert.equal(reads, 1);
  assert.equal(dimensions, 2);
  // A late image can occupy the final column anywhere in document order.
  boxes.unshift([537, 1, 1]);
  assert.equal(read(), 1018);
  boxes[0] = [600, 0, 10];
  assert.equal(read(), 536);
  boxes[0] = [600, 10, 0];
  assert.equal(read(), 536);
  edge = 536;
  assert.equal(read(), 1018);
  edge = 1072;
  assert.equal(read(), 536);
  edge = 1200;
  assert.equal(read(), 1018);
  assert.equal(reads, 7);

  // With three columns, content in the first one alone cannot justify
  // removing a page. A fractional change across either edge matters.
  raw = edge = 1554;
  boxes = [[536, 10, 10]];
  assert.equal(read(), 1554);
  boxes.push([536.25, 1, 1]);
  assert.equal(read(), 1072);
  boxes.push([1072.25, 1, 1]);
  assert.equal(read(), 1554);
  boxes = [[NaN, 1, 1], [1072, 1, 1]];
  assert.equal(read(), 1554);
});

function clock(preview, finish = {}) {
  const timers = new Map(), delays = [];
  const install = require("node:vm").runInNewContext("(" + position.toString() + ")", {
    window: {},
    setTimeout(f, delay) { delays.push(delay); timers.set(1, f); return 1; },
    clearTimeout(id) { timers.delete(id); }
  });
  const f = fixture();
  f.delays = delays;
  f.viewer.isSaved = true;
  f.settle = install(f.viewer, finish, undefined, preview);
  f.step = () => {
    const fn = timers.get(1);
    timers.clear();
    if (fn) fn();
  };
  return f;
}

test("only a measured single-column first chapter defers the first repeat scan", () => {
  for (const mode of ["single", "long", "other", "unmeasured", "unresolved"]) {
    const {viewer, items, settle, step, delays} = clock(null, {measuredRow: mode !== "unmeasured"});
    let checks = 0;
    if (mode !== "other") viewer.epubCfi.parse = () => ({chapterIndex: 0});
    viewer.getPage = () => {
      checks++;
      return mode === "other" ? 2 : mode === "unresolved" ? 0 : 1;
    };
    if (mode === "long") items[0].DOM.contents.end = 950;
    if (mode === "unresolved") viewer.scrollTo(0);
    settle(true);
    assert.equal(checks, 1);
    if (mode === "single") {
      step();
      assert.equal(checks, 1);
    }
    step();
    step();
    step();
    assert.equal(checks, 4);
    assert.deepEqual(delays, mode === "single" ? [0, 1400, 600, 3000] : [500, 1500, 3000]);
    assert.equal(viewer.kitkatRequestedLocation, undefined);
  }
});

test("input during or just after onLoad cancels the deferred opening scan", () => {
  for (const afterLoad of [false, true]) {
    const {viewer, events, settle, step, delays} = clock(null, {measuredRow: true});
    let checks = 0;
    viewer.epubCfi.parse = () => ({chapterIndex: 0});
    viewer.getPage = () => { checks++; return 1; };
    settle(true);
    if (afterLoad) step();
    events.touchstart();
    step();
    step();
    assert.equal(checks, 1);
    assert.deepEqual(delays, afterLoad ? [0, 1400] : [0]);
    assert.equal(viewer.kitkatRequestedLocation, undefined);
  }
});

test("preview receives the final saved row result after alignment, never on failed loads", () => {
  for (const measured of [true, false, undefined]) {
    const finish = {};
    const seen = [];
    const {viewer, settle} = clock((v, active, row) => {
      seen.push([v === viewer, active(), row, v.scrollLeft()]);
    }, finish);
    // The scheduler closes the row only after the load listener is registered.
    finish.measuredRow = measured;
    settle(true);
    assert.deepEqual(seen, [[true, true, measured, 536]]);
  }
  clock(() => assert.fail("preview on incomplete book"), {measuredRow: true}).settle(false);
});

test("font correction defers until the preview restores the row, without consuming a retry", () => {
  let painting = true, checks = 0;
  const {viewer, step, settle} = clock(v => { v.kitkatPreview = {busy: () => painting}; });
  settle(true);
  viewer.getPage = () => { checks++; return 3; };
  step();
  assert.equal(viewer.scrollLeft(), 536);
  assert.equal(checks, 0);
  painting = false;
  step();
  assert.equal(viewer.scrollLeft(), 1072);
  step();
  step();
  assert.equal(checks, 3);
  assert.equal(viewer.kitkatRequestedLocation, undefined);
});

test("follow the requested character during cached pagination until a direct tap", () => {
  const {viewer, events, step, settle} = clock();
  viewer.getPage = () => 3;
  events.started();
  step();
  assert.equal(viewer.scrollLeft(), 1072);
  events.touchstart();
  viewer.scrollTo(0);
  step();
  settle(true);
  assert.equal(viewer.scrollLeft(), 0);
});

test("repair a late automatic scroll without rewinding a later key turn", () => {
  const {viewer, step, settle} = clock();
  const check = viewer.check = () => viewer.scrollTo(0);
  settle(true);
  viewer.check();
  viewer.getPage = () => 3;
  step();
  assert.equal(viewer.scrollLeft(), 1072);
  viewer.scrollTo(536);
  viewer.check();
  step();
  assert.equal(viewer.scrollLeft(), 0);
  assert.equal(viewer.check, check);
});

test("preserve the opening character only on its verified provisional page", () => {
  const {viewer, events, step, settle} = clock();
  viewer.getPage = () => 3;
  events.started();
  step();
  Object.assign(viewer.locations, {currentPage: 3, index: 1});
  assert.equal(viewer.kitkatOpeningCfi(), "saved");
  viewer.locations.index = 0;
  assert.equal(viewer.kitkatOpeningCfi(), undefined);
  viewer.locations.index = 1;
  viewer.scrollTo(0);
  assert.equal(viewer.kitkatOpeningCfi(), undefined);
  step();
  settle(true);
  assert.equal(viewer.scrollLeft(), 0);
  assert.equal(viewer.kitkatOpeningCfi, undefined);
});

test("the opening lookup can reuse chapter nodes before load and stays scoped to one frame", () => {
  const {viewer, events} = fixture();
  const timers = [];
  const install = require("node:vm").runInNewContext("(" + position.toString() + ")", {
    window: {}, setTimeout(fn) { timers.push(fn); return timers.length; }, clearTimeout() {}
  });
  viewer.isSaved = true;
  const states = [];
  const settle = install(viewer, {}, (owner, doc, enabled) => {
    assert.equal(owner, viewer);
    assert.equal(doc, viewer.epubDocument);
    states.push(enabled);
  });
  events.started();
  assert.equal(states.length, 1);
  assert.equal(states[0](), true);
  viewer.isSaved = false;
  assert.equal(states[0](), false);
  viewer.isSaved = true;
  settle(true);
  delete viewer.isSaved;
  assert.equal(states.length, 1);
  assert.equal(states[0](), true);
  viewer.epubDocument = {...viewer.epubDocument};
  assert.equal(states[0](), false);
});

test("a measured opening shares one search through started and load", () => {
  const {viewer, events} = fixture();
  const enabled = [];
  function finish() {}
  const settle = position(viewer, finish, (_, doc, active) => enabled.push(active));
  finish.beforeOpening();
  assert.equal(enabled.length, 0);
  viewer.isSaved = true;
  viewer.isSettingMode = true;
  finish.beforeOpening();
  assert.equal(enabled.length, 0);
  viewer.isSettingMode = false;
  finish.beforeOpening();
  assert.equal(enabled.length, 1);
  assert.ok(enabled[0]());
  events.started();
  settle(true);
  assert.equal(finish.beforeOpening, undefined);
  assert.equal(enabled.length, 1);
  assert.ok(enabled[0]());
  viewer.layout.width++;
  assert.equal(enabled[0](), false);
});

test("a failed or incomplete load deactivates the opening search", () => {
  for (const fail of [true, false]) {
    const {viewer, events} = fixture();
    viewer.isSaved = true;
    let active;
    const settle = position(viewer, {}, (v, doc, enabled) => { active = enabled; });
    events.started();
    assert.ok(active());
    if (!fail) viewer.spine.items[0].load = false;
    settle(!fail);
    assert.equal(active(), false);
  }
});

test("a resize during loading reuses the observer with the final dimensions", () => {
  const {viewer, items} = fixture();
  const root = items[0].DOM.contents;
  function finish() {}
  viewer.isSaved = true;
  viewer.layout.height = 724;
  viewer.epubCfi.getChildNodes = () => [];
  viewer.epubDocument.defaultView.MutationObserver = class {
    observe() {}
    disconnect() {}
    takeRecords() { return []; }
  };
  const settle = position(viewer, finish, require("./epub-turn.cjs"));
  finish.beforeOpening();
  let calls = 0;
  const read = () => viewer.locations.kitkatBlocks(root, () => { calls++; return [root]; });
  read();
  read();
  assert.equal(calls, 1);
  viewer.layout.height = 700;
  read();
  read();
  assert.equal(calls, 3);
  settle(true);
  read();
  read();
  assert.equal(calls, 3);
  viewer.layout.height = 699;
  read();
  assert.equal(calls, 4);
});
